import { describe, it } from 'node:test';
import assert from 'node:assert/strict';
import {
  activeRecords,
  buildBabyMilestonesAndVaccines,
  buildCalendarEvent,
  buildMapLinks,
  buildMonthGrid,
  buildPhotoStoragePath,
  buildQuickMemoEvent,
  buildRRule,
  canDeleteCalendar,
  classifyAttachmentUrl,
  computeAttachmentExpiryIso,
  computeBabyDaysOld,
  computeUpcomingReminders,
  expandEventOccurrences,
  expandEventsWithExceptions,
  extractInviteToken,
  formatBabyAgeLabel,
  getKoreanHoliday,
  getLunarDate,
  isAttachmentExpired,
  mergeDeltaRecords,
  parseRRule,
  resolveEventColor,
  shouldApplyRemoteRecord,
  summarizeBabyLogsForDate,
  type Calendar,
  type CalendarMember,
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

  it('resolves event color only using the current user member color_override', () => {
    const calendars: Calendar[] = [
      {
        id: 'c1',
        user_id: 'u1',
        name: '가족',
        color: '#4F8EF7',
        kind: 'family',
        is_default: false,
        is_visible: true,
        sort_order: 0,
        created_at: '2026-12-01T00:00:00.000Z',
        updated_at: '2026-12-01T00:00:00.000Z',
        deleted_at: null,
      },
    ];
    const members: CalendarMember[] = [
      {
        id: 'm1',
        calendar_id: 'c1',
        user_id: 'u-other',
        role: 'editor',
        is_visible: true,
        color_override: '#FF0000',
        sort_order: 0,
        notify_on_change: true,
        created_at: '2026-12-01T00:00:00.000Z',
        updated_at: '2026-12-01T00:00:00.000Z',
        deleted_at: null,
      },
      {
        id: 'm2',
        calendar_id: 'c1',
        user_id: 'u2',
        role: 'editor',
        is_visible: true,
        color_override: '#E91E63',
        sort_order: 0,
        notify_on_change: true,
        created_at: '2026-12-01T00:00:00.000Z',
        updated_at: '2026-12-01T00:00:00.000Z',
        deleted_at: null,
      },
    ];

    assert.equal(
      resolveEventColor({ color_override: null, calendar_id: 'c1' }, calendars, '#000', members, 'u2'),
      '#E91E63'
    );
    assert.equal(
      resolveEventColor({ color_override: null, calendar_id: 'c1' }, calendars, '#000', members, 'u3'),
      '#4F8EF7'
    );
    assert.equal(
      resolveEventColor({ color_override: '#10B981', calendar_id: 'c1' }, calendars, '#000', members, 'u2'),
      '#10B981'
    );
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
      dateKey: '2026-12-07',
      title: 'Standup',
    });
    base.rrule = 'FREQ=WEEKLY;BYDAY=MO,WE,FR;COUNT=4';
    base.exdates = ['2026-12-09T00:00:00.000Z'];

    const occ = expandEventOccurrences(
      base,
      new Date('2026-12-01T00:00:00.000Z'),
      new Date('2026-12-31T23:59:59.999Z')
    );

    assert.deepEqual(
      occ.map((o) => o.dateKey),
      ['2026-12-07', '2026-12-11', '2026-12-14']
    );
  });

  it('clamps MONTHLY Jan 31 recurrence to Feb 28 and Mar 31 without rollover', () => {
    const jan31 = buildQuickMemoEvent({
      id: 'm31',
      calendarId: 'c1',
      userId: 'u1',
      dateKey: '2026-01-31',
      title: '월말 정산',
    });
    jan31.rrule = 'FREQ=MONTHLY;COUNT=3';

    const occ = expandEventOccurrences(
      jan31,
      new Date('2026-01-01T00:00:00.000Z'),
      new Date('2026-04-30T23:59:59.999Z')
    );
    assert.deepEqual(
      occ.map((o) => o.dateKey),
      ['2026-01-31', '2026-02-28', '2026-03-31']
    );
  });

  it('round-trips buildRRule and parseRRule', () => {
    const built = buildRRule({
      freq: 'WEEKLY',
      interval: 2,
      byDay: [5, 1],
      count: 6,
    });
    assert.equal(built, 'FREQ=WEEKLY;INTERVAL=2;BYDAY=MO,FR;COUNT=6');
    const reparsed = parseRRule(built);
    assert.equal(reparsed?.freq, 'WEEKLY');
    assert.equal(reparsed?.interval, 2);
    assert.deepEqual(reparsed?.byDay, [1, 5]);
    assert.equal(reparsed?.count, 6);
  });

  it('expands multi-day all-day events, applies recurrence_id exceptions, and drops orphan/cross-calendar exceptions', () => {
    const multiDay = buildCalendarEvent({
      id: 'trip-1',
      calendarId: 'c1',
      userId: 'u1',
      title: '가족 여행',
      startAt: '2026-12-18T00:00:00.000Z',
      endAt: '2026-12-20T23:59:59.999Z',
      isAllDay: true,
    });

    const multiOcc = expandEventOccurrences(
      multiDay,
      new Date('2026-12-01T00:00:00.000Z'),
      new Date('2026-12-31T23:59:59.999Z')
    );
    assert.deepEqual(
      multiOcc.map((o) => o.dateKey),
      ['2026-12-18', '2026-12-19', '2026-12-20']
    );

    const recurring = buildCalendarEvent({
      id: 'rec-parent',
      calendarId: 'c1',
      userId: 'u1',
      title: '주간 회의',
      startAt: '2026-12-07T00:00:00.000Z',
      endAt: '2026-12-07T23:59:59.999Z',
      isAllDay: true,
      rrule: 'FREQ=WEEKLY;COUNT=3',
    });
    const override = buildCalendarEvent({
      id: 'rec-exc-1',
      calendarId: 'c1',
      userId: 'u1',
      title: '주간 회의 (장소 변경)',
      startAt: '2026-12-14T00:00:00.000Z',
      endAt: '2026-12-14T23:59:59.999Z',
      isAllDay: true,
      recurrenceId: 'rec-parent',
      originalStartAt: '2026-12-14T00:00:00.000Z',
    });
    const cancelled = {
      ...buildCalendarEvent({
        id: 'rec-exc-2',
        calendarId: 'c1',
        userId: 'u1',
        title: '취소',
        startAt: '2026-12-21T00:00:00.000Z',
        endAt: '2026-12-21T23:59:59.999Z',
        isAllDay: true,
        recurrenceId: 'rec-parent',
        originalStartAt: '2026-12-21T00:00:00.000Z',
      }),
      deleted_at: '2026-12-10T00:00:00.000Z',
    };

    const merged = expandEventsWithExceptions(
      [recurring, override, cancelled],
      new Date('2026-12-01T00:00:00.000Z'),
      new Date('2026-12-31T23:59:59.999Z')
    );

    assert.deepEqual(
      merged.map((m) => ({ dateKey: m.dateKey, title: m.event.title })),
      [
        { dateKey: '2026-12-07', title: '주간 회의' },
        { dateKey: '2026-12-14', title: '주간 회의 (장소 변경)' },
      ]
    );

    const deletedParent = { ...recurring, deleted_at: '2026-12-10T00:00:00.000Z' };
    const afterParentDeleted = expandEventsWithExceptions(
      [deletedParent, override],
      new Date('2026-12-01T00:00:00.000Z'),
      new Date('2026-12-31T23:59:59.999Z')
    );
    assert.equal(afterParentDeleted.length, 0);
  });
});

describe('Map links & reminders / attachment TTL', () => {
  it('builds Google, Naver, Kakao, and geo links and rejects unsafe URL schemes / bad coords', () => {
    const withCoords = buildMapLinks({
      location: '서울숲',
      location_address: '서울 성동구 뚝섬로 273',
      location_lat: 37.5444,
      location_lng: 127.0374,
      location_url: 'https://maps.google.com/?q=37.5444,127.0374',
    });
    assert.ok(withCoords);
    assert.ok(withCoords.googleMaps?.includes('37.5444%2C127.0374'));
    assert.ok(withCoords.geoUri?.startsWith('geo:37.5444,127.0374'));
    assert.ok(withCoords.naverMap?.includes('map.naver.com/p/search/'));
    assert.ok(withCoords.kakaoMap?.includes('map.kakao.com/link/search/'));
    assert.ok(withCoords.customUrl?.startsWith('https://'));

    const unsafe = buildMapLinks({
      location: null,
      location_address: null,
      location_lat: 999,
      location_lng: 127,
      location_url: 'javascript:alert(1)',
    });
    assert.equal(unsafe, null);
  });

  it('computes upcoming reminders for timed and all-day events and attachment expiry', () => {
    const timed = buildCalendarEvent({
      id: 'rem-1',
      calendarId: 'c1',
      userId: 'u1',
      title: '소아과 예약',
      startAt: '2026-12-09T10:00:00.000Z',
      endAt: '2026-12-09T11:00:00.000Z',
      reminderMinutes: [30, 10, 10, -5],
    });

    const reminders = computeUpcomingReminders(
      [timed],
      new Date('2026-12-09T09:20:00.000Z'),
      new Date('2026-12-09T09:55:00.000Z')
    );
    assert.deepEqual(
      reminders.map((r) => ({ mins: r.reminderMinutes, triggerAt: r.triggerAt })),
      [
        { mins: 30, triggerAt: '2026-12-09T09:30:00.000Z' },
        { mins: 10, triggerAt: '2026-12-09T09:50:00.000Z' },
      ]
    );

    const allDay = buildCalendarEvent({
      id: 'rem-allday',
      calendarId: 'c1',
      userId: 'u1',
      title: '예방접종',
      startAt: '2026-12-10T00:00:00.000Z',
      endAt: '2026-12-10T23:59:59.999Z',
      isAllDay: true,
      reminderMinutes: [15],
    });
    const expectedTrigger = new Date(2026, 11, 10, 8, 45, 0, 0);
    const allDayReminders = computeUpcomingReminders(
      [allDay],
      new Date(expectedTrigger.getTime() - 60_000),
      new Date(expectedTrigger.getTime() + 60_000),
      { allDayDefaultHour: 9 }
    );
    assert.equal(allDayReminders.length, 1);
    assert.equal(allDayReminders[0].triggerAt, expectedTrigger.toISOString());

    const exp = computeAttachmentExpiryIso(90, new Date('2026-12-01T00:00:00.000Z'));
    assert.equal(exp, '2027-03-01T00:00:00.000Z');
    assert.equal(computeAttachmentExpiryIso(0), null);
    assert.equal(
      isAttachmentExpired(
        { expires_at: '2026-12-08T00:00:00.000Z', deleted_at: null },
        new Date('2026-12-09T00:00:00.000Z')
      ),
      true
    );
  });
});

describe('Korean lunar date & holidays', () => {
  it('converts solar dates to Korean lunar labels including leap months', () => {
    const seollal = getLunarDate('2026-02-17');
    assert.deepEqual(seollal, { month: 1, day: 1, isLeapMonth: false, label: '1.1' });

    const buddha = getLunarDate('2026-05-24');
    assert.deepEqual(buddha, { month: 4, day: 8, isLeapMonth: false, label: '4.8' });

    const chuseok = getLunarDate('2026-09-25');
    assert.deepEqual(chuseok, { month: 8, day: 15, isLeapMonth: false, label: '8.15' });

    const leap = getLunarDate('2025-07-25');
    assert.deepEqual(leap, { month: 6, day: 1, isLeapMonth: true, label: '윤6.1' });
  });

  it('resolves solar and lunar Korean public holidays', () => {
    assert.equal(getKoreanHoliday('2026-02-16')?.name, '설날 연휴');
    assert.equal(getKoreanHoliday('2026-02-17')?.name, '설날');
    assert.equal(getKoreanHoliday('2026-05-24')?.name, '부처님오신날');
    assert.equal(getKoreanHoliday('2026-09-25')?.name, '추석');
    assert.equal(getKoreanHoliday('2026-03-01')?.name, '삼일절');
    assert.equal(getKoreanHoliday('2026-12-09'), null);
  });
});

describe('Attachments & invitation helpers', () => {
  it('classifies Google Photos, Drive, and external links while rejecting unsafe schemes', () => {
    assert.equal(
      classifyAttachmentUrl('https://photos.google.com/share/abc')?.kind,
      'google_photos_link'
    );
    assert.equal(
      classifyAttachmentUrl('https://drive.google.com/file/d/123/view')?.kind,
      'google_drive_link'
    );
    assert.equal(
      classifyAttachmentUrl('https://example.com/receipt.pdf')?.kind,
      'external_link'
    );
    assert.equal(classifyAttachmentUrl('javascript:alert(1)'), null);
    assert.equal(classifyAttachmentUrl('data:text/html,hi'), null);
  });

  it('builds calendar-scoped photo storage paths and rejects invalid UUIDs', () => {
    const calId = '11111111-1111-4111-8111-111111111111';
    const evId = '22222222-2222-4222-8222-222222222222';
    const attId = '33333333-3333-4333-8333-333333333333';
    assert.equal(
      buildPhotoStoragePath(calId, evId, attId, 'webp'),
      `${calId}/${evId}/${attId}.webp`
    );
    assert.throws(() => buildPhotoStoragePath('not-a-uuid', evId, attId));
  });

  it('extracts invite tokens from URLs or raw token strings', () => {
    assert.equal(extractInviteToken('https://cal.app/?invite=abc123def'), 'abc123def');
    assert.equal(extractInviteToken('  rawtoken999  '), 'rawtoken999');
    assert.equal(extractInviteToken('   '), null);
  });
});

describe('Baby care helpers', () => {
  it('computes baby D+days, age labels, milestones, and daily log summaries', () => {
    assert.equal(computeBabyDaysOld('2026-11-01', '2026-11-01'), 1);
    assert.equal(computeBabyDaysOld('2026-11-01', '2026-12-10'), 40);
    assert.equal(
      formatBabyAgeLabel('별이', '2026-09-02', '2026-12-10'),
      '👶 별이 100일 🎉'
    );

    const milestones = buildBabyMilestonesAndVaccines('별이', '2026-12-01');
    assert.ok(milestones.some((m) => m.title.includes('백일') && m.dateKey === '2027-03-10'));
    assert.ok(milestones.some((m) => m.title.includes('첫돌') && m.rrule === 'FREQ=YEARLY'));
    assert.ok(milestones.some((m) => m.title.includes('예방접종')));

    const summary = summarizeBabyLogsForDate(
      [
        {
          id: 'l1',
          baby_id: null,
          category: 'feed',
          started_at: '2026-12-10T02:00:00.000Z',
          ended_at: null,
          amount_ml: 140,
          temperature: null,
          food_text: null,
          diaper_kind: null,
          memo: '',
          recorded_by: 'u1',
          recorded_by_name: '엄마',
          created_at: '2026-12-10T02:00:00.000Z',
          updated_at: '2026-12-10T02:00:00.000Z',
          deleted_at: null,
        },
        {
          id: 'l2',
          baby_id: null,
          category: 'food',
          started_at: '2026-12-10T03:00:00.000Z',
          ended_at: null,
          amount_ml: null,
          temperature: null,
          food_text: '소고기 미음',
          diaper_kind: null,
          memo: '',
          recorded_by: 'u2',
          recorded_by_name: '아빠',
          created_at: '2026-12-10T03:00:00.000Z',
          updated_at: '2026-12-10T03:00:00.000Z',
          deleted_at: null,
        },
      ],
      '2026-12-10'
    );
    assert.equal(summary.totalFeedMl, 140);
    assert.equal(summary.feedCount, 1);
    assert.deepEqual(summary.foodItems, ['소고기 미음']);
  });
});

describe('Calendar soft delete validation & tombstone merge', () => {
  const makeCal = (overrides: Partial<Calendar>): Calendar => ({
    id: 'cal-1',
    user_id: 'user-1',
    name: '내 일정',
    color: '#4F8EF7',
    kind: 'personal',
    is_default: false,
    is_visible: true,
    sort_order: 0,
    created_at: '2026-12-10T00:00:00.000Z',
    updated_at: '2026-12-10T00:00:00.000Z',
    deleted_at: null,
    ...overrides,
  });

  it('rejects non-owners, last calendar, default calendar, and sole default personal/shared calendars', () => {
    const personal = makeCal({ id: 'c1', name: '내 일정', kind: 'personal', is_default: true });
    const sharedDefault = makeCal({ id: 'c2', name: '공유 캘린더', kind: 'shared', is_default: false });
    const customFamily = makeCal({ id: 'c3', name: '육아', kind: 'family', is_default: false });
    const customShared = makeCal({ id: 'c4', name: '공유 캘린더', kind: 'shared', is_default: false });
    const active = [personal, sharedDefault, customFamily];

    assert.equal(
      canDeleteCalendar({ calendar: customFamily, activeCalendars: active, userId: 'user-1', role: 'editor' }).allowed,
      false
    );
    assert.equal(
      canDeleteCalendar({ calendar: customFamily, activeCalendars: active, userId: 'user-1', role: 'viewer' }).allowed,
      false
    );
    assert.equal(
      canDeleteCalendar({ calendar: customFamily, activeCalendars: [customFamily], userId: 'user-1', role: 'owner' }).allowed,
      false
    );
    assert.equal(
      canDeleteCalendar({ calendar: personal, activeCalendars: active, userId: 'user-1', role: 'owner' }).allowed,
      false
    );
    assert.equal(
      canDeleteCalendar({ calendar: sharedDefault, activeCalendars: active, userId: 'user-1', role: 'owner' }).allowed,
      false
    );
    assert.equal(
      canDeleteCalendar({ calendar: customFamily, activeCalendars: active, userId: 'user-1', role: 'owner' }).allowed,
      true
    );
    assert.equal(
      canDeleteCalendar({
        calendar: customShared,
        activeCalendars: [...active, customShared],
        userId: 'user-1',
        role: 'owner',
      }).allowed,
      true
    );
  });

  it('merges soft-deleted calendar tombstones via LWW and excludes them from activeRecords', () => {
    const c1 = makeCal({ id: 'c1', name: '내 일정', is_default: true });
    const c2 = makeCal({ id: 'c2', name: '육아', kind: 'family', updated_at: '2026-12-10T01:00:00.000Z' });
    const c2Deleted = { ...c2, deleted_at: '2026-12-10T02:00:00.000Z', updated_at: '2026-12-10T02:00:00.000Z' };

    const merged = mergeDeltaRecords([c1, c2], [c2Deleted]);
    assert.equal(merged.length, 2);
    const active = activeRecords(merged);
    assert.deepEqual(active.map((c) => c.id), ['c1']);
  });
});
