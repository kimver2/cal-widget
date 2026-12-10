import type { BabyLog } from './types.ts';

export interface BabyMilestoneItem {
  title: string;
  dateKey: string;
  rrule: string | null;
  color: string;
  description: string;
}

export interface BabyDaySummary {
  dateKey: string;
  totalFeedMl: number;
  feedCount: number;
  foodItems: string[];
  totalSleepMinutes: number;
  activeSleep: BabyLog | null;
  peeCount: number;
  poopCount: number;
  latestTemp: BabyLog | null;
  latestFeed: BabyLog | null;
  latestSleep: BabyLog | null;
}

function parseDateParts(dateStr: string): { y: number; m: number; d: number } | null {
  const m = /^(\d{4})-(\d{2})-(\d{2})/.exec(dateStr.trim());
  if (!m) return null;
  const year = Number(m[1]);
  const month = Number(m[2]);
  const day = Number(m[3]);
  const dt = new Date(Date.UTC(year, month - 1, day));
  if (
    dt.getUTCFullYear() !== year ||
    dt.getUTCMonth() !== month - 1 ||
    dt.getUTCDate() !== day
  ) {
    return null;
  }
  return { y: year, m: month, d: day };
}

function addDaysKey(dateStr: string, days: number): string | null {
  const parts = parseDateParts(dateStr);
  if (!parts) return null;
  const dt = new Date(Date.UTC(parts.y, parts.m - 1, parts.d + days));
  const y = dt.getUTCFullYear();
  const m = String(dt.getUTCMonth() + 1).padStart(2, '0');
  const d = String(dt.getUTCDate()).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

function addMonthsKey(dateStr: string, months: number): string | null {
  const parts = parseDateParts(dateStr);
  if (!parts) return null;
  const rawMonth = parts.m - 1 + months;
  const targetYear = parts.y + Math.floor(rawMonth / 12);
  const targetMonthIdx = ((rawMonth % 12) + 12) % 12;
  const lastDayOfTarget = new Date(Date.UTC(targetYear, targetMonthIdx + 1, 0)).getUTCDate();
  const clampedDay = Math.min(parts.d, lastDayOfTarget);
  const y = String(targetYear).padStart(4, '0');
  const m = String(targetMonthIdx + 1).padStart(2, '0');
  const d = String(clampedDay).padStart(2, '0');
  return `${y}-${m}-${d}`;
}

/** 출생 당일 = 1일차, 100일째 = 100 반환 */
export function computeBabyDaysOld(birthDateStr: string, targetDateStr: string): number | null {
  const b = parseDateParts(birthDateStr);
  const t = parseDateParts(targetDateStr);
  if (!b || !t) return null;
  const bMs = Date.UTC(b.y, b.m - 1, b.d);
  const tMs = Date.UTC(t.y, t.m - 1, t.d);
  const diffDays = Math.floor((tMs - bMs) / 86_400_000);
  if (diffDays < 0) return null;
  return diffDays + 1;
}

export function formatBabyAgeLabel(
  babyName: string,
  birthDateStr: string,
  targetDateStr: string
): string | null {
  const days = computeBabyDaysOld(birthDateStr, targetDateStr);
  if (days === null) return null;
  const name = babyName.trim() || '우리 아기';
  if (days === 1) return `👶 ${name} 태어난 날 🎉`;
  if (days === 50) return `👶 ${name} 생후 50일 🎉`;
  if (days === 100) return `👶 ${name} 100일 🎉`;
  if (days === 200) return `👶 ${name} 200일 🎉`;
  if (days === 365 || days === 366) {
    const firstBday = addMonthsKey(birthDateStr, 12);
    if (firstBday === targetDateStr) return `🎂 ${name} 첫돌 🎉`;
  }
  const months = Math.floor((days - 1) / 30.4375);
  if (months >= 1) {
    return `👶 ${name} 생후 ${months}개월 (D+${days})`;
  }
  return `👶 ${name} 생후 D+${days}일`;
}

export function buildBabyMilestonesAndVaccines(
  babyName: string,
  birthDateStr: string
): BabyMilestoneItem[] {
  const name = babyName.trim() || '우리 아기';
  const items: BabyMilestoneItem[] = [];

  const milestoneDefs: Array<{ days?: number; months?: number; title: string; rrule: string | null; desc: string }> = [
    { days: 49, title: `🎉 ${name} 50일`, rrule: null, desc: '생후 50일 기념일' },
    { days: 99, title: `🎉 ${name} 백일 (100일)`, rrule: null, desc: '생후 100일 기념일' },
    { days: 199, title: `🎉 ${name} 200일`, rrule: null, desc: '생후 200일 기념일' },
    { days: 299, title: `🎉 ${name} 300일`, rrule: null, desc: '생후 300일 기념일' },
    { months: 12, title: `🎂 ${name} 생일 (첫돌)`, rrule: 'FREQ=YEARLY', desc: '매년 반복 생일' },
  ];

  for (const m of milestoneDefs) {
    const dateKey =
      m.days !== undefined ? addDaysKey(birthDateStr, m.days) : addMonthsKey(birthDateStr, m.months ?? 0);
    if (dateKey) {
      items.push({
        title: m.title,
        dateKey,
        rrule: m.rrule,
        color: '#EC4899',
        description: m.desc,
      });
    }
  }

  const vaccineDefs: Array<{ months: number; title: string; desc: string }> = [
    { months: 1, title: `💉 ${name} 1개월 예방접종 (B형간염 2차)`, desc: '국가필수 예방접종 (생후 1개월)' },
    { months: 2, title: `💉 ${name} 2개월 예방접종 (DTaP·폴리오·폐렴구균 1차)`, desc: '국가필수 예방접종 (생후 2개월)' },
    { months: 4, title: `💉 ${name} 4개월 예방접종 & 영유아 검진 1차`, desc: '국가필수 예방접종 및 1차 영유아 건강검진' },
    { months: 6, title: `💉 ${name} 6개월 예방접종 (DTaP·B형간염 3차 등)`, desc: '국가필수 예방접종 (생후 6개월)' },
    { months: 9, title: `🩺 ${name} 영유아 건강검진 2차`, desc: '생후 9~12개월 영유아 건강검진' },
    { months: 12, title: `💉 ${name} 돌(12개월) 예방접종 (MMR·수두 등)`, desc: '국가필수 예방접종 (생후 12개월)' },
  ];

  for (const v of vaccineDefs) {
    const dateKey = addMonthsKey(birthDateStr, v.months);
    if (dateKey) {
      items.push({
        title: v.title,
        dateKey,
        rrule: null,
        color: '#10B981',
        description: v.desc,
      });
    }
  }

  return items;
}

function toLocalKeyFromIso(iso: string): string {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return iso.slice(0, 10);
  const y = d.getFullYear();
  const m = String(d.getMonth() + 1).padStart(2, '0');
  const day = String(d.getDate()).padStart(2, '0');
  return `${y}-${m}-${day}`;
}

export function summarizeBabyLogsForDate(logs: readonly BabyLog[], dateKey: string): BabyDaySummary {
  const active = logs
    .filter((l) => l.deleted_at === null)
    .sort((a, b) => Date.parse(b.started_at) - Date.parse(a.started_at));

  const dayLogs = active.filter((l) => toLocalKeyFromIso(l.started_at) === dateKey);

  let totalFeedMl = 0;
  let feedCount = 0;
  const foodItems: string[] = [];
  let totalSleepMinutes = 0;
  let peeCount = 0;
  let poopCount = 0;

  for (const log of dayLogs) {
    if (log.category === 'feed') {
      feedCount += 1;
      if (typeof log.amount_ml === 'number') totalFeedMl += log.amount_ml;
    } else if (log.category === 'food') {
      if (log.food_text) foodItems.push(log.food_text);
    } else if (log.category === 'sleep' && log.ended_at) {
      const mins = Math.max(0, Math.round((Date.parse(log.ended_at) - Date.parse(log.started_at)) / 60_000));
      totalSleepMinutes += mins;
    } else if (log.category === 'diaper') {
      if (log.diaper_kind === 'pee') peeCount += 1;
      else if (log.diaper_kind === 'poop') poopCount += 1;
      else if (log.diaper_kind === 'both') {
        peeCount += 1;
        poopCount += 1;
      }
    }
  }

  return {
    dateKey,
    totalFeedMl,
    feedCount,
    foodItems,
    totalSleepMinutes,
    activeSleep: active.find((l) => l.category === 'sleep' && !l.ended_at) ?? null,
    peeCount,
    poopCount,
    latestTemp: active.find((l) => l.category === 'temp') ?? null,
    latestFeed: active.find((l) => l.category === 'feed' || l.category === 'food') ?? null,
    latestSleep: active.find((l) => l.category === 'sleep') ?? null,
  };
}
