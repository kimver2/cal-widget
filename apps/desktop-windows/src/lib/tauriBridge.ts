import { invoke } from '@tauri-apps/api/core';
import { listen } from '@tauri-apps/api/event';

function isTauriRuntime(): boolean {
  return typeof window !== 'undefined' && '__TAURI_INTERNALS__' in window;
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
