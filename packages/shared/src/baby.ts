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

export type BabyMetricStatus = 'none' | 'low' | 'normal' | 'high';

export interface BabyAgeBenchmark {
  monthsOld: number;
  bracketLabel: string;
  feedMinMl: number;
  feedMaxMl: number;
  sleepMinMinutes: number;
  sleepMaxMinutes: number;
}

export interface BabyRangeEvaluation {
  status: BabyMetricStatus;
  statusLabel: string;
  chartMax: number;
  valueRatio: number;
  minRatio: number;
  maxRatio: number;
  midRatio: number;
}

export interface BabyRhythmSpan {
  id: string;
  startMinute: number;
  endMinute: number;
  label: string;
  isOngoing: boolean;
}

export interface BabyRhythmPoint {
  id: string;
  minute: number;
  category: 'feed' | 'food' | 'diaper' | 'temp' | 'medicine' | 'memo';
  label: string;
  amountMl?: number | null;
}

export interface BabyDayRhythm {
  sleepSpans: BabyRhythmSpan[];
  points: BabyRhythmPoint[];
}

export function getBabyAgeBenchmark(
  birthDateStr: string | null | undefined,
  targetDateStr: string
): BabyAgeBenchmark {
  const days = birthDateStr ? computeBabyDaysOld(birthDateStr, targetDateStr) : null;
  const monthsOld = days !== null ? Math.max(0, Math.floor((days - 1) / 30.4375)) : 9;

  if (monthsOld <= 1) {
    return {
      monthsOld,
      bracketLabel: '생후 0~1개월 평균',
      feedMinMl: 500,
      feedMaxMl: 750,
      sleepMinMinutes: 900,
      sleepMaxMinutes: 1020,
    };
  }
  if (monthsOld <= 3) {
    return {
      monthsOld,
      bracketLabel: '생후 2~3개월 평균',
      feedMinMl: 700,
      feedMaxMl: 950,
      sleepMinMinutes: 840,
      sleepMaxMinutes: 960,
    };
  }
  if (monthsOld <= 5) {
    return {
      monthsOld,
      bracketLabel: '생후 4~5개월 평균',
      feedMinMl: 800,
      feedMaxMl: 1000,
      sleepMinMinutes: 840,
      sleepMaxMinutes: 900,
    };
  }
  if (monthsOld <= 8) {
    return {
      monthsOld,
      bracketLabel: '생후 6~8개월 평균',
      feedMinMl: 700,
      feedMaxMl: 900,
      sleepMinMinutes: 810,
      sleepMaxMinutes: 870,
    };
  }
  if (monthsOld <= 11) {
    return {
      monthsOld,
      bracketLabel: '생후 9~11개월 평균',
      feedMinMl: 550,
      feedMaxMl: 750,
      sleepMinMinutes: 780,
      sleepMaxMinutes: 840,
    };
  }
  if (monthsOld <= 17) {
    return {
      monthsOld,
      bracketLabel: '생후 12~17개월 평균',
      feedMinMl: 400,
      feedMaxMl: 550,
      sleepMinMinutes: 750,
      sleepMaxMinutes: 810,
    };
  }
  return {
    monthsOld,
    bracketLabel: '생후 18개월+ 평균',
    feedMinMl: 350,
    feedMaxMl: 500,
    sleepMinMinutes: 690,
    sleepMaxMinutes: 780,
  };
}

export function evaluateBabyMetricAgainstRange(
  value: number,
  min: number,
  max: number
): BabyRangeEvaluation {
  let status: BabyMetricStatus;
  let statusLabel: string;
  if (value <= 0) {
    status = 'none';
    statusLabel = '기록 대기';
  } else if (value < min) {
    status = 'low';
    statusLabel = '평균보다 조금 적음';
  } else if (value <= max) {
    status = 'normal';
    statusLabel = '또래 평균 범위';
  } else {
    status = 'high';
    statusLabel = '평균보다 넉넉함';
  }

  const chartMax = Math.max(
    Math.ceil((max * 1.35) / 50) * 50,
    Math.ceil((value * 1.12) / 50) * 50,
    100
  );
  const clamp01 = (v: number): number => Math.min(1, Math.max(0, v / chartMax));
  const mid = (min + max) / 2;

  return {
    status,
    statusLabel,
    chartMax,
    valueRatio: clamp01(value),
    minRatio: clamp01(min),
    maxRatio: clamp01(max),
    midRatio: clamp01(mid),
  };
}

function getLocalMinuteOfDay(iso: string): number | null {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return null;
  return d.getHours() * 60 + d.getMinutes();
}

function formatMinuteHm(minute: number): string {
  const clamped = Math.max(0, Math.min(1439, Math.round(minute)));
  const h = String(Math.floor(clamped / 60)).padStart(2, '0');
  const m = String(clamped % 60).padStart(2, '0');
  return `${h}:${m}`;
}

export function buildBabyDayRhythm(
  logs: readonly BabyLog[],
  dateKey: string,
  nowMs = Date.now()
): BabyDayRhythm {
  const dayLogs = logs
    .filter((l) => l.deleted_at === null && toLocalKeyFromIso(l.started_at) === dateKey)
    .sort((a, b) => Date.parse(a.started_at) - Date.parse(b.started_at));

  const todayKey = toLocalKeyFromIso(new Date(nowMs).toISOString());
  const nowDate = new Date(nowMs);
  const nowMinute = nowDate.getHours() * 60 + nowDate.getMinutes();

  const sleepSpans: BabyRhythmSpan[] = [];
  const points: BabyRhythmPoint[] = [];

  for (const log of dayLogs) {
    const startMin = getLocalMinuteOfDay(log.started_at);
    if (startMin === null) continue;

    if (log.category === 'sleep') {
      let endMin: number;
      let isOngoing = false;
      if (log.ended_at) {
        const endDateKey = toLocalKeyFromIso(log.ended_at);
        const parsedEnd = getLocalMinuteOfDay(log.ended_at);
        endMin = endDateKey !== dateKey ? 1440 : parsedEnd ?? Math.min(1440, startMin + 30);
      } else {
        isOngoing = true;
        endMin = dateKey === todayKey ? Math.max(startMin + 15, nowMinute) : Math.min(1440, startMin + 60);
      }
      const clampedEnd = Math.min(1440, Math.max(startMin + 15, endMin));
      sleepSpans.push({
        id: log.id,
        startMinute: startMin,
        endMinute: clampedEnd,
        label: isOngoing
          ? `수면 중 (${formatMinuteHm(startMin)}~)`
          : `수면 ${formatMinuteHm(startMin)}~${formatMinuteHm(clampedEnd)}`,
        isOngoing,
      });
    } else {
      const hm = formatMinuteHm(startMin);
      let label = hm;
      if (log.category === 'feed') {
        label = `${hm} 수유 ${log.amount_ml ?? 0}ml`;
      } else if (log.category === 'food') {
        label = `${hm} ${log.food_text ?? '이유식'}`;
      } else if (log.category === 'diaper') {
        const kindKo = log.diaper_kind === 'pee' ? '소변' : log.diaper_kind === 'poop' ? '대변' : '소변+대변';
        label = `${hm} 기저귀 (${kindKo})`;
      } else if (log.category === 'temp') {
        label = `${hm} 체온 ${log.temperature ?? ''}°C`;
      } else if (log.category === 'medicine') {
        label = `${hm} 투약`;
      }
      points.push({
        id: log.id,
        minute: startMin,
        category: log.category,
        label,
        amountMl: log.amount_ml,
      });
    }
  }

  return { sleepSpans, points };
}
