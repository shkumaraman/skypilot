<p align="center">
  <img src="app/src/main/res/drawable/skypilot_logo.png" alt="SkyPilot Logo" width="112" />
</p>

<h1 align="center">SkyPilot</h1>

<p align="center">
  <strong>Zero-backend BYOK Android phone-use agent</strong><br />
  Offline IndicConformer INT8 (22 Indian languages + English) · OpenAI &amp; Gemini REST · Scheduled Automation · Zero-Key Web Search · Keystore AES-256-GCM
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--37)-0284C7?style=flat-square&logo=android&logoColor=white" />
  <img alt="Package" src="https://img.shields.io/badge/Package-com.ska.skypilot-14181F?style=flat-square" />
  <img alt="UI" src="https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-0369A1?style=flat-square" />
  <img alt="Backend" src="https://img.shields.io/badge/Backend-Zero%20Server%20(BYOK)-059669?style=flat-square" />
</p>

---

## Requirements & Build

- **SDK**: `minSdk = 24`, `compileSdk = 37`, `targetSdk = 37`
- **Toolchain**: Kotlin + KSP, Jetpack Compose M3, Java 11
- **No build-time API keys** — endpoints and keys are configured in-app and encrypted locally via `AndroidKeyStore` (`AES-256-GCM`).

```bash
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

## Project Layout (`app/src/main/java/com/example/`)

| Package / File | Responsibility |
| :--- | :--- |
| `SkyPilotApp.kt` | App container wiring config, AI/search clients, overlay, agent loop, voice, and local commands |
| `agent/` | Step-by-step agent loop (stuck protection, task plan, voice barge-in), local 0-token command router, and skill cache |
| `network/` | OpenAI-compatible & Gemini REST client, hybrid semantic/keyword RAG, prompt builder, and zero-key web search |
| `accessibility/` | Accessibility gesture/text/scroll execution, keyboard-safe gesture clamping, and UI tree extraction |
| `capture/` | `MediaProjection` on-demand screen capture |
| `voice/` | Offline `sherpa-onnx` IndicConformer STT, adaptive far-field VAD + audio capture, and TTS output |
| `device/` | App launcher index, torch, brightness, DND, contacts/calls, and canvas drawing helpers |
| `notifications/` | Notification listener for reading, dismissing, and inline replies |
| `schedules/` | Room-backed scheduled tasks, exact alarms, boot/time re-scheduling, lock-screen handling, and runner service |
| `overlay/` | Material 3 floating orb, task plan / confirmation cards, and gesture pass-through safety |
| `ui/` | Compose M3 screens: Navigation drawer (`Tasks`, `Settings`, `Help & Feedback`), `Console`, `Setup`, `API`, `Preferences` |
| `config/` & `model/` | Encrypted local config store, agent actions, model presets, and 22 Indian languages + English modes |

## Core Capabilities

- **Offline Voice STT (`sherpa-onnx`)**: Downloads quantized IndicConformer models on demand for English (India) and 22 Indian languages. Uses far-field audio preprocessing (hardware noise suppression + AGC, high-pass filter, adaptive VAD) and pauses automatically during phone calls without stealing media focus.
- **BYOK AI & Hybrid Memory**: Connects directly to OpenAI-compatible or Gemini REST endpoints using your own API key. Combines keyword/bigram/IDF RAG with optional embedding-based semantic memory, silent on-demand `see_screen` vision, zero-token local device commands, unlimited steps with loop/stuck protection, and keyboard-safe gestures.
- **Zero-Key Web Search**: Built-in `search_web` (DuckDuckGo Lite with Wikipedia fallback) and `read_url` reader with private/local network SSRF filtering.
- **Scheduled Tasks (`Tasks` in drawer)**:
  - **Prompt** or **Media/Message** queue modes, with an optional **Target App** pre-launched locally before invoking the agent.
  - Supports Photo Picker images copied to private app storage, per-item repeat counts, optional staggered per-item scheduling on the same date, and completed-item tracking.
  - Uses exact alarms (`AlarmManager`) with wake-up support: runs immediately if unlocked, swipes non-secure locks locally, or posts a tap-to-run notification behind secure locks (PIN/pattern/biometric). Clipboard image URIs are prepared only right when sending.

## Permissions & Safety

- **Required at runtime**: Accessibility Service, Display over other apps (`SYSTEM_ALERT_WINDOW`), Microphone (`RECORD_AUDIO`).
- **Optional**: Exact Alarms (API 31+), Notifications (API 33+), Screen Capture (`MediaProjection`), Contacts & Phone, Notification Access, System/DND settings.
- **Confirmations**: Interactive calls, notification replies, and explicit confirmations always pause for user approval.
- **Sideloaded APKs (Android 13+)**: Enable **App info → ⋮ → Allow restricted settings** before turning on Accessibility.
- **Tests**: Unit and Robolectric tests cover action parsing, prompt/RAG logic, gesture clamping, audio preprocessing, web safety, and task scheduling (`./gradlew :app:testDebugUnitTest`).

