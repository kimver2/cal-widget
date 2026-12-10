mod updater;
mod win32_desktop;

use serde::{Deserialize, Serialize};
use std::path::PathBuf;
use tauri::{
    menu::{Menu, MenuItem},
    tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent},
    AppHandle, Emitter, Manager, WebviewWindow,
};

#[derive(Debug, Serialize, Deserialize)]
struct AutostartPref {
    enabled: bool,
}

fn ensure_app_data_dir(app: &AppHandle) -> Result<PathBuf, String> {
    let dir = app
        .path()
        .app_local_data_dir()
        .map_err(|e| format!("앱 데이터 경로 확인 실패: {}", e))?;
    if !dir.exists() {
        std::fs::create_dir_all(&dir)
            .map_err(|e| format!("앱 데이터 디렉터리 생성 실패: {}", e))?;
    }
    Ok(dir)
}

fn autostart_pref_path(app: &AppHandle) -> Result<PathBuf, String> {
    Ok(ensure_app_data_dir(app)?.join("autostart_pref.json"))
}

fn auth_session_path(app: &AppHandle) -> Result<PathBuf, String> {
    Ok(ensure_app_data_dir(app)?.join("auth_session.json"))
}

fn read_autostart_pref(app: &AppHandle) -> Option<bool> {
    let path = autostart_pref_path(app).ok()?;
    let raw = std::fs::read_to_string(path).ok()?;
    serde_json::from_str::<AutostartPref>(&raw)
        .ok()
        .map(|p| p.enabled)
}

fn write_autostart_pref(app: &AppHandle, enabled: bool) -> Result<(), String> {
    let path = autostart_pref_path(app)?;
    let raw = serde_json::to_string(&AutostartPref { enabled })
        .map_err(|e| format!("자동 실행 설정 직렬화 실패: {}", e))?;
    std::fs::write(path, raw).map_err(|e| format!("자동 실행 설정 저장 실패: {}", e))
}

#[tauri::command]
fn set_desktop_pinned(window: WebviewWindow, pinned: bool) -> Result<(), String> {
    win32_desktop::set_desktop_pinned(&window, pinned)
}

#[tauri::command]
fn set_click_through(window: WebviewWindow, locked: bool) -> Result<(), String> {
    win32_desktop::set_click_through(&window, locked)
}

#[tauri::command]
fn set_widget_opacity(_window: WebviewWindow, _opacity: f64) -> Result<(), String> {
    // Opacity is rendered via CSS alpha (--widget-opacity) on the transparent WebView2 layer.
    Ok(())
}

#[tauri::command]
fn get_autostart_enabled(_app: AppHandle) -> Result<bool, String> {
    win32_desktop::is_autostart_enabled()
}

#[tauri::command]
fn set_autostart_enabled(app: AppHandle, enabled: bool) -> Result<bool, String> {
    win32_desktop::set_autostart_enabled(enabled)?;
    write_autostart_pref(&app, enabled)?;
    Ok(enabled)
}

#[tauri::command]
fn send_system_notification(title: String, body: String) -> Result<(), String> {
    win32_desktop::send_system_notification(title, body)
}

#[tauri::command]
fn load_auth_session(app: AppHandle) -> Result<Option<String>, String> {
    let path = auth_session_path(&app)?;
    if !path.exists() {
        return Ok(None);
    }
    let raw = std::fs::read_to_string(path)
        .map_err(|e| format!("세션 파일 읽기 실패: {}", e))?;
    let trimmed = raw.trim().to_string();
    if trimmed.is_empty() {
        Ok(None)
    } else {
        Ok(Some(trimmed))
    }
}

#[tauri::command]
fn save_auth_session(app: AppHandle, session_json: String) -> Result<(), String> {
    let path = auth_session_path(&app)?;
    std::fs::write(path, session_json).map_err(|e| format!("세션 파일 저장 실패: {}", e))
}

#[tauri::command]
fn clear_auth_session(app: AppHandle) -> Result<(), String> {
    let path = auth_session_path(&app)?;
    if path.exists() {
        std::fs::remove_file(path).map_err(|e| format!("세션 파일 삭제 실패: {}", e))?;
    }
    Ok(())
}

#[tauri::command]
async fn check_for_update() -> Result<updater::UpdateCheckResult, String> {
    tauri::async_runtime::spawn_blocking(updater::check_for_update)
        .await
        .map_err(|e| format!("업데이트 확인 작업 오류: {}", e))?
}

#[tauri::command]
async fn download_and_apply_update(
    app: AppHandle,
    download_url: String,
    expected_sha256: Option<String>,
) -> Result<(), String> {
    tauri::async_runtime::spawn_blocking(move || {
        updater::download_and_apply_update(&app, download_url, expected_sha256)
    })
    .await
    .map_err(|e| format!("업데이트 적용 작업 오류: {}", e))?
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            // 최초 실행 시 자동 실행을 기본 활성화하고, 실행 파일 위치가 바뀐 경우에도 경로를 최신화합니다.
            let handle = app.handle();
            updater::cleanup_pending_update_file(handle);
            match read_autostart_pref(handle) {
                None => {
                    if win32_desktop::set_autostart_enabled(true).is_ok() {
                        let _ = write_autostart_pref(handle, true);
                    }
                }
                Some(true) => {
                    let _ = win32_desktop::set_autostart_enabled(true);
                }
                Some(false) => {}
            }

            if let Some(win) = app.get_webview_window("main") {
                let _ = win.center();
                let _ = win.show();
                let _ = win32_desktop::set_desktop_pinned(&win, true);
            }

            let center_item = MenuItem::with_id(app, "center_window", "화면 중앙으로 가져오기", true, None::<&str>)?;
            let toggle_show = MenuItem::with_id(app, "toggle_show", "위젯 표시/숨기기", true, None::<&str>)?;
            let toggle_pin = MenuItem::with_id(app, "toggle_pin", "바탕화면 고정 전환", true, None::<&str>)?;
            let unlock_item = MenuItem::with_id(app, "unlock", "클릭 투과 잠금 해제", true, None::<&str>)?;
            let toggle_autostart = MenuItem::with_id(app, "toggle_autostart", "시작 시 자동 실행 전환", true, None::<&str>)?;
            let quit_item = MenuItem::with_id(app, "quit", "종료", true, None::<&str>)?;
            let menu = Menu::with_items(
                app,
                &[
                    &center_item,
                    &toggle_show,
                    &toggle_pin,
                    &unlock_item,
                    &toggle_autostart,
                    &quit_item,
                ],
            )?;

            let mut tray = TrayIconBuilder::with_id("main-tray")
                .menu(&menu)
                .show_menu_on_left_click(false)
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        let handle = tray.app_handle();
                        if let Some(win) = handle.get_webview_window("main") {
                            let _ = win32_desktop::set_click_through(&win, false);
                            let _ = win32_desktop::set_widget_visible(&win, true);
                            let _ = win.set_focus();
                            let _ = handle.emit("tray:click-through-changed", false);
                        }
                    }
                })
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "center_window" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let _ = win32_desktop::bring_to_front_center(&win);
                            let _ = app.emit("tray:click-through-changed", false);
                            let _ = app.emit("tray:pin-changed", false);
                        }
                    }
                    "toggle_show" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let next = !win32_desktop::is_widget_visible();
                            let _ = win32_desktop::set_widget_visible(&win, next);
                        }
                    }
                    "toggle_pin" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let next = !win32_desktop::is_desktop_pinned();
                            let _ = win32_desktop::set_desktop_pinned(&win, next);
                            let _ = app.emit("tray:pin-changed", next);
                        }
                    }
                    "unlock" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let _ = win32_desktop::set_click_through(&win, false);
                            let _ = win32_desktop::set_widget_visible(&win, true);
                            let _ = win.set_focus();
                            let _ = app.emit("tray:click-through-changed", false);
                        }
                    }
                    "toggle_autostart" => {
                        let current = win32_desktop::is_autostart_enabled().unwrap_or(false);
                        let next = !current;
                        if win32_desktop::set_autostart_enabled(next).is_ok() {
                            let _ = write_autostart_pref(app, next);
                            let _ = app.emit("tray:autostart-changed", next);
                        }
                    }
                    "quit" => {
                        app.exit(0);
                    }
                    _ => {}
                });

            if let Some(icon) = app.default_window_icon() {
                tray = tray.icon(icon.clone());
            }

            let tray_icon = tray.build(app)?;
            app.manage(tray_icon);

            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            set_desktop_pinned,
            set_click_through,
            set_widget_opacity,
            get_autostart_enabled,
            set_autostart_enabled,
            send_system_notification,
            load_auth_session,
            save_auth_session,
            clear_auth_session,
            check_for_update,
            download_and_apply_update
        ])
        .run(tauri::generate_context!())
        .expect("error while running CalWidget Tauri application");
}
