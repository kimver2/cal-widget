# CalWidget Supabase 백엔드 배포 가이드

## 1. 환경 변수 설정 (`apps/desktop-windows/.env`)

```env
VITE_SUPABASE_URL=https://<PROJECT_REF>.supabase.co
VITE_SUPABASE_ANON_KEY=<SUPABASE_ANON_KEY>
```

> `.env` 파일은 절대 Git에 커밋하지 마세요.

---

## 2. 데이터베이스 마이그레이션 적용 순서

Supabase CLI 또는 SQL Editor에서 아래 순서대로 마이그레이션을 적용합니다.

1. `supabase/migrations/0001_initial_schema.sql`
2. `supabase/migrations/0002_push_sync_triggers.sql`
3. `supabase/migrations/0003_sharing_media_location_reminders.sql`
4. `supabase/migrations/0004_security_hardening_and_indexes.sql`

```bash
supabase link --project-ref <PROJECT_REF>
supabase db push
```

---

## 3. Edge Functions 배포 및 시크릿 설정

### 함수 배포
```bash
supabase functions deploy push-sync-notify --no-verify-jwt
supabase functions deploy cleanup-expired-attachments --no-verify-jwt
```

### Edge Function 시크릿
```bash
supabase secrets set \
  FCM_PROJECT_ID=<FIREBASE_PROJECT_ID> \
  FCM_SERVICE_ACCOUNT_JSON='<SERVICE_ACCOUNT_JSON>' \
  CALWIDGET_INTERNAL_SECRET=<RANDOM_32BYTE_HEX>
```

---

## 4. `pg_net` DB 설정 (푸시 동기화 트리거 연동)

SQL Editor에서 아래 설정을 등록하면 일정·멤버·하이라이트·첨부 변경 시 `push-sync-notify`가 호출됩니다.

```sql
alter database postgres set app.settings.push_sync_url = 'https://<PROJECT_REF>.supabase.co/functions/v1/push-sync-notify';
alter database postgres set app.settings.push_sync_secret = '<CALWIDGET_INTERNAL_SECRET>';
```

---

## 5. 만료 사진 첨부 일일 정리 스케줄 (`cleanup-expired-attachments`)

`pg_cron` + `pg_net` 또는 외부 스케줄러(GitHub Actions 등)에서 매일 1회 `POST` 호출을 설정합니다.

```bash
curl -X POST "https://<PROJECT_REF>.supabase.co/functions/v1/cleanup-expired-attachments" \
  -H "x-calwidget-internal-secret: <CALWIDGET_INTERNAL_SECRET>" \
  -H "Content-Type: application/json"
```

---

## 6. Auth (Google OAuth) 설정

Supabase Dashboard → **Authentication → Providers → Google**에서 Client ID/Secret을 등록하고, Redirect URL에 데스크톱/웹 오리진(예: `http://localhost:1420`)을 추가합니다.
