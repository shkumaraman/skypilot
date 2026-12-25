<p align="center">
  <img src="app/src/main/res/drawable/skypilot_logo.png" alt="SkyPilot Logo" width="112" />
</p>

<h1 align="center">SkyPilot</h1>

<p align="center">
  <strong>Zero-backend BYOK autonomous Android phone-use agent</strong><br />
  Offline IndicConformer INT8 STT (22 Indian languages + English) · Zero-Token Local Router · OpenAI &amp; Gemini REST · Keystore AES-256-GCM · Compose M3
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
│  Screens: Console · Setup (2×2 Permission Grid) · Settings (BYOK / Voice) │
└───────────────┬──────────────────────────────────────────┬────────────────┘
                │                                          │
                ▼                                          ▼
┌───────────────────────────────────────────┐  ┌────────────────────────────┐
│            Voice I/O Pipeline             │  │  Command & Agent Routing   │
│  AudioRecord (16 kHz PCM + NoiseSuppress) │  │  LocalCommandRouter        │
│   └─▶ Adaptive RMS VAD + 320 ms Pre-Roll  │  │   (0-token instant device  │
│   └─▶ IndicConformerEngine (NeMo-CTC INT8)│  │    actions & confirm sets) │
│  IndicModelManager (per-language HF DL)   │  │  AgentLoopController       │
│  VoiceSpeaker (TTS, Auto Script Locale)   │  │   (Smart vision gating,    │
│  Stays ON during media · pauses on calls  │  │    barge-in OkHttp cancel) │
└───────────────────────────────────────────┘  └──────┬─────────────┬───────┘
                                                      │             │
                                                      ▼             ▼
┌───────────────────────────────────────┐  ┌────────────────────────────────┐
│   Accessibility & Perception Layer    │  │   System & Data Connectors     │
│  • UiTreeExtractor (110 nodes, state) │  │ • ContactsAndCallHelper        │
│  • MediaProjection JPEG (720p, Q78)   │  │ • SkyPilotNotificationListener │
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
- **Offline Voice Pipeline (`SpeechInputController` + `IndicConformerEngine` + `IndicModelManager`)**:
  - Zero Google `SpeechRecognizer` dependency and zero system beep sounds.
  - `AudioRecord` (`VOICE_RECOGNITION`, 16 kHz mono PCM) with optional `NoiseSuppressor`, adaptive noise-floor RMS VAD, 320 ms pre-roll ring buffer, and TTS self-echo frame discarding.
  - **AI4Bharat IndicConformer (INT8 NeMo-CTC)** via `sherpa-onnx` (`com.bihe0832.android:lib-sherpa-onnx:8.6.10`) with greedy CTC decoding across **all 22 official Indian languages** (~188 MB per language) plus **English** (`en/`, ~167 MB).
  - Models are downloaded on demand per language from [`parismitaglobalsolutions/indicconformer-sherpa-onnx`](https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx) (English uses `en/tokens.txt`; all 22 Indian languages share root `tokens.txt`), with atomic `.part` writes, cancel/delete controls in Settings, and automatic cleanup of any legacy `whisper_small/` folder.
  - Strictly honors the **Continuous Mic** toggle in Settings:
    - **ON**: stays continuously active even while videos, music, or other media play (no audio focus theft); pauses only during active phone/VoIP calls and resumes ~3.5 s after the call ends.
    - **OFF**: runs single-utterance capture on mic tap only.
  - `VoiceLanguageMode.AUTO` resolves to the device locale when supported (defaulting to Hindi `hi`).
- **Voice Output (`VoiceSpeaker`)**:
  - Auto-detects Unicode script block (Devanagari `hi-IN`, Bengali `bn-IN`, Tamil `ta-IN`, Telugu `te-IN`, Gujarati `gu-IN`, Kannada `kn-IN`, Malayalam `ml-IN`, Punjabi `pa-IN`, Latin `en-IN`), strips URLs/markdown, and caps spoken output cleanly.
- **Zero-Token Local Command Router (`LocalCommandRouter`)**:
  - Handles simple single-step commands instantly on device without calling the LLM: torch, volume, brightness (`%`/auto/up/down), DND, speakerphone, media playback, camera, settings sections, exact installed app launch, screenshot, lock screen, back/home/recents, notifications, quick settings, and offline time/date.
  - Supports English, Hinglish, Hindi, Bengali, Tamil, Telugu, Marathi, Gujarati, Punjabi, Kannada, Malayalam, Odia, Urdu, Assamese, and Nepali phrases, plus multilingual Stop/Pause/Resume and Yes/No confirm matching.
  - Safety guards fall back to the LLM on multi-step connectors, negations, or non-time/date questions.
- **Smart Token & Screen Perception**:
  - `UiTreeExtractor`: extracts up to `110` visible nodes with text, content description, hint, resource ID, class, interaction flags, and screen center `(x, y)`.
  - `PromptBuilder`: trims prompts with `MAX_ENCODED_NODES = 85`, `MAX_PROMPT_HISTORY = 10`, `MAX_MEMORY_CHARS = 3200`, scored app-hint matching (top 8), and smart screenshot gating (`shouldAttachScreenshot`) so Live Frames are attached only when visually needed.
  - `ScreenCaptureService`: optional foreground `MediaProjection` (`MAX_FRAME_EDGE = 720`, `JPEG_QUALITY = 78`, `1000 ms` active / `5000 ms` idle throttle).
  - `DeviceControlHelper`: caches launchable app labels & package names (`3 min` TTL) with Hinglish/alias resolution (`gpay`, `yt`, `wa`, `insta`, etc.).

---

## Agent Action Schema (`ActionJsonParser`)

Strict single-object JSON parsing (with markdown code-fence stripping and `[0..screenWidth, 0..screenHeight]` clamping):

### Touch, Navigation & UI Search
| Action | Key Parameters | Execution Mechanism |
| :--- | :--- | :--- |
| `tap` / `double_tap` / `long_press` | `x`, `y` | `GestureDescription` single/double stroke |
| `swipe` / `drag` | `x1`, `y1`, `x2`, `y2`, `hold_ms` | `GestureDescription` linear / continued stroke |
| `pinch_zoom` | `x`, `y`, `direction` (`in`/`out`), `span` | Dual concurrent diagonal strokes |
| `draw_path` / `draw_text` | `points` (`[{x,y}]`), `duration_ms` / `text`, `cx`, `cy` | Multi-segment `Path` stroke / vector glyph strokes on canvas |
| `tap_text` | `query` | Scores visible UI tree nodes + taps center |
| `scroll` / `scroll_find` | `direction`, `query`, `max_scrolls` | Iterative scroll with viewport-fingerprint end detection |
| `type` / `clear_text` / `select_all` | `text` | `ACTION_SET_TEXT` / `ACTION_SET_SELECTION` on focused/editable node |
| `copy_selection` / `paste` / `clipboard_set` / `press_enter` | `text` | `ACTION_COPY`, `ACTION_PASTE`, `ClipboardManager`, `ACTION_IME_ENTER` |
| `back` / `home` / `recents` | — | `GLOBAL_ACTION_BACK` / `HOME` / `RECENTS` |
| `close_current` | `mode` (`auto`/`popup`/`app`/`all`) | Popup dismiss first (`auto`), else Recents task-card swipe or `"Clear all"` (`all`) + Home |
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
| `ask_user` / `ask_confirm` / `wait` / `done` | `question`/`reason`/`ms`/`summary` | Spoken/typed reply gate, confirm gate, interruptible delay, loop termination |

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

`SetupScreen` renders all permissions in a compact **2×2 tile grid** (with a collapsible Android 13+ Restricted Settings guide):

| Permission / Access | Scope | Purpose |
| :--- | :--- | :--- |
| `BIND_ACCESSIBILITY_SERVICE` | Core | UI tree extraction, gestures, text actions, global actions (`lock_screen`, `recents`, `home`) |
| `SYSTEM_ALERT_WINDOW` | Core | Floating orb, overlay canvas markers, live confirmation bar |
| `RECORD_AUDIO` | Core | Offline IndicConformer voice input & hands-free confirmation |
| `POST_NOTIFICATIONS` | Optional | API 33+ foreground service notification status |
| `READ_CONTACTS` | Optional | Local `ContactsContract` lookup for calls, SMS, and WhatsApp |
| `CALL_PHONE` | Optional | Direct `ACTION_CALL` placement after confirmation (`ACTION_DIAL` fallback if denied) |
| `BIND_NOTIFICATION_LISTENER_SERVICE` | Optional | Notification summaries, dismissal, and `RemoteInput` replies |
| `WRITE_SETTINGS` | Optional | Screen brightness & auto-brightness adjustment |
| `ACCESS_NOTIFICATION_POLICY` | Optional | Do Not Disturb (`InterruptionFilter`) switching |
| `MediaProjection` | Optional | On-demand Live Frame JPEG stream for vision models |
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
