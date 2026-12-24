# Freefall Reverse-Engineering Summary & Android Port

Source analyzed: [`walidboulanouar/freefall`](https://github.com/walidboulanouar/freefall) (MIT License, v0.3.x).

## 1. Original Architecture

Freefall separates reasoning ("brain") from OS observation & control ("client") across a strict WebSocket contract:

- **Python Brain (`src/freefall/`)**:
  - Hosts `ws://127.0.0.1:8765/v1/session` (`server/session.py`, `server/dispatch.py`).
  - Streams frames & audio into multi-provider planners (`openai`, `anthropic`, `gemini`, `openrouter`, `deepseek`, `chatgpt`, `ollama`/OpenAI-compatible, `fake:demo`) plus a fast decider layer (`decide/`).
  - Emits line-oriented commands (`commands.py`, `draw.py`) and safety/confirmation requests.
- **Wire Protocol (`protocol/freefall-protocol.v1.json`)**:
  - Text frames: JSON envelope `{type, id, session, ts, data}` (`additionalProperties: false`).
  - Binary frames: `>BdI` 13-byte big-endian header (`uint8 kind`, `float64 ts`, `uint32 seq`) + payload:
    - `1` = `screen_frame` (JPEG, client → brain)
    - `2` = `audio_in` (PCM16 24 kHz mono little-endian, client → brain)
    - `3` = `voice_out` (PCM16 24 kHz mono little-endian, brain → client)
  - Modes: `dry-run` (default), `guide` (never acts), `background` (Private mode), `drive`.
  - Capabilities: `ax.query`, `ax.elements`, `live`, `voice.out`, `draw`, `draw.visible`, `routines`.
- **Desktop Clients**:
  - macOS (`app/`, Swift): ScreenCaptureKit, AXUIElement, CGEvent, AppKit overlay, AVAudioEngine.
  - Windows (`clients/windows/`, Rust): Win32 capture, UI Automation, SendInput.
  - Linux (`clients/linux/`, Rust): X11/Wayland ScreenCast portal + PipeWire, AT-SPI over DBus.

## 2. Android Port Mapping (`android/`)

| Freefall Concept | Desktop (macOS / Linux) | Android Implementation (`android/`) |
|---|---|---|
| Wire contract & envelopes | `Protocol.swift` / `clients/protocol` | `protocol/ProtocolModels.kt` |
| Binary media framing (`>BdI`) | `MediaFrame.swift` / `media.rs` | `protocol/MediaFrameCodec.kt` |
| Coordinate mapping | `src/freefall/act/mapping.py` | `protocol/FrameMapper.kt` |
| Line command parser & `x-draw` | `src/freefall/commands.py` / `draw.py` | `protocol/CommandParser.kt` |
| Safety & privacy enforcement | `safety/`, `privacy.py` | `protocol/SafetyGate.kt` |
| Screen capture | ScreenCaptureKit / PipeWire / X11 | `service/ScreenCaptureService.kt` (`MediaProjection` + `ImageReader` JPEG) |
| Accessibility tree & actions | AXUIElement / AT-SPI / UIA | `service/FreefallAccessibilityService.kt` (`AccessibilityNodeInfo` + `dispatchGesture`) |
| Companion overlay & ink | AppKit window | `service/OverlayCompanionService.kt` (`SYSTEM_ALERT_WINDOW` pass-through canvas + floating pill) |
| Voice audio I/O | AVAudioEngine / Speech | `service/VoiceAudioManager.kt` (`AudioRecord` / `AudioTrack` 24 kHz PCM16 + `SpeechRecognizer`) |
| Session WebSocket client | URLSession / tokio-tungstenite | `service/FreefallSessionClient.kt` (OkHttp WebSocket) |
| Offline first-run demo | `fake:demo` | `protocol/OnDevicePlanner.kt` + `service/OnDeviceBrainEngine.kt` + native `service/NativeLlmEngine.kt` (`LiteRT-LM` `@Tool` calling, targeting **FunctionGemma 270M**) |
| Local saved routines | `routines.set` / `task.updated.routine` | `data/RoutinesStore.kt` |

## 3. Protocol & OS Differences to Note

1. **`SessionCreate.platform`:** The unmodified v1 schema only permits `macos | windows | linux`. The Android client sends `"linux"` so it connects cleanly to an unmodified Freefall brain without schema rejection.
2. **Hardware STOP shortcut:** Desktop uses double-`Esc`; Android listens for **double Volume Down** inside `FreefallAccessibilityService.onKeyEvent`, plus a persistent **STOP** button on the floating overlay pill and Talk screen.
3. **Password privacy:**
   - Nodes with `isPassword == true` never expose `text`, `contentDescription`, or children in `ax.elements`.
   - `type` / `type #N` into a password field is refused with `secure_field` unless `confirmed = true`.
   - Known password-manager packages (1Password, Bitwarden, KeePassDX, LastPass, Dashlane, Proton Pass, Enpass, NordPass) produce black frames when `Hide Password Managers` is enabled.
4. **Android OS requirements:**
   - `MediaProjection` prompts for user consent each capture session on Android 14+.
   - `AccessibilityService` and `SYSTEM_ALERT_WINDOW` must be enabled manually in Android Settings.
   - `android/app/src/main/res/xml/network_security_config.xml` restricts cleartext `ws://` traffic strictly to loopback (`127.0.0.1`, `localhost`, `10.0.2.2`) so USB `adb reverse tcp:8765 tcp:8765` works while remote hosts require `wss://`.
   - Native desktop key combos (`cmd+...`, arbitrary keyboard injection) are intentionally limited to Android global actions (`back`, `home`, `recents`, `notifications`, `power`).

## 4. Building & Running

### Option A — Android Studio (Recommended)
1. Open `android/` in Android Studio (JDK 17, Android SDK 35).
2. Let Gradle sync (Gradle 8.11.1, AGP 8.7.3, Kotlin 2.0.21).
3. Run unit tests (`./gradlew testDebugUnitTest`) or install directly to an Android 8.0+ (`minSdk 26`) phone.

### Option B — GitHub Actions CI
Push this branch to GitHub; `.github/workflows/android.yml` runs unit tests and uploads `freefall-android-debug` (`app-debug.apk`).

### Connecting to a real Freefall brain over USB
On your computer:
```bash
freefall brain --provider fake:demo --decider local
adb reverse tcp:8765 tcp:8765
```
On your phone: open **Settings** → disable **Offline Demo Mode** → keep `ws://127.0.0.1:8765/v1/session` → tap **Connect** on the **Talk** tab.
