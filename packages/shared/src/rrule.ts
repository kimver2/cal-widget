import type { CalendarEvent, EventOccurrence } from './types.ts';

export interface CalendarGridCell {
  dateKey: string; // YYYY-MM-DD
  year: number;
  month: number; // 1-12
  day: number; // 1-31
  dayOfWeek: number; // 0 (Sun) - 6 (Sat)
  isCurrentMonth: boolean;
  isToday: boolean;
}

export type RRuleFreq = 'DAILY' | 'WEEKLY' | 'MONTHLY' | 'YEARLY';

export interface ParsedRRule {
  freq: RRuleFreq;
  interval: number;
  count?: number;
  until?: Date;
  byDay?: number[]; // 0=SU .. 6=SA
}

export interface ExpandOptions {
  useLocalDate?: boolean;
}

const DAY_CODE_TO_INDEX: Record<string, number> = {
  SU: 0,
  MO: 1,
  TU: 2,
  WE: 3,
  TH: 4,
  FR: 5,
  SA: 6,
};

const INDEX_TO_DAY_CODE = ['SU', 'MO', 'TU', 'WE', 'TH', 'FR', 'SA'] as const;

export function toDateKey(date: Date): string {
  const y = date.getUTCFullYear();
  const m = String(date.getUTCMonth() + 1).padStart(2, '0');
  const d = String(date.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

export function toLocalDateKey(date: Date): string {
  const y = date.getFullYear();
  const m = String(date.getMonth() + 1).padStart(2, '0');
  const d = String(date.getDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function dateToKey(date: Date, useLocal: boolean): string {
  return useLocal ? toLocalDateKey(date) : toDateKey(date);
}

function parseDateKeyUTC(dateKey: string): number {
  const [y, m, d] = dateKey.split('-').map(Number);
  return Date.UTC(y, m - 1, d);
}

function enumerateSpannedDateKeys(
  startMs: number,
  endMs: number,
  rangeStartMs: number,
  rangeEndMs: number,
  useLocal: boolean
): string[] {
  const startKey = dateToKey(new Date(startMs), useLocal);
  const endKey = dateToKey(new Date(Math.max(startMs, endMs)), useLocal);
  const rangeMinKey = dateToKey(new Date(rangeStartMs), useLocal);
  const rangeMaxKey = dateToKey(new Date(rangeEndMs), useLocal);

  const firstMs = Math.max(parseDateKeyUTC(startKey), parseDateKeyUTC(rangeMinKey));
  const lastMs = Math.min(parseDateKeyUTC(endKey), parseDateKeyUTC(rangeMaxKey));
  if (lastMs < firstMs) return [];

  const keys: string[] = [];
  for (let ms = firstMs; ms <= lastMs; ms += 86_400_000) {
    keys.push(toDateKey(new Date(ms)));
    if (keys.length >= 366) break;
  }
  return keys;
}

/**
 * Builds a 6x7 (42-cell) month grid for DesktopCal-style calendar rendering.
 */
export function buildMonthGrid(
  year: number,
  month: number, // 1-12
  firstDayOfWeek: 0 | 1 | 2 | 3 | 4 | 5 | 6 = 0,
  today: Date = new Date()
): CalendarGridCell[] {
  const firstOfMonth = new Date(Date.UTC(year, month - 1, 1));
  const firstDow = firstOfMonth.getUTCDay();
  const leadingDays = (firstDow - firstDayOfWeek + 7) % 7;
  const gridStart = new Date(Date.UTC(year, month - 1, 1 - leadingDays));
  const todayKey = toLocalDateKey(today);

  const cells: CalendarGridCell[] = [];
  for (let i = 0; i < 42; i++) {
    const d = new Date(gridStart.getTime() + i * 86_400_000);
    const key = toDateKey(d);
    cells.push({
      dateKey: key,
      year: d.getUTCFullYear(),
      month: d.getUTCMonth() + 1,
      day: d.getUTCDate(),
      dayOfWeek: d.getUTCDay(),
      isCurrentMonth: d.getUTCFullYear() === year && d.getUTCMonth() + 1 === month,
      isToday: key === todayKey,
    });
  }
  return cells;
}

/**
 * Parses a subset of RFC 5545 RRULE strings (FREQ, INTERVAL, COUNT, UNTIL, BYDAY).
 */
export function parseRRule(rrule: string): ParsedRRule | null {
  const parts = rrule.trim().toUpperCase().split(';');
  let freq: RRuleFreq | undefined;
  let interval = 1;
  let count: number | undefined;
  let until: Date | undefined;
  let byDay: number[] | undefined;

  for (const part of parts) {
    const [rawKey, rawVal] = part.split('=');
    if (!rawKey || !rawVal) continue;
    switch (rawKey) {
      case 'FREQ':
        if (
          rawVal === 'DAILY' ||
          rawVal === 'WEEKLY' ||
          rawVal === 'MONTHLY' ||
          rawVal === 'YEARLY'
        ) {
          freq = rawVal;
        }
        break;
      case 'INTERVAL': {
        const n = Number.parseInt(rawVal, 10);
        if (Number.isFinite(n) && n >= 1) interval = n;
        break;
      }
      case 'COUNT': {
        const n = Number.parseInt(rawVal, 10);
        if (Number.isFinite(n) && n >= 1) count = n;
        break;
      }
      case 'UNTIL': {
        const m = /^(\d{4})(\d{2})(\d{2})(?:T(\d{2})(\d{2})(\d{2})Z?)?$/.exec(rawVal);
        if (m) {
          const [, y, mo, d, hh = '23', mm = '59', ss = '59'] = m;
          until = new Date(
            Date.UTC(Number(y), Number(mo) - 1, Number(d), Number(hh), Number(mm), Number(ss))
          );
        } else {
          const parsed = new Date(rawVal);
          if (!Number.isNaN(parsed.getTime())) until = parsed;
        }
        break;
      }
      case 'BYDAY': {
        const days = rawVal
          .split(',')
          .map((code) => DAY_CODE_TO_INDEX[code])
          .filter((d): d is number => d !== undefined);
        if (days.length > 0) byDay = days;
        break;
      }
    }
  }

  if (!freq) return null;
  return { freq, interval, count, until, byDay };
}

/**
 * Serializes a ParsedRRule into an RFC 5545 RRULE string.
 */
export function buildRRule(rule: ParsedRRule): string {
  const tokens: string[] = [`FREQ=${rule.freq}`];
  if (rule.interval > 1) {
    tokens.push(`INTERVAL=${Math.floor(rule.interval)}`);
  }
  if (rule.byDay && rule.byDay.length > 0) {
    const codes = Array.from(new Set(rule.byDay))
      .filter((idx) => idx >= 0 && idx <= 6)
      .sort((a, b) => a - b)
      .map((idx) => INDEX_TO_DAY_CODE[idx]);
    if (codes.length > 0) {
      tokens.push(`BYDAY=${codes.join(',')}`);
    }
  }
  if (rule.count !== undefined && rule.count >= 1) {
    tokens.push(`COUNT=${Math.floor(rule.count)}`);
  } else if (rule.until) {
    const y = rule.until.getUTCFullYear();
    const m = String(rule.until.getUTCMonth() + 1).padStart(2, '0');
    const d = String(rule.until.getUTCDate()).padStart(2, '0');
    const hh = String(rule.until.getUTCHours()).padStart(2, '0');
    const mm = String(rule.until.getUTCMinutes()).padStart(2, '0');
    const ss = String(rule.until.getUTCSeconds()).padStart(2, '0');
    tokens.push(`UNTIL=${y}${m}${d}T${hh}${mm}${ss}Z`);
  }
  return tokens.join(';');
}

function addDaysCalendar(base: Date, days: number, useLocal: boolean): Date {
  if (useLocal) {
    return new Date(
      base.getFullYear(),
      base.getMonth(),
      base.getDate() + days,
      base.getHours(),
      base.getMinutes(),
      base.getSeconds(),
      base.getMilliseconds()
    );
  }
  return new Date(
    Date.UTC(
      base.getUTCFullYear(),
      base.getUTCMonth(),
      base.getUTCDate() + days,
      base.getUTCHours(),
      base.getUTCMinutes(),
      base.getUTCSeconds(),
      base.getUTCMilliseconds()
    )
  );
}

function addMonthsClamped(base: Date, months: number, useLocal: boolean): Date {
  if (useLocal) {
    const totalMonths = base.getFullYear() * 12 + base.getMonth() + months;
    const targetYear = Math.floor(totalMonths / 12);
    const targetMonth = ((totalMonths % 12) + 12) % 12;
    const daysInMonth = new Date(targetYear, targetMonth + 1, 0).getDate();
    const clampedDay = Math.min(base.getDate(), daysInMonth);
    return new Date(
      targetYear,
      targetMonth,
      clampedDay,
      base.getHours(),
      base.getMinutes(),
      base.getSeconds(),
      base.getMilliseconds()
    );
  }
  const totalMonths = base.getUTCFullYear() * 12 + base.getUTCMonth() + months;
  const targetYear = Math.floor(totalMonths / 12);
  const targetMonth = ((totalMonths % 12) + 12) % 12;
  const daysInMonth = new Date(Date.UTC(targetYear, targetMonth + 1, 0)).getUTCDate();
  const clampedDay = Math.min(base.getUTCDate(), daysInMonth);
  return new Date(
    Date.UTC(
      targetYear,
      targetMonth,
      clampedDay,
      base.getUTCHours(),
      base.getUTCMinutes(),
      base.getUTCSeconds(),
      base.getUTCMilliseconds()
    )
  );
}

/**
 * Expands a CalendarEvent (non-recurring, multi-day, or recurring with RRULE + exdates)
 * into concrete EventOccurrence items intersecting [rangeStart, rangeEnd].
 */
export function expandEventOccurrences(
  event: CalendarEvent,
  rangeStart: Date,
  rangeEnd: Date,
  maxInstances = 500,
  options?: ExpandOptions
): EventOccurrence[] {
  if (event.deleted_at !== null) return [];

  const startMs = Date.parse(event.start_at);
  const endMs = Date.parse(event.end_at);
  const durationMs = Math.max(0, endMs - startMs);
  const rangeStartMs = rangeStart.getTime();
  const rangeEndMs = rangeEnd.getTime();
  const useLocal = Boolean(options?.useLocalDate && !event.is_all_day);

  if (!event.rrule) {
    if (endMs < rangeStartMs || startMs > rangeEndMs) return [];
    const keys = enumerateSpannedDateKeys(startMs, endMs, rangeStartMs, rangeEndMs, useLocal);
    return keys.map((key) => ({
      event,
      occurrenceStart: event.start_at,
      occurrenceEnd: event.end_at,
      dateKey: key,
      isRecurringInstance: false,
    }));
  }

  const parsed = parseRRule(event.rrule);
  if (!parsed) return [];

  const exdateKeys = new Set(
    event.exdates.map((iso) => dateToKey(new Date(iso), useLocal))
  );
  const results: EventOccurrence[] = [];
  const startDate = new Date(startMs);
  let generatedCount = 0;

  const pushIfInRange = (occStart: Date): boolean => {
    if (parsed.until && occStart.getTime() > parsed.until.getTime()) return false;
    if (parsed.count !== undefined && generatedCount >= parsed.count) return false;
    generatedCount++;

    const occStartMs = occStart.getTime();
    const occEndMs = occStartMs + durationMs;
    const baseKey = dateToKey(occStart, useLocal);
    if (!exdateKeys.has(baseKey) && occEndMs >= rangeStartMs && occStartMs <= rangeEndMs) {
      const occStartIso = occStart.toISOString();
      const occEndIso = new Date(occEndMs).toISOString();
      const keys = enumerateSpannedDateKeys(
        occStartMs,
        occEndMs,
        rangeStartMs,
        rangeEndMs,
        useLocal
      );
      for (const key of keys) {
        results.push({
          event,
          occurrenceStart: occStartIso,
          occurrenceEnd: occEndIso,
          dateKey: key,
          isRecurringInstance: true,
        });
        if (results.length >= maxInstances) break;
      }
    }
    return true;
  };

  if (parsed.freq === 'WEEKLY' && parsed.byDay && parsed.byDay.length > 0) {
    const byDaySet = new Set(parsed.byDay);
    let weekOffset = 0;
    while (results.length < maxInstances) {
      const weekBase = addDaysCalendar(startDate, weekOffset * 7, useLocal);
      if (weekBase.getTime() > rangeEndMs + 7 * 86_400_000) break;
      if (parsed.until && weekBase.getTime() > parsed.until.getTime() + 7 * 86_400_000) break;

      const baseDow = useLocal ? weekBase.getDay() : weekBase.getUTCDay();
      for (let dow = 0; dow < 7; dow++) {
        if (!byDaySet.has(dow)) continue;
        const candidate = addDaysCalendar(weekBase, dow - baseDow, useLocal);
        if (candidate.getTime() < startMs) continue;
        if (!pushIfInRange(candidate)) return results;
        if (results.length >= maxInstances) return results;
      }
      weekOffset += parsed.interval;
    }
    return results;
  }

  let step = 0;
  while (results.length < maxInstances) {
    let candidate: Date;
    if (parsed.freq === 'DAILY') {
      candidate = addDaysCalendar(startDate, step * parsed.interval, useLocal);
    } else if (parsed.freq === 'WEEKLY') {
      candidate = addDaysCalendar(startDate, step * parsed.interval * 7, useLocal);
    } else if (parsed.freq === 'MONTHLY') {
      candidate = addMonthsClamped(startDate, step * parsed.interval, useLocal);
    } else {
      candidate = addMonthsClamped(startDate, step * parsed.interval * 12, useLocal);
    }

    if (candidate.getTime() > rangeEndMs) break;
    if (!pushIfInRange(candidate)) break;
    step++;
    if (step > 5000) break;
  }

  return results;
}

/**
 * Expands all events in a list while applying single-occurrence recurrence_id
 * overrides and cancellations, ignoring orphaned exceptions whose parent is deleted
 * or cross-calendar mismatches.
 */
export function expandEventsWithExceptions(
  events: readonly CalendarEvent[],
  rangeStart: Date,
  rangeEnd: Date,
  options?: ExpandOptions & { maxInstances?: number }
): EventOccurrence[] {
  const maxInstances = options?.maxInstances ?? 500;
  const suppressedKeys = new Set<string>();
  const parentEventMap = new Map<string, CalendarEvent>();
  const deletedParentIds = new Set<string>();

  for (const ev of events) {
    parentEventMap.set(ev.id, ev);
    if (ev.deleted_at !== null && !ev.recurrence_id) {
      deletedParentIds.add(ev.id);
    }
  }

  for (const ev of events) {
    if (ev.recurrence_id && ev.original_start_at) {
      const parent = parentEventMap.get(ev.recurrence_id);
      if (!parent || parent.calendar_id !== ev.calendar_id || deletedParentIds.has(ev.recurrence_id)) {
        continue;
      }
      const useLocal = Boolean(options?.useLocalDate && !parent.is_all_day);
      const origKey = dateToKey(new Date(ev.original_start_at), useLocal);
      suppressedKeys.add(`${ev.recurrence_id}::${origKey}`);
    }
  }

  const results: EventOccurrence[] = [];
  for (const ev of events) {
    if (ev.deleted_at !== null) continue;
    if (ev.recurrence_id && deletedParentIds.has(ev.recurrence_id)) continue;

    const occs = expandEventOccurrences(ev, rangeStart, rangeEnd, maxInstances, options);
    for (const occ of occs) {
      if (!ev.recurrence_id && occ.isRecurringInstance) {
        const useLocal = Boolean(options?.useLocalDate && !ev.is_all_day);
        const occStartKey = dateToKey(new Date(occ.occurrenceStart), useLocal);
        if (suppressedKeys.has(`${ev.id}::${occStartKey}`)) {
          continue;
        }
      }
      results.push(occ);
    }
  }

  return results.sort((a, b) => Date.parse(a.occurrenceStart) - Date.parse(b.occurrenceStart));
}
