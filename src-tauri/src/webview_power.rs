//! Windows-only lifetime of the main controller. The service and tray outlive it.
use std::{
    sync::{atomic::{AtomicBool, Ordering}, Mutex},
    time::{Duration, Instant},
};
use tauri::{AppHandle, Manager, WebviewWindow, WindowEvent};
use webview2_com::{
    Microsoft::Web::WebView2::Win32::{
        ICoreWebView2_3, ICoreWebView2_19,
        COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL_LOW,
        COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL_NORMAL,
    },
    TrySuspendCompletedHandler,
};
use windows_core::Interface;

const PARK_AFTER: Duration = Duration::from_secs(120);

#[derive(Clone, Copy, PartialEq)]
enum Mode { Active, Minimized, Hidden, Parked }

#[derive(Default)]
pub struct State {
    lifecycle: Mutex<Lifecycle>,
    creating: AtomicBool,
}

struct Lifecycle {
    mode: Mode,
    generation: u64,
    release_at: Option<Instant>,
    size: Option<tauri::PhysicalSize<u32>>,
    position: Option<tauri::PhysicalPosition<i32>>,
    maximized: bool,
}

impl Default for Lifecycle {
    fn default() -> Self {
        Self { mode: Mode::Parked, generation: 0, release_at: None,
            size: None, position: None, maximized: false }
    }
}

impl Lifecycle {
    fn transition(&mut self, mode: Mode) -> u64 {
        self.generation = self.generation.wrapping_add(1);
        self.mode = mode;
        self.release_at = None;
        self.generation
    }
    fn suspended(&mut self, generation: u64, now: Instant) {
        if self.generation == generation && self.mode == Mode::Hidden {
            self.release_at = Some(now + PARK_AFTER);
        }
    }
    fn due(&self, now: Instant) -> bool {
        self.mode == Mode::Hidden && self.release_at.is_some_and(|deadline| now >= deadline)
    }
}

pub fn parked(app: &AppHandle) -> bool {
    app.try_state::<State>().is_some_and(|s| s.lifecycle.lock().unwrap().mode == Mode::Parked)
}

fn transition(window: &WebviewWindow, mode: Mode, suspend: bool, discard: bool) {
    let state = window.state::<State>();
    let (previous, generation) = {
        let mut life = state.lifecycle.lock().unwrap();
        if life.mode == mode { return; }
        let previous = life.mode;
        (previous, life.transition(mode))
    };
    if mode != Mode::Active {
        let _ = window.eval("window.__studioIdle=true;document.dispatchEvent(new Event('studio-visibility'))");
    }
    let app = window.app_handle().clone();
    // Tauri dispatches the closure on the COM/UI thread. Never send a controller
    // to the tray worker, nor hold the lifecycle lock across a WebView2 call.
    let _ = window.with_webview(move |view| unsafe {
        if app.state::<State>().lifecycle.lock().unwrap().generation != generation { return; }
        let controller = view.controller();
        let Ok(core) = controller.CoreWebView2() else { return };
        if mode == Mode::Active {
            if let Ok(sleep) = core.cast::<ICoreWebView2_3>() { let _ = sleep.Resume(); }
            let _ = controller.SetIsVisible(true);
            if let Ok(memory) = core.cast::<ICoreWebView2_19>() {
                let _ = memory.SetMemoryUsageTargetLevel(COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL_NORMAL);
            }
            return;
        }
        if controller.SetIsVisible(false).is_err() { return; }
        if suspend && mode == Mode::Hidden {
            if let Ok(sleep) = core.cast::<ICoreWebView2_3>() {
                if previous == Mode::Minimized {
                    if let Ok(memory) = core.cast::<ICoreWebView2_19>() {
                        let _ = memory.SetMemoryUsageTargetLevel(COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL_NORMAL);
                    }
                }
                let handle = app.clone();
                let handler = TrySuspendCompletedHandler::create(Box::new(move |status, success| {
                    if status.is_ok() && success {
                        if discard {
                            handle.state::<State>().lifecycle.lock().unwrap()
                                .suspended(generation, Instant::now());
                        }
                    } else if let Some(window) = handle.get_webview_window("main") {
                        let _ = window.with_webview(move |view| {
                            if handle.state::<State>().lifecycle.lock().unwrap().generation != generation { return; }
                            if let Ok(memory) = view.controller().CoreWebView2().and_then(|core| core.cast::<ICoreWebView2_19>()) {
                                let _ = memory.SetMemoryUsageTargetLevel(COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL_LOW);
                            }
                        });
                    }
                    Ok(())
                }));
                if sleep.TrySuspend(&handler).is_ok() { return; }
            }
        }
        // Keep scripts alive for pending actions and unsupported suspend APIs.
        if let Ok(memory) = core.cast::<ICoreWebView2_19>() {
            let _ = memory.SetMemoryUsageTargetLevel(COREWEBVIEW2_MEMORY_USAGE_TARGET_LEVEL_LOW);
        }
    });
    // Queue the wake-up after Resume so suspended scripts cannot miss it.
    if mode == Mode::Active {
        let _ = window.eval("window.__studioIdle=false;document.dispatchEvent(new Event('studio-visibility'))");
    }
}

pub fn attach(window: &WebviewWindow) {
    let (size, pos, maximized) = {
        let state = window.state::<State>();
        let mut life = state.lifecycle.lock().unwrap();
        life.transition(Mode::Active);
        (life.size, life.position, life.maximized)
    };
    if let Some(size) = size { let _ = window.set_size(size); }
    if let Some(pos) = pos {
        if window.monitor_from_point(pos.x as f64, pos.y as f64).ok().flatten().is_some() {
            let _ = window.set_position(pos);
        }
    }
    if maximized { let _ = window.maximize(); }
    let app = window.app_handle().clone();
    window.on_window_event(move |event| {
        if !matches!(event, WindowEvent::Resized(_) | WindowEvent::Focused(true)) { return; }
        let Some(main) = app.get_webview_window("main") else { return };
        if !main.is_visible().unwrap_or(false) { return; }
        if let Ok(minimized) = main.is_minimized() {
            transition(&main, if minimized { Mode::Minimized } else { Mode::Active }, false, false);
        }
    });
}

pub fn hide(window: &WebviewWindow, suspend: bool, discard: bool) -> Result<(), String> {
    let maximized = window.is_maximized().unwrap_or(false);
    let minimized = window.is_minimized().unwrap_or(true);
    let geometry = if !maximized && !minimized {
        Some((window.inner_size().ok(), window.outer_position().ok()))
    } else { None };
    window.hide().map_err(|e| e.to_string())?;
    {
        let state = window.state::<State>();
        let mut life = state.lifecycle.lock().unwrap();
        life.maximized = maximized;
        if let Some((size, position)) = geometry {
            life.size = size;
            life.position = position;
        }
    }
    transition(window, Mode::Hidden, suspend, discard);
    Ok(())
}

pub fn reveal(app: &AppHandle) {
    if app.state::<super::Shutdown>().0.load(Ordering::SeqCst) { return; }
    if let Some(window) = app.get_webview_window("main") {
        transition(&window, Mode::Active, false, false);
        let _ = window.show();
        let _ = window.unminimize();
        let _ = window.set_focus();
        return;
    }
    if app.state::<State>().creating.swap(true, Ordering::SeqCst) { return; }
    let app = app.clone();
    // Creating a WebView synchronously inside a Windows message handler can deadlock.
    tauri::async_runtime::spawn_blocking(move || {
        if !app.state::<super::Shutdown>().0.load(Ordering::SeqCst) {
            if let Err(error) = super::create_main_window(&app) {
                eprintln!("Cannot reopen main window: {error}");
                if let Some(tray) = app.tray_by_id("main-tray") {
                    let _ = tray.set_tooltip(Some("Clash Studio · 窗口创建失败，请重试"));
                }
            }
        }
        app.state::<State>().creating.store(false, Ordering::SeqCst);
    });
}

pub fn collect(app: &AppHandle) {
    if !app.state::<State>().lifecycle.lock().unwrap().due(Instant::now()) { return; }
    let handle = app.clone();
    let _ = app.run_on_main_thread(move || {
        let Some(window) = handle.get_webview_window("main") else { return };
        if window.is_visible().unwrap_or(true) || handle.tray_by_id("main-tray").is_none() { return; }
        let state = handle.state::<State>();
        {
            let mut life = state.lifecycle.lock().unwrap();
            if !life.due(Instant::now()) { return; }
            life.transition(Mode::Parked);
        }
        if window.destroy().is_err() {
            state.lifecycle.lock().unwrap().transition(Mode::Hidden);
        } else {
            super::desktop::mark_unloaded(&handle);
        }
    });
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn late_completion_cannot_park_a_reopened_window() {
        let mut life = Lifecycle::default();
        let now = Instant::now();
        let first = life.transition(Mode::Hidden);
        life.transition(Mode::Active);
        let second = life.transition(Mode::Hidden);
        life.suspended(first, now);
        assert!(!life.due(now + PARK_AFTER));
        life.suspended(second, now);
        assert!(!life.due(now));
        assert!(life.due(now + PARK_AFTER));
        life.transition(Mode::Active);
        assert!(!life.due(now + PARK_AFTER));
    }
}
