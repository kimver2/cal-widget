import { useCallback, useEffect, useState } from 'react';
import { computeBabyNextPredictions, type BabyLog } from '@cal-widget/shared';
import { isDesktopTauriRuntime, sendSystemNotification } from '../lib/tauriBridge.ts';

const BABY_REMINDER_SETTINGS_KEY = 'calwidget.babyReminders.v1';
const BABY_FIRED_KEY = 'calwidget.babyRemindersFired.v1';
const POLL_INTERVAL_MS = 30_000;

export interface BabyReminderSettings {
  feedEnabled: boolean;
  feedIntervalMins: number;
  napEnabled: boolean;
  wakeWindowMins: number | null;
}

const DEFAULT_SETTINGS: BabyReminderSettings = {
  feedEnabled: true,
  feedIntervalMins: 240,
  napEnabled: true,
  wakeWindowMins: null,
};

function loadSettings(): BabyReminderSettings {
  try {
    const raw = localStorage.getItem(BABY_REMINDER_SETTINGS_KEY);
    if (!raw) return DEFAULT_SETTINGS;
    return { ...DEFAULT_SETTINGS, ...(JSON.parse(raw) as Partial<BabyReminderSettings>) };
  } catch {
    return DEFAULT_SETTINGS;
  }
}

function loadFiredKeys(): string[] {
  try {
    const raw = localStorage.getItem(BABY_FIRED_KEY);
    return raw ? (JSON.parse(raw) as string[]) : [];
  } catch {
    return [];
  }
}

function saveFiredKeys(keys: string[]) {
  try {
    localStorage.setItem(BABY_FIRED_KEY, JSON.stringify(keys.slice(-100)));
  } catch {
    // 무시
  }
}

function sendNotification(title: string, body: string, tag: string) {
  if (isDesktopTauriRuntime()) {
    void sendSystemNotification(title, body);
    return;
  }
  if (typeof window !== 'undefined' && 'Notification' in window && Notification.permission === 'granted') {
    try {
      new Notification(title, { body, tag });
    } catch {
      // 무시
    }
  }
}

export function useBabyReminders(params: {
  logs: readonly BabyLog[];
  birthDate: string | null | undefined;
  babyName?: string;
}) {
  const { logs, birthDate, babyName = '우리 아기' } = params;
  const [settings, setSettings] = useState<BabyReminderSettings>(loadSettings);

  const updateSettings = useCallback((patch: Partial<BabyReminderSettings>) => {
    setSettings((prev) => {
      const next = { ...prev, ...patch };
      try {
        localStorage.setItem(BABY_REMINDER_SETTINGS_KEY, JSON.stringify(next));
      } catch {
        // 무시
      }
      return next;
    });
  }, []);

  useEffect(() => {
    const evaluate = () => {
      const nowMs = Date.now();
      const pred = computeBabyNextPredictions(
        logs,
        birthDate,
        nowMs,
        settings.feedIntervalMins,
        settings.wakeWindowMins
      );
      const fired = loadFiredKeys();
      const firedSet = new Set(fired);
      let changed = false;

      if (settings.feedEnabled && pred.nextFeedAt) {
        const targetMs = Date.parse(pred.nextFeedAt);
        // 예정 시각 도달 후 30분 이내일 때 1회 알림
        if (nowMs >= targetMs && nowMs - targetMs <= 30 * 60_000) {
          const key = `feed::${pred.nextFeedAt}`;
          if (!firedSet.has(key)) {
            firedSet.add(key);
            fired.push(key);
            changed = true;
            sendNotification(
              `🍼 ${babyName} 수유 시간`,
              `설정된 수유 간격(${Math.round(pred.feedIntervalMins / 60 * 10) / 10}시간)이 되었습니다.`,
              key
            );
          }
        }
      }

      if (settings.napEnabled && !pred.isSleeping && pred.nextNapAt) {
        const targetMs = Date.parse(pred.nextNapAt);
        if (nowMs >= targetMs && nowMs - targetMs <= 30 * 60_000) {
          const key = `nap::${pred.nextNapAt}`;
          if (!firedSet.has(key)) {
            firedSet.add(key);
            fired.push(key);
            changed = true;
            sendNotification(
              `😴 ${babyName} 낮잠 예상 시간`,
              `깨어있는 시간(Wake Window)이 지나 잠투정이 올 수 있어요.`,
              key
            );
          }
        }
      }

      if (changed) saveFiredKeys(fired);
    };

    evaluate();
    const timer = window.setInterval(evaluate, POLL_INTERVAL_MS);
    return () => window.clearInterval(timer);
  }, [logs, birthDate, babyName, settings]);

  return { settings, updateSettings };
}
