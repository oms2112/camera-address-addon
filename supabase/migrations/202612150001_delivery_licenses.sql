create table public.delivery_license_accounts (
    id bigint generated always as identity primary key,
    alias text not null check (char_length(btrim(alias)) between 1 and 60),
    registered_at timestamptz not null default now(),
    expires_at timestamptz not null,
    paused boolean not null default false
);

create table public.delivery_license_devices (
    device text primary key check (device ~ '^[A-Za-z0-9_-]{16}$'),
    account_id bigint not null references public.delivery_license_accounts,
    active boolean not null default true
);
create unique index delivery_license_one_device on public.delivery_license_devices(account_id) where active;

create table public.delivery_license_admins (id uuid primary key references auth.users on delete cascade);
create table public.delivery_license_events (
    id bigint generated always as identity primary key,
    request_id uuid unique not null,
    account_id bigint not null references public.delivery_license_accounts,
    actor uuid not null,
    action text not null,
    days integer,
    expiry_before timestamptz not null,
    expiry_after timestamptz not null,
    recorded_at timestamptz not null default now()
);

alter table public.delivery_license_accounts enable row level security;
alter table public.delivery_license_devices enable row level security;
alter table public.delivery_license_admins enable row level security;
alter table public.delivery_license_events enable row level security;
revoke all on public.delivery_license_accounts,public.delivery_license_devices,
    public.delivery_license_admins,public.delivery_license_events from public,anon,authenticated;
grant select on public.delivery_license_admins to service_role;
grant select,insert,update on public.delivery_license_accounts,public.delivery_license_devices,
    public.delivery_license_events to service_role;
grant usage,select on sequence public.delivery_license_accounts_id_seq,public.delivery_license_events_id_seq to service_role;

create function public.delivery_trial_check(p_device text,p_alias text default null)
returns jsonb language plpgsql set search_path = '' as $$
declare
    account public.delivery_license_accounts;
    owner public.delivery_license_devices;
    checked timestamptz := clock_timestamp();
begin
    if p_device is null or p_device !~ '^[A-Za-z0-9_-]{16}$'
       or (p_alias is not null and char_length(btrim(p_alias)) not between 1 and 60) then
        raise exception 'invalid registration';
    end if;
    if p_alias is not null then
        perform pg_advisory_xact_lock(hashtextextended(p_device,0));
    end if;
    select * into owner from public.delivery_license_devices where device = p_device;
    if owner.device is null then
        if p_alias is null then
            return jsonb_build_object('state','unregistered','expiry',0);
        end if;
        insert into public.delivery_license_accounts(alias,registered_at,expires_at)
            values (btrim(p_alias),checked,checked + interval '120 hours') returning * into account;
        insert into public.delivery_license_devices(device,account_id) values (p_device,account.id);
    elsif not owner.active then
        return jsonb_build_object('state','transferred','expiry',0);
    else
        select * into account from public.delivery_license_accounts where id = owner.account_id;
    end if;
    return jsonb_build_object('state', case when account.paused then 'paused'
            when account.expires_at <= checked then 'expired' else 'active' end,
            'expiry',floor(extract(epoch from account.expires_at)*1000)::bigint);
end;
$$;

create function public.delivery_license_overview(p_query text,p_offset integer)
returns jsonb language sql stable set search_path = '' as $$
    with active_rows as (
        select a.*, 'LP-' || lpad(a.id::text,greatest(5,length(a.id::text)),'0') as label_id, d.device,
            case when a.paused then 'paused' when a.expires_at <= now() then 'expired' else 'active' end as state
        from public.delivery_license_accounts a
        left join public.delivery_license_devices d on d.account_id=a.id and d.active
    ), filtered as (
        select * from active_rows
        where strpos(lower(alias),lower(p_query)) > 0 or strpos(lower(label_id),lower(p_query)) > 0
        order by id desc limit 30 offset greatest(0,p_offset)
    )
    select jsonb_build_object(
        'rows',(select coalesce(jsonb_agg(to_jsonb(f) order by id desc),'[]'::jsonb) from filtered f),
        'total',(select count(*) from active_rows), 'active',(select count(*) from active_rows where state='active'),
        'expired',(select count(*) from active_rows where state='expired'),
        'paused',(select count(*) from active_rows where state='paused'));
$$;

create function public.delivery_license_change(p_actor uuid,p_id bigint,p_action text,p_value text,p_request uuid)
returns void language plpgsql set search_path = '' as $$
declare
    before_date timestamptz;
    after_date timestamptz;
    days integer;
    prior_device public.delivery_license_devices;
begin
    if not exists (select from public.delivery_license_admins where id = p_actor) then
        raise exception 'unauthorized administrator';
    end if;
    if p_request is null or p_action is null or p_value is null then raise exception 'invalid change'; end if;
    perform pg_advisory_xact_lock(hashtextextended(p_request::text,1));
    if exists (select from public.delivery_license_events where request_id = p_request) then return; end if;
    if p_action = 'transfer' then
        perform pg_advisory_xact_lock(hashtextextended(p_value,0));
    end if;
    select expires_at into strict before_date from public.delivery_license_accounts where id=p_id for update;
    case p_action
        when 'extend' then
            if p_value not in ('5','30','90','365') then raise exception 'invalid extension'; end if;
            days := p_value::integer;
            update public.delivery_license_accounts
                set expires_at=greatest(now(),expires_at) + interval '24 hours'*days where id=p_id;
        when 'pause' then update public.delivery_license_accounts set paused=true where id=p_id;
        when 'resume' then update public.delivery_license_accounts set paused=false where id=p_id;
        when 'alias' then
            if char_length(btrim(p_value)) not between 1 and 60 then raise exception 'invalid name'; end if;
            update public.delivery_license_accounts set alias=btrim(p_value) where id=p_id;
        when 'transfer' then
            if p_value !~ '^[A-Za-z0-9_-]{16}$' then raise exception 'invalid device'; end if;
            select * into prior_device from public.delivery_license_devices where device=p_value;
            if prior_device.device is not null and prior_device.account_id <> p_id then
                raise exception 'device already registered';
            end if;
            update public.delivery_license_devices set active=false where account_id=p_id and active;
            insert into public.delivery_license_devices(device,account_id) values(p_value,p_id)
                on conflict (device) do update set active=true;
        else raise exception 'invalid operation';
    end case;
    select expires_at into after_date from public.delivery_license_accounts where id=p_id;
    insert into public.delivery_license_events(request_id,account_id,actor,action,days,expiry_before,expiry_after)
        values(p_request,p_id,p_actor,p_action,days,before_date,after_date);
end;
$$;

revoke all on function public.delivery_trial_check(text,text),
    public.delivery_license_overview(text,integer),
    public.delivery_license_change(uuid,bigint,text,text,uuid) from public,anon,authenticated;
grant execute on function public.delivery_trial_check(text,text),
    public.delivery_license_overview(text,integer),
    public.delivery_license_change(uuid,bigint,text,text,uuid) to service_role;
