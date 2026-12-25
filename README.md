<p align="center">
  <img src="app/src/main/res/drawable/skypilot_logo.png" alt="SkyPilot Logo" width="112" />
</p>

<h1 align="center">SkyPilot</h1>

<p align="center">
  <strong>Zero-backend BYOK autonomous Android phone-use agent</strong><br />
  On-device Sherpa-ONNX Whisper STT · OpenAI &amp; Gemini REST · Android Keystore AES-256-GCM · Compose M3
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--37)-0284C7?style=flat-square&logo=android&logoColor=white" />
  <img alt="Package" src="https://img.shields.io/badge/Package-com.ska.skypilot-14181F?style=flat-square" />
  <img alt="UI" src="https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-0369A1?style=flat-square" />
  <img alt="Backend" src="https://img.shields.io/badge/Backend-Zero%20Server%20(BYOK)-059669?style=flat-square" />
</p>

---

## Architecture

```text
┌───────────────────────────────────────────────────────────────────────────┐
│                         UI & State Layer (Compose M3)                     │
│  MainViewModel (StateFlow) ◀── EncryptedConfigStore (Keystore AES-GCM)    │
│  Screens: Console · Setup (Permission Checks) · Settings (BYOK / Voice)   │
└───────────────┬──────────────────────────────────────────┬────────────────┘
                │                                          │
                ▼                                          ▼
┌───────────────────────────────────────────┐  ┌────────────────────────────┐
│            Voice I/O Pipeline             │  │    AgentLoopController     │
│  AudioRecord (16 kHz PCM)                 │  │  Step Loop · Loop Guard    │
│   └─▶ SpeechSegmenter (Adaptive VAD +     │  │  OkHttp Cancel on Barge-In │
│       Pre-Roll + ZCR)                     │  │  Confirm Gate (Tap/Voice)  │
│   └─▶ SherpaOnDeviceEngine (Whisper int8) │  └──────┬─────────────┬───────┘
│  VoiceSpeaker (TTS, Auto Script Locale)   │         │             │
└───────────────────────────────────────────┘         ▼             ▼
┌───────────────────────────────────────┐  ┌────────────────────────────────┐
│   Accessibility & Perception Layer    │  │   System & Data Connectors     │
│  • UiTreeExtractor (110 nodes, state) │  │ • ContactsAndCallHelper        │
│  • MediaProjection Live JPEG Frame    │  │ • SkyPilotNotificationListener │
│  • DispatchGesture (Tap/Swipe/Pinch)  │  │ • DeviceControlHelper          │
│  • OEM-Smart Recents Dismiss / Clear  │  │   (App Index, Brightness, DND) │
│  • SystemOverlay (Orb, Canvas, Pill)  │  │ • Torch / Media / Clock / URL  │
└───────────────────────────────────────┘  └────────────────────────────────┘
```

---

## Core Technical Stack

- **Target / Min SDK**: API 24 – 37 (`compileSdk = 37`, `targetSdk = 37`, Java 11, Kotlin + KSP).
- **BYOK LLM Client (`ByokAiClient`)**:
  - Direct OkHttp 4 REST transport supporting **OpenAI-Compatible** (`/chat/completions`) and **Gemini Native** (`:generateContent`) endpoints.
  - True call cancellation bound to coroutine `CancellationException` for immediate voice barge-in abort + 1 automatic retry on transient `SocketTimeoutException` / `UnknownHostException`.
- **On-Device Voice Pipeline (`SpeechInputController` + `SherpaOnDeviceEngine`)**:
  - `AudioRecord` at 16 kHz PCM mono with adaptive noise-floor VAD, pre-roll ring buffer, zero-crossing-rate (ZCR) filtering, and `VOICE_COMMUNICATION` echo suppression while TTS speaks.
  - `Sherpa-ONNX` Whisper int8 streaming inference (`WHISPER_BASE` **Accurate** / `WHISPER_TINY` **Fast**), auto-language detection (`VoiceLanguageMode.AUTO`), hallucination filter (`OnDeviceVoiceSanitizer`), and on-demand HuggingFace model download tracking real stream bytes.
- **Voice Output (`VoiceSpeaker`)**:
  - Auto-detects Unicode script block (Devanagari `hi-IN`, Bengali `bn-IN`, Tamil `ta-IN`, Telugu `te-IN`, Gujarati `gu-IN`, Kannada `kn-IN`, Malayalam `ml-IN`, Punjabi `pa-IN`, Latin `en-IN`), strips URLs/markdown, and caps spoken output cleanly.
- **UI & Screen Perception**:
  - `UiTreeExtractor`: extracts up to 110 visible nodes with `text`, `contentDescription`, `hint`, `resourceId`, `className`, `clickable`, `editable`, `scrollable`, `selected`, `checked`, `enabled`, and screen center `(x, y)`.
  - `ScreenCaptureService`: optional foreground `MediaProjection` (`FOREGROUND_SERVICE_MEDIA_PROJECTION`) supplying downscaled JPEG frames for multimodal endpoints.
  - `DeviceControlHelper`: caches launchable app labels & package names (`3 min` TTL) with Hinglish/alias resolution (`gpay`, `yt`, `wa`, `insta`, etc.) injected into `PromptBuilder`.

---

## Agent Action Schema (`ActionJsonParser`)

Strict single-object JSON parsing (with markdown code-fence stripping and `[0..screenWidth, 0..screenHeight]` clamping):

### Touch, Navigation & UI Search
| Action | Key Parameters | Execution Mechanism |
| :--- | :--- | :--- |
| `tap` / `double_tap` / `long_press` | `x`, `y` | `GestureDescription` single/double stroke |
| `swipe` / `drag` | `x1`, `y1`, `x2`, `y2`, `hold_ms` | `GestureDescription` linear / continued stroke |
| `pinch_zoom` | `x`, `y`, `direction` (`in`/`out`), `span` | Dual concurrent diagonal strokes |
| `draw_path` | `points` (`[{x,y}]`), `duration_ms` | Multi-segment `Path` stroke |
| `tap_text` | `query` | Scores visible UI tree nodes + taps center |
| `scroll` / `scroll_find` | `direction`, `query`, `max_scrolls` | Iterative scroll with viewport-fingerprint end detection |
| `type` / `clear_text` / `select_all` | `text` | `ACTION_SET_TEXT` / `ACTION_SET_SELECTION` on focused/editable node |
| `copy_selection` / `paste` / `clipboard_set` / `press_enter` | `text` | `ACTION_COPY`, `ACTION_PASTE`, `ClipboardManager`, `ACTION_IME_ENTER` |
| `back` / `home` / `recents` | — | `GLOBAL_ACTION_BACK` / `HOME` / `RECENTS` |
| `close_current` | `mode` (`auto`/`popup`/`app`/`all`) | Popup dismiss first (`auto`), else Recents task-card swipe (vertical vs MIUI horizontal grid) or `"Clear all"` (`all`) + Home |
| `open_app` | `name_or_package` | Package lookup + alias/fuzzy launcher resolution |
| `annotate` | `x`, `y`, `label`, `shape` | Non-touch visual overlay marker (`OverlayManager`) |

### Calling, Contacts, Notifications & Messaging
| Action | Key Parameters | Execution Mechanism |
| :--- | :--- | :--- |
| `call_contact` | `target` (name or number) | `ContactsContract` fuzzy lookup -> `AwaitingConfirm` (tap or spoken *"haan/yes"*) -> `ACTION_CALL` (`ACTION_DIAL` fallback) |
| `dial_number` | `target` | Resolves number/contact and opens `ACTION_DIAL` |
| `toggle_speaker` | `mode` (`on`/`off`/`toggle`) | `AudioManager.setCommunicationDevice` (API 31+) / legacy `isSpeakerphoneOn` |
| `send_sms` | `phone`, `message` | Resolves contact name/number -> `ACTION_SENDTO` (`smsto:`) |
| `open_whatsapp` | `target`, `message` | Resolves phone/contact -> `https://wa.me/...` deep link (`com.whatsapp`) |
| `read_notifications` | `query` | Reads non-ongoing active notifications from `SkyPilotNotificationListenerService` |
| `reply_notification` | `target`, `message` | `AwaitingConfirm` -> `RemoteInput.addResultsToIntent` + `PendingIntent.send` |
| `dismiss_notification` | `target` (`all` or filter) | `NotificationListenerService.cancelNotification` |

### Device Controls, Utilities & Memory
| Action | Key Parameters | Execution Mechanism |
| :--- | :--- | :--- |
| `lock_screen` | — | `GLOBAL_ACTION_LOCK_SCREEN` (API 28+) |
| `set_brightness` | `level` (`0..100`), `delta` (`up`/`down`), `auto` | `Settings.System.SCREEN_BRIGHTNESS` / `_MODE` (`WRITE_SETTINGS`) |
| `set_dnd` | `mode` (`on`/`off`/`priority`/`alarms`/`silent`/`toggle`) | `NotificationManager.setInterruptionFilter` |
| `toggle_torch` | `mode` (`on`/`off`/`toggle`) | `CameraManager.setTorchMode` + `TorchCallback` sync |
| `media_control` | `command` (`play_pause`/`next`/`previous`/`stop`) | `AudioManager.dispatchMediaKeyEvent` |
| `set_alarm` / `set_timer` | `hour`, `minute` / `seconds`, `label` | `AlarmClock.ACTION_SET_ALARM` / `ACTION_SET_TIMER` (`EXTRA_SKIP_UI`) |
| `open_camera` / `open_settings` / `open_url` / `web_search` | `mode`/`section`/`url`/`query` | `MediaStore`, `Settings.ACTION_*`, `ACTION_VIEW` (`http`/`https` only) |
| `volume` / `share_text` / `notifications` / `quick_settings` / `take_screenshot` | `direction`/`text` | `AudioManager`, `ACTION_SEND`, Global Actions |
| `remember` / `forget` | `fact`/`query` | Persists/removes facts in encrypted `UserMemoryProfile` |
| `ask_confirm` / `wait` / `done` | `reason`/`ms`/`summary` | Confirm gate (`true`/`false`), interruptible delay, loop termination |

---

## Endpoint Presets

| Preset | Format | Base URL | Default Model |
| :--- | :--- | :--- | :--- |
| **OpenAI** | OpenAI-Compatible | `https://api.openai.com/v1` | `gpt-4o` |
| **OpenRouter** | OpenAI-Compatible | `https://openrouter.ai/api/v1` | `google/gemini-3.5-flash-lite` |
| **Gemini** | Gemini Native | `https://generativelanguage.googleapis.com/v1beta` | `gemini-3.5-flash-lite` |
| **NVIDIA** | OpenAI-Compatible | `https://integrate.api.nvidia.com/v1` | `qwen/qwen4-35b-a3b` |
| **Local** | OpenAI-Compatible | `http://10.0.2.2:11434/v1` | `llama3.2-vision` |

> `network_security_config.xml` restricts cleartext HTTP strictly to `localhost`, `127.0.0.1`, and `10.0.2.2`.

---

## Permissions Matrix

| Permission / Access | Scope | Purpose |
| :--- | :--- | :--- |
| `BIND_ACCESSIBILITY_SERVICE` | Core | UI tree extraction, gestures, text actions, global actions (`lock_screen`, `recents`, `home`) |
| `SYSTEM_ALERT_WINDOW` | Core | Floating orb, overlay canvas markers, live confirmation bar |
| `RECORD_AUDIO` | Core | Offline Sherpa-ONNX Whisper voice input & hands-free confirmation |
| `READ_CONTACTS` | Copilot | Local `ContactsContract` lookup for calls, SMS, and WhatsApp |
| `CALL_PHONE` | Copilot | Direct `ACTION_CALL` placement after confirmation (`ACTION_DIAL` fallback if denied) |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Copilot | Background notification summaries, dismissal, and `RemoteInput` replies |
| `WRITE_SETTINGS` | Copilot | Screen brightness & auto-brightness adjustment |
| `ACCESS_NOTIFICATION_POLICY` | Copilot | Do Not Disturb (`InterruptionFilter`) switching |
| `POST_NOTIFICATIONS` / `MediaProjection` | Optional | API 33+ foreground service notification + Live Frame JPEG stream |
| `SET_ALARM` / `MODIFY_AUDIO_SETTINGS` / `INTERNET` | Install-time | Clock intents, speakerphone audio routing, BYOK REST & model downloads |

---

## Security & Verification

- **Key Storage (`EncryptedConfigStore`)**: API keys and custom memory/instructions encrypted at rest with `AndroidKeyStore` (`AES/GCM/NoPadding`, `android:allowBackup="false"`).
- **Hands-Free Safety**: Destructive/external triggers (`call_contact`, `reply_notification`, `ask_confirm`) pause execution at `AgentPhase.AwaitingConfirm` and accept explicit UI tap or token-matched voice approval (`matchesConfirmDecision`).
- **Build & Test**:
  ```bash
  ./gradlew assembleDebug
  ./gradlew :app:testDebugUnitTest
  ./gradlew :app:lintDebug
  ```
