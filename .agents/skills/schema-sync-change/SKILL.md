---
name: schema-sync-change
description: >-
  Use this skill whenever adding, renaming, removing, or changing columns or fields
  on calendars, events, user_preferences, or device_tokens in CalWidget so that
  Supabase SQL migrations, shared TypeScript types, Windows desktop queries/UI, and
  Android Room entities/sync code stay strictly synchronized.
---

# 크로스 플랫폼 스키마 동기화 (`schema-sync-change`)

`calendars`, `events`, `user_preferences`, `device_tokens` 스키마를 변경할 때 아래 5단계 체크리스트를 순서대로 점검합니다.

## 동기화 체크리스트

1. **Supabase / PostgreSQL 스키마 (`supabase/migrations/`)**
   - 운영 반영 전 초기 개발 단계가 아니라면 새 번호의 마이그레이션 파일을 추가합니다 (`0001_initial_schema.sql`, `0002_push_sync_triggers.sql` 참고).
   - `updated_at`, `deleted_at`(Tombstone), `version` 증가 트리거(`handle_event_version_and_updated_at`), RLS 정책, 푸시 동기화 트리거 영향 여부를 확인합니다.

2. **공유 TypeScript 모델 및 동기화 헬퍼 (`packages/shared/`)**
   - `packages/shared/src/types.ts`의 `Calendar`, `CalendarEvent`, `UserPreferences`, `DeviceToken`, `WidgetLayoutConfig` 인터페이스를 갱신합니다.
   - 동기화 메타 또는 반복 필드(`rrule`, `exdates`, `recurrence_id`, `original_start_at`) 변경 시 `packages/shared/src/sync.ts`, `packages/shared/src/rrule.ts`, `packages/shared/tests/shared.test.ts`를 함께 갱신합니다.

3. **Windows 데스크톱 앱 (`apps/desktop-windows/`)**
   - `apps/desktop-windows/src/lib/supabase.ts`의 delta 조회(`fetchEventsDelta`, `fetchCalendarsDelta`), `upsertEvent`, `upsertPreferences`, Realtime 구독(`subscribeRealtimeSync`)을 점검·갱신합니다.
   - `apps/desktop-windows/src/App.tsx` 등 UI 상태와 렌더링 반영 여부를 확인합니다.

4. **Android 앱 & 홈 위젯 (`apps/android/`)**
   - `apps/android/app/src/main/java/com/calwidget/data/local/EventEntity.kt`에서 DB `snake_case` 컬럼명과 `@SerialName` 일치 여부를 반영합니다.
   - 영속 컬럼 변경 시 `EventDao.kt` 및 `CalDatabase.kt`(Room `version` 증가 및 마이그레이션 고려)를 점검합니다.
   - `apps/android/app/src/main/java/com/calwidget/data/remote/SupabaseSyncRepository.kt` 및 위젯 노출 필드 변경 시 `apps/android/app/src/main/java/com/calwidget/widget/CalGlanceWidget.kt`를 점검합니다.
   - 주의: 현재 `EventEntity.kt`에는 `exdates`, `recurrence_id`, `original_start_at` 필드가 아직 미포함 상태이므로 반복 예외 기능 확장 시 함께 추가합니다.

5. **변경 검증**
   - `cal-verify` 스킬 절차에 따라 `npm test` (및 가능 시 `npm run typecheck`)를 실행해 결과를 확인합니다.
