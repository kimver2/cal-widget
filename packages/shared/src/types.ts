export type ThemeMode = 'light' | 'dark' | 'system' | 'transparent';

export type Platform = 'windows' | 'android';

export interface Calendar {
  id: string;
  user_id: string;
  name: string;
  color: string;
  is_default: boolean;
  is_visible: boolean;
  sort_order: number;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface CalendarEvent {
  id: string;
  calendar_id: string;
  user_id: string;
  title: string;
  description: string;
  location: string | null;
  start_at: string;
  end_at: string;
  is_all_day: boolean;
  timezone: string;
  color_override: string | null;
  is_completed: boolean;
  rrule: string | null;
  exdates: string[];
  recurrence_id: string | null;
  original_start_at: string | null;
  version: number;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface WidgetLayoutConfig {
  windows?: {
    x: number;
    y: number;
    width: number;
    height: number;
    locked: boolean;
    pinnedToDesktop: boolean;
  };
  android?: {
    defaultView: 'month' | 'agenda';
    showCompleted: boolean;
  };
}

export interface UserPreferences {
  user_id: string;
  theme_mode: ThemeMode;
  accent_color: string;
  opacity: number;
  first_day_of_week: 0 | 1 | 2 | 3 | 4 | 5 | 6;
  show_lunar: boolean;
  widget_layout: WidgetLayoutConfig;
  updated_at: string;
}

export interface DeviceToken {
  id: string;
  user_id: string;
  platform: Platform;
  fcm_token: string;
  device_name: string | null;
  last_seen_at: string;
  created_at: string;
}

export interface SyncDeltaPayload<T> {
  records: T[];
  syncedAt: string;
}

export interface EventOccurrence {
  event: CalendarEvent;
  occurrenceStart: string;
  occurrenceEnd: string;
  dateKey: string;
  isRecurringInstance: boolean;
}
