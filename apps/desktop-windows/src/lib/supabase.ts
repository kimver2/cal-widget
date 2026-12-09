import { createClient, type RealtimeChannel, type SupabaseClient } from '@supabase/supabase-js';
import type {
  Calendar,
  CalendarDayHighlight,
  CalendarEvent,
  CalendarMember,
  EventAttachment,
  UserPreferences,
} from '@cal-widget/shared';

const supabaseUrl = import.meta.env.VITE_SUPABASE_URL as string | undefined;
const supabaseAnonKey = import.meta.env.VITE_SUPABASE_ANON_KEY as string | undefined;

export const supabase: SupabaseClient | null =
  supabaseUrl && supabaseAnonKey
    ? createClient(supabaseUrl, supabaseAnonKey, {
        auth: {
          persistSession: true,
          autoRefreshToken: true,
        },
      })
    : null;

export async function signInWithEmail(email: string, password: string) {
  if (!supabase) throw new Error('Supabase environment variables are not configured.');
  return supabase.auth.signInWithPassword({ email, password });
}

export async function signUpWithEmail(email: string, password: string) {
  if (!supabase) throw new Error('Supabase environment variables are not configured.');
  return supabase.auth.signUp({ email, password });
}

export async function signInWithGoogle() {
  if (!supabase) throw new Error('Supabase environment variables are not configured.');
  return supabase.auth.signInWithOAuth({
    provider: 'google',
    options: {
      redirectTo: window.location.origin,
    },
  });
}

export async function signOut() {
  if (!supabase) return;
  await supabase.auth.signOut();
}

export async function fetchEventsDelta(
  _userId: string,
  sinceIso?: string
): Promise<CalendarEvent[]> {
  if (!supabase) return [];
  let query = supabase.from('events').select('*');
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('updated_at', { ascending: true });
  if (error) throw error;
  return (data ?? []) as CalendarEvent[];
}

export async function fetchCalendarsDelta(
  _userId: string,
  sinceIso?: string
): Promise<Calendar[]> {
  if (!supabase) return [];
  let query = supabase.from('calendars').select('*');
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('sort_order', { ascending: true });
  if (error) throw error;
  return (data ?? []) as Calendar[];
}

export async function upsertCalendar(calendar: Calendar): Promise<Calendar> {
  if (!supabase) return calendar;
  const { data, error } = await supabase
    .from('calendars')
    .upsert(calendar, { onConflict: 'id' })
    .select()
    .single();
  if (error) throw error;
  return data as Calendar;
}

export async function ensureDefaultPersonalCalendar(userId: string): Promise<Calendar | null> {
  if (!supabase) return null;
  const { data: existing, error: fetchErr } = await supabase
    .from('calendars')
    .select('*')
    .is('deleted_at', null)
    .order('sort_order', { ascending: true })
    .limit(1);
  if (fetchErr) throw fetchErr;
  if (existing && existing.length > 0) {
    return existing[0] as Calendar;
  }

  const now = new Date().toISOString();
  const created: Calendar = {
    id: crypto.randomUUID(),
    user_id: userId,
    name: '내 일정',
    color: '#4F8EF7',
    kind: 'personal',
    is_default: true,
    is_visible: true,
    sort_order: 0,
    created_at: now,
    updated_at: now,
    deleted_at: null,
  };
  return upsertCalendar(created);
}

export async function fetchEventsForCalendar(calendarId: string): Promise<CalendarEvent[]> {
  if (!supabase) return [];
  const { data, error } = await supabase
    .from('events')
    .select('*')
    .eq('calendar_id', calendarId)
    .order('updated_at', { ascending: true });
  if (error) throw error;
  return (data ?? []) as CalendarEvent[];
}

export async function fetchUserPreferences(userId: string): Promise<UserPreferences | null> {
  if (!supabase) return null;
  const { data, error } = await supabase
    .from('user_preferences')
    .select('*')
    .eq('user_id', userId)
    .maybeSingle();
  if (error) throw error;
  return (data as UserPreferences | null) ?? null;
}

export async function fetchCalendarMembersDelta(sinceIso?: string): Promise<CalendarMember[]> {
  if (!supabase) return [];
  let query = supabase.from('calendar_members').select('*');
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('sort_order', { ascending: true });
  if (error) throw error;
  return (data ?? []) as CalendarMember[];
}

export async function fetchDayHighlightsDelta(sinceIso?: string): Promise<CalendarDayHighlight[]> {
  if (!supabase) return [];
  let query = supabase.from('calendar_day_highlights').select('*');
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('updated_at', { ascending: true });
  if (error) throw error;
  return (data ?? []) as CalendarDayHighlight[];
}

export async function fetchAttachmentsDelta(sinceIso?: string): Promise<EventAttachment[]> {
  if (!supabase) return [];
  let query = supabase.from('event_attachments').select('*');
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('updated_at', { ascending: true });
  if (error) throw error;
  return (data ?? []) as EventAttachment[];
}

export async function upsertEvent(event: CalendarEvent): Promise<CalendarEvent> {
  if (!supabase) return event;
  const { data, error } = await supabase
    .from('events')
    .upsert(event, { onConflict: 'id' })
    .select()
    .single();
  if (error) throw error;
  return data as CalendarEvent;
}

export async function upsertPreferences(prefs: UserPreferences): Promise<void> {
  if (!supabase) return;
  const { error } = await supabase.from('user_preferences').upsert(prefs, { onConflict: 'user_id' });
  if (error) throw error;
}

export async function upsertDayHighlight(
  highlight: CalendarDayHighlight
): Promise<CalendarDayHighlight> {
  if (!supabase) return highlight;
  const payload = {
    calendar_id: highlight.calendar_id,
    date_key: highlight.date_key,
    bg_color: highlight.bg_color,
    updated_by: highlight.updated_by,
    deleted_at: highlight.deleted_at,
  };
  const { data, error } = await supabase
    .from('calendar_day_highlights')
    .upsert(payload, { onConflict: 'calendar_id,date_key' })
    .select()
    .single();
  if (error) throw error;
  return data as CalendarDayHighlight;
}

export async function updateCalendarMemberDisplay(
  member: Pick<
    CalendarMember,
    'id' | 'is_visible' | 'color_override' | 'sort_order' | 'notify_on_change'
  >
): Promise<CalendarMember | null> {
  if (!supabase) return null;
  const { data, error } = await supabase
    .from('calendar_members')
    .update({
      is_visible: member.is_visible,
      color_override: member.color_override,
      sort_order: member.sort_order,
      notify_on_change: member.notify_on_change,
    })
    .eq('id', member.id)
    .select()
    .single();
  if (error) throw error;
  return data as CalendarMember;
}

export function subscribeRealtimeSync(
  userId: string,
  callbacks: {
    onEventChange: (record: CalendarEvent) => void;
    onCalendarChange: (record: Calendar) => void;
    onPreferencesChange: (record: UserPreferences) => void;
    onMemberChange?: (record: CalendarMember) => void;
    onDayHighlightChange?: (record: CalendarDayHighlight) => void;
    onAttachmentChange?: (record: EventAttachment) => void;
  }
): RealtimeChannel | null {
  if (!supabase) return null;

  let channel = supabase
    .channel(`cal-sync-${userId}`)
    .on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'events' },
      (payload) => {
        if (payload.new) callbacks.onEventChange(payload.new as CalendarEvent);
      }
    )
    .on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'calendars' },
      (payload) => {
        if (payload.new) callbacks.onCalendarChange(payload.new as Calendar);
      }
    )
    .on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'user_preferences', filter: `user_id=eq.${userId}` },
      (payload) => {
        if (payload.new) callbacks.onPreferencesChange(payload.new as UserPreferences);
      }
    );

  if (callbacks.onMemberChange) {
    const cb = callbacks.onMemberChange;
    channel = channel.on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'calendar_members' },
      (payload) => {
        if (payload.new) cb(payload.new as CalendarMember);
      }
    );
  }

  if (callbacks.onDayHighlightChange) {
    const cb = callbacks.onDayHighlightChange;
    channel = channel.on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'calendar_day_highlights' },
      (payload) => {
        if (payload.new) cb(payload.new as CalendarDayHighlight);
      }
    );
  }

  if (callbacks.onAttachmentChange) {
    const cb = callbacks.onAttachmentChange;
    channel = channel.on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'event_attachments' },
      (payload) => {
        if (payload.new) cb(payload.new as EventAttachment);
      }
    );
  }

  return channel.subscribe();
}
