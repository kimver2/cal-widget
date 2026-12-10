import React, { useMemo, useRef, useState } from 'react';
import {
  activeRecords,
  computeUpcomingDDays,
  exportEventsToIcs,
  parseIcsEvents,
  resolveEventColor,
  searchCalendarEvents,
  summarizeBabyLogsForDate,
  toLocalDateKey,
  type BabyLog,
  type Calendar,
  type CalendarEvent,
  type CalendarMember,
  type EventOccurrence,
  type ParsedIcsEvent,
} from '@cal-widget/shared';

interface DDayBannerProps {
  events: readonly CalendarEvent[];
  todayKey: string;
  onJumpToDate: (dateKey: string) => void;
}

export function DDayBanner({ events, todayKey, onJumpToDate }: DDayBannerProps) {
  const items = useMemo(() => computeUpcomingDDays(events, todayKey, 3), [events, todayKey]);
  if (items.length === 0) return null;

  return (
    <div className="dday-banner">
      <span className="dday-banner-label">다가오는 일정</span>
      <div className="dday-chip-list">
        {items.map((item) => (
          <button
            key={item.event.id}
            type="button"
            className="dday-chip"
            onClick={() => onJumpToDate(item.dateKey)}
            title={`${item.dateKey} · ${item.event.title}`}
          >
            <strong className="dday-badge">{item.label}</strong>
            <span className="dday-title">{item.event.title}</span>
          </button>
        ))}
      </div>
    </div>
  );
}

interface YearMonthPickerPopoverProps {
  viewYear: number;
  viewMonth: number;
  onSelect: (year: number, month: number) => void;
  onClose: () => void;
}

export function YearMonthPickerPopover({
  viewYear,
  viewMonth,
  onSelect,
  onClose,
}: YearMonthPickerPopoverProps) {
  const [year, setYear] = useState(viewYear);

  return (
    <div className="ym-picker-popover" onClick={(e) => e.stopPropagation()}>
      <div className="ym-picker-header">
        <button type="button" onClick={() => setYear((y) => y - 1)}>
          ◀
        </button>
        <strong>{year}년</strong>
        <button type="button" onClick={() => setYear((y) => y + 1)}>
          ▶
        </button>
      </div>
      <div className="ym-picker-grid">
        {Array.from({ length: 12 }, (_, idx) => idx + 1).map((m) => (
          <button
            key={m}
            type="button"
            className={year === viewYear && m === viewMonth ? 'active' : ''}
            onClick={() => {
              onSelect(year, m);
              onClose();
            }}
          >
            {m}월
          </button>
        ))}
      </div>
    </div>
  );
}

interface EventSearchModalProps {
  events: readonly CalendarEvent[];
  calendars: readonly Calendar[];
  onSelectMatch: (event: CalendarEvent, dateKey: string) => void;
  onClose: () => void;
}

export function EventSearchModal({
  events,
  calendars,
  onSelectMatch,
  onClose,
}: EventSearchModalProps) {
  const [query, setQuery] = useState('');
  const [calendarId, setCalendarId] = useState<string>('');
  const [fromDate, setFromDate] = useState('');
  const [toDate, setToDate] = useState('');

  const activeCalendars = useMemo(() => activeRecords(calendars), [calendars]);
  const matches = useMemo(
    () =>
      searchCalendarEvents(events, query, {
        calendarId: calendarId || null,
        fromDateKey: fromDate || null,
        toDateKey: toDate || null,
      }),
    [events, query, calendarId, fromDate, toDate]
  );

  return (
    <div className="modal-backdrop" onClick={onClose}>
      <div className="modal-card search-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h3>일정 검색</h3>
          <button type="button" onClick={onClose}>
            ✕
          </button>
        </div>
        <div className="search-filters">
          <input
            autoFocus
            type="text"
            placeholder="제목, 메모, 장소 검색..."
            value={query}
            onChange={(e) => setQuery(e.target.value)}
          />
          <div className="search-filter-row">
            <select value={calendarId} onChange={(e) => setCalendarId(e.target.value)}>
              <option value="">전체 캘린더</option>
              {activeCalendars.map((c) => (
                <option key={c.id} value={c.id}>
                  {c.name}
                </option>
              ))}
            </select>
            <input type="date" value={fromDate} onChange={(e) => setFromDate(e.target.value)} />
            <span>~</span>
            <input type="date" value={toDate} onChange={(e) => setToDate(e.target.value)} />
          </div>
        </div>
        <div className="search-results">
          {matches.length === 0 ? (
            <p className="field-hint">일치하는 일정이 없습니다.</p>
          ) : (
            matches.slice(0, 60).map((m) => (
              <button
                key={m.event.id}
                type="button"
                className="search-result-item"
                onClick={() => {
                  onSelectMatch(m.event, m.dateKey);
                  onClose();
                }}
              >
                <span className="search-result-date">{m.dateKey}</span>
                <span className="search-result-title">{m.event.title}</span>
              </button>
            ))
          )}
        </div>
      </div>
    </div>
  );
}

interface WeekTimelineViewProps {
  anchorDateKey: string;
  firstDayOfWeek: number;
  occurrencesByDate: Map<string, EventOccurrence[]>;
  calendars: readonly Calendar[];
  members: readonly CalendarMember[];
  userId: string | null;
  onSelectDate: (dateKey: string) => void;
  onSelectOccurrence: (occ: EventOccurrence, dateKey: string) => void;
}

const WEEKDAY_KO = ['일', '월', '화', '수', '목', '금', '토'];

export function WeekTimelineView({
  anchorDateKey,
  firstDayOfWeek,
  occurrencesByDate,
  calendars,
  members,
  userId,
  onSelectDate,
  onSelectOccurrence,
}: WeekTimelineViewProps) {
  const weekDays = useMemo(() => {
    const [y, m, d] = anchorDateKey.split('-').map(Number);
    const base = new Date(y, (m || 1) - 1, d || 1);
    const dow = base.getDay();
    const diff = (dow - firstDayOfWeek + 7) % 7;
    const start = new Date(base.getFullYear(), base.getMonth(), base.getDate() - diff);
    return Array.from({ length: 7 }, (_, i) => {
      const dt = new Date(start.getFullYear(), start.getMonth(), start.getDate() + i);
      const dk = toLocalDateKey(dt);
      return {
        dateKey: dk,
        dayNum: dt.getDate(),
        monthNum: dt.getMonth() + 1,
        weekday: WEEKDAY_KO[dt.getDay()],
      };
    });
  }, [anchorDateKey, firstDayOfWeek]);

  const todayKey = toLocalDateKey(new Date());

  return (
    <div className="week-grid">
      {weekDays.map((day) => {
        const occs = (occurrencesByDate.get(day.dateKey) ?? []).slice().sort((a, b) => {
          if (a.event.is_all_day !== b.event.is_all_day) return a.event.is_all_day ? -1 : 1;
          return Date.parse(a.occurrenceStart) - Date.parse(b.occurrenceStart);
        });
        const isToday = day.dateKey === todayKey;
        const isSelected = day.dateKey === anchorDateKey;
        return (
          <div
            key={day.dateKey}
            className={`week-col ${isToday ? 'today' : ''} ${isSelected ? 'selected' : ''}`}
            onClick={() => onSelectDate(day.dateKey)}
          >
            <div className="week-col-header">
              <span>
                {day.monthNum}/{day.dayNum} ({day.weekday})
              </span>
            </div>
            <div className="week-col-events">
              {occs.length === 0 ? (
                <div className="week-empty">-</div>
              ) : (
                occs.map((occ) => {
                  const color = resolveEventColor(
                    occ.event,
                    calendars,
                    '#4F8EF7',
                    members,
                    userId ?? 'local'
                  );
                  const d = new Date(occ.occurrenceStart);
                  const timeStr = occ.event.is_all_day
                    ? '종일'
                    : `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
                  return (
                    <button
                      key={`${occ.event.id}-${occ.occurrenceStart}`}
                      type="button"
                      className={`week-event-card ${occ.event.is_completed ? 'done' : ''}`}
                      style={{ borderLeftColor: color }}
                      onClick={(e) => {
                        e.stopPropagation();
                        onSelectOccurrence(occ, day.dateKey);
                      }}
                    >
                      <span className="week-event-time">{timeStr}</span>
                      <span className="week-event-title">{occ.event.title}</span>
                    </button>
                  );
                })
              )}
            </div>
          </div>
        );
      })}
    </div>
  );
}

interface SelectedDateBabyCardProps {
  dateKey: string;
  babyLogs: readonly BabyLog[];
  onOpenBabyCare: (dateKey: string) => void;
}

export function SelectedDateBabyCard({
  dateKey,
  babyLogs,
  onOpenBabyCare,
}: SelectedDateBabyCardProps) {
  const summary = useMemo(() => summarizeBabyLogsForDate(babyLogs, dateKey), [babyLogs, dateKey]);
  const hasAny =
    summary.feedCount > 0 ||
    summary.foodItems.length > 0 ||
    summary.totalSleepMinutes > 0 ||
    summary.peeCount + summary.poopCount > 0 ||
    summary.latestTemp?.temperature != null;

  if (!hasAny) return null;

  const sleepH = Math.floor(summary.totalSleepMinutes / 60);
  const sleepM = summary.totalSleepMinutes % 60;
  const sleepStr = sleepH > 0 ? `${sleepH}h ${sleepM}m` : `${sleepM}m`;

  return (
    <button
      type="button"
      className="selected-baby-banner"
      onClick={() => onOpenBabyCare(dateKey)}
      title="클릭하여 해당 날짜 육아 일지 열기"
    >
      <span>
        🍼 <strong>{dateKey} 육아 요약</strong> · 수유 {summary.totalFeedMl}ml ({summary.feedCount}회)
        {' · '}수면 {sleepStr}
        {summary.latestTemp?.temperature != null ? ` · 🌡️ ${summary.latestTemp.temperature}°C` : ''}
      </span>
      <span className="selected-baby-link">육아 일지 열기 →</span>
    </button>
  );
}

interface IcsToolbarButtonsProps {
  events: readonly CalendarEvent[];
  onImportParsedEvents: (parsed: ParsedIcsEvent[]) => Promise<number>;
}

export function IcsToolbarButtons({ events, onImportParsedEvents }: IcsToolbarButtonsProps) {
  const fileRef = useRef<HTMLInputElement | null>(null);
  const [status, setStatus] = useState<string | null>(null);

  const handleExport = () => {
    const ics = exportEventsToIcs(events, 'CalWidget');
    const blob = new Blob([ics], { type: 'text/calendar;charset=utf-8' });
    const url = URL.createObjectURL(blob);
    const a = document.createElement('a');
    a.href = url;
    a.download = `calwidget-${toLocalDateKey(new Date())}.ics`;
    document.body.appendChild(a);
    a.click();
    a.remove();
    URL.revokeObjectURL(url);
  };

  const handleFileChange = async (e: React.ChangeEvent<HTMLInputElement>) => {
    const file = e.target.files?.[0];
    e.target.value = '';
    if (!file) return;
    const text = await file.text();
    const parsed = parseIcsEvents(text);
    if (parsed.length === 0) {
      setStatus('가져올 일정이 없습니다.');
      return;
    }
    const count = await onImportParsedEvents(parsed);
    setStatus(`${count}개 일정을 가져왔습니다.`);
    window.setTimeout(() => setStatus(null), 3000);
  };

  return (
    <div className="ics-btn-group">
      <button type="button" onClick={handleExport} title="ICS 파일로 일정 내보내기">
        ICS 내보내기
      </button>
      <button
        type="button"
        onClick={() => fileRef.current?.click()}
        title="ICS 파일(.ics)에서 일정 가져오기"
      >
        ICS 가져오기
      </button>
      <input
        ref={fileRef}
        type="file"
        accept=".ics,text/calendar"
        style={{ display: 'none' }}
        onChange={(ev) => void handleFileChange(ev)}
      />
      {status && <span className="field-hint">{status}</span>}
    </div>
  );
}
