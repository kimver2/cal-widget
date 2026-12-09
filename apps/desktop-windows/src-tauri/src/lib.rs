mod win32_desktop;

use tauri::{
    menu::{Menu, MenuItem},
    tray::TrayIconBuilder,
    Emitter, Manager, WebviewWindow,
};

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

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .setup(|app| {
            if let Some(win) = app.get_webview_window("main") {
                let _ = win32_desktop::set_desktop_pinned(&win, true);
            }

            let toggle_show = MenuItem::with_id(app, "toggle_show", "위젯 표시/숨기기", true, None::<&str>)?;
            let unlock_item = MenuItem::with_id(app, "unlock", "클릭 투과 잠금 해제", true, None::<&str>)?;
            let quit_item = MenuItem::with_id(app, "quit", "종료", true, None::<&str>)?;
            let menu = Menu::with_items(app, &[&toggle_show, &unlock_item, &quit_item])?;

            let mut tray = TrayIconBuilder::new()
                .menu(&menu)
                .on_menu_event(|app, event| match event.id.as_ref() {
                    "toggle_show" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let visible = win.is_visible().unwrap_or(true);
                            if visible {
                                let _ = win.hide();
                            } else {
                                let _ = win.show();
                            }
                        }
                    }
                    "unlock" => {
                        if let Some(win) = app.get_webview_window("main") {
                            let _ = win32_desktop::set_click_through(&win, false);
                            let _ = win.emit("tray:click-through-changed", false);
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

            tray.build(app)?;

            Ok(())
        })
        .invoke_handler(tauri::generate_handler![
            set_desktop_pinned,
            set_click_through,
            set_widget_opacity
        ])
        .run(tauri::generate_context!())
        .expect("error while running CalWidget Tauri application");
}
