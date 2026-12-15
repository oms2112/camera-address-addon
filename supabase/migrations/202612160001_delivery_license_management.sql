alter table public.delivery_license_accounts
    add column plan text not null default 'trial' check (plan in ('trial','standard')),
    add column assigned_expiry boolean not null default false,
    add column first_trial_at timestamptz,
    add column deleted_at timestamptz,
    add column last_auth_at timestamptz,
    add column last_auth_expiry timestamptz,
    add column last_ack_at timestamptz,
    add column last_ack_expiry timestamptz;

update public.delivery_license_accounts a
set first_trial_at = a.registered_at,
    plan = case when exists (select 1 from public.delivery_license_events e
                            where e.account_id=a.id and e.action='extend') then 'standard' else 'trial' end;

alter table public.delivery_license_events alter column actor drop not null;

create function public.delivery_device_license(p_device text,p_alias text,p_offline_expiry bigint,p_use_assigned boolean)
returns jsonb language plpgsql set search_path = '' as $$
declare
    a public.delivery_license_accounts;
    d public.delivery_license_devices;
    checked timestamptz := clock_timestamp();
    inherited timestamptz;
begin
    if p_device is null or p_device !~ '^[A-Za-z0-9_-]{16}$'
       or (p_alias is not null and char_length(btrim(p_alias)) not between 1 and 60) then
        raise exception 'invalid registration';
    end if;
    if p_offline_expiry is not null then
        if p_alias is null or p_offline_expiry <= extract(epoch from checked)*1000 or p_offline_expiry > 253402300799000 then
            raise exception 'invalid verified offline expiry';
        end if;
        inherited := to_timestamp(p_offline_expiry/1000.0);
    end if;
    if p_alias is not null then perform pg_advisory_xact_lock(hashtextextended(p_device,0)); end if;
    select * into d from public.delivery_license_devices where device=p_device;
    if d.device is null then
        if p_use_assigned then raise exception 'assigned account missing'; end if;
        if p_alias is null then return jsonb_build_object('state','unregistered','expiry',0); end if;
        insert into public.delivery_license_accounts(alias,registered_at,expires_at,plan,first_trial_at)
        values (btrim(p_alias),checked,coalesce(inherited,checked+interval '120 hours'),
            case when inherited is null then 'trial' else 'standard' end,case when inherited is null then checked end)
        returning * into a;
        insert into public.delivery_license_devices(device,account_id) values(p_device,a.id);
        if inherited is not null then
            insert into public.delivery_license_events(request_id,account_id,action,expiry_before,expiry_after)
            values(gen_random_uuid(),a.id,'migrate',inherited,inherited);
        end if;
    elsif not d.active then
        return jsonb_build_object('state','transferred','expiry',0);
    else
        select * into strict a from public.delivery_license_accounts where id=d.account_id for update;
        if a.deleted_at is not null then
            return jsonb_build_object('state','expired','expiry',0);
        end if;
        if p_use_assigned and not a.assigned_expiry then raise exception 'assigned expiry missing'; end if;
        if inherited is not null and a.plan='trial' and not a.paused then
            insert into public.delivery_license_events(request_id,account_id,action,expiry_before,expiry_after)
            values(gen_random_uuid(),a.id,'migrate',a.expires_at,greatest(a.expires_at,inherited));
            update public.delivery_license_accounts set expires_at=greatest(expires_at,inherited), plan='standard'
            where id=a.id returning * into a;
        end if;
    end if;
    return jsonb_build_object('state',case when a.paused then 'paused'
            when a.expires_at <= checked then 'expired' else 'active' end,
        'account',a.id,'expiry',floor(extract(epoch from a.expires_at)*1000)::bigint);
end;
$$;

create or replace function public.delivery_trial_check(p_device text,p_alias text default null)
returns jsonb language sql set search_path = '' as $$
    select public.delivery_device_license(p_device,p_alias,null,false);
$$;

create function public.delivery_record_auth(p_device text,p_account bigint,p_issued bigint,p_expiry bigint)
returns void language sql set search_path = '' as $$
    update public.delivery_license_accounts a
       set last_auth_at=to_timestamp(p_issued/1000.0),last_auth_expiry=to_timestamp(p_expiry/1000.0)
     where a.id=p_account and a.deleted_at is null
       and (a.last_auth_at is null or a.last_auth_at < to_timestamp(p_issued/1000.0))
       and exists(select 1 from public.delivery_license_devices d
                  where d.account_id=a.id and d.device=p_device and d.active);
$$;

create function public.delivery_ack_auth(p_device text,p_issued bigint,p_expiry bigint)
returns void language sql set search_path = '' as $$
    update public.delivery_license_accounts a
       set last_ack_at=greatest(clock_timestamp(),a.last_auth_at),last_ack_expiry=a.last_auth_expiry
     where a.deleted_at is null
       and a.last_auth_at=to_timestamp(p_issued/1000.0)
       and a.last_auth_expiry=to_timestamp(p_expiry/1000.0)
       and (a.last_ack_at is null or a.last_ack_at<a.last_auth_at)
       and exists(select 1 from public.delivery_license_devices d
                  where d.account_id=a.id and d.device=p_device and d.active);
$$;

create function public.delivery_license_list(p_query text,p_offset integer,p_filter text)
returns jsonb language sql stable set search_path = '' as $$
    with users as (
        select a.*, 'LP-' || lpad(a.id::text,greatest(5,length(a.id::text)),'0') as label_id, d.device,
            case when a.deleted_at is not null then 'deleted' when a.paused then 'paused'
                 when a.expires_at<=now() then 'expired' else 'active' end as state,
            not a.paused and a.deleted_at is null and a.expires_at>now()
                and a.expires_at<=now()+interval '168 hours' as expiring
        from public.delivery_license_accounts a
        left join public.delivery_license_devices d on d.account_id=a.id and d.active
    ), filtered as (
        select * from users where
          (case p_filter when 'all' then state<>'deleted' when 'trial' then plan='trial' and state<>'deleted'
                         when 'expiring' then expiring else state=p_filter end)
          and (strpos(lower(alias),lower(p_query))>0 or strpos(lower(label_id),lower(p_query))>0)
        order by id desc limit 31 offset greatest(0,p_offset)
    ), page as (select * from filtered order by id desc limit 30)
    select jsonb_build_object(
        'rows',(select coalesce(jsonb_agg(to_jsonb(page) order by id desc),'[]'::jsonb) from page),
        'has_more',(select count(*)>30 from filtered),
        'total',count(*) filter(where state<>'deleted'),
        'active',count(*) filter(where state='active'),
        'trial',count(*) filter(where plan='trial' and state<>'deleted'),
        'expired',count(*) filter(where state='expired'),
        'paused',count(*) filter(where state='paused'),
        'expiring',count(*) filter(where expiring),
        'deleted',count(*) filter(where state='deleted'))
    from users;
$$;

create function public.delivery_license_manage(p_actor uuid,p_id bigint,p_action text,p_value text,p_request uuid,p_expected bigint)
returns void language plpgsql set search_path = '' as $$
declare
    a public.delivery_license_accounts;
    checked timestamptz := clock_timestamp();
    next_expiry timestamptz;
    days integer;
begin
    if not exists(select 1 from public.delivery_license_admins where id=p_actor) then
        raise exception 'unauthorized administrator';
    end if;
    if p_request is null or p_action is null or p_value is null then raise exception 'invalid action'; end if;
    perform pg_advisory_xact_lock(hashtextextended(p_request::text,1));
    if exists(select 1 from public.delivery_license_events where request_id=p_request) then return; end if;
    if p_action = 'transfer' then perform pg_advisory_xact_lock(hashtextextended(p_value,0)); end if;
    select * into strict a from public.delivery_license_accounts where id=p_id for update;
    if a.deleted_at is not null and p_action<>'reissue' then raise exception 'deleted account'; end if;
    if p_expected is not null and p_expected<>floor(extract(epoch from a.expires_at)*1000)::bigint then
        raise exception 'account changed';
    end if;
    next_expiry := a.expires_at;
    case p_action
      when 'extend','deduct' then
        if p_value !~ '^[1-9][0-9]{0,3}$' or p_value::integer>3650 then raise exception 'invalid days'; end if;
        days := p_value::integer;
        if p_action='extend' then
            next_expiry := greatest(checked,a.expires_at)+interval '24 hours'*days;
            update public.delivery_license_accounts set expires_at=next_expiry,plan='standard',assigned_expiry=true where id=p_id;
        else
            next_expiry := a.expires_at-interval '24 hours'*days;
            update public.delivery_license_accounts set expires_at=next_expiry where id=p_id;
        end if;
      when 'expiry' then
        if p_value !~ '^[0-9]{1,15}$' or p_value::bigint>253402300799000 then raise exception 'invalid expiry'; end if;
        next_expiry := to_timestamp(p_value::bigint/1000.0);
        update public.delivery_license_accounts set expires_at=next_expiry,plan='standard',assigned_expiry=true where id=p_id;
      when 'delete' then
        update public.delivery_license_accounts set deleted_at=checked where id=p_id;
      when 'reissue' then
        next_expiry := checked+interval '120 hours';
        days := 5;
        update public.delivery_license_accounts set expires_at=next_expiry,paused=false,plan='trial',deleted_at=null,assigned_expiry=false,
            first_trial_at=coalesce(first_trial_at,checked) where id=p_id;
      when 'pause','resume','alias','transfer' then
        perform public.delivery_license_change(p_actor,p_id,p_action,p_value,p_request);
        return;
      else raise exception 'invalid operation';
    end case;
    insert into public.delivery_license_events(request_id,account_id,actor,action,days,expiry_before,expiry_after)
    values(p_request,p_id,p_actor,p_action,days,a.expires_at,next_expiry);
end;
$$;

create function public.delivery_license_provision(p_actor uuid,p_device text,p_alias text,p_expiry bigint,p_request uuid)
returns void language plpgsql set search_path = '' as $$
declare
    account_id bigint;
    expiry timestamptz;
begin
    if not exists(select 1 from public.delivery_license_admins where id=p_actor) then
        raise exception 'unauthorized administrator';
    end if;
    if p_device is null or p_device !~ '^[A-Za-z0-9_-]{16}$' or p_alias is null
       or char_length(btrim(p_alias)) not between 1 and 60 or p_request is null or p_expiry is null
       or p_expiry<=extract(epoch from clock_timestamp())*1000 or p_expiry>253402300799000 then
        raise exception 'invalid provisioning';
    end if;
    perform pg_advisory_xact_lock(hashtextextended(p_request::text,1));
    if exists(select 1 from public.delivery_license_events where request_id=p_request) then return; end if;
    perform pg_advisory_xact_lock(hashtextextended(p_device,0));
    if exists(select 1 from public.delivery_license_devices where device=p_device) then
        raise exception 'device already registered';
    end if;
    expiry := to_timestamp(p_expiry/1000.0);
    insert into public.delivery_license_accounts(alias,expires_at,plan,assigned_expiry)
    values(btrim(p_alias),expiry,'standard',true) returning id into account_id;
    insert into public.delivery_license_devices(device,account_id) values(p_device,account_id);
    insert into public.delivery_license_events(request_id,account_id,actor,action,expiry_before,expiry_after)
    values(p_request,account_id,p_actor,'provision',expiry,expiry);
end;
$$;

revoke all on function public.delivery_device_license(text,text,bigint,boolean),
    public.delivery_ack_auth(text,bigint,bigint),
    public.delivery_record_auth(text,bigint,bigint,bigint),public.delivery_license_list(text,integer,text),
    public.delivery_license_manage(uuid,bigint,text,text,uuid,bigint),public.delivery_license_provision(uuid,text,text,bigint,uuid)
    from public,anon,authenticated;
grant execute on function public.delivery_device_license(text,text,bigint,boolean),
    public.delivery_ack_auth(text,bigint,bigint),
    public.delivery_record_auth(text,bigint,bigint,bigint),public.delivery_license_list(text,integer,text),
    public.delivery_license_manage(uuid,bigint,text,text,uuid,bigint),public.delivery_license_provision(uuid,text,text,bigint,uuid)
    to service_role;
