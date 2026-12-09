-- Migration 0004: Security Hardening, Column/Cross-Calendar Guards,
--                 Safe Storage UUID Parsing, Single-Use/Bounded Invitations,
--                 Server-Authoritative Timestamps & Shared Calendar Indexes.

-- ============================================================================
-- 1. Prevent calendar_members Privilege Escalation & Cross-Calendar Takeover
--    and allow members to observe their own tombstone rows on removal.
-- ============================================================================
create or replace function public.guard_calendar_members_update()
returns trigger
language plpgsql
security definer
set search_path = public
as $$
declare
  v_other_owners integer;
  v_cal_deleted timestamptz;
begin
  if current_setting('role', true) = 'service_role' then
    return new;
  end if;

  if new.calendar_id is distinct from old.calendar_id
     or new.user_id is distinct from old.user_id then
    raise exception 'Cannot reassign calendar_id or user_id on calendar_members';
  end if;

  if not public.has_calendar_role(old.calendar_id, array['owner']) then
    if new.role is distinct from old.role
       or new.deleted_at is distinct from old.deleted_at then
      raise exception 'Only calendar owners can change role or membership status';
    end if;
  end if;

  if old.role = 'owner' and old.deleted_at is null
     and (new.role <> 'owner' or new.deleted_at is not null) then
    select deleted_at into v_cal_deleted
      from public.calendars
     where id = old.calendar_id;

    if v_cal_deleted is null then
      select count(*) into v_other_owners
        from public.calendar_members
       where calendar_id = old.calendar_id
         and user_id <> old.user_id
         and role = 'owner'
         and deleted_at is null;

      if v_other_owners = 0 then
        raise exception 'Cannot remove or demote the last active owner of a calendar';
      end if;
    end if;
  end if;

  return new;
end;
$$;

drop trigger if exists trg_guard_calendar_members_update on public.calendar_members;
create trigger trg_guard_calendar_members_update
  before update on public.calendar_members
  for each row execute function public.guard_calendar_members_update();

drop policy if exists "Members view co-members" on public.calendar_members;
create policy "Members view co-members"
  on public.calendar_members for select
  using (auth.uid() = user_id or public.is_calendar_member(calendar_id));

drop policy if exists "Members update own display preferences" on public.calendar_members;
create policy "Members update own display preferences"
  on public.calendar_members for update
  using (auth.uid() = user_id and public.is_calendar_member(calendar_id))
  with check (auth.uid() = user_id and public.is_calendar_member(calendar_id));

-- ============================================================================
-- 2. Safe Storage UUID Parsing & Complete Storage Policies (including UPDATE)
-- ============================================================================
create or replace function public.try_parse_uuid(p_text text)
returns uuid
language sql
immutable
strict
as $$
  select case
    when p_text ~ '^[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}$'
      then p_text::uuid
    else null
  end;
$$;

drop policy if exists "Calendar members view media" on storage.objects;
create policy "Calendar members view media"
  on storage.objects for select
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and public.try_parse_uuid((storage.foldername(name))[1]) is not null
    and public.is_calendar_member(public.try_parse_uuid((storage.foldername(name))[1]))
  );

drop policy if exists "Calendar editors upload media" on storage.objects;
create policy "Calendar editors upload media"
  on storage.objects for insert
  to authenticated
  with check (
    bucket_id = 'calendar-media'
    and public.try_parse_uuid((storage.foldername(name))[1]) is not null
    and public.has_calendar_role(public.try_parse_uuid((storage.foldername(name))[1]), array['owner', 'editor'])
  );

drop policy if exists "Calendar editors update media" on storage.objects;
create policy "Calendar editors update media"
  on storage.objects for update
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and public.try_parse_uuid((storage.foldername(name))[1]) is not null
    and public.has_calendar_role(public.try_parse_uuid((storage.foldername(name))[1]), array['owner', 'editor'])
  )
  with check (
    bucket_id = 'calendar-media'
    and public.try_parse_uuid((storage.foldername(name))[1]) is not null
    and public.has_calendar_role(public.try_parse_uuid((storage.foldername(name))[1]), array['owner', 'editor'])
  );

drop policy if exists "Calendar editors delete media" on storage.objects;
create policy "Calendar editors delete media"
  on storage.objects for delete
  to authenticated
  using (
    bucket_id = 'calendar-media'
    and public.try_parse_uuid((storage.foldername(name))[1]) is not null
    and public.has_calendar_role(public.try_parse_uuid((storage.foldername(name))[1]), array['owner', 'editor'])
  );

-- ============================================================================
-- 3. Harden Invitations (Replay / Owner Demotion) & Add Pending Invites RPC
-- ============================================================================
alter table public.calendar_invitations
  add column if not exists max_uses integer not null default 1 check (max_uses >= 1),
  add column if not exists use_count integer not null default 0 check (use_count >= 0);

create or replace function public.accept_calendar_invitation(p_token text)
returns uuid
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
  v_user_email text;
  v_email_confirmed timestamptz;
  v_inv public.calendar_invitations%rowtype;
  v_cal_deleted timestamptz;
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
     and use_count < max_uses
   for update;

  if not found then
    raise exception 'Invalid, expired, or already used invitation token';
  end if;

  select deleted_at
    into v_cal_deleted
    from public.calendars
   where id = v_inv.calendar_id;

  if not found or v_cal_deleted is not null then
    raise exception 'Target calendar is no longer available';
  end if;

  if v_inv.invited_email is not null then
    select lower(email), email_confirmed_at
      into v_user_email, v_email_confirmed
      from auth.users
     where id = v_uid;

    if v_email_confirmed is null then
      raise exception 'Verified email is required to accept email invitations';
    end if;
    if v_user_email is null or v_user_email <> lower(v_inv.invited_email) then
      raise exception 'Invitation email does not match current user';
    end if;
  end if;

  insert into public.calendar_members (calendar_id, user_id, role, deleted_at)
  values (v_inv.calendar_id, v_uid, v_inv.role, null)
  on conflict (calendar_id, user_id) do update
    set role = case
                 when public.calendar_members.role = 'owner' then 'owner'
                 else excluded.role
               end,
        deleted_at = null,
        updated_at = now();

  update public.calendar_invitations
     set use_count = use_count + 1,
         accepted_by = v_uid,
         accepted_at = now()
   where id = v_inv.id;

  return v_inv.calendar_id;
end;
$$;

create or replace function public.list_my_pending_invitations()
returns table (
  id uuid,
  calendar_id uuid,
  calendar_name text,
  calendar_kind text,
  inviter_name text,
  role text,
  invite_token text,
  expires_at timestamptz
)
language plpgsql
security definer
set search_path = public
as $$
declare
  v_uid uuid := auth.uid();
  v_email text;
  v_confirmed timestamptz;
begin
  if v_uid is null then
    return;
  end if;

  select lower(u.email), u.email_confirmed_at
    into v_email, v_confirmed
    from auth.users u
   where u.id = v_uid;

  if v_email is null or v_confirmed is null then
    return;
  end if;

  return query
  select
    ci.id,
    ci.calendar_id,
    c.name as calendar_name,
    c.kind as calendar_kind,
    coalesce(nullif(p.display_name, ''), '가족 멤버') as inviter_name,
    ci.role,
    ci.invite_token,
    ci.expires_at
  from public.calendar_invitations ci
  join public.calendars c on c.id = ci.calendar_id
  left join public.profiles p on p.id = ci.invited_by
  where ci.invited_email is not null
    and lower(ci.invited_email) = v_email
    and ci.revoked_at is null
    and ci.expires_at > now()
    and ci.use_count < ci.max_uses
    and c.deleted_at is null
  order by ci.created_at desc;
end;
$$;

-- ============================================================================
-- 4. Server-Authoritative Timestamps/Authors & Cross-Calendar Guards
-- ============================================================================
create or replace function public.enforce_insert_timestamps()
returns trigger
language plpgsql
as $$
begin
  new.created_at = now();
  new.updated_at = now();
  return new;
end;
$$;

drop trigger if exists trg_calendars_insert_timestamps on public.calendars;
create trigger trg_calendars_insert_timestamps
  before insert on public.calendars
  for each row execute function public.enforce_insert_timestamps();

drop trigger if exists trg_calendar_members_insert_timestamps on public.calendar_members;
create trigger trg_calendar_members_insert_timestamps
  before insert on public.calendar_members
  for each row execute function public.enforce_insert_timestamps();

drop trigger if exists trg_day_highlights_insert_timestamps on public.calendar_day_highlights;
create trigger trg_day_highlights_insert_timestamps
  before insert on public.calendar_day_highlights
  for each row execute function public.enforce_insert_timestamps();

create or replace function public.guard_day_highlight_update()
returns trigger
language plpgsql
as $$
begin
  if current_setting('role', true) <> 'service_role'
     and new.calendar_id is distinct from old.calendar_id then
    raise exception 'Cannot move day highlight across calendars';
  end if;
  if auth.uid() is not null then
    new.updated_by = auth.uid();
  end if;
  return new;
end;
$$;

drop trigger if exists trg_guard_day_highlight_update on public.calendar_day_highlights;
create trigger trg_guard_day_highlight_update
  before update on public.calendar_day_highlights
  for each row execute function public.guard_day_highlight_update();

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
      new.user_id = auth.uid();
      new.created_by = auth.uid();
      new.updated_by = auth.uid();
    end if;
  elsif tg_op = 'UPDATE' then
    if current_setting('role', true) <> 'service_role'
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

drop trigger if exists trg_enforce_event_write_invariants on public.events;
create trigger trg_enforce_event_write_invariants
  before insert or update on public.events
  for each row execute function public.enforce_event_write_invariants();

create or replace function public.enforce_attachment_write_invariants()
returns trigger
language plpgsql
as $$
begin
  if not exists (
    select 1 from public.events e
     where e.id = new.event_id
       and e.calendar_id = new.calendar_id
  ) then
    raise exception 'Attachment event_id must belong to the same calendar_id';
  end if;

  if new.kind = 'photo' and new.storage_path is not null then
    if new.storage_path not like (new.calendar_id::text || '/%') then
      raise exception 'Photo storage_path must be scoped under its calendar_id folder';
    end if;
  end if;

  if tg_op = 'INSERT' then
    new.created_at = now();
    new.updated_at = now();
    if auth.uid() is not null then
      new.uploaded_by = auth.uid();
    end if;
  elsif tg_op = 'UPDATE' then
    if current_setting('role', true) <> 'service_role' then
      if new.calendar_id is distinct from old.calendar_id
         or new.event_id is distinct from old.event_id
         or new.uploaded_by is distinct from old.uploaded_by then
        raise exception 'Cannot reassign attachment calendar_id, event_id, or uploaded_by';
      end if;
    end if;
  end if;

  return new;
end;
$$;

drop trigger if exists trg_enforce_attachment_write_invariants on public.event_attachments;
create trigger trg_enforce_attachment_write_invariants
  before insert or update on public.event_attachments
  for each row execute function public.enforce_attachment_write_invariants();

-- ============================================================================
-- 5. Input Validation CHECK Constraints (Idempotent)
-- ============================================================================
do $$
begin
  if not exists (select 1 from pg_constraint where conname = 'chk_events_lat_range') then
    alter table public.events
      add constraint chk_events_lat_range
      check (location_lat is null or (location_lat between -90 and 90));
  end if;

  if not exists (select 1 from pg_constraint where conname = 'chk_events_lng_range') then
    alter table public.events
      add constraint chk_events_lng_range
      check (location_lng is null or (location_lng between -180 and 180));
  end if;

  if not exists (select 1 from pg_constraint where conname = 'chk_events_location_url_scheme') then
    alter table public.events
      add constraint chk_events_location_url_scheme
      check (location_url is null or location_url ~* '^https?://');
  end if;

  if not exists (select 1 from pg_constraint where conname = 'chk_attachments_file_size') then
    alter table public.event_attachments
      add constraint chk_attachments_file_size
      check (file_size_bytes is null or file_size_bytes >= 0);
  end if;

  if not exists (select 1 from pg_constraint where conname = 'chk_attachments_payload') then
    alter table public.event_attachments
      add constraint chk_attachments_payload
      check (
        (kind = 'photo' and (storage_path is not null or deleted_at is not null))
        or (kind <> 'photo' and external_url is not null and external_url ~* '^https?://')
      );
  end if;
end $$;

-- ============================================================================
-- 6. Shared-Calendar Indexes & Safe User-Deletion FKs (ON DELETE SET NULL)
-- ============================================================================
create index if not exists idx_events_calendar_updated
  on public.events (calendar_id, updated_at);

create index if not exists idx_events_calendar_range
  on public.events (calendar_id, start_at, end_at)
  where deleted_at is null;

do $$
declare
  r record;
begin
  for r in
    select conname, conrelid::regclass as tbl, a.attname as col
      from pg_constraint c
      join pg_attribute a on a.attrelid = c.conrelid and a.attnum = any(c.conkey)
     where c.contype = 'f'
       and c.confrelid = 'auth.users'::regclass
       and (
         (c.conrelid = 'public.calendar_invitations'::regclass and a.attname = 'accepted_by')
         or (c.conrelid = 'public.events'::regclass and a.attname in ('created_by', 'updated_by'))
         or (c.conrelid = 'public.calendar_day_highlights'::regclass and a.attname = 'updated_by')
       )
  loop
    execute format('alter table %s drop constraint %I', r.tbl, r.conname);
    execute format(
      'alter table %s add constraint %I foreign key (%I) references auth.users(id) on delete set null',
      r.tbl, r.conname, r.col
    );
  end loop;
end $$;

-- ============================================================================
-- 7. Harden pg_net Push Sync Trigger (search_path + Minimal Metadata + Secret)
-- ============================================================================
create or replace function public.notify_push_sync_edge_function()
returns trigger
language plpgsql
security definer
set search_path = public, net
as $$
declare
  edge_url text := current_setting('app.settings.push_sync_url', true);
  service_key text := current_setting('app.settings.service_role_key', true);
  internal_secret text := current_setting('app.settings.push_sync_secret', true);
  v_new jsonb;
  v_old jsonb;
  payload jsonb;
begin
  if edge_url is null or edge_url = '' then
    return coalesce(new, old);
  end if;

  if tg_op in ('INSERT', 'UPDATE') then
    v_new := jsonb_strip_nulls(jsonb_build_object(
      'id', to_jsonb(new)->'id',
      'calendar_id', to_jsonb(new)->'calendar_id',
      'user_id', to_jsonb(new)->'user_id',
      'updated_at', to_jsonb(new)->'updated_at'
    ));
  end if;

  if tg_op in ('UPDATE', 'DELETE') then
    v_old := jsonb_strip_nulls(jsonb_build_object(
      'id', to_jsonb(old)->'id',
      'calendar_id', to_jsonb(old)->'calendar_id',
      'user_id', to_jsonb(old)->'user_id'
    ));
  end if;

  payload := jsonb_build_object(
    'type', tg_op,
    'table', tg_table_name,
    'schema', tg_table_schema,
    'record', v_new,
    'old_record', v_old
  );

  perform net.http_post(
    url := edge_url,
    headers := jsonb_strip_nulls(jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', case when coalesce(service_key, '') <> '' then 'Bearer ' || service_key else null end,
      'x-calwidget-internal-secret', nullif(internal_secret, '')
    )),
    body := payload
  );

  return coalesce(new, old);
end;
$$;
