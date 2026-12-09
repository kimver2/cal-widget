# Android Home Widget & Companion App (`apps/android`)

Android 홈 화면 위젯(Jetpack Glance)과 일정·캘린더 관리용 컴패니언 앱(Jetpack Compose + Material 3)입니다.

## 기술 스택
- **Home Screen Widget**: Kotlin + **Jetpack Glance** (`SizeMode.Responsive`, 위젯 내 완료 토글 `ToggleEventCompleteAction` & 새로고침 `RefreshWidgetAction`)
- **Companion App**: **Jetpack Compose** + Material 3 (`enableEdgeToEdge()`, `WindowInsets.safeDrawing`)
- **Local Cache**: **Room** (SQLite v3: `calendars`, `events`, LWW + Tombstone 오프라인 우선 렌더링)
- **Background Sync**: **FCM Silent Data Push** (`CalMessagingService`) + **WorkManager** (`SyncWorker`)

## 빌드 및 실행 방법

1. **Supabase 설정 (`apps/android/gradle.properties`)**
   ```properties
   SUPABASE_URL=https://<PROJECT_REF>.supabase.co
   SUPABASE_ANON_KEY=<SUPABASE_ANON_KEY>
   ```
2. **Firebase FCM 설정**
   - Firebase 콘솔에서 Android 앱(`com.calwidget`)을 등록하고 `google-services.json`을 `apps/android/app/` 아래에 배치합니다.
   - `apps/android/build.gradle.kts`에 `com.google.gms.google-services` 플러그인을 연결한 뒤 Android Studio에서 Sync & Run 하세요.
3. **홈 위젯 추가**
   - 앱 설치 후 Android 홈 화면 길게 누르기 → 위젯 → **CalWidget** 추가 (크기 조절에 따라 미니 주간 캘린더 + 일정 목록 자동 전환).
