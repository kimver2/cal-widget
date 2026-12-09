-- Migration 0003: Family/Shared Calendars, Profiles, Invitations,
--                 Location/Map fields, Reminders, Lunar flag,
--                 DesktopCal Day Highlights, Private Storage Attachments & TTL Expiry.

-- ============================================================================
-- 1. User Profiles (for shared calendar member display & author attribution)
-- ============================================================================
create table if not exists public.profiles (
  id uuid primary key references auth.users(id) on delete cascade,
  email text,
  display_name text not null default '',
  avatar_url text,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);

drop trigger if exists trg_profiles_updated_at on public.profiles;
create trigger trg_profiles_updated_at
  before update on public.profiles
  for each row execute function public.handle_updated_at();

create or replace function public.handle_new_user_profile()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  insert into public.profiles (id, email, display_name, avatar_url)
  values (
    new.id,
    new.email,
    coalesce(new.raw_user_meta_data->>'full_name', split_part(coalesce(new.email, ''), '@', 1)),
    new.raw_user_meta_data->>'avatar_url'
  )
  on conflict (id) do nothing;
  return new;
end;
$$;

drop trigger if exists trg_auth_user_created_profile on auth.users;
create trigger trg_auth_user_created_profile
  after insert on auth.users
  for each row execute function public.handle_new_user_profile();

-- ============================================================================
-- 2. Extend Calendars & Add Calendar Members / Invitations
-- ============================================================================
alter table public.calendars
  add column if not exists kind text not null default 'personal'
  check (kind in ('personal', 'family', 'shared'));

create table if not exists public.calendar_members (
  id uuid primary key default gen_random_uuid(),
  calendar_id uuid not null references public.calendars(id) on delete cascade,
  user_id uuid not null references auth.users(id) on delete cascade,
  role text not null default 'viewer' check (role in ('owner', 'editor', 'viewer')),
  is_visible boolean not null default true,
  color_override text,
  sort_order integer not null default 0,
  notify_on_change boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  unique (calendar_id, user_id)
);

create index if not exists idx_calendar_members_user_updated
  on public.calendar_members (user_id, updated_at);

create index if not exists idx_calendar_members_calendar_active
  on public.calendar_members (calendar_id)
  where deleted_at is null;

drop trigger if exists trg_calendar_members_updated_at on public.calendar_members;
create trigger trg_calendar_members_updated_at
  before update on public.calendar_members
  for each row execute function public.handle_updated_at();

create or replace function public.handle_calendar_owner_membership()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
begin
  insert into public.calendar_members (
    calendar_id,
    user_id,
    role,
    is_visible,
    sort_order
  )
  values (
    new.id,
    new.user_id,
    'owner',
    new.is_visible,
    new.sort_order
  )
  on conflict (calendar_id, user_id) do nothing;
  return new;
end;
$$;

drop trigger if exists trg_calendar_owner_membership on public.calendars;
create trigger trg_calendar_owner_membership
  after insert on public.calendars
  for each row execute function public.handle_calendar_owner_membership();

-- Backfill existing calendars into calendar_members
insert into public.calendar_members (calendar_id, user_id, role, is_visible, sort_order)
select id, user_id, 'owner', is_visible, sort_order
from public.calendars
on conflict (calendar_id, user_id) do nothing;

create table if not exists public.calendar_invitations (
  id uuid primary key default gen_random_uuid(),
  calendar_id uuid not null references public.calendars(id) on delete cascade,
  invited_by uuid not null references auth.users(id) on delete cascade,
  invited_email text,
  invite_token text not null unique default encode(gen_random_bytes(24), 'hex'),
  role text not null default 'editor' check (role in ('editor', 'viewer')),
  expires_at timestamptz not null default (now() + interval '7 days'),
  accepted_by uuid references auth.users(id),
  accepted_at timestamptz,
  revoked_at timestamptz,
  created_at timestamptz not null default now()
);

create index if not exists idx_calendar_invitations_calendar
  on public.calendar_invitations (calendar_id);

create or replace function public.accept_calendar_invitation(p_token text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
  v_user_email text;
  v_inv public.calendar_invitations%rowtype;
begin
  if v_uid is null then
    raise exception 'Authentication required';
  end if;

  select *
    into v_inv
    from public.calendar_invitations
   where invite_token = p_token
     and revoked_at is null
     and expires_at > now()
   limit 1;

  if not found then
    raise exception 'Invalid or expired invitation token';
  end if;

  if v_inv.invited_email is not null then
    select lower(email) into v_user_email from auth.users where id = v_uid;
    if v_user_email is null or v_user_email <> lower(v_inv.invited_email) then
      raise exception 'Invitation email does not match current user';
    end if;
  end if;

  insert into public.calendar_members (calendar_id, user_id, role, deleted_at)
  values (v_inv.calendar_id, v_uid, v_inv.role, null)
  on conflict (calendar_id, user_id) do update
    set role = excluded.role,
        deleted_at = null,
        updated_at = now();

  update public.calendar_invitations
     set accepted_by = v_uid,
         accepted_at = now()
   where id = v_inv.id;

  return v_inv.calendar_id;
end;
$$;

-- ============================================================================
-- 3. Extend Events (Location/Map, Reminders, Lunar, Author Attribution)
-- ============================================================================
alter table public.events
  add column if not exists location_address text,
  add column if not exists location_lat double precision,
  add column if not exists location_lng double precision,
  add column if not exists location_url text,
  add column if not exists reminder_minutes integer[] not null default '{}',
  add column if not exists is_lunar boolean not null default false,
  add column if not exists created_by uuid references auth.users(id),
  add column if not exists updated_by uuid references auth.users(id);

update public.events
   set created_by = coalesce(created_by, user_id),
       updated_by = coalesce(updated_by, user_id)
 where created_by is null or updated_by is null;

-- ============================================================================
-- 4. DesktopCal Day Highlights (Per-date cell background color)
-- ============================================================================
create table if not exists public.calendar_day_highlights (
  id uuid primary key default gen_random_uuid(),
  calendar_id uuid not null references public.calendars(id) on delete cascade,
  date_key text not null check (date_key ~ '^\d{4}-\d{2}-\d{2}$'),
  bg_color text not null,
  updated_by uuid references auth.users(id),
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz,
  unique (calendar_id, date_key)
);

create index if not exists idx_calendar_day_highlights_cal_updated
  on public.calendar_day_highlights (calendar_id, updated_at);

drop trigger if exists trg_calendar_day_highlights_updated_at on public.calendar_day_highlights;
create trigger trg_calendar_day_highlights_updated_at
  before update on public.calendar_day_highlights
  for each row execute function public.handle_updated_at();

-- ============================================================================
-- 5. Event Attachments (Private Storage Photos + Google Photos/Drive Links)
-- ============================================================================
create table if not exists public.event_attachments (
  id uuid primary key default gen_random_uuid(),
  event_id uuid not null references public.events(id) on delete cascade,
  calendar_id uuid not null references public.calendars(id) on delete cascade,
  uploaded_by uuid not null references auth.users(id) on delete cascade,
  kind text not null check (kind in ('photo', 'google_photos_link', 'google_drive_link', 'external_link')),
  storage_path text,
  external_url text,
  title text,
  mime_type text,
  file_size_bytes integer,
  expires_at timestamptz,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now(),
  deleted_at timestamptz
);

create index if not exists idx_event_attachments_event_active
  on public.event_attachments (event_id)
  where deleted_at is null;

create index if not exists idx_event_attachments_cal_updated
  on public.event_attachments (calendar_id, updated_at);

create index if not exists idx_event_attachments_expires
  on public.event_attachments (expires_at)
  where deleted_at is null and expires_at is not null;

drop trigger if exists trg_event_attachments_updated_at on public.event_attachments;
create trigger trg_event_attachments_updated_at
  before update on public.event_attachments
  for each row execute function public.handle_updated_at();

-- ============================================================================
-- 6. Extend User Preferences (Korean Holidays & Photo Retention TTL)
-- ============================================================================
alter table public.user_preferences
  add column if not exists show_holidays boolean not null default true,
  add column if not exists photo_retention_days integer not null default 90
  check (photo_retention_days in (0, 30, 90, 180, 365));

-- ============================================================================
-- 7. Security Definer RLS Helpers & Updated Membership Policies
-- ============================================================================
create or replace function public.is_calendar_member(p_calendar_id uuid)
returns boolean
language sql
security definer
stable
set search_path = public
as $$
  select exists (
    select 1
      from public.calendar_members
     where calendar_id = p_calendar_id
       and user_id = auth.uid()
       and deleted_at is null
  );
$$;

create or replace function public.has_calendar_role(p_calendar_id uuid, p_roles text[])
returns boolean
language sql
security definer
stable
set search_path = public
as $$
  select exists (
    select 1
      from public.calendar_members
     where calendar_id = p_calendar_id
       and user_id = auth.uid()
       and deleted_at is null
       and role = any(p_roles)
  );
$$;

-- Replace legacy single-user policies on calendars & events
drop policy if exists "Users manage own calendars" on public.calendars;
create policy "Members view calendars"
  on public.calendars for select
  using (public.is_calendar_member(id) or auth.uid() = user_id);

create policy "Users create own calendars"
  on public.calendars for insert
  with check (auth.uid() = user_id);

create policy "Owners update calendars"
  on public.calendars for update
  using (public.has_calendar_role(id, array['owner']))
  with check (public.has_calendar_role(id, array['owner']));

drop policy if exists "Users manage own events" on public.events;
create policy "Members view calendar events"
  on public.events for select
  using (public.is_calendar_member(calendar_id));

create policy "Editors insert calendar events"
  on public.events for insert
  with check (public.has_calendar_role(calendar_id, array['owner', 'editor']));

create policy "Editors update calendar events"
  on public.events for update
  using (public.has_calendar_role(calendar_id, array['owner', 'editor']))
  with check (public.has_calendar_role(calendar_id, array['owner', 'editor']));

-- Enable RLS on new tables
alter table public.profiles enable row level security;
alter table public.calendar_members enable row level security;
alter table public.calendar_invitations enable row level security;
alter table public.calendar_day_highlights enable row level security;
alter table public.event_attachments enable row level security;

create policy "Users view own or co-member profiles"
  on public.profiles for select
  using (
    auth.uid() = id
    or exists (
      select 1
        from public.calendar_members m1
        join public.calendar_members m2 on m1.calendar_id = m2.calendar_id
       where m1.user_id = auth.uid()
         and m2.user_id = profiles.id
         and m1.deleted_at is null
         and m2.deleted_at is null
    )
  );

create policy "Users update own profile"
  on public.profiles for update
  using (auth.uid() = id)
  with check (auth.uid() = id);

create policy "Members view co-members"
  on public.calendar_members for select
  using (public.is_calendar_member(calendar_id));

create policy "Members update own display preferences"
  on public.calendar_members for update
  using (auth.uid() = user_id and public.is_calendar_member(calendar_id))
  with check (auth.uid() = user_id);

create policy "Owners insert calendar members"
  on public.calendar_members for insert
  with check (public.has_calendar_role(calendar_id, array['owner']));

create policy "Owners update calendar members"
  on public.calendar_members for update
  using (public.has_calendar_role(calendar_id, array['owner']))
  with check (public.has_calendar_role(calendar_id, array['owner']));

create policy "Owners manage calendar invitations"
  on public.calendar_invitations for all
  using (public.has_calendar_role(calendar_id, array['owner']))
  with check (public.has_calendar_role(calendar_id, array['owner']));

create policy "Members view day highlights"
  on public.calendar_day_highlights for select
  using (public.is_calendar_member(calendar_id));

create policy "Editors insert day highlights"
  on public.calendar_day_highlights for insert
  with check (public.has_calendar_role(calendar_id, array['owner', 'editor']));

create policy "Editors update day highlights"
  on public.calendar_day_highlights for update
  using (public.has_calendar_role(calendar_id, array['owner', 'editor']))
  with check (public.has_calendar_role(calendar_id, array['owner', 'editor']));

create policy "Members view event attachments"
  on public.event_attachments for select
  using (public.is_calendar_member(calendar_id));

create policy "Editors insert event attachments"
  on public.event_attachments for insert
  with check (public.has_calendar_role(calendar_id, array['owner', 'editor']));

create policy "Editors update event attachments"
  on public.event_attachments for update
  using (public.has_calendar_role(calendar_id, array['owner', 'editor']))
  with check (public.has_calendar_role(calendar_id, array['owner', 'editor']));

-- ============================================================================
-- 8. Private Storage Bucket 'calendar-media' & RLS
-- ============================================================================
insert into storage.buckets (id, name, public)
values ('calendar-media', 'calendar-media', false)
on conflict (id) do nothing;

drop policy if exists "Calendar members view media" on storage.objects;
create policy "Calendar members view media"
  on storage.objects for select
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and public.is_calendar_member((storage.foldername(name))[1]::uuid)
  );

drop policy if exists "Calendar editors upload media" on storage.objects;
create policy "Calendar editors upload media"
  on storage.objects for insert
  to authenticated
  with check (
    bucket_id = 'calendar-media'
    and public.has_calendar_role((storage.foldername(name))[1]::uuid, array['owner', 'editor'])
  );

drop policy if exists "Calendar editors delete media" on storage.objects;
create policy "Calendar editors delete media"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and public.has_calendar_role((storage.foldername(name))[1]::uuid, array['owner', 'editor'])
  );

-- ============================================================================
-- 9. Realtime Publication & Push Sync Triggers
-- ============================================================================
alter publication supabase_realtime add table public.calendar_members;
alter publication supabase_realtime add table public.calendar_day_highlights;
alter publication supabase_realtime add table public.event_attachments;

drop trigger if exists trg_calendar_members_push_sync on public.calendar_members;
create trigger trg_calendar_members_push_sync
  after insert or update on public.calendar_members
  for each row execute function public.notify_push_sync_edge_function();

drop trigger if exists trg_day_highlights_push_sync on public.calendar_day_highlights;
create trigger trg_day_highlights_push_sync
  after insert or update on public.calendar_day_highlights
  for each row execute function public.notify_push_sync_edge_function();

drop trigger if exists trg_attachments_push_sync on public.event_attachments;
create trigger trg_attachments_push_sync
  after insert or update on public.event_attachments
  for each row execute function public.notify_push_sync_edge_function();
