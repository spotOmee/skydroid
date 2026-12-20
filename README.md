<p align="center">
  <img src="docs/images/skydroid-banner.jpg" alt="Skydroid Banner" width="100%">
</p>

<p align="center">
  <strong>Tell your Android phone what to do — offline by default with Needle 3, or live-switch to your own API anytime.</strong>
</p>

<p align="center">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache_2.0-38BDF8?style=flat-square" alt="Apache 2.0"></a>
  <img src="https://img.shields.io/badge/Android-9%2B_(API_28–36)-4ADE80?style=flat-square&logo=android&logoColor=white" alt="Android 9+">
  <img src="https://img.shields.io/badge/Kotlin-2.1_%2B_Compose-818CF8?style=flat-square&logo=kotlin&logoColor=white" alt="Kotlin 2.1">
  <img src="https://img.shields.io/badge/Default_Model-Needle_3_(Offline)-0EA5E9?style=flat-square" alt="Needle 3 Offline">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-64748B?style=flat-square" alt="arm64-v8a">
</p>

<p align="center">
  <a href="#features">Features</a> ·
  <a href="#ui-showcase">UI Showcase</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="#needle-3-offline-engine">Needle 3</a> ·
  <a href="#live-switching--byo-apis">Live Switching</a> ·
  <a href="#modules">Modules</a> ·
  <a href="#getting-started">Getting Started</a> ·
  <a href="#privacy--safety">Privacy &amp; Safety</a>
</p>

---

**Skydroid** is a standalone, offline-first Android voice agent ported from [Stardive](https://github.com/DanielOu1208/stardive). Speak (or type) a command and Skydroid reads the active screen via Android's `AccessibilityService` and performs taps, typing, scrolling, navigation, and quick system intents — with **zero companion apps**, **zero Mac/USB pairing**, and **zero required cloud accounts**.

Out of the box, Skydroid bundles **Cactus Compute's Needle 3** (`needle3.cact`, ~35 MB) for private, on-device tool calling. Anytime — in Settings, from the main screen, from the notification, or from the floating overlay pill while inside another app — you can **hot-switch** between **Needle 3 (Offline)**, **Hybrid**, and **Your API** without stopping the session.

---

## Features

| Feature | How Skydroid Does It |
|---|---|
| **Offline-First by Default** | Bundles `needle3.cact` (`~35 MB`, Apache-2.0) running on Cactus Engine `4.2.2` (`libskydroid_needle.so`, 16 KB page-size aligned). Zero network calls in default mode. |
| **Zero Companion Apps** | Replaces iOS XCTest/iCTRL completely with a native Android `AccessibilityService` (`takeScreenshot()` API 30+, batched `dispatchGesture()` taps, `ACTION_SET_TEXT`, `ACTION_IME_ENTER`, `GLOBAL_ACTION_HOME`/`BACK`). |
| **Live Hot-Switching** | Switch between **Needle 3**, **Hybrid**, and **Your API** anytime — even mid-session — without dropping the microphone or Accessibility service. |
| **Bring Your Own APIs** | Full support for **OpenRouter** (live catalog, favorites, routing, reasoning), **Cerebras**, **GMI Cloud**, **Soniox Realtime v6**, and **Custom OpenAI-Compatible** endpoints (OpenAI, Gemini, Groq, LAN Ollama/LM Studio). |
| **Starts While You Speak** | Early-start turn execution begins from partial transcripts (2+ words) for safe steps while holding typing and risky actions until your sentence finishes. |
| **Deterministic Safety (`RiskGate`)** | Runs *outside* the model. Triggers a cancellable **3-second countdown** before sends, posts, payments, purchases, calls, or deletions (configurable opt-out with warning dialog). |
| **Android-Native Local Commands** | Instant offline handling without calling any model: `"stop"`, `"cancel"`, `"never mind"`, `"home"`, `"back"` / `"go back"`, `"scroll down"`, `"scroll up"`. |
| **Floating Status Pill** | Optional draggable translucent overlay showing phase, status label, heard text, **Stop / Cancel**, and a one-tap **Needle 3 ↔ API** switch chip. |
| **Hardware-Backed Secrets** | API keys are encrypted with **Android Keystore AES-256-GCM** in `noBackupFilesDir`, redacted from error messages, and never backed up or logged. |
| **Optional Offline Packs** | Download verified **Whistle** (`~17 MB`, offline ASR) or **Mirage** (`~22 MB`, offline vision helper) packs directly inside Settings. |

---

## UI Showcase

<p align="center">
  <img src="docs/images/skydroid-ui-showcase.jpg" alt="Skydroid Main Screen and Floating Overlay Pill" width="100%">
</p>

- **Left:** Main dark-first Jetpack Compose interface featuring the live audio meter, always-enabled **Quick-Switch Bar** (`Needle 3 | Hybrid | Your API`), voice input selector, quick text command bar, and `Talk / Stop` button.
- **Right:** Draggable translucent **Floating Status Pill** hovering over other apps with live phase border color, `Stop` / `Cancel (N)`, and instant mode switching.

---

## Architecture

<p align="center">
  <img src="docs/images/skydroid-architecture.jpg" alt="Skydroid System Architecture Infographic" width="100%">
</p>

### Component Diagram

```mermaid
flowchart TD
    UI["Jetpack Compose UI<br/>MainScreen · Settings · ModelPicker"]
    OV["Floating Status Pill Overlay<br/>+ Foreground Service Notification"]
    SC["SessionController<br/>(Hot-Switch Orchestrator)"]
    MR["ModelRouter (AtomicReference)<br/>Live Swap Mid-Session"]
    SR["SpeechRouter<br/>AudioRecord 16 kHz PCM16"]

    subgraph Core["Pure Kotlin JVM Modules"]
        PROTO["skydroid-protocol<br/>Contract & Shared Types"]
        LOOP["skydroid-agent-loop<br/>Early Start · RiskGate · ScreenTrust<br/>TapValidation · LocalCommand"]
        ACT["skydroid-action-models<br/>ActionLineParser · Prompt · SSE<br/>Retry · Fallback · Presets"]
        SPCH["skydroid-speech<br/>Soniox WS · OpenRouter Live/STT<br/>CommandAudio VAD · AudioLedger"]
    end

    subgraph Offline["Built-In Offline Engines (Default)"]
        N3["Needle 3 (needle3.cact · 35 MB)<br/>libskydroid_needle.so (Cactus 4.2.2)<br/>ElementShortlister + Tool Grammar"]
        ASTT["Android On-Device Speech<br/>(+ optional Whistle.cact · 17 MB)"]
    end

    subgraph Cloud["BYO APIs (Optional · Switch Anytime)"]
        OR["OpenRouter (Actions + Catalog + STT)"]
        CUS["Custom OpenAI-Compatible<br/>(OpenAI, Gemini, Groq, LAN Ollama)"]
        SON["Soniox Realtime v6"]
        LEG["Cerebras · GMI Cloud"]
    end

    subgraph Phone["Native Android PhoneControl"]
        A11Y["SkydroidAccessibilityService<br/>Node Tree · takeScreenshot API 30+<br/>Batched dispatchGesture · SET_TEXT<br/>IME_ENTER · HOME · BACK"]
        INT["IntentDispatcher<br/>App Launch · Alarm · Timer<br/>Web Search · Settings"]
    end

    UI --> SC
    OV --> SC
    SC --> MR
    SC --> SR
    SC --> LOOP
    SR --> LOOP
    LOOP --> MR
    LOOP --> A11Y
    LOOP --> INT
    MR --> N3
    MR --> OR
    MR --> CUS
    MR --> LEG
    SR --> ASTT
    SR --> SON
    SR --> OR
    LOOP -.-> PROTO
    ACT -.-> PROTO
    SPCH -.-> PROTO
```

### Live Turn & Hot-Switch Flow

```mermaid
sequenceDiagram
    participant U as User (Voice / Text)
    participant S as SpeechRouter
    participant L as AgentLoop + RiskGate
    participant R as ModelRouter
    participant N as Needle 3 (Offline)
    participant C as BYO API (Cloud/LAN)
    participant A as AccessibilityService

    U->>S: "Open Calculator"
    S-->>L: partial / final transcript
    L->>A: observe(includeImage)
    A-->>L: Observation (nodes + optional JPEG)
    L->>R: actions(request)
    alt Default Mode (Needle 3 Offline)
        R->>N: top-10 shortlisted controls + tool schema
        N-->>R: tool call + calibrated confidence
    else User switched to Hybrid (low confidence)
        R->>N: try Needle 3 first
        N-->>R: confidence < threshold
        R->>C: escalate same observation + history
        C-->>R: streamed action lines
    else User switched to Your API
        R->>C: stream action lines directly
        C-->>R: tap / type / done
    end
    R-->>L: ModelEvent stream
    L->>L: ScreenTrust + RiskGate (3 s countdown if risky)
    L->>A: perform / performTaps / Intent
    Note over R,L: Switching modes mid-turn cancels the<br/>in-flight request and retries immediately<br/>without restarting mic or Accessibility.
```

---

## Needle 3 Offline Engine

**Needle 3** (`cactus-compute/needle3`, Apache-2.0) is an ultra-compact, sliceable on-device tool-calling foundation model running on **Cactus Engine `4.2.2`**. Unlike general-purpose vision chat models, Needle 3 is **text-only** and shines on **narrow, grammar-constrained tool schemas** (< ~20 tools).

Skydroid is engineered specifically around those strengths:

1. **Direct JNI Bridge (`libskydroid_needle.so`):** Cross-compiled for `arm64-v8a` with **16 KB page-size alignment** (`0x4000`) for Android 15/16, statically linking `libcactus.a` + NDK `libc++_static.a` (zero extra `libc++_shared.so` dependency).
2. **Two-Stage Element Shortlisting (`ElementShortlister`):** Ranks visible `AccessibilityNodeInfo` nodes via lexical matching, interactivity bonus, and optional Needle 3 cosine embeddings down to the **top 10 candidates** before invoking inference.
3. **Byte-Level Grammar Schema:** Every call binds enum-constrained `element_id` values directly from the shortlisted controls across 10 focused tools (`open_app`, `tap_element`, `type_text`, `press_enter`, `scroll`, `go_home`, `go_back`, `system_intent`, `say_answer`, `done`).
4. **Per-Turn State Reset:** Always invokes `cactus_reset()` between independent turns so prior screens never leak into the next call.
5. **Calibrated Confidence Gating:**
   - `>= 0.70` → Executes immediately (still protected by `RiskGate`).
   - `0.40 – 0.69` → Triggers a cancellable confirmation countdown (or escalates in Hybrid mode).
   - `< 0.40` → Refuses safely in Offline mode (`"Low confidence — repeat or switch to your API"`) or seamlessly escalates when **Hybrid** mode is enabled.
6. **Verified Asset Extraction:** `needle3.cact` is stored uncompressed inside the APK (`noCompress += "cact"`), extracted atomically to `filesDir/models/`, and verified against its pinned SHA-256 (`c9d915eca282ed42d1a09b143b592adb4cc6744ffe2d294adf5cfc5548170c38`).

### Optional Downloadable Companion Packs

| Pack | Size | Purpose | Default |
|---|---|---|---|
| **Needle 3** (`needle3.cact`) | ~35 MB | Offline tool-calling & action dispatch | **Bundled in APK** |
| **Whistle** (`whistle.cact`) | ~17 MB | Optional offline speech recognition | Download in Settings |
| **Mirage** (`mirage.cact`) | ~22 MB | Optional offline vision helper for unlabelled icons | Download in Settings |

---

## Live Switching & BYO APIs

You can switch engines **at any time** — before starting, in Settings, via the main-screen **Quick-Switch Bar**, from the **Foreground Notification**, or via the **Floating Overlay Pill** while controlling another app.

| Mode / Provider | Action Engine | Speech Options (Independent) |
|---|---|---|
| **Needle 3 (Offline)** *(default)* | On-device `needle3.cact` + Intent fast-path | Android On-Device Speech, or Whistle pack |
| **Hybrid** | Needle 3 first; escalates to Your API below configurable confidence threshold (`25%–90%`) | Any local or cloud voice option |
| **OpenRouter** | DeepSeek V4.1 Flash + GPT-6.1 Terra fallback, or any vision model from live catalog | Scribe v3 Live / v2 Realtime, Whisper v3 Turbo, GPT-4o Mini Transcribe, Nova-3, Scribe v2 |
| **Cerebras / GMI Cloud** | `inkling-2-small`, `gpt-6.1-terra`, `gemini-3.5-flash-lite` | Any local or cloud voice option |
| **Custom OpenAI-Compatible** | Any base URL + model ID + optional key (supports screenshot toggle & `0–1000` coords for LAN Ollama/LM Studio/proxies) | Any local or cloud voice option |
| **Soniox** | — | Soniox Realtime v6 WebSocket with keepalive ping & replay ledger |

---

## Modules

```text
skydroid/
├── .github/workflows/build-apk.yml   # Zero-leak CI: secret scan, JDK 21, tests, Needle 3 fetch, Release & Telegram delivery
├── docs/images/                      # Custom Skydroid banner, architecture infographic & UI showcase
├── fixtures/                         # Shared test fixtures (screens, SSE recordings, Soniox payloads)
├── skydroid-protocol/                # Pure Kotlin JVM: shared contracts, Action, Observation, interfaces
├── skydroid-action-models/           # Pure Kotlin JVM: ActionLineParser, Prompt, SSE, OpenRouter/Custom/Retry/Fallback
├── skydroid-speech/                  # Pure Kotlin JVM: Soniox WS, OpenRouter Live/STT, CommandAudio VAD, AudioLedger
├── skydroid-agent-loop/              # Pure Kotlin JVM: AgentLoop, RiskGate, ScreenTrust, TapValidation, LocalCommand
├── skydroid-offline/                 # Android library: Cactus 4.2.2 JNI, libskydroid_needle.so, Needle3ActionModel, packs
└── skydroid-app/                     # Android APK: Compose UI, AccessibilityService, Overlay Pill, Keystore, Routers
```

---

## Getting Started

### 1. Install the APK & Enable Permissions
1. Download the latest `skydroid-v0.1.0-arm64-v8a.apk` from **GitHub Releases** (or Actions Artifacts) and install it on an `arm64-v8a` Android 9+ (API 28+) device (Android 11+ / API 30+ recommended for `takeScreenshot()` & `ACTION_IME_ENTER`).
2. Open **Skydroid** and complete the setup checklist:
   - **Screen Control (Accessibility):** Enable *Skydroid Screen Control* in Android Accessibility Settings.
   - **Microphone:** Grant audio recording permission.
   - **Notifications:** Allow persistent session notification (with `Stop`, `Cancel`, and `Switch Mode`).
   - **Floating Pill (optional):** Grant *Display over other apps* for the draggable overlay pill.
3. Tap **Talk** (or type a command in the bottom text box) — **Needle 3 works immediately offline**!
4. *(Optional)* Open **Settings → API Keys** to add OpenRouter, Soniox, Cerebras, GMI Cloud, or a Custom OpenAI-Compatible endpoint.

### 2. Build via GitHub Actions (Recommended)
This repository ships with [build-apk.yml](.github/workflows/build-apk.yml), which automatically:
- Audits the repo for accidentally committed keys/secrets
- Fetches and SHA-256-verifies `needle3.cact`
- Runs all JVM unit tests across core modules
- Compiles the APK with JDK 21 and publishes it to **Actions Artifacts**, **GitHub Releases**, and optionally **Telegram** (bypassing the 50 MB limit automatically).

Push to `main` or manually trigger **Actions → Build Android APK & Send to Telegram → Run workflow** (`debug` or `release`).

### 3. Build Locally
```bash
# 1. Fetch Needle 3 weights (SHA-256 verified)
mkdir -p skydroid-app/src/main/assets/models
curl -sSL --fail \
  -o skydroid-app/src/main/assets/models/needle3.cact \
  "https://huggingface.co/Cactus-Compute/needle3/resolve/d6c7d6a2e9655505e0f8e23339356dd1705900eb/needle3.cact"
echo "c9d915eca282ed42d1a09b143b592adb4cc6744ffe2d294adf5cfc5548170c38  skydroid-app/src/main/assets/models/needle3.cact" | sha256sum -c -

# 2. Run unit tests & build debug APK
./gradlew :skydroid-protocol:test :skydroid-action-models:test :skydroid-agent-loop:test :skydroid-speech:test :skydroid-app:assembleDebug
```

> **Note (ARM64 Linux / PRoot hosts):** Set `android.aapt2FromMavenOverride=/path/to/arm64/aapt2` in `gradle.properties` if AGP attempts to invoke an x86_64 Maven `aapt2`.

---

## Privacy & Safety

- **Zero network traffic in default mode:** When **Needle 3 (Offline)** is active with Android On-Device Speech (or Whistle), no screenshots, UI trees, text, or audio ever leave your device.
- **Deterministic RiskGate:** Even if a model forgets to announce a risky action, Skydroid independently scans button/control labels and identifiers for committing/deleting actions (`send`, `post`, `pay`, `buy`, `delete`, etc.) and messaging Return keys, giving you **3 seconds to cancel**.
- **Protected key storage:** API keys are stored encrypted with **Android Keystore AES-256-GCM**, excluded from backups (`allowBackup="false"`), tested without HTTP redirects, and redacted from error logs.
- **Graceful `FLAG_SECURE` handling:** Banking/password screens block screenshots cleanly; Skydroid degrades to element-only mode or stops safely.
- **Diagnostics:** Open **Settings → Diagnostics → View Recent Taps** to inspect up to 20 recent tap coordinates and observation ages (stored in memory only). Debug builds also expose a loopback-only HTTP server on `127.0.0.1:8201` (`/status`, `/look`, `/start`, `/start-without-speech`, `/stop`, `/utterance`, `/partial`, `/cancel`, `/mode`).

---

## Attribution & License

Skydroid is licensed under the **[Apache License 2.0](LICENSE)**. See [NOTICE](NOTICE) for full attributions:

- **Stardive** by Daniel Ou ([DanielOu1208/stardive](https://github.com/DanielOu1208/stardive)), Apache-2.0 — original iOS agent architecture, prompts, `RiskGate`, `ScreenTrust`, and protocol design.
- **Cactus Engine `4.2.2` & Needle 3** by Cactus Compute ([cactus-compute/cactus](https://github.com/cactus-compute/cactus), [Cactus-Compute/needle3](https://huggingface.co/Cactus-Compute/needle3)), Apache-2.0 — on-device inference engine and default offline model.
- The original iOS reference source is preserved in Git history under tag `ios-reference`.
