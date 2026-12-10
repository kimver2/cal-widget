# Project Rules: Model Routing & Workflow

이 프로젝트(`CalWidget`)에서 작업을 수행할 때는 작업의 복잡도와 성격에 따라 모델을 효율적으로 분배합니다.

## 1. 작업별 모델 사용 원칙

> `Orchestrator` 모드(`Planner` + `Executor`)로 실행 중인 경우, `Planner`가 분석·설계를 담당하고 `Executor`가 구현·실행을 담당하므로 불필요한 중복 위임 없이 각 역할대로 수행합니다.

### 고성능 모델 사용 (`Planner` / `Model: "pro"`)
다음과 같은 **코드 분석·아키텍처 설계·고난도 판단** 작업에는 고성능 추론 모델을 사용합니다.
- 코드베이스 전반의 구조 분석, 의존성 추적, 병목/버그 근본 원인 분석
- 아키텍처 설계, DB 스키마 및 RLS 정책 설계, 동기화 프로토콜/충돌 해결(LWW, Tombstone, RRULE) 설계
- Win32 API(`HWND_BOTTOM`, `WorkerW`, Click-through) 및 Android 백그라운드(FCM/WorkManager/Glance) 설계 및 보안 검토
- 서브에이전트로 위임해야 하는 경우 `invoke_subagent` 호출 시 `Model: "pro"`를 지정합니다.

### 효율성 중심 모델 사용 (`Executor` / `Model: "flash"` · `"flash_lite"`)
다음과 같은 **단순 코드 작성·반복 구현** 작업은 경량/효율 모델을 우선 사용합니다.
- 설계가 확정된 상태에서의 단순 UI 컴포넌트, DTO/타입, 보일러플레이트 코드 작성
- 단순 CRUD, 설정 파일 수정, 주석/문서 정리, 반복적인 테스트 케이스 추가
- 소규모/단일 작업은 `Executor`가 직접 처리하고, 독립 컨텍스트나 병렬 처리가 필요한 대량 단순 작업만 `invoke_subagent` (`TypeName: "self"`, `Model: "flash"` 또는 `"flash_lite"`)로 위임합니다.

## 2. 핵심 개발 및 아키텍처 불변 규칙

- **언어**: 모든 답변, 코드 설명, 문서 정리는 한국어로 작성합니다.
- **소프트 삭제(Tombstone) 및 충돌 해결(LWW)**:
  - `calendars`, `events` 레코드는 물리 `DELETE` 대신 `deleted_at` 타임스탬프를 기록하는 소프트 삭제를 유지합니다.
  - 동시 수정 충돌 해결은 `version` 증가 및 서버 기준 `updated_at` 기반 Last-Write-Wins(LWW) 규칙을 유지합니다.
- **크로스 플랫폼 스키마 일관성**:
  - DB 스키마(`supabase/migrations/*.sql`), 공유 타입(`packages/shared/src/types.ts`), Windows 클라이언트(`apps/desktop-windows`), Android Room Entity(`apps/android/.../EventEntity.kt`) 간 컬럼명(`snake_case` ↔ `@SerialName`)과 타입 일관성을 유지합니다.
- **의존성 및 변경 검증**:
  - 새로운 외부 라이브러리나 패키지를 설치하기 전에 반드시 사용자에게 먼저 확인받습니다.
  - 코드 변경 후에는 `cal-verify` 스킬 절차에 따라 관련 테스트(`npm test`)와 타입체크(`npm run typecheck`) 등으로 검증합니다.

## 3. 자동 배포 및 CI/CD 운영 원칙

- 사용자가 별도로 보류를 요청하지 않는 한, 기능 추가·수정 및 `cal-verify` 검증을 마친 뒤 **커밋 → `git push` → GitHub Actions 자동 빌드/배포 확인**까지 자동으로 완료합니다.
- `main` 브랜치 푸시 시 `.github/workflows/build.yml`이 Windows(`.exe`/`.msi`) 및 Android(`.apk`) 아티팩트를 자동 빌드합니다.
- **빌드 성공 시 로컬 설치 파일 및 Google Drive 자동 업데이트**: `.github/workflows/build.yml` 빌드가 성공하면, 최신 아티팩트(`calwidget-windows-portable`의 무설치 바로 실행 파일 `CalWidget.exe`, `calwidget-android-apk`의 `.apk`)를 `gh run download`로 내려받아 프로젝트 루트 폴더의 파일을 항상 최신본으로 덮어쓰고, Google Drive 공유 폴더(`https://drive.google.com/drive/folders/1Btr6UZ8mebgRLHjPxT53AE3y2ojNlQtr`, 폴더 ID `1Btr6UZ8mebgRLHjPxT53AE3y2ojNlQtr`)의 동일 파일도 `gdrive mutate update`(미존재 시 `gdrive mutate upload --parent`)로 최신본으로 업데이트합니다. (단, `.exe`/`.msi`/`.apk` 파일은 Git에 커밋하지 않고 `.gitignore`로 제외를 유지합니다.)
- `supabase/**` 경로가 변경되면 `.github/workflows/deploy-supabase.yml`이 Edge Functions(`push-sync-notify`, `cleanup-expired-attachments`) 및 DB 마이그레이션(`SUPABASE_DB_PASSWORD` 시크릿 설정 시)을 자동 배포합니다.
- `supabase/**`, 공유 헬퍼, 인증·보안 관련 코드를 변경할 때는 배포 전 `cal-security-review` 체크리스트를 함께 점검합니다.
- `.env`, `google-services.json`, 서비스 계정 JSON, Access Token 등 비밀정보는 절대 커밋하거나 로그에 출력하지 않습니다.

## 4. 프로젝트 참고 문서
- 전체 아키텍처, 기술 스택, 동기화 설계 및 결정 사항: `DESIGN.md`
- 레포지토리 구조: `README.md` (`packages/shared`, `apps/desktop-windows`, `apps/android`, `supabase`)
