import { expandEventsWithExceptions } from './rrule.ts';
import type { CalendarEvent, EventAttachment, UpcomingReminder } from './types.ts';

const MS_PER_MINUTE = 60_000;
const MS_PER_DAY = 86_400_000;

export interface ReminderOptions {
  allDayDefaultHour?: number;
  useLocalDate?: boolean;
}

function resolveOccurrenceAnchorMs(
  occurrenceStart: string,
  dateKey: string,
  isAllDay: boolean,
  allDayDefaultHour: number
): number {
  if (!isAllDay) {
    return Date.parse(occurrenceStart);
  }
  const [y, m, d] = dateKey.split('-').map(Number);
  return new Date(y, m - 1, d, allDayDefaultHour, 0, 0, 0).getTime();
}

/**
 * Computes upcoming reminder trigger timestamps falling within [windowStart, windowEnd].
 * For all-day events, anchors reminders to local allDayDefaultHour (default 09:00) instead of UTC midnight.
 */
export function computeUpcomingReminders(
  events: readonly CalendarEvent[],
  windowStart: Date,
  windowEnd: Date,
  options?: ReminderOptions
): UpcomingReminder[] {
  const startMs = windowStart.getTime();
  const endMs = windowEnd.getTime();
  if (endMs < startMs) return [];

  const allDayDefaultHour = options?.allDayDefaultHour ?? 9;
  const useLocalDate = options?.useLocalDate ?? true;

  let maxReminderMin = 0;
  for (const ev of events) {
    if (ev.deleted_at !== null || ev.is_completed) continue;
    for (const mins of ev.reminder_minutes ?? []) {
      if (Number.isFinite(mins) && mins >= 0 && mins > maxReminderMin) {
        maxReminderMin = mins;
      }
    }
  }

  // Pad window for timezone offsets and all-day local anchor evaluation
  const lookbackStart = new Date(startMs - MS_PER_DAY);
  const lookaheadEnd = new Date(endMs + maxReminderMin * MS_PER_MINUTE + MS_PER_DAY);
  const occurrences = expandEventsWithExceptions(events, lookbackStart, lookaheadEnd, {
    useLocalDate,
  });

  const seenOccurrenceKeys = new Set<string>();
  const reminders: UpcomingReminder[] = [];

  for (const occ of occurrences) {
    if (occ.event.is_completed) continue;
    const dedupeKey = `${occ.event.id}::${occ.occurrenceStart}`;
    if (seenOccurrenceKeys.has(dedupeKey)) continue;
    seenOccurrenceKeys.add(dedupeKey);

    const anchorMs = resolveOccurrenceAnchorMs(
      occ.occurrenceStart,
      occ.dateKey,
      occ.event.is_all_day,
      allDayDefaultHour
    );

    const uniqueMinutes = Array.from(
      new Set(
        (occ.event.reminder_minutes ?? []).filter(
          (m) => typeof m === 'number' && Number.isFinite(m) && m >= 0
        )
      )
    );

    for (const mins of uniqueMinutes) {
      const triggerMs = anchorMs - mins * MS_PER_MINUTE;
      if (triggerMs >= startMs && triggerMs <= endMs) {
        reminders.push({
          event: occ.event,
          occurrenceStart: occ.occurrenceStart,
          reminderMinutes: mins,
          triggerAt: new Date(triggerMs).toISOString(),
        });
      }
    }
  }

  return reminders.sort((a, b) => Date.parse(a.triggerAt) - Date.parse(b.triggerAt));
}

/**
 * Computes the ISO expiration timestamp for an uploaded photo attachment.
 * Returns null when retentionDays <= 0 (keep indefinitely).
 */
export function computeAttachmentExpiryIso(
  retentionDays: number,
  fromDate: Date = new Date()
): string | null {
  if (!Number.isFinite(retentionDays) || retentionDays <= 0) return null;
  return new Date(fromDate.getTime() + retentionDays * MS_PER_DAY).toISOString();
}

/**
 * Checks whether an attachment has been soft-deleted or has passed its expires_at timestamp.
 */
export function isAttachmentExpired(
  attachment: Pick<EventAttachment, 'expires_at' | 'deleted_at'>,
  now: Date = new Date()
): boolean {
  if (attachment.deleted_at !== null) return true;
  if (!attachment.expires_at) return false;
  return Date.parse(attachment.expires_at) <= now.getTime();
}
