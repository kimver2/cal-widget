import { useCallback, useEffect, useRef, useState } from 'react';
import {
  computeUpcomingReminders,
  type CalendarEvent,
  type UpcomingReminder,
} from '@cal-widget/shared';

const FIRED_REMINDERS_KEY = 'calwidget.firedReminders.v1';
const MAX_FIRED_CACHE = 200;

export interface ActiveReminderToast extends UpcomingReminder {
  key: string;
}

function getNotificationPermission(): NotificationPermission | 'unsupported' {
  if (typeof window === 'undefined' || !('Notification' in window)) {
    return 'unsupported';
  }
  return Notification.permission;
}

function loadFiredKeys(): string[] {
  try {
    const raw = sessionStorage.getItem(FIRED_REMINDERS_KEY);
    return raw ? (JSON.parse(raw) as string[]) : [];
  } catch {
    return [];
  }
}

function saveFiredKeys(keys: string[]) {
  try {
    sessionStorage.setItem(FIRED_REMINDERS_KEY, JSON.stringify(keys.slice(-MAX_FIRED_CACHE)));
  } catch {
    // sessionStorage 접근 불가 환경 무시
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
      new Date(now - 60_000),
      new Date(now + 5_000)
    );
    if (upcoming.length === 0) return;

    const fired = loadFiredKeys();
    const firedSet = new Set(fired);
    let updated = false;

    for (const item of upcoming) {
      const key = `${item.event.id}::${item.occurrenceStart}::${item.reminderMinutes}`;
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
    const timer = window.setInterval(evaluateReminders, 20_000);
    return () => window.clearInterval(timer);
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

  return {
    permission,
    activeToasts,
    requestPermission,
    dismissToast,
    snoozeToast,
  };
}
