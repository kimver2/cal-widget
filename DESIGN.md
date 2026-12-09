# CalWidget — Cross-Platform Desktop & Mobile Calendar Widget Architecture

> Windows 바탕화면 투명 고정 위젯(DesktopCal 스타일)과 Android 홈 화면 위젯을 실시간 DB로 동기화하는 크로스 플랫폼 캘린더 시스템 설계 문서.

---

## 1. 핵심 요구사항 요약

1. **Windows 바탕화면 위젯 (DesktopCal 스타일)**
   - 바탕화면 레이어에 고정 (`Win+D` / 바탕화면 보기 시에도 유지, 일반 창 뒤에 위치)
   - 배경 투명도 조절, 테두리 없음(Frameless), 잠금(Lock / Click-through) 모드 지원
   - 날짜 셀 더블클릭으로 즉석 메모/일정 입력, 시스템 트레이 상주, 자동 실행
2. **Android 홈 화면 위젯 + 컴패니언 앱**
   - 홈 화면에서 월간 그리드 및 오늘/예정 일정(Agenda) 위젯 제공
   - 위젯에서 즉시 일정 추가/완료 가능, 탭 시 컴패니언 앱으로 상세 편집
   - 오프라인 우선(Local-first) 렌더링 및 배터리 친화적 백그라운드 동기화
3. **양방향 실시간 동기화**
   - Windows ↔ DB ↔ Android 간 일정/메모, 반복 일정, 색상/테마 설정의 실시간 동기화
   - 오프라인 편집 후 재연결 시 충돌 해결(Conflict Resolution) 및 소프트 삭제(Tombstone) 지원

---

## 2. 기술 스택 비교 및 추천안

### 2.1 Windows 바탕화면 위젯

| 후보 | 장점 | 단점 | 추천 여부 |
| :--- | :--- | :--- | :---: |
| **Tauri v2 (Rust + React/TS)** | • 초경량 메모리 (~15–30 MB RAM, 상주 위젯에 최적)<br>• `windows-rs` 크레이트로 Win32 API(`HWND_BOTTOM`, `WorkerW`, `WS_EX_TRANSPARENT`) 직접 제어<br>• Web/CSS 기반 투명 UI·애니메이션 구현이 매우 빠름<br>• `packages/shared`와 TypeScript 타입·동기화 로직 공유 | • Rust/Win32 레이어 학습 비용 일부 존재 | **추천 (Primary)** |
| **C# / WPF (.NET 8)** | • 네이티브 Windows API(P/Invoke) 및 그래픽 성능 우수<br>• 단일 플랫폼 완성도 높음 | • Android/백엔드와 코드·타입 공유 불가<br>• 투명 반투명 카드/웹 스타일 UI 스타일링 번거로움 | 대안 |
| **Electron** | • 웹 기술로 빠른 UI 개발 | • 상주 프로세스 기준 메모리 점유 과다 (150–300 MB+) | 비추천 |

#### Windows 바탕화면 고정 구현 전략 (Win32)
- **Z-Order 유지**: `WM_WINDOWPOSCHANGING` 메시지를 서브클래싱하여 `SWP_NOZORDER` 플래그를 강제하거나 `HWND_BOTTOM`으로 고정해 일반 창 위로 올라오지 않게 제어합니다.
- **바탕화면 보기(`Win+D`) 생존**: `WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE` 확장 스타일 적용 및 `Progman`/`WorkerW` 계층 또는 `HWND_BOTTOM` + `WM_WINDOWPOSCHANGING` 조합으로 Windows 10/11(24H2 포함) 환경에서 안정적으로 동작하도록 구성합니다.
- **잠금(Click-through) 모드**: `WS_EX_TRANSPARENT | WS_EX_LAYERED` 토글로 잠금 시 마우스 클릭이 바탕화면 아이콘으로 통과하도록 처리하고, 트레이 아이콘 또는 단축키로 잠금 해제합니다.

---

### 2.2 Android 홈 위젯 & 컴패니언 앱

| 구성 요소 | 선택 기술 | 선정 이유 |
| :--- | :--- | :--- |
| **홈 위젯 UI** | **Kotlin + Jetpack Glance** | Android 홈 위젯은 WebView가 아닌 `AppWidgetProvider`(`RemoteViews`)만 허용. Glance는 Compose 문법으로 `RemoteViews`를 선언형으로 작성 가능 |
| **컴패니언 앱** | **Kotlin + Jetpack Compose** | 일정 상세 편집, 캘린더/테마 설정, 로그인 UI 제공 |
| **로컬 캐시 (Offline-first)** | **Room (SQLite)** | 위젯 렌더링은 네트워크 대기 없이 로컬 DB에서 즉시 수행 |
| **백그라운드 동기화** | **FCM Silent Push + WorkManager** | Android는 백그라운드 WebSocket 유지를 제한하므로, 서버 변경 시 FCM 데이터 푸시로 위젯 갱신 + WorkManager 주기적 보정 |

---

### 2.3 실시간 동기화 백엔드 / DB

| 후보 | 장점 | 단점 | 추천 여부 |
| :--- | :--- | :--- | :---: |
| **Supabase (PostgreSQL + Realtime + Edge Functions)** | • 관계형 스키마(캘린더-일정-반복예외-테마) 및 날짜 범위 쿼리에 최적화<br>• WebSocket 기반 `postgres_changes` 실시간 구독<br>• DB Webhook → Edge Function → Android FCM 푸시 파이프라인 구성 용이<br>• 표준 SQL 마이그레이션 및 셀프 호스팅 가능 | • Android 오프라인 로컬 캐시(Room)와 델타 동기화 로직을 직접 구현해야 함 | **추천 (Primary)** |
| **Firebase (Firestore + Auth + Functions + FCM)** | • Android/JS SDK 내장 오프라인 캐시 및 자동 재동기화<br>• FCM과 동일 생태계로 연동 간편 | • NoSQL 구조상 반복 일정·범위 쿼리·조인이 불편<br>• 상시 연결 위젯 환경에서 Read 과금 예측이 어려움 | 대안 |

---

## 3. 전체 시스템 아키텍처

```
┌──────────────────────────────────┐       ┌──────────────────────────────────┐
│     Windows Desktop Widget       │       │     Android App & Home Widget    │
│   (Tauri v2: Rust + React/TS)    │       │  (Kotlin + Compose + Glance)     │
│                                  │       │                                  │
│  ┌────────────┐  ┌────────────┐  │       │  ┌────────────┐  ┌────────────┐  │
│  │  React UI  │  │ Win32 Hook │  │       │  │GlanceWidget│  │Compose App │  │
│  │(Transparent│  │(WorkerW /  │  │       │  │(RemoteViews│  │(Full Editor│  │
│  │  Grid/Memo)│  │ Click-thru)│  │       │  │  Provider) │  │ & Settings)│  │
│  └─────┬──────┘  └────────────┘  │       │  └─────┬──────┘  └─────┬──────┘  │
│        │                         │       │        │               │         │
│  ┌─────▼──────────────────────┐  │       │  ┌─────▼───────────────▼──────┐  │
│  │ Local Cache (SQLite/Store) │  │       │  │    Local Cache (Room DB)   │  │
│  └─────┬──────────────────────┘  │       │  └─────┬───────────────┬──────┘  │
└────────┼─────────────────────────┘       └────────┼───────────────┼─────────┘
         │ WebSocket (Supabase Realtime)            │ HTTPS REST    │ FCM Data Push
         │ & HTTPS REST                             │ (Delta Sync)  ▲ (Wake on Change)
         ▼                                          ▼               │
┌───────────────────────────────────────────────────────────────────┴─────────┐
│                         Supabase Backend (PostgreSQL)                       │
│                                                                             │
│  ┌──────────────┐   ┌──────────────────┐   ┌─────────────────────────────┐  │
│  │  Auth (JWT)  │   │  Postgres + RLS  │   │ Edge Function (push-sync)   │  │
│  └──────────────┘   │  - calendars     │   │  DB Trigger/Webhook ──► FCM │  │
│                     │  - events        │   └─────────────────────────────┘  │
│                     │  - preferences   │                                    │
│                     │  - device_tokens │                                    │
│                     └──────────────────┘                                    │
└─────────────────────────────────────────────────────────────────────────────┘
```

### 동기화 프로토콜 설계
1. **실시간 수신 (Windows & 포그라운드 Android)**
   - Supabase Realtime 채널(`postgres_changes`)을 구독(RLS로 본인 캘린더 + 공유받은 가족/공유 캘린더 변경 사항 모두 수신).
   - 변경 이벤트(`INSERT`, `UPDATE`) 수신 시 로컬 캐시 업데이트 후 UI 즉시 리렌더링.
2. **백그라운드 수신 (Android 위젯)**
   - DB 변경 발생 → PostgreSQL Trigger/Webhook → `push-sync-notify` Edge Function 호출 → 해당 `calendar_id`의 활성 멤버(`notify_on_change = true`)들의 Android `device_tokens`로 **FCM Silent Data Message** 팬아웃 전송.
   - Android `FirebaseMessagingService`가 깨어나 `updated_at > last_synced_at` 조건으로 델타 동기화 수행 후 `GlanceAppWidget.updateAll()` 호출.
   - 보조 안전망으로 `WorkManager`가 30분 주기(또는 네트워크 복구 시) 델타 동기화 실행.
3. **소프트 삭제, 충돌 해결 & 사진 TTL 정리**
   - 물리 삭제(`DELETE`) 대신 `deleted_at` 타임스탬프를 기록(Tombstone)하여 오프라인 기기도 삭제 내역을 동기화할 수 있게 함.
   - 동시 수정 시 `version` 증가 및 서버 기준 `updated_at`을 이용한 **Last-Write-Wins (LWW)** 적용.
   - 사진 첨부는 비공개 Supabase Storage(`calendar-media`)에 압축 저장하고, `event_attachments.expires_at` 만료 시 `cleanup-expired-attachments` Edge Function이 스토리지 객체 삭제 + DB Tombstone 처리.

---

## 4. 공통 DB 스키마 개요

상세 DDL은 [`supabase/migrations/0001_initial_schema.sql`](supabase/migrations/0001_initial_schema.sql) 및 [`supabase/migrations/0003_sharing_media_location_reminders.sql`](supabase/migrations/0003_sharing_media_location_reminders.sql)에 정의되어 있습니다.

- **`profiles`**: 공유 멤버 표시 및 작성자 이름/아바타 조회용 사용자 프로필 (`auth.users` 가입 시 트리거 자동 생성)
- **`calendars`**: 개인(`personal`), 가족(`family`), 공유(`shared`) 캘린더 그룹 (`kind`, 이름, 기본 색상, 표시 여부, 정렬 순서, `updated_at`, `deleted_at`)
- **`calendar_members`**: 캘린더별 공유 멤버십 및 멤버 개인 표시 설정 (`role`: `owner` | `editor` | `viewer`, `is_visible`, `color_override`, `sort_order`, `notify_on_change`)
- **`calendar_invitations`**: 이메일 또는 초대 링크 토큰 기반 캘린더 공유 초대 (`accept_calendar_invitation` RPC로 수락)
- **`events`**: 일정 및 날짜별 메모
  - 시간/종일 여부(`start_at`, `end_at`, `is_all_day`, `timezone`), 음력 여부(`is_lunar`)
  - 위치 정보(`location`, `location_address`, `location_lat`, `location_lng`, `location_url`) 및 알림(`reminder_minutes`)
  - 색상 오버라이드(`color_override`), 작성/수정자(`created_by`, `updated_by`)
  - 반복 일정: RFC 5545 `rrule` 문자열 + 제외 날짜(`exdates`) + 단일 회차 수정 예외(`recurrence_id`, `original_start_at`)
  - 동기화 메타: `version`, `created_at`, `updated_at`, `deleted_at`
- **`calendar_day_highlights`**: DesktopCal 스타일 날짜 칸 배경색 동기화 (`calendar_id`, `date_key`, `bg_color`)
- **`event_attachments`**: 비공개 Supabase Storage(`calendar-media`) 사진(`expires_at` 자동 만료) 및 Google Photos/Drive 링크 첨부
- **`user_preferences`**: 공통 테마 및 위젯 설정 (`theme_mode`, `accent_color`, `opacity`, `first_day_of_week`, `show_lunar`, `show_holidays`, `photo_retention_days`, `widget_layout`)
- **`device_tokens`**: Android FCM 푸시 알림용 디바이스 토큰 관리

---

## 5. 확정된 설계 결정 사항 (Confirmed Decisions)

1. **백엔드 / DB**: **Supabase** (PostgreSQL + RLS + Realtime + Storage + Edge Functions + FCM)
2. **Windows 위젯 프레임워크**: **Tauri v2 (Rust + React/TypeScript)**
3. **일정/메모 기능 범위**: **풀 스펙 캘린더** (시간 단위 일정, 반복 `RRULE` + 단일 회차 예외, 알림 `reminder_minutes`, 음력/공휴일 기반, DesktopCal 날짜 칸 배경색 `calendar_day_highlights`, 위치/지도 앱 바로 열기)
4. **인증(Auth) 방식**: **이메일/비밀번호 + Google OAuth** (Supabase Auth)
5. **공유 및 미디어**: **개인/가족/공유 캘린더 분리**(`calendars.kind`, `profiles`, `calendar_members`, `calendar_invitations`), `owner`/`editor`/`viewer` 권한, 사진/Google Photos·Drive 첨부(`event_attachments` + 비공개 Supabase Storage + `expires_at` 자동 만료 정리)
6. **구현 우선순위**:
   - **Phase 1**: 스키마·공유 로직·개발 환경 정비
   - **Phase 2**: 데스크톱 풀 스펙 UI + 로컬 알림
   - **Phase 3**: Supabase 실시간 공유 동기화 + 사진/링크 첨부
   - **Phase 4**: Windows Tauri 패키징 & Android 홈 위젯/FCM 완성
