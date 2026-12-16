create or replace function public.delivery_license_list(p_query text,p_offset integer,p_filter text)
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
          and case when btrim(p_query) ~ '^[0-9]+$'
                   then right(label_id,length(btrim(p_query)))=btrim(p_query)
                   else strpos(lower(alias),lower(btrim(p_query)))>0
                        or strpos(lower(label_id),lower(btrim(p_query)))>0 end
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
