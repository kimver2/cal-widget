import React from 'react';
import type { ActiveReminderToast } from '../hooks/useLocalReminders.ts';

interface ReminderToastStackProps {
  toasts: readonly ActiveReminderToast[];
  onSnooze: (toast: ActiveReminderToast, minutes?: number) => void;
  onInspect: (toast: ActiveReminderToast) => void;
  onDismiss: (key: string) => void;
}

export function ReminderToastStack({
  toasts,
  onSnooze,
  onInspect,
  onDismiss,
}: ReminderToastStackProps) {
  if (toasts.length === 0) return null;

  return (
    <div className="reminder-toast-stack" role="status" aria-live="polite">
      {toasts.map((toast) => {
        const leadLabel =
          toast.reminderMinutes === 0 ? '정시 알림' : `${toast.reminderMinutes}분 전 알림`;
        const timeLabel = toast.event.is_all_day
          ? '종일 일정'
          : new Date(toast.occurrenceStart).toLocaleTimeString('ko-KR', {
              hour: '2-digit',
              minute: '2-digit',
            });

        return (
          <div key={toast.key} className="reminder-toast">
            <div className="reminder-toast-header">
              <strong>🔔 {toast.event.title}</strong>
              <button
                type="button"
                className="icon-btn"
                onClick={() => onDismiss(toast.key)}
                aria-label="알림 닫기"
              >
                ✕
              </button>
            </div>
            <div className="reminder-toast-meta">
              <span>{leadLabel}</span>
              <span>· {timeLabel}</span>
              {toast.event.location && <span>· 📍 {toast.event.location}</span>}
            </div>
            <div className="reminder-toast-actions">
              <button type="button" onClick={() => onSnooze(toast, 5)}>
                5분 뒤
              </button>
              <button type="button" onClick={() => onInspect(toast)}>
                상세 보기
              </button>
              <button type="button" onClick={() => onDismiss(toast.key)}>
                닫기
              </button>
            </div>
          </div>
        );
      })}
    </div>
  );
}
