import { activeRecords } from './sync.ts';
import type { CalendarEvent } from './types.ts';

export interface EventCategoryPreset {
  icon: string;
  label: string;
}

export const EVENT_CATEGORY_PRESETS: readonly EventCategoryPreset[] = [
  { icon: '🏥', label: '병원' },
  { icon: '💉', label: '예방접종' },
  { icon: '✈️', label: '여행' },
  { icon: '🎂', label: '가족행사' },
  { icon: '💼', label: '업무' },
  { icon: '🛒', label: '장보기' },
  { icon: '🍼', label: '육아' },
];

export function applyCategoryPresetToTitle(title: string, icon: string): string {
  const trimmed = title.trim();
  const knownIcons = EVENT_CATEGORY_PRESETS.map((p) => p.icon);
  const withoutExisting = knownIcons.reduce((acc, candidate) => {
    if (acc.startsWith(`${candidate} `)) return acc.slice(candidate.length + 1).trimStart();
    if (acc.startsWith(candidate)) return acc.slice(candidate.length).trimStart();
    return acc;
  }, trimmed);
  return withoutExisting ? `${icon} ${withoutExisting}` : `${icon} `;
}

function toLocalDateKeyFromIso(iso: string): string {
  const ms = Date.parse(iso);
  if (Number.isNaN(ms)) return iso.slice(0, 10);
  const d = new Date(ms);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export interface EventSearchOptions {
  calendarId?: string | null;
  fromDateKey?: string | null;
  toDateKey?: string | null;
}

export interface EventSearchMatch {
  event: CalendarEvent;
  dateKey: string;
}

export function searchCalendarEvents(
  events: readonly CalendarEvent[],
  query: string,
  options: EventSearchOptions = {}
): EventSearchMatch[] {
  const q = query.trim().toLowerCase();
  const calFilter = options.calendarId?.trim() || null;
  const fromKey = options.fromDateKey?.trim() || null;
  const toKey = options.toDateKey?.trim() || null;

  return activeRecords(events)
    .filter((ev) => {
      if (calFilter && ev.calendar_id !== calFilter) return false;
      const dk = toLocalDateKeyFromIso(ev.start_at);
      if (fromKey && dk < fromKey) return false;
      if (toKey && dk > toKey) return false;
      if (!q) return true;
      const haystack = [ev.title, ev.description, ev.location ?? '', ev.location_address ?? '']
        .join(' ')
        .toLowerCase();
      return haystack.includes(q);
    })
    .map((ev) => ({
      event: ev,
      dateKey: toLocalDateKeyFromIso(ev.start_at),
    }))
    .sort((a, b) => Date.parse(a.event.start_at) - Date.parse(b.event.start_at));
}

export interface UpcomingDDay {
  event: CalendarEvent;
  dateKey: string;
  daysLeft: number;
  label: string;
}

function parseDateKeyToUtcDays(dateKey: string): number {
  const [y, m, d] = dateKey.slice(0, 10).split('-').map(Number);
  if (!y || !m || !d) return NaN;
  return Math.floor(Date.UTC(y, m - 1, d) / 86_400_000);
}

export function computeUpcomingDDays(
  events: readonly CalendarEvent[],
  todayKey: string,
  limit = 3
): UpcomingDDay[] {
  const todayDays = parseDateKeyToUtcDays(todayKey);
  if (Number.isNaN(todayDays)) return [];

  const candidates: UpcomingDDay[] = [];
  for (const ev of activeRecords(events)) {
    if (ev.is_completed) continue;
    const dk = toLocalDateKeyFromIso(ev.start_at);
    const evDays = parseDateKeyToUtcDays(dk);
    if (Number.isNaN(evDays)) continue;
    const daysLeft = evDays - todayDays;
    if (daysLeft < 0) continue;
    const label = daysLeft === 0 ? 'D-Day' : `D-${daysLeft}`;
    candidates.push({ event: ev, dateKey: dk, daysLeft, label });
  }

  candidates.sort((a, b) => {
    if (a.daysLeft !== b.daysLeft) return a.daysLeft - b.daysLeft;
    return Date.parse(a.event.start_at) - Date.parse(b.event.start_at);
  });

  return candidates.slice(0, Math.max(0, limit));
}

function addDaysToIso(iso: string, deltaDays: number): string {
  const ms = Date.parse(iso);
  if (Number.isNaN(ms)) return iso;
  return new Date(ms + deltaDays * 86_400_000).toISOString();
}

export function shiftEventByDays(
  event: CalendarEvent,
  deltaDays: number,
  userId: string | null,
  nowIso: string = new Date().toISOString()
): CalendarEvent {
  return {
    ...event,
    start_at: addDaysToIso(event.start_at, deltaDays),
    end_at: addDaysToIso(event.end_at, deltaDays),
    updated_by: userId ?? event.updated_by,
    updated_at: nowIso,
    version: event.version + 1,
  };
}

export function duplicateEventByDays(
  event: CalendarEvent,
  deltaDays: number,
  newId: string,
  userId: string | null,
  nowIso: string = new Date().toISOString()
): CalendarEvent {
  return {
    ...event,
    id: newId,
    start_at: addDaysToIso(event.start_at, deltaDays),
    end_at: addDaysToIso(event.end_at, deltaDays),
    is_completed: false,
    rrule: null,
    exdates: [],
    recurrence_id: null,
    original_start_at: null,
    created_by: userId ?? event.created_by,
    updated_by: userId ?? event.updated_by,
    version: 1,
    created_at: nowIso,
    updated_at: nowIso,
    deleted_at: null,
  };
}

function escapeIcsText(raw: string): string {
  return raw
    .replace(/\\/g, '\\\\')
    .replace(/\r?\n/g, '\\n')
    .replace(/;/g, '\\;')
    .replace(/,/g, '\\,');
}

function unescapeIcsText(raw: string): string {
  return raw
    .replace(/\\n/gi, '\n')
    .replace(/\\,/g, ',')
    .replace(/\\;/g, ';')
    .replace(/\\\\/g, '\\');
}

function formatIcsUtcStamp(iso: string): string {
  const d = new Date(Date.parse(iso));
  if (Number.isNaN(d.getTime())) return '19700101T000000Z';
  const pad = (n: number) => String(n).padStart(2, '0');
  return (
    `${d.getUTCFullYear()}${pad(d.getUTCMonth() + 1)}${pad(d.getUTCDate())}` +
    `T${pad(d.getUTCHours())}${pad(d.getUTCMinutes())}${pad(d.getUTCSeconds())}Z`
  );
}

function formatIcsDateOnly(dateKey: string): string {
  return dateKey.slice(0, 10).replace(/-/g, '');
}

export function exportEventsToIcs(
  events: readonly CalendarEvent[],
  calendarName = 'CalWidget'
): string {
  const lines: string[] = [
    'BEGIN:VCALENDAR',
    'VERSION:2.0',
    'PRODID:-//CalWidget//Calendar//KO',
    `X-WR-CALNAME:${escapeIcsText(calendarName)}`,
  ];

  for (const ev of activeRecords(events)) {
    lines.push('BEGIN:VEVENT');
    lines.push(`UID:${ev.id}@calwidget`);
    lines.push(`DTSTAMP:${formatIcsUtcStamp(ev.updated_at || ev.created_at)}`);
    if (ev.is_all_day) {
      const startKey = toLocalDateKeyFromIso(ev.start_at);
      const endMs = Date.parse(ev.end_at);
      const nextDayIso = Number.isNaN(endMs)
        ? ev.start_at
        : new Date(endMs + 86_400_000).toISOString();
      lines.push(`DTSTART;VALUE=DATE:${formatIcsDateOnly(startKey)}`);
      lines.push(`DTEND;VALUE=DATE:${formatIcsDateOnly(toLocalDateKeyFromIso(nextDayIso))}`);
    } else {
      lines.push(`DTSTART:${formatIcsUtcStamp(ev.start_at)}`);
      lines.push(`DTEND:${formatIcsUtcStamp(ev.end_at)}`);
    }
    lines.push(`SUMMARY:${escapeIcsText(ev.title)}`);
    if (ev.description) {
      lines.push(`DESCRIPTION:${escapeIcsText(ev.description)}`);
    }
    if (ev.location) {
      lines.push(`LOCATION:${escapeIcsText(ev.location)}`);
    }
    if (ev.rrule) {
      lines.push(`RRULE:${ev.rrule}`);
    }
    lines.push('END:VEVENT');
  }

  lines.push('END:VCALENDAR');
  return lines.join('\r\n');
}

export interface ParsedIcsEvent {
  title: string;
  description: string;
  location: string | null;
  start_at: string;
  end_at: string;
  is_all_day: boolean;
  rrule: string | null;
}

function parseIcsDateValue(rawValue: string, isDateParam: boolean): { iso: string; isAllDay: boolean } | null {
  const val = rawValue.trim();
  if (isDateParam || /^\d{8}$/.test(val)) {
    const m = /^(\d{4})(\d{2})(\d{2})$/.exec(val);
    if (!m) return null;
    const d = new Date(Number(m[1]), Number(m[2]) - 1, Number(m[3]), 0, 0, 0, 0);
    return { iso: d.toISOString(), isAllDay: true };
  }
  const m = /^(\d{4})(\d{2})(\d{2})T(\d{2})(\d{2})(\d{2})(Z)?$/.exec(val);
  if (!m) return null;
  const [, y, mo, day, h, mi, s, z] = m;
  const date = z === 'Z'
    ? new Date(Date.UTC(Number(y), Number(mo) - 1, Number(day), Number(h), Number(mi), Number(s)))
    : new Date(Number(y), Number(mo) - 1, Number(day), Number(h), Number(mi), Number(s));
  return { iso: date.toISOString(), isAllDay: false };
}

export function parseIcsEvents(icsText: string): ParsedIcsEvent[] {
  // RFC 5545 line unfolding (CRLF/LF followed by space or tab)
  const unfolded = icsText.replace(/\r?\n[ \t]/g, '');
  const lines = unfolded.split(/\r?\n/);

  const results: ParsedIcsEvent[] = [];
  let inEvent = false;
  let title = '';
  let description = '';
  let location: string | null = null;
  let startIso: string | null = null;
  let endIso: string | null = null;
  let isAllDay = false;
  let rrule: string | null = null;

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (line === 'BEGIN:VEVENT') {
      inEvent = true;
      title = '';
      description = '';
      location = null;
      startIso = null;
      endIso = null;
      isAllDay = false;
      rrule = null;
      continue;
    }
    if (line === 'END:VEVENT') {
      if (inEvent && startIso) {
        let resolvedEnd = endIso;
        if (!resolvedEnd) {
          const startMs = Date.parse(startIso);
          resolvedEnd = isAllDay
            ? new Date(startMs + 86_400_000 - 1).toISOString()
            : new Date(startMs + 3_600_000).toISOString();
        } else if (isAllDay) {
          // ICS DTEND for VALUE=DATE is exclusive; clamp by -1s if it falls after start
          const startMs = Date.parse(startIso);
          const endMs = Date.parse(resolvedEnd);
          if (endMs > startMs) {
            resolvedEnd = new Date(endMs - 1000).toISOString();
          }
        }
        results.push({
          title: title || '가져온 일정',
          description,
          location,
          start_at: startIso,
          end_at: resolvedEnd,
          is_all_day: isAllDay,
          rrule,
        });
      }
      inEvent = false;
      continue;
    }
    if (!inEvent) continue;

    const colonIdx = line.indexOf(':');
    if (colonIdx <= 0) continue;
    const propPart = line.slice(0, colonIdx);
    const valuePart = line.slice(colonIdx + 1);
    const [propName, ...params] = propPart.split(';');
    const upperProp = propName.toUpperCase();
    const isDateParam = params.some((p) => p.toUpperCase() === 'VALUE=DATE');

    if (upperProp === 'SUMMARY') {
      title = unescapeIcsText(valuePart);
    } else if (upperProp === 'DESCRIPTION') {
      description = unescapeIcsText(valuePart);
    } else if (upperProp === 'LOCATION') {
      const loc = unescapeIcsText(valuePart).trim();
      location = loc || null;
    } else if (upperProp === 'RRULE') {
      rrule = valuePart.trim() || null;
    } else if (upperProp === 'DTSTART') {
      const parsed = parseIcsDateValue(valuePart, isDateParam);
      if (parsed) {
        startIso = parsed.iso;
        isAllDay = parsed.isAllDay;
      }
    } else if (upperProp === 'DTEND') {
      const parsed = parseIcsDateValue(valuePart, isDateParam);
      if (parsed) {
        endIso = parsed.iso;
      }
    }
  }

  return results;
}
