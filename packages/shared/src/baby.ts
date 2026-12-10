import type { AllergyReaction, BabyLog } from './types.ts';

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
  category: 'feed' | 'food' | 'diaper' | 'temp' | 'medicine' | 'memo' | 'bath' | 'growth' | 'photo';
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
      } else if (log.category === 'bath') {
        label = `${hm} 목욕`;
      } else if (log.category === 'growth') {
        label = `${hm} 성장측정`;
      } else if (log.category === 'photo') {
        label = `${hm} 사진일기`;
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

// ============================================================================
// ① 다음 수유·낮잠 예상 시각 (Wake Window)
// ============================================================================

export interface BabyWakeWindowSpec {
  monthsOld: number;
  wakeWindowMinMins: number;
  wakeWindowMaxMins: number;
  feedIntervalMins: number;
}

export interface BabyNextPredictions {
  monthsOld: number;
  nextFeedAt: string | null;
  feedRemainingMins: number | null;
  isFeedOverdue: boolean;
  isSleeping: boolean;
  nextNapAt: string | null;
  napRemainingMins: number | null;
  isNapOverdue: boolean;
  wakeWindowMinMins: number;
  wakeWindowMaxMins: number;
  feedIntervalMins: number;
}

export function getBabyWakeWindowSpec(monthsOld: number): BabyWakeWindowSpec {
  if (monthsOld <= 1) {
    return { monthsOld, wakeWindowMinMins: 45, wakeWindowMaxMins: 75, feedIntervalMins: 150 };
  }
  if (monthsOld <= 3) {
    return { monthsOld, wakeWindowMinMins: 75, wakeWindowMaxMins: 110, feedIntervalMins: 180 };
  }
  if (monthsOld <= 5) {
    return { monthsOld, wakeWindowMinMins: 105, wakeWindowMaxMins: 150, feedIntervalMins: 210 };
  }
  if (monthsOld <= 8) {
    return { monthsOld, wakeWindowMinMins: 135, wakeWindowMaxMins: 180, feedIntervalMins: 240 };
  }
  if (monthsOld <= 11) {
    return { monthsOld, wakeWindowMinMins: 180, wakeWindowMaxMins: 240, feedIntervalMins: 240 };
  }
  if (monthsOld <= 17) {
    return { monthsOld, wakeWindowMinMins: 240, wakeWindowMaxMins: 330, feedIntervalMins: 270 };
  }
  return { monthsOld, wakeWindowMinMins: 300, wakeWindowMaxMins: 390, feedIntervalMins: 300 };
}

export function computeBabyNextPredictions(
  logs: readonly BabyLog[],
  birthDateStr: string | null | undefined,
  nowMs = Date.now(),
  customFeedIntervalMins?: number | null,
  customWakeWindowMins?: number | null
): BabyNextPredictions {
  const todayKey = toLocalKeyFromIso(new Date(nowMs).toISOString());
  const days = birthDateStr ? computeBabyDaysOld(birthDateStr, todayKey) : null;
  const monthsOld = days !== null ? Math.max(0, Math.floor((days - 1) / 30.4375)) : 9;
  const spec = getBabyWakeWindowSpec(monthsOld);

  const feedIntervalMins =
    customFeedIntervalMins && customFeedIntervalMins > 0
      ? customFeedIntervalMins
      : spec.feedIntervalMins;
  const targetWakeMins =
    customWakeWindowMins && customWakeWindowMins > 0
      ? customWakeWindowMins
      : Math.round((spec.wakeWindowMinMins + spec.wakeWindowMaxMins) / 2);

  const active = logs
    .filter((l) => l.deleted_at === null)
    .sort((a, b) => Date.parse(b.started_at) - Date.parse(a.started_at));

  const latestFeed = active.find((l) => l.category === 'feed' || l.category === 'food') ?? null;
  let nextFeedAt: string | null = null;
  let feedRemainingMins: number | null = null;
  let isFeedOverdue = false;

  if (latestFeed) {
    const feedStartMs = Date.parse(latestFeed.started_at);
    if (!Number.isNaN(feedStartMs)) {
      const nextMs = feedStartMs + feedIntervalMins * 60_000;
      nextFeedAt = new Date(nextMs).toISOString();
      feedRemainingMins = Math.round((nextMs - nowMs) / 60_000);
      isFeedOverdue = feedRemainingMins <= 0;
    }
  }

  const activeSleep = active.find((l) => l.category === 'sleep' && !l.ended_at) ?? null;
  const isSleeping = activeSleep !== null;
  let nextNapAt: string | null = null;
  let napRemainingMins: number | null = null;
  let isNapOverdue = false;

  if (!isSleeping) {
    const latestEndedSleep = active.find((l) => l.category === 'sleep' && Boolean(l.ended_at)) ?? null;
    if (latestEndedSleep?.ended_at) {
      const wakeMs = Date.parse(latestEndedSleep.ended_at);
      if (!Number.isNaN(wakeMs)) {
        const nextNapMs = wakeMs + targetWakeMins * 60_000;
        nextNapAt = new Date(nextNapMs).toISOString();
        napRemainingMins = Math.round((nextNapMs - nowMs) / 60_000);
        isNapOverdue = napRemainingMins <= 0;
      }
    }
  }

  return {
    monthsOld,
    nextFeedAt,
    feedRemainingMins,
    isFeedOverdue,
    isSleeping,
    nextNapAt,
    napRemainingMins,
    isNapOverdue,
    wakeWindowMinMins: spec.wakeWindowMinMins,
    wakeWindowMaxMins: spec.wakeWindowMaxMins,
    feedIntervalMins,
  };
}

// ============================================================================
// ③ 성장 기록 & WHO 50백분위수 기준선
// ============================================================================

export interface BabyGrowthPoint {
  id: string;
  dateKey: string;
  startedAt: string;
  monthsOld: number;
  weightKg: number | null;
  heightCm: number | null;
  headCm: number | null;
  memo: string;
}

export interface WhoGrowthReference {
  monthsOld: number;
  weightKgP50: number;
  heightCmP50: number;
  headCmP50: number;
}

const WHO_MONTH_ANCHORS = [0, 1, 2, 3, 4, 6, 9, 12, 15, 18, 24] as const;
const WHO_WEIGHT_BOY = [3.3, 4.5, 5.6, 6.4, 7.0, 7.9, 8.9, 9.6, 10.3, 10.9, 12.2];
const WHO_WEIGHT_GIRL = [3.2, 4.2, 5.1, 5.8, 6.4, 7.3, 8.2, 8.9, 9.6, 10.2, 11.5];
const WHO_HEIGHT_BOY = [49.9, 54.7, 58.4, 61.4, 63.9, 67.6, 72.0, 75.7, 79.1, 82.3, 87.8];
const WHO_HEIGHT_GIRL = [49.1, 53.7, 57.1, 59.8, 62.1, 65.7, 70.1, 74.0, 77.5, 80.7, 86.4];
const WHO_HEAD_BOY = [34.5, 37.3, 39.1, 40.5, 41.6, 43.3, 45.0, 46.1, 46.9, 47.4, 48.3];
const WHO_HEAD_GIRL = [33.9, 36.5, 38.3, 39.5, 40.6, 42.2, 43.8, 44.9, 45.7, 46.2, 47.2];

function interpolateWhoTable(monthsOld: number, values: readonly number[]): number {
  const clamped = Math.max(0, Math.min(24, monthsOld));
  for (let i = 0; i < WHO_MONTH_ANCHORS.length - 1; i++) {
    const m0 = WHO_MONTH_ANCHORS[i]!;
    const m1 = WHO_MONTH_ANCHORS[i + 1]!;
    if (clamped >= m0 && clamped <= m1) {
      const ratio = m1 === m0 ? 0 : (clamped - m0) / (m1 - m0);
      const v = values[i]! + (values[i + 1]! - values[i]!) * ratio;
      return Math.round(v * 10) / 10;
    }
  }
  return values[values.length - 1]!;
}

export function getWhoGrowthReference(
  monthsOld: number,
  gender: 'female' | 'male' | 'unknown' = 'female'
): WhoGrowthReference {
  const isMale = gender === 'male';
  return {
    monthsOld,
    weightKgP50: interpolateWhoTable(monthsOld, isMale ? WHO_WEIGHT_BOY : WHO_WEIGHT_GIRL),
    heightCmP50: interpolateWhoTable(monthsOld, isMale ? WHO_HEIGHT_BOY : WHO_HEIGHT_GIRL),
    headCmP50: interpolateWhoTable(monthsOld, isMale ? WHO_HEAD_BOY : WHO_HEAD_GIRL),
  };
}

export function extractBabyGrowthSeries(
  logs: readonly BabyLog[],
  birthDateStr: string | null | undefined
): BabyGrowthPoint[] {
  return logs
    .filter(
      (l) =>
        l.deleted_at === null &&
        l.category === 'growth' &&
        (l.weight_kg != null || l.height_cm != null || l.head_cm != null)
    )
    .sort((a, b) => Date.parse(a.started_at) - Date.parse(b.started_at))
    .map((l) => {
      const dateKey = toLocalKeyFromIso(l.started_at);
      const days = birthDateStr ? computeBabyDaysOld(birthDateStr, dateKey) : null;
      const monthsOld = days !== null ? Math.max(0, Math.round(((days - 1) / 30.4375) * 10) / 10) : 0;
      return {
        id: l.id,
        dateKey,
        startedAt: l.started_at,
        monthsOld,
        weightKg: l.weight_kg ?? null,
        heightCm: l.height_cm ?? null,
        headCm: l.head_cm ?? null,
        memo: l.memo,
      };
    });
}

// ============================================================================
// ④ 주간/월간 육아 추세 & 병원 제출용 CSV 내보내기
// ============================================================================

export interface BabyTrendDay {
  dateKey: string;
  totalFeedMl: number;
  feedCount: number;
  totalSleepMinutes: number;
  peeCount: number;
  poopCount: number;
  maxTemp: number | null;
}

export function buildBabyTrendSeries(
  logs: readonly BabyLog[],
  endDateKey: string,
  days: 7 | 30 = 7
): BabyTrendDay[] {
  const result: BabyTrendDay[] = [];
  const startOffset = -(days - 1);
  for (let offset = startOffset; offset <= 0; offset++) {
    const dk = addDaysKey(endDateKey, offset);
    if (!dk) continue;
    const sum = summarizeBabyLogsForDate(logs, dk);
    const dayTemps = logs
      .filter(
        (l) =>
          l.deleted_at === null &&
          l.category === 'temp' &&
          l.temperature != null &&
          toLocalKeyFromIso(l.started_at) === dk
      )
      .map((l) => l.temperature as number);
    result.push({
      dateKey: dk,
      totalFeedMl: sum.totalFeedMl,
      feedCount: sum.feedCount,
      totalSleepMinutes: sum.totalSleepMinutes,
      peeCount: sum.peeCount,
      poopCount: sum.poopCount,
      maxTemp: dayTemps.length > 0 ? Math.max(...dayTemps) : null,
    });
  }
  return result;
}

function escapeCsvCell(raw: string | number | boolean | null | undefined): string {
  const s = raw === null || raw === undefined ? '' : String(raw);
  const safe = /^[=+\-@\t\r]/.test(s) ? `'${s}` : s;
  if (/[",\n\r]/.test(safe)) {
    return `"${safe.replace(/"/g, '""')}"`;
  }
  return safe;
}

function categoryKoLabel(cat: BabyLog['category']): string {
  switch (cat) {
    case 'feed':
      return '수유';
    case 'food':
      return '이유식';
    case 'sleep':
      return '수면';
    case 'diaper':
      return '기저귀';
    case 'temp':
      return '체온';
    case 'medicine':
      return '투약';
    case 'bath':
      return '목욕';
    case 'growth':
      return '성장측정';
    case 'photo':
      return '사진일기';
    case 'memo':
    default:
      return '메모';
  }
}

export function exportBabyLogsToCsv(logs: readonly BabyLog[], babyName = '우리 아기'): string {
  const header = [
    '아기이름',
    '날짜',
    '시작시각',
    '종료시각',
    '분류',
    '수유량(ml)',
    '체온(C)',
    '이유식/식재료',
    '새식재료',
    '알레르기반응',
    '기저귀',
    '몸무게(kg)',
    '키(cm)',
    '머리둘레(cm)',
    '메모',
    '기록자',
  ].join(',');

  const active = logs
    .filter((l) => l.deleted_at === null)
    .sort((a, b) => Date.parse(b.started_at) - Date.parse(a.started_at));

  const rows = active.map((l) => {
    const startDate = new Date(l.started_at);
    const dateKey = toLocalKeyFromIso(l.started_at);
    const startHm = Number.isNaN(startDate.getTime())
      ? l.started_at
      : `${String(startDate.getHours()).padStart(2, '0')}:${String(startDate.getMinutes()).padStart(2, '0')}`;
    const endDate = l.ended_at ? new Date(l.ended_at) : null;
    const endHm =
      endDate && !Number.isNaN(endDate.getTime())
        ? `${String(endDate.getHours()).padStart(2, '0')}:${String(endDate.getMinutes()).padStart(2, '0')}`
        : '';
    const diaperKo =
      l.diaper_kind === 'pee'
        ? '소변'
        : l.diaper_kind === 'poop'
          ? '대변'
          : l.diaper_kind === 'both'
            ? '소변+대변'
            : '';
    const allergyKo =
      l.allergy_reaction === 'none'
        ? '이상없음'
        : l.allergy_reaction === 'mild'
          ? '경미'
          : l.allergy_reaction === 'severe'
            ? '주의'
            : '';

    return [
      babyName,
      dateKey,
      startHm,
      endHm,
      categoryKoLabel(l.category),
      l.amount_ml ?? '',
      l.temperature ?? '',
      l.food_text ?? '',
      l.is_new_food ? 'Y' : '',
      allergyKo,
      diaperKo,
      l.weight_kg ?? '',
      l.height_cm ?? '',
      l.head_cm ?? '',
      l.memo ?? '',
      l.recorded_by_name ?? '',
    ]
      .map(escapeCsvCell)
      .join(',');
  });

  return `\uFEFF${[header, ...rows].join('\n')}`;
}

// ============================================================================
// ⑤ 이유식 새 식재료 / 알레르기 반응 체크리스트
// ============================================================================

export interface BabyFoodChecklistItem {
  foodName: string;
  firstTriedDateKey: string;
  tryCount: number;
  isNewFood: boolean;
  latestReaction: AllergyReaction | null;
}

export function extractNewFoodChecklist(logs: readonly BabyLog[]): BabyFoodChecklistItem[] {
  const map = new Map<string, BabyFoodChecklistItem>();
  const sorted = logs
    .filter((l) => l.deleted_at === null && l.category === 'food' && Boolean(l.food_text?.trim()))
    .sort((a, b) => Date.parse(a.started_at) - Date.parse(b.started_at));

  for (const log of sorted) {
    const name = log.food_text!.trim();
    const dateKey = toLocalKeyFromIso(log.started_at);
    const prev = map.get(name);
    if (!prev) {
      map.set(name, {
        foodName: name,
        firstTriedDateKey: dateKey,
        tryCount: 1,
        isNewFood: Boolean(log.is_new_food),
        latestReaction: log.allergy_reaction ?? null,
      });
    } else {
      prev.tryCount += 1;
      if (log.is_new_food) prev.isNewFood = true;
      if (log.allergy_reaction) prev.latestReaction = log.allergy_reaction;
    }
  }

  return Array.from(map.values()).sort((a, b) =>
    b.firstTriedDateKey.localeCompare(a.firstTriedDateKey)
  );
}
