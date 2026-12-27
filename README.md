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
- **No build-time API keys** — LLM endpoints/keys are entered at runtime and encrypted locally via `AndroidKeyStore`.

```bash
./gradlew assembleDebug
./gradlew :app:testDebugUnitTest
./gradlew :app:lintDebug
```

## Project Layout (`app/src/main/java/com/example/`)

| Package / File | Responsibility |
| :--- | :--- |
| `SkyPilotApp.kt` | Manual DI container; wires config, AI client, web search client, overlay, agent loop, TTS, STT, and local command router |
| `agent/` | `AgentLoopController` (unlimited or capped step loop with stuck detection, optional task plan, barge-in cancel, confirm/answer gates), `LocalCommandRouter` (0-token offline device commands), `AppSkillCache` |
| `network/` | `ByokAiClient` (OkHttp OpenAI-compatible & Gemini native REST + optional embeddings), `SemanticMemoryIndex` (local hashed vector cache), `WebSearchClient` (zero-key web search & URL reader), `PromptBuilder`, `PromptRagEngine`, `MultilingualKeywords` (22 Indian languages), `ActionJsonParser` |
| `accessibility/` | `SkyPilotAccessibilityService` (gestures, text, global actions, `ACTION_SCROLL` fallback), `KeyboardSafeGestureHelper` (IME-window-aware swipe/scroll clamping), `UiTreeExtractor` (max 110 nodes) |
| `capture/` | `ScreenCaptureService` (`MediaProjection` JPEG frames with rotation-aware resize) |
| `voice/` | `SpeechInputController` (`AudioRecord` + RMS VAD), `IndicConformerEngine` (`sherpa-onnx` NeMo-CTC), `IndicModelManager`, `VoiceSpeaker` (TTS) |
| `device/` | `DeviceControlHelper` (app index/TTL, torch, brightness, DND), `ContactsAndCallHelper`, `CanvasDrawingHelper` |
| `notifications/` | `SkyPilotNotificationListenerService` (read, dismiss, `RemoteInput` reply) |
| `schedules/` | Room local DB (`ScheduleEntity`, `QueueItemEntity`), `ScheduleRepository`, `ScheduleMediaStore` (`filesDir/schedules/` + `FileProvider`), `ScheduleAlarmScheduler`, `ScheduleAlarmReceiver`, `ScheduleBootReceiver`, `ScheduleRunnerService`, `ScheduleNotificationHelper` |
| `overlay/` | `OverlayManager` (Material 3 floating orb with gesture pass-through protection, light/dark & dynamic color, task plan / confirm card, gesture visuals), `OverlayAnnotationView` |
| `ui/` | Native Material 3 Compose UI: slide-out drawer (`Tasks`, `Settings` theme & dynamic color, `Help & Feedback` with device diagnostics), `SchedulesScreen` & full-screen `CreateScheduleScreen`, `Preferences` (`5`–`60`–`∞` step slider), `Console`, `Setup`, and `API` |
| `config/` | `EncryptedConfigStore` (`AES/GCM/NoPadding`, `allowBackup="false"`) |
| `model/` | `AgentModels` (actions, config, `VoiceLanguageMode` — `English (India)` + 22 Indian languages, endpoint presets) |

## Key Technical Details

### Offline STT (`sherpa-onnx`)
- Dependency: `com.bihe0832.android:lib-sherpa-onnx:8.6.10` (`OfflineNemoEncDecCtcModelConfig`, `greedy_search`, 16 kHz mono / 80-dim features).
- Models downloaded at runtime from `https://huggingface.co/parismitaglobalsolutions/indicconformer-sherpa-onnx/resolve/main/`:
  - 22 Indian languages: `{code}/model.int8.onnx` (~188 MB) + shared `tokens.txt`
  - English: `en/model.int8.onnx` (~167 MB) + `en/tokens.txt`
- Stored at `context.filesDir/indic_asr/{code}/`. Any legacy `whisper_small/` dir is deleted on init.
- `AudioRecord` uses `VOICE_RECOGNITION` (with automatic `MIC` fallback if initialization fails) plus hardware `NoiseSuppressor` and `AutomaticGainControl` when available. Does not steal audio focus or pause media; yields only for `MODE_IN_CALL` / `MODE_IN_COMMUNICATION` / `MODE_RINGTONE` (3.5 s resume debounce).
- Far-field tuning: adaptive RMS VAD (`0.009` min threshold / `2.0x` noise floor, `2` start frames, `512 ms` pre-roll, `0.68x` release hysteresis, `1.22 s` pause, background-only `noiseFloor` updates, and `activeSpeechFrames` tracking so pre-roll never counts as speech), paired with a ~75 Hz 1-pole high-pass filter and `12x`-capped quiet-speech normalization (`0.80` target peak; pure room hiss stays unamplified) in `IndicConformerEngine`.
- Continuous listening vs single-utterance is gated strictly by `AgentConfig.handsFreeMic`.

### LLM & Token Budgeting
- `ByokAiClient` binds OkHttp calls to coroutine cancellation for instant barge-in abort (1 retry on transient timeout/DNS failure, plus automatic fallback removing `temperature` and switching to `max_completion_tokens` for reasoning models).
- `PromptBuilder`: `MAX_ENCODED_NODES = 85`, `MAX_PROMPT_HISTORY = 10`, `MAX_MEMORY_CHARS = 3200`. Live frames are gated by `shouldAttachScreenshot`, and `PromptRagEngine` caps encoded UI nodes at `55`, strips `click` from unlabeled scroll containers (`WebView`/`ScrollView`/`RecyclerView`, attaching bounds `b:[...]` instead), and includes scroll tools for form/webpage goals.
- **Hybrid Semantic RAG & Recent Task Memory**: `SemanticMemoryIndex` fetches embeddings using your existing BYOK OpenAI-compatible or Gemini API key (`text-embedding-3-small` / `openai/text-embedding-3-small` on OpenRouter; `gemini-embedding-001` with `text-embedding-004` fallback except on invalid-key HTTP 400), caches SHA-256-hashed keys + Base64 float vectors privately (80-entry LRU, newest-first, fail-fast on transient errors, 15-min cooldown fallback to local RAG, wiped when clearing memory), and fuses cosine similarity with English/Hinglish stopword filtering, IDF weighting, bigram phrase matching, and prefix matching in `PromptRagEngine`. Recent interactive tasks (last 5, 45-min TTL) are injected only on follow-up or topic/semantic match and excluded from unattended scheduled **Tasks**.
- **Silent On-Demand Vision (`see_screen`)**: Always exposed in core actions (including `UI_TREE` mode and scheduled Tasks) so the agent can silently request a live screen image whenever layout/images are unclear—without saving screenshots to the gallery.
- Persistent RAG `User guidance` keeps mid-task answers/barge-ins active across steps within a `4`-item / `360`-char budget.
- Optional **Task Plan** lets multi-step tasks return compact `plan` + `plan_step` metadata (0 overhead on single-step tasks); displayed cleanly in the Console and Material 3 floating overlay with a loading circle for the active step and circle-check marks for completed steps (status label: `Working`).
- **Unlimited Steps (default `∞`)**: runs until `done` or stopped manually, with a `5`–`60`–`∞` slider in **Preferences** and automatic stuck protection (pauses after 6 unchanged screen steps or 4 repeated failed actions). Screen-change detection hashes all extracted nodes (including `checked`/`selected`/`enabled`) plus sampled screenshot frame signatures, and excludes non-UI-mutating actions (`see_screen`, `draw_path`, `draw_text`, `reply_notification`) and invalid-JSON retries from the counter.
- **Keyboard-safe gestures & overlay pass-through**: detects active `TYPE_INPUT_METHOD` windows to remap swipes/scrolls above the soft keyboard (falling back to `ACTION_SCROLL_*` when space is tight), informs the agent when the keyboard is open, and temporarily sets `FLAG_NOT_TOUCHABLE` on the floating orb during synthetic gestures (40 ms settle) so the agent never taps its own close/pause controls.
- **Safe voice control & idle auto-close**: active tasks respond to `pause`/`ruko`/`resume` phrases by voice (never hard-cancelling mid-task from voice; hard stop is via `×` or Console), and sessions automatically close after 30 s when neither working, listening, nor speaking.
- `ScreenCaptureService`: `MAX_FRAME_EDGE = 720`, `JPEG_QUALITY = 78`, `THROTTLE_MS = 1000`, `IDLE_THROTTLE_MS = 5000`.
- `LocalCommandRouter` intercepts single-step device actions (torch, volume, brightness, DND, speaker, media, camera, settings, exact app launch, nav, time/date) before calling the LLM; skips multi-step/negation/question inputs.

### Web Search & URL Reader
- `WebSearchClient` provides zero-API-key live search using DuckDuckGo Lite with Wikipedia Search API fallback.
- Available to the agent in the background via `search_web` and `read_url` actions (toggleable in **Preferences**).
- `read_url` validates public `http`/`https` hosts, blocks localhost, private/link-local/CGNAT/ULA IPv4 & IPv6 addresses, checks DNS-resolved IPs on every redirect hop (max 5 redirects), caps response size at 512 KB, and strips scripts/styles into readable plain text.

### Scheduled Tasks (`schedules/`)
- Accessible from the slide-out navigation drawer (**Tasks**), with a saved list (enable/disable toggle, tap-to-edit, delete confirmation, `+` FAB) and a full-screen editor (`CreateScheduleScreen`). Tasks run automatically on schedule (no manual Play / Run now button). The internal `schedules/` package and `skypilot_schedules.db` database name remain unchanged for stability.
- **Shared Optional Target App**: Both modes offer a searchable **Target App** picker. When selected, `ScheduleRunnerService` launches that app locally before invoking the AI agent (0 AI tokens spent navigating to it).
- **Two Modes**:
  1. **Prompt**: runs the multi-line **AI Prompt** directly through SkyPilot's `AgentLoopController` in unattended mode.
  2. **Media/Message**: dynamic ordered queue of `IMAGE` (picked via zero-permission Android Photo Picker and copied immediately into `context.filesDir/schedules/`) and `MESSAGE` items, each with a `x1`–`x99` repeat count, an optional per-item **Schedule time** toggle with Date/Time picker (`QueueItemEntity.scheduledTimeMillis`) so individual items can be sent staggered over time, plus a multi-line **AI Prompt** textarea for destination/send instructions.
- **Persistence**: Local Room database (`skypilot_schedules.db`, schema v2 with `MIGRATION_1_2`) with `ScheduleEntity`, `QueueItemEntity` (`ON DELETE CASCADE`, `scheduledTimeMillis`), and automatic cleanup of orphaned internal image files on delete or cancelled edits.
- **Alarms & Wakeup**: Uses `AlarmManager.setExactAndAllowWhileIdle()` (`SCHEDULE_EXACT_ALARM`) for both task-level and per-item scheduled alarms, `ScheduleBootReceiver` (re-arms enabled tasks on `BOOT_COMPLETED` / `QUICKBOOT_POWERON` / `TIME_SET` / `TIMEZONE_CHANGED`), and `WakeLock` (`ACQUIRE_CAUSES_WAKEUP`).
- **Lock Screen Handling**:
  - **None**: proceeds immediately after waking the screen.
  - **Swipe** (non-secure lock): performs one local upward swipe via `SkyPilotAccessibilityService` (0 AI tokens) and verifies unlock; falls back to notification if still locked.
  - **PIN / Pattern / Password / Biometric**: never bypassed — posts a high-priority *"Scheduled task ready — Tap to unlock & run"* notification that runs once unlocked.
  - Includes an expandable **Remove Screen Lock for Auto-Run** guide card on `SchedulesScreen` (matching `SetupScreen`'s Restricted Settings card) linking directly to Security settings.
- **Unattended Safeguards & Just-in-Time Clipboard Copy**:
  - `ScheduleAlarmReceiver` wraps `ScheduleRunnerService.start()` in `runCatching` and falls back to a tappable notification if Android 12+ or OEM battery policies block background foreground-service start.
  - `AgentLoopController` auto-recovers from `AskUser` prompts up to 3 times during unattended runs instead of hanging on user input.
  - Never pre-populates clipboard at save time. When an `IMAGE` item's turn arrives inside `ScheduleRunnerService` (`foregroundServiceType="specialUse"`), generates a fresh `content://` URI via `FileProvider` (`res/xml/file_paths.xml`), grants read URI permission to the target app (or active foreground package), and sets `ClipData.newUri(...)` on `Dispatchers.Main` right before triggering paste & send.

### Security & Platform Constraints
- `network_security_config.xml` allows cleartext HTTP only for `localhost`, `127.0.0.1`, and `10.0.2.2`.
- Core runtime requirements: Accessibility Service, `SYSTEM_ALERT_WINDOW`, `RECORD_AUDIO`.
- Optional: `POST_NOTIFICATIONS` (API 33+), `SCHEDULE_EXACT_ALARM` (API 31+, also listed in **Setup**), `READ_CONTACTS`, `CALL_PHONE`, Notification Listener, `WRITE_SETTINGS`, `ACCESS_NOTIFICATION_POLICY`, `MediaProjection`.
- `call_contact`, `reply_notification`, and `ask_confirm` always block at `AgentPhase.AwaitingConfirm` during interactive sessions (bypassed only during explicit unattended scheduled runs).
- Sideloaded APKs on Android 13+ require **App info → ⋮ → Allow restricted settings** before Accessibility can be enabled.
- Unit & Robolectric tests (`ActionJsonParserTest`, `ExampleRobolectricTest`, `KeyboardSafeGestureHelperTest`, `UnlimitedStepsTest`, `SchedulesLogicTest`, `IndicAudioPreprocessTest`) cover parser, task plan metadata, keyboard-safe gesture clamping, unlimited step normalization, router, prompt gating, web search / `read_url`, 22-language RAG keywords, hybrid semantic RAG (URL/extractor helpers, cosine similarity, vector encode/decode round-trip, fail-fast/newest-first fetching, Gemini invalid-key skip, recent task memory), far-field STT/VAD audio preprocessing helpers, and scheduled task repeat/validation/queue expansion via `./gradlew :app:testDebugUnitTest`.
