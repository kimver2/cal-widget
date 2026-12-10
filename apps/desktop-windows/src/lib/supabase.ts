import { createClient, type RealtimeChannel, type SupabaseClient } from '@supabase/supabase-js';
import {
  buildPhotoStoragePath,
  classifyAttachmentUrl,
  computeAttachmentExpiryIso,
  type BabyLog,
  type BabyProfile,
  type Calendar,
  type CalendarDayHighlight,
  type CalendarEvent,
  type CalendarInvitation,
  type CalendarMember,
  type CalendarRole,
  type EventAttachment,
  type Profile,
  type UserPreferences,
} from '@cal-widget/shared';

export interface PendingInvitationItem {
  id: string;
  calendar_id: string;
  calendar_name: string;
  calendar_kind: string;
  inviter_name: string;
  role: Exclude<CalendarRole, 'owner'>;
  invite_token: string;
  expires_at: string;
}

const supabaseUrl = import.meta.env.VITE_SUPABASE_URL as string | undefined;
const supabaseAnonKey = import.meta.env.VITE_SUPABASE_ANON_KEY as string | undefined;

export const supabase: SupabaseClient | null =
  supabaseUrl && supabaseAnonKey
    ? createClient(supabaseUrl, supabaseAnonKey, {
        auth: {
          persistSession: true,
          autoRefreshToken: true,
          detectSessionInUrl: true,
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

export async function softDeleteCalendar(calendar: Calendar): Promise<Calendar> {
  const nowIso = new Date().toISOString();
  if (!supabase) {
    return {
      ...calendar,
      deleted_at: nowIso,
      updated_at: nowIso,
    };
  }
  const { data, error } = await supabase
    .from('calendars')
    .update({ deleted_at: nowIso, updated_at: nowIso })
    .eq('id', calendar.id)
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

export async function fetchProfilesByIds(userIds: readonly string[]): Promise<Profile[]> {
  if (!supabase || userIds.length === 0) return [];
  const uniqueIds = Array.from(new Set(userIds));
  const { data, error } = await supabase.from('profiles').select('*').in('id', uniqueIds);
  if (error) throw error;
  return (data ?? []) as Profile[];
}

export async function updateCalendarMemberRoleOrStatus(params: {
  memberId: string;
  role?: CalendarRole;
  deletedAt?: string | null;
}): Promise<CalendarMember | null> {
  if (!supabase) return null;
  const patch: Partial<Pick<CalendarMember, 'role' | 'deleted_at'>> = {};
  if (params.role !== undefined) patch.role = params.role;
  if (params.deletedAt !== undefined) patch.deleted_at = params.deletedAt;

  const { data, error } = await supabase
    .from('calendar_members')
    .update(patch)
    .eq('id', params.memberId)
    .select()
    .single();
  if (error) throw error;
  return data as CalendarMember;
}

export async function fetchCalendarInvitations(calendarId: string): Promise<CalendarInvitation[]> {
  if (!supabase) return [];
  const { data, error } = await supabase
    .from('calendar_invitations')
    .select('*')
    .eq('calendar_id', calendarId)
    .is('revoked_at', null)
    .order('created_at', { ascending: false });
  if (error) throw error;
  return (data ?? []) as CalendarInvitation[];
}

export async function createCalendarInvitation(params: {
  calendarId: string;
  invitedBy: string;
  role: Exclude<CalendarRole, 'owner'>;
  invitedEmail?: string | null;
  maxUses?: number;
  expiresInDays?: number;
}): Promise<CalendarInvitation> {
  if (!supabase) throw new Error('Supabase 환경 변수가 설정되지 않았습니다.');
  const expiresAt = new Date(
    Date.now() + (params.expiresInDays ?? 7) * 86_400_000
  ).toISOString();
  const cleanEmail = params.invitedEmail?.trim().toLowerCase() || null;

  const { data, error } = await supabase
    .from('calendar_invitations')
    .insert({
      calendar_id: params.calendarId,
      invited_by: params.invitedBy,
      invited_email: cleanEmail,
      role: params.role,
      max_uses: Math.max(1, params.maxUses ?? 1),
      expires_at: expiresAt,
    })
    .select()
    .single();
  if (error) throw error;
  return data as CalendarInvitation;
}

export async function revokeCalendarInvitation(invitationId: string): Promise<void> {
  if (!supabase) return;
  const { error } = await supabase
    .from('calendar_invitations')
    .update({ revoked_at: new Date().toISOString() })
    .eq('id', invitationId);
  if (error) throw error;
}

export async function listMyPendingInvitations(): Promise<PendingInvitationItem[]> {
  if (!supabase) return [];
  const { data, error } = await supabase.rpc('list_my_pending_invitations');
  if (error) throw error;
  return (data ?? []) as PendingInvitationItem[];
}

export async function acceptCalendarInvitation(token: string): Promise<string> {
  if (!supabase) throw new Error('Supabase 환경 변수가 설정되지 않았습니다.');
  const { data, error } = await supabase.rpc('accept_calendar_invitation', { p_token: token });
  if (error) throw error;
  return data as string;
}

export async function ensureUserDefaultCalendars(): Promise<void> {
  if (!supabase) return;
  const { error } = await supabase.rpc('ensure_user_default_calendars');
  if (error) throw error;
}

export async function shareEventToUsers(
  eventId: string,
  targetUserIds: string[]
): Promise<number> {
  if (!supabase) throw new Error('Supabase 환경 변수가 설정되지 않았습니다.');
  const { data, error } = await supabase.rpc('share_event_to_users', {
    p_event_id: eventId,
    p_target_user_ids: targetUserIds,
  });
  if (error) throw error;
  return Number(data ?? 0);
}

export async function listRegisteredUsers(): Promise<Profile[]> {
  if (!supabase) return [];
  const { data, error } = await supabase.rpc('list_registered_users');
  if (error) throw error;
  return (data ?? []) as Profile[];
}

export async function addCalendarMemberDirect(params: {
  calendarId: string;
  targetUserId: string;
  role: Exclude<CalendarRole, 'owner'>;
}): Promise<CalendarMember | null> {
  if (!supabase) throw new Error('Supabase 환경 변수가 설정되지 않았습니다.');
  const { data: memberId, error } = await supabase.rpc('add_calendar_member_direct', {
    p_calendar_id: params.calendarId,
    p_target_user_id: params.targetUserId,
    p_role: params.role,
  });
  if (error) throw error;
  if (!memberId) return null;

  const { data: row, error: fetchError } = await supabase
    .from('calendar_members')
    .select('*')
    .eq('id', memberId)
    .single();
  if (fetchError) throw fetchError;
  return row as CalendarMember;
}

export async function uploadEventPhotoAttachment(params: {
  calendarId: string;
  eventId: string;
  uploadedBy: string;
  blob: Blob;
  mimeType: string;
  extension: 'webp' | 'jpg';
  title: string;
  retentionDays: number;
}): Promise<EventAttachment> {
  if (!supabase) throw new Error('Supabase 환경 변수가 설정되지 않았습니다.');
  const attachmentId = crypto.randomUUID();
  const storagePath = buildPhotoStoragePath(
    params.calendarId,
    params.eventId,
    attachmentId,
    params.extension
  );

  const { error: uploadError } = await supabase.storage
    .from('calendar-media')
    .upload(storagePath, params.blob, {
      contentType: params.mimeType,
      upsert: false,
    });
  if (uploadError) throw uploadError;

  const expiresAt = computeAttachmentExpiryIso(params.retentionDays);
  const { data, error: insertError } = await supabase
    .from('event_attachments')
    .insert({
      id: attachmentId,
      event_id: params.eventId,
      calendar_id: params.calendarId,
      uploaded_by: params.uploadedBy,
      kind: 'photo',
      storage_path: storagePath,
      external_url: null,
      title: params.title,
      mime_type: params.mimeType,
      file_size_bytes: params.blob.size,
      expires_at: expiresAt,
      deleted_at: null,
    })
    .select()
    .single();

  if (insertError) {
    // DB 메타데이터 저장 실패 시 업로드된 스토리지 객체를 롤백 삭제합니다.
    await supabase.storage.from('calendar-media').remove([storagePath]).catch(() => {});
    throw insertError;
  }

  return data as EventAttachment;
}

export async function createLinkAttachment(params: {
  calendarId: string;
  eventId: string;
  uploadedBy: string;
  url: string;
  title?: string | null;
}): Promise<EventAttachment> {
  if (!supabase) throw new Error('Supabase 환경 변수가 설정되지 않았습니다.');
  const classified = classifyAttachmentUrl(params.url);
  if (!classified) {
    throw new Error('유효한 http:// 또는 https:// 링크만 첨부할 수 있습니다.');
  }

  const { data, error } = await supabase
    .from('event_attachments')
    .insert({
      id: crypto.randomUUID(),
      event_id: params.eventId,
      calendar_id: params.calendarId,
      uploaded_by: params.uploadedBy,
      kind: classified.kind,
      storage_path: null,
      external_url: classified.url,
      title: params.title?.trim() || classified.url,
      mime_type: null,
      file_size_bytes: null,
      expires_at: null,
      deleted_at: null,
    })
    .select()
    .single();
  if (error) throw error;
  return data as EventAttachment;
}

export async function softDeleteEventAttachment(
  attachment: EventAttachment
): Promise<EventAttachment> {
  const nowIso = new Date().toISOString();
  const fallback: EventAttachment = {
    ...attachment,
    deleted_at: nowIso,
    updated_at: nowIso,
  };
  if (!supabase) return fallback;

  const { data, error } = await supabase
    .from('event_attachments')
    .update({ deleted_at: nowIso })
    .eq('id', attachment.id)
    .select()
    .single();
  if (error) throw error;

  if (attachment.kind === 'photo' && attachment.storage_path) {
    await supabase.storage
      .from('calendar-media')
      .remove([attachment.storage_path])
      .catch(() => {});
  }

  return data as EventAttachment;
}

export async function createAttachmentSignedUrl(
  storagePath: string,
  expiresInSec = 3600
): Promise<string | null> {
  if (!supabase || !storagePath) return null;
  const { data, error } = await supabase.storage
    .from('calendar-media')
    .createSignedUrl(storagePath, expiresInSec);
  if (error) return null;
  return data?.signedUrl ?? null;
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
    onBabyProfileChange?: (record: BabyProfile) => void;
    onBabyLogChange?: (record: BabyLog) => void;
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

  if (callbacks.onBabyProfileChange) {
    const cb = callbacks.onBabyProfileChange;
    channel = channel.on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'baby_profiles' },
      (payload) => {
        if (payload.new) cb(payload.new as BabyProfile);
      }
    );
  }

  if (callbacks.onBabyLogChange) {
    const cb = callbacks.onBabyLogChange;
    channel = channel.on(
      'postgres_changes',
      { event: '*', schema: 'public', table: 'baby_logs' },
      (payload) => {
        if (payload.new) cb(payload.new as BabyLog);
      }
    );
  }

  return channel.subscribe();
}

export async function fetchBabyProfilesDelta(): Promise<BabyProfile[]> {
  if (!supabase) return [];
  const { data, error } = await supabase
    .from('baby_profiles')
    .select('*')
    .order('created_at', { ascending: true });
  if (error) throw error;
  return (data ?? []) as BabyProfile[];
}

export async function upsertBabyProfile(profile: BabyProfile): Promise<BabyProfile> {
  if (!supabase) return profile;
  const { data, error } = await supabase
    .from('baby_profiles')
    .upsert(profile, { onConflict: 'id' })
    .select()
    .single();
  if (error) throw error;
  return data as BabyProfile;
}

export async function fetchBabyLogsDelta(sinceIso?: string): Promise<BabyLog[]> {
  if (!supabase) return [];
  let query = supabase.from('baby_logs').select('*');
  if (sinceIso) {
    query = query.gt('updated_at', sinceIso);
  }
  const { data, error } = await query.order('started_at', { ascending: false }).limit(200);
  if (error) throw error;
  return (data ?? []) as BabyLog[];
}

export async function upsertBabyLog(log: BabyLog): Promise<BabyLog> {
  if (!supabase) return log;
  const { data, error } = await supabase
    .from('baby_logs')
    .upsert(log, { onConflict: 'id' })
    .select()
    .single();
  if (error) throw error;
  return data as BabyLog;
}

export async function uploadBabyPhoto(params: {
  babyId: string | null;
  blob: Blob;
  mimeType?: string;
  extension?: 'webp' | 'jpg';
}): Promise<string> {
  if (!supabase) {
    throw new Error('로그인 후 사진 일기를 업로드할 수 있습니다.');
  }
  const folder = params.babyId && /^[0-9a-f-]{36}$/i.test(params.babyId) ? params.babyId : 'default';
  const ext = params.extension ?? 'jpg';
  const storagePath = `baby-photos/${folder}/${crypto.randomUUID()}.${ext}`;
  const { error } = await supabase.storage
    .from('calendar-media')
    .upload(storagePath, params.blob, {
      contentType: params.mimeType ?? 'image/jpeg',
      upsert: false,
    });
  if (error) throw error;
  return storagePath;
}
