import React, { useCallback, useEffect, useMemo, useRef, useState } from 'react';
import {
  activeRecords,
  buildBabyMilestonesAndVaccines,
  buildCalendarEvent,
  buildMapLinks,
  buildMonthGrid,
  buildQuickMemoEvent,
  canDeleteCalendar,
  classifyAttachmentUrl,
  computeAttachmentExpiryIso,
  duplicateEventByDays,
  expandEventsWithExceptions,
  getKoreanHoliday,
  getLunarDate,
  isAttachmentExpired,
  mergeDeltaRecords,
  parseQuickEventInput,
  resolveEventColor,
  shiftEventByDays,
  shouldApplyRemoteRecord,
  summarizeBabyLogsForDate,
  toLocalDateKey,
  type BabyLog,
  type BabyProfile,
  type Calendar,
  type CalendarDayHighlight,
  type CalendarEvent,
  type CalendarMember,
  type EventAttachment,
  type EventOccurrence,
  type ParsedIcsEvent,
  type UserPreferences,
} from '@cal-widget/shared';
import {
  createAttachmentSignedUrl,
  createLinkAttachment,
  ensureDefaultPersonalCalendar,
  ensureUserDefaultCalendars,
  fetchAttachmentsDelta,
  fetchBabyLogsDelta,
  fetchBabyProfilesDelta,
  fetchCalendarMembersDelta,
  fetchCalendarsDelta,
  fetchDayHighlightsDelta,
  fetchEventsDelta,
  fetchEventsForCalendar,
  fetchUserPreferences,
  listMyPendingInvitations,
  shareEventToUsers,
  signInWithEmail,
  signInWithGoogle,
  signOut,
  signUpWithEmail,
  softDeleteCalendar,
  softDeleteEventAttachment,
  subscribeRealtimeSync,
  supabase,
  updateCalendarMemberDisplay,
  uploadEventPhotoAttachment,
  upsertBabyLog,
  upsertBabyProfile,
  upsertCalendar,
  upsertDayHighlight,
  upsertEvent,
  upsertPreferences,
  type PendingInvitationItem,
} from './lib/supabase.ts';
import { compressImageFile } from './lib/imageCompression.ts';
import {
  checkForUpdate,
  clearAuthSession,
  downloadAndApplyUpdate,
  getAutostartEnabled,
  loadAuthSession,
  onTrayAutostartChange,
  onTrayClickThroughChange,
  onTrayPinChange,
  openExternalUrl,
  saveAuthSession,
  setAutostartEnabled as setNativeAutostartEnabled,
  setClickThrough,
  setDesktopPinned,
  setWidgetOpacity,
  type UpdateCheckResult,
} from './lib/tauriBridge.ts';
import { useLocalReminders } from './hooks/useLocalReminders.ts';
import { useBabyReminders } from './hooks/useBabyReminders.ts';
import { BabyCareModal } from './components/BabyCareModal.tsx';
import { CalendarBar } from './components/CalendarBar.tsx';
import {
  DDayBanner,
  EventSearchModal,
  IcsToolbarButtons,
  SelectedDateBabyCard,
  WeekTimelineView,
  YearMonthPickerPopover,
} from './components/CalendarExtras.tsx';
import { DayHighlightPopover } from './components/DayHighlightPopover.tsx';
import {
  IconBaby,
  IconBell,
  IconCheck,
  IconChevronLeft,
  IconChevronRight,
  IconCircle,
  IconLock,
  IconLogIn,
  IconLogOut,
  IconMapPin,
  IconPalette,
  IconPaperclip,
  IconPin,
  IconPlus,
  IconRepeat,
  IconSettings,
  IconUnlock,
  IconX,
} from './components/Icons.tsx';
import {
  EventDetailModal,
  type EventDeleteAction,
  type EventSaveAction,
} from './components/EventDetailModal.tsx';
import { JoinCalendarModal } from './components/JoinCalendarModal.tsx';
import { ReminderToastStack } from './components/ReminderToastStack.tsx';
import { SettingsPopover } from './components/SettingsPopover.tsx';
import { ShareCalendarModal } from './components/ShareCalendarModal.tsx';

const WEEKDAYS_KO = ['일', '월', '화', '수', '목', '금', '토'];
const LOCAL_EVENTS_KEY = 'calwidget.events.v1';
const LOCAL_CALENDARS_KEY = 'calwidget.calendars.v1';
const LOCAL_MEMBERS_KEY = 'calwidget.members.v1';
const LOCAL_HIGHLIGHTS_KEY = 'calwidget.highlights.v1';
const LOCAL_ATTACHMENTS_KEY = 'calwidget.attachments.v1';
const LOCAL_PREFS_KEY = 'calwidget.preferences.v1';
const LOCAL_CAL_ID_KEY = 'calwidget.localCalId.v1';

interface DetailModalState {
  mode: 'create' | 'edit';
  initialDateKey: string;
  initialTitle?: string;
  initialEvent?: CalendarEvent;
  occurrenceStart?: string;
  isRecurringInstance?: boolean;
}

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

function mergeDayHighlights(
  localList: readonly CalendarDayHighlight[],
  remoteList: readonly CalendarDayHighlight[]
): CalendarDayHighlight[] {
  const byKey = new Map<string, CalendarDayHighlight>();
  for (const item of localList) {
    byKey.set(`${item.calendar_id}::${item.date_key}`, item);
  }
  for (const remote of remoteList) {
    const key = `${remote.calendar_id}::${remote.date_key}`;
    const existing = byKey.get(key);
    if (shouldApplyRemoteRecord(existing, remote)) {
      byKey.set(key, remote);
    }
  }
  return Array.from(byKey.values());
}

function checkCalendarVisible(
  cal: Calendar,
  members: readonly CalendarMember[],
  userId: string | null
): boolean {
  if (!userId) return cal.is_visible;
  const member = members.find(
    (m) => m.calendar_id === cal.id && m.user_id === userId && m.deleted_at === null
  );
  return member ? member.is_visible : cal.is_visible;
}

function canWriteCalendar(
  cal: Calendar,
  members: readonly CalendarMember[],
  userId: string | null
): boolean {
  if (!userId) return true;
  const member = members.find(
    (m) => m.calendar_id === cal.id && m.user_id === userId && m.deleted_at === null
  );
  if (!member) return cal.user_id === userId;
  return member.role === 'owner' || member.role === 'editor';
}

function formatOccurrenceTimePrefix(occ: EventOccurrence): string {
  if (occ.event.is_all_day) return '';
  const d = new Date(occ.occurrenceStart);
  if (Number.isNaN(d.getTime())) return '';
  const hh = String(d.getHours()).padStart(2, '0');
  const mm = String(d.getMinutes()).padStart(2, '0');
  return `${hh}:${mm}`;
}

export function App() {
  const now = new Date();
  const [viewYear, setViewYear] = useState(now.getFullYear());
  const [viewMonth, setViewMonth] = useState(now.getMonth() + 1);
  const [selectedDateKey, setSelectedDateKey] = useState(() => toLocalDateKey(now));
  const [calendarViewMode, setCalendarViewMode] = useState<'month' | 'week'>('month');
  const [showYmPicker, setShowYmPicker] = useState(false);
  const [showSearchModal, setShowSearchModal] = useState(false);
  const [babyModalInitialDate, setBabyModalInitialDate] = useState<string | null>(null);
  const [pinned, setPinned] = useState(true);
  const [locked, setLocked] = useState(false);
  const [autostartEnabled, setAutostartEnabled] = useState(true);

  const [userId, setUserId] = useState<string | null>(null);
  const [loggedInEmail, setLoggedInEmail] = useState<string | null>(null);
  const [calendars, setCalendars] = useState<Calendar[]>(() =>
    loadCached<Calendar[]>(LOCAL_CALENDARS_KEY, [createLocalDefaultCalendar()])
  );
  const [members, setMembers] = useState<CalendarMember[]>(() =>
    loadCached<CalendarMember[]>(LOCAL_MEMBERS_KEY, [])
  );
  const [events, setEvents] = useState<CalendarEvent[]>(() =>
    loadCached<CalendarEvent[]>(LOCAL_EVENTS_KEY, [])
  );
  const [dayHighlights, setDayHighlights] = useState<CalendarDayHighlight[]>(() =>
    loadCached<CalendarDayHighlight[]>(LOCAL_HIGHLIGHTS_KEY, [])
  );
  const [attachments, setAttachments] = useState<EventAttachment[]>(() =>
    loadCached<EventAttachment[]>(LOCAL_ATTACHMENTS_KEY, [])
  );
  const [pendingInvitations, setPendingInvitations] = useState<PendingInvitationItem[]>([]);
  const [preferences, setPreferences] = useState<UserPreferences>(() =>
    loadCached<UserPreferences>(LOCAL_PREFS_KEY, createDefaultPreferences())
  );
  const [opacity, setOpacity] = useState(() => preferences.opacity);
  const activeUserRef = useRef<string | null>(null);
  const explicitSignOutRef = useRef(false);
  const lastSyncSucceededRef = useRef(false);
  const pendingRestoreRef = useRef(false);
  const prefsSyncTimerRef = useRef<number | null>(null);
  const lastLocalPrefsWriteMsRef = useRef<number>(0);
  const preferencesRef = useRef<UserPreferences>(preferences);
  const signedUrlCacheRef = useRef<Map<string, { url: string; expiresAtMs: number }>>(new Map());
  const localPhotoUrlMapRef = useRef<Map<string, string>>(new Map());

  // Quick-memo inline editor state (double-click on a date cell)
  const [editingDateKey, setEditingDateKey] = useState<string | null>(null);
  const [memoDraft, setMemoDraft] = useState('');
  const [memoColor, setMemoColor] = useState('#4F8EF7');

  // Modals & Popovers
  const [detailModal, setDetailModal] = useState<DetailModalState | null>(null);
  const [highlightPicker, setHighlightPicker] = useState<{
    dateKey: string;
    top: number;
    left: number;
  } | null>(null);
  const [showSettings, setShowSettings] = useState(false);
  const [shareTargetCalendar, setShareTargetCalendar] = useState<Calendar | null>(null);
  const [showJoinModal, setShowJoinModal] = useState(false);
  const [initialInviteToken, setInitialInviteToken] = useState('');

  // Auth modal state
  const [showAuthModal, setShowAuthModal] = useState(false);
  const [showBabyCareModal, setShowBabyCareModal] = useState(false);
  const [babyProfiles, setBabyProfiles] = useState<BabyProfile[]>(() =>
    loadCached<BabyProfile[]>('calwidget.babyProfiles.v1', [])
  );
  const [babyLogs, setBabyLogs] = useState<BabyLog[]>(() =>
    loadCached<BabyLog[]>('calwidget.babyLogs.v1', [])
  );
  const [authEmail, setAuthEmail] = useState('');
  const [authPassword, setAuthPassword] = useState('');
  const [authError, setAuthError] = useState<string | null>(null);

  // Auto-update state
  const appVersion = (import.meta.env.VITE_APP_VERSION as string | undefined) || '0.1.0';
  const [updateBanner, setUpdateBanner] = useState<{
    message: string;
    isError: boolean;
    retryTarget?: UpdateCheckResult;
  } | null>(null);
  const [updateStatusText, setUpdateStatusText] = useState<string | null>(null);
  const [isCheckingUpdate, setIsCheckingUpdate] = useState(false);
  const lastUpdateCheckSuccessRef = useRef(false);
  const lastAutoCheckMsRef = useRef(0);

  // Quick one-line natural language input & upcoming event countdown
  const [quickInput, setQuickInput] = useState('');
  const quickInputRef = useRef<HTMLInputElement | null>(null);
  const [nowTick, setNowTick] = useState(() => Date.now());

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
    localStorage.setItem(LOCAL_HIGHLIGHTS_KEY, JSON.stringify(dayHighlights));
  }, [dayHighlights]);

  useEffect(() => {
    localStorage.setItem(LOCAL_ATTACHMENTS_KEY, JSON.stringify(attachments));
  }, [attachments]);

  useEffect(() => {
    const params = new URLSearchParams(window.location.search);
    const invite = params.get('invite')?.trim();
    if (invite) {
      setInitialInviteToken(invite);
      setShowJoinModal(true);
      params.delete('invite');
      const nextSearch = params.toString();
      const nextUrl = `${window.location.pathname}${nextSearch ? `?${nextSearch}` : ''}${window.location.hash}`;
      window.history.replaceState({}, '', nextUrl);
    }
  }, []);

  useEffect(() => {
    preferencesRef.current = preferences;
    localStorage.setItem(LOCAL_PREFS_KEY, JSON.stringify(preferences));
  }, [preferences]);

  useEffect(() => {
    void setDesktopPinned(pinned);
  }, [pinned]);

  useEffect(() => {
    let unlistenClickThrough: (() => void) | undefined;
    let unlistenPin: (() => void) | undefined;
    let unlistenAutostart: (() => void) | undefined;
    void getAutostartEnabled().then((enabled) => setAutostartEnabled(enabled));
    void onTrayClickThroughChange((nextLocked) => setLocked(nextLocked)).then((fn) => {
      unlistenClickThrough = fn;
    });
    void onTrayPinChange((nextPinned) => setPinned(nextPinned)).then((fn) => {
      unlistenPin = fn;
    });
    void onTrayAutostartChange((nextEnabled) => setAutostartEnabled(nextEnabled)).then((fn) => {
      unlistenAutostart = fn;
    });
    return () => {
      unlistenClickThrough?.();
      unlistenPin?.();
      unlistenAutostart?.();
    };
  }, []);

  useEffect(() => {
    void setClickThrough(locked);
  }, [locked]);

  useEffect(() => {
    document.documentElement.style.setProperty('--widget-opacity', String(opacity));
    void setWidgetOpacity(opacity);
  }, [opacity]);

  // Supabase Auth session + initial delta sync + Realtime subscription
  useEffect(() => {
    if (!supabase) return;

    let activeChannel: ReturnType<typeof subscribeRealtimeSync> = null;
    let disposed = false;

    const persistSessionBackup = async (session: {
      access_token: string;
      refresh_token: string;
      user: { id: string; email?: string | null };
    }) => {
      if (!session.access_token || !session.refresh_token) return;
      await saveAuthSession(
        JSON.stringify({
          access_token: session.access_token,
          refresh_token: session.refresh_token,
          user_id: session.user.id,
          email: session.user.email ?? null,
        })
      ).catch(() => {});
    };

    const initForUser = async (uid: string) => {
      if (activeUserRef.current === uid && lastSyncSucceededRef.current) return;
      activeUserRef.current = uid;
      setUserId(uid);

      try {
        await ensureUserDefaultCalendars().catch(() => {});
        const [
          remoteCals,
          remoteMembers,
          remoteEvents,
          remoteHighlights,
          remoteAttachments,
          remotePrefs,
          pendingInvites,
          remoteBabyProfiles,
          remoteBabyLogs,
        ] = await Promise.all([
          fetchCalendarsDelta(uid),
          fetchCalendarMembersDelta(),
          fetchEventsDelta(uid),
          fetchDayHighlightsDelta(),
          fetchAttachmentsDelta(),
          fetchUserPreferences(uid),
          listMyPendingInvitations().catch(() => []),
          fetchBabyProfilesDelta().catch(() => []),
          fetchBabyLogsDelta().catch(() => []),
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

        const localHighlights = loadCached<CalendarDayHighlight[]>(LOCAL_HIGHLIGHTS_KEY, []).filter(
          (h) => h.updated_by === 'local' && h.deleted_at === null
        );
        if (primaryCal && localHighlights.length > 0) {
          const remappedHl = localHighlights.map((h) => ({
            ...h,
            calendar_id: primaryCal.id,
            updated_by: uid,
          }));
          const savedHl = await Promise.all(
            remappedHl.map((h) => upsertDayHighlight(h).catch(() => h))
          );
          setDayHighlights(mergeDayHighlights(savedHl, remoteHighlights));
        } else {
          setDayHighlights(remoteHighlights);
        }

        if (mergedCals.length > 0) {
          setCalendars(mergedCals);
        }
        setMembers(remoteMembers);
        setAttachments(remoteAttachments);
        setPendingInvitations(pendingInvites);
        setBabyProfiles(remoteBabyProfiles);
        setBabyLogs(remoteBabyLogs);
        if (remotePrefs) {
          setPreferences(remotePrefs);
          setOpacity(remotePrefs.opacity);
        } else {
          setPreferences((prev) => ({ ...prev, user_id: uid }));
        }
        lastSyncSucceededRef.current = true;
        pendingRestoreRef.current = false;
      } catch (err) {
        lastSyncSucceededRef.current = false;
        pendingRestoreRef.current = true;
        console.error('Initial delta sync failed:', err);
      }

      activeChannel?.unsubscribe();
      activeChannel = subscribeRealtimeSync(uid, {
        onEventChange: (remote) => setEvents((prev) => mergeDeltaRecords(prev, [remote])),
        onCalendarChange: (remote) => setCalendars((prev) => mergeDeltaRecords(prev, [remote])),
        onPreferencesChange: (prefs: UserPreferences) => {
          const withinLocalGrace = Date.now() - lastLocalPrefsWriteMsRef.current < 2000;
          const localUpdatedMs = Date.parse(preferencesRef.current.updated_at || '');
          const remoteUpdatedMs = Date.parse(prefs.updated_at || '');
          if (withinLocalGrace) return;
          if (!Number.isNaN(localUpdatedMs) && !Number.isNaN(remoteUpdatedMs) && remoteUpdatedMs < localUpdatedMs) {
            return;
          }
          setPreferences(prefs);
          setOpacity(prefs.opacity);
        },
        onDayHighlightChange: (remoteHighlight) => {
          setDayHighlights((prev) => mergeDayHighlights(prev, [remoteHighlight]));
        },
        onAttachmentChange: (remoteAttachment) => {
          setAttachments((prev) => mergeDeltaRecords(prev, [remoteAttachment]));
        },
        onBabyProfileChange: (remoteProfile) => {
          setBabyProfiles((prev) => mergeDeltaRecords(prev, [remoteProfile]));
        },
        onBabyLogChange: (remoteLog) => {
          setBabyLogs((prev) => mergeDeltaRecords(prev, [remoteLog]));
        },
        onMemberChange: (remoteMember) => {
          setMembers((prev) => mergeDeltaRecords(prev, [remoteMember]));
          if (remoteMember.user_id !== uid) return;
          if (remoteMember.deleted_at !== null) {
            setEvents((prev) => prev.filter((e) => e.calendar_id !== remoteMember.calendar_id));
            setCalendars((prev) => prev.filter((c) => c.id !== remoteMember.calendar_id));
            setDayHighlights((prev) =>
              prev.filter((h) => h.calendar_id !== remoteMember.calendar_id)
            );
            setAttachments((prev) =>
              prev.filter((a) => a.calendar_id !== remoteMember.calendar_id)
            );
          } else {
            void fetchCalendarsDelta(uid)
              .then((cals) => setCalendars((prev) => mergeDeltaRecords(prev, cals)))
              .catch(console.error);
            void fetchEventsForCalendar(remoteMember.calendar_id)
              .then((calEvents) => setEvents((prev) => mergeDeltaRecords(prev, calEvents)))
              .catch(console.error);
            void fetchDayHighlightsDelta()
              .then((hls) => setDayHighlights((prev) => mergeDayHighlights(prev, hls)))
              .catch(console.error);
            void fetchAttachmentsDelta()
              .then((atts) => setAttachments((prev) => mergeDeltaRecords(prev, atts)))
              .catch(console.error);
          }
        },
      });
    };

    const resetSessionState = () => {
      activeUserRef.current = null;
      lastSyncSucceededRef.current = false;
      pendingRestoreRef.current = false;
      setUserId(null);
      setLoggedInEmail(null);
      localStorage.removeItem(LOCAL_EVENTS_KEY);
      localStorage.removeItem(LOCAL_CALENDARS_KEY);
      localStorage.removeItem(LOCAL_MEMBERS_KEY);
      localStorage.removeItem(LOCAL_HIGHLIGHTS_KEY);
      localStorage.removeItem(LOCAL_ATTACHMENTS_KEY);
      localStorage.removeItem(LOCAL_PREFS_KEY);
      signedUrlCacheRef.current.clear();
      for (const objUrl of localPhotoUrlMapRef.current.values()) {
        URL.revokeObjectURL(objUrl);
      }
      localPhotoUrlMapRef.current.clear();
      setEvents([]);
      setMembers([]);
      setDayHighlights([]);
      setAttachments([]);
      setPendingInvitations([]);
      const defaultPrefs = createDefaultPreferences();
      setCalendars([createLocalDefaultCalendar()]);
      setPreferences(defaultPrefs);
      setOpacity(defaultPrefs.opacity);
    };

    const isPermanentSessionError = (msg?: string) => {
      if (!msg) return false;
      const lower = msg.toLowerCase();
      return (
        lower.includes('invalid_grant') ||
        lower.includes('refresh_token_not_found') ||
        lower.includes('refresh token not found') ||
        lower.includes('invalid refresh token')
      );
    };

    const restoreSessionAndSync = async () => {
      if (disposed || !supabase) return;
      try {
        const { data } = await supabase.auth.getSession();
        if (data.session?.user?.id) {
          explicitSignOutRef.current = false;
          setLoggedInEmail(data.session.user.email ?? null);
          await persistSessionBackup(data.session);
          await initForUser(data.session.user.id);
          return;
        }
      } catch {
        pendingRestoreRef.current = true;
      }

      const rawBackup = await loadAuthSession();
      if (!rawBackup) return;
      try {
        const backup = JSON.parse(rawBackup) as {
          access_token?: string;
          refresh_token?: string;
          user_id?: string;
          email?: string | null;
        };
        if (!backup.access_token || !backup.refresh_token) return;
        if (backup.user_id) {
          setUserId(backup.user_id);
        }
        if (backup.email) {
          setLoggedInEmail(backup.email);
        }

        const { data: restored, error } = await supabase.auth.setSession({
          access_token: backup.access_token,
          refresh_token: backup.refresh_token,
        });
        if (error) {
          if (isPermanentSessionError(error.message)) {
            await clearAuthSession().catch(() => {});
            resetSessionState();
          } else {
            pendingRestoreRef.current = true;
          }
          return;
        }
        if (restored.session?.user?.id) {
          explicitSignOutRef.current = false;
          setLoggedInEmail(restored.session.user.email ?? null);
          await persistSessionBackup(restored.session);
          await initForUser(restored.session.user.id);
        }
      } catch {
        pendingRestoreRef.current = true;
      }
    };

    void restoreSessionAndSync();

    const retryTimers = [5000, 15000, 30000].map((delayMs) =>
      window.setTimeout(() => {
        if (!lastSyncSucceededRef.current || pendingRestoreRef.current) {
          void restoreSessionAndSync();
        }
      }, delayMs)
    );

    const handleOnline = () => {
      if (!lastSyncSucceededRef.current || pendingRestoreRef.current) {
        void restoreSessionAndSync();
      }
    };
    window.addEventListener('online', handleOnline);

    const { data: authListener } = supabase.auth.onAuthStateChange((event, session) => {
      if (session?.user?.id) {
        explicitSignOutRef.current = false;
        setLoggedInEmail(session.user.email ?? null);
        void persistSessionBackup(session);
        void initForUser(session.user.id);
      } else if (event === 'SIGNED_OUT' && explicitSignOutRef.current) {
        activeChannel?.unsubscribe();
        void clearAuthSession().catch(() => {});
        resetSessionState();
      }
    });

    return () => {
      disposed = true;
      for (const id of retryTimers) {
        window.clearTimeout(id);
      }
      window.removeEventListener('online', handleOnline);
      activeChannel?.unsubscribe();
      authListener.subscription.unsubscribe();
    };
  }, []);

  const visibleCalendarIds = useMemo(() => {
    const ids = new Set<string>();
    for (const cal of activeRecords(calendars)) {
      if (checkCalendarVisible(cal, members, userId)) {
        ids.add(cal.id);
      }
    }
    return ids;
  }, [calendars, members, userId]);

  const primaryWritableCalendar = useMemo(() => {
    const active = activeRecords(calendars);
    return (
      active.find((c) => visibleCalendarIds.has(c.id) && canWriteCalendar(c, members, userId)) ??
      active.find((c) => canWriteCalendar(c, members, userId)) ??
      active[0] ??
      null
    );
  }, [calendars, visibleCalendarIds, members, userId]);

  const {
    permission,
    activeToasts,
    requestPermission,
    dismissToast,
    snoozeToast,
    sendTestNotification,
  } = useLocalReminders({
      events,
      visibleCalendarIds,
      enabled: true,
    });

  const activeBabyProfile = useMemo(() => activeRecords(babyProfiles)[0] ?? null, [babyProfiles]);
  const { settings: babyReminderSettings, updateSettings: updateBabyReminderSettings } =
    useBabyReminders({
      logs: babyLogs,
      birthDate: activeBabyProfile?.birth_date,
      babyName: activeBabyProfile?.name,
    });

  const orderedWeekdays = useMemo(() => {
    const start = preferences.first_day_of_week;
    return Array.from({ length: 7 }, (_, i) => {
      const dow = (start + i) % 7;
      return { dow, label: WEEKDAYS_KO[dow] };
    });
  }, [preferences.first_day_of_week]);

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
    const filteredEvents = events.filter((ev) => visibleCalendarIds.has(ev.calendar_id));

    for (const occ of expandEventsWithExceptions(filteredEvents, rangeStart, rangeEnd, {
      useLocalDate: true,
    })) {
      const list = map.get(occ.dateKey) ?? [];
      list.push(occ);
      map.set(occ.dateKey, list);
    }
    return map;
  }, [events, gridCells, visibleCalendarIds]);

  const highlightByDate = useMemo(() => {
    const map = new Map<string, CalendarDayHighlight>();
    const active = activeRecords(dayHighlights).filter((h) =>
      visibleCalendarIds.has(h.calendar_id)
    );
    for (const hl of active) {
      const existing = map.get(hl.date_key);
      if (!existing || Date.parse(hl.updated_at) >= Date.parse(existing.updated_at)) {
        map.set(hl.date_key, hl);
      }
    }
    return map;
  }, [dayHighlights, visibleCalendarIds]);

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

    const targetCal = primaryWritableCalendar ?? createLocalDefaultCalendar();
    const newEvent = buildQuickMemoEvent({
      id: crypto.randomUUID(),
      calendarId: targetCal.id,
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
  }, [editingDateKey, memoDraft, memoColor, primaryWritableCalendar, userId]);

  const handleToggleComplete = async (ev: CalendarEvent) => {
    const updated: CalendarEvent = {
      ...ev,
      is_completed: !ev.is_completed,
      updated_by: userId ?? ev.updated_by,
      updated_at: new Date().toISOString(),
      version: ev.version + 1,
    };
    setEvents((prev) => mergeDeltaRecords(prev, [updated]));
    if (userId) {
      const saved = await upsertEvent(updated).catch((err) => {
        console.error(err);
        return null;
      });
      if (saved) setEvents((prev) => mergeDeltaRecords(prev, [saved]));
    }
  };

  const handleSoftDelete = async (ev: CalendarEvent) => {
    const nowIso = new Date().toISOString();
    const deleted: CalendarEvent = {
      ...ev,
      deleted_at: nowIso,
      updated_by: userId ?? ev.updated_by,
      updated_at: nowIso,
      version: ev.version + 1,
    };
    setEvents((prev) => mergeDeltaRecords(prev, [deleted]));
    if (userId) {
      const saved = await upsertEvent(deleted).catch((err) => {
        console.error(err);
        return null;
      });
      if (saved) setEvents((prev) => mergeDeltaRecords(prev, [saved]));
    }
  };

  const handleShiftEvent = async (ev: CalendarEvent, deltaDays: number) => {
    const updated = shiftEventByDays(ev, deltaDays, userId);
    setEvents((prev) => mergeDeltaRecords(prev, [updated]));
    if (userId) {
      const saved = await upsertEvent(updated).catch((err) => {
        console.error(err);
        return null;
      });
      if (saved) setEvents((prev) => mergeDeltaRecords(prev, [saved]));
    }
  };

  const handleDuplicateEvent = async (ev: CalendarEvent, deltaDays: number) => {
    const copied = duplicateEventByDays(ev, deltaDays, crypto.randomUUID(), userId);
    setEvents((prev) => mergeDeltaRecords(prev, [copied]));
    if (userId) {
      const saved = await upsertEvent(copied).catch((err) => {
        console.error(err);
        return null;
      });
      if (saved) setEvents((prev) => mergeDeltaRecords(prev, [saved]));
    }
  };

  const handleImportIcsEvents = async (parsed: ParsedIcsEvent[]): Promise<number> => {
    const targetCal = primaryWritableCalendar ?? createLocalDefaultCalendar();
    const localTz = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Seoul';
    const nowIso = new Date().toISOString();
    const createdList: CalendarEvent[] = parsed.map((p) =>
      buildCalendarEvent({
        id: crypto.randomUUID(),
        calendarId: targetCal.id,
        userId: userId ?? 'local',
        title: p.title,
        description: p.description,
        location: p.location,
        startAt: p.start_at,
        endAt: p.end_at,
        isAllDay: p.is_all_day,
        timezone: p.is_all_day ? 'UTC' : localTz,
        rrule: p.rrule,
        nowIso,
      })
    );
    setEvents((prev) => mergeDeltaRecords(prev, createdList));
    if (userId) {
      await Promise.all(createdList.map((ev) => upsertEvent(ev).catch(console.error)));
    }
    return createdList.length;
  };

  const jumpToDateKey = (dateKey: string) => {
    const [y, m] = dateKey.split('-').map(Number);
    if (y && m) {
      setViewYear(y);
      setViewMonth(m);
    }
    setSelectedDateKey(dateKey);
  };

  const activeAttachmentEventIds = useMemo(() => {
    const ids = new Set<string>();
    for (const att of attachments) {
      if (!isAttachmentExpired(att)) {
        ids.add(att.event_id);
      }
    }
    return ids;
  }, [attachments]);

  const handleAddPhotoAttachment = useCallback(
    async (event: CalendarEvent, file: File) => {
      const compressed = await compressImageFile(file);
      if (userId) {
        const uploaded = await uploadEventPhotoAttachment({
          calendarId: event.calendar_id,
          eventId: event.id,
          uploadedBy: userId,
          blob: compressed.blob,
          mimeType: compressed.mimeType,
          extension: compressed.extension,
          title: file.name,
          retentionDays: preferences.photo_retention_days,
        });
        setAttachments((prev) => mergeDeltaRecords(prev, [uploaded]));
        return;
      }

      const nowIso = new Date().toISOString();
      const id = crypto.randomUUID();
      const localObjUrl = URL.createObjectURL(compressed.blob);
      localPhotoUrlMapRef.current.set(id, localObjUrl);
      const localAtt: EventAttachment = {
        id,
        event_id: event.id,
        calendar_id: event.calendar_id,
        uploaded_by: 'local',
        kind: 'photo',
        storage_path: null,
        external_url: null,
        title: file.name,
        mime_type: compressed.mimeType,
        file_size_bytes: compressed.sizeBytes,
        expires_at: computeAttachmentExpiryIso(preferences.photo_retention_days),
        created_at: nowIso,
        updated_at: nowIso,
        deleted_at: null,
      };
      setAttachments((prev) => mergeDeltaRecords(prev, [localAtt]));
    },
    [userId, preferences.photo_retention_days]
  );

  const handleAddLinkAttachment = useCallback(
    async (event: CalendarEvent, url: string, title?: string) => {
      if (userId) {
        const created = await createLinkAttachment({
          calendarId: event.calendar_id,
          eventId: event.id,
          uploadedBy: userId,
          url,
          title,
        });
        setAttachments((prev) => mergeDeltaRecords(prev, [created]));
        return;
      }

      const classified = classifyAttachmentUrl(url);
      if (!classified) {
        throw new Error('유효한 http:// 또는 https:// 링크만 추가할 수 있습니다.');
      }
      const nowIso = new Date().toISOString();
      const localAtt: EventAttachment = {
        id: crypto.randomUUID(),
        event_id: event.id,
        calendar_id: event.calendar_id,
        uploaded_by: 'local',
        kind: classified.kind,
        storage_path: null,
        external_url: classified.url,
        title: title?.trim() || classified.url,
        mime_type: null,
        file_size_bytes: null,
        expires_at: null,
        created_at: nowIso,
        updated_at: nowIso,
        deleted_at: null,
      };
      setAttachments((prev) => mergeDeltaRecords(prev, [localAtt]));
    },
    [userId]
  );

  const handleDeleteAttachment = useCallback(
    async (attachment: EventAttachment) => {
      const localUrl = localPhotoUrlMapRef.current.get(attachment.id);
      if (localUrl) {
        URL.revokeObjectURL(localUrl);
        localPhotoUrlMapRef.current.delete(attachment.id);
      }
      const deleted = await softDeleteEventAttachment(attachment);
      setAttachments((prev) => mergeDeltaRecords(prev, [deleted]));
    },
    []
  );

  const resolvePhotoUrl = useCallback(async (attachment: EventAttachment): Promise<string | null> => {
    const localUrl = localPhotoUrlMapRef.current.get(attachment.id);
    if (localUrl) return localUrl;
    if (!attachment.storage_path) return null;

    const cached = signedUrlCacheRef.current.get(attachment.storage_path);
    if (cached && cached.expiresAtMs > Date.now() + 60_000) {
      return cached.url;
    }

    const signed = await createAttachmentSignedUrl(attachment.storage_path, 3600);
    if (signed) {
      signedUrlCacheRef.current.set(attachment.storage_path, {
        url: signed,
        expiresAtMs: Date.now() + 3600 * 1000,
      });
    }
    return signed;
  }, []);

  const handleSaveDetailEvent = async (action: EventSaveAction) => {
    let target = action.kind === 'create_exception' ? action.exceptionEvent : action.event;
    setEvents((prev) => mergeDeltaRecords(prev, [target]));
    if (userId) {
      try {
        const saved = await upsertEvent(target);
        target = saved;
        setEvents((prev) => mergeDeltaRecords(prev, [saved]));
        if (action.kind === 'create' && action.shareWithUserIds && action.shareWithUserIds.length > 0) {
          await shareEventToUsers(saved.id, action.shareWithUserIds).catch(console.error);
        }
      } catch (err) {
        console.error('Failed to save event:', err);
      }
    }

    if (action.kind !== 'update' && action.pendingAttachments) {
      for (const file of action.pendingAttachments.files) {
        await handleAddPhotoAttachment(target, file).catch(console.error);
      }
      for (const lnk of action.pendingAttachments.links) {
        await handleAddLinkAttachment(target, lnk.url, lnk.title).catch(console.error);
      }
    }
  };

  const handleDeleteDetailEvent = async (action: EventDeleteAction) => {
    const nowIso = new Date().toISOString();

    if (action.kind === 'single' || action.kind === 'soft_delete_series') {
      const target = action.kind === 'single' ? action.event : action.masterEvent;
      await handleSoftDelete(target);
      return;
    }

    if (action.kind === 'exclude_occurrence') {
      const nextExdates = Array.from(
        new Set([...(action.masterEvent.exdates ?? []), action.occurrenceStart])
      );
      const updatedMaster: CalendarEvent = {
        ...action.masterEvent,
        exdates: nextExdates,
        updated_by: userId ?? action.masterEvent.updated_by,
        updated_at: nowIso,
        version: action.masterEvent.version + 1,
      };
      setEvents((prev) => mergeDeltaRecords(prev, [updatedMaster]));
      if (userId) {
        const saved = await upsertEvent(updatedMaster).catch((err) => {
          console.error(err);
          return null;
        });
        if (saved) setEvents((prev) => mergeDeltaRecords(prev, [saved]));
      }
      return;
    }

    if (action.kind === 'soft_delete_exception') {
      const exc = action.exceptionEvent;
      await handleSoftDelete(exc);
      if (exc.recurrence_id && exc.original_start_at) {
        const parent = events.find((e) => e.id === exc.recurrence_id && e.deleted_at === null);
        if (parent) {
          const nextExdates = Array.from(
            new Set([...(parent.exdates ?? []), exc.original_start_at])
          );
          const updatedParent: CalendarEvent = {
            ...parent,
            exdates: nextExdates,
            updated_by: userId ?? parent.updated_by,
            updated_at: nowIso,
            version: parent.version + 1,
          };
          setEvents((prev) => mergeDeltaRecords(prev, [updatedParent]));
          if (userId) {
            const saved = await upsertEvent(updatedParent).catch((err) => {
              console.error(err);
              return null;
            });
            if (saved) setEvents((prev) => mergeDeltaRecords(prev, [saved]));
          }
        }
      }
    }
  };

  const handleUpdatePreferences = async (patch: Partial<UserPreferences>) => {
    const nextOpacity = patch.opacity ?? opacity;
    if (patch.opacity !== undefined) {
      setOpacity(patch.opacity);
    }
    lastLocalPrefsWriteMsRef.current = Date.now();
    const updatedPrefs: UserPreferences = {
      ...preferences,
      ...patch,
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
      if (prefsSyncTimerRef.current !== null) {
        window.clearTimeout(prefsSyncTimerRef.current);
      }
      prefsSyncTimerRef.current = window.setTimeout(() => {
        prefsSyncTimerRef.current = null;
        void upsertPreferences(updatedPrefs).catch(console.error);
      }, 400);
    }
  };

  const handleToggleAutostart = async (enabled: boolean) => {
    setAutostartEnabled(enabled);
    try {
      const actual = await setNativeAutostartEnabled(enabled);
      setAutostartEnabled(actual);
    } catch (err) {
      console.error('Failed to toggle autostart:', err);
    }
  };

  const handleSignOut = async () => {
    explicitSignOutRef.current = true;
    await clearAuthSession().catch(() => {});
    await signOut();
    activeUserRef.current = null;
    lastSyncSucceededRef.current = false;
    pendingRestoreRef.current = false;
    setUserId(null);
    setLoggedInEmail(null);
  };

  const applyPendingUpdate = useCallback(async (info: UpdateCheckResult) => {
    setUpdateBanner({
      message: `새 버전 v${info.latest_version} 다운로드 및 자동 재시작 중...`,
      isError: false,
    });
    setUpdateStatusText(`v${info.latest_version} 업데이트 설치 중...`);
    try {
      await downloadAndApplyUpdate(info.download_url, info.sha256);
    } catch (err) {
      const msg =
        typeof err === 'string'
          ? err
          : err instanceof Error
            ? err.message
            : '업데이트 적용에 실패했습니다.';
      setUpdateBanner({
        message: `업데이트 실패: ${msg}`,
        isError: true,
        retryTarget: info,
      });
      setUpdateStatusText(`업데이트 실패: ${msg}`);
    }
  }, []);

  const runUpdateCheck = useCallback(
    async (silentIfLatest: boolean) => {
      lastAutoCheckMsRef.current = Date.now();
      setIsCheckingUpdate(true);
      if (!silentIfLatest) {
        setUpdateStatusText('새 버전 확인 중...');
      }
      try {
        const result = await checkForUpdate();
        if (!result) {
          if (!silentIfLatest) {
            setUpdateStatusText('Windows 데스크톱 앱에서만 자동 업데이트를 지원합니다.');
          }
          return;
        }
        lastUpdateCheckSuccessRef.current = true;
        if (result.update_available) {
          await applyPendingUpdate(result);
        } else if (!silentIfLatest) {
          setUpdateStatusText(`최신 버전(v${result.current_version})을 사용 중입니다.`);
        }
      } catch (err) {
        if (!silentIfLatest) {
          const msg =
            typeof err === 'string'
              ? err
              : err instanceof Error
                ? err.message
                : '업데이트 확인 실패';
          setUpdateStatusText(msg);
        }
      } finally {
        setIsCheckingUpdate(false);
      }
    },
    [applyPendingUpdate]
  );

  useEffect(() => {
    const t1 = window.setTimeout(() => {
      void runUpdateCheck(true);
    }, 1500);
    const t2 = window.setTimeout(() => {
      if (!lastUpdateCheckSuccessRef.current) void runUpdateCheck(true);
    }, 15000);
    const t3 = window.setTimeout(() => {
      if (!lastUpdateCheckSuccessRef.current) void runUpdateCheck(true);
    }, 45000);
    const onWake = () => {
      if (Date.now() - lastAutoCheckMsRef.current > 10 * 60_000) {
        void runUpdateCheck(true);
      }
    };
    window.addEventListener('online', onWake);
    window.addEventListener('focus', onWake);
    return () => {
      window.clearTimeout(t1);
      window.clearTimeout(t2);
      window.clearTimeout(t3);
      window.removeEventListener('online', onWake);
      window.removeEventListener('focus', onWake);
    };
  }, [runUpdateCheck]);

  useEffect(() => {
    const id = window.setInterval(() => setNowTick(Date.now()), 60_000);
    return () => window.clearInterval(id);
  }, []);

  useEffect(() => {
    const onKeyDown = (e: KeyboardEvent) => {
      if ((e.ctrlKey || e.metaKey) && e.key.toLowerCase() === 'k') {
        e.preventDefault();
        quickInputRef.current?.focus();
        return;
      }
      const tag = (e.target as HTMLElement | null)?.tagName?.toLowerCase();
      if (tag === 'input' || tag === 'textarea' || tag === 'select') return;
      if (!e.ctrlKey && !e.metaKey && !e.altKey && e.key.toLowerCase() === 'n') {
        e.preventDefault();
        quickInputRef.current?.focus();
      }
    };
    window.addEventListener('keydown', onKeyDown);
    return () => window.removeEventListener('keydown', onKeyDown);
  }, []);

  const quickParsedPreview = useMemo(() => parseQuickEventInput(quickInput), [quickInput]);

  const handleQuickAddSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    const parsed = parseQuickEventInput(quickInput);
    if (!parsed) return;

    const targetCal = primaryWritableCalendar ?? createLocalDefaultCalendar();
    const localTz = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Seoul';
    const nowIso = new Date().toISOString();

    const startAt = parsed.isAllDay
      ? `${parsed.dateKey}T00:00:00.000Z`
      : new Date(`${parsed.dateKey}T${parsed.startTime}`).toISOString();
    const endAt = parsed.isAllDay
      ? `${parsed.dateKey}T23:59:59.999Z`
      : new Date(`${parsed.dateKey}T${parsed.endTime}`).toISOString();

    const created = buildCalendarEvent({
      id: crypto.randomUUID(),
      calendarId: targetCal.id,
      userId: userId ?? 'local',
      title: parsed.title,
      startAt,
      endAt,
      isAllDay: parsed.isAllDay,
      timezone: parsed.isAllDay ? 'UTC' : localTz,
      colorOverride: parsed.colorOverride,
      reminderMinutes: parsed.reminderMinutes,
      nowIso,
    });

    setEvents((prev) => mergeDeltaRecords(prev, [created]));
    setQuickInput('');

    if (userId) {
      try {
        const saved = await upsertEvent(created);
        setEvents((prev) => mergeDeltaRecords(prev, [saved]));
      } catch (err) {
        console.error('Failed to sync quick event:', err);
      }
    }
  };

  const nextUpcomingEvent = useMemo(() => {
    const todayKey = toLocalDateKey(new Date(nowTick));
    const todayOccs = visibleEventsByDate.get(todayKey) ?? [];
    const upcoming = todayOccs
      .filter((occ) => !occ.event.is_all_day && !occ.event.is_completed)
      .map((occ) => ({
        occ,
        startMs: Date.parse(occ.occurrenceStart),
        endMs: Date.parse(occ.occurrenceEnd),
      }))
      .filter((item) => !Number.isNaN(item.startMs) && item.endMs >= nowTick)
      .sort((a, b) => a.startMs - b.startMs);

    const first = upcoming[0];
    if (!first) return null;
    const diffMins = Math.round((first.startMs - nowTick) / 60_000);
    const d = new Date(first.startMs);
    const h24 = d.getHours();
    const period = h24 < 12 ? '오전' : '오후';
    const h12 = h24 % 12 === 0 ? 12 : h24 % 12;
    const timeLabel = `${period} ${h12}:${String(d.getMinutes()).padStart(2, '0')}`;
    const countdownLabel =
      diffMins <= 0
        ? '진행 중'
        : diffMins < 60
          ? `${diffMins}분 후`
          : `${Math.floor(diffMins / 60)}시간 ${diffMins % 60}분 후`;
    const loc = [first.occ.event.location, first.occ.event.location_address]
      .filter(Boolean)
      .join(' ')
      .trim();
    const mapUrl = loc ? (buildMapLinks(first.occ.event)?.googleMaps ?? null) : null;
    return {
      occ: first.occ,
      dateKey: todayKey,
      timeLabel,
      countdownLabel,
      mapUrl,
    };
  }, [visibleEventsByDate, nowTick]);

  const handleToggleCalendarVisibility = async (cal: Calendar) => {
    const nowIso = new Date().toISOString();
    const member = userId
      ? members.find(
          (m) => m.calendar_id === cal.id && m.user_id === userId && m.deleted_at === null
        )
      : undefined;

    if (member) {
      const updatedMember: CalendarMember = {
        ...member,
        is_visible: !member.is_visible,
        updated_at: nowIso,
      };
      setMembers((prev) => mergeDeltaRecords(prev, [updatedMember]));
      const saved = await updateCalendarMemberDisplay(updatedMember).catch((err) => {
        console.error(err);
        return null;
      });
      if (saved) setMembers((prev) => mergeDeltaRecords(prev, [saved]));
      return;
    }

    const updatedCal: Calendar = {
      ...cal,
      is_visible: !cal.is_visible,
      updated_at: nowIso,
    };
    setCalendars((prev) => mergeDeltaRecords(prev, [updatedCal]));
    if (userId) {
      const saved = await upsertCalendar(updatedCal).catch((err) => {
        console.error(err);
        return null;
      });
      if (saved) setCalendars((prev) => mergeDeltaRecords(prev, [saved]));
    }
  };

  const handleSaveCalendar = async (calendar: Calendar, isNew: boolean) => {
    setCalendars((prev) => mergeDeltaRecords(prev, [calendar]));
    if (userId) {
      try {
        const saved = await upsertCalendar(calendar);
        setCalendars((prev) => mergeDeltaRecords(prev, [saved]));
        if (isNew) {
          const refreshedMembers = await fetchCalendarMembersDelta();
          setMembers((prev) => mergeDeltaRecords(prev, refreshedMembers));
        }
      } catch (err) {
        console.error('Failed to save calendar:', err);
      }
    }
  };

  const handleDeleteCalendar = async (calendar: Calendar) => {
    const activeCals = activeRecords(calendars);
    const memberRole = userId
      ? members.find(
          (m) => m.calendar_id === calendar.id && m.user_id === userId && m.deleted_at === null
        )?.role ?? (calendar.user_id === userId ? 'owner' : 'viewer')
      : 'owner';
    const check = canDeleteCalendar({
      calendar,
      activeCalendars: activeCals,
      userId,
      role: memberRole,
    });
    if (!check.allowed) {
      throw new Error(check.reason ?? '이 캘린더는 삭제할 수 없습니다.');
    }

    const nowIso = new Date().toISOString();
    const deleted: Calendar = {
      ...calendar,
      deleted_at: nowIso,
      updated_at: nowIso,
    };
    setCalendars((prev) => mergeDeltaRecords(prev, [deleted]));
    if (shareTargetCalendar?.id === calendar.id) {
      setShareTargetCalendar(null);
    }

    if (userId) {
      try {
        const saved = await softDeleteCalendar(calendar);
        setCalendars((prev) => mergeDeltaRecords(prev, [saved]));
      } catch (err) {
        console.error('Failed to delete calendar:', err);
        setCalendars((prev) => prev.map((c) => (c.id === calendar.id ? calendar : c)));
        throw err;
      }
    }
  };

  const handleSelectDayHighlight = async (dateKey: string, bgColor: string) => {
    const existing = highlightByDate.get(dateKey);
    const targetCalId = existing?.calendar_id ?? primaryWritableCalendar?.id;
    if (!targetCalId) return;

    const nowIso = new Date().toISOString();
    const nextHighlight: CalendarDayHighlight = {
      id: existing?.id ?? crypto.randomUUID(),
      calendar_id: targetCalId,
      date_key: dateKey,
      bg_color: bgColor,
      updated_by: userId ?? 'local',
      created_at: existing?.created_at ?? nowIso,
      updated_at: nowIso,
      deleted_at: null,
    };

    setDayHighlights((prev) => mergeDayHighlights(prev, [nextHighlight]));
    setHighlightPicker(null);

    if (userId) {
      try {
        const saved = await upsertDayHighlight(nextHighlight);
        setDayHighlights((prev) => mergeDayHighlights(prev, [saved]));
      } catch (err) {
        console.error('Failed to save day highlight:', err);
      }
    }
  };

  const handleClearDayHighlight = async (dateKey: string) => {
    const existing = highlightByDate.get(dateKey);
    setHighlightPicker(null);
    if (!existing) return;

    const nowIso = new Date().toISOString();
    const deletedHighlight: CalendarDayHighlight = {
      ...existing,
      updated_by: userId ?? existing.updated_by,
      updated_at: nowIso,
      deleted_at: nowIso,
    };

    setDayHighlights((prev) => mergeDayHighlights(prev, [deletedHighlight]));
    if (userId) {
      try {
        const saved = await upsertDayHighlight(deletedHighlight);
        setDayHighlights((prev) => mergeDayHighlights(prev, [saved]));
      } catch (err) {
        console.error('Failed to clear day highlight:', err);
      }
    }
  };

  const handleJoinedCalendar = async (calendarId: string) => {
    if (!userId) return;
    try {
      const [cals, mbs, evs, hls, atts, pending] = await Promise.all([
        fetchCalendarsDelta(userId),
        fetchCalendarMembersDelta(),
        fetchEventsForCalendar(calendarId),
        fetchDayHighlightsDelta(),
        fetchAttachmentsDelta(),
        listMyPendingInvitations().catch(() => []),
      ]);
      setCalendars((prev) => mergeDeltaRecords(prev, cals));
      setMembers((prev) => mergeDeltaRecords(prev, mbs));
      setEvents((prev) => mergeDeltaRecords(prev, evs));
      setDayHighlights((prev) => mergeDayHighlights(prev, hls));
      setAttachments((prev) => mergeDeltaRecords(prev, atts));
      setPendingInvitations(pending);
      setInitialInviteToken('');
    } catch (err) {
      console.error('Failed to refresh joined calendar:', err);
    }
  };

  return (
    <div
      className="widget-shell"
      data-theme={preferences.theme_mode}
      style={{ '--widget-opacity': opacity } as React.CSSProperties}
      onClick={() => {
        setHighlightPicker(null);
        setShowSettings(false);
        setShowYmPicker(false);
      }}
    >
      <header className="widget-toolbar" data-tauri-drag-region>
        <div className="month-nav">
          <button type="button" onClick={handlePrevMonth} aria-label="이전 달">
            <IconChevronLeft size={15} />
          </button>
          <div className="ym-picker-anchor" onClick={(e) => e.stopPropagation()}>
            <button
              type="button"
              className="month-title month-title-btn"
              onClick={() => setShowYmPicker((v) => !v)}
              title="연/월 빠른 이동"
            >
              {viewYear}년 {viewMonth}월 ▾
            </button>
            {showYmPicker && (
              <YearMonthPickerPopover
                viewYear={viewYear}
                viewMonth={viewMonth}
                onSelect={(y, m) => {
                  setViewYear(y);
                  setViewMonth(m);
                  setSelectedDateKey(`${y}-${String(m).padStart(2, '0')}-01`);
                }}
                onClose={() => setShowYmPicker(false)}
              />
            )}
          </div>
          <button type="button" onClick={handleNextMonth} aria-label="다음 달">
            <IconChevronRight size={15} />
          </button>
          <button
            type="button"
            className="today-btn"
            onClick={() => {
              const d = new Date();
              setViewYear(d.getFullYear());
              setViewMonth(d.getMonth() + 1);
              setSelectedDateKey(toLocalDateKey(d));
            }}
          >
            오늘
          </button>
          <div className="view-mode-toggle">
            <button
              type="button"
              className={calendarViewMode === 'month' ? 'active' : ''}
              onClick={() => setCalendarViewMode('month')}
            >
              월간
            </button>
            <button
              type="button"
              className={calendarViewMode === 'week' ? 'active' : ''}
              onClick={() => setCalendarViewMode('week')}
            >
              주간
            </button>
          </div>
          <button
            type="button"
            onClick={() => setShowSearchModal(true)}
            title="일정 검색"
          >
            검색
          </button>
          <IcsToolbarButtons events={events} onImportParsedEvents={handleImportIcsEvents} />
          <button
            type="button"
            className="primary-btn"
            onClick={() =>
              setDetailModal({
                mode: 'create',
                initialDateKey: selectedDateKey,
              })
            }
          >
            <IconPlus size={14} />
            <span>일정</span>
          </button>
        </div>

        <div className="widget-controls">
          <label className="opacity-control" title="투명도 조절">
            <span>투명도</span>
            <input
              type="range"
              min={0}
              max={1}
              step={0.05}
              value={opacity}
              onChange={(e) => void handleUpdatePreferences({ opacity: Number(e.target.value) })}
            />
            <span className="opacity-value">{Math.round(opacity * 100)}%</span>
          </label>
          <button
            type="button"
            className={pinned ? 'active' : ''}
            onClick={() => setPinned((p) => !p)}
            title="바탕화면 고정"
          >
            <IconPin size={14} />
            <span>{pinned ? '고정됨' : '고정'}</span>
          </button>
          <button
            type="button"
            className={showBabyCareModal ? 'active' : ''}
            onClick={() => {
              setBabyModalInitialDate(null);
              setShowBabyCareModal(true);
            }}
            title="아기 육아 일지 (수유·음식·수면·예방접종)"
          >
            <IconBaby size={14} />
            <span>육아</span>
          </button>
          <button
            type="button"
            className={locked ? 'active' : ''}
            onClick={() => setLocked((l) => !l)}
            title="잠금 (클릭 투과 — 해제: 트레이 아이콘 좌클릭 또는 우클릭 메뉴)"
          >
            {locked ? <IconLock size={14} /> : <IconUnlock size={14} />}
            <span>{locked ? '잠김' : '잠금'}</span>
          </button>
          <div className="settings-anchor" onClick={(e) => e.stopPropagation()}>
            <button
              type="button"
              className={showSettings ? 'active' : ''}
              onClick={() => setShowSettings((s) => !s)}
              title="표시 및 알림 설정"
              aria-label="설정"
            >
              <IconSettings size={15} />
            </button>
            {showSettings && (
              <SettingsPopover
                preferences={preferences}
                autostartEnabled={autostartEnabled}
                appVersion={appVersion}
                updateStatusText={updateStatusText}
                isCheckingUpdate={isCheckingUpdate}
                notificationPermission={permission}
                onUpdatePreferences={handleUpdatePreferences}
                onToggleAutostart={handleToggleAutostart}
                onCheckForUpdate={() => runUpdateCheck(false)}
                onRequestNotificationPermission={requestPermission}
                onSendTestNotification={sendTestNotification}
                onClose={() => setShowSettings(false)}
              />
            )}
          </div>
          {userId ? (
            <button
              type="button"
              onClick={() => void handleSignOut()}
              title={loggedInEmail ? `${loggedInEmail} (로그아웃)` : '로그아웃'}
            >
              <IconLogOut size={14} />
              <span>로그아웃</span>
            </button>
          ) : (
            <button type="button" onClick={() => setShowAuthModal(true)}>
              <IconLogIn size={14} />
              <span>로그인</span>
            </button>
          )}
        </div>
      </header>

      <CalendarBar
        calendars={calendars}
        members={members}
        userId={userId}
        pendingInviteCount={pendingInvitations.length}
        isCalendarVisible={(cal) => checkCalendarVisible(cal, members, userId)}
        onToggleVisibility={handleToggleCalendarVisibility}
        onSaveCalendar={handleSaveCalendar}
        onDeleteCalendar={handleDeleteCalendar}
        onOpenShareModal={(cal) => setShareTargetCalendar(cal)}
        onOpenJoinModal={() => setShowJoinModal(true)}
      />

      <form className="quick-add-bar" onSubmit={(e) => void handleQuickAddSubmit(e)}>
        <input
          ref={quickInputRef}
          type="text"
          value={quickInput}
          onChange={(e) => setQuickInput(e.target.value)}
          placeholder="빠른 일정 입력 (예: 내일 오후 2시 반 반포자이 고객미팅 · 단축키 N)"
        />
        {quickParsedPreview && (
          <span className="quick-add-preview tabular-num">
            {quickParsedPreview.dateKey}
            {quickParsedPreview.isAllDay
              ? ' · 종일'
              : ` · ${quickParsedPreview.startTime}~${quickParsedPreview.endTime}`}
          </span>
        )}
        <button type="submit" className="primary-btn" disabled={!quickInput.trim()}>
          빠른 등록
        </button>
      </form>

      {nextUpcomingEvent && (
        <div className="next-event-bar">
          <div className="next-event-info tabular-num">
            <span className="cal-badge">다음 일정</span>
            <strong>{nextUpcomingEvent.timeLabel}</strong>
            <span className="next-event-title">{nextUpcomingEvent.occ.event.title}</span>
            <span className="field-hint">({nextUpcomingEvent.countdownLabel})</span>
          </div>
          <div className="next-event-actions">
            {nextUpcomingEvent.mapUrl && (
              <button
                type="button"
                className="map-open-link"
                onClick={() => void openExternalUrl(nextUpcomingEvent.mapUrl!)}
              >
                지도
              </button>
            )}
            <button
              type="button"
              className="chip-btn"
              onClick={() =>
                setDetailModal({
                  mode: 'edit',
                  initialDateKey: nextUpcomingEvent.dateKey,
                  initialEvent: nextUpcomingEvent.occ.event,
                  occurrenceStart: nextUpcomingEvent.occ.occurrenceStart,
                  isRecurringInstance: nextUpcomingEvent.occ.isRecurringInstance,
                })
              }
            >
              상세
            </button>
          </div>
        </div>
      )}

      {locked && (
        <div className="lock-notice-banner">
          클릭 투과 잠금 중 · 작업표시줄 트레이 아이콘을 클릭하거나 우클릭 → &apos;클릭 투과 잠금 해제&apos;로 해제하세요.
        </div>
      )}

      {updateBanner && (
        <div className={`update-banner ${updateBanner.isError ? 'error' : ''}`}>
          <span>{updateBanner.message}</span>
          {updateBanner.isError && (
            <div className="update-banner-actions">
              {updateBanner.retryTarget && (
                <button
                  type="button"
                  onClick={() => void applyPendingUpdate(updateBanner.retryTarget!)}
                >
                  다시 시도
                </button>
              )}
              <button type="button" onClick={() => setUpdateBanner(null)}>
                닫기
              </button>
            </div>
          )}
        </div>
      )}

      <DDayBanner
        events={events}
        todayKey={toLocalDateKey(new Date())}
        onJumpToDate={jumpToDateKey}
      />

      <SelectedDateBabyCard
        dateKey={selectedDateKey}
        babyLogs={babyLogs}
        onOpenBabyCare={(dk) => {
          setBabyModalInitialDate(dk);
          setShowBabyCareModal(true);
        }}
      />

      {calendarViewMode === 'week' ? (
        <WeekTimelineView
          anchorDateKey={selectedDateKey}
          firstDayOfWeek={preferences.first_day_of_week}
          occurrencesByDate={visibleEventsByDate}
          calendars={calendars}
          members={members}
          userId={userId}
          onSelectDate={(dk) => setSelectedDateKey(dk)}
          onSelectOccurrence={(occ, dk) =>
            setDetailModal({
              mode: 'edit',
              initialDateKey: dk,
              initialEvent: occ.event,
              occurrenceStart: occ.occurrenceStart,
              isRecurringInstance: occ.isRecurringInstance,
            })
          }
        />
      ) : (
      <>
      <div className="weekday-header">
        {orderedWeekdays.map((item) => (
          <div
            key={item.dow}
            className={`weekday-cell ${item.dow === 0 ? 'sun' : item.dow === 6 ? 'sat' : ''}`}
          >
            {item.label}
          </div>
        ))}
      </div>

      <main className="calendar-grid">
        {gridCells.map((cell) => {
          const dayOccurrences = visibleEventsByDate.get(cell.dateKey) ?? [];
          const isEditing = editingDateKey === cell.dateKey;
          const highlight = highlightByDate.get(cell.dateKey);
          const holiday = preferences.show_holidays ? getKoreanHoliday(cell.dateKey) : null;
          const lunar = preferences.show_lunar ? getLunarDate(cell.dateKey) : null;
          const babySummary = summarizeBabyLogsForDate(babyLogs, cell.dateKey);
          const hasBabyBadge =
            babySummary.feedCount > 0 ||
            babySummary.foodItems.length > 0 ||
            babySummary.totalSleepMinutes > 0 ||
            babySummary.peeCount + babySummary.poopCount > 0;
          const isRedDay = cell.dayOfWeek === 0 || Boolean(holiday);
          const isBlueDay = !isRedDay && cell.dayOfWeek === 6;

          return (
            <div
              key={cell.dateKey}
              className={[
                'day-cell',
                cell.isCurrentMonth ? '' : 'other-month',
                cell.isToday ? 'today' : '',
                selectedDateKey === cell.dateKey ? 'selected-day' : '',
                highlight ? 'has-highlight' : '',
              ].join(' ')}
              style={
                highlight
                  ? ({ '--cell-highlight-bg': highlight.bg_color } as React.CSSProperties)
                  : undefined
              }
              onClick={() => setSelectedDateKey(cell.dateKey)}
              onDoubleClick={() => {
                setEditingDateKey(cell.dateKey);
                setMemoDraft('');
                setHighlightPicker(null);
              }}
            >
              <div className="day-cell-header">
                <div className="day-meta">
                  <span
                    className={`day-number ${cell.isToday ? 'today-badge' : isRedDay ? 'sun' : isBlueDay ? 'sat' : ''}`}
                  >
                    {cell.day}
                  </span>
                  {holiday && (
                    <span className="holiday-label" title={holiday.name}>
                      {holiday.name}
                    </span>
                  )}
                  {lunar && <span className="lunar-label">{lunar.label}</span>}
                  {hasBabyBadge && (
                    <span className="baby-cell-badge" title={`수유 ${babySummary.totalFeedMl}ml`}>
                      🍼
                      {babySummary.latestTemp?.temperature != null ? '🌡️' : ''}
                    </span>
                  )}
                </div>
                <div className="day-hover-actions" onClick={(e) => e.stopPropagation()}>
                  <button
                    type="button"
                    className="cell-action-btn"
                    title="상세 일정 추가"
                    aria-label={`${cell.dateKey} 상세 일정 추가`}
                    onClick={() =>
                      setDetailModal({
                        mode: 'create',
                        initialDateKey: cell.dateKey,
                      })
                    }
                  >
                    <IconPlus size={11} />
                  </button>
                  <button
                    type="button"
                    className="cell-action-btn"
                    title="날짜 배경색"
                    aria-label={`${cell.dateKey} 배경색 설정`}
                    onClick={(e) => {
                      if (highlightPicker?.dateKey === cell.dateKey) {
                        setHighlightPicker(null);
                        return;
                      }
                      const rect = e.currentTarget.getBoundingClientRect();
                      const popoverW = 240;
                      const popoverH = 168;
                      const left = Math.max(
                        12,
                        Math.min(rect.right - popoverW, window.innerWidth - popoverW - 12)
                      );
                      const top =
                        rect.bottom + 8 + popoverH <= window.innerHeight - 12
                          ? rect.bottom + 8
                          : Math.max(12, rect.top - popoverH - 8);
                      setHighlightPicker({ dateKey: cell.dateKey, top, left });
                    }}
                  >
                    <IconPalette size={11} />
                  </button>
                </div>
              </div>

              <div className="day-events">
                {dayOccurrences.map((occ) => {
                  const color = resolveEventColor(
                    occ.event,
                    calendars,
                    '#4F8EF7',
                    members,
                    userId ?? 'local'
                  );
                  const timePrefix = formatOccurrenceTimePrefix(occ);
                  const hasLocation = Boolean(
                    occ.event.location ||
                      occ.event.location_address ||
                      occ.event.location_url ||
                      (occ.event.location_lat !== null && occ.event.location_lng !== null)
                  );

                  return (
                    <div
                      key={`${occ.event.id}-${occ.occurrenceStart}`}
                      className={`event-pill ${occ.event.is_completed ? 'done' : ''}`}
                      style={{ borderLeftColor: color }}
                    >
                      <button
                        type="button"
                        className="event-check-btn"
                        onClick={() => void handleToggleComplete(occ.event)}
                        title="완료 토글"
                        aria-label="완료 토글"
                      >
                        {occ.event.is_completed ? <IconCheck size={11} /> : <IconCircle size={11} />}
                      </button>
                      <button
                        type="button"
                        className="event-title-btn"
                        onClick={() =>
                          setDetailModal({
                            mode: 'edit',
                            initialDateKey: cell.dateKey,
                            initialEvent: occ.event,
                            occurrenceStart: occ.occurrenceStart,
                            isRecurringInstance: occ.isRecurringInstance,
                          })
                        }
                        title="클릭하여 상세 편집"
                      >
                        {timePrefix && <span className="event-time">{timePrefix}</span>}
                        <span className="event-title-text">{occ.event.title}</span>
                      </button>
                      <span className="event-badges">
                        {occ.event.rrule && (
                          <span title="반복">
                            <IconRepeat size={10} />
                          </span>
                        )}
                        {occ.event.reminder_minutes.length > 0 && (
                          <span title="알림">
                            <IconBell size={10} />
                          </span>
                        )}
                        {hasLocation && (
                          <span title="위치">
                            <IconMapPin size={10} />
                          </span>
                        )}
                        {activeAttachmentEventIds.has(occ.event.id) && (
                          <span title="첨부파일">
                            <IconPaperclip size={10} />
                          </span>
                        )}
                      </span>
                      <button
                        type="button"
                        className="event-del-btn"
                        onClick={() => {
                          if (occ.event.rrule || occ.event.recurrence_id) {
                            setDetailModal({
                              mode: 'edit',
                              initialDateKey: cell.dateKey,
                              initialEvent: occ.event,
                              occurrenceStart: occ.occurrenceStart,
                              isRecurringInstance: occ.isRecurringInstance,
                            });
                          } else {
                            void handleSoftDelete(occ.event);
                          }
                        }}
                        aria-label="삭제"
                      >
                        <IconX size={11} />
                      </button>
                    </div>
                  );
                })}
              </div>

              {isEditing && (
                <div className="quick-memo-popover" onClick={(e) => e.stopPropagation()}>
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
                    <div className="quick-memo-btns">
                      <button
                        type="button"
                        onClick={() => {
                          const draft = memoDraft;
                          const dateKey = cell.dateKey;
                          setEditingDateKey(null);
                          setMemoDraft('');
                          setDetailModal({
                            mode: 'create',
                            initialDateKey: dateKey,
                            initialTitle: draft,
                          });
                        }}
                      >
                        상세...
                      </button>
                      <button type="button" onClick={() => void handleSaveQuickMemo()}>
                        저장
                      </button>
                    </div>
                  </div>
                </div>
              )}
            </div>
          );
        })}
      </main>
      </>
      )}

      {highlightPicker && (
        <DayHighlightPopover
          dateKey={highlightPicker.dateKey}
          currentColor={highlightByDate.get(highlightPicker.dateKey)?.bg_color ?? null}
          position={{ top: highlightPicker.top, left: highlightPicker.left }}
          onSelectColor={(c) => void handleSelectDayHighlight(highlightPicker.dateKey, c)}
          onClearColor={() => void handleClearDayHighlight(highlightPicker.dateKey)}
          onClose={() => setHighlightPicker(null)}
        />
      )}

      {detailModal && (
        <EventDetailModal
          mode={detailModal.mode}
          initialDateKey={detailModal.initialDateKey}
          initialTitle={detailModal.initialTitle}
          initialEvent={detailModal.initialEvent}
          occurrenceStart={detailModal.occurrenceStart}
          isRecurringInstance={detailModal.isRecurringInstance}
          calendars={calendars}
          members={members}
          attachments={attachments}
          photoRetentionDays={preferences.photo_retention_days}
          userId={userId}
          resolvePhotoUrl={resolvePhotoUrl}
          onAddPhotoAttachment={handleAddPhotoAttachment}
          onAddLinkAttachment={handleAddLinkAttachment}
          onDeleteAttachment={handleDeleteAttachment}
          onSave={handleSaveDetailEvent}
          onDelete={handleDeleteDetailEvent}
          onShiftEvent={handleShiftEvent}
          onDuplicateEvent={handleDuplicateEvent}
          onClose={() => setDetailModal(null)}
        />
      )}

      {showSearchModal && (
        <EventSearchModal
          events={events}
          calendars={calendars}
          onSelectMatch={(ev, dk) => {
            jumpToDateKey(dk);
            setDetailModal({
              mode: 'edit',
              initialDateKey: dk,
              initialEvent: ev,
            });
          }}
          onClose={() => setShowSearchModal(false)}
        />
      )}

      {shareTargetCalendar && (
        <ShareCalendarModal
          calendar={shareTargetCalendar}
          members={members}
          userId={userId}
          onMemberUpdated={(updated) => setMembers((prev) => mergeDeltaRecords(prev, [updated]))}
          onOpenAuthModal={() => setShowAuthModal(true)}
          onClose={() => setShareTargetCalendar(null)}
        />
      )}

      {showBabyCareModal && (
        <BabyCareModal
          profiles={babyProfiles}
          logs={babyLogs}
          userId={userId}
          initialDateKey={babyModalInitialDate}
          reminderSettings={babyReminderSettings}
          onUpdateReminderSettings={updateBabyReminderSettings}
          authorName={
            loggedInEmail
              ? loggedInEmail.split('@')[0]
              : authEmail
                ? authEmail.split('@')[0]
                : '부모'
          }
          onSaveProfile={async (profile) => {
            setBabyProfiles((prev) => mergeDeltaRecords(prev, [profile]));
            await upsertBabyProfile(profile).catch(console.error);
          }}
          onRegisterMilestones={async (babyName, birthDate) => {
            const targetCal = activeRecords(calendars)[0];
            if (!targetCal) return 0;
            const items = buildBabyMilestonesAndVaccines(babyName, birthDate);
            const existingKeys = new Set(
              activeRecords(events).map((ev) => `${ev.title}::${ev.start_at.slice(0, 10)}`)
            );
            let added = 0;
            const nowIso = new Date().toISOString();
            for (const item of items) {
              if (existingKeys.has(`${item.title}::${item.dateKey}`)) continue;
              const created = buildCalendarEvent({
                id: crypto.randomUUID(),
                calendarId: targetCal.id,
                userId: userId ?? 'local',
                title: item.title,
                startAt: `${item.dateKey}T00:00:00.000Z`,
                endAt: `${item.dateKey}T23:59:59.999Z`,
                isAllDay: true,
                timezone: 'UTC',
                description: item.description,
                colorOverride: item.color,
                reminderMinutes: [0, 1440],
                rrule: item.rrule,
                nowIso,
              });
              setEvents((prev) => mergeDeltaRecords(prev, [created]));
              await upsertEvent(created).catch(console.error);
              added += 1;
            }
            return added;
          }}
          onSaveLog={async (log) => {
            setBabyLogs((prev) => mergeDeltaRecords(prev, [log]));
            await upsertBabyLog(log).catch(console.error);
          }}
          onClose={() => setShowBabyCareModal(false)}
        />
      )}

      {showJoinModal && (
        <JoinCalendarModal
          userId={userId}
          pendingInvitations={pendingInvitations}
          initialTokenInput={initialInviteToken}
          onJoinedCalendar={handleJoinedCalendar}
          onOpenAuthModal={() => setShowAuthModal(true)}
          onClose={() => setShowJoinModal(false)}
        />
      )}

      <ReminderToastStack
        toasts={activeToasts}
        onSnooze={snoozeToast}
        onInspect={(toast) => {
          dismissToast(toast.key);
          setDetailModal({
            mode: 'edit',
            initialDateKey: toLocalDateKey(new Date(toast.occurrenceStart)),
            initialEvent: toast.event,
            occurrenceStart: toast.occurrenceStart,
            isRecurringInstance: Boolean(toast.event.rrule),
          });
        }}
        onDismiss={dismissToast}
      />

      {showAuthModal && (
        <div className="modal-backdrop">
          <div className="auth-modal" onClick={(e) => e.stopPropagation()}>
            <h3>Supabase 계정 동기화</h3>
            <p className="field-hint">한 번 로그인하면 PC를 껐다 켜도 자동 로그인됩니다.</p>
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
