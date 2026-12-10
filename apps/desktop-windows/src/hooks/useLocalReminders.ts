import { useCallback, useEffect, useRef, useState } from 'react';
import {
  computeUpcomingReminders,
  type CalendarEvent,
  type UpcomingReminder,
} from '@cal-widget/shared';
import { isDesktopTauriRuntime, sendSystemNotification } from '../lib/tauriBridge.ts';

const FIRED_REMINDERS_KEY = 'calwidget.firedReminders.v2';
const MAX_FIRED_CACHE = 300;
const REMINDER_LOOKBACK_MS = 5 * 60_000;
const REMINDER_LOOKAHEAD_MS = 10_000;
const REMINDER_POLL_INTERVAL_MS = 10_000;

export interface ActiveReminderToast extends UpcomingReminder {
  key: string;
}

function getNotificationPermission(): NotificationPermission | 'unsupported' {
  if (isDesktopTauriRuntime()) {
    return 'granted';
  }
  if (typeof window === 'undefined' || !('Notification' in window)) {
    return 'unsupported';
  }
  return Notification.permission;
}

function loadFiredKeys(): string[] {
  try {
    const raw = localStorage.getItem(FIRED_REMINDERS_KEY);
    return raw ? (JSON.parse(raw) as string[]) : [];
  } catch {
    return [];
  }
}

function saveFiredKeys(keys: string[]) {
  try {
    localStorage.setItem(FIRED_REMINDERS_KEY, JSON.stringify(keys.slice(-MAX_FIRED_CACHE)));
  } catch {
    // localStorage 접근 불가 환경 무시
  }
}

function formatReminderBody(reminder: UpcomingReminder): string {
  const timeLabel = reminder.event.is_all_day
    ? '종일 일정'
    : new Date(reminder.occurrenceStart).toLocaleTimeString('ko-KR', {
        hour: '2-digit',
        minute: '2-digit',
      });
  const lead = reminder.reminderMinutes === 0 ? '지금 시작' : `${reminder.reminderMinutes}분 전`;
  return reminder.event.location
    ? `${timeLabel} (${lead}) · ${reminder.event.location}`
    : `${timeLabel} (${lead})`;
}

export function useLocalReminders(params: {
  events: readonly CalendarEvent[];
  visibleCalendarIds: ReadonlySet<string>;
  enabled?: boolean;
}) {
  const { events, visibleCalendarIds, enabled = true } = params;
  const [permission, setPermission] = useState<NotificationPermission | 'unsupported'>(
    getNotificationPermission
  );
  const [activeToasts, setActiveToasts] = useState<ActiveReminderToast[]>([]);
  const snoozeTimersRef = useRef<Map<string, number>>(new Map());

  const fireToastAndNotification = useCallback((toast: ActiveReminderToast) => {
    setActiveToasts((prev) => (prev.some((t) => t.key === toast.key) ? prev : [...prev, toast]));

    if (isDesktopTauriRuntime()) {
      void sendSystemNotification(toast.event.title, formatReminderBody(toast));
      return;
    }

    if (typeof window !== 'undefined' && 'Notification' in window && Notification.permission === 'granted') {
      try {
        new Notification(toast.event.title, {
          body: formatReminderBody(toast),
          tag: toast.key,
        });
      } catch {
        // 일부 WebView/브라우저 환경에서 Notification 생성 예외 무시
      }
    }
  }, []);

  const evaluateReminders = useCallback(() => {
    if (!enabled) return;
    const now = Date.now();
    const visibleEvents = events.filter(
      (ev) => ev.deleted_at === null && visibleCalendarIds.has(ev.calendar_id)
    );
    if (visibleEvents.length === 0) return;

    const upcoming = computeUpcomingReminders(
      visibleEvents,
      new Date(now - REMINDER_LOOKBACK_MS),
      new Date(now + REMINDER_LOOKAHEAD_MS)
    );
    if (upcoming.length === 0) return;

    const fired = loadFiredKeys();
    const firedSet = new Set(fired);
    let updated = false;

    for (const item of upcoming) {
      const key = `${item.event.id}::${item.triggerAt}::${item.reminderMinutes}`;
      if (firedSet.has(key)) continue;

      firedSet.add(key);
      fired.push(key);
      updated = true;

      fireToastAndNotification({
        ...item,
        key,
      });
    }

    if (updated) {
      saveFiredKeys(fired);
    }
  }, [enabled, events, visibleCalendarIds, fireToastAndNotification]);

  useEffect(() => {
    evaluateReminders();
    if (!enabled) return;
    const timer = window.setInterval(evaluateReminders, REMINDER_POLL_INTERVAL_MS);
    const onFocusOrVisible = () => {
      if (document.visibilityState !== 'hidden') {
        evaluateReminders();
      }
    };
    window.addEventListener('focus', onFocusOrVisible);
    document.addEventListener('visibilitychange', onFocusOrVisible);
    return () => {
      window.clearInterval(timer);
      window.removeEventListener('focus', onFocusOrVisible);
      document.removeEventListener('visibilitychange', onFocusOrVisible);
    };
  }, [evaluateReminders, enabled]);

  useEffect(() => {
    const timers = snoozeTimersRef.current;
    return () => {
      for (const timerId of timers.values()) {
        window.clearTimeout(timerId);
      }
      timers.clear();
    };
  }, []);

  const requestPermission = useCallback(async () => {
    if (typeof window === 'undefined' || !('Notification' in window)) {
      setPermission('unsupported');
      return 'unsupported' as const;
    }
    try {
      const result = await Notification.requestPermission();
      setPermission(result);
      return result;
    } catch {
      return permission;
    }
  }, [permission]);

  const dismissToast = useCallback((key: string) => {
    setActiveToasts((prev) => prev.filter((t) => t.key !== key));
  }, []);

  const snoozeToast = useCallback(
    (toast: ActiveReminderToast, minutes = 5) => {
      dismissToast(toast.key);
      const existing = snoozeTimersRef.current.get(toast.key);
      if (existing !== undefined) {
        window.clearTimeout(existing);
      }
      const timerId = window.setTimeout(() => {
        snoozeTimersRef.current.delete(toast.key);
        fireToastAndNotification({
          ...toast,
          triggerAt: new Date().toISOString(),
        });
      }, minutes * 60_000);
      snoozeTimersRef.current.set(toast.key, timerId);
    },
    [dismissToast, fireToastAndNotification]
  );

  const sendTestNotification = useCallback(() => {
    const nowIso = new Date().toISOString();
    const sampleEvent: CalendarEvent = {
      id: `test-${Date.now()}`,
      calendar_id: 'local',
      user_id: 'local',
      title: 'CalWidget 알림 테스트',
      description: '',
      location: null,
      location_address: null,
      location_lat: null,
      location_lng: null,
      location_url: null,
      start_at: nowIso,
      end_at: nowIso,
      is_all_day: false,
      timezone: 'Asia/Seoul',
      color_override: null,
      is_completed: false,
      reminder_minutes: [0],
      is_lunar: false,
      rrule: null,
      exdates: [],
      recurrence_id: null,
      original_start_at: null,
      created_by: null,
      updated_by: null,
      version: 1,
      created_at: nowIso,
      updated_at: nowIso,
      deleted_at: null,
    };
    fireToastAndNotification({
      event: sampleEvent,
      occurrenceStart: nowIso,
      reminderMinutes: 0,
      triggerAt: nowIso,
      key: `test-toast-${Date.now()}`,
    });
  }, [fireToastAndNotification]);

  return {
    permission,
    activeToasts,
    requestPermission,
    dismissToast,
    snoozeToast,
    sendTestNotification,
  };
}
