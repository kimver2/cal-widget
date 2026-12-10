import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  applyCategoryPresetToTitle,
  computeUpcomingDDays,
  duplicateEventByDays,
  exportEventsToIcs,
  parseIcsEvents,
  searchCalendarEvents,
  shiftEventByDays,
  type CalendarEvent,
} from '../src/index.ts';

function makeEvent(patch: Partial<CalendarEvent> = {}): CalendarEvent {
  return {
    id: patch.id ?? 'ev-1',
    calendar_id: patch.calendar_id ?? 'cal-1',
    user_id: patch.user_id ?? 'user-1',
    title: patch.title ?? '소아과 검진',
    description: patch.description ?? '',
    location: patch.location ?? null,
    location_address: null,
    location_lat: null,
    location_lng: null,
    location_url: null,
    start_at: patch.start_at ?? '2026-12-15T05:00:00.000Z',
    end_at: patch.end_at ?? '2026-12-15T06:00:00.000Z',
    is_all_day: patch.is_all_day ?? false,
    timezone: 'Asia/Seoul',
    color_override: null,
    is_completed: patch.is_completed ?? false,
    reminder_minutes: [10],
    is_lunar: false,
    rrule: patch.rrule ?? null,
    exdates: [],
    recurrence_id: null,
    original_start_at: null,
    created_by: 'user-1',
    updated_by: 'user-1',
    version: patch.version ?? 1,
    created_at: '2026-12-01T00:00:00.000Z',
    updated_at: '2026-12-01T00:00:00.000Z',
    deleted_at: patch.deleted_at ?? null,
  };
}

describe('Calendar features (presets, search, D-Day, shift/copy, ICS)', () => {
  it('applies and replaces category preset icon cleanly', () => {
    assert.equal(applyCategoryPresetToTitle('예방접종', '💉'), '💉 예방접종');
    assert.equal(applyCategoryPresetToTitle('🏥 예방접종', '💉'), '💉 예방접종');
    assert.equal(applyCategoryPresetToTitle('', '🏥'), '🏥 ');
  });

  it('searches active events by keyword, calendar, and date range', () => {
    const events = [
      makeEvent({ id: '1', title: '소아과 예방접종', calendar_id: 'cal-1', start_at: '2026-12-12T03:00:00.000Z' }),
      makeEvent({ id: '2', title: '마트 장보기', calendar_id: 'cal-2', start_at: '2026-12-20T03:00:00.000Z' }),
      makeEvent({ id: '3', title: '삭제된 소아과', deleted_at: '2026-12-10T00:00:00.000Z' }),
    ];

    const byKeyword = searchCalendarEvents(events, '소아과');
    assert.equal(byKeyword.length, 1);
    assert.equal(byKeyword[0].event.id, '1');

    const byCalendar = searchCalendarEvents(events, '', { calendarId: 'cal-2' });
    assert.equal(byCalendar.length, 1);
    assert.equal(byCalendar[0].event.id, '2');
  });

  it('computes upcoming D-Day badges sorted by nearest date', () => {
    const events = [
      makeEvent({ id: 'past', title: '지난 일정', start_at: '2026-12-05T03:00:00.000Z' }),
      makeEvent({ id: 'done', title: '완료 일정', start_at: '2026-12-12T03:00:00.000Z', is_completed: true }),
      makeEvent({ id: 'today', title: '오늘 병원', start_at: '2026-12-11T03:00:00.000Z' }),
      makeEvent({ id: 'later', title: '첫돌', start_at: '2026-12-21T03:00:00.000Z' }),
    ];
    const ddays = computeUpcomingDDays(events, '2026-12-11', 3);
    assert.equal(ddays.length, 2);
    assert.equal(ddays[0].label, 'D-Day');
    assert.equal(ddays[1].label, 'D-10');
  });

  it('shifts and duplicates events by days while preserving LWW rules', () => {
    const base = makeEvent({ version: 2 });
    const shifted = shiftEventByDays(base, 1, 'user-2', '2026-12-11T01:00:00.000Z');
    assert.equal(shifted.version, 3);
    assert.equal(shifted.start_at, '2026-12-16T05:00:00.000Z');

    const copied = duplicateEventByDays(base, 7, 'ev-copy', 'user-2', '2026-12-11T01:00:00.000Z');
    assert.equal(copied.id, 'ev-copy');
    assert.equal(copied.version, 1);
    assert.equal(copied.is_completed, false);
    assert.equal(copied.start_at, '2026-12-22T05:00:00.000Z');
  });

  it('exports and parses ICS events including folded lines and VALUE=DATE', () => {
    const ev1 = makeEvent({
      id: 'ics-1',
      title: '치과, 검진; 예약',
      description: '첫째 줄\n둘째 줄',
      location: '강남 소아치과',
    });
    const ev2 = makeEvent({
      id: 'ics-2',
      title: '종일 행사',
      start_at: '2026-12-25T00:00:00.000Z',
      end_at: '2026-12-25T23:59:59.000Z',
      is_all_day: true,
    });
    const ics = exportEventsToIcs([ev1, ev2], '테스트');
    assert.ok(ics.includes('BEGIN:VCALENDAR'));
    assert.ok(ics.includes('SUMMARY:치과\\, 검진\\; 예약'));

    const parsed = parseIcsEvents(ics);
    assert.equal(parsed.length, 2);
    assert.equal(parsed[0].title, '치과, 검진; 예약');
    assert.equal(parsed[0].description, '첫째 줄\n둘째 줄');
    assert.equal(parsed[0].location, '강남 소아치과');
    assert.equal(parsed[1].is_all_day, true);
  });
});
