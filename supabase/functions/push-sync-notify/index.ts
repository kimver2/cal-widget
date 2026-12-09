// Supabase Edge Function: push-sync-notify
// Triggered by pg_net / Database Webhook on calendars, events, or user_preferences changes.
// Looks up registered Android FCM tokens for the user and dispatches a silent data push
// so the Android Jetpack Glance home widget refreshes in the background.

import { createClient } from 'https://esm.sh/@supabase/supabase-js@2.49.1';

export interface WebhookPayload {
  type: 'INSERT' | 'UPDATE' | 'DELETE';
  table: string;
  schema: string;
  record: { user_id?: string; updated_at?: string } | null;
  old_record: { user_id?: string } | null;
}

async function sendFcmSilentPush(
  fcmToken: string,
  fcmProjectId: string,
  fcmAccessToken: string,
  data: Record<string, string>
): Promise<boolean> {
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
  return res.ok;
}

export async function handlePushSyncNotify(payload: WebhookPayload): Promise<Response> {
  const userId = payload.record?.user_id ?? payload.old_record?.user_id;
  if (!userId) {
    return new Response(JSON.stringify({ ignored: true, reason: 'missing user_id' }), {
      status: 200,
      headers: { 'content-type': 'application/json' },
    });
  }

  const supabaseUrl = Deno.env.get('SUPABASE_URL');
  const serviceRoleKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY');
  const fcmProjectId = Deno.env.get('FCM_PROJECT_ID');
  const fcmAccessToken = Deno.env.get('FCM_OAUTH_ACCESS_TOKEN');

  if (!supabaseUrl || !serviceRoleKey) {
    return new Response(JSON.stringify({ error: 'Missing Supabase service credentials' }), {
      status: 500,
      headers: { 'content-type': 'application/json' },
    });
  }

  const supabase = createClient(supabaseUrl, serviceRoleKey);
  const { data: tokens, error } = await supabase
    .from('device_tokens')
    .select('fcm_token')
    .eq('user_id', userId)
    .eq('platform', 'android');

  if (error) {
    return new Response(JSON.stringify({ error: error.message }), {
      status: 500,
      headers: { 'content-type': 'application/json' },
    });
  }

  const tokenList = (tokens ?? []).map((t) => t.fcm_token as string);
  let delivered = 0;

  if (fcmProjectId && fcmAccessToken && tokenList.length > 0) {
    const results = await Promise.all(
      tokenList.map((token) =>
        sendFcmSilentPush(token, fcmProjectId, fcmAccessToken, {
          type: 'CAL_SYNC',
          table: payload.table,
          event_type: payload.type,
          updated_at: payload.record?.updated_at ?? new Date().toISOString(),
        })
      )
    );
    delivered = results.filter(Boolean).length;
  }

  return new Response(
    JSON.stringify({
      ok: true,
      userId,
      table: payload.table,
      tokensFound: tokenList.length,
      delivered,
    }),
    { status: 200, headers: { 'content-type': 'application/json' } }
  );
}

// @ts-ignore Deno.serve runtime entrypoint
if (typeof Deno !== 'undefined' && typeof Deno.serve === 'function') {
  // @ts-ignore Deno.serve
  Deno.serve(async (req: Request) => {
    if (req.method !== 'POST') {
      return new Response('Method Not Allowed', { status: 405 });
    }
    const payload = (await req.json()) as WebhookPayload;
    return handlePushSyncNotify(payload);
  });
}
