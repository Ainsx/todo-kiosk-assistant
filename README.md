# Todo Kiosk Assistant

A dedicated, offline-first todo & voice assistant kiosk — built to turn an old,
otherwise-unused Android phone into a single-purpose device instead of letting
it collect dust.

It's a [Capacitor](https://capacitorjs.com/)-wrapped PWA set as the phone's
default Home launcher, locked into [Lock Task / kiosk
mode](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode)
via Device Owner, with its own custom lock screen in place of the system one.

Built with [Claude Code](https://claude.com/claude-code).

## Features

- **Todos** — add, check off, delete, due dates, priority levels, recurring
  tasks (daily/weekly/monthly, roll forward on completion), due-date local
  notifications.
- **Groups** — tasks can be organized into named groups (e.g. "Setup",
  "Active Directory") that auto-collapse into dropdowns; move a task between
  groups from a per-task dropdown, or create a new (even empty) group with a
  button.
- **Google Calendar** (read-only) — pulls events from a secret iCal URL you
  provide, shown alongside tasks on the Calendar tab.
- **Ask** — a chat tab that calls the Claude API directly from the device
  (`api.anthropic.com`) using an API key you paste in Settings. An optional
  on-device [llama.cpp](https://github.com/ggml-org/llama.cpp) model
  (Qwen2.5-0.5B) is also wired up for fully offline Q&A.
- **Kiosk mode** — the app is pinned to the foreground via Android's Lock
  Task API, the notification shade is blocked, and the device is set as a
  Device Owner so this can all be configured without a factory-fresh
  "provisioning" flow.
- **In-app quick controls** — Wi-Fi (with network scan + connect), Airplane
  mode, Bluetooth, flashlight, and brightness, all reachable from Settings
  since the system quick-settings shade is blocked in kiosk mode.
- **Custom "Shape Unlock"** — replaces the system PIN/pattern lock with your
  own ordered sequence of 3–6 emoji/shapes, scattered at new random positions
  every time the screen wakes.
- **Dark, sideloaded keyboard** — ships with
  [AnySoftKeyboard](https://github.com/AnySoftKeyboard/AnySoftKeyboard)
  support in mind, for devices too old to get a real system dark mode.

## Architecture

Everything is **local-first**: tasks live in a JSON file on the device (in a
folder [Syncthing](https://syncthing.net/) can mirror to a computer), and
chat history / API key / calendar URL live in the WebView's `localStorage`.
Nothing is sent anywhere except direct, on-device calls to
`api.anthropic.com` when you use "Ask".

```
public/index.html         Entire app: HTML + CSS + JS, one file
android/                  Capacitor-generated native Android project
  app/src/main/java/.../  Native plugins (Kiosk, DeviceControls, LocalLlm)
                          + MainActivity, BootReceiver, AdminReceiver
server.js                 Optional local dev server (for testing in a
                           regular browser instead of on-device)
```

Native plugins exposed to the web layer:

- `KioskPlugin` — enable/disable kiosk (Lock Task) mode, open the system
  keyboard/sound settings despite kiosk mode blocking other apps, and notify
  the page when the screen turns on (so it can show the custom unlock
  overlay).
- `DeviceControlsPlugin` — Wi-Fi scan/connect/toggle, Airplane mode,
  Bluetooth, flashlight, screen brightness.
- `LocalLlmPlugin` — runs a local GGUF model for fully offline "Ask".

## Building it

```bash
npm install
npx cap sync android
cd android
./gradlew assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

## Setting a device up as a kiosk

These steps assume a device with **no Google account signed in** (Device
Owner provisioning requires a "clean" device):

```bash
# Make this app the default Home launcher
adb shell cmd package set-home-activity com.ainsx.todoassistant/.MainActivity

# Make this app the Device Owner (enables kiosk / Lock Task mode)
adb shell dpm set-device-owner com.ainsx.todoassistant/.AdminReceiver
```

From there, kiosk mode, the custom unlock screen, and the in-app quick
controls can all be turned on/off from the app's own Settings tab — no
further `adb` needed.

## Privacy

- Tasks, chat history, your Anthropic API key, and your calendar URL never
  leave the device except for the two calls you opt into (Claude and your
  calendar's iCal feed) — there's no server or account tied to this project.
- No secrets are stored in this repository. The API key and calendar URL
  fields in the app start empty; you fill them in from the device itself.

## License

MIT
