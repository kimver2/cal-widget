import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  activeRecords,
  buildMonthGrid,
  buildQuickMemoEvent,
  expandEventOccurrences,
  mergeDeltaRecords,
  parseRRule,
  shouldApplyRemoteRecord,
} from '../src/index.ts';

describe('LWW sync & delta merge', () => {
  it('applies remote record only when updated_at is newer or version is higher', () => {
    const local = { id: '1', updated_at: '2026-12-01T10:00:00.000Z', deleted_at: null, version: 2 };
    const older = { id: '1', updated_at: '2026-12-01T09:59:59.000Z', deleted_at: null, version: 5 };
    const sameTimeHigherVer = { id: '1', updated_at: '2026-12-01T10:00:00.000Z', deleted_at: null, version: 3 };
    const newer = { id: '1', updated_at: '2026-12-01T10:05:00.000Z', deleted_at: null, version: 1 };

    assert.equal(shouldApplyRemoteRecord(local, older), false);
    assert.equal(shouldApplyRemoteRecord(local, sameTimeHigherVer), true);
    assert.equal(shouldApplyRemoteRecord(local, newer), true);
    assert.equal(shouldApplyRemoteRecord(undefined, older), true);
  });

  it('merges delta tombstones and filters active records', () => {
    const local = [
      buildQuickMemoEvent({
        id: 'e1',
        calendarId: 'c1',
        userId: 'u1',
        dateKey: '2026-12-09',
        title: 'Local Memo',
        nowIso: '2026-12-09T01:00:00.000Z',
      }),
    ];
    const remote = [
      {
        ...local[0],
        deleted_at: '2026-12-09T02:00:00.000Z',
        updated_at: '2026-12-09T02:00:00.000Z',
        version: 2,
      },
      buildQuickMemoEvent({
        id: 'e2',
        calendarId: 'c1',
        userId: 'u1',
        dateKey: '2026-12-10',
        title: 'Remote Memo',
        nowIso: '2026-12-09T02:00:00.000Z',
      }),
    ];

    const merged = mergeDeltaRecords(local, remote);
    assert.equal(merged.length, 2);
    const active = activeRecords(merged);
    assert.equal(active.length, 1);
    assert.equal(active[0].id, 'e2');
  });
});

describe('Month grid & RRULE expansion', () => {
  it('builds a 42-cell month grid respecting firstDayOfWeek', () => {
    const gridSun = buildMonthGrid(2026, 12, 0, new Date(2026, 11, 9));
    assert.equal(gridSun.length, 42);
    assert.equal(gridSun[0].dayOfWeek, 0);
    const todayCell = gridSun.find((c) => c.dateKey === '2026-12-09');
    assert.equal(todayCell?.isToday, true);
    assert.equal(todayCell?.isCurrentMonth, true);

    const gridMon = buildMonthGrid(2026, 12, 1, new Date(2026, 11, 9));
    assert.equal(gridMon[0].dayOfWeek, 1);
  });

  it('parses and expands WEEKLY BYDAY RRULE with exdates', () => {
    const parsed = parseRRule('FREQ=WEEKLY;INTERVAL=1;BYDAY=MO,WE,FR;COUNT=4');
    assert.deepEqual(parsed?.byDay, [1, 3, 5]);
    assert.equal(parsed?.count, 4);

    const base = buildQuickMemoEvent({
      id: 'rec-1',
      calendarId: 'c1',
      userId: 'u1',
      dateKey: '2026-12-07', // Monday
      title: 'Standup',
    });
    base.rrule = 'FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=4';
    base.exdates = ['2026-12-09T00:00:00.000Z']; // Exclude Wednesday Dec 9

    const occ = expandEventOccurrences(
      base,
      new Date('2026-12-01T00:00:00.000Z'),
      new Date('2026-12-31T23:59:59.000Z')
    );

    assert.deepEqual(
      occ.map((o) => o.dateKey),
      ['2026-12-07', '2026-12-11', '2026-12-14']
    );
  });
});
