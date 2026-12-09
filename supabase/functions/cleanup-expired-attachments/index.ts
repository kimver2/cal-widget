// Supabase Edge Function: cleanup-expired-attachments
// Intended to be triggered daily via Supabase Cron / pg_cron (POST only).
// Removes expired or already soft-deleted photo files from private 'calendar-media'
// storage and marks expired event_attachments rows as soft-deleted (Tombstone).

import { createClient } from 'https://esm.sh/@supabase/supabase-js@2.49.1';

function timingSafeEqual(a: string, b: string): boolean {
  if (a.length !== b.length) return false;
  let diff = 0;
  for (let i = 0; i < a.length; i++) {
    diff |= a.charCodeAt(i) ^ b.charCodeAt(i);
  }
  return diff === 0;
}

function isAuthorizedRequest(req: Request): boolean {
  const internalSecret = Deno.env.get('INTERNAL_CRON_SECRET') ?? '';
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

export async function handleCleanupExpiredAttachments(): Promise<Response> {
  const supabaseUrl = Deno.env.get('SUPABASE_URL');
  const serviceRoleKey = Deno.env.get('SUPABASE_SERVICE_ROLE_KEY');

  if (!supabaseUrl || !serviceRoleKey) {
    return new Response(JSON.stringify({ error: 'Missing Supabase service credentials' }), {
      status: 500,
      headers: { 'content-type': 'application/json' },
    });
  }

  const supabase = createClient(supabaseUrl, serviceRoleKey);
  const nowIso = new Date().toISOString();
  let totalCleaned = 0;
  let totalStorageRemoved = 0;

  // 1. Expire active photo attachments past expires_at (up to 5 batches of 200)
  for (let batch = 0; batch < 5; batch++) {
    const { data: expiredRows, error: fetchError } = await supabase
      .from('event_attachments')
      .select('id, storage_path')
      .eq('kind', 'photo')
      .is('deleted_at', null)
      .not('expires_at', 'is', null)
      .lte('expires_at', nowIso)
      .order('expires_at', { ascending: true })
      .limit(200);

    if (fetchError) {
      return new Response(JSON.stringify({ error: fetchError.message }), {
        status: 500,
        headers: { 'content-type': 'application/json' },
      });
    }

    const rows = expiredRows ?? [];
    if (rows.length === 0) break;

    const storagePaths = rows
      .map((r) => r.storage_path as string | null)
      .filter((p): p is string => Boolean(p));

    if (storagePaths.length > 0) {
      const { error: removeError } = await supabase.storage
        .from('calendar-media')
        .remove(storagePaths);
      if (removeError) {
        return new Response(JSON.stringify({ error: removeError.message }), {
          status: 500,
          headers: { 'content-type': 'application/json' },
        });
      }
      totalStorageRemoved += storagePaths.length;
    }

    const ids = rows.map((r) => r.id as string);
    const { error: updateError } = await supabase
      .from('event_attachments')
      .update({ deleted_at: nowIso, storage_path: null, updated_at: nowIso })
      .in('id', ids);

    if (updateError) {
      return new Response(JSON.stringify({ error: updateError.message }), {
        status: 500,
        headers: { 'content-type': 'application/json' },
      });
    }

    totalCleaned += ids.length;
    if (rows.length < 200) break;
  }

  // 2. Sweep storage files for user-deleted photo attachments still holding storage_path
  const { data: deletedWithPaths, error: deletedErr } = await supabase
    .from('event_attachments')
    .select('id, storage_path')
    .eq('kind', 'photo')
    .not('deleted_at', 'is', null)
    .not('storage_path', 'is', null)
    .limit(200);

  if (deletedErr) {
    return new Response(JSON.stringify({ error: deletedErr.message }), {
      status: 500,
      headers: { 'content-type': 'application/json' },
    });
  }

  const orphanRows = deletedWithPaths ?? [];
  if (orphanRows.length > 0) {
    const orphanPaths = orphanRows
      .map((r) => r.storage_path as string | null)
      .filter((p): p is string => Boolean(p));

    if (orphanPaths.length > 0) {
      const { error: removeErr } = await supabase.storage
        .from('calendar-media')
        .remove(orphanPaths);
      if (removeErr) {
        return new Response(JSON.stringify({ error: removeErr.message }), {
          status: 500,
          headers: { 'content-type': 'application/json' },
        });
      }
      totalStorageRemoved += orphanPaths.length;
    }

    const orphanIds = orphanRows.map((r) => r.id as string);
    await supabase
      .from('event_attachments')
      .update({ storage_path: null })
      .in('id', orphanIds);
  }

  return new Response(
    JSON.stringify({
      ok: true,
      cleaned: totalCleaned,
      storageRemoved: totalStorageRemoved,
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
    if (!isAuthorizedRequest(req)) {
      return new Response('Unauthorized', { status: 401 });
    }
    return handleCleanupExpiredAttachments();
  });
}
