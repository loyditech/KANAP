-- Apply once in the Supabase SQL editor as the project owner (Postgres 15+).
-- No seed data: import only the team's collected dataset, then publish reviewed rows.
begin;

create function public.kanap_valid_distances(distances jsonb)
returns boolean language sql immutable set search_path = '' as $$
  select jsonb_typeof(distances) = 'object'
    and distances ?| array['campus', 'gate', 'dorms']
    and not exists (
      select 1 from jsonb_each(distances) as entry
      where entry.key not in ('campus', 'gate', 'dorms')
        or entry.value::text !~ '^[0-9]+$'
        or length(entry.value::text) > 7
    );
$$;

create table public.stalls (
  id text primary key check (id ~ '^[a-z0-9][a-z0-9_-]{0,79}$'),
  name text not null check (length(btrim(name)) between 1 and 150),
  latitude double precision,
  longitude double precision,
  area_distances jsonb not null check (public.kanap_valid_distances(area_distances)),
  opens_at integer not null check (opens_at between 0 and 1439),
  closes_at integer not null check (closes_at between 0 and 1439),
  published boolean not null default false,
  constraint complete_location check ((latitude is null) = (longitude is null)),
  constraint valid_latitude check (latitude is null or latitude between -85 and 85),
  constraint valid_longitude check (longitude is null or longitude between -180 and 180),
  constraint valid_hours check (opens_at <> closes_at)
);

create table public.meals (
  id text primary key check (id ~ '^[a-z0-9][a-z0-9_-]{0,79}$'),
  stall_id text not null references public.stalls(id),
  name text not null check (length(btrim(name)) between 1 and 150),
  price_minor bigint not null check (price_minor > 0), -- integer centavos, per meal/combo
  listing_type text not null default 'meal' check (listing_type in ('meal', 'combo')),
  includes_drink boolean not null default false,
  photo_path text, -- relative path in food-photos; photos are optional
  price_status text not null default 'unconfirmed'
    check (price_status in ('unconfirmed', 'verified', 'community_reported', 'needs_updating')),
  last_confirmed_at timestamptz,
  published boolean not null default false,
  constraint drink_only_in_combo check (not includes_drink or listing_type = 'combo'),
  constraint valid_photo_path check (photo_path is null or (
    photo_path ~ '^[A-Za-z0-9][A-Za-z0-9/_ .-]{0,499}$' and position('..' in photo_path) = 0
  ))
);
create index meals_stall_id_idx on public.meals(stall_id);

create table public.meal_reports (
  id uuid primary key default gen_random_uuid(),
  meal_id text not null references public.meals(id),
  reporter_id uuid not null default auth.uid() references auth.users(id) on delete cascade,
  kind text not null check (kind in ('price_changed', 'hours_changed', 'wrong_location', 'closed')),
  details text not null check (length(btrim(details)) between 10 and 1000),
  proposed_price_minor bigint,
  status text not null default 'pending' check (status in ('pending', 'approved', 'rejected')),
  created_at timestamptz not null default now(),
  report_day date not null default ((now() at time zone 'Asia/Manila')::date),
  reviewed_at timestamptz,
  constraint valid_report_price check (
    (kind = 'price_changed' and proposed_price_minor is not null and proposed_price_minor > 0)
    or (kind <> 'price_changed' and proposed_price_minor is null)
  ),
  constraint one_report_type_per_meal_per_day unique (reporter_id, meal_id, kind, report_day)
);
create index meal_reports_meal_id_idx on public.meal_reports(meal_id);
create index meal_reports_status_idx on public.meal_reports(status);

alter table public.stalls enable row level security;
alter table public.meals enable row level security;
alter table public.meal_reports enable row level security;

revoke all on public.stalls, public.meals, public.meal_reports from anon, authenticated;
grant select on public.stalls, public.meals to anon, authenticated;
grant select on public.meal_reports to authenticated;
-- Clients cannot supply reporter_id, status, timestamps, or review fields.
grant insert (meal_id, kind, details, proposed_price_minor) on public.meal_reports to authenticated;

create policy "Read published stalls" on public.stalls for select to anon, authenticated using (published);
create policy "Read published meals" on public.meals for select to anon, authenticated using (
  published and exists (select 1 from public.stalls s where s.id = stall_id and s.published)
);
create policy "Read own reports" on public.meal_reports for select to authenticated using (reporter_id = (select auth.uid()));
create policy "Submit pending reports" on public.meal_reports for insert to authenticated with check (
  reporter_id = (select auth.uid()) and status = 'pending' and reviewed_at is null
  and not coalesce(((select auth.jwt()) ->> 'is_anonymous')::boolean, false)
  and exists (select 1 from public.meals m where m.id = meal_id and m.published)
);
-- No app-user UPDATE/DELETE policies. Review is done by the team in the dashboard.
-- Approval never changes a listing automatically: review and edit the official record separately.

create view public.catalog_meals with (security_invoker = true) as
select m.id, m.stall_id, m.name, m.price_minor, m.listing_type, m.includes_drink, m.photo_path,
       m.price_status, m.last_confirmed_at,
       s.name as establishment, s.area_distances, s.opens_at, s.closes_at, s.latitude, s.longitude
from public.meals m join public.stalls s on s.id = m.stall_id
where m.published and s.published;
revoke all on public.catalog_meals from anon, authenticated;
grant select on public.catalog_meals to anon, authenticated;

-- Food photos are public assets; the app has no upload/edit/delete permission.
-- Upload actual team-collected photos via the dashboard. No photo is required to publish a meal.
insert into storage.buckets (id, name, public, file_size_limit, allowed_mime_types)
values ('food-photos', 'food-photos', true, 5242880, array['image/jpeg', 'image/png', 'image/webp']);

commit;
