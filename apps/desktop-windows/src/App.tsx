import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  activeRecords,
  buildMonthGrid,
  buildQuickMemoEvent,
  expandEventsWithExceptions,
  mergeDeltaRecords,
  resolveEventColor,
  type Calendar,
  type CalendarEvent,
  type CalendarMember,
  type EventOccurrence,
  type UserPreferences,
} from '@cal-widget/shared';
import {
  ensureDefaultPersonalCalendar,
  fetchCalendarMembersDelta,
  fetchCalendarsDelta,
  fetchEventsDelta,
  fetchEventsForCalendar,
  fetchUserPreferences,
  signInWithEmail,
  signInWithGoogle,
  signOut,
  signUpWithEmail,
  subscribeRealtimeSync,
  supabase,
  upsertEvent,
  upsertPreferences,
} from './lib/supabase.ts';
import { setClickThrough, setDesktopPinned, setWidgetOpacity } from './lib/tauriBridge.ts';

const WEEKDAYS_KO = ['일', '월', '화', '수', '목', '금', '토'];
const LOCAL_EVENTS_KEY = 'calwidget.events.v1';
const LOCAL_CALENDARS_KEY = 'calwidget.calendars.v1';
const LOCAL_MEMBERS_KEY = 'calwidget.members.v1';
const LOCAL_CAL_ID_KEY = 'calwidget.localCalId.v1';

function getOrCreateLocalCalendarId(): string {
  try {
    const existing = localStorage.getItem(LOCAL_CAL_ID_KEY);
    if (existing) return existing;
    const created = crypto.randomUUID();
    localStorage.setItem(LOCAL_CAL_ID_KEY, created);
    return created;
  } catch {
    return crypto.randomUUID();
  }
}

function createLocalDefaultCalendar(calId = getOrCreateLocalCalendarId()): Calendar {
  const nowIso = new Date().toISOString();
  return {
    id: calId,
    user_id: 'local',
    name: '내 일정',
    color: '#4F8EF7',
    kind: 'personal',
    is_default: true,
    is_visible: true,
    sort_order: 0,
    created_at: nowIso,
    updated_at: nowIso,
    deleted_at: null,
  };
}

function createDefaultPreferences(userId = 'local'): UserPreferences {
  return {
    user_id: userId,
    theme_mode: 'transparent',
    accent_color: '#4F8EF7',
    opacity: 0.82,
    first_day_of_week: 0,
    show_lunar: false,
    show_holidays: true,
    photo_retention_days: 90,
    widget_layout: {},
    updated_at: new Date().toISOString(),
  };
}

function loadCached<T>(key: string, fallback: T): T {
  try {
    const raw = localStorage.getItem(key);
    return raw ? (JSON.parse(raw) as T) : fallback;
  } catch {
    return fallback;
  }
}

export function App() {
  const now = new Date();
  const [viewYear, setViewYear] = useState(now.getFullYear());
  const [viewMonth, setViewMonth] = useState(now.getMonth() + 1);
  const [opacity, setOpacity] = useState(0.82);
  const [pinned, setPinned] = useState(true);
  const [locked, setLocked] = useState(false);

  const [userId, setUserId] = useState<string | null>(null);
  const [calendars, setCalendars] = useState<Calendar[]>(() =>
    loadCached<Calendar[]>(LOCAL_CALENDARS_KEY, [createLocalDefaultCalendar()])
  );
  const [members, setMembers] = useState<CalendarMember[]>(() =>
    loadCached<CalendarMember[]>(LOCAL_MEMBERS_KEY, [])
  );
  const [events, setEvents] = useState<CalendarEvent[]>(() =>
    loadCached<CalendarEvent[]>(LOCAL_EVENTS_KEY, [])
  );
  const [preferences, setPreferences] = useState<UserPreferences>(() => createDefaultPreferences());
  const activeUserRef = useRef<string | null>(null);

  // Quick-memo inline editor state (double-click on a date cell)
  const [editingDateKey, setEditingDateKey] = useState<string | null>(null);
  const [memoDraft, setMemoDraft] = useState('');
  const [memoColor, setMemoColor] = useState('#4F8EF7');

  // Auth modal state
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [authEmail, setAuthEmail] = useState('');
  const [authPassword, setAuthPassword] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);

  useEffect(() => {
    localStorage.setItem(LOCAL_EVENTS_KEY, JSON.stringify(events));
  }, [events]);

  useEffect(() => {
    localStorage.setItem(LOCAL_CALENDARS_KEY, JSON.stringify(calendars));
  }, [calendars]);

  useEffect(() => {
    localStorage.setItem(LOCAL_MEMBERS_KEY, JSON.stringify(members));
  }, [members]);

  useEffect(() => {
    void setDesktopPinned(pinned);
  }, [pinned]);

  useEffect(() => {
    void setClickThrough(locked);
  }, [locked]);

  useEffect(() => {
    void setWidgetOpacity(opacity);
  }, [opacity]);

  // Supabase Auth session + initial delta sync + Realtime subscription
  useEffect(() => {
    if (!supabase) return;

    let activeChannel: ReturnType<typeof subscribeRealtimeSync> = null;

    const initForUser = async (uid: string) => {
      if (activeUserRef.current === uid) return;
      activeUserRef.current = uid;
      setUserId(uid);

      try {
        const [remoteCals, remoteMembers, remoteEvents, remotePrefs] = await Promise.all([
          fetchCalendarsDelta(uid),
          fetchCalendarMembersDelta(),
          fetchEventsDelta(uid),
          fetchUserPreferences(uid),
        ]);

        let mergedCals = remoteCals.length > 0 ? remoteCals : [];
        if (activeRecords(mergedCals).length === 0) {
          const ensured = await ensureDefaultPersonalCalendar(uid);
          if (ensured) mergedCals = [ensured];
        }

        const primaryCal = activeRecords(mergedCals)[0];
        const localDrafts = loadCached<CalendarEvent[]>(LOCAL_EVENTS_KEY, []).filter(
          (ev) => ev.user_id === 'local' && ev.deleted_at === null
        );
        if (primaryCal && localDrafts.length > 0) {
          const remapped = localDrafts.map((ev) => ({
            ...ev,
            calendar_id: primaryCal.id,
            user_id: uid,
            created_by: uid,
            updated_by: uid,
          }));
          await Promise.all(remapped.map((ev) => upsertEvent(ev).catch(console.error)));
          setEvents(mergeDeltaRecords(remapped, remoteEvents));
        } else {
          setEvents(remoteEvents);
        }

        if (mergedCals.length > 0) {
          setCalendars(mergedCals);
        }
        setMembers(remoteMembers);
        if (remotePrefs) {
          setPreferences(remotePrefs);
          setOpacity(remotePrefs.opacity);
        } else {
          setPreferences((prev) => ({ ...prev, user_id: uid }));
        }
      } catch (err) {
        console.error('Initial delta sync failed:', err);
      }

      activeChannel = subscribeRealtimeSync(uid, {
        onEventChange: (remote) => setEvents((prev) => mergeDeltaRecords(prev, [remote])),
        onCalendarChange: (remote) => setCalendars((prev) => mergeDeltaRecords(prev, [remote])),
        onPreferencesChange: (prefs: UserPreferences) => {
          setPreferences(prefs);
          setOpacity(prefs.opacity);
        },
        onMemberChange: (remoteMember) => {
          setMembers((prev) => mergeDeltaRecords(prev, [remoteMember]));
          if (remoteMember.user_id !== uid) return;
          if (remoteMember.deleted_at !== null) {
            setEvents((prev) => prev.filter((e) => e.calendar_id !== remoteMember.calendar_id));
            setCalendars((prev) => prev.filter((c) => c.id !== remoteMember.calendar_id));
          } else {
            void fetchCalendarsDelta(uid)
              .then((cals) => setCalendars((prev) => mergeDeltaRecords(prev, cals)))
              .catch(console.error);
            void fetchEventsForCalendar(remoteMember.calendar_id)
              .then((calEvents) => setEvents((prev) => mergeDeltaRecords(prev, calEvents)))
              .catch(console.error);
          }
        },
      });
    };

    const resetSessionState = () => {
      activeUserRef.current = null;
      setUserId(null);
      localStorage.removeItem(LOCAL_EVENTS_KEY);
      localStorage.removeItem(LOCAL_CALENDARS_KEY);
      localStorage.removeItem(LOCAL_MEMBERS_KEY);
      setEvents([]);
      setMembers([]);
      setCalendars([createLocalDefaultCalendar()]);
      setPreferences(createDefaultPreferences());
    };

    supabase.auth.getSession().then(({ data }) => {
      if (data.session?.user?.id) {
        void initForUser(data.session.user.id);
      }
    });

    const { data: authListener } = supabase.auth.onAuthStateChange((event, session) => {
      activeChannel?.unsubscribe();
      if (session?.user?.id) {
        void initForUser(session.user.id);
      } else if (event === 'SIGNED_OUT') {
        resetSessionState();
      } else {
        activeUserRef.current = null;
        setUserId(null);
      }
    });

    return () => {
      activeChannel?.unsubscribe();
      authListener.subscription.unsubscribe();
    };
  }, []);

  const gridCells = useMemo(
    () => buildMonthGrid(viewYear, viewMonth, preferences.first_day_of_week),
    [viewYear, viewMonth, preferences.first_day_of_week]
  );

  const visibleEventsByDate = useMemo(() => {
    // Pad by ±1 day so local timezone morning/evening timed events on grid boundaries are never clipped.
    const rangeStart = new Date(Date.parse(`${gridCells[0].dateKey}T00:00:00.000Z`) - 86_400_000);
    const rangeEnd = new Date(
      Date.parse(`${gridCells[gridCells.length - 1].dateKey}T23:59:59.999Z`) + 86_400_000
    );
    const map = new Map<string, EventOccurrence[]>();

    for (const occ of expandEventsWithExceptions(events, rangeStart, rangeEnd, { useLocalDate: true })) {
      const list = map.get(occ.dateKey) ?? [];
      list.push(occ);
      map.set(occ.dateKey, list);
    }
    return map;
  }, [events, gridCells]);

  const handlePrevMonth = () => {
    if (viewMonth === 1) {
      setViewYear((y) => y - 1);
      setViewMonth(12);
    } else {
      setViewMonth((m) => m - 1);
    }
  };

  const handleNextMonth = () => {
    if (viewMonth === 12) {
      setViewYear((y) => y + 1);
      setViewMonth(1);
    } else {
      setViewMonth((m) => m + 1);
    }
  };

  const handleSaveQuickMemo = useCallback(async () => {
    if (!editingDateKey || !memoDraft.trim()) {
      setEditingDateKey(null);
      setMemoDraft('');
      return;
    }

    const defaultCal = activeRecords(calendars)[0] ?? createLocalDefaultCalendar();
    const newEvent = buildQuickMemoEvent({
      id: crypto.randomUUID(),
      calendarId: defaultCal.id,
      userId: userId ?? 'local',
      dateKey: editingDateKey,
      title: memoDraft,
      colorOverride: memoColor,
    });

    setEvents((prev) => mergeDeltaRecords(prev, [newEvent]));
    setEditingDateKey(null);
    setMemoDraft('');

    if (userId) {
      try {
        const saved = await upsertEvent(newEvent);
        setEvents((prev) => mergeDeltaRecords(prev, [saved]));
      } catch (err) {
        console.error('Failed to sync event:', err);
      }
    }
  }, [editingDateKey, memoDraft, memoColor, calendars, userId]);

  const handleToggleComplete = async (ev: CalendarEvent) => {
    const updated: CalendarEvent = {
      ...ev,
      is_completed: !ev.is_completed,
      updated_at: new Date().toISOString(),
      version: ev.version + 1,
    };
    setEvents((prev) => mergeDeltaRecords(prev, [updated]));
    if (userId) {
      await upsertEvent(updated).catch(console.error);
    }
  };

  const handleSoftDelete = async (ev: CalendarEvent) => {
    const nowIso = new Date().toISOString();
    const deleted: CalendarEvent = {
      ...ev,
      deleted_at: nowIso,
      updated_at: nowIso,
      version: ev.version + 1,
    };
    setEvents((prev) => mergeDeltaRecords(prev, [deleted]));
    if (userId) {
      await upsertEvent(deleted).catch(console.error);
    }
  };

  const handleOpacityChange = async (nextOpacity: number) => {
    setOpacity(nextOpacity);
    const updatedPrefs: UserPreferences = {
      ...preferences,
      user_id: userId ?? preferences.user_id,
      opacity: nextOpacity,
      widget_layout: {
        ...preferences.widget_layout,
        windows: {
          x: preferences.widget_layout.windows?.x ?? 0,
          y: preferences.widget_layout.windows?.y ?? 0,
          width: preferences.widget_layout.windows?.width ?? 920,
          height: preferences.widget_layout.windows?.height ?? 640,
          locked,
          pinnedToDesktop: pinned,
        },
      },
      updated_at: new Date().toISOString(),
    };
    setPreferences(updatedPrefs);
    if (userId) {
      await upsertPreferences(updatedPrefs).catch(console.error);
    }
  };

  return (
    <div
      className="widget-shell"
      style={{ '--widget-opacity': opacity } as React.CSSProperties}
    >
      <header className="widget-toolbar" data-tauri-drag-region>
        <div className="month-nav">
          <button type="button" onClick={handlePrevMonth} aria-label="이전 달">
            ‹
          </button>
          <span className="month-title">
            {viewYear}년 {viewMonth}월
          </span>
          <button type="button" onClick={handleNextMonth} aria-label="다음 달">
            ›
          </button>
          <button
            type="button"
            className="today-btn"
            onClick={() => {
              const d = new Date();
              setViewYear(d.getFullYear());
              setViewMonth(d.getMonth() + 1);
            }}
          >
            오늘
          </button>
        </div>

        <div className="widget-controls">
          <label className="opacity-control" title="투명도 조절">
            <span>투명도</span>
            <input
              type="range"
              min={0.2}
              max={1}
              step={0.05}
              value={opacity}
              onChange={(e) => void handleOpacityChange(Number(e.target.value))}
            />
          </label>
          <button
            type="button"
            className={pinned ? 'active' : ''}
            onClick={() => setPinned((p) => !p)}
            title="바탕화면 고정"
          >
            {pinned ? '📌 고정됨' : '📌 고정'}
          </button>
          <button
            type="button"
            className={locked ? 'active' : ''}
            onClick={() => setLocked((l) => !l)}
            title="잠금 (클릭 투과)"
          >
            {locked ? '🔒 잠김' : '🔓 잠금'}
          </button>
          {userId ? (
            <button type="button" onClick={() => void signOut()}>
              로그아웃
            </button>
          ) : (
            <button type="button" onClick={() => setShowAuthModal(true)}>
              로그인/동기화
            </button>
          )}
        </div>
      </header>

      <div className="weekday-header">
        {WEEKDAYS_KO.map((label, idx) => (
          <div
            key={label}
            className={`weekday-cell ${idx === 0 ? 'sun' : idx === 6 ? 'sat' : ''}`}
          >
            {label}
          </div>
        ))}
      </div>

      <main className="calendar-grid">
        {gridCells.map((cell) => {
          const dayOccurrences = visibleEventsByDate.get(cell.dateKey) ?? [];
          const isEditing = editingDateKey === cell.dateKey;

          return (
            <div
              key={cell.dateKey}
              className={[
                'day-cell',
                cell.isCurrentMonth ? '' : 'other-month',
                cell.isToday ? 'today' : '',
              ].join(' ')}
              onDoubleClick={() => {
                setEditingDateKey(cell.dateKey);
                setMemoDraft('');
              }}
            >
              <div className="day-number">{cell.day}</div>

              <div className="day-events">
                {dayOccurrences.map((occ) => {
                  const color = resolveEventColor(occ.event, calendars, '#4F8EF7', members, userId ?? 'local');
                  return (
                    <div
                      key={`${occ.event.id}-${occ.occurrenceStart}`}
                      className={`event-pill ${occ.event.is_completed ? 'done' : ''}`}
                      style={{ borderLeftColor: color }}
                    >
                      <button
                        type="button"
                        className="event-title-btn"
                        onClick={() => void handleToggleComplete(occ.event)}
                        title="클릭하여 완료 토글"
                      >
                        {occ.event.title}
                      </button>
                      <button
                        type="button"
                        className="event-del-btn"
                        onClick={() => void handleSoftDelete(occ.event)}
                        aria-label="삭제"
                      >
                        ×
                      </button>
                    </div>
                  );
                })}
              </div>

              {isEditing && (
                <div className="quick-memo-popover">
                  <input
                    autoFocus
                    type="text"
                    placeholder="빠른 메모 입력 후 Enter"
                    value={memoDraft}
                    onChange={(e) => setMemoDraft(e.target.value)}
                    onKeyDown={(e) => {
                      if (e.key === 'Enter') void handleSaveQuickMemo();
                      if (e.key === 'Escape') setEditingDateKey(null);
                    }}
                  />
                  <div className="quick-memo-actions">
                    <input
                      type="color"
                      value={memoColor}
                      onChange={(e) => setMemoColor(e.target.value)}
                      title="색상 선택"
                    />
                    <button type="button" onClick={() => void handleSaveQuickMemo()}>
                      저장
                    </button>
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </main>

      {showAuthModal && (
        <div className="modal-backdrop">
          <div className="auth-modal">
            <h3>Supabase 계정 동기화</h3>
            {authError && <p className="auth-error">{authError}</p>}
            <input
              type="email"
              placeholder="이메일"
              value={authEmail}
              onChange={(e) => setAuthEmail(e.target.value)}
            />
            <input
              type="password"
              placeholder="비밀번호"
              value={authPassword}
              onChange={(e) => setAuthPassword(e.target.value)}
            />
            <div className="auth-buttons">
              <button
                type="button"
                onClick={async () => {
                  setAuthError(null);
                  const { error } = await signInWithEmail(authEmail, authPassword);
                  if (error) setAuthError(error.message);
                  else setShowAuthModal(false);
                }}
              >
                이메일 로그인
              </button>
              <button
                type="button"
                onClick={async () => {
                  setAuthError(null);
                  const { error } = await signUpWithEmail(authEmail, authPassword);
                  if (error) setAuthError(error.message);
                  else setShowAuthModal(false);
                }}
              >
                회원가입
              </button>
              <button
                type="button"
                onClick={async () => {
                  setAuthError(null);
                  const { error } = await signInWithGoogle();
                  if (error) setAuthError(error.message);
                }}
              >
                Google 로그인
              </button>
              <button type="button" onClick={() => setShowAuthModal(false)}>
                닫기
              </button>
            </div>
          </div>
        </div>
      )}
    </div>
  );
}
export default App;
