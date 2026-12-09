import type { Calendar, CalendarEvent } from './types.ts';

export const SYNC_TABLES = ['calendars', 'events', 'user_preferences'] as const;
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
    start_at: startAt,
    end_at: endAt,
    is_all_day: true,
    timezone: params.timezone ?? 'UTC',
    color_override: params.colorOverride ?? null,
    is_completed: false,
    rrule: null,
    exdates: [],
    recurrence_id: null,
    original_start_at: null,
    version: 1,
    created_at: now,
    updated_at: now,
    deleted_at: null,
  };
}

export function resolveEventColor(
  event: Pick<CalendarEvent, 'color_override' | 'calendar_id'>,
  calendars: readonly Calendar[],
  fallbackColor = '#4F8EF7'
): string {
  if (event.color_override) return event.color_override;
  const cal = calendars.find((c) => c.id === event.calendar_id);
  return cal?.color ?? fallbackColor;
}
