import { createClient, type RealtimeChannel, type SupabaseClient } from '@supabase/supabase-js';
import type { Calendar, CalendarEvent, UserPreferences } from '@cal-widget/shared';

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
  userId: string,
  sinceIso?: string
): Promise<CalendarEvent[]> {
  if (!supabase) return [];
  let query = supabase.from('events').select('*').eq('user_id', userId);
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('updated_at', { ascending: true });
  if (error) throw error;
  return (data ?? []) as CalendarEvent[];
}

export async function fetchCalendarsDelta(
  userId: string,
  sinceIso?: string
): Promise<Calendar[]> {
  if (!supabase) return [];
  let query = supabase.from('calendars').select('*').eq('user_id', userId);
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('sort_order', { ascending: true });
  if (error) throw error;
  return (data ?? []) as Calendar[];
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

export function subscribeRealtimeSync(
  userId: string,
  callbacks: {
    onEventChange: (record: CalendarEvent) => void;
    onCalendarChange: (record: Calendar) => void;
    onPreferencesChange: (record: UserPreferences) => void;
  }
): RealtimeChannel | null {
  if (!supabase) return null;

  return supabase
    .channel(`cal-sync-${userId}`)
    .on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'events', filter: `user_id=eq.${userId}` },
      (payload) => {
        if (payload.new) callbacks.onEventChange(payload.new as CalendarEvent);
      }
    )
    .on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'calendars', filter: `user_id=eq.${userId}` },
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
    )
    .subscribe();
}
