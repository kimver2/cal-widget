# Windows Desktop Widget (`apps/desktop-windows`)

DesktopCal 스타일의 Windows 바탕화면 고정/투명 캘린더 위젯 애플리케이션입니다.

## 기술 스택
- **Shell / Win32 Layer**: Tauri v2 (Rust + `windows-rs`)
  - `HWND_BOTTOM` + `WM_WINDOWPOSCHANGING` / `Progman` 바탕화면 레이어 고정 (`Win+D` 시에도 유지)
  - `WS_EX_TRANSPARENT` 잠금(Click-through) 모드 & 시스템 트레이 잠금 해제 동기화
- **UI**: React + TypeScript (`@cal-widget/shared` 타입·동기화·음력/공휴일 로직 공유)
- **Sync**: `@supabase/supabase-js` Realtime (`postgres_changes`) + 로컬 캐시 + 비공개 Storage(`calendar-media`)

## 로컬 실행 및 Windows 패키징

### 1. 환경 변수 설정 (`apps/desktop-windows/.env`)
```env
VITE_SUPABASE_URL=https://<PROJECT_REF>.supabase.co
VITE_SUPABASE_ANON_KEY=<SUPABASE_ANON_KEY>
```

### 2. UI 개발 서버 및 Tauri 데스크톱 실행
```bash
# 브라우저 미리보기
npm run dev --workspace=@cal-widget/desktop-windows

# Windows Tauri 앱 실행 (Rust + WebView2 필요)
npm run tauri dev --workspace=@cal-widget/desktop-windows
```

### 3. Windows 인스톨러 빌드 (NSIS / MSI)
Windows 환경에서 Rust 툴체인(`cargo`)이 설치된 상태로 실행합니다:
```bash
npm run tauri build --workspace=@cal-widget/desktop-windows
```
빌드 결과물은 `apps/desktop-windows/src-tauri/target/release/bundle/` 아래 `.exe`(NSIS) 및 `.msi` 파일로 생성됩니다.

### 4. 잠금(클릭 투과) 해제 방법
- 위젯의 **🔒 잠금** 버튼을 켜면 마우스 클릭이 바탕화면으로 통과합니다.
- 잠금 해제는 **Windows 시스템 트레이 아이콘 우클릭 → `클릭 투과 잠금 해제`** 를 선택하면 즉시 해제되며 UI 상태도 함께 동기화됩니다.
