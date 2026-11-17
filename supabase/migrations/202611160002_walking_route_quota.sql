-- Anonymous walking routes stay within a bounded pilot budget.
-- No coordinates or raw IP addresses are stored here.
create table public.walking_route_quota (
  bucket text not null,
  window_start timestamptz not null,
  used integer not null check (used > 0),
  primary key (bucket, window_start)
);
alter table public.walking_route_quota enable row level security;
revoke all on public.walking_route_quota from public, anon, authenticated;

create function public.take_walking_route_quota(client_hash text)
returns boolean language plpgsql security definer set search_path = '' as $$
declare
  now_at timestamptz := pg_catalog.clock_timestamp();
  minute_at timestamptz := pg_catalog.date_trunc('minute', now_at);
  day_at timestamptz := pg_catalog.date_trunc('day', now_at at time zone 'UTC') at time zone 'UTC';
begin
  if client_hash !~ '^[a-f0-9]{64}$' or client_hash is null then return false; end if;
  -- Serialize quota checks across concurrent Edge Function instances.
  perform pg_catalog.pg_advisory_xact_lock(7301901);
  delete from public.walking_route_quota where window_start < now_at - interval '2 days';
  -- Conservative pilot caps: 12 global/min, 200 global/day, 30 requests/client/day.
  if coalesce((select used from public.walking_route_quota where bucket = 'global_min' and window_start = minute_at), 0) >= 12
    or coalesce((select used from public.walking_route_quota where bucket = 'global_day' and window_start = day_at), 0) >= 200
    or coalesce((select used from public.walking_route_quota where bucket = client_hash and window_start = day_at), 0) >= 30
  then return false; end if;
  insert into public.walking_route_quota values ('global_min', minute_at, 1), ('global_day', day_at, 1), (client_hash, day_at, 1)
    on conflict (bucket, window_start) do update set used = public.walking_route_quota.used + 1;
  return true;
end;
$$;
revoke all on function public.take_walking_route_quota(text) from public, anon, authenticated;
grant execute on function public.take_walking_route_quota(text) to service_role;
