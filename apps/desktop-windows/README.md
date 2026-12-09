# Windows Desktop Widget (`apps/desktop-windows`)

DesktopCal 스타일의 Windows 바탕화면 고정/투명 캘린더 위젯 애플리케이션입니다.

## 예정 기술 스택
- **Shell / Win32 Layer**: Tauri v2 (Rust + `windows-rs`)
  - `HWND_BOTTOM` + `WM_WINDOWPOSCHANGING` / `WorkerW` 바탕화면 레이어 고정
  - `WS_EX_TOOLWINDOW | WS_EX_NOACTIVATE` (`Win+D` 시에도 유지)
  - `WS_EX_TRANSPARENT` 잠금(Click-through) 모드 & 시스템 트레이 제어
- **UI**: React + TypeScript + Tailwind CSS (`@cal-widget/shared` 타입 공유)
- **Sync**: `@supabase/supabase-js` Realtime (`postgres_changes`) + 로컬 캐시
