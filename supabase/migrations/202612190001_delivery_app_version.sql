-- The app version each device reported at its latest authentication, for the admin list.
-- Apps up to 1.4.2 report nothing, so a recorded authentication with no version means 1.4.2 or older.
alter table public.delivery_license_accounts
    add column last_app_version text check (last_app_version ~ '^[0-9]{1,3}\.[0-9]{1,3}\.[0-9]{1,3}$'),
    add column last_app_code integer check (last_app_code between 1 and 99999999);

drop function public.delivery_record_auth(text,bigint,bigint,bigint);
create function public.delivery_record_auth(p_device text,p_account bigint,p_issued bigint,p_expiry bigint,
                                            p_app_version text default null,p_app_code integer default null)
returns void language sql set search_path = '' as $$
    update public.delivery_license_accounts a
       set last_auth_at=to_timestamp(p_issued/1000.0),last_auth_expiry=to_timestamp(p_expiry/1000.0),
           last_app_version=p_app_version,last_app_code=p_app_code
     where a.id=p_account and a.deleted_at is null
       and (a.last_auth_at is null or a.last_auth_at < to_timestamp(p_issued/1000.0))
       and exists(select 1 from public.delivery_license_devices d
                  where d.account_id=a.id and d.device=p_device and d.active);
$$;

revoke all on function public.delivery_record_auth(text,bigint,bigint,bigint,text,integer) from public,anon,authenticated;
grant execute on function public.delivery_record_auth(text,bigint,bigint,bigint,text,integer) to service_role;
