import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import {
  buildBabyDayRhythm,
  evaluateBabyMetricAgainstRange,
  getBabyAgeBenchmark,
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
