---
name: cal-security-review
description: >-
  Use this skill before merging or deploying changes to Supabase SQL migrations,
  RLS policies, Storage policies, Edge Functions, shared URL/map/sync helpers,
  or multi-user calendar sharing flows in CalWidget to audit for privilege
  escalation, cross-calendar spoofing, unauthenticated webhooks, and XSS/scheme
  injection.
---

# CalWidget 보안 체크리스트 (`cal-security-review`)

Supabase DB·Storage·Edge Function 또는 공유/인증/URL 관련 코드를 변경할 때 아래 5가지 항목을 순서대로 점검합니다.

## 점검 항목

1. **RLS & 컬럼 보호**
   - `calendar_members` UPDATE 시 `guard_calendar_members_update()` 트리거가 비소유자의 `role`, `deleted_at`, `calendar_id`, `user_id` 변경을 차단하는지 확인합니다.
   - 마지막 활성 `owner`가 강등·제거되지 않는지, `WITH CHECK`가 `is_calendar_member(calendar_id)`를 검증하는지 확인합니다.
   - 탈퇴·강퇴된 멤버가 자신의 `calendar_members` tombstone 행을 조회(`auth.uid() = user_id`)하여 로컬 캐시를 비울 수 있는지 확인합니다.

2. **교차 캘린더 스푸핑 & 서버 불변식**
   - `events.recurrence_id`와 `event_attachments.event_id`가 반드시 같은 `calendar_id`에 속하는지 DB 트리거로 검증되는지 확인합니다.
   - `UPDATE` 시 `calendar_id` 이동이 차단되는지, `BEFORE INSERT`에서 서버 시각(`created_at`, `updated_at`), `version = 1`, 작성자(`auth.uid()`)가 강제되는지 확인합니다.

3. **Storage RLS & 첨부파일 보안**
   - `calendar-media` 버킷이 비공개(`public = false`)로 유지되는지 확인합니다.
   - `storage.objects` 정책이 `try_parse_uuid()` 정규식 검증을 거쳐 비-UUID 경로에서 캐스팅 크래시가 나지 않는지 확인합니다.
   - `storage_path`가 `{calendar_id}/` 접두사로 시작하는지, 만료(`expires_at`) 및 소프트 삭제된 사진이 `cleanup-expired-attachments`에서 정리되는지 확인합니다.

4. **Edge Functions & 웹훅 인증**
   - `push-sync-notify`, `cleanup-expired-attachments`가 `x-calwidget-internal-secret` 또는 `service_role` 상수시간 검증을 수행하는지 확인합니다.
   - 파괴적 작업(`cleanup-expired-attachments`)은 `POST`만 허용하는지, 응답에 계정/토큰 수 등 오라클 정보가 노출되지 않는지 확인합니다.
   - `pg_net` 트리거 함수에 `SET search_path`가 설정되어 있고 PII 대신 최소 메타데이터만 전송하는지 확인합니다.

5. **클라이언트 & 공유 패키지 경계**
   - `location_url` 및 `external_url`에 `http:`/`https:` 스킴만 허용(`sanitizeHttpUrl`)하는지 확인합니다.
   - `resolveEventColor`가 `currentUserId`로 필터링하는지, 로그아웃 시 로컬 캐시가 초기화되는지, Android `android:allowBackup="false"`가 유지되는지 확인합니다.
   - 하드코딩된 전역 캘린더 UUID가 없는지 확인합니다.
