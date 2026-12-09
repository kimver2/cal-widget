use tauri::WebviewWindow;

#[cfg(target_os = "windows")]
mod imp {
    use super::WebviewWindow;
    use std::sync::atomic::{AtomicBool, Ordering};
    use windows::core::w;
    use windows::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
    use windows::Win32::UI::Shell::{DefSubclassProc, SetWindowSubclass};
    use windows::Win32::UI::WindowsAndMessaging::{
        FindWindowW, GetWindowLongPtrW, SendMessageTimeoutW, SetParent, SetWindowLongPtrW,
        SetWindowPos, GWL_EXSTYLE, HWND_BOTTOM, SMTO_NORMAL, SWP_FRAMECHANGED, SWP_NOACTIVATE,
        SWP_NOMOVE, SWP_NOSIZE, SWP_NOZORDER, WINDOWPOS, WM_WINDOWPOSCHANGING, WS_EX_LAYERED,
        WS_EX_NOACTIVATE, WS_EX_TOOLWINDOW, WS_EX_TRANSPARENT,
    };

    static PINNED_STATE: AtomicBool = AtomicBool::new(true);
    const SUBCLASS_ID: usize = 0xCA1_D35C;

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

    pub fn set_desktop_pinned(window: &WebviewWindow, pinned: bool) -> Result<(), String> {
        PINNED_STATE.store(pinned, Ordering::Relaxed);
        let hwnd = window.hwnd().map_err(|e| e.to_string())?;
        let hwnd = HWND(hwnd.0 as _);

        unsafe {
            let ex_style = GetWindowLongPtrW(hwnd, GWL_EXSTYLE) as u32;
            let desktop_flags = WS_EX_TOOLWINDOW.0 | WS_EX_NOACTIVATE.0;
            let next_style = if pinned {
                ex_style | desktop_flags
            } else {
                ex_style & !desktop_flags
            };
            SetWindowLongPtrW(hwnd, GWL_EXSTYLE, next_style as isize);

            // Ensure WorkerW / Progman desktop layer embedding when pinned
            if pinned {
                if let Ok(progman) = FindWindowW(w!("Progman"), None) {
                    let mut result: usize = 0;
                    let _ = SendMessageTimeoutW(
                        progman,
                        0x052C,
                        WPARAM(0),
                        LPARAM(0),
                        SMTO_NORMAL,
                        1000,
                        Some(&mut result),
                    );
                    let _ = SetParent(hwnd, progman);
                }
                let _ = SetWindowSubclass(hwnd, Some(desktop_subclass_proc), SUBCLASS_ID, 0);
                let _ = SetWindowPos(
                    hwnd,
                    HWND_BOTTOM,
                    0,
                    0,
                    0,
                    0,
                    SWP_NOMOVE | SWP_NOSIZE | SWP_NOACTIVATE | SWP_FRAMECHANGED,
                );
            } else {
                let _ = SetParent(hwnd, HWND::default());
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
}

#[cfg(not(target_os = "windows"))]
mod imp {
    use super::WebviewWindow;

    pub fn set_desktop_pinned(_window: &WebviewWindow, _pinned: bool) -> Result<(), String> {
        Ok(())
    }

    pub fn set_click_through(_window: &WebviewWindow, _locked: bool) -> Result<(), String> {
        Ok(())
    }
}

pub use imp::{set_click_through, set_desktop_pinned};
