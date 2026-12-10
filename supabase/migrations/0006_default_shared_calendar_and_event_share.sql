-- Migration 0006: Default Personal + Shared Calendars per User & Direct Event Share RPC
-- Every registered user gets both '내 일정' (personal) and '공유 캘린더' (shared),
-- visible by default, and any event can be shared directly into selected users' shared calendars.

-- 1. Idempotent helper to ensure current user has both '내 일정' and '공유 캘린더'
create or replace function public.ensure_user_default_calendars()
returns void
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
begin
  if v_uid is null then
    return;
  end if;

  if not exists (
    select 1 from public.calendars
     where user_id = v_uid
       and kind = 'personal'
       and deleted_at is null
  ) then
    insert into public.calendars (
      user_id, name, color, kind, is_default, is_visible, sort_order
    )
    values (
      v_uid, '내 일정', '#4F8EF7', 'personal', true, true, 0
    );
  end if;

  if not exists (
    select 1 from public.calendars
     where user_id = v_uid
       and kind = 'shared'
       and deleted_at is null
  ) then
    insert into public.calendars (
      user_id, name, color, kind, is_default, is_visible, sort_order
    )
    values (
      v_uid, '공유 캘린더', '#10B981', 'shared', false, true, 1
    );
  end if;
end;
$$;

revoke all on function public.ensure_user_default_calendars() from public, anon;
grant execute on function public.ensure_user_default_calendars() to authenticated;

-- 2. Auto-create both default calendars on new user signup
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

  if not exists (
    select 1 from public.calendars
     where user_id = new.id and kind = 'personal' and deleted_at is null
  ) then
    insert into public.calendars (
      user_id, name, color, kind, is_default, is_visible, sort_order
    )
    values (
      new.id, '내 일정', '#4F8EF7', 'personal', true, true, 0
    );
  end if;

  if not exists (
    select 1 from public.calendars
     where user_id = new.id and kind = 'shared' and deleted_at is null
  ) then
    insert into public.calendars (
      user_id, name, color, kind, is_default, is_visible, sort_order
    )
    values (
      new.id, '공유 캘린더', '#10B981', 'shared', false, true, 1
    );
  end if;

  return new;
end;
$$;

-- Backfill '내 일정' and '공유 캘린더' for all existing users
do $$
declare
  r record;
begin
  for r in select id from auth.users loop
    if not exists (
      select 1 from public.calendars
       where user_id = r.id and kind = 'personal' and deleted_at is null
    ) then
      insert into public.calendars (
        user_id, name, color, kind, is_default, is_visible, sort_order
      )
      values (
        r.id, '내 일정', '#4F8EF7', 'personal', true, true, 0
      );
    end if;

    if not exists (
      select 1 from public.calendars
       where user_id = r.id and kind = 'shared' and deleted_at is null
    ) then
      insert into public.calendars (
        user_id, name, color, kind, is_default, is_visible, sort_order
      )
      values (
        r.id, '공유 캘린더', '#10B981', 'shared', false, true, 1
      );
    end if;
  end loop;
end $$;

-- 3. Allow transaction-local share_event_to_users RPC to insert into recipient's shared calendar
create or replace function public.enforce_event_write_invariants()
returns trigger
language plpgsql
as $$
begin
  if new.recurrence_id is not null then
    if not exists (
      select 1 from public.events p
       where p.id = new.recurrence_id
         and p.calendar_id = new.calendar_id
    ) then
      raise exception 'recurrence_id must reference an event in the same calendar';
    end if;
  end if;

  if tg_op = 'INSERT' then
    new.created_at = now();
    new.updated_at = now();
    new.version = 1;
    if auth.uid() is not null then
      if current_setting('app.calwidget_share_bypass', true) <> 'on' then
        new.user_id = auth.uid();
      end if;
      new.created_by = auth.uid();
      new.updated_by = auth.uid();
    end if;
  elsif tg_op = 'UPDATE' then
    if current_setting('role', true) <> 'service_role'
       and current_setting('app.calwidget_share_bypass', true) <> 'on'
       and new.calendar_id is distinct from old.calendar_id then
      raise exception 'Cannot move an event to a different calendar';
    end if;
    new.user_id = old.user_id;
    new.created_by = old.created_by;
    if auth.uid() is not null then
      new.updated_by = auth.uid();
    end if;
  end if;

  return new;
end;
$$;

-- 4. Directly copy/share an event into selected users' '공유 캘린더'
create or replace function public.share_event_to_users(
  p_event_id uuid,
  p_target_user_ids uuid[]
)
returns integer
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
  v_src public.events%rowtype;
  v_sender_name text;
  v_target_uid uuid;
  v_target_cal_id uuid;
  v_existing_id uuid;
  v_share_tag text;
  v_desc text;
  v_shared_count integer := 0;
begin
  if v_uid is null then
    raise exception 'Authentication required';
  end if;

  select *
    into v_src
    from public.events
   where id = p_event_id
     and deleted_at is null;

  if not found then
    raise exception 'Event not found';
  end if;

  if not public.is_calendar_member(v_src.calendar_id) then
    raise exception 'Not authorized to share this event';
  end if;

  select coalesce(nullif(display_name, ''), nullif(email, ''), '공유 멤버')
    into v_sender_name
    from public.profiles
   where id = v_uid;

  v_sender_name := coalesce(v_sender_name, '공유 멤버');
  v_share_tag := '[공유: ' || v_sender_name || ']';
  if coalesce(v_src.description, '') = '' then
    v_desc := v_share_tag;
  elsif position(v_share_tag in v_src.description) > 0 then
    v_desc := v_src.description;
  else
    v_desc := v_share_tag || E'\n' || v_src.description;
  end if;

  perform set_config('app.calwidget_share_bypass', 'on', true);

  for v_target_uid in
    select distinct x
      from unnest(coalesce(p_target_user_ids, array[]::uuid[])) as x
     where x is not null
       and x <> v_uid
  loop
    if not exists (select 1 from public.profiles where id = v_target_uid) then
      continue;
    end if;

    select id
      into v_target_cal_id
      from public.calendars
     where user_id = v_target_uid
       and kind = 'shared'
       and deleted_at is null
     order by sort_order asc, created_at asc
     limit 1;

    if v_target_cal_id is null then
      insert into public.calendars (
        user_id, name, color, kind, is_default, is_visible, sort_order
      )
      values (
        v_target_uid, '공유 캘린더', '#10B981', 'shared', false, true, 1
      )
      returning id into v_target_cal_id;
    end if;

    select id
      into v_existing_id
      from public.events
     where calendar_id = v_target_cal_id
       and title = v_src.title
       and start_at = v_src.start_at
       and end_at = v_src.end_at
       and deleted_at is null
     limit 1;

    if v_existing_id is not null then
      update public.events
         set description = v_desc,
             location = v_src.location,
             is_all_day = v_src.is_all_day,
             timezone = v_src.timezone,
             color_override = coalesce(v_src.color_override, '#10B981'),
             reminder_minutes = v_src.reminder_minutes,
             is_lunar = v_src.is_lunar,
             rrule = v_src.rrule
       where id = v_existing_id;
    else
      insert into public.events (
        calendar_id, user_id, title, description, location,
        start_at, end_at, is_all_day, timezone,
        color_override, is_completed, reminder_minutes, is_lunar, rrule,
        created_by, updated_by
      )
      values (
        v_target_cal_id, v_target_uid, v_src.title, v_desc, v_src.location,
        v_src.start_at, v_src.end_at, v_src.is_all_day, v_src.timezone,
        coalesce(v_src.color_override, '#10B981'), false, v_src.reminder_minutes, v_src.is_lunar, v_src.rrule,
        v_uid, v_uid
      );
    end if;

    v_shared_count := v_shared_count + 1;
  end loop;

  return v_shared_count;
end;
$$;

revoke all on function public.share_event_to_users(uuid, uuid[]) from public, anon;
grant execute on function public.share_event_to_users(uuid, uuid[]) to authenticated;
