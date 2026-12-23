//! Windows' own menu of places for a window, over the maximise button that the page draws.
//!
//! Windows only offers it over a window that says it is a maximise button, and the page can say no such thing:
//! an invisible one lies over its button, which answers for it, takes its clicks and tells the page when to light it.

use std::ptr::{null, null_mut};
use std::sync::OnceLock;
use std::sync::atomic::{AtomicBool, AtomicIsize, Ordering::Relaxed};

use tauri::{AppHandle, Emitter, Manager, WebviewWindow};
use windows_sys::Win32::Foundation::{HWND, LPARAM, LRESULT, WPARAM};
use windows_sys::Win32::Graphics::Gdi::ValidateRect;
use windows_sys::Win32::UI::Input::KeyboardAndMouse::{
    TME_LEAVE, TME_NONCLIENT, TRACKMOUSEEVENT, TrackMouseEvent,
};
use windows_sys::Win32::UI::Shell::{DefSubclassProc, SetWindowSubclass};
use windows_sys::Win32::UI::WindowsAndMessaging::{
    CreateWindowExW, GetParent, HTMAXBUTTON, HWND_TOP, IsZoomed, PostMessageW, SC_MAXIMIZE,
    SC_RESTORE, SWP_NOACTIVATE, SetWindowPos, WM_ERASEBKGND, WM_NCDESTROY, WM_NCHITTEST,
    WM_NCLBUTTONDBLCLK, WM_NCLBUTTONDOWN, WM_NCLBUTTONUP, WM_NCMOUSELEAVE, WM_NCMOUSEMOVE,
    WM_PAINT, WM_SYSCOMMAND, WS_CHILD, WS_VISIBLE,
};

/// The invisible window, while the app has one of its own; there is never more than one.
static AREA: AtomicIsize = AtomicIsize::new(0);
static OVER: AtomicBool = AtomicBool::new(false);
static APP: OnceLock<AppHandle> = OnceLock::new();

/// Where the button is, in the screen's own pixels.
#[tauri::command]
pub fn snap_area(
    window: WebviewWindow,
    x: i32,
    y: i32,
    width: i32,
    height: i32,
) -> Result<(), String> {
    let parent = window.hwnd().map_err(|error| error.to_string())?.0 as isize;
    let _ = APP.set(window.app_handle().clone());
    let place = move || unsafe {
        let mut area = AREA.load(Relaxed) as HWND;
        if area.is_null() {
            let class: Vec<u16> = "STATIC\0".encode_utf16().collect();
            let (class, title, style) = (class.as_ptr(), null(), WS_CHILD | WS_VISIBLE);
            let parent = parent as HWND;
            area = CreateWindowExW(
                0,
                class,
                title,
                style,
                0,
                0,
                0,
                0,
                parent,
                null_mut(),
                null_mut(),
                null(),
            );
            AREA.store(area as isize, Relaxed);
            SetWindowSubclass(area, Some(answer), 1, 0);
        }
        // The very top of the window, unless maximised, is to change its height.
        let edge = if IsZoomed(parent as HWND) == 0 { 4 } else { 0 };
        // Over the page again each time: a window inside another is made under the ones there.
        SetWindowPos(
            area,
            HWND_TOP,
            x,
            y + edge,
            width,
            height - edge,
            SWP_NOACTIVATE,
        );
    };
    window
        .run_on_main_thread(place)
        .map_err(|error| error.to_string())
}

fn tell(over: bool) {
    if OVER.swap(over, Relaxed) != over
        && let Some(app) = APP.get()
    {
        let _ = app.emit("over-maximise", over);
    }
}

unsafe extern "system" fn answer(
    area: HWND,
    message: u32,
    wparam: WPARAM,
    lparam: LPARAM,
    _: usize,
    _: usize,
) -> LRESULT {
    unsafe {
        match message {
            WM_NCHITTEST => return HTMAXBUTTON as LRESULT,
            WM_NCMOUSEMOVE => {
                let mut leaving = TRACKMOUSEEVENT {
                    cbSize: size_of::<TRACKMOUSEEVENT>() as u32,
                    dwFlags: TME_LEAVE | TME_NONCLIENT,
                    hwndTrack: area,
                    dwHoverTime: 0,
                };
                TrackMouseEvent(&mut leaving);
                tell(true);
            }
            WM_NCMOUSELEAVE => tell(false),
            // Left to Windows, it would wait for the release by itself and draw a button of its own.
            WM_NCLBUTTONDOWN | WM_NCLBUTTONDBLCLK => return 0,
            WM_NCLBUTTONUP => {
                let window = GetParent(area);
                let zoomed = IsZoomed(window) != 0;
                let what = if zoomed { SC_RESTORE } else { SC_MAXIMIZE };
                PostMessageW(window, WM_SYSCOMMAND, what as WPARAM, 0);
                return 0;
            }
            // Nothing of its own is ever drawn over the page.
            WM_ERASEBKGND => return 1,
            WM_PAINT => {
                ValidateRect(area, null());
                return 0;
            }
            WM_NCDESTROY => {
                AREA.store(0, Relaxed);
                OVER.store(false, Relaxed);
            }
            _ => {}
        }
        DefSubclassProc(area, message, wparam, lparam)
    }
}
