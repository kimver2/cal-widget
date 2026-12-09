import { sanitizeHttpUrl } from './maps.ts';
import type { AttachmentKind } from './types.ts';

const UUID_REGEX = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

export function isValidUuid(value: string): boolean {
  return UUID_REGEX.test(value.trim());
}

/**
 * 첨부 링크의 URL 스킴(http/https)을 검증하고 Google Photos / Drive / 일반 링크로 분류합니다.
 */
export function classifyAttachmentUrl(
  rawUrl: string
): { url: string; kind: Exclude<AttachmentKind, 'photo'> } | null {
  const safeUrl = sanitizeHttpUrl(rawUrl);
  if (!safeUrl) return null;

  try {
    const host = new URL(safeUrl).hostname.toLowerCase();
    if (host === 'photos.google.com' || host === 'photos.app.goo.gl') {
      return { url: safeUrl, kind: 'google_photos_link' };
    }
    if (host === 'drive.google.com' || host === 'docs.google.com') {
      return { url: safeUrl, kind: 'google_drive_link' };
    }
    return { url: safeUrl, kind: 'external_link' };
  } catch {
    return null;
  }
}

/**
 * 비공개 'calendar-media' 버킷 RLS 및 DB 트리거 불변식을 만족하는
 * `{calendar_id}/{event_id}/{attachment_id}.{ext}` 스토리지 경로를 생성합니다.
 */
export function buildPhotoStoragePath(
  calendarId: string,
  eventId: string,
  attachmentId: string,
  extension = 'webp'
): string {
  if (!isValidUuid(calendarId) || !isValidUuid(eventId) || !isValidUuid(attachmentId)) {
    throw new Error('Photo storage path requires valid UUIDs for calendarId, eventId, and attachmentId.');
  }
  const normalizedExt = extension.trim().toLowerCase().replace(/[^a-z0-9]/g, '');
  const safeExt =
    normalizedExt === 'webp' ||
    normalizedExt === 'jpg' ||
    normalizedExt === 'jpeg' ||
    normalizedExt === 'png'
      ? normalizedExt
      : 'webp';
  return `${calendarId.trim()}/${eventId.trim()}/${attachmentId.trim()}.${safeExt}`;
}

/**
 * 초대 URL(`?invite=<token>`) 또는 순수 토큰 문자열에서 초대 토큰을 추출합니다.
 */
export function extractInviteToken(input: string): string | null {
  const trimmed = input.trim();
  if (!trimmed) return null;

  if (/^https?:\/\//i.test(trimmed)) {
    try {
      const parsed = new URL(trimmed);
      const token = parsed.searchParams.get('invite')?.trim();
      return token ? token : null;
    } catch {
      return null;
    }
  }

  return trimmed;
}
