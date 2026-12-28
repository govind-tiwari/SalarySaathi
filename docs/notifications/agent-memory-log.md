# Agent Memory Log — Notification & FCM Workflow

## Date / Scope
- **Date**: 2026-12-28
- **Repository**: `SalarySaathi` (`c:\Users\atul7\OneDrive\Desktop\my-work\SalarySaathi`)
- **Scope**: Session operational lessons, tooling gotchas, root-cause notification defects fixed, and unverified gaps across Orchestrator, Work Agent A, Work Agent B, and Verify Agent.

## Agent Mistakes & Tooling Gotchas
- **Missing Windows Gradle wrapper (`gradlew.bat`)** *(Verify Agent / Orchestrator)*: Assumed `.\gradlew.bat` existed on Windows. The repo only includes Unix `gradlew` and `gradle/wrapper/gradle-wrapper.jar`, forcing a fallback to the cached Gradle 9.3.1 binary directly.
- **Unchecked ADB device connectivity before delegation** *(Orchestrator)*: Did not verify whether device `MJEUNVPJJBSSW4HY` was still attached before delegating live verification to the Verify Agent. The phone disconnected between the initial System Clone fix and the build finishing, causing live-device notification verification to be skipped.
- **OEM multi-user residual install (`system_clone`)** *(Device / Environment)*: OPPO/OnePlus/Realme (`CPH2625IN`) retained `com.aistudio.salarysaathi.kmpvqr` in **User 10 (`system_clone`)** after uninstalling from User 0, triggering `Incompatible update` errors on reinstall.

## Codebase Defects Fixed
- **`PushMessagingService.onMessageReceived`**: Suppressed Android system notifications while in the foreground, showing only an in-app snackbar banner.
- **`notificationEvents.js`**: Marked 6 meaningful events as `pushMode: 'IN_APP_ONLY'`, blocking FCM push delivery.
- **`inAppDelivery.js`**: Silently dropped the acting user (`uid === actorUid && !ev.allowActor`) instead of delivering actor confirmation notifications.
- **`PushMessagingService.onNewToken`**: Overwrote `appVersion` with the hardcoded string `"refresh"`.
- **`SalarySaathiApp.kt`**: Did not call `NotificationNavigation.consume()` on sign-out, risking cross-account deep-link/route leakage.
- **`NotificationWebhookClient.kt`**: Missing retry logic for transient HTTP and network failures.
- **`AndroidManifest.xml`**: Missing `com.google.firebase.messaging.default_notification_icon` metadata.

## Unverified Gaps
- **Live on-device FCM delivery**: Foreground, background, terminated, reboot, and multi-device delivery scenarios were NOT verified on a physical device in this run.
- **Backend deployment state**: Deployment status and live behavior of `https://salarysaathi.whishpertales.store` were NOT verified.
- **Emulator integration tests**: `functions/test/*.emulator.test.js` were NOT executed (only pure unit tests ran).

## Guardrails for Future Runs
1. **Check Gradle wrapper before invoking builds**: On Windows, verify whether `gradlew.bat` exists first; if absent, invoke the cached Gradle binary with explicit version/path (or add/document a Windows wrapper strategy).
2. **Gate device-verification delegation on live `adb devices` check**: Confirm target serial (`MJEUNVPJJBSSW4HY`) is online and authorized immediately before handing off to a Verify Agent.
3. **Clear residual OEM clone profiles on reinstall failure**: On OPPO/OnePlus/Realme devices throwing `Incompatible update`, check all Android users (including User 10 / `system_clone`) and uninstall leftover packages from non-primary users.
4. **Run emulator tests alongside unit tests**: Execute `functions/test/*.emulator.test.js` whenever changing notification event routing or delivery logic so integration behavior is not left unverified.
5. **Track backend + device verification explicitly**: Do not mark end-to-end FCM work as fully verified until backend deployment state (`https://salarysaathi.whishpertales.store`) and all device lifecycle states (foreground, background, terminated, reboot, multi-device) are tested on hardware.
