-- CalWidget Initial Schema (PostgreSQL / Supabase)
-- Supports: Calendars, Events/Memos, Recurrence (RFC 5545 RRULE + Exceptions),
--           Themes/Preferences, Device Push Tokens, Soft Deletes & Delta Sync.

create extension if not exists "pgcrypto";

-- ============================================================================
-- 1. Utility trigger for server-authoritative updated_at & version bump
-- ============================================================================
create or replace function public.handle_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;

create or replace function public.handle_event_version_and_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  new.version = coalesce(old.version, 0) + 1;
  return new;
end;
$$;

-- ============================================================================
-- 2. Calendars (groups / color categories)
-- ============================================================================
create table if not exists public.calendars (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  name text not null,
  color text not null default '#4F8EF7', -- Hex color e.g. #RRGGBB
  is_default boolean not null default false,
  is_visible boolean not null default true,
  sort_order integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);

create index if not exists idx_calendars_user_updated
  on public.calendars (user_id, updated_at);

create trigger trg_calendars_updated_at
  before update on public.calendars
  for each row execute function public.handle_updated_at();

-- ============================================================================
-- 3. Events (timed events, all-day events, and DesktopCal-style date memos)
-- ============================================================================
create table if not exists public.events (
  id uuid primary key default gen_random_uuid(),
  calendar_id uuid not null references public.calendars(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,

  title text not null,
  description text not null default '',
  location text,

  start_at timestamptz not null,
  end_at timestamptz not null,
  is_all_day boolean not null default true,
  timezone text not null default 'UTC',

  -- Optional per-event color override (falls back to calendars.color)
  color_override text,
  is_completed boolean not null default false,

  -- Recurrence (RFC 5545)
  rrule text,                       -- e.g. 'FREQ=WEEKLY;BYDAY=MO,WE,FR'
  exdates timestamptz[] not null default '{}',
  recurrence_id uuid references public.events(id) on delete cascade,
  original_start_at timestamptz,

  -- Sync & conflict resolution
  version integer not null default 1,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,

  constraint chk_events_time_order check (end_at >= start_at)
);

create index if not exists idx_events_user_updated
  on public.events (user_id, updated_at);

create index if not exists idx_events_user_range
  on public.events (user_id, start_at, end_at)
  where deleted_at is null;

create index if not exists idx_events_recurrence_id
  on public.events (recurrence_id)
  where recurrence_id is not null;

create trigger trg_events_version_updated_at
  before update on public.events
  for each row execute function public.handle_event_version_and_updated_at();

-- ============================================================================
-- 4. User Preferences (theme, opacity, calendar display & widget layout)
-- ============================================================================
create table if not exists public.user_preferences (
  user_id uuid primary key references auth.users(id) on delete cascade,
  theme_mode text not null default 'transparent'
    check (theme_mode in ('light', 'dark', 'system', 'transparent')),
  accent_color text not null default '#4F8EF7',
  opacity numeric(3, 2) not null default 0.85
    check (opacity >= 0.10 and opacity <= 1.00),
  first_day_of_week smallint not null default 0
    check (first_day_of_week between 0 and 6),
  show_lunar boolean not null default false,
  widget_layout jsonb not null default '{}'::jsonb,
  updated_at timestamptz not null default now()
);

create trigger trg_user_preferences_updated_at
  before update on public.user_preferences
  for each row execute function public.handle_updated_at();

-- ============================================================================
-- 5. Device Tokens (for Android FCM silent push sync)
-- ============================================================================
create table if not exists public.device_tokens (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references auth.users(id) on delete cascade,
  platform text not null check (platform in ('windows', 'android')),
  fcm_token text not null,
  device_name text,
  last_seen_at timestamptz not null default now(),
  created_at timestamptz not null default now(),
  unique (user_id, fcm_token)
);

create index if not exists idx_device_tokens_user
  on public.device_tokens (user_id, platform);

-- ============================================================================
-- 6. Row Level Security (RLS)
-- ============================================================================
alter table public.calendars enable row level security;
alter table public.events enable row level security;
alter table public.user_preferences enable row level security;
alter table public.device_tokens enable row level security;

create policy "Users manage own calendars"
  on public.calendars for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create policy "Users manage own events"
  on public.events for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create policy "Users manage own preferences"
  on public.user_preferences for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

create policy "Users manage own device tokens"
  on public.device_tokens for all
  using (auth.uid() = user_id)
  with check (auth.uid() = user_id);

-- ============================================================================
-- 7. Realtime Publication
-- ============================================================================
alter publication supabase_realtime add table public.calendars;
alter publication supabase_realtime add table public.events;
alter publication supabase_realtime add table public.user_preferences;
