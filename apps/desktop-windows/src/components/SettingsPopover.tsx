import React from 'react';
import type { CalendarEvent, ParsedIcsEvent, ThemeMode, UserPreferences } from '@cal-widget/shared';
import { IcsToolbarButtons } from './CalendarExtras.tsx';

interface SettingsPopoverProps {
  preferences: UserPreferences;
  autostartEnabled: boolean;
  appVersion: string;
  updateStatusText: string | null;
  isCheckingUpdate: boolean;
  notificationPermission: NotificationPermission | 'unsupported';
  events?: readonly CalendarEvent[];
  onImportIcsEvents?: (parsed: ParsedIcsEvent[]) => Promise<number>;
  onUpdatePreferences: (patch: Partial<UserPreferences>) => Promise<void> | void;
  onToggleAutostart: (enabled: boolean) => Promise<void> | void;
  onCheckForUpdate: () => Promise<void> | void;
  onRequestNotificationPermission: () => Promise<unknown> | void;
  onSendTestNotification?: () => void;
  onClose: () => void;
}

const THEME_OPTIONS: Array<{ value: ThemeMode; label: string }> = [
  { value: 'transparent', label: '투명' },
  { value: 'dark', label: '다크' },
  { value: 'light', label: '라이트' },
];

export function SettingsPopover({
  preferences,
  autostartEnabled,
  appVersion,
  updateStatusText,
  isCheckingUpdate,
  notificationPermission,
  events,
  onImportIcsEvents,
  onUpdatePreferences,
  onToggleAutostart,
  onCheckForUpdate,
  onRequestNotificationPermission,
  onSendTestNotification,
  onClose,
}: SettingsPopoverProps) {
  return (
    <div className="settings-popover" onClick={(e) => e.stopPropagation()}>
      <div className="highlight-header">
        <span>표시 및 알림 설정</span>
        <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
          ✕
        </button>
      </div>

      <div className="settings-group">
        <span className="field-label">테마 모드</span>
        <div className="chip-row">
          {THEME_OPTIONS.map((opt) => (
            <button
              key={opt.value}
              type="button"
              className={`chip-btn ${preferences.theme_mode === opt.value ? 'active' : ''}`}
              onClick={() => void onUpdatePreferences({ theme_mode: opt.value })}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>

      <div className="settings-group">
        <span className="field-label">주 시작 요일</span>
        <div className="chip-row">
          <button
            type="button"
            className={`chip-btn ${preferences.first_day_of_week === 0 ? 'active' : ''}`}
            onClick={() => void onUpdatePreferences({ first_day_of_week: 0 })}
          >
            일요일
          </button>
          <button
            type="button"
            className={`chip-btn ${preferences.first_day_of_week === 1 ? 'active' : ''}`}
            onClick={() => void onUpdatePreferences({ first_day_of_week: 1 })}
          >
            월요일
          </button>
        </div>
      </div>

      <div className="settings-group">
        <label className="checkbox-inline">
          <input
            type="checkbox"
            checked={preferences.show_holidays}
            onChange={(e) => void onUpdatePreferences({ show_holidays: e.target.checked })}
          />
          한국 공휴일 표시
        </label>
        <label className="checkbox-inline">
          <input
            type="checkbox"
            checked={preferences.show_lunar}
            onChange={(e) => void onUpdatePreferences({ show_lunar: e.target.checked })}
          />
          음력 날짜 표시
        </label>
      </div>

      <div className="settings-group">
        <span className="field-label">사진 첨부 보관 기간</span>
        <div className="chip-row">
          {(
            [
              { days: 30, label: '30일' },
              { days: 90, label: '90일' },
              { days: 180, label: '180일' },
              { days: 365, label: '365일' },
              { days: 0, label: '영구' },
            ] as const
          ).map((opt) => (
            <button
              key={opt.days}
              type="button"
              className={`chip-btn ${preferences.photo_retention_days === opt.days ? 'active' : ''}`}
              onClick={() => void onUpdatePreferences({ photo_retention_days: opt.days })}
            >
              {opt.label}
            </button>
          ))}
        </div>
      </div>

      <div className="settings-group">
        <span className="field-label">시작 프로그램</span>
        <label className="checkbox-inline">
          <input
            type="checkbox"
            checked={autostartEnabled}
            onChange={(e) => void onToggleAutostart(e.target.checked)}
          />
          Windows 시작 시 자동 실행
        </label>
        <span className="field-hint">PC를 켤 때 CalWidget이 바탕화면에 자동으로 실행됩니다.</span>
      </div>

      <div className="settings-group">
        <span className="field-label">데스크톱 알림</span>
        <div className="notification-status-row">
          <span className="field-hint">
            {notificationPermission === 'granted' && 'Windows 시스템 알림 활성'}
            {notificationPermission === 'denied' && '브라우저/시스템 설정에서 차단됨'}
            {notificationPermission === 'default' && '권한 미요청'}
            {notificationPermission === 'unsupported' && '인앱 토스트만 지원'}
          </span>
          <div className="chip-row">
            {notificationPermission === 'default' && (
              <button type="button" onClick={() => void onRequestNotificationPermission()}>
                권한 요청
              </button>
            )}
            {onSendTestNotification && (
              <button type="button" onClick={onSendTestNotification}>
                테스트 알림
              </button>
            )}
          </div>
        </div>
      </div>
      <div className="settings-group">
        <span className="field-label">앱 버전 및 업데이트</span>
        <div className="notification-status-row">
          <span className="field-hint">현재 버전: v{appVersion}</span>
          <button
            type="button"
            disabled={isCheckingUpdate}
            onClick={() => void onCheckForUpdate()}
          >
            {isCheckingUpdate ? '확인 중...' : '업데이트 확인'}
          </button>
        </div>
        {updateStatusText && <span className="field-hint">{updateStatusText}</span>}
      </div>
      {events && onImportIcsEvents && (
        <div className="settings-group">
          <span className="field-label">캘린더 데이터 (ICS)</span>
          <IcsToolbarButtons events={events} onImportParsedEvents={onImportIcsEvents} />
        </div>
      )}
    </div>
  );
}
