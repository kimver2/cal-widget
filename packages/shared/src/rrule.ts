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

const DAY_CODE_TO_INDEX: Record<string, number> = {
  SU: 0,
  MO: 1,
  TU: 2,
  WE: 3,
  TH: 4,
  FR: 5,
  SA: 6,
};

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
        // Support basic YYYYMMDD or YYYYMMDDTHHMMSSZ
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

function addMonthsUTC(date: Date, months: number): Date {
  const d = new Date(date.getTime());
  const targetMonth = d.getUTCMonth() + months;
  d.setUTCMonth(targetMonth);
  return d;
}

/**
 * Expands a CalendarEvent (non-recurring or recurring with RRULE + exdates)
 * into concrete EventOccurrence items intersecting [rangeStart, rangeEnd].
 */
export function expandEventOccurrences(
  event: CalendarEvent,
  rangeStart: Date,
  rangeEnd: Date,
  maxInstances = 500
): EventOccurrence[] {
  if (event.deleted_at !== null) return [];

  const startMs = Date.parse(event.start_at);
  const endMs = Date.parse(event.end_at);
  const durationMs = Math.max(0, endMs - startMs);
  const rangeStartMs = rangeStart.getTime();
  const rangeEndMs = rangeEnd.getTime();

  if (!event.rrule) {
    if (endMs < rangeStartMs || startMs > rangeEndMs) return [];
    return [
      {
        event,
        occurrenceStart: event.start_at,
        occurrenceEnd: event.end_at,
        dateKey: toDateKey(new Date(startMs)),
        isRecurringInstance: false,
      },
    ];
  }

  const parsed = parseRRule(event.rrule);
  if (!parsed) return [];

  const exdateKeys = new Set(event.exdates.map((iso) => toDateKey(new Date(iso))));
  const results: EventOccurrence[] = [];
  const startDate = new Date(startMs);
  let generatedCount = 0;

  const pushIfInRange = (occStart: Date): boolean => {
    if (parsed.until && occStart.getTime() > parsed.until.getTime()) return false;
    if (parsed.count !== undefined && generatedCount >= parsed.count) return false;
    generatedCount++;

    const occStartMs = occStart.getTime();
    const occEndMs = occStartMs + durationMs;
    const key = toDateKey(occStart);
    if (!exdateKeys.has(key) && occEndMs >= rangeStartMs && occStartMs <= rangeEndMs) {
      results.push({
        event,
        occurrenceStart: occStart.toISOString(),
        occurrenceEnd: new Date(occEndMs).toISOString(),
        dateKey: key,
        isRecurringInstance: true,
      });
    }
    return true;
  };

  if (parsed.freq === 'WEEKLY' && parsed.byDay && parsed.byDay.length > 0) {
    const byDaySet = new Set(parsed.byDay);
    let weekOffset = 0;
    while (results.length < maxInstances) {
      const weekBase = new Date(startDate.getTime() + weekOffset * 7 * 86_400_000);
      if (weekBase.getTime() > rangeEndMs + 7 * 86_400_000) break;
      if (parsed.until && weekBase.getTime() > parsed.until.getTime() + 7 * 86_400_000) break;

      const baseDow = weekBase.getUTCDay();
      const sundayMs = weekBase.getTime() - baseDow * 86_400_000;
      for (let dow = 0; dow < 7; dow++) {
        if (!byDaySet.has(dow)) continue;
        const candidate = new Date(sundayMs + dow * 86_400_000);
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
      candidate = new Date(startMs + step * parsed.interval * 86_400_000);
    } else if (parsed.freq === 'WEEKLY') {
      candidate = new Date(startMs + step * parsed.interval * 7 * 86_400_000);
    } else if (parsed.freq === 'MONTHLY') {
      candidate = addMonthsUTC(startDate, step * parsed.interval);
    } else {
      candidate = addMonthsUTC(startDate, step * parsed.interval * 12);
    }

    if (candidate.getTime() > rangeEndMs) break;
    if (!pushIfInRange(candidate)) break;
    step++;
    if (step > 5000) break;
  }

  return results;
}
