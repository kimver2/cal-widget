import type { Calendar, CalendarEvent, CalendarMember, CalendarRole } from './types.ts';

export const SYNC_TABLES = [
  'calendars',
  'calendar_members',
  'events',
  'calendar_day_highlights',
  'event_attachments',
  'user_preferences',
] as const;
export type SyncTable = (typeof SYNC_TABLES)[number];

export interface SyncableRecord {
  id: string;
  updated_at: string;
  deleted_at: string | null;
  version?: number;
}

/**
 * Last-Write-Wins (LWW) helper comparing server-authoritative updated_at
 * timestamps, falling back to version number when timestamps match.
 */
export function shouldApplyRemoteRecord<T extends SyncableRecord>(
  local: T | undefined,
  remote: T
): boolean {
  if (!local) return true;
  const localTime = Date.parse(local.updated_at);
  const remoteTime = Date.parse(remote.updated_at);
  if (remoteTime !== localTime) {
    return remoteTime > localTime;
  }
  return (remote.version ?? 0) > (local.version ?? 0);
}

/**
 * Alias kept for backwards compatibility with earlier event-specific callers.
 */
export const shouldApplyRemoteEvent = shouldApplyRemoteRecord<CalendarEvent>;

/**
 * Merges incoming delta records (including soft-deleted tombstones) into a
 * local record map using LWW, returning a new array sorted deterministically.
 */
export function mergeDeltaRecords<T extends SyncableRecord>(
  localRecords: readonly T[],
  remoteRecords: readonly T[]
): T[] {
  const byId = new Map<string, T>();
  for (const item of localRecords) {
    byId.set(item.id, item);
  }
  for (const remote of remoteRecords) {
    const existing = byId.get(remote.id);
    if (shouldApplyRemoteRecord(existing, remote)) {
      byId.set(remote.id, remote);
    }
  }
  return Array.from(byId.values());
}

/**
 * Filters out soft-deleted tombstones for UI rendering.
 */
export function activeRecords<T extends { deleted_at: string | null }>(
  records: readonly T[]
): T[] {
  return records.filter((r) => r.deleted_at === null);
}

export interface CalendarDeleteCheck {
  allowed: boolean;
  reason?: string;
}

/**
 * 캘린더 소프트 삭제 가능 여부를 검증합니다.
 * 소유자만 삭제할 수 있으며, 마지막 캘린더 및 기본(내 일정/공유 캘린더) 캘린더는 보호됩니다.
 */
export function canDeleteCalendar(params: {
  calendar: Calendar;
  activeCalendars: readonly Calendar[];
  userId: string | null;
  role: CalendarRole;
}): CalendarDeleteCheck {
  const { calendar, activeCalendars, userId, role } = params;
  if (role !== 'owner') {
    return { allowed: false, reason: '캘린더 소유자만 삭제할 수 있습니다.' };
  }
  if (activeCalendars.length <= 1) {
    return { allowed: false, reason: '최소 1개의 캘린더는 유지해야 합니다.' };
  }
  if (calendar.is_default) {
    return { allowed: false, reason: '기본 캘린더는 삭제할 수 없습니다.' };
  }

  const ownerId = userId ?? calendar.user_id;
  if (calendar.kind === 'personal' && calendar.name === '내 일정') {
    const hasOtherPersonal = activeCalendars.some(
      (c) => c.id !== calendar.id && c.user_id === ownerId && c.kind === 'personal'
    );
    if (!hasOtherPersonal) {
      return { allowed: false, reason: '기본 개인 캘린더는 삭제할 수 없습니다.' };
    }
  }

  if (calendar.kind === 'shared' && calendar.name === '공유 캘린더') {
    const hasOtherShared = activeCalendars.some(
      (c) => c.id !== calendar.id && c.user_id === ownerId && c.kind === 'shared'
    );
    if (!hasOtherShared) {
      return { allowed: false, reason: '기본 공유 캘린더는 삭제할 수 없습니다.' };
    }
  }

  return { allowed: true };
}

/**
 * Creates a DesktopCal-style all-day quick memo event payload for a YYYY-MM-DD date key.
 */
export function buildQuickMemoEvent(params: {
  id: string;
  calendarId: string;
  userId: string;
  dateKey: string;
  title: string;
  description?: string;
  colorOverride?: string | null;
  timezone?: string;
  nowIso?: string;
}): CalendarEvent {
  const now = params.nowIso ?? new Date().toISOString();
  const startAt = `${params.dateKey}T00:00:00.000Z`;
  const endAt = `${params.dateKey}T23:59:59.999Z`;
  return {
    id: params.id,
    calendar_id: params.calendarId,
    user_id: params.userId,
    title: params.title.trim(),
    description: params.description ?? '',
    location: null,
    location_address: null,
    location_lat: null,
    location_lng: null,
    location_url: null,
    start_at: startAt,
    end_at: endAt,
    is_all_day: true,
    timezone: params.timezone ?? 'UTC',
    color_override: params.colorOverride ?? null,
    is_completed: false,
    reminder_minutes: [],
    is_lunar: false,
    rrule: null,
    exdates: [],
    recurrence_id: null,
    original_start_at: null,
    created_by: params.userId,
    updated_by: params.userId,
    version: 1,
    created_at: now,
    updated_at: now,
    deleted_at: null,
  };
}

/**
 * Creates a full-spec CalendarEvent payload supporting timed/all-day, location, reminders, and recurrence.
 */
export function buildCalendarEvent(params: {
  id: string;
  calendarId: string;
  userId: string;
  title: string;
  startAt: string;
  endAt: string;
  isAllDay?: boolean;
  timezone?: string;
  description?: string;
  location?: string | null;
  locationAddress?: string | null;
  locationLat?: number | null;
  locationLng?: number | null;
  locationUrl?: string | null;
  colorOverride?: string | null;
  reminderMinutes?: number[];
  isLunar?: boolean;
  rrule?: string | null;
  exdates?: string[];
  recurrenceId?: string | null;
  originalStartAt?: string | null;
  nowIso?: string;
}): CalendarEvent {
  const now = params.nowIso ?? new Date().toISOString();
  return {
    id: params.id,
    calendar_id: params.calendarId,
    user_id: params.userId,
    title: params.title.trim(),
    description: params.description ?? '',
    location: params.location ?? null,
    location_address: params.locationAddress ?? null,
    location_lat: params.locationLat ?? null,
    location_lng: params.locationLng ?? null,
    location_url: params.locationUrl ?? null,
    start_at: params.startAt,
    end_at: params.endAt,
    is_all_day: params.isAllDay ?? false,
    timezone: params.timezone ?? 'UTC',
    color_override: params.colorOverride ?? null,
    is_completed: false,
    reminder_minutes: params.reminderMinutes ?? [],
    is_lunar: params.isLunar ?? false,
    rrule: params.rrule ?? null,
    exdates: params.exdates ?? [],
    recurrence_id: params.recurrenceId ?? null,
    original_start_at: params.originalStartAt ?? null,
    created_by: params.userId,
    updated_by: params.userId,
    version: 1,
    created_at: now,
    updated_at: now,
    deleted_at: null,
  };
}

export function resolveEventColor(
  event: Pick<CalendarEvent, 'color_override' | 'calendar_id'>,
  calendars: readonly Calendar[],
  fallbackColor = '#4F8EF7',
  members?: readonly CalendarMember[],
  currentUserId?: string
): string {
  if (event.color_override) return event.color_override;
  if (currentUserId && members) {
    const memberOverride = members.find(
      (m) =>
        m.calendar_id === event.calendar_id &&
        m.user_id === currentUserId &&
        m.deleted_at === null &&
        m.color_override
    )?.color_override;
    if (memberOverride) return memberOverride;
  }
  const cal = calendars.find((c) => c.id === event.calendar_id);
  return cal?.color ?? fallbackColor;
}
