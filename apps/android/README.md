# Android Home Widget & Companion App (`apps/android`)

Android 홈 화면 위젯과 일정/테마 관리용 컴패니언 앱입니다.

## 예정 기술 스택
- **Home Screen Widget**: Kotlin + **Jetpack Glance** (`GlanceAppWidget` / `GlanceAppWidgetReceiver`)
- **Companion App**: **Jetpack Compose** + Material 3
- **Local Cache**: **Room** (SQLite, Offline-first 렌더링)
- **Background Sync**: **FCM Silent Data Push** + **WorkManager** 델타 동기화 (`updated_at > last_synced_at`)
