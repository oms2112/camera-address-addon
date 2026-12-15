create function public.delivery_home_check(p_device text,p_alias text,p_offline_expiry bigint,p_use_assigned boolean)
returns jsonb language plpgsql set search_path = '' as $$
declare
    result jsonb;
    profile jsonb;
begin
    result := public.delivery_device_license(p_device,p_alias,p_offline_expiry,p_use_assigned);
    select jsonb_build_object('number','LP-' || lpad(a.id::text,greatest(5,length(a.id::text)),'0'),'alias',a.alias)
      into profile
      from public.delivery_license_accounts a
      join public.delivery_license_devices d on d.account_id=a.id
      where a.id = (result->>'account')::bigint and d.device=p_device and d.active and a.deleted_at is null;
    return case when profile is null then result else result || jsonb_build_object('profile',profile) end;
end;
$$;

revoke all on function public.delivery_home_check(text,text,bigint,boolean) from public,anon,authenticated;
grant execute on function public.delivery_home_check(text,text,bigint,boolean) to service_role;
