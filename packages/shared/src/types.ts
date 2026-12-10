export type ThemeMode = 'light' | 'dark' | 'system' | 'transparent';

export type Platform = 'windows' | 'android';

export type CalendarKind = 'personal' | 'family' | 'shared';

export type CalendarRole = 'owner' | 'editor' | 'viewer';

export type AttachmentKind =
  | 'photo'
  | 'google_photos_link'
  | 'google_drive_link'
  | 'external_link';

export interface Profile {
  id: string;
  email: string | null;
  display_name: string;
  avatar_url: string | null;
  created_at: string;
  updated_at: string;
}

export interface Calendar {
  id: string;
  user_id: string;
  name: string;
  color: string;
  kind: CalendarKind;
  is_default: boolean;
  is_visible: boolean;
  sort_order: number;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface CalendarMember {
  id: string;
  calendar_id: string;
  user_id: string;
  role: CalendarRole;
  is_visible: boolean;
  color_override: string | null;
  sort_order: number;
  notify_on_change: boolean;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface CalendarInvitation {
  id: string;
  calendar_id: string;
  invited_by: string;
  invited_email: string | null;
  invite_token: string;
  role: Exclude<CalendarRole, 'owner'>;
  max_uses?: number;
  use_count?: number;
  expires_at: string;
  accepted_by: string | null;
  accepted_at: string | null;
  revoked_at: string | null;
  created_at: string;
}

export interface CalendarEvent {
  id: string;
  calendar_id: string;
  user_id: string;
  title: string;
  description: string;
  location: string | null;
  location_address: string | null;
  location_lat: number | null;
  location_lng: number | null;
  location_url: string | null;
  start_at: string;
  end_at: string;
  is_all_day: boolean;
  timezone: string;
  color_override: string | null;
  is_completed: boolean;
  reminder_minutes: number[];
  is_lunar: boolean;
  rrule: string | null;
  exdates: string[];
  recurrence_id: string | null;
  original_start_at: string | null;
  created_by: string | null;
  updated_by: string | null;
  version: number;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface CalendarDayHighlight {
  id: string;
  calendar_id: string;
  date_key: string;
  bg_color: string;
  updated_by: string | null;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface EventAttachment {
  id: string;
  event_id: string;
  calendar_id: string;
  uploaded_by: string;
  kind: AttachmentKind;
  storage_path: string | null;
  external_url: string | null;
  title: string | null;
  mime_type: string | null;
  file_size_bytes: number | null;
  expires_at: string | null;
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
  show_holidays: boolean;
  photo_retention_days: 0 | 30 | 90 | 180 | 365;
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

export interface MapLinks {
  label: string;
  googleMaps: string | null;
  naverMap: string | null;
  kakaoMap: string | null;
  geoUri: string | null;
  customUrl: string | null;
}

export interface UpcomingReminder {
  event: CalendarEvent;
  occurrenceStart: string;
  reminderMinutes: number;
  triggerAt: string;
}

export type BabyLogCategory =
  | 'feed'
  | 'food'
  | 'sleep'
  | 'diaper'
  | 'temp'
  | 'medicine'
  | 'memo'
  | 'bath'
  | 'growth'
  | 'photo';

export type DiaperKind = 'pee' | 'poop' | 'both';

export type AllergyReaction = 'none' | 'mild' | 'severe';

export interface BabyProfile {
  id: string;
  name: string;
  birth_date: string;
  gender?: 'female' | 'male' | 'unknown';
  created_by: string | null;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}

export interface BabyLog {
  id: string;
  baby_id: string | null;
  category: BabyLogCategory;
  started_at: string;
  ended_at: string | null;
  amount_ml: number | null;
  temperature: number | null;
  food_text: string | null;
  diaper_kind: DiaperKind | null;
  weight_kg?: number | null;
  height_cm?: number | null;
  head_cm?: number | null;
  is_new_food?: boolean;
  allergy_reaction?: AllergyReaction | null;
  photo_storage_path?: string | null;
  memo: string;
  recorded_by: string;
  recorded_by_name: string;
  created_at: string;
  updated_at: string;
  deleted_at: string | null;
}
