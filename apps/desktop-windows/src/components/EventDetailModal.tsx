import React, { useEffect, useMemo, useState } from 'react';
import {
  activeRecords,
  applyCategoryPresetToTitle,
  buildCalendarEvent,
  buildMapLinks,
  buildRRule,
  classifyAttachmentUrl,
  EVENT_CATEGORY_PRESETS,
  isAttachmentExpired,
  MEETING_PRESETS,
  parseMeetingDescription,
  parseRRule,
  serializeMeetingDescription,
  type Calendar,
  type CalendarEvent,
  type CalendarMember,
  type EventAttachment,
  type MeetingPreset,
  type Profile,
  type RRuleFreq,
  type UserPreferences,
} from '@cal-widget/shared';
import { listRegisteredUsers, shareEventToUsers } from '../lib/supabase.ts';
import { openExternalUrl } from '../lib/tauriBridge.ts';

export type EventDeleteAction =
  | { kind: 'single'; event: CalendarEvent }
  | { kind: 'exclude_occurrence'; masterEvent: CalendarEvent; occurrenceStart: string }
  | { kind: 'soft_delete_series'; masterEvent: CalendarEvent }
  | { kind: 'soft_delete_exception'; exceptionEvent: CalendarEvent };

export interface PendingAttachmentsPayload {
  files: File[];
  links: Array<{ url: string; title: string }>;
}

export type EventSaveAction =
  | {
      kind: 'create';
      event: CalendarEvent;
      pendingAttachments?: PendingAttachmentsPayload;
      shareWithUserIds?: string[];
    }
  | { kind: 'update'; event: CalendarEvent }
  | {
      kind: 'create_exception';
      exceptionEvent: CalendarEvent;
      pendingAttachments?: PendingAttachmentsPayload;
    };

interface EventDetailModalProps {
  mode: 'create' | 'edit';
  initialDateKey: string;
  initialTitle?: string;
  initialEvent?: CalendarEvent;
  occurrenceStart?: string;
  isRecurringInstance?: boolean;
  calendars: readonly Calendar[];
  members: readonly CalendarMember[];
  attachments: readonly EventAttachment[];
  photoRetentionDays: UserPreferences['photo_retention_days'];
  userId: string | null;
  resolvePhotoUrl: (attachment: EventAttachment) => Promise<string | null>;
  onAddPhotoAttachment: (event: CalendarEvent, file: File) => Promise<void>;
  onAddLinkAttachment: (event: CalendarEvent, url: string, title?: string) => Promise<void>;
  onDeleteAttachment: (attachment: EventAttachment) => Promise<void>;
  onSave: (action: EventSaveAction) => Promise<void> | void;
  onDelete: (action: EventDeleteAction) => Promise<void> | void;
  onShiftEvent?: (event: CalendarEvent, deltaDays: number) => Promise<void> | void;
  onDuplicateEvent?: (event: CalendarEvent, deltaDays: number) => Promise<void> | void;
  onClose: () => void;
}

const COLOR_PRESETS = ['#4F8EF7', '#10B981', '#F59E0B', '#EF4444', '#8B5CF6', '#EC4899'];
const REMINDER_PRESETS: Array<{ minutes: number; label: string }> = [
  { minutes: 0, label: '정시(0분)' },
  { minutes: 5, label: '5분 전' },
  { minutes: 10, label: '10분 전' },
  { minutes: 30, label: '30분 전' },
  { minutes: 60, label: '1시간 전' },
  { minutes: 1440, label: '1일 전' },
];
const WEEKDAY_LABELS = ['일', '월', '화', '수', '목', '금', '토'];

const TIME_SLOTS_15M: string[] = Array.from({ length: 96 }, (_, idx) => {
  const totalMins = idx * 15;
  const hh = String(Math.floor(totalMins / 60)).padStart(2, '0');
  const mm = String(totalMins % 60).padStart(2, '0');
  return `${hh}:${mm}`;
});

function parseHhmmToMinutes(hhmm: string): number {
  const [hStr, mStr] = hhmm.split(':');
  const h = Number.parseInt(hStr ?? '0', 10);
  const m = Number.parseInt(mStr ?? '0', 10);
  if (Number.isNaN(h) || Number.isNaN(m)) return 0;
  return h * 60 + m;
}

function minutesToHhmm(totalMins: number): string {
  const wrapped = ((totalMins % 1440) + 1440) % 1440;
  const hh = String(Math.floor(wrapped / 60)).padStart(2, '0');
  const mm = String(wrapped % 60).padStart(2, '0');
  return `${hh}:${mm}`;
}

function formatTimeLabelKo(hhmm: string): string {
  const mins = parseHhmmToMinutes(hhmm);
  const h24 = Math.floor(mins / 60);
  const m = mins % 60;
  const period = h24 < 12 ? '오전' : '오후';
  const h12 = h24 % 12 === 0 ? 12 : h24 % 12;
  return `${period} ${h12}:${String(m).padStart(2, '0')}`;
}

function formatDurationKo(mins: number): string {
  if (mins <= 0) return '0분';
  const h = Math.floor(mins / 60);
  const m = mins % 60;
  if (h > 0 && m > 0) return `${h}시간 ${m}분`;
  if (h > 0) return `${h}시간`;
  return `${m}분`;
}

function addDaysToDateKey(dateKey: string, days: number): string {
  const [y, m, d] = dateKey.split('-').map((n) => Number.parseInt(n, 10));
  if (!y || !m || !d) return dateKey;
  const dt = new Date(y, m - 1, d + days);
  return `${dt.getFullYear()}-${String(dt.getMonth() + 1).padStart(2, '0')}-${String(
    dt.getDate()
  ).padStart(2, '0')}`;
}

function extractLocalDateAndTime(iso: string): { date: string; time: string } {
  const d = new Date(iso);
  if (Number.isNaN(d.getTime())) return { date: iso.slice(0, 10), time: '09:00' };
  const date = `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(
    d.getDate()
  ).padStart(2, '0')}`;
  const time = `${String(d.getHours()).padStart(2, '0')}:${String(d.getMinutes()).padStart(2, '0')}`;
  return { date, time };
}

function getUserCalendarRole(
  calendarId: string,
  members: readonly CalendarMember[],
  userId: string | null
): 'owner' | 'editor' | 'viewer' {
  if (!userId) return 'owner';
  const match = members.find(
    (m) => m.calendar_id === calendarId && m.user_id === userId && m.deleted_at === null
  );
  return match?.role ?? 'owner';
}

export function EventDetailModal({
  mode,
  initialDateKey,
  initialTitle = '',
  initialEvent,
  occurrenceStart,
  isRecurringInstance = false,
  calendars,
  members,
  attachments,
  photoRetentionDays,
  userId,
  resolvePhotoUrl,
  onAddPhotoAttachment,
  onAddLinkAttachment,
  onDeleteAttachment,
  onSave,
  onDelete,
  onShiftEvent,
  onDuplicateEvent,
  onClose,
}: EventDetailModalProps) {
  const activeCalendars = useMemo(() => activeRecords(calendars), [calendars]);
  const writableCalendars = useMemo(
    () =>
      activeCalendars.filter((c) => {
        const role = getUserCalendarRole(c.id, members, userId);
        return role === 'owner' || role === 'editor';
      }),
    [activeCalendars, members, userId]
  );

  const defaultCalendarId =
    initialEvent?.calendar_id ?? writableCalendars[0]?.id ?? activeCalendars[0]?.id ?? '';

  const isRecurringMaster = Boolean(
    mode === 'edit' && initialEvent?.rrule && initialEvent.recurrence_id === null
  );
  const isExceptionRecord = Boolean(mode === 'edit' && initialEvent?.recurrence_id !== null);

  const initialParsedRule = useMemo(
    () => (initialEvent?.rrule ? parseRRule(initialEvent.rrule) : null),
    [initialEvent?.rrule]
  );

  const initialOccurrenceDateKey = useMemo(() => {
    if (occurrenceStart) {
      if (initialEvent?.is_all_day) return occurrenceStart.slice(0, 10);
      const d = new Date(occurrenceStart);
      if (!Number.isNaN(d.getTime())) {
        return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(
          d.getDate()
        ).padStart(2, '0')}`;
      }
    }
    return initialDateKey;
  }, [occurrenceStart, initialEvent?.is_all_day, initialDateKey]);

  const [calendarId, setCalendarId] = useState(defaultCalendarId);
  const [title, setTitle] = useState(initialEvent?.title ?? initialTitle);
  const [isAllDay, setIsAllDay] = useState(initialEvent?.is_all_day ?? true);
  const [startDate, setStartDate] = useState(
    initialEvent
      ? initialEvent.is_all_day
        ? initialEvent.start_at.slice(0, 10)
        : initialOccurrenceDateKey
      : initialDateKey
  );
  const [endDate, setEndDate] = useState(() => {
    if (initialEvent) {
      if (initialEvent.is_all_day) return initialEvent.end_at.slice(0, 10);
      if (occurrenceStart) {
        const duration = Math.max(
          0,
          Date.parse(initialEvent.end_at) - Date.parse(initialEvent.start_at)
        );
        return extractLocalDateAndTime(
          new Date(Date.parse(occurrenceStart) + duration).toISOString()
        ).date;
      }
      return extractLocalDateAndTime(initialEvent.end_at).date;
    }
    return initialDateKey;
  });
  const [startTime, setStartTime] = useState(() =>
    initialEvent && !initialEvent.is_all_day
      ? extractLocalDateAndTime(occurrenceStart ?? initialEvent.start_at).time
      : '09:00'
  );
  const [endTime, setEndTime] = useState(() => {
    if (initialEvent && !initialEvent.is_all_day) {
      if (occurrenceStart) {
        const duration = Math.max(
          0,
          Date.parse(initialEvent.end_at) - Date.parse(initialEvent.start_at)
        );
        return extractLocalDateAndTime(
          new Date(Date.parse(occurrenceStart) + duration).toISOString()
        ).time;
      }
      return extractLocalDateAndTime(initialEvent.end_at).time;
    }
    return '10:00';
  });

  const startTimeOptions = useMemo(() => {
    if (TIME_SLOTS_15M.includes(startTime)) return TIME_SLOTS_15M;
    return [...TIME_SLOTS_15M, startTime].sort();
  }, [startTime]);

  const endTimeOptions = useMemo(() => {
    const startMins = parseHhmmToMinutes(startTime);
    const base =
      endDate === startDate
        ? TIME_SLOTS_15M.filter((slot) => parseHhmmToMinutes(slot) >= startMins)
        : TIME_SLOTS_15M;
    if (base.includes(endTime)) return base;
    return [...base, endTime].sort();
  }, [startDate, endDate, startTime, endTime]);

  const handleStartDateChange = (nextDate: string) => {
    setStartDate(nextDate);
    if (endDate < nextDate) {
      setEndDate(nextDate);
    }
  };

  const handleStartTimeChange = (nextTime: string) => {
    const prevStartMs = Date.parse(`${startDate}T${startTime}`);
    const prevEndMs = Date.parse(`${endDate}T${endTime}`);
    const prevDurationMins =
      !Number.isNaN(prevStartMs) && !Number.isNaN(prevEndMs) && prevEndMs > prevStartMs
        ? Math.max(30, Math.round((prevEndMs - prevStartMs) / 60_000))
        : 60;

    setStartTime(nextTime);
    const nextStartMins = parseHhmmToMinutes(nextTime);
    const totalEndMins = nextStartMins + prevDurationMins;
    const dayOffset = Math.floor(totalEndMins / 1440);
    setEndDate(dayOffset > 0 ? addDaysToDateKey(startDate, dayOffset) : startDate);
    setEndTime(minutesToHhmm(totalEndMins));
  };

  const [editScope, setEditScope] = useState<'this_occurrence' | 'all_occurrences'>(
    isRecurringMaster && isRecurringInstance ? 'this_occurrence' : 'all_occurrences'
  );

  const [freq, setFreq] = useState<'NONE' | RRuleFreq>(initialParsedRule?.freq ?? 'NONE');
  const [interval, setInterval] = useState<number>(initialParsedRule?.interval ?? 1);
  const [byDay, setByDay] = useState<number[]>(initialParsedRule?.byDay ?? []);
  const [endMode, setEndMode] = useState<'never' | 'count' | 'until'>(
    initialParsedRule?.count ? 'count' : initialParsedRule?.until ? 'until' : 'never'
  );
  const [count, setCount] = useState<number>(initialParsedRule?.count ?? 10);
  const [untilDate, setUntilDate] = useState<string>(
    initialParsedRule?.until ? initialParsedRule.until.toISOString().slice(0, 10) : initialDateKey
  );

  const [reminderMinutes, setReminderMinutes] = useState<number[]>(
    initialEvent?.reminder_minutes ?? []
  );
  const [customReminderInput, setCustomReminderInput] = useState('');

  const [locationQuery, setLocationQuery] = useState(() =>
    [initialEvent?.location, initialEvent?.location_address].filter(Boolean).join(' ').trim()
  );
  const [showMapPreview, setShowMapPreview] = useState(false);
  const [previewQuery, setPreviewQuery] = useState(locationQuery.trim());

  const initialParsedMeeting = useMemo(
    () => parseMeetingDescription(initialEvent?.description ?? ''),
    [initialEvent?.description]
  );

  const [colorOverride, setColorOverride] = useState<string | null>(
    initialEvent?.color_override ?? null
  );
  const [isCompleted, setIsCompleted] = useState(initialEvent?.is_completed ?? false);
  const [isLunar, setIsLunar] = useState(initialEvent?.is_lunar ?? false);
  const [clientName, setClientName] = useState(initialParsedMeeting.meta.clientName);
  const [clientPhone, setClientPhone] = useState(initialParsedMeeting.meta.clientPhone);
  const [propertyInfo, setPropertyInfo] = useState(initialParsedMeeting.meta.propertyInfo);
  const [showClientMeta, setShowClientMeta] = useState(() =>
    Boolean(
      initialParsedMeeting.meta.clientName ||
        initialParsedMeeting.meta.clientPhone ||
        initialParsedMeeting.meta.propertyInfo
    )
  );
  const [description, setDescription] = useState(initialParsedMeeting.body);
  const [validationError, setValidationError] = useState<string | null>(null);
  const [createShareUsers, setCreateShareUsers] = useState<Profile[]>([]);
  const [createShareUserIds, setCreateShareUserIds] = useState<Set<string>>(new Set());
  const [phoneCopied, setPhoneCopied] = useState(false);

  useEffect(() => {
    if (mode !== 'create' || !userId) return;
    let cancelled = false;
    void listRegisteredUsers()
      .then((list) => {
        if (!cancelled) {
          setCreateShareUsers(list.filter((u) => u.id !== userId));
        }
      })
      .catch(() => {});
    return () => {
      cancelled = true;
    };
  }, [mode, userId]);

  const applyMeetingPreset = (preset: MeetingPreset) => {
    setIsAllDay(false);
    const startMins = parseHhmmToMinutes(startTime);
    const totalEndMins = startMins + preset.durationMinutes;
    const dayOffset = Math.floor(totalEndMins / 1440);
    setEndDate(dayOffset > 0 ? addDaysToDateKey(startDate, dayOffset) : startDate);
    setEndTime(minutesToHhmm(totalEndMins));

    const trimmedTitle = title.trim();
    const stripped = trimmedTitle.replace(/^\[(고객미팅|임장|계약|상담)\]\s*/, '');
    setTitle(`${preset.titlePrefix}${stripped}`);
    setColorOverride(preset.color);
    setReminderMinutes(preset.reminderMinutes);
    setShowClientMeta(true);
  };
  const [showSharePanel, setShowSharePanel] = useState(false);
  const [shareUsers, setShareUsers] = useState<Profile[]>([]);
  const [shareSelectedIds, setShareSelectedIds] = useState<Set<string>>(new Set());
  const [shareLoading, setShareLoading] = useState(false);
  const [shareStatus, setShareStatus] = useState<string | null>(null);
  const [shareError, setShareError] = useState<string | null>(null);

  const handleToggleSharePanel = async () => {
    const next = !showSharePanel;
    setShowSharePanel(next);
    setShareStatus(null);
    setShareError(null);
    if (next && userId && shareUsers.length === 0) {
      setShareLoading(true);
      try {
        const list = await listRegisteredUsers();
        setShareUsers(list.filter((u) => u.id !== userId));
      } catch (err) {
        setShareError(err instanceof Error ? err.message : '사용자 목록을 불러오지 못했습니다.');
      } finally {
        setShareLoading(false);
      }
    }
  };

  const handleShareSelectedUsers = async () => {
    if (!initialEvent || shareSelectedIds.size === 0) return;
    setShareLoading(true);
    setShareStatus(null);
    setShareError(null);
    try {
      const count = await shareEventToUsers(initialEvent.id, Array.from(shareSelectedIds));
      setShareStatus(`${count}명의 공유 캘린더에 이 일정을 추가했습니다.`);
      setShareSelectedIds(new Set());
    } catch (err) {
      setShareError(err instanceof Error ? err.message : '일정 공유에 실패했습니다.');
    } finally {
      setShareLoading(false);
    }
  };

  const [isSaving, setIsSaving] = useState(false);

  const [pendingFiles, setPendingFiles] = useState<File[]>([]);
  const [pendingLinks, setPendingLinks] = useState<Array<{ url: string; title: string }>>([]);
  const [linkUrlInput, setLinkUrlInput] = useState('');
  const [linkTitleInput, setLinkTitleInput] = useState('');
  const [attachmentError, setAttachmentError] = useState<string | null>(null);
  const [isUploadingAttachment, setIsUploadingAttachment] = useState(false);
  const [resolvedPhotoUrls, setResolvedPhotoUrls] = useState<Record<string, string>>({});

  const visibleAttachments = useMemo(
    () =>
      initialEvent
        ? attachments.filter(
            (a) => a.event_id === initialEvent.id && !isAttachmentExpired(a)
          )
        : [],
    [attachments, initialEvent]
  );

  useEffect(() => {
    let cancelled = false;
    const photos = visibleAttachments.filter((a) => a.kind === 'photo');
    if (photos.length === 0) return;

    void Promise.all(
      photos.map(async (att) => {
        const url = await resolvePhotoUrl(att);
        return [att.id, url] as const;
      })
    ).then((entries) => {
      if (cancelled) return;
      const next: Record<string, string> = {};
      for (const [id, url] of entries) {
        if (url) next[id] = url;
      }
      setResolvedPhotoUrls((prev) => ({ ...prev, ...next }));
    });

    return () => {
      cancelled = true;
    };
  }, [visibleAttachments, resolvePhotoUrl]);

  const currentRole = getUserCalendarRole(calendarId, members, userId);
  const isReadOnly = Boolean(userId && currentRole === 'viewer');

  useEffect(() => {
    if (!showMapPreview) return;
    const trimmed = locationQuery.trim();
    if (!trimmed) {
      setPreviewQuery('');
      return;
    }
    const timer = window.setTimeout(() => {
      setPreviewQuery(trimmed);
    }, 450);
    return () => window.clearTimeout(timer);
  }, [locationQuery, showMapPreview]);

  const mapLinks = useMemo(
    () =>
      buildMapLinks({
        location: locationQuery.trim() || null,
        location_address: null,
        location_lat: null,
        location_lng: null,
        location_url: null,
      }),
    [locationQuery]
  );

  const googleEmbedUrl = useMemo(() => {
    if (!showMapPreview || !previewQuery) return null;
    return `https://maps.google.com/maps?q=${encodeURIComponent(previewQuery)}&hl=ko&z=16&output=embed`;
  }, [showMapPreview, previewQuery]);

  const toggleReminder = (mins: number) => {
    setReminderMinutes((prev) =>
      prev.includes(mins)
        ? prev.filter((m) => m !== mins)
        : [...prev, mins].sort((a, b) => a - b)
    );
  };

  const handleAddCustomReminder = () => {
    const n = Number.parseInt(customReminderInput, 10);
    if (!Number.isFinite(n) || n < 0) return;
    if (!reminderMinutes.includes(n)) {
      setReminderMinutes((prev) => [...prev, n].sort((a, b) => a - b));
    }
    setCustomReminderInput('');
  };

  const toggleByDay = (dow: number) => {
    setByDay((prev) =>
      prev.includes(dow) ? prev.filter((d) => d !== dow) : [...prev, dow].sort((a, b) => a - b)
    );
  };

  const handleSubmit = async (e: React.FormEvent) => {
    e.preventDefault();
    if (isReadOnly) return;
    setValidationError(null);

    if (!title.trim()) {
      setValidationError('일정 제목을 입력해 주세요.');
      return;
    }
    if (!calendarId) {
      setValidationError('저장할 캘린더가 없습니다.');
      return;
    }

    let nextStartAt: string;
    let nextEndAt: string;

    if (isAllDay) {
      if (!startDate || !endDate || endDate < startDate) {
        setValidationError('종료일은 시작일과 같거나 이후여야 합니다.');
        return;
      }
      nextStartAt = `${startDate}T00:00:00.000Z`;
      nextEndAt = `${endDate}T23:59:59.999Z`;
    } else {
      const startLocalStr = `${startDate}T${startTime}`;
      const endLocalStr = `${endDate}T${endTime}`;
      const sMs = Date.parse(startLocalStr);
      const eMs = Date.parse(endLocalStr);
      if (Number.isNaN(sMs) || Number.isNaN(eMs) || eMs < sMs) {
        setValidationError('종료 시각은 시작 시각 이후여야 합니다.');
        return;
      }
      nextStartAt = new Date(startLocalStr).toISOString();
      nextEndAt = new Date(endLocalStr).toISOString();
    }

    const normalizedLocation = locationQuery.trim() || null;

    const rruleDisabled =
      isExceptionRecord || (isRecurringMaster && editScope === 'this_occurrence');
    let nextRRule: string | null = null;
    if (!rruleDisabled && freq !== 'NONE') {
      nextRRule = buildRRule({
        freq,
        interval: Math.max(1, interval),
        byDay: freq === 'WEEKLY' && byDay.length > 0 ? byDay : undefined,
        count: endMode === 'count' ? Math.max(1, count) : undefined,
        until:
          endMode === 'until' && untilDate
            ? new Date(`${untilDate}T23:59:59.000Z`)
            : undefined,
      });
    }

    const localTz = Intl.DateTimeFormat().resolvedOptions().timeZone || 'Asia/Seoul';
    const nowIso = new Date().toISOString();
    const finalDescription = serializeMeetingDescription(
      { clientName, clientPhone, propertyInfo },
      description
    );

    setIsSaving(true);
    try {
      if (mode === 'create') {
        const created = buildCalendarEvent({
          id: crypto.randomUUID(),
          calendarId,
          userId: userId ?? 'local',
          title: title.trim(),
          startAt: nextStartAt,
          endAt: nextEndAt,
          isAllDay,
          timezone: isAllDay ? 'UTC' : localTz,
          description: finalDescription,
          location: normalizedLocation,
          locationAddress: null,
          locationLat: null,
          locationLng: null,
          locationUrl: null,
          colorOverride,
          reminderMinutes,
          isLunar,
          rrule: nextRRule,
          nowIso,
        });
        await onSave({
          kind: 'create',
          event: created,
          pendingAttachments:
            pendingFiles.length > 0 || pendingLinks.length > 0
              ? { files: pendingFiles, links: pendingLinks }
              : undefined,
          shareWithUserIds:
            createShareUserIds.size > 0 ? Array.from(createShareUserIds) : undefined,
        });
      } else if (initialEvent) {
        if (isRecurringMaster && editScope === 'this_occurrence' && occurrenceStart) {
          const exceptionEvent = buildCalendarEvent({
            id: crypto.randomUUID(),
            calendarId: initialEvent.calendar_id,
            userId: userId ?? initialEvent.user_id,
            title: title.trim(),
            startAt: nextStartAt,
            endAt: nextEndAt,
            isAllDay,
            timezone: isAllDay ? 'UTC' : localTz,
            description: finalDescription,
            location: normalizedLocation,
            locationAddress: null,
            locationLat: null,
            locationLng: null,
            locationUrl: null,
            colorOverride,
            reminderMinutes,
            isLunar,
            rrule: null,
            exdates: [],
            recurrenceId: initialEvent.id,
            originalStartAt: occurrenceStart,
            nowIso,
          });
          exceptionEvent.is_completed = isCompleted;
          await onSave({
            kind: 'create_exception',
            exceptionEvent,
            pendingAttachments:
              pendingFiles.length > 0 || pendingLinks.length > 0
                ? { files: pendingFiles, links: pendingLinks }
                : undefined,
          });
        } else {
          const updated: CalendarEvent = {
            ...initialEvent,
            title: title.trim(),
            start_at: nextStartAt,
            end_at: nextEndAt,
            is_all_day: isAllDay,
            timezone: isAllDay ? 'UTC' : localTz,
            description: finalDescription,
            location: normalizedLocation,
            location_address: null,
            location_lat: null,
            location_lng: null,
            location_url: null,
            color_override: colorOverride,
            is_completed: isCompleted,
            reminder_minutes: reminderMinutes,
            is_lunar: isLunar,
            rrule: isExceptionRecord ? null : nextRRule,
            updated_by: userId ?? initialEvent.updated_by,
            updated_at: nowIso,
            version: initialEvent.version + 1,
          };
          await onSave({ kind: 'update', event: updated });
        }
      }
      onClose();
    } finally {
      setIsSaving(false);
    }
  };

  const rruleInputsDisabled =
    isReadOnly || isExceptionRecord || (isRecurringMaster && editScope === 'this_occurrence');

  return (
    <div className="modal-backdrop">
      <div className="detail-modal" onClick={(e) => e.stopPropagation()}>
        <div className="modal-header">
          <h3>{mode === 'create' ? '새 일정 추가' : '일정 상세 편집'}</h3>
          <button type="button" className="icon-btn" onClick={onClose} aria-label="닫기">
            ✕
          </button>
        </div>

        {isReadOnly && (
          <div className="readonly-banner">
            읽기 전용(뷰어) 권한의 캘린더입니다. 내용을 조회만 할 수 있습니다.
          </div>
        )}

        {isRecurringMaster && (
          <div className="scope-box">
            <span className="field-label">반복 일정 수정 범위</span>
            <div className="scope-options">
              {occurrenceStart && (
                <label>
                  <input
                    type="radio"
                    name="editScope"
                    checked={editScope === 'this_occurrence'}
                    onChange={() => setEditScope('this_occurrence')}
                    disabled={isReadOnly}
                  />
                  이 회차만 수정
                </label>
              )}
              <label>
                <input
                  type="radio"
                  name="editScope"
                  checked={editScope === 'all_occurrences'}
                  onChange={() => setEditScope('all_occurrences')}
                  disabled={isReadOnly}
                />
                모든 반복 일정 수정
              </label>
            </div>
          </div>
        )}

        <form className="detail-form" onSubmit={(e) => void handleSubmit(e)}>
          {mode === 'create' && !isReadOnly && (
            <div className="form-section">
              <span className="field-label">미팅 빠른 템플릿</span>
              <div className="meeting-preset-row">
                {MEETING_PRESETS.map((preset) => (
                  <button
                    key={preset.id}
                    type="button"
                    className="chip-btn"
                    onClick={() => applyMeetingPreset(preset)}
                  >
                    {preset.label}
                  </button>
                ))}
              </div>
            </div>
          )}

          <div className="form-row">
            <label className="field-label" htmlFor="event-title-input">
              제목
            </label>
            <input
              id="event-title-input"
              type="text"
              value={title}
              onChange={(e) => setTitle(e.target.value)}
              placeholder="일정 또는 메모 제목"
              disabled={isReadOnly}
              autoFocus
            />
            {!isReadOnly && (
              <div className="chip-row" style={{ marginTop: 6 }}>
                {EVENT_CATEGORY_PRESETS.map((preset) => (
                  <button
                    key={preset.label}
                    type="button"
                    className="chip-btn"
                    onClick={() => setTitle((prev) => applyCategoryPresetToTitle(prev, preset.icon))}
                  >
                    {preset.icon} {preset.label}
                  </button>
                ))}
              </div>
            )}
          </div>

          <div className="form-grid-2">
            <div className="form-row">
              <label className="field-label" htmlFor="event-calendar-select">
                캘린더
              </label>
              <select
                id="event-calendar-select"
                value={calendarId}
                onChange={(e) => setCalendarId(e.target.value)}
                disabled={isReadOnly || mode === 'edit'}
              >
                {(mode === 'create' ? writableCalendars : activeCalendars).map((cal) => (
                  <option key={cal.id} value={cal.id}>
                    {cal.name}
                  </option>
                ))}
              </select>
              {mode === 'edit' && (
                <span className="field-hint">기존 일정의 캘린더는 변경할 수 없습니다.</span>
              )}
            </div>

            <div className="form-row checkbox-group">
              <label className="checkbox-inline">
                <input
                  type="checkbox"
                  checked={isAllDay}
                  onChange={(e) => setIsAllDay(e.target.checked)}
                  disabled={isReadOnly}
                />
                종일 일정
              </label>
              <label className="checkbox-inline">
                <input
                  type="checkbox"
                  checked={isLunar}
                  onChange={(e) => setIsLunar(e.target.checked)}
                  disabled={isReadOnly}
                />
                음력 기준 표시
              </label>
              {mode === 'edit' && (
                <label className="checkbox-inline">
                  <input
                    type="checkbox"
                    checked={isCompleted}
                    onChange={(e) => setIsCompleted(e.target.checked)}
                    disabled={isReadOnly}
                  />
                  완료됨
                </label>
              )}
            </div>
          </div>

          {isAllDay ? (
            <div className="form-grid-2">
              <div className="form-row">
                <label className="field-label">시작일</label>
                <input
                  type="date"
                  value={startDate}
                  onChange={(e) => handleStartDateChange(e.target.value)}
                  disabled={isReadOnly}
                />
              </div>
              <div className="form-row">
                <label className="field-label">종료일</label>
                <input
                  type="date"
                  value={endDate}
                  min={startDate}
                  onChange={(e) => setEndDate(e.target.value)}
                  disabled={isReadOnly}
                />
              </div>
            </div>
          ) : (
            <div className="datetime-picker-stack">
              <div className="datetime-picker-row">
                <span className="field-label">시작</span>
                <input
                  type="date"
                  value={startDate}
                  onChange={(e) => handleStartDateChange(e.target.value)}
                  disabled={isReadOnly}
                />
                <select
                  className="time-select"
                  value={startTime}
                  onChange={(e) => handleStartTimeChange(e.target.value)}
                  disabled={isReadOnly}
                >
                  {startTimeOptions.map((slot) => (
                    <option key={slot} value={slot}>
                      {formatTimeLabelKo(slot)}
                    </option>
                  ))}
                </select>
              </div>
              <div className="datetime-picker-row">
                <span className="field-label">종료</span>
                <input
                  type="date"
                  value={endDate}
                  min={startDate}
                  onChange={(e) => setEndDate(e.target.value)}
                  disabled={isReadOnly}
                />
                <select
                  className="time-select"
                  value={endTime}
                  onChange={(e) => setEndTime(e.target.value)}
                  disabled={isReadOnly}
                >
                  {endTimeOptions.map((slot) => {
                    const diffMins = Math.round(
                      (Date.parse(`${endDate}T${slot}`) - Date.parse(`${startDate}T${startTime}`)) /
                        60_000
                    );
                    const durSuffix =
                      endDate === startDate && diffMins > 0
                        ? ` (${formatDurationKo(diffMins)})`
                        : '';
                    return (
                      <option key={slot} value={slot}>
                        {formatTimeLabelKo(slot)}
                        {durSuffix}
                      </option>
                    );
                  })}
                </select>
              </div>
            </div>
          )}

          <div className="form-section">
            <span className="field-label">반복 설정</span>
            {isExceptionRecord ? (
              <p className="field-hint">단일 회차 예외 일정은 별도 반복 규칙을 가질 수 없습니다.</p>
            ) : (
              <>
                <div className="form-grid-2">
                  <select
                    value={freq}
                    onChange={(e) => setFreq(e.target.value as 'NONE' | RRuleFreq)}
                    disabled={rruleInputsDisabled}
                  >
                    <option value="NONE">반복 안 함</option>
                    <option value="DAILY">매일</option>
                    <option value="WEEKLY">매주</option>
                    <option value="MONTHLY">매월</option>
                    <option value="YEARLY">매년</option>
                  </select>
                  {freq !== 'NONE' && (
                    <div className="inline-input">
                      <span>간격</span>
                      <input
                        type="number"
                        min={1}
                        max={99}
                        value={interval}
                        onChange={(e) => setInterval(Math.max(1, Number(e.target.value) || 1))}
                        disabled={rruleInputsDisabled}
                      />
                    </div>
                  )}
                </div>

                {freq === 'WEEKLY' && (
                  <div className="chip-row">
                    {WEEKDAY_LABELS.map((label, idx) => (
                      <button
                        key={label}
                        type="button"
                        className={`chip-btn ${byDay.includes(idx) ? 'active' : ''}`}
                        onClick={() => toggleByDay(idx)}
                        disabled={rruleInputsDisabled}
                      >
                        {label}
                      </button>
                    ))}
                  </div>
                )}

                {freq !== 'NONE' && (
                  <div className="rrule-end-row">
                    <select
                      value={endMode}
                      onChange={(e) => setEndMode(e.target.value as 'never' | 'count' | 'until')}
                      disabled={rruleInputsDisabled}
                    >
                      <option value="never">계속 반복</option>
                      <option value="count">횟수 지정</option>
                      <option value="until">종료일 지정</option>
                    </select>
                    {endMode === 'count' && (
                      <div className="inline-input">
                        <input
                          type="number"
                          min={1}
                          max={365}
                          value={count}
                          onChange={(e) => setCount(Math.max(1, Number(e.target.value) || 1))}
                          disabled={rruleInputsDisabled}
                        />
                        <span>회</span>
                      </div>
                    )}
                    {endMode === 'until' && (
                      <input
                        type="date"
                        value={untilDate}
                        onChange={(e) => setUntilDate(e.target.value)}
                        disabled={rruleInputsDisabled}
                      />
                    )}
                  </div>
                )}
              </>
            )}
          </div>

          <div className="form-section">
            <span className="field-label">알림</span>
            <div className="chip-row">
              {REMINDER_PRESETS.map((preset) => (
                <button
                  key={preset.minutes}
                  type="button"
                  className={`chip-btn ${reminderMinutes.includes(preset.minutes) ? 'active' : ''}`}
                  onClick={() => toggleReminder(preset.minutes)}
                  disabled={isReadOnly}
                >
                  {preset.label}
                </button>
              ))}
            </div>
            <div className="inline-input">
              <input
                type="number"
                min={0}
                placeholder="직접 입력(분 전)"
                value={customReminderInput}
                onChange={(e) => setCustomReminderInput(e.target.value)}
                disabled={isReadOnly}
              />
              <button
                type="button"
                onClick={handleAddCustomReminder}
                disabled={isReadOnly || !customReminderInput}
              >
                추가
              </button>
            </div>
          </div>

          <div className="form-section">
            <span className="field-label">위치 및 지도</span>
            <div className="inline-input">
              <input
                type="text"
                placeholder="장소명 또는 상세 주소를 한 번에 입력하세요 (예: 서울 성동구 뚝섬로 273)"
                value={locationQuery}
                onChange={(e) => setLocationQuery(e.target.value)}
                disabled={isReadOnly}
              />
              <button
                type="button"
                className={showMapPreview ? 'active' : ''}
                disabled={!locationQuery.trim()}
                onClick={() => {
                  const trimmed = locationQuery.trim();
                  if (!trimmed) return;
                  if (!showMapPreview) {
                    setPreviewQuery(trimmed);
                    setShowMapPreview(true);
                  } else {
                    setShowMapPreview(false);
                  }
                }}
              >
                {showMapPreview ? '지도 닫기' : '지도 확인'}
              </button>
              {mapLinks?.googleMaps && (
                <button
                  type="button"
                  className="map-open-link"
                  onClick={() => void openExternalUrl(mapLinks.googleMaps!)}
                >
                  Google 지도 ↗
                </button>
              )}
            </div>
            {googleEmbedUrl && (
              <iframe
                title="Google 지도 미리보기"
                className="map-preview-frame"
                src={googleEmbedUrl}
                loading="lazy"
                referrerPolicy="no-referrer-when-downgrade"
              />
            )}
          </div>

          <div className="form-row">
            <span className="field-label">색상</span>
            <div className="color-picker-row">
              <button
                type="button"
                className={`chip-btn ${colorOverride === null ? 'active' : ''}`}
                onClick={() => setColorOverride(null)}
                disabled={isReadOnly}
              >
                캘린더 기본
              </button>
              {COLOR_PRESETS.map((hex) => (
                <button
                  key={hex}
                  type="button"
                  className={`color-swatch ${colorOverride === hex ? 'selected' : ''}`}
                  style={{ backgroundColor: hex }}
                  onClick={() => setColorOverride(hex)}
                  disabled={isReadOnly}
                  aria-label={`색상 ${hex}`}
                />
              ))}
              <input
                type="color"
                value={colorOverride ?? '#4F8EF7'}
                onChange={(e) => setColorOverride(e.target.value)}
                disabled={isReadOnly}
              />
            </div>
          </div>

          <div className="form-section">
            <div className="attachment-header">
              <span className="field-label">사진 및 링크 첨부</span>
              <span className="field-hint">
                {photoRetentionDays === 0
                  ? '사진 영구 보관'
                  : `사진 ${photoRetentionDays}일 보관 후 자동 만료`}
              </span>
            </div>

            {!isReadOnly && (
              <div className="attachment-inputs">
                <label className="file-upload-btn">
                  {isUploadingAttachment ? '압축·업로드 중...' : '📷 사진 추가'}
                  <input
                    type="file"
                    accept="image/*"
                    hidden
                    disabled={isUploadingAttachment}
                    onChange={async (e) => {
                      const file = e.target.files?.[0];
                      e.target.value = '';
                      if (!file) return;
                      setAttachmentError(null);
                      const isCreatingTarget =
                        mode === 'create' ||
                        (isRecurringMaster && editScope === 'this_occurrence');
                      if (isCreatingTarget || !initialEvent) {
                        setPendingFiles((prev) => [...prev, file]);
                        return;
                      }
                      setIsUploadingAttachment(true);
                      try {
                        await onAddPhotoAttachment(initialEvent, file);
                      } catch (err) {
                        setAttachmentError(
                          err instanceof Error ? err.message : '사진 업로드에 실패했습니다.'
                        );
                      } finally {
                        setIsUploadingAttachment(false);
                      }
                    }}
                  />
                </label>

                <div className="inline-input attachment-link-bar">
                  <input
                    type="url"
                    placeholder="Google Photos / Drive / 외부 링크 (https://...)"
                    value={linkUrlInput}
                    onChange={(e) => setLinkUrlInput(e.target.value)}
                  />
                  <input
                    type="text"
                    placeholder="제목 (선택)"
                    value={linkTitleInput}
                    onChange={(e) => setLinkTitleInput(e.target.value)}
                    style={{ maxWidth: 120 }}
                  />
                  <button
                    type="button"
                    disabled={!linkUrlInput.trim() || isUploadingAttachment}
                    onClick={async () => {
                      setAttachmentError(null);
                      const classified = classifyAttachmentUrl(linkUrlInput);
                      if (!classified) {
                        setAttachmentError('유효한 http:// 또는 https:// 링크만 추가할 수 있습니다.');
                        return;
                      }
                      const cleanTitle = linkTitleInput.trim();
                      const isCreatingTarget =
                        mode === 'create' ||
                        (isRecurringMaster && editScope === 'this_occurrence');
                      if (isCreatingTarget || !initialEvent) {
                        setPendingLinks((prev) => [
                          ...prev,
                          { url: classified.url, title: cleanTitle },
                        ]);
                        setLinkUrlInput('');
                        setLinkTitleInput('');
                        return;
                      }
                      setIsUploadingAttachment(true);
                      try {
                        await onAddLinkAttachment(initialEvent, classified.url, cleanTitle || undefined);
                        setLinkUrlInput('');
                        setLinkTitleInput('');
                      } catch (err) {
                        setAttachmentError(
                          err instanceof Error ? err.message : '링크 추가에 실패했습니다.'
                        );
                      } finally {
                        setIsUploadingAttachment(false);
                      }
                    }}
                  >
                    링크 추가
                  </button>
                </div>
              </div>
            )}

            {attachmentError && <p className="auth-error">{attachmentError}</p>}

            {(visibleAttachments.length > 0 || pendingFiles.length > 0 || pendingLinks.length > 0) && (
              <div className="attachment-list">
                {visibleAttachments.map((att) => {
                  if (att.kind === 'photo') {
                    const imgUrl = resolvedPhotoUrls[att.id];
                    return (
                      <div key={att.id} className="attachment-photo-card">
                        {imgUrl ? (
                          <a href={imgUrl} target="_blank" rel="noopener noreferrer">
                            <img src={imgUrl} alt={att.title ?? '첨부 사진'} />
                          </a>
                        ) : (
                          <div className="attachment-placeholder">사진 불러오는 중...</div>
                        )}
                        <div className="attachment-card-footer">
                          <span className="field-hint">
                            {att.expires_at ? `~${att.expires_at.slice(0, 10)}` : '영구 보관'}
                          </span>
                          {!isReadOnly && (
                            <button
                              type="button"
                              className="icon-btn"
                              onClick={() => void onDeleteAttachment(att)}
                              aria-label="첨부 삭제"
                            >
                              ×
                            </button>
                          )}
                        </div>
                      </div>
                    );
                  }

                  const kindBadge =
                    att.kind === 'google_photos_link'
                      ? 'Google Photos'
                      : att.kind === 'google_drive_link'
                        ? 'Google Drive'
                        : '링크';

                  return (
                    <div key={att.id} className="attachment-link-card">
                      <span className="cal-badge">{kindBadge}</span>
                      <a
                        href={att.external_url ?? '#'}
                        target="_blank"
                        rel="noopener noreferrer"
                      >
                        {att.title || att.external_url}
                      </a>
                      {!isReadOnly && (
                        <button
                          type="button"
                          className="icon-btn"
                          onClick={() => void onDeleteAttachment(att)}
                          aria-label="링크 삭제"
                        >
                          ×
                        </button>
                      )}
                    </div>
                  );
                })}

                {pendingFiles.map((file, idx) => (
                  <div key={`${file.name}-${idx}`} className="attachment-link-card">
                    <span className="cal-badge">대기 사진</span>
                    <span>{file.name}</span>
                    <button
                      type="button"
                      className="icon-btn"
                      onClick={() =>
                        setPendingFiles((prev) => prev.filter((_, i) => i !== idx))
                      }
                    >
                      ×
                    </button>
                  </div>
                ))}

                {pendingLinks.map((lnk, idx) => (
                  <div key={`${lnk.url}-${idx}`} className="attachment-link-card">
                    <span className="cal-badge">대기 링크</span>
                    <span>{lnk.title || lnk.url}</span>
                    <button
                      type="button"
                      className="icon-btn"
                      onClick={() =>
                        setPendingLinks((prev) => prev.filter((_, i) => i !== idx))
                      }
                    >
                      ×
                    </button>
                  </div>
                ))}
              </div>
            )}
          </div>

          <div className="form-section client-meta-box">
            <div className="inline-input" style={{ justifyContent: 'space-between' }}>
              <span className="field-label">고객·매물 정보 (부동산 미팅)</span>
              <button
                type="button"
                className="chip-btn"
                onClick={() => setShowClientMeta((s) => !s)}
              >
                {showClientMeta ? '접기' : '입력하기'}
              </button>
            </div>
            {showClientMeta && (
              <div className="detail-form">
                <div className="form-grid-2">
                  <input
                    type="text"
                    value={clientName}
                    onChange={(e) => setClientName(e.target.value)}
                    placeholder="고객명 (예: 김OO 님)"
                    disabled={isReadOnly}
                  />
                  <div className="inline-input">
                    <input
                      type="text"
                      value={clientPhone}
                      onChange={(e) => setClientPhone(e.target.value)}
                      placeholder="연락처 (010-...)"
                      disabled={isReadOnly}
                    />
                    {clientPhone.trim() && (
                      <button
                        type="button"
                        className="chip-btn"
                        onClick={() => {
                          void navigator.clipboard?.writeText(clientPhone.trim());
                          setPhoneCopied(true);
                          window.setTimeout(() => setPhoneCopied(false), 1500);
                        }}
                      >
                        {phoneCopied ? '복사됨' : '복사'}
                      </button>
                    )}
                  </div>
                </div>
                <input
                  type="text"
                  value={propertyInfo}
                  onChange={(e) => setPropertyInfo(e.target.value)}
                  placeholder="매물명 / 동·호수 (예: 반포자이 101동 1202호)"
                  disabled={isReadOnly}
                />
              </div>
            )}
          </div>

          <div className="form-row">
            <label className="field-label" htmlFor="event-desc-input">
              메모 / 설명
            </label>
            <textarea
              id="event-desc-input"
              rows={2}
              value={description}
              onChange={(e) => setDescription(e.target.value)}
              placeholder="세부 내용을 입력하세요"
              disabled={isReadOnly}
            />
          </div>

          {mode === 'create' && userId && !isReadOnly && createShareUsers.length > 0 && (
            <div className="form-section share-card">
              <span className="field-label">저장 시 바로 공유 (선택)</span>
              <div className="chip-row">
                {createShareUsers.map((u) => {
                  const checked = createShareUserIds.has(u.id);
                  return (
                    <label key={u.id} className="checkbox-inline">
                      <input
                        type="checkbox"
                        checked={checked}
                        onChange={(e) => {
                          setCreateShareUserIds((prev) => {
                            const next = new Set(prev);
                            if (e.target.checked) next.add(u.id);
                            else next.delete(u.id);
                            return next;
                          });
                        }}
                      />
                      <span>{u.display_name || u.email || u.id.slice(0, 8)}</span>
                    </label>
                  );
                })}
              </div>
            </div>
          )}

          {mode === 'edit' && initialEvent && userId && (
            <div className="form-section share-card">
              <div className="inline-input" style={{ justifyContent: 'space-between' }}>
                <span className="field-label">👥 다른 사람 공유 캘린더로 보내기</span>
                <button type="button" onClick={() => void handleToggleSharePanel()}>
                  {showSharePanel ? '닫기' : '공유할 사람 선택'}
                </button>
              </div>
              {showSharePanel && (
                <div className="member-list">
                  {shareLoading && <span className="field-hint">처리 중...</span>}
                  {!shareLoading && shareUsers.length === 0 && (
                    <span className="field-hint">
                      아직 다른 가입자가 없습니다. 가족/지인이 CalWidget에 Google 로그인하면 여기에 표시됩니다.
                    </span>
                  )}
                  {shareUsers.map((u) => {
                    const checked = shareSelectedIds.has(u.id);
                    return (
                      <label key={u.id} className="member-row" style={{ cursor: 'pointer' }}>
                        <span className="inline-input">
                          <input
                            type="checkbox"
                            checked={checked}
                            onChange={(e) => {
                              setShareSelectedIds((prev) => {
                                const next = new Set(prev);
                                if (e.target.checked) next.add(u.id);
                                else next.delete(u.id);
                                return next;
                              });
                            }}
                          />
                          <span>
                            {u.display_name || u.email || u.id.slice(0, 8)}
                            {u.email ? ` (${u.email})` : ''}
                          </span>
                        </span>
                      </label>
                    );
                  })}
                  {shareUsers.length > 0 && (
                    <button
                      type="button"
                      className="primary-btn"
                      disabled={shareLoading || shareSelectedIds.size === 0}
                      onClick={() => void handleShareSelectedUsers()}
                    >
                      선택한 {shareSelectedIds.size}명에게 공유
                    </button>
                  )}
                  {shareStatus && <p className="field-hint">{shareStatus}</p>}
                  {shareError && <p className="auth-error">{shareError}</p>}
                </div>
              )}
            </div>
          )}

          {validationError && <p className="auth-error">{validationError}</p>}

          <div className="modal-footer">
            <div className="modal-footer-left">
              {mode === 'edit' && initialEvent && !isReadOnly && onShiftEvent && !initialEvent.rrule && (
                <>
                  <button
                    type="button"
                    onClick={() => {
                      void onShiftEvent(initialEvent, 1);
                      onClose();
                    }}
                    title="일정을 내일(+1일)로 미루기"
                  >
                    내일로 (+1일)
                  </button>
                  {onDuplicateEvent && (
                    <button
                      type="button"
                      onClick={() => {
                        void onDuplicateEvent(initialEvent, 7);
                        onClose();
                      }}
                      title="다음 주(+7일)로 복사"
                    >
                      다음주 복사 (+7일)
                    </button>
                  )}
                </>
              )}
              {mode === 'edit' && initialEvent && !isReadOnly && (
                <>
                  {isRecurringMaster && occurrenceStart ? (
                    <>
                      <button
                        type="button"
                        className="danger-btn"
                        onClick={() => {
                          void onDelete({
                            kind: 'exclude_occurrence',
                            masterEvent: initialEvent,
                            occurrenceStart,
                          });
                          onClose();
                        }}
                      >
                        이 회차만 삭제
                      </button>
                      <button
                        type="button"
                        className="danger-btn"
                        onClick={() => {
                          void onDelete({
                            kind: 'soft_delete_series',
                            masterEvent: initialEvent,
                          });
                          onClose();
                        }}
                      >
                        전체 반복 삭제
                      </button>
                    </>
                  ) : isExceptionRecord ? (
                    <button
                      type="button"
                      className="danger-btn"
                      onClick={() => {
                        void onDelete({
                          kind: 'soft_delete_exception',
                          exceptionEvent: initialEvent,
                        });
                        onClose();
                      }}
                    >
                      이 회차 삭제
                    </button>
                  ) : (
                    <button
                      type="button"
                      className="danger-btn"
                      onClick={() => {
                        void onDelete({ kind: 'single', event: initialEvent });
                        onClose();
                      }}
                    >
                      삭제
                    </button>
                  )}
                </>
              )}
            </div>

            <div className="modal-footer-right">
              <button type="button" onClick={onClose}>
                취소
              </button>
              {!isReadOnly && (
                <button type="submit" className="primary-btn" disabled={isSaving}>
                  {isSaving ? '저장 중...' : '저장'}
                </button>
              )}
            </div>
          </div>
        </form>
      </div>
    </div>
  );
}
