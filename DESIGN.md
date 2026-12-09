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
   - Supabase Realtime 채널(`postgres_changes`)을 `user_id` 필터로 구독.
   - 변경 이벤트(`INSERT`, `UPDATE`) 수신 시 로컬 캐시 업데이트 후 UI 즉시 리렌더링.
2. **백그라운드 수신 (Android 위젯)**
   - DB 변경 발생 → PostgreSQL Trigger/Webhook → `push-sync-notify` Edge Function 호출 → 사용자의 Android `device_tokens`로 **FCM Silent Data Message** 전송.
   - Android `FirebaseMessagingService`가 깨어나 `updated_at > last_synced_at` 조건으로 델타 동기화 수행 후 `GlanceAppWidget.updateAll()` 호출.
   - 보조 안전망으로 `WorkManager`가 30분 주기(또는 네트워크 복구 시) 델타 동기화 실행.
3. **소프트 삭제 & 충돌 해결**
   - 물리 삭제(`DELETE`) 대신 `deleted_at` 타임스탬프를 기록(Tombstone)하여 오프라인 기기도 삭제 내역을 동기화할 수 있게 함.
   - 동시 수정 시 `version` 증가 및 서버 기준 `updated_at`을 이용한 **Last-Write-Wins (LWW)** 적용.

---

## 4. 공통 DB 스키마 개요

상세 DDL은 [`supabase/migrations/0001_initial_schema.sql`](supabase/migrations/0001_initial_schema.sql)에 정의되어 있습니다.

- **`calendars`**: 사용자별 캘린더 그룹 (이름, 기본 색상, 표시 여부, 정렬 순서, `updated_at`, `deleted_at`)
- **`events`**: 일정 및 날짜별 메모
  - 시간/종일 여부(`start_at`, `end_at`, `is_all_day`, `timezone`)
  - 색상 오버라이드(`color_override`)
  - 반복 일정: RFC 5545 `rrule` 문자열 + 제외 날짜(`exdates`) + 단일 회차 수정 예외(`recurrence_id`, `original_start_at`)
  - 동기화 메타: `version`, `created_at`, `updated_at`, `deleted_at`
- **`user_preferences`**: 공통 테마 및 위젯 설정
  - `theme_mode` (`dark` | `light` | `transparent`), `accent_color`, `opacity`, `first_day_of_week`, `show_lunar`(음력 표시), `widget_layout` (JSONB)
- **`device_tokens`**: Android FCM 푸시 알림용 디바이스 토큰 관리

---

## 5. 구현 전 사용자 확인 필요 사항 (Decision Points)

본격적인 구현에 앞서 아래 4가지 핵심 선택 사항에 대한 확정이 필요합니다:

1. **백엔드 / DB 선택**
   - **추천안**: **Supabase** (PostgreSQL + Realtime + Edge Functions + FCM)
   - **대안**: Firebase Firestore (Android 오프라인 동기화 SDK가 기본 제공되나 관계형/반복 일정 쿼리 및 상시 연결 비용 불리)
2. **Windows 위젯 프레임워크 선택**
   - **추천안**: **Tauri v2 (Rust + React/TypeScript)** (저메모리 상주 + Win32 API 제어 + 공유 타입)
   - **대안**: C# / WPF (.NET 8) (네이티브 Win32 제어는 가장 직관적이나 TS 코드 공유 불가)
3. **일정/메모 데이터 모델 범위**
   - DesktopCal처럼 **"날짜 칸에 바로 쓰는 간단한 메모"** 위주인지, Google Calendar처럼 **"시간 단위 일정 + 알림 + 반복(RRULE)"**까지 풀 스펙으로 지원할지 여부
   - **추천안**: 공통 `events` 테이블에 `is_all_day = true`인 메모와 시간 지정 일정을 통합 관리 (초기 UI는 날짜별 빠른 메모 중심으로 단순화, 이후 확장 가능)
4. **인증(Auth) 방식**
   - **추천안**: 이메일/비밀번호 + Google OAuth (Supabase Auth) — Windows와 Android 간 계정 연동이 가장 간편함.
