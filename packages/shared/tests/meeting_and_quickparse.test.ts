import assert from 'node:assert/strict';
import { describe, it } from 'node:test';
import {
  parseMeetingDescription,
  parseQuickEventInput,
  serializeMeetingDescription,
} from '../src/index.ts';

describe('Meeting client meta helpers', () => {
  it('round-trips client metadata and body text cleanly', () => {
    const serialized = serializeMeetingDescription(
      {
        clientName: '김철수',
        clientPhone: '010-1234-5678',
        propertyInfo: '반포자이 101동 1202호',
      },
      '전세 재계약 조건 협의'
    );
    const parsed = parseMeetingDescription(serialized);
    assert.equal(parsed.meta.clientName, '김철수');
    assert.equal(parsed.meta.clientPhone, '010-1234-5678');
    assert.equal(parsed.meta.propertyInfo, '반포자이 101동 1202호');
    assert.equal(parsed.body, '전세 재계약 조건 협의');
  });

  it('preserves plain description without adding headers when meta is empty', () => {
    const serialized = serializeMeetingDescription(
      { clientName: '', clientPhone: '', propertyInfo: '' },
      '일반 메모 내용'
    );
    assert.equal(serialized, '일반 메모 내용');
    const parsed = parseMeetingDescription('일반 메모 내용');
    assert.equal(parsed.meta.clientName, '');
    assert.equal(parsed.body, '일반 메모 내용');
  });
});

describe('Quick event natural language parser', () => {
  const baseNow = new Date(2026, 11, 10, 9, 0, 0); // 2026-12-10 목요일

  it('parses relative date and Korean afternoon half-hour time', () => {
    const parsed = parseQuickEventInput('내일 오후 2시 반 반포자이 고객미팅', baseNow);
    assert.ok(parsed);
    assert.equal(parsed.dateKey, '2026-12-11');
    assert.equal(parsed.isAllDay, false);
    assert.equal(parsed.startTime, '14:30');
    assert.equal(parsed.endTime, '15:30');
    assert.equal(parsed.title, '반포자이 고객미팅');
    assert.equal(parsed.colorOverride, '#2563EB');
    assert.deepEqual(parsed.reminderMinutes, [30, 10]);
  });

  it('parses M/D and HH:mm format for contract events', () => {
    const parsed = parseQuickEventInput('12/25 14:00 래미안 계약 잔금', baseNow);
    assert.ok(parsed);
    assert.equal(parsed.dateKey, '2026-12-25');
    assert.equal(parsed.isAllDay, false);
    assert.equal(parsed.startTime, '14:00');
    assert.equal(parsed.endTime, '15:00');
    assert.equal(parsed.title, '래미안 계약 잔금');
    assert.equal(parsed.colorOverride, '#EF4444');
  });

  it('parses all-day events without time and next-week weekday expressions', () => {
    const allDay = parseQuickEventInput('모레 병원 예약', baseNow);
    assert.ok(allDay);
    assert.equal(allDay.dateKey, '2026-12-12');
    assert.equal(allDay.isAllDay, true);
    assert.equal(allDay.title, '병원 예약');

    const nextWeek = parseQuickEventInput('다음주 월요일 10시 임장', baseNow);
    assert.ok(nextWeek);
    assert.equal(nextWeek.dateKey, '2026-12-14');
    assert.equal(nextWeek.isAllDay, false);
    assert.equal(nextWeek.startTime, '10:00');
    assert.equal(nextWeek.title, '임장');
    assert.equal(nextWeek.colorOverride, '#10B981');
  });
});
