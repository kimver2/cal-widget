use tauri::WebviewWindow;

#[cfg(target_os = "windows")]
mod imp {
    use super::WebviewWindow;
    use std::os::windows::process::CommandExt;
    use std::process::Command;
    use std::sync::atomic::{AtomicBool, Ordering};
    use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
    use windows::Win32::UI::Shell::{DefSubclassProc, SetWindowSubclass};
    use windows::Win32::UI::WindowsAndMessaging::{
        GetWindowLongPtrW, SetForegroundWindow, SetWindowLongPtrW, SetWindowPos, ShowWindow,
        GWL_EXSTYLE, HWND_BOTTOM, HWND_NOTOPMOST, HWND_TOP, HWND_TOPMOST, SWP_FRAMECHANGED,
        SWP_NOACTIVATE, SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER, SWP_SHOWWINDOW, SW_HIDE,
        SW_RESTORE, SW_SHOW, WINDOWPOS, WM_WINDOWPOSCHANGING, WS_EX_TOOLWINDOW,
        WS_EX_TRANSPARENT,
    };

    static PINNED_STATE: AtomicBool = AtomicBool::new(true);
    static LOCKED_STATE: AtomicBool = AtomicBool::new(false);
    static VISIBLE_STATE: AtomicBool = AtomicBool::new(true);
    const SUBCLASS_ID: usize = 0xCA1_D35C;
    const CREATE_NO_WINDOW: u32 = 0x0800_0000;
    const RUN_KEY: &str = r"HKCU\Software\Microsoft\Windows\CurrentVersion\Run";
    const AUTOSTART_VALUE_NAME: &str = "CalWidget";

    unsafe extern "system" fn desktop_subclass_proc(
        hwnd: HWND,
        msg: u32,
        wparam: WPARAM,
        lparam: LPARAM,
        _uid_subclass: usize,
        _ref_data: usize,
    ) -> LRESULT {
        if msg == WM_WINDOWPOSCHANGING && PINNED_STATE.load(Ordering::Relaxed) {
            let pos = &mut *(lparam.0 as *mut WINDOWPOS);
            pos.hwndInsertAfter = HWND_BOTTOM;
        }
        DefSubclassProc(hwnd, msg, wparam, lparam)
    }

    pub fn is_desktop_pinned() -> bool {
        PINNED_STATE.load(Ordering::Relaxed)
    }

    pub fn set_desktop_pinned(window: &WebviewWindow, pinned: bool) -> Result<(), String> {
        PINNED_STATE.store(pinned, Ordering::Relaxed);
        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);

        unsafe {
            let ex_style = GetWindowLongPtrW(hwnd, GWL_EXSTYLE) as u32;
            let desktop_flags = WS_EX_TOOLWINDOW.0;
            let next_style = if pinned {
                ex_style | desktop_flags
            } else {
                ex_style & !desktop_flags
            };
            SetWindowLongPtrW(hwnd, GWL_EXSTYLE, next_style as isize);

            // SetParent(Progman)은 Windows 10/11(24H2 포함)에서 창을 배경화면(WorkerW) 뒤로 숨기므로
            // 최상위 창 상태를 유지한 채 WM_WINDOWPOSCHANGING으로 HWND_BOTTOM만 유지합니다.
            if pinned {
                let _ = SetWindowSubclass(hwnd, Some(desktop_subclass_proc), SUBCLASS_ID, 0);
                let _ = SetWindowPos(
                    hwnd,
                    HWND_BOTTOM,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                );
                let _ = ShowWindow(hwnd, SW_SHOW);
            } else {
                let _ = SetWindowPos(
                    hwnd,
                    HWND_TOPMOST,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                );
                let _ = SetWindowPos(
                    hwnd,
                    HWND_NOTOPMOST,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                );
                let _ = ShowWindow(hwnd, SW_SHOW);
                let _ = SetForegroundWindow(hwnd);
                let _ = window.set_focus();
            }
        }
        Ok(())
    }

    pub fn set_click_through(window: &WebviewWindow, locked: bool) -> Result<(), String> {
        LOCKED_STATE.store(locked, Ordering::Relaxed);
        window
            .set_ignore_cursor_events(locked)
            .map_err(|e| e.to_string())?;

        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);
        unsafe {
            if !locked {
                let ex_style = GetWindowLongPtrW(hwnd, GWL_EXSTYLE) as u32;
                if (ex_style & WS_EX_TRANSPARENT.0) != 0 {
                    SetWindowLongPtrW(
                        hwnd,
                        GWL_EXSTYLE,
                        (ex_style & !WS_EX_TRANSPARENT.0) as isize,
                    );
                }
            }
            let _ = SetWindowPos(
                hwnd,
                HWND::default(),
                0,
                0,
                0,
                0,
                SWP_NOMOVE | SWP_NOSIZE | SWP_NOZORDER | SWP_NOACTIVATE | SWP_FRAMECHANGED,
            );
        }
        Ok(())
    }

    pub fn is_widget_visible() -> bool {
        VISIBLE_STATE.load(Ordering::Relaxed)
    }

    pub fn set_widget_visible(window: &WebviewWindow, visible: bool) -> Result<(), String> {
        VISIBLE_STATE.store(visible, Ordering::Relaxed);
        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);
        unsafe {
            if !visible {
                let _ = window.hide();
                let _ = ShowWindow(hwnd, SW_HIDE);
            } else {
                let _ = window.unminimize();
                let _ = window.show();
                let _ = ShowWindow(hwnd, SW_RESTORE);
                let _ = ShowWindow(hwnd, SW_SHOW);
                if PINNED_STATE.load(Ordering::Relaxed) {
                    let _ = SetWindowPos(
                        hwnd,
                        HWND_BOTTOM,
                        0,
                        0,
                        0,
                        0,
                        SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                    );
                } else {
                    let _ = SetWindowPos(
                        hwnd,
                        HWND_TOPMOST,
                        0,
                        0,
                        0,
                        0,
                        SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                    );
                    let _ = SetWindowPos(
                        hwnd,
                        HWND_NOTOPMOST,
                        0,
                        0,
                        0,
                        0,
                        SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                    );
                    let _ = SetForegroundWindow(hwnd);
                    let _ = window.set_focus();
                }
            }
        }
        Ok(())
    }

    pub fn bring_to_front_center(window: &WebviewWindow) -> Result<(), String> {
        set_click_through(window, false)?;
        set_desktop_pinned(window, false)?;
        let _ = window.center();
        set_widget_visible(window, true)?;

        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);
        unsafe {
            let _ = SetWindowPos(
                hwnd,
                HWND_TOP,
                0,
                0,
                0,
                0,
                SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
            );
            let _ = SetForegroundWindow(hwnd);
        }
        let _ = window.set_focus();
        Ok(())
    }

    pub fn is_autostart_enabled() -> Result<bool, String> {
        let output = Command::new("reg")
            .args(["query", RUN_KEY, "/v", AUTOSTART_VALUE_NAME])
            .creation_flags(CREATE_NO_WINDOW)
            .output()
            .map_err(|e| format!("reg query 실패: {}", e))?;
        Ok(output.status.success())
    }

    pub fn set_autostart_enabled(enabled: bool) -> Result<(), String> {
        if enabled {
            let exe = std::env::current_exe()
                .map_err(|e| format!("실행 파일 경로 확인 실패: {}", e))?;
            let quoted = format!("\"{}\"", exe.to_string_lossy().replace('"', ""));
            let output = Command::new("reg")
                .args([
                    "add",
                    RUN_KEY,
                    "/v",
                    AUTOSTART_VALUE_NAME,
                    "/t",
                    "REG_SZ",
                    "/d",
                    &quoted,
                    "/f",
                ])
                .creation_flags(CREATE_NO_WINDOW)
                .output()
                .map_err(|e| format!("reg add 실패: {}", e))?;
            if !output.status.success() {
                return Err("시작 프로그램 레지스트리 등록에 실패했습니다.".to_string());
            }
            Ok(())
        } else {
            let output = Command::new("reg")
                .args(["delete", RUN_KEY, "/v", AUTOSTART_VALUE_NAME, "/f"])
                .creation_flags(CREATE_NO_WINDOW)
                .output()
                .map_err(|e| format!("reg delete 실패: {}", e))?;
            if output.status.success() || !is_autostart_enabled()? {
                Ok(())
            } else {
                Err("시작 프로그램 레지스트리 해제에 실패했습니다.".to_string())
            }
        }
    }

    pub fn send_system_notification(title: String, body: String) -> Result<(), String> {
        let exe_path = std::env::current_exe()
            .ok()
            .map(|p| p.to_string_lossy().to_string())
            .unwrap_or_default();

        std::thread::spawn(move || {
            let script = r#"
Add-Type -AssemblyName System.Windows.Forms
Add-Type -AssemblyName System.Drawing
$n = New-Object System.Windows.Forms.NotifyIcon
try {
  $exe = $env:CALWIDGET_EXE_PATH
  if ($exe -and (Test-Path $exe)) { $n.Icon = [System.Drawing.Icon]::ExtractAssociatedIcon($exe) }
  else { $n.Icon = [System.Drawing.SystemIcons]::Information }
} catch { $n.Icon = [System.Drawing.SystemIcons]::Information }
$n.BalloonTipIcon = [System.Windows.Forms.ToolTipIcon]::Info
$n.BalloonTipTitle = $env:CALWIDGET_NOTIF_TITLE
$n.BalloonTipText = $env:CALWIDGET_NOTIF_BODY
$n.Visible = $true
[System.Media.SystemSounds]::Exclamation.Play()
$n.ShowBalloonTip(10000)
Start-Sleep -Milliseconds 4000
$n.Visible = $false
$n.Dispose()
"#;
            let _ = Command::new("powershell.exe")
                .args(["-NoProfile", "-WindowStyle", "Hidden", "-Command", script])
                .env("CALWIDGET_NOTIF_TITLE", title)
                .env("CALWIDGET_NOTIF_BODY", body)
                .env("CALWIDGET_EXE_PATH", exe_path)
                .creation_flags(CREATE_NO_WINDOW)
                .output();
        });
        Ok(())
    }

    pub fn open_external_url(url: String) -> Result<(), String> {
        let trimmed = url.trim().to_string();
        if !(trimmed.starts_with("http://") || trimmed.starts_with("https://"))
            || trimmed.contains('\r')
            || trimmed.contains('\n')
            || trimmed.contains('\0')
        {
            return Err("허용되지 않는 URL 형식입니다.".to_string());
        }
        std::thread::spawn(move || {
            let _ = Command::new("powershell.exe")
                .args([
                    "-NoProfile",
                    "-WindowStyle",
                    "Hidden",
                    "-Command",
                    "Start-Process -FilePath $env:CALWIDGET_OPEN_URL",
                ])
                .env("CALWIDGET_OPEN_URL", trimmed)
                .creation_flags(CREATE_NO_WINDOW)
                .output();
        });
        Ok(())
    }
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use super::WebviewWindow;
    use std::sync::atomic::{AtomicBool, Ordering};

    static PINNED_STATE: AtomicBool = AtomicBool::new(true);
    static VISIBLE_STATE: AtomicBool = AtomicBool::new(true);
    static AUTOSTART_STATE: AtomicBool = AtomicBool::new(true);

    pub fn is_desktop_pinned() -> bool {
        PINNED_STATE.load(Ordering::Relaxed)
    }

    pub fn set_desktop_pinned(_window: &WebviewWindow, pinned: bool) -> Result<(), String> {
        PINNED_STATE.store(pinned, Ordering::Relaxed);
        Ok(())
    }

    pub fn set_click_through(window: &WebviewWindow, locked: bool) -> Result<(), String> {
        let _ = window.set_ignore_cursor_events(locked);
        Ok(())
    }

    pub fn is_widget_visible() -> bool {
        VISIBLE_STATE.load(Ordering::Relaxed)
    }

    pub fn set_widget_visible(window: &WebviewWindow, visible: bool) -> Result<(), String> {
        VISIBLE_STATE.store(visible, Ordering::Relaxed);
        if visible {
            let _ = window.unminimize();
            let _ = window.show();
            let _ = window.set_focus();
        } else {
            let _ = window.hide();
        }
        Ok(())
    }

    pub fn bring_to_front_center(window: &WebviewWindow) -> Result<(), String> {
        let _ = window.unminimize();
        let _ = window.center();
        let _ = window.show();
        let _ = window.set_focus();
        Ok(())
    }

    pub fn is_autostart_enabled() -> Result<bool, String> {
        Ok(AUTOSTART_STATE.load(Ordering::Relaxed))
    }

    pub fn set_autostart_enabled(enabled: bool) -> Result<(), String> {
        AUTOSTART_STATE.store(enabled, Ordering::Relaxed);
        Ok(())
    }

    pub fn send_system_notification(_title: String, _body: String) -> Result<(), String> {
        Ok(())
    }

    pub fn open_external_url(url: String) -> Result<(), String> {
        let trimmed = url.trim().to_string();
        if !(trimmed.starts_with("http://") || trimmed.starts_with("https://"))
            || trimmed.contains('\r')
            || trimmed.contains('\n')
            || trimmed.contains('\0')
        {
            return Err("허용되지 않는 URL 형식입니다.".to_string());
        }
        #[cfg(target_os = "macos")]
        {
            let _ = std::process::Command::new("open").arg(&trimmed).spawn();
        }
        #[cfg(target_os = "linux")]
        {
            let _ = std::process::Command::new("xdg-open").arg(&trimmed).spawn();
        }
        Ok(())
    }
}

pub use imp::{
    bring_to_front_center, is_autostart_enabled, is_desktop_pinned, is_widget_visible,
    open_external_url, send_system_notification, set_autostart_enabled, set_click_through,
    set_desktop_pinned, set_widget_visible,
};
