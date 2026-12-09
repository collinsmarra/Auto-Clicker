# Auto Clicker (Android)

A lightweight, no-root native Android utility built with **Kotlin**, **XML Views (ViewBinding)**, **Kotlin Coroutines**, **WindowManager**, and **Android AccessibilityService** for executing user-configured tap and swipe sequences.

> **Status:** Phase 2 — Floating Overlay and Touch Handling complete.

---

## Architecture Overview

Auto Clicker follows a straightforward **MVVM + decoupled engine** architecture designed for low RAM usage, minimal idle CPU, and clean unit testability:

```
com.example
├── data/
│   └── model/            # Immutable data models (AutomationScript, AutomationAction, AutomationState, GestureCommand)
├── automation/           # UI- & Android-independent engine (AutomationScheduler, ScriptValidator, AutomationRuntime)
├── accessibility/        # Minimal-privilege AccessibilityService gesture dispatcher (GestureBuilder, AutoClickerAccessibilityService)
├── overlay/              # Floating control panel, numbered tap/swipe markers, swipe connectors & touch passthrough
├── billing/              # [Phase 3] Google Play Billing Library & offline entitlement cache
├── scripts/              # [Phase 4] Room local persistence & SAF JSON import/export
├── settings/             # [Phase 4] DataStore preferences, Battery Saver, global stop thresholds
└── ui/                   # Native XML ViewBinding screens (MainActivity, Paywall, Dashboard, Onboarding)
```

### Core Engine & Overlay Design Highlights
- **Zero busy loops / zero polling**: `AutomationScheduler` runs on Kotlin Coroutines using pausable `withTimeoutOrNull` + `StateFlow.first` suspension.
- **Single-instance safety**: Concurrent `start()` invocations are rejected atomically while a session is active.
- **Battery Saver Mode**: Enforces a minimum `100ms` interval, disables coordinate/timing jitter, and throttles state emissions.
- **Dynamic safety receivers**: `AutoClickerAccessibilityService` registers `ACTION_SCREEN_OFF` and `ACTION_BATTERY_CHANGED` dynamically *only while automation is running or paused*, and unregisters them immediately when idle or unbound.
- **Strict minimal AccessibilityService configuration**: `canPerformGestures="true"`, `canRetrieveWindowContent="false"`, zero accessibility event subscriptions, and `isAccessibilityTool` is intentionally **not** set.
- **Touch Passthrough during Execution**: `OverlayControlService` dynamically adds `FLAG_NOT_TOUCHABLE` to all tap markers and swipe handles while automation runs so `dispatchGesture()` hits the underlying app cleanly, while keeping the floating control bar interactive for immediate Pause/Stop.

---

## Requirements & SDK Configuration

- **Minimum SDK:** API 24 (Android 7.0 — first API supporting `AccessibilityService.dispatchGesture`)
- **Target / Compile SDK:** API 36 (Android 16)
- **Language:** Kotlin (JVM 11)
- **UI Stack:** Native Android XML Views + Material 3 Components + ViewBinding

### Android Version Compatibility Notes
- **API 24–25:** `GestureDescription.StrokeDescription` supports discrete single-stroke taps, holds, and linear swipes (`willContinue` was added in API 26 and is not required for discrete actions). Floating overlays use `TYPE_PHONE`.
- **API 26+:** Floating overlays use `WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY` and foreground notification channels.
- **API 33+:** Runtime broadcast receivers use `ContextCompat.RECEIVER_NOT_EXPORTED`; `POST_NOTIFICATIONS` is requested gracefully when launching the overlay.
- **API 34+:** `OverlayControlService` declares `foregroundServiceType="specialUse"` with `PROPERTY_SPECIAL_USE_FGS_SUBTYPE`.

---

## Build & Test Instructions

### Build Debug APK
```bash
gradle :app:assembleDebug
```

### Run Unit Tests
```bash
gradle :app:testDebugUnitTest --tests "com.example.automation.*" --tests "com.example.accessibility.*" --tests "com.example.overlay.*"
```

---

## Implementation Roadmap

1. **Phase 1 — Foundation and Core Service (Complete):** Gradle & SDK setup, manifest, minimal `AccessibilityService` configuration, data models, `ScriptValidator`, coroutine `AutomationScheduler`, `AutoClickerAccessibilityService`, and unit tests.
2. **Phase 2 — Floating Overlay and Touch Handling (Complete):** `OverlayControlService` (`specialUse` foreground service), `WindowManager` draggable/collapsible control bar, numbered tap markers, swipe handles + directional connector layer, touch passthrough during execution, modal global/target settings cards, overlay permission onboarding, and unit tests.
3. **Phase 3 — Billing and Premium (Pending confirmation):** Google Play Billing Library integration (`premium_weekly` and `premium_lifetime`), entitlement verification, offline cache, paywall UI, and free/premium gating.
4. **Phase 4 — Dashboard, Scripts and Release Preparation (Pending confirmation):** Full dashboard, onboarding, quick mode enhancements, Room script CRUD, SAF JSON import/export, settings, Play Store listing drafts, Privacy Policy draft, Accessibility declaration text, and profiling guide.
