-- Migration 0002: Database Webhook / pg_net trigger for Android FCM silent push sync
-- Note: pg_net is pre-installed on Supabase hosted projects.
-- Configure app.settings.edge_function_base_url & service_role_key or use Supabase Dashboard Webhooks
-- pointing to /functions/v1/push-sync-notify on INSERT/UPDATE for events, calendars, user_preferences.

create extension if not exists "pg_net";

create or replace function public.notify_push_sync_edge_function()
returns trigger
language plpgsql
security definer
as $$
declare
  edge_url text := current_setting('app.settings.push_sync_url', true);
  service_key text := current_setting('app.settings.service_role_key', true);
  payload jsonb;
begin
  if edge_url is null or edge_url = '' then
    return coalesce(new, old);
  end if;

  payload := jsonb_build_object(
    'type', tg_op,
    'table', tg_table_name,
    'schema', tg_table_schema,
    'record', case when tg_op in ('INSERT', 'UPDATE') then to_jsonb(new) else null end,
    'old_record', case when tg_op in ('UPDATE', 'DELETE') then to_jsonb(old) else null end
  );

  perform net.http_post(
    url := edge_url,
    headers := jsonb_build_object(
      'Content-Type', 'application/json',
      'Authorization', 'Bearer ' || coalesce(service_key, '')
    ),
    body := payload
  );

  return coalesce(new, old);
end;
$$;

drop trigger if exists trg_events_push_sync on public.events;
create trigger trg_events_push_sync
  after insert or update on public.events
  for each row execute function public.notify_push_sync_edge_function();

drop trigger if exists trg_calendars_push_sync on public.calendars;
create trigger trg_calendars_push_sync
  after insert or update on public.calendars
  for each row execute function public.notify_push_sync_edge_function();

drop trigger if exists trg_preferences_push_sync on public.user_preferences;
create trigger trg_preferences_push_sync
  after insert or update on public.user_preferences
  for each row execute function public.notify_push_sync_edge_function();
