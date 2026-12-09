---
name: cal-verify
description: >-
  Use this skill after editing TypeScript, React, Tauri/Rust, or Android Kotlin code
  in the CalWidget repository to run shared unit tests, TypeScript typechecking,
  desktop UI build, and platform-specific checks, and to analyze failures.
---

# CalWidget 변경 검증 (`cal-verify`)

코드 수정 후 아래 순서대로 검증을 수행하고, 실패 시 원인을 분석해 보고합니다.

## 검증 절차

1. **공유 패키지 단위 테스트 (항상 실행)**
   - `npm test` 실행 (`@cal-widget/shared`의 Node 내장 테스트 러너 사용 — `node_modules` 미설치 상태에서도 동작).

2. **TypeScript 타입체크 및 데스크톱 UI 빌드**
   - 먼저 루트 `node_modules` 존재 여부를 확인합니다 (`test -d node_modules`).
   - `node_modules`가 존재하면 아래 명령을 실행합니다:
     - `npm run typecheck`
     - `npm run build:desktop-ui`
   - `node_modules`가 없으면 임의로 `npm install`을 실행하지 말고(`AGENTS.md` 의존성 규칙 준수), `node_modules` 미설치로 `tsc`/`vite` 검증이 건너뛰어졌음을 사용자에게 안내합니다.

3. **Rust / Tauri 레이어 (`apps/desktop-windows/src-tauri/` 변경 시)**
   - `command -v cargo`로 Rust 툴체인 존재 여부를 확인한 뒤 가능하면 아래를 실행합니다:
     - `cargo check --manifest-path apps/desktop-windows/src-tauri/Cargo.toml`
   - macOS 환경에서는 Win32 전용 코드(`#[cfg(windows)]`)가 컴파일되지 않으므로, 해당 조건부 컴파일 경계 및 플랫폼 제약을 결과에 명시합니다.

4. **Android 레이어 (`apps/android/` 변경 시)**
   - `apps/android/gradlew` 또는 시스템 `gradle` 존재 여부를 먼저 확인한 뒤 가능하면 컴파일/테스트를 실행합니다.
   - 래퍼나 Android SDK가 없는 환경이면 실행 불가 사유를 명확히 보고하고, Kotlin 직렬화(`@SerialName`)·Room 애노테이션·import 정합성을 정적으로 점검합니다.

5. **결과 보고 형식**
   - **통과 / 실패 / 건너뜀(사유 포함)** 을 구분해 보고합니다.
   - 실패 시 핵심 에러 로그와 근본 원인을 요약합니다.
