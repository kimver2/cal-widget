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
        GetWindowLongPtrW, SetWindowLongPtrW, SetWindowPos, ShowWindow, GWL_EXSTYLE, HWND_BOTTOM,
        HWND_TOP, SWP_FRAMECHANGED, SWP_NOACTIVATE, SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER,
        SWP_SHOWWINDOW, SW_RESTORE, SW_SHOW, WINDOWPOS, WM_WINDOWPOSCHANGING, WS_EX_LAYERED,
        WS_EX_TOOLWINDOW, WS_EX_TRANSPARENT,
    };

    static PINNED_STATE: AtomicBool = AtomicBool::new(true);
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
                    HWND_TOP,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
                );
                let _ = ShowWindow(hwnd, SW_SHOW);
            }
        }
        Ok(())
    }

    pub fn set_click_through(window: &WebviewWindow, locked: bool) -> Result<(), String> {
        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);

        unsafe {
            let ex_style = GetWindowLongPtrW(hwnd, GWL_EXSTYLE) as u32;
            let click_through_flags = WS_EX_TRANSPARENT.0 | WS_EX_LAYERED.0;
            let next_style = if locked {
                ex_style | click_through_flags
            } else {
                ex_style & !WS_EX_TRANSPARENT.0
            };
            SetWindowLongPtrW(hwnd, GWL_EXSTYLE, next_style as isize);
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

    pub fn bring_to_front_center(window: &WebviewWindow) -> Result<(), String> {
        set_click_through(window, false)?;
        let _ = window.unminimize();
        let _ = window.center();
        let _ = window.show();

        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);
        unsafe {
            let _ = ShowWindow(hwnd, SW_RESTORE);
            let _ = ShowWindow(hwnd, SW_SHOW);
            let z_order = if PINNED_STATE.load(Ordering::Relaxed) {
                HWND_BOTTOM
            } else {
                HWND_TOP
            };
            let _ = SetWindowPos(
                hwnd,
                z_order,
                0,
                0,
                0,
                0,
                SWP_NOMOVE | SWP_NOSIZE | SWP_FRAMECHANGED | SWP_SHOWWINDOW,
            );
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
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use super::WebviewWindow;
    use std::sync::atomic::{AtomicBool, Ordering};

    static PINNED_STATE: AtomicBool = AtomicBool::new(true);
    static AUTOSTART_STATE: AtomicBool = AtomicBool::new(true);

    pub fn is_desktop_pinned() -> bool {
        PINNED_STATE.load(Ordering::Relaxed)
    }

    pub fn set_desktop_pinned(_window: &WebviewWindow, pinned: bool) -> Result<(), String> {
        PINNED_STATE.store(pinned, Ordering::Relaxed);
        Ok(())
    }

    pub fn set_click_through(_window: &WebviewWindow, _locked: bool) -> Result<(), String> {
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
}

pub use imp::{
    bring_to_front_center, is_autostart_enabled, is_desktop_pinned, set_autostart_enabled,
    set_click_through, set_desktop_pinned,
};
