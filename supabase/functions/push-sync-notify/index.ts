// Supabase Edge Function: push-sync-notify
// Triggered by pg_net / Database Webhook on calendars, calendar_members, events,
// calendar_day_highlights, event_attachments, or user_preferences changes.

import { createClient } from 'https://esm.sh/@supabase/supabase-js@2.49.1';

export interface WebhookPayload {
  type: 'INSERT' | 'UPDATE' | 'DELETE';
  table: string;
  schema: string;
  record: { id?: string; calendar_id?: string; user_id?: string; updated_at?: string } | null;
  old_record: { id?: string; calendar_id?: string; user_id?: string } | null;
}

interface FcmServiceAccount {
  project_id: string;
  client_email: string;
  private_key: string;
  token_uri?: string;
}

let cachedFcmToken: { token: string; expiresAtMs: number } | null = null;

function timingSafeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function isAuthorizedRequest(req: Request): boolean {
  const internalSecret = Deno.env.get('INTERNAL_WEBHOOK_SECRET') ?? '';
  const serviceRoleKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY') ?? '';
  const providedSecret = req.headers.get('x-calwidget-internal-secret') ?? '';
  const authHeader = req.headers.get('authorization') ?? '';
  const bearerToken = authHeader.toLowerCase().startsWith('bearer ')
    ? authHeader.slice(7).trim()
    : '';

  if (internalSecret && providedSecret && timingSafeEqual(providedSecret, internalSecret)) {
    return true;
  }
  if (serviceRoleKey && bearerToken && timingSafeEqual(bearerToken, serviceRoleKey)) {
    return true;
  }
  return false;
}

function base64UrlEncode(input: Uint8Array | string): string {
  const bytes = typeof input === 'string' ? new TextEncoder().encode(input) : input;
  let binary = '';
  for (const b of bytes) {
    binary += String.fromCharCode(b);
  }
  return btoa(binary).replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
}

function pemToPkcs8(pem: string): ArrayBuffer {
  const clean = pem
    .replace(/-----BEGIN PRIVATE KEY-----/g, '')
    .replace(/-----END PRIVATE KEY-----/g, '')
    .replace(/\s+/g, '');
  const binary = atob(clean);
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) {
    bytes[i] = binary.charCodeAt(i);
  }
  return bytes.buffer;
}

async function getFcmAuthContext(): Promise<{ projectId: string; accessToken: string } | null> {
  const serviceAccountRaw = Deno.env.get('FCM_SERVICE_ACCOUNT_JSON');
  if (serviceAccountRaw) {
    const sa = JSON.parse(serviceAccountRaw) as FcmServiceAccount;
    const nowMs = Date.now();
    if (cachedFcmToken && cachedFcmToken.expiresAtMs - 300_000 > nowMs) {
      return { projectId: sa.project_id, accessToken: cachedFcmToken.token };
    }

    const nowSec = Math.floor(nowMs / 1000);
    const header = base64UrlEncode(JSON.stringify({ alg: 'RS256', typ: 'JWT' }));
    const claimSet = base64UrlEncode(
      JSON.stringify({
        iss: sa.client_email,
        scope: 'https://www.googleapis.com/auth/firebase.messaging',
        aud: sa.token_uri ?? 'https://oauth2.googleapis.com/token',
        iat: nowSec,
        exp: nowSec + 3600,
      })
    );
    const signingInput = `${header}.${claimSet}`;
    const cryptoKey = await crypto.subtle.importKey(
      'pkcs8',
      pemToPkcs8(sa.private_key),
      { name: 'RSASSA-PKCS1-v1_5', hash: 'SHA-256' },
      false,
      ['sign']
    );
    const sig = await crypto.subtle.sign(
      'RSASSA-PKCS1-v1_5',
      cryptoKey,
      new TextEncoder().encode(signingInput)
    );
    const assertion = `${signingInput}.${base64UrlEncode(new Uint8Array(sig))}`;

    const tokenRes = await fetch(sa.token_uri ?? 'https://oauth2.googleapis.com/token', {
      method: 'POST',
      headers: { 'Content-Type': 'application/x-www-form-urlencoded' },
      body: new URLSearchParams({
        grant_type: 'urn:ietf:params:oauth:grant-type:jwt-bearer',
        assertion,
      }),
    });
    if (!tokenRes.ok) {
      throw new Error(`FCM OAuth token exchange failed: ${tokenRes.status}`);
    }
    const tokenJson = (await tokenRes.json()) as { access_token: string; expires_in?: number };
    cachedFcmToken = {
      token: tokenJson.access_token,
      expiresAtMs: nowMs + (tokenJson.expires_in ?? 3600) * 1000,
    };
    return { projectId: sa.project_id, accessToken: cachedFcmToken.token };
  }

  const projectId = Deno.env.get('FCM_PROJECT_ID');
  const accessToken = Deno.env.get('FCM_OAUTH_ACCESS_TOKEN');
  if (projectId && accessToken) {
    return { projectId, accessToken };
  }
  return null;
}

async function sendFcmSilentPush(
  fcmToken: string,
  fcmProjectId: string,
  fcmAccessToken: string,
  data: Record<string, string>
): Promise<{ ok: boolean; unregistered: boolean }> {
  const endpoint = `https://fcm.googleapis.com/v1/projects/${fcmProjectId}/messages:send`;
  const res = await fetch(endpoint, {
    method: 'POST',
    headers: {
      Authorization: `Bearer ${fcmAccessToken}`,
      'Content-Type': 'application/json',
    },
    body: JSON.stringify({
      message: {
        token: fcmToken,
        android: { priority: 'HIGH' },
        data,
      },
    }),
  });
  if (res.ok) return { ok: true, unregistered: false };
  const errText = await res.text().catch(() => '');
  const unregistered =
    res.status === 404 ||
    errText.includes('UNREGISTERED') ||
    errText.includes('INVALID_ARGUMENT');
  return { ok: false, unregistered };
}

export async function handlePushSyncNotify(payload: WebhookPayload): Promise<Response> {
  const supabaseUrl = Deno.env.get('SUPABASE_URL');
  const serviceRoleKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY');

  if (!supabaseUrl || !serviceRoleKey) {
    return new Response(JSON.stringify({ error: 'Missing Supabase service credentials' }), {
      status: 500,
      headers: { 'content-type': 'application/json' },
    });
  }

  const supabase = createClient(supabaseUrl, serviceRoleKey);
  const calendarId =
    payload.table === 'calendars'
      ? (payload.record?.id ?? payload.old_record?.id)
      : (payload.record?.calendar_id ?? payload.old_record?.calendar_id);

  const targetUserIdSet = new Set<string>();
  const directUserId = payload.record?.user_id ?? payload.old_record?.user_id;

  if (payload.table === 'calendar_members' || payload.table === 'user_preferences') {
    if (directUserId) targetUserIdSet.add(directUserId);
  } else if (calendarId) {
    const { data: members, error: membersError } = await supabase
      .from('calendar_members')
      .select('user_id')
      .eq('calendar_id', calendarId)
      .is('deleted_at', null)
      .eq('notify_on_change', true);

    if (membersError) {
      return new Response(JSON.stringify({ error: membersError.message }), {
        status: 500,
        headers: { 'content-type': 'application/json' },
      });
    }

    for (const m of members ?? []) {
      if (m.user_id) targetUserIdSet.add(m.user_id as string);
    }
  } else if (directUserId) {
    targetUserIdSet.add(directUserId);
  }

  const targetUserIds = Array.from(targetUserIdSet);
  if (targetUserIds.length === 0) {
    return new Response(JSON.stringify({ ok: true }), {
      status: 200,
      headers: { 'content-type': 'application/json' },
    });
  }

  const { data: tokens, error } = await supabase
    .from('device_tokens')
    .select('fcm_token')
    .in('user_id', targetUserIds)
    .eq('platform', 'android');

  if (error) {
    return new Response(JSON.stringify({ error: error.message }), {
      status: 500,
      headers: { 'content-type': 'application/json' },
    });
  }

  const tokenList = Array.from(new Set((tokens ?? []).map((t) => t.fcm_token as string)));
  const fcmAuth = await getFcmAuthContext();

  if (fcmAuth && tokenList.length > 0) {
    const results = await Promise.all(
      tokenList.map(async (token) => ({
        token,
        ...(await sendFcmSilentPush(token, fcmAuth.projectId, fcmAuth.accessToken, {
          type: 'CAL_SYNC',
          table: payload.table,
          event_type: payload.type,
          calendar_id: calendarId ?? '',
          updated_at: payload.record?.updated_at ?? new Date().toISOString(),
        })),
      }))
    );

    const invalidTokens = results.filter((r) => r.unregistered).map((r) => r.token);
    if (invalidTokens.length > 0) {
      await supabase.from('device_tokens').delete().in('fcm_token', invalidTokens);
    }
  }

  return new Response(JSON.stringify({ ok: true }), {
    status: 200,
    headers: { 'content-type': 'application/json' },
  });
}

// @ts-ignore Deno.serve runtime entrypoint
if (typeof Deno !== 'undefined' && typeof Deno.serve === 'function') {
  // @ts-ignore Deno.serve
  Deno.serve(async (req: Request) => {
    if (req.method !== 'POST') {
      return new Response('Method Not Allowed', { status: 405 });
    }
    if (!isAuthorizedRequest(req)) {
      return new Response('Unauthorized', { status: 401 });
    }
    const payload = (await req.json()) as WebhookPayload;
    return handlePushSyncNotify(payload);
  });
}
