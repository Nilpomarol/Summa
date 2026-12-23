// Without this a release build opens a console beside its window.
#![cfg_attr(not(debug_assertions), windows_subsystem = "windows")]

mod snap;

use std::error::Error;
use std::fs::{self, File};
use std::io::{BufRead, BufReader, Write};
use std::os::windows::process::CommandExt;
use std::path::{Path, PathBuf};
use std::process::{Child, ChildStdin, Command, Stdio};
use std::sync::{Arc, OnceLock, RwLock};
use std::thread;
use std::time::Duration;

use serde_json::Value;
use tauri::ipc::Response;
use tauri::menu::MenuBuilder;
use tauri::tray::{MouseButton, MouseButtonState, TrayIconBuilder, TrayIconEvent};
use tauri::webview::PageLoadEvent;
use tauri::{AppHandle, Manager, RunEvent, State, WebviewWindowBuilder, WindowEvent};
use tauri_plugin_notification::NotificationExt;
use tauri_plugin_window_state::StateFlags;

const CREATE_NO_WINDOW: u32 = 0x0800_0000;

/// Started by Windows at sign-in: straight to the tray.
const IN_TRAY: &str = "--tray";
const TRAY: &str = "tray";

// What is said outside the page; the rest is in `strings.ts`.
const OPEN: &str = "Obre Summa";
const QUIT: &str = "Surt";
const STAYS_TITLE: &str = "Summa segueix oberta";
const STAYS: &str = "És a la safata del sistema, per sincronitzar amb el mòbil. Per tancar-la del tot, botó dret a la icona i «Surt».";

/// The service in use: another one once `restart` has replaced it.
struct Current(RwLock<Arc<Service>>);

impl Current {
    fn get(&self) -> Arc<Service> {
        self.0.read().expect("never poisoned").clone()
    }
}

/// The trial has a name, a folder and data of its own; so does any build for development, which must never open the real data.
fn is_trial(app: &AppHandle) -> bool {
    cfg!(debug_assertions) || app.config().identifier.ends_with(".prova")
}

/// The Kotlin service behind the interface, alive for as long as this is.
struct Service {
    key: String,
    /// Where it listens, once it does, or why it never will.
    port: Arc<OnceLock<Result<u16, String>>>,
    /// Held open: the service ends when this closes, however the app ends.
    _input: Option<ChildStdin>,
}

impl Service {
    /// One that cannot even be started answers every request with why, so that the page can tell it.
    fn new(app: &AppHandle) -> Self {
        let folders = || -> tauri::Result<_> {
            let path = app.path();
            Ok((path.resource_dir()?, path.app_local_data_dir()?))
        };
        folders()
            .map_err(Into::into)
            // Without its \\?\ prefix, which Java's class path does not understand.
            .and_then(|(resources, data)| {
                Self::start(dunce::simplified(&resources), &data, is_trial(app))
            })
            .unwrap_or_else(|error| Self {
                key: String::new(),
                port: Arc::new(OnceLock::from(Err(error.to_string()))),
                _input: None,
            })
    }

    fn start(resources: &Path, data: &Path, trial: bool) -> Result<Self, Box<dyn Error>> {
        fs::create_dir_all(data)?;
        // The real one is where the app before this one left it, which the service knows.
        let mut database = PathBuf::from("--installed");
        if trial {
            database = data.join("prova.db");
            if !database.exists() {
                fs::copy(resources.join("demo.db"), &database)?;
            }
        }
        let log = data.join("service.log");
        let mut child: Child = Command::new(resources.join("service/runtime/bin/java.exe"))
            .args([
                "-XX:+UseSerialGC",
                "-XX:TieredStopAtLevel=1",
                "-Xms16m",
                "-Xmx512m",
            ])
            // What it loads, kept after the first run so that the next ones start faster.
            .arg("-XX:+AutoCreateSharedArchive")
            .arg(format!(
                "-XX:SharedArchiveFile={}",
                data.join("service.jsa").display()
            ))
            .arg(format!(
                "-Dorg.sqlite.lib.path={}",
                resources.join("service/lib").display()
            ))
            .arg("-cp")
            .arg(resources.join("service/lib/*"))
            .arg("com.gestorfinances.desktop.ServerKt")
            .arg(&database)
            .stdin(Stdio::piped())
            .stdout(Stdio::piped())
            .stderr(File::create(&log)?)
            .creation_flags(CREATE_NO_WINDOW)
            .spawn()?;

        let mut random = [0u8; 32];
        getrandom::fill(&mut random)?;
        let key: String = random.iter().map(|byte| format!("{byte:02x}")).collect();
        let mut input = child.stdin.take().expect("piped");
        writeln!(input, "{key}")?;

        let port = Arc::new(OnceLock::new());
        let found = port.clone();
        let output = BufReader::new(child.stdout.take().expect("piped"));
        thread::spawn(move || {
            // Reads on to the end, so that the service never blocks on a full pipe.
            for line in output.lines().map_while(Result::ok) {
                if let Some(number) = line.strip_prefix("Listening on ") {
                    let _ = found.set(number.parse().map_err(|_| line.clone()));
                }
            }
            let _ = found.set(Err(log.display().to_string()));
        });
        Ok(Self {
            key,
            port,
            _input: Some(input),
        })
    }
    /// A read of `path`, or a write when there is a `body`. With no `limit` it takes what it takes:
    /// a restore, or as long as a window to pick a folder is open.
    fn ask(
        &self,
        path: &str,
        body: Option<Value>,
        limit: Option<Duration>,
    ) -> Result<String, String> {
        let port = self.port.wait().clone()?;
        let url = format!("http://127.0.0.1:{port}/api/{path}");
        let authorization = format!("Bearer {}", self.key);
        let answer = match body {
            None => ureq::get(url)
                .config()
                .timeout_global(limit)
                .build()
                .header("Authorization", authorization)
                .call(),
            Some(body) => ureq::post(url)
                .config()
                .timeout_global(limit)
                .build()
                .header("Authorization", authorization)
                .send(body.to_string()),
        };
        let text = answer.and_then(|mut answer| {
            answer
                .body_mut()
                .with_config()
                .limit(u64::MAX)
                .read_to_string()
        });
        text.map_err(|error| error.to_string())
    }
}

/// What the interface asks of the service. It passes through here so that neither the port nor the
/// key is ever in the page.
#[tauri::command(async)]
fn api(service: State<Current>, path: String, body: Option<Value>) -> Result<Response, String> {
    service.get().ask(&path, body, None).map(Response::new)
}

/// Another service in the place of one that no longer answers; the old one, if it is still there, ends with its input.
#[tauri::command(async)]
fn restart(app: AppHandle, service: State<Current>) {
    *service.0.write().expect("never poisoned") = Arc::new(Service::new(&app));
}

/// Brings the window forward, or makes it when the app was only in the tray.
fn open(app: &AppHandle) {
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.unminimize();
        let _ = window.show();
        let _ = window.set_focus();
        return;
    }
    let app = app.clone();
    // Not in the event loop, which making a window waits for.
    thread::spawn(move || {
        let made = WebviewWindowBuilder::from_config(&app, &app.config().app.windows[0])
            .and_then(|window| window.build());
        if made.is_ok() {
            show_tray(&app, false);
        }
    });
}

/// The icon is there while there is no window: it is the way back to it.
fn show_tray(app: &AppHandle, visible: bool) {
    if let Some(tray) = app.tray_by_id(TRAY) {
        let _ = tray.set_visible(visible);
    }
}

/// The window has been closed: the app goes on in the tray while it listens for the phone, and ends otherwise.
fn close(app: &AppHandle) {
    let closing: Value = app
        .state::<Current>()
        .get()
        .ask("closing", Some(Value::Null), Some(Duration::from_secs(3)))
        .ok()
        .and_then(|answer| serde_json::from_str(&answer).ok())
        .unwrap_or_default();
    if closing["stays"] != true {
        return app.exit(0);
    }
    show_tray(app, true);
    // Closed and not only hidden: the page is most of the memory the app takes.
    if let Some(window) = app.get_webview_window("main") {
        let _ = window.destroy();
    }
    if closing["tell"] == true {
        let notice = app.notification().builder().title(STAYS_TITLE).body(STAYS);
        let _ = notice.show();
    }
}

fn main() {
    tauri::Builder::default()
        // First, so that a second start only brings this window forward; Windows' own at sign-in does not.
        .plugin(tauri_plugin_single_instance::init(|app, args, _| {
            if !args.iter().any(|arg| arg == IN_TRAY) {
                open(app);
            }
        }))
        .plugin(tauri_plugin_notification::init())
        .plugin(tauri_plugin_autostart::Builder::new().arg(IN_TRAY).build())
        .plugin(
            tauri_plugin_window_state::Builder::new()
                .with_state_flags(StateFlags::SIZE | StateFlags::POSITION | StateFlags::MAXIMIZED)
                .build(),
        )
        .setup(|app| {
            app.manage(Current(RwLock::new(Arc::new(Service::new(app.handle())))));

            let in_tray = std::env::args().any(|arg| arg == IN_TRAY);
            let menu = MenuBuilder::new(app)
                .text("open", OPEN)
                .text("quit", QUIT)
                .build()?;
            let tray = TrayIconBuilder::with_id(TRAY)
                .icon(app.default_window_icon().expect("in the bundle").clone())
                .tooltip(&app.package_info().name)
                .menu(&menu)
                .show_menu_on_left_click(false)
                .on_menu_event(|app, event| match event.id().as_ref() {
                    "open" => open(app),
                    _ => app.exit(0),
                })
                .on_tray_icon_event(|tray, event| {
                    if let TrayIconEvent::Click {
                        button: MouseButton::Left,
                        button_state: MouseButtonState::Up,
                        ..
                    } = event
                    {
                        open(tray.app_handle());
                    }
                })
                .build(app)?;
            tray.set_visible(in_tray)?;

            let app = app.handle().clone();
            if !in_tray {
                open(&app);
                return Ok(());
            }
            thread::spawn(move || {
                let phone: Value = app
                    .state::<Current>()
                    .get()
                    .ask("phone", None, None)
                    .ok()
                    .and_then(|answer| serde_json::from_str(&answer).ok())
                    .unwrap_or_default();
                // With sync turned off since, there is nothing to wait for in the tray.
                if phone["code"].is_null() || phone["keepListening"] != true {
                    open(&app);
                }
            });
            Ok(())
        })
        // Shown once there is something in it, not as an empty white window.
        .on_page_load(|webview, page| {
            if page.event() == PageLoadEvent::Finished {
                let _ = webview.window().show();
            }
        })
        .on_window_event(|window, event| {
            if let WindowEvent::CloseRequested { api, .. } = event {
                api.prevent_close();
                let _ = window.hide();
                let app = window.app_handle().clone();
                thread::spawn(move || close(&app));
            }
        })
        .invoke_handler(tauri::generate_handler![api, restart, snap::snap_area])
        .build(tauri::generate_context!())
        .expect("the app could not start")
        .run(|_, event| {
            // Without a window it goes on in the tray; only `exit` ends it.
            if let RunEvent::ExitRequested {
                code: None, api, ..
            } = event
            {
                api.prevent_exit();
            }
        });
}
