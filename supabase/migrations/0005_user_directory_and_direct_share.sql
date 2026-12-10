-- Migration 0005: Registered User Directory & Direct Member Share RPC
-- Supports listing registered CalWidget users and adding them directly
-- to a calendar by its owner without manual token copy/paste.

-- 1. Ensure Google/OAuth & Email users always have up-to-date profiles
create or replace function public.handle_new_user_profile()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_display_name text;
begin
  v_display_name := coalesce(
    nullif(new.raw_user_meta_data->>'full_name', ''),
    nullif(new.raw_user_meta_data->>'name', ''),
    split_part(coalesce(new.email, ''), '@', 1)
  );

  insert into public.profiles (id, email, display_name, avatar_url)
  values (
    new.id,
    new.email,
    coalesce(v_display_name, ''),
    coalesce(new.raw_user_meta_data->>'avatar_url', new.raw_user_meta_data->>'picture')
  )
  on conflict (id) do update
    set email = coalesce(excluded.email, public.profiles.email),
        display_name = case
          when coalesce(public.profiles.display_name, '') = '' then excluded.display_name
          else public.profiles.display_name
        end,
        avatar_url = coalesce(public.profiles.avatar_url, excluded.avatar_url),
        updated_at = now();

  return new;
end;
$$;

-- Backfill any existing auth.users missing from public.profiles
insert into public.profiles (id, email, display_name, avatar_url)
select
  u.id,
  u.email,
  coalesce(
    nullif(u.raw_user_meta_data->>'full_name', ''),
    nullif(u.raw_user_meta_data->>'name', ''),
    split_part(coalesce(u.email, ''), '@', 1),
    ''
  ),
  coalesce(u.raw_user_meta_data->>'avatar_url', u.raw_user_meta_data->>'picture')
from auth.users u
on conflict (id) do update
  set email = coalesce(excluded.email, public.profiles.email),
      display_name = case
        when coalesce(public.profiles.display_name, '') = '' then excluded.display_name
        else public.profiles.display_name
      end,
      avatar_url = coalesce(public.profiles.avatar_url, excluded.avatar_url);

-- 2. List registered users (authenticated users only)
create or replace function public.list_registered_users()
returns table (
  id uuid,
  display_name text,
  email text,
  avatar_url text
)
language plpgsql
security definer
stable
set search_path = public
as $$
begin
  if auth.uid() is null then
    return;
  end if;

  return query
  select
    p.id,
    p.display_name,
    p.email,
    p.avatar_url
  from public.profiles p
  order by
    case when coalesce(p.display_name, '') = '' then 1 else 0 end,
    lower(coalesce(p.display_name, '')),
    lower(coalesce(p.email, ''))
  limit 100;
end;
$$;

revoke all on function public.list_registered_users() from public, anon;
grant execute on function public.list_registered_users() to authenticated;

-- 3. Directly add or reactivate a registered user as a calendar member (owner only)
create or replace function public.add_calendar_member_direct(
  p_calendar_id uuid,
  p_target_user_id uuid,
  p_role text default 'editor'
)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
  v_cal_deleted timestamptz;
  v_member_id uuid;
begin
  if v_uid is null then
    raise exception 'Authentication required';
  end if;

  if p_role not in ('editor', 'viewer') then
    raise exception 'Role must be editor or viewer';
  end if;

  if not public.has_calendar_role(p_calendar_id, array['owner']) then
    raise exception 'Only calendar owners can add members directly';
  end if;

  select deleted_at
    into v_cal_deleted
    from public.calendars
   where id = p_calendar_id;

  if not found or v_cal_deleted is not null then
    raise exception 'Target calendar is not available';
  end if;

  if not exists (select 1 from public.profiles where id = p_target_user_id) then
    raise exception 'Target user profile not found';
  end if;

  insert into public.calendar_members (calendar_id, user_id, role, deleted_at)
  values (p_calendar_id, p_target_user_id, p_role, null)
  on conflict (calendar_id, user_id) do update
    set role = case
                 when public.calendar_members.role = 'owner' then 'owner'
                 else excluded.role
               end,
        deleted_at = null,
        updated_at = now()
  returning id into v_member_id;

  return v_member_id;
end;
$$;

revoke all on function public.add_calendar_member_direct(uuid, uuid, text) from public, anon;
grant execute on function public.add_calendar_member_direct(uuid, uuid, text) to authenticated;
