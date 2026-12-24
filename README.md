<p align="center">
  <img src="app/src/main/res/drawable/skypilot_logo.png" alt="SkyPilot Logo" width="112" />
</p>

<h1 align="center">SkyPilot</h1>

<p align="center">
  <strong>Standalone, zero-backend BYOK autonomous Android phone-use agent</strong><br />
  Floating icon voice control · Dual OpenAI / Gemini REST client · On-device Keystore encryption · Material 3 Light UI
</p>

<p align="center">
  <img alt="Platform" src="https://img.shields.io/badge/Android-7.0%2B%20(API%2024--37)-0284C7?style=flat-square&logo=android&logoColor=white" />
  <img alt="Package" src="https://img.shields.io/badge/Package-com.ska.skypilot-14181F?style=flat-square" />
  <img alt="UI" src="https://img.shields.io/badge/UI-Jetpack%20Compose%20M3-0369A1?style=flat-square" />
  <img alt="Backend" src="https://img.shields.io/badge/Backend-Zero%20Server%20(BYOK)-059669?style=flat-square" />
</p>

---

## Overview

**SkyPilot** is a native Kotlin Android application inspired by Skydive. Start it to float the **SkyPilot icon orb** over any app—tap the icon, speak your command, and watch it execute autonomously across your device.

Everything runs strictly on-device with **zero backend servers**. Your API key is encrypted with hardware-backed **Android Keystore (AES-256-GCM)** and sent directly from your phone to the endpoint you choose.

---

## Key Features

- **Floating App Icon + Instant Voice Control**
  - Launching SkyPilot places a draggable frosted **SkyPilot logo orb** over any screen.
  - Tap the icon to start `SpeechRecognizer` listening immediately—speak naturally and the command runs right away.
  - Long-press the orb (or tap **Hide**) to dismiss it anytime; interrupt or redirect mid-task without restarting.
- **Zero-Backend BYOK Settings**
  - Switch between **OpenAI-Compatible** (`/chat/completions`) and **Gemini Native** (`:generateContent`) REST formats.
  - One-tap **Quick Presets** for **OpenAI**, **OpenRouter**, **Gemini**, and **Local (Ollama/Proxy)**.
  - Editable Base URL, password-masked API key, Model Name, and configurable **Max Steps Limit** (5–50, default 20).
  - **Test & Save** ping verification before unlocking execution.
- **Dual Screen Perception**
  - **Fast UI Tree (`AccessibilityService`)**: Extracts visible interactive elements (`text`, `contentDescription`, `resource-id`, `className`, `clickable`, `editable`, and center `x, y` bounds) into a compact, token-efficient JSON array.
  - **Live Frame Stream (`MediaProjection`, optional)**: Captures throttled, downscaled JPEG frames via an Android 14+ compliant `mediaProjection` foreground service for vision-capable models.
- **Floating Overlay & Safety Controls (`SYSTEM_ALERT_WINDOW`)**
  - Non-blocking transparent canvas layer draws crisp tap rings, long-press pulses, gradient swipe trails, and callout markers.
  - Frosted live transcript pill and **Pause / Stop** controls stay accessible above every app while letting user touches pass through everywhere else.
  - **Inline confirmation card** (`ask_confirm`) pauses execution for explicit **Approve / Cancel** approval before irreversible sensitive actions.
  - Rolling history of recent actions with automatic duplicate-loop warning fed back to the model.
- **Material 3 Light UI**
  - Clean light Material 3 theme using `TopAppBar`, `ElevatedCard`, `LinearProgressIndicator`, `SuggestionChip`, and adaptive `NavigationBar` / `NavigationRail`.
  - Built-in Jetpack Compose `SansSerif` and `Monospace` typography with zero external font file dependencies.
  - Zero deprecated API warnings on Kotlin compilation.

---

## Architecture

```text
┌────────────────────────────────────────────────────────────────────┐
│                       SkyPilot Compose UI (M3)                     │
│   Console (Cmd / Mic / Log)  ·  Setup Checklist  ·  BYOK Settings  │
└──────────────┬─────────────────────────┬───────────────────────────┘
               │                         │
               ▼                         ▼
┌────────────────────────────┐   ┌───────────────────────────────┐
│       MainViewModel        │   │      EncryptedConfigStore     │
│  StateFlow · Speech · Nav  │   │   AndroidKeyStore AES-256-GCM │
└──────────────┬─────────────┘   └───────────────┬───────────────┘
               │                                 │
               ▼                                 ▼
┌────────────────────────────────────┐   ┌───────────────────────┐
│        AgentLoopController         │◄──┤      ByokAiClient     │
│  Max Steps · Rolling History       │   │  OpenAI & Gemini REST │
│  Barge-In Queue · Confirm Gate     │   │  Strict JSON Parser   │
└────────┬───────────────────┬───────┘   └───────────────────────┘
         │                   │
         ▼                   ▼
┌──────────────────┐ ┌──────────────────────────────┐
│   Perception     │ │      Execution & Overlay     │
│ • UI Tree JSON   │ │ • AccessibilityService       │
│ • MediaProjection│ │ • Non-blocking Canvas Overlay│
│   FGS JPEG Frame │ │ • Draggable Pill + Confirm   │
└──────────────────┘ └──────────────────────────────┘
```

---

## Supported JSON Actions

SkyPilot parses strict JSON responses (with markdown fence extraction fallback and screen-bound coordinate clamping):

| Action | Parameters | Description |
| :--- | :--- | :--- |
| `tap` | `x`, `y`, `reason` | Dispatches a tap gesture at screen coordinates |
| `long_press` | `x`, `y`, `reason` | Dispatches a long-press gesture |
| `swipe` | `x1`, `y1`, `x2`, `y2`, `reason` | Dispatches a smooth drag/swipe gesture |
| `type` | `text`, `reason` | Focuses the editable field and sets text via `ACTION_SET_TEXT` |
| `scroll` | `direction` (`up`/`down`/`left`/`right`) | Proportional directional scroll gesture |
| `back` | `reason` | Global Back action |
| `home` | `reason` | Global Home action |
| `recents` | `reason` | Global Recents overview action |
| `open_app` | `name_or_package`, `reason` | Launches an installed app matched via `<queries>` |
| `annotate` | `x`, `y`, `label`, `shape` (`circle`/`arrow`/`ring`/`label`) | Draws visual guidance without touching |
| `ask_confirm` | `reason` | Pauses and opens inline Approve / Cancel confirmation card |
| `done` | `summary` | Ends the session and displays the summary |

---

## Endpoint Quick Presets

| Preset | Format | Default Base URL | Default Model |
| :--- | :--- | :--- | :--- |
| **OpenAI** | OpenAI-Compatible | `https://api.openai.com/v1` | `gpt-4o` |
| **OpenRouter** | OpenAI-Compatible | `https://openrouter.ai/api/v1` | `google/gemini-2.5-flash` |
| **Gemini** | Gemini Native | `https://generativelanguage.googleapis.com/v1beta` | `gemini-2.5-flash` |
| **Local** | OpenAI-Compatible | `http://10.0.2.2:11434/v1` | `llama3.2-vision` |

> Cleartext HTTP is restricted by `network_security_config.xml` exclusively to `localhost`, `127.0.0.1`, and `10.0.2.2`; all remote endpoints require HTTPS.

---

## Android Permissions & Setup Checklist

1. **Accessibility Service** — Required for Fast UI Tree extraction and executing taps, swipes, and typing.
2. **Display Over Other Apps (`SYSTEM_ALERT_WINDOW`)** — Required for tap rings, Guide annotations, draggable Pause/Stop pill, and inline confirmation card. Tap **Preview Overlay** in Setup to verify.
3. **Microphone (`RECORD_AUDIO`)** — Enables hands-free voice commands and mid-task barge-in.
4. **Notifications (`POST_NOTIFICATIONS`)** — Required on Android 13+ when running optional Live Frame Stream foreground capture.
5. **Live Frame Stream (`MediaProjection`, optional)** — Grants screen capture for vision-capable models.

### Android 13 / 14+ Restricted Settings (for sideloaded APKs)
1. Tap **Open App Info** in the **Setup** tab.
2. Tap the **⋮** menu in the top-right corner.
3. Select **Allow restricted settings** and verify with biometrics or PIN.
4. Return to **Accessibility** settings and enable **SkyPilot**.

---

## Build & Test

```bash
# Build debug APK
./gradlew assembleDebug

# Run unit tests (JSON action parser, coordinate clamping, loop detection, URL normalization)
./gradlew :app:testDebugUnitTest
```

### Requirements
- Android Studio with JDK 11+
- Android SDK API 24–37 (`applicationId = "com.ska.skypilot"`)

---

## Privacy & Security

- **Zero Backend**: No telemetry, no analytics, no proxy server.
- **Hardware-Backed Key Storage**: API keys are encrypted on-device with `AndroidKeyStore` (`AES/GCM/NoPadding`).
- **Least-Privilege Queries**: Uses declarative `<queries>` for app discovery instead of `QUERY_ALL_PACKAGES`.
- **Safe Backups Disabled**: `android:allowBackup="false"` prevents encrypted preferences from leaving the device.
- **Human-in-the-Loop Safety**: User touches always take priority outside the compact control pill, with explicit confirmation before sensitive actions and a hard max-steps safety ceiling.
