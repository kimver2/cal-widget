# CalWidget

Windows 바탕화면 고정/투명 위젯(DesktopCal 스타일)과 Android 홈 화면 위젯을 실시간 DB로 동기화하는 크로스 플랫폼 캘린더 모노레포입니다.

자세한 아키텍처, 기술 스택 비교, 동기화 프로토콜 및 사전 확인 사항은 [DESIGN.md](./DESIGN.md)를 참고하세요.

## 레포지토리 구조

```text
cal-widget/
├── DESIGN.md                        # 아키텍처, 기술 스택, 동기화 설계 및 결정 사항
├── packages/
│   └── shared/                      # 공통 TypeScript 도메인 모델 및 동기화 헬퍼
├── apps/
│   ├── desktop-windows/             # Windows 바탕화면 위젯 (Tauri v2 + React/TS)
│   └── android/                     # Android 홈 위젯 & 컴패니언 앱 (Kotlin + Glance + Compose)
└── supabase/
    ├── config.toml
    ├── migrations/                  # PostgreSQL 공통 DB 스키마 & RLS
    └── functions/                   # Android FCM 무음 푸시용 Edge Function
```
