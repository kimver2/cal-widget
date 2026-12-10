import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import {
  buildBabyDayRhythm,
  buildBabyTrendSeries,
  computeBabyNextPredictions,
  evaluateBabyMetricAgainstRange,
  exportBabyLogsToCsv,
  extractBabyGrowthSeries,
  extractNewFoodChecklist,
  getBabyAgeBenchmark,
  getWhoGrowthReference,
  type BabyLog,
} from '../src/index.ts';

function makeLog(partial: Partial<BabyLog> & Pick<BabyLog, 'id' | 'category' | 'started_at'>): BabyLog {
  return {
    baby_id: 'baby-1',
    ended_at: null,
    amount_ml: null,
    food_text: null,
    diaper_kind: null,
    temperature: null,
    memo: '',
    recorded_by: 'user-1',
    recorded_by_name: '엄마',
    created_at: partial.started_at,
    updated_at: partial.started_at,
    deleted_at: null,
    ...partial,
  };
}

describe('Baby age benchmarks & range evaluation', () => {
  it('returns 9-11 month benchmark for Shin Yuha (2026-02-11) on 2026-12-10', () => {
    const bm = getBabyAgeBenchmark('2026-02-11', '2026-12-10');
    assert.equal(bm.monthsOld, 9);
    assert.equal(bm.bracketLabel, '생후 9~11개월 평균');
    assert.equal(bm.feedMinMl, 550);
    assert.equal(bm.feedMaxMl, 750);
    assert.equal(bm.sleepMinMinutes, 780);
    assert.equal(bm.sleepMaxMinutes, 840);
  });

  it('maps other age brackets accurately', () => {
    assert.equal(getBabyAgeBenchmark('2026-12-01', '2026-12-10').bracketLabel, '생후 0~1개월 평균');
    assert.equal(getBabyAgeBenchmark('2026-08-01', '2026-12-10').bracketLabel, '생후 4~5개월 평균');
    assert.equal(getBabyAgeBenchmark('2025-10-01', '2026-12-10').bracketLabel, '생후 12~17개월 평균');
    assert.equal(getBabyAgeBenchmark('2024-11-01', '2026-12-10').bracketLabel, '생후 18개월+ 평균');
  });

  it('evaluates none / low / normal / high statuses with clamped ratios', () => {
    const noneEval = evaluateBabyMetricAgainstRange(0, 550, 750);
    assert.equal(noneEval.status, 'none');
    assert.equal(noneEval.statusLabel, '기록 대기');
    assert.equal(noneEval.valueRatio, 0);

    const lowEval = evaluateBabyMetricAgainstRange(400, 550, 750);
    assert.equal(lowEval.status, 'low');
    assert.equal(lowEval.statusLabel, '평균보다 조금 적음');

    const normalEval = evaluateBabyMetricAgainstRange(640, 550, 750);
    assert.equal(normalEval.status, 'normal');
    assert.equal(normalEval.statusLabel, '또래 평균 범위');
    assert.ok(normalEval.valueRatio >= normalEval.minRatio && normalEval.valueRatio <= normalEval.maxRatio);

    const highEval = evaluateBabyMetricAgainstRange(950, 550, 750);
    assert.equal(highEval.status, 'high');
    assert.equal(highEval.statusLabel, '평균보다 넉넉함');
    assert.ok(highEval.valueRatio > 0 && highEval.valueRatio <= 1);
  });
});

describe('Baby 24h day rhythm builder', () => {
  it('builds sleep spans and point markers for local date', () => {
    const startFeed = new Date(2026, 11, 10, 7, 30, 0).toISOString();
    const startSleep = new Date(2026, 11, 10, 10, 0, 0).toISOString();
    const endSleep = new Date(2026, 11, 10, 11, 30, 0).toISOString();
    const startFood = new Date(2026, 11, 10, 12, 15, 0).toISOString();
    const startDiaper = new Date(2026, 11, 10, 13, 0, 0).toISOString();

    const logs: BabyLog[] = [
      makeLog({ id: '1', category: 'feed', started_at: startFeed, amount_ml: 160 }),
      makeLog({ id: '2', category: 'sleep', started_at: startSleep, ended_at: endSleep }),
      makeLog({ id: '3', category: 'food', started_at: startFood, food_text: '소고기죽' }),
      makeLog({ id: '4', category: 'diaper', started_at: startDiaper, diaper_kind: 'pee' }),
    ];

    const rhythm = buildBabyDayRhythm(logs, '2026-12-10', new Date(2026, 11, 10, 15, 0, 0).getTime());
    assert.equal(rhythm.sleepSpans.length, 1);
    assert.equal(rhythm.sleepSpans[0].startMinute, 600);
    assert.equal(rhythm.sleepSpans[0].endMinute, 690);
    assert.equal(rhythm.sleepSpans[0].isOngoing, false);

    assert.equal(rhythm.points.length, 3);
    assert.equal(rhythm.points[0].category, 'feed');
    assert.equal(rhythm.points[0].minute, 450);
    assert.equal(rhythm.points[1].category, 'food');
    assert.equal(rhythm.points[2].category, 'diaper');
  });
});

describe('Baby care extensions (predictions, growth, trend/CSV, new food)', () => {
  it('computes next feed and nap wake window predictions', () => {
    const baseMs = new Date(2026, 11, 10, 12, 0, 0).getTime();
    const logs: BabyLog[] = [
      makeLog({
        id: 'f1',
        category: 'feed',
        started_at: new Date(baseMs - 180 * 60_000).toISOString(),
        amount_ml: 160,
      }),
      makeLog({
        id: 's1',
        category: 'sleep',
        started_at: new Date(baseMs - 240 * 60_000).toISOString(),
        ended_at: new Date(baseMs - 150 * 60_000).toISOString(),
      }),
    ];
    // 9개월(2026-02-11생): 기본 수유간격 240분 -> 60분 후, 깨시 평균 210분 -> 60분 후
    const pred = computeBabyNextPredictions(logs, '2026-02-11', baseMs);
    assert.equal(pred.monthsOld, 9);
    assert.equal(pred.feedRemainingMins, 60);
    assert.equal(pred.isFeedOverdue, false);
    assert.equal(pred.isSleeping, false);
    assert.equal(pred.napRemainingMins, 60);
    assert.equal(pred.isNapOverdue, false);
  });

  it('extracts growth series and WHO p50 reference', () => {
    const who = getWhoGrowthReference(9, 'female');
    assert.equal(who.weightKgP50, 8.2);
    assert.equal(who.heightCmP50, 70.1);
    const logs: BabyLog[] = [
      makeLog({
        id: 'g1',
        category: 'growth',
        started_at: '2026-12-10T09:00:00.000Z',
        weight_kg: 8.5,
        height_cm: 71.2,
        head_cm: 44.0,
      }),
    ];
    const series = extractBabyGrowthSeries(logs, '2026-02-11');
    assert.equal(series.length, 1);
    assert.equal(series[0].weightKg, 8.5);
    assert.equal(series[0].heightCm, 71.2);
  });

  it('builds 7-day trend series and escapes CSV safely against formula injection', () => {
    const logs: BabyLog[] = [
      makeLog({
        id: 'f1',
        category: 'feed',
        started_at: new Date(2026, 11, 10, 9, 0, 0).toISOString(),
        amount_ml: 200,
        memo: '=CMD("calc")',
      }),
    ];
    const trend = buildBabyTrendSeries(logs, '2026-12-10', 7);
    assert.equal(trend.length, 7);
    assert.equal(trend[6].totalFeedMl, 200);

    const csv = exportBabyLogsToCsv(logs, '신유하');
    assert.ok(csv.startsWith('\uFEFF'));
    assert.ok(csv.includes("'=CMD"));
  });

  it('aggregates new food checklist with allergy reactions', () => {
    const logs: BabyLog[] = [
      makeLog({
        id: 'fd1',
        category: 'food',
        started_at: '2026-12-08T03:00:00.000Z',
        food_text: '계란노른자',
        is_new_food: true,
        allergy_reaction: 'mild',
      }),
      makeLog({
        id: 'fd2',
        category: 'food',
        started_at: '2026-12-10T03:00:00.000Z',
        food_text: '계란노른자',
        is_new_food: false,
        allergy_reaction: 'none',
      }),
    ];
    const list = extractNewFoodChecklist(logs);
    assert.equal(list.length, 1);
    assert.equal(list[0].tryCount, 2);
    assert.equal(list[0].isNewFood, true);
    assert.equal(list[0].latestReaction, 'none');
  });
});
