import { invoke } from '@tauri-apps/api/core';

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
