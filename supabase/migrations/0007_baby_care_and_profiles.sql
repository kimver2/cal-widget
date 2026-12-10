-- Migration 0007: Baby Profiles & Baby Care Logs (Feed, Food, Sleep, Diaper, Temp, Medicine)
-- Shared in real time between parents (authenticated users) with soft deletes & LWW sync.

-- 1. Baby Profiles
create table if not exists public.baby_profiles (
  id uuid primary key default gen_random_uuid(),
  name text not null default '우리 아기',
  birth_date date not null,
  created_by uuid references auth.users(id) on delete set null,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);

create index if not exists idx_baby_profiles_updated
  on public.baby_profiles (updated_at);

drop trigger if exists trg_baby_profiles_updated_at on public.baby_profiles;
create trigger trg_baby_profiles_updated_at
  before update on public.baby_profiles
  for each row execute function public.handle_updated_at();

-- 2. Baby Care Logs
create table if not exists public.baby_logs (
  id uuid primary key default gen_random_uuid(),
  baby_id uuid references public.baby_profiles(id) on delete set null,
  category text not null check (category in ('feed', 'food', 'sleep', 'diaper', 'temp', 'medicine', 'memo')),
  started_at timestamptz not null default now(),
  ended_at timestamptz,
  amount_ml integer check (amount_ml is null or (amount_ml >= 0 and amount_ml <= 2000)),
  temperature numeric(4, 1) check (temperature is null or (temperature between 34.0 and 43.0)),
  food_text text,
  diaper_kind text check (diaper_kind is null or diaper_kind in ('pee', 'poop', 'both')),
  memo text not null default '',
  recorded_by uuid not null references auth.users(id) on delete cascade,
  recorded_by_name text not null default '',
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);

create index if not exists idx_baby_logs_started_active
  on public.baby_logs (started_at desc)
  where deleted_at is null;

create index if not exists idx_baby_logs_updated
  on public.baby_logs (updated_at);

create or replace function public.enforce_baby_log_insert()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_name text;
begin
  if auth.uid() is not null then
    new.recorded_by = auth.uid();
    if coalesce(new.recorded_by_name, '') = '' then
      select coalesce(nullif(display_name, ''), nullif(email, ''), '부모')
        into v_name
        from public.profiles
       where id = auth.uid();
      new.recorded_by_name = coalesce(v_name, '부모');
    end if;
  end if;
  new.created_at = now();
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists trg_baby_logs_insert on public.baby_logs;
create trigger trg_baby_logs_insert
  before insert on public.baby_logs
  for each row execute function public.enforce_baby_log_insert();

drop trigger if exists trg_baby_logs_updated_at on public.baby_logs;
create trigger trg_baby_logs_updated_at
  before update on public.baby_logs
  for each row execute function public.handle_updated_at();

-- 3. RLS Policies (authenticated only; anon denied; soft delete only)
alter table public.baby_profiles enable row level security;
alter table public.baby_logs enable row level security;

drop policy if exists "Authenticated read baby profiles" on public.baby_profiles;
create policy "Authenticated read baby profiles"
  on public.baby_profiles for select
  to authenticated
  using (true);

drop policy if exists "Authenticated insert baby profiles" on public.baby_profiles;
create policy "Authenticated insert baby profiles"
  on public.baby_profiles for insert
  to authenticated
  with check (auth.uid() is not null);

drop policy if exists "Authenticated update baby profiles" on public.baby_profiles;
create policy "Authenticated update baby profiles"
  on public.baby_profiles for update
  to authenticated
  using (auth.uid() is not null)
  with check (auth.uid() is not null);

drop policy if exists "Authenticated read baby logs" on public.baby_logs;
create policy "Authenticated read baby logs"
  on public.baby_logs for select
  to authenticated
  using (true);

drop policy if exists "Authenticated insert baby logs" on public.baby_logs;
create policy "Authenticated insert baby logs"
  on public.baby_logs for insert
  to authenticated
  with check (auth.uid() is not null);

drop policy if exists "Authenticated update baby logs" on public.baby_logs;
create policy "Authenticated update baby logs"
  on public.baby_logs for update
  to authenticated
  using (auth.uid() is not null)
  with check (auth.uid() is not null);

-- 4. Add to Realtime publication idempotently
do $$
begin
  if not exists (
    select 1 from pg_publication_tables
     where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'baby_profiles'
  ) then
    alter publication supabase_realtime add table public.baby_profiles;
  end if;

  if not exists (
    select 1 from pg_publication_tables
     where pubname = 'supabase_realtime' and schemaname = 'public' and tablename = 'baby_logs'
  ) then
    alter publication supabase_realtime add table public.baby_logs;
  end if;
end $$;
