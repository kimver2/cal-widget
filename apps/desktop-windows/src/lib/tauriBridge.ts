import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';

export function isDesktopTauriRuntime(): boolean {
  return typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window;
}

function isTauriRuntime(): boolean {
  return isDesktopTauriRuntime();
}

export async function setDesktopPinned(pinned: boolean): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('set_desktop_pinned', { pinned });
}

export async function setClickThrough(locked: boolean): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('set_click_through', { locked });
}

export async function setWidgetOpacity(opacity: number): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('set_widget_opacity', { opacity });
}

export async function onTrayClickThroughChange(
  handler: (locked: boolean) => void
): Promise<() => void> {
  if (!isTauriRuntime()) return () => {};
  return listen<boolean>('tray:click-through-changed', (event) => {
    handler(Boolean(event.payload));
  });
}

export async function onTrayPinChange(
  handler: (pinned: boolean) => void
): Promise<() => void> {
  if (!isTauriRuntime()) return () => {};
  return listen<boolean>('tray:pin-changed', (event) => {
    handler(Boolean(event.payload));
  });
}

export async function getAutostartEnabled(): Promise<boolean> {
  if (!isTauriRuntime()) return true;
  try {
    return await invoke<boolean>('get_autostart_enabled');
  } catch {
    return true;
  }
}

export async function setAutostartEnabled(enabled: boolean): Promise<boolean> {
  if (!isTauriRuntime()) return enabled;
  return invoke<boolean>('set_autostart_enabled', { enabled });
}

export async function onTrayAutostartChange(
  handler: (enabled: boolean) => void
): Promise<() => void> {
  if (!isTauriRuntime()) return () => {};
  return listen<boolean>('tray:autostart-changed', (event) => {
    handler(Boolean(event.payload));
  });
}

export async function loadAuthSession(): Promise<string | null> {
  if (!isTauriRuntime()) return null;
  try {
    return await invoke<string | null>('load_auth_session');
  } catch {
    return null;
  }
}

export async function saveAuthSession(sessionJson: string): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('save_auth_session', { sessionJson });
}

export async function clearAuthSession(): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('clear_auth_session');
}

export interface UpdateCheckResult {
  current_build: number;
  current_version: string;
  latest_build: number;
  latest_version: string;
  notes: string;
  download_url: string;
  sha256: string | null;
  update_available: boolean;
}

export async function checkForUpdate(): Promise<UpdateCheckResult | null> {
  if (!isTauriRuntime()) return null;
  return invoke<UpdateCheckResult>('check_for_update');
}

export async function sendSystemNotification(title: string, body: string): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('send_system_notification', { title, body });
}

export async function openExternalUrl(url: string): Promise<void> {
  if (!isTauriRuntime()) {
    window.open(url, '_blank', 'noopener,noreferrer');
    return;
  }
  await invoke('open_external_url', { url });
}

export async function downloadAndApplyUpdate(
  downloadUrl: string,
  expectedSha256: string | null
): Promise<void> {
  if (!isTauriRuntime()) return;
  await invoke('download_and_apply_update', {
    downloadUrl,
    expectedSha256,
  });
}
