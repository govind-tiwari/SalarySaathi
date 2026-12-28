# SalarySaathi: Notification and Permissions Audit

Scope: a read-only audit of the code on branch `ux/issue-15-product-transformation`. This report merges the findings of 4 audit lanes. I re-checked the key claims in the code myself: the missing `.env` and `.firebaserc`, the placeholder in the generated `BuildConfig`, the owner-only webhook kinds, the manager payroll approval path, and the recipient filter. All paths are relative to the repo root.

---

## 1. Summary

- **The client side is complete.** The FCM service, channel, token storage, foreground display, tap routing for each role, bell, panel and mark-as-read all exist in code and are wired end to end (`PushMessagingService.kt:42-151`, `SalarySaathiApp.kt:378-382,625-672`, `NotificationPanel.kt:66-301`).
- **The server logic is complete for 18 events.** These events cover attendance, advances, expenses and salary (`functions/src/notificationEvents.js:41-178`). Two send paths share this one core: Cloud Functions triggers (`functions/index.js:27-58`) and an HTTP webhook (`functions/src/webhookHandler.js`).
- **The webhook path is off in every build made from this repo.** The repo has no `.env` and no `.firebaserc`. The generated `BuildConfig.java:12` holds the placeholder `"MY_NOTIFICATION_WEBHOOK_URL"`. `sanitizeUrl` turns this into null, so `notifyAsync` returns at once (`NotificationWebhookClient.kt:35-41,57`).
- **The Cloud Functions path needs the Blaze plan.** The code says the target is the free Spark plan (`functions/src/firebaseAdmin.js:11`, `NotificationWebhookClient.kt:19-20`). Whether the functions are deployed is unverifiable from code.
- **Push and in-app work today only if one server path is live.** No notification doc can come from the client, because the rules forbid it (`firestore.rules:258`). The in-app panel and push therefore depend on the same server path.
- **Biggest logic blockers:**
  - Webhook dedupe keys collide on repeated transitions, so the second notification is dropped.
  - A manager who approves payroll gets HTTP 403, so no notification goes out.
  - The client chooses `eventId`, so a user can spam notifications.
  - Join requests, role changes, the employee lifecycle, salary reversal, reminders and billing have no notifications at all.
- **Permissions:** the app asks for camera, location and notifications in context, which is good. Gaps:
  - The expense camera has no handling for "permanently denied".
  - Banners stay after the user grants access in Settings.
  - The notification prompt has no denial feedback.
  - There is no geofence.
  - An approximate-only location is accepted without a warning.

---

## 2. How the system works today

**Client (Android)**
- `POST_NOTIFICATIONS` is declared (`app/src/main/AndroidManifest.xml:12`). The FCM service is registered (`AndroidManifest.xml:51-57`). The default channel is `salarysaathi_events` (`AndroidManifest.xml:59-61`, `PushMessagingService.kt:42`).
- The channel is created with IMPORTANCE_HIGH (`PushMessagingService.kt:72-82`). This happens in `MainActivity.kt:19` and before each foreground notify (`PushMessagingService.kt:125`).
- Foreground pushes are built by the app (`PushMessagingService.kt:123-151`). Background and killed-app pushes are shown by the FCM SDK from the `notification` payload. The tap extras are read in `MainActivity.kt:20,29-33` and `PushMessagingService.kt:46-55`.
- Tap routing for each role is in `SalarySaathiApp.kt:625-672`.

**Token storage**
- Tokens are stored at `users/{uid}/devices/{sha256(token)[:40]}` with the fields `{token, platform, appVersion, updatedAt}` (`SalarySaathiRepository.kt:156-157,201-217`).
- The app registers the token on sign-in and on launch (`SalarySaathiApp.kt:378-382`) and on refresh (`PushMessagingService.kt:114-120`). It removes the token on sign-out (`PushMessagingService.kt:94-101`, `SalarySaathiApp.kt:439-444`).
- The rules allow only the owner of the doc to write it (`firestore.rules:262-273`).

**In-app collection**
- Notifications are stored at `users/{uid}/notifications/{dedupeKey}`. The panel reads them with a live query: newest first, limit 100 (`SalarySaathiRepository.kt:178-185`).
- The client may only read them and change `read`/`readAt` (`firestore.rules:251-259`).

**Send path**
1. The repository commits a write. Then it calls `NotificationWebhookClient.notifyAsync(ownerUid, companyId, kind, docId, created, beforeStatus, beforeNetPayable)` from 17 places (`SalarySaathiRepository.kt:1280-2893`). The call is fire-and-forget: 8 s connect, 12 s read, no retry (`NotificationWebhookClient.kt:65-97`).
2. The webhook checks the request in this order:
   - It verifies the Firebase ID token (`webhookHandler.js:315-333`).
   - It requires the caller to be the owner or a member (`:155-160`).
   - It enforces the owner-only kinds (`:17-21,161-163`).
   - It re-reads the document itself (`:165-169`).
   - It checks the role for each event (`:87-115`).
3. `buildEvents` maps the state change to events, recipients and text (`notificationEvents.js:41-178`).
4. `deliverInApp` resolves recipients and writes the notification doc with `create()` (`inAppDelivery.js:11-69`):
   - OWNER is `ownerUid`.
   - MANAGERS is `company.managerUids`.
   - STAFF is `doc.staffUid`, or `employees/{entityId}.staffUid` for bulk attendance.
   - The actor is skipped (`:36`). Any recipient who is not the owner and not in `memberUids` is dropped (`:37-40`).
5. `sendPush` sends one FCM message per device token, with a `notification` block and a `data` block on channel `salarysaathi_events` (`pushDelivery.js:14-26,32-99`). It deletes invalid tokens (`:60-63`) and retries transient errors (`:72-96`).
   - Webhook path: the push is sent inline (`webhookHandler.js:197-223`).
   - Cloud Functions path: the `onDocumentCreated` trigger sends the push (`functions/index.js:52-58`).
6. The Cloud Functions alternative uses Firestore triggers on the same 6 collections plus `join_requests` (`functions/index.js:45-51`). The region is `asia-southeast1`, the same as the Firestore database (`:22`) and the runtime is nodejs22 (`firebase.json:9-15`).
   - Before the first deploy in this region, run `firebase functions:list`. Delete any copy left in `asia-south1` (for example `cleanupAttendanceSelfies`), or answer yes when the CLI offers to delete it. Otherwise both copies run.

**Config needed (none of it is in the repo)**
- A private `.env` with `NOTIFICATION_WEBHOOK_URL=https://...`. The app reads it in `app/build.gradle.kts:76-78`. The placeholder is at `.env.example:11`.
- A live Render service (`render.yaml:1-14`) or Vercel service (`functions/vercel.json`) with `FIREBASE_SERVICE_ACCOUNT_JSON` set by hand. Render marks it `sync: false`.
- **Or:** the Blaze plan with the functions deployed.
- The CI builds do not inject the URL (`.github/workflows/android-replay-regression.yml:47`, `mobile-agent-qa.yml:214-218`).

---

## 3. Currently implemented notifications

How to read "Status":
- "Code-complete" means the trigger, server event and client routing all exist.
- Delivery still needs a live server path (see section 2). "Partial" means a known defect limits the event.

| Event | Triggered by | Recipient | Message | Condition | Channel | Status | Evidence |
|---|---|---|---|---|---|---|---|
| ATTENDANCE_SUBMITTED | Staff self check-in or reapply (`applyStaffAttendance`) | Owner + managers | "{emp} submitted attendance for {date}." | PENDING_APPROVAL on create, or after REJECTED | Both | Partial (a repeat resubmit is deduped away) | `SalarySaathiRepository.kt:1280`; `notificationEvents.js:112-114` |
| ATTENDANCE_APPROVED | Owner or manager | Staff | "{emp}, your attendance for {date} was approved." | PENDING_APPROVAL to APPROVED | Both | Code-complete | `SalarySaathiRepository.kt:1344`; `notificationEvents.js:115-117` |
| ATTENDANCE_REJECTED | Owner or manager | Staff | "...was rejected." (no reason) | PENDING_APPROVAL to REJECTED | Both | Partial (no reason; a repeat rejection is dropped) | `notificationEvents.js:118-120`; `SalarySaathiRepository.kt:1324-1326` |
| ATTENDANCE_BULK_UPDATED | Owner applies a date range for 1 employee | Linked staff | "Attendance updated" + audit summary | audit_log `BULK_ATTENDANCE_RANGE` | Both | Code-complete | `SalarySaathiRepository.kt:1564`; `notificationEvents.js:164-172`; `inAppDelivery.js:24-28` |
| ADVANCE_REQUESTED | Staff | Owner only | "{emp} requested an advance of {amt}." | created PENDING_OWNER | Both | Partial (managers are not told) | `SalarySaathiRepository.kt:1688`; `notificationEvents.js:86-88` |
| ADVANCE_RECORDED | Owner disburses | Staff | "...an advance of {amt} was recorded for you." | created ACTIVE | Both | Code-complete | `SalarySaathiRepository.kt:1640`; `notificationEvents.js:89-91` |
| ADVANCE_APPROVED | Owner | Staff | "...your advance of {amt} was approved (requested X)." | PENDING_OWNER to ACTIVE | Both | Code-complete | `SalarySaathiRepository.kt:1804`; `notificationEvents.js:96-101` |
| ADVANCE_REJECTED | Owner | Staff | "...request of {amt} was rejected." (no reason) | PENDING_OWNER to REJECTED | Both | Partial (no reason) | `notificationEvents.js:102-104` |
| EXPENSE_SUBMITTED | Staff or manager | Owner + managers (not the actor) | "{emp} submitted an expense of {amt}." | created PENDING_MANAGER | Both | Code-complete | `SalarySaathiRepository.kt:1947`; `notificationEvents.js:61-65` |
| EXPENSE_FORWARDED | Manager | Owner | "...forwarded for your approval." | PENDING_MANAGER to PENDING_OWNER | Both | Code-complete | `SalarySaathiRepository.kt:1999`; `notificationEvents.js:69-71` |
| EXPENSE_APPROVED | Owner | Staff | "...your expense of {amt} was approved." | PENDING_* to APPROVED | Both | Code-complete | `SalarySaathiRepository.kt:2043`; `notificationEvents.js:72-74` |
| EXPENSE_REJECTED | Manager or owner | Staff | "...was rejected. Reason: ..." | to REJECTED | Both | Code-complete | `notificationEvents.js:75-78` |
| SALARY_GENERATED | Owner generates or saves payroll | Staff | "...your salary for {month} is {amt}." | payroll_records created | Both | Code-complete | `SalarySaathiRepository.kt:2148,2262`; `notificationEvents.js:128-131` |
| SALARY_MODIFIED | Owner edits a draft | Staff | "...changed from X to Y." | PENDING and net changed | Both | Partial (an A to B to A change is dropped) | `SalarySaathiRepository.kt:2158,2262,2324`; `notificationEvents.js:147-150` |
| SALARY_APPROVED | Owner or manager | Staff | "...salary for {month} ({amt}) was approved." | PENDING to APPROVED | Both | Partial (manager approval gets 403; a re-approval is dropped) | `SalarySaathiRepository.kt:2351-2353,2398`; `webhookHandler.js:161-163` |
| SALARY_REOPENED | Owner | Staff | "...was reopened for changes." | APPROVED to PENDING | Both | Partial (a repeat is dropped) | `SalarySaathiRepository.kt:2446`; `notificationEvents.js:143-145` |
| SALARY_PAID | Owner (cash or Razorpay) | Staff | "...your salary of {amt} for {month} was paid on {date}." | to PAID | Both | Code-complete | `SalarySaathiRepository.kt:2893`; `notificationEvents.js:136-139` |
| SALARY_CORRECTION | Owner | Staff | "...a salary correction of +/-{amt}... Reason: ..." | payroll_adjustments created | Both | Code-complete | `SalarySaathiRepository.kt:2504`; `notificationEvents.js:154-162` |

Lane conflict, resolved: one lane marked these events "working" and another marked them "partial". The code proves the logic exists. It also proves that a build from this repo never calls the webhook (`BuildConfig.java:12`). Real delivery is unverifiable from code.

---

## 4. Defects and failing triggers

1. **The webhook is disabled in every repo build.**
   - Evidence: `BuildConfig.java:12`, `NotificationWebhookClient.kt:35-41,57`, `.env.example:11`, and there is no `.env`.
   - Impact: the app makes no notification call unless someone builds it with a private `.env`.
2. **The Cloud Functions path needs Blaze, but the code targets Spark.**
   - Evidence: `firebaseAdmin.js:11`, `NotificationWebhookClient.kt:19-20`. There is no `.firebaserc`.
   - Impact: the fallback path is probably not deployed (unverifiable).
3. **Webhook dedupe keys collide.**
   - Evidence: no caller passes `eventId`. `defaultEventId` is `${beforeStatus}_to_${state}` (`webhookHandler.js:117-123`), and the key is `${type}_${docId}_${eventId}` (`notificationEvents.js:48`). An existing key counts as a duplicate (`inAppDelivery.js:57-65`).
   - Impact: these events are silently dropped:
     - a second attendance rejection or resubmission;
     - a re-approval after reopen;
     - an A to B to A salary edit.
4. **A manager's payroll approval sends no notification.**
   - Evidence: managers may approve (`SalarySaathiRepository.kt:2351-2353`), but `payroll_records` is owner-only on the webhook (`webhookHandler.js:17-21,161-163`), so the call gets HTTP 403.
   - Impact: staff are not told that their salary was approved.
5. **The client chooses `eventId`, and there is no rate limit or App Check.**
   - Evidence: `webhookHandler.js:142-144,178`.
   - Impact: a staff member can re-post their own pending attendance with `beforeStatus=REJECTED` and a new `eventId` each time. The owner and every manager then get a push each time. This is a spam vector.
6. **Duplicates if both paths are live.**
   - Evidence: the triggers use `event.id` (`functions/index.js:36`), and the webhook uses the deterministic id. The `sentTokens` update has no transaction (`pushDelivery.js:40-58,84`).
   - Impact: update events can be duplicated in the panel and as push.
7. **Delivery is fire-and-forget, with no retry or queue.**
   - Evidence: `NotificationWebhookClient.kt:89-97`.
   - Impact: if the app is killed after a commit, or the Render free plan has a cold start longer than 8 s or 12 s, the event is lost.
8. **STAFF events are dropped silently for unlinked employees.**
   - Evidence: `inAppDelivery.js:31-40`.
   - Impact: an employee with no `staffUid`, or who is not in `memberUids`, gets nothing.
9. **Salary reversal sends no notification.**
   - Evidence: there is no `notifyAsync` in `reversePayrollRecord` (`SalarySaathiRepository.kt:2910-2951`), no REVERSED branch in `notificationEvents.js:124-152`, and REVERSED is not allowed at `webhookHandler.js:30`.
10. **Owner/manager single marking and the one-date bulk mark send nothing.**
    - Evidence: `recordAttendance` has no `notifyAsync` (`SalarySaathiRepository.kt:1101-1158`). `bulkMarkAttendance` has none either (`:1360-1458`). Its audit action `BULK_ATTENDANCE` is ignored, because only `BULK_ATTENDANCE_RANGE` is handled (`notificationEvents.js:165`).
11. **Rejection reasons are missing for attendance and advances.**
    - Evidence: the reason is saved (`SalarySaathiRepository.kt:1324-1326`) but is not used in the message (`notificationEvents.js:103-104,119-120`).
12. **Sign-out can hang while offline.**
    - Evidence: the Firestore delete in `unregisterCurrentToken` is awaited (`SalarySaathiRepository.kt:221`), and auth sign-out runs only after it returns (`SalarySaathiApp.kt:440-443,586-588,782-784`). Plausible.
13. **A new token can register under the old user.**
    - Evidence: `deleteToken()` runs before auth sign-out (`PushMessagingService.kt:98-99` vs `SalarySaathiApp.kt:442`), and `onNewToken` then uses `currentUser` (`:114-119`). Plausible.
14. **A failed unregister leaves the token on the old user.**
    - Evidence: the failure is only logged (`PushMessagingService.kt:100`).
    - Impact: on a shared phone, both users' pushes arrive.
15. **A pending tap target survives sign-out.**
    - Evidence: `NotificationNavigation.pending` (`PushMessagingService.kt:43`) is consumed only at `SalarySaathiApp.kt:671`.
    - Impact: the next user is routed to the old target.
16. **The small icon is wrong.**
    - Evidence: the service uses `R.mipmap.ic_launcher` (`PushMessagingService.kt:143`). There is no `default_notification_icon` meta-data and no monochrome notification drawable.
    - Impact: the status bar probably shows a white square.
17. **Managers have no route to the salary-approval list.**
    - Evidence: `SALARY_*` types go to the manager's own staff payroll tab (`SalarySaathiApp.kt:654-667`).
18. **Minor defects:**
    - `onNewToken` overwrites `appVersion` with `"refresh"` (`PushMessagingService.kt:117`).
    - The badge and "Mark all read" cover only 100 docs (`SalarySaathiRepository.kt:178,181`).
    - The panel's push banner does not refresh (`NotificationPanel.kt:96`).
    - A target in an inaccessible company is still marked read (`SalarySaathiApp.kt:627-632,670`).

---

## 5. Permissions audit

**Declared:** CAMERA (`AndroidManifest.xml:9`), COARSE location (`:10`), FINE location (`:11`), POST_NOTIFICATIONS (`:12`). The camera feature has `required=false` (`:5`). minSdk is 24 and targetSdk is 36 (`app/build.gradle.kts:18-19`).

| Permission | Requested when | Rationale | Denied | Permanently denied | Revoked or granted later | Gaps |
|---|---|---|---|---|---|---|
| Camera (selfie) | Tap on "Take selfie" (`StaffPortalScreens.kt:767-775`) | Static line in the form (`:751-759`) | Error (`:413-424`) | "Open settings" (`:832-839,185-192`) | Checked again on tap; the banner stays (`:279`) | No rationale dialog; the post-denial check gives false "blocked" results (`:419`); banner stays; the gallery lets the user attach any image as a selfie (`:305-322`) |
| Camera (expense bill) | Tap (`AdvancesExpensesScreen.kt:1345-1349`, `StaffPortalScreens.kt:2020-2024`) | None | Generic error (`AdvancesExpensesScreen.kt:1207-1215`, `StaffPortalScreens.kt:1908-1916`) | **No Settings link** | Checked again on tap | A permanently denied user sees the same error every time |
| Location | Tap on "Get location"; auto-fetch only if already granted (`StaffPortalScreens.kt:449-453,789-799`) | Static line (`:753-758`) | Error; submit is blocked (`:921-931`) | "Open settings" (`:463-468`) | **No re-check on resume** (`:451`) | COARSE accepted with no warning (`:458-459`); no check that location services are on (`LocationAndImageHelper.kt:48-71`); no accuracy check; `@SuppressLint("MissingPermission")` (`:42`); **no geofence** |
| Notifications (13+) | Staff: after the first successful submit (`SalarySaathiApp.kt:397-401`). Owner: Home with pending items. Manager: Approvals with pending items (`:1341-1355`) | Pre-prompt dialog (`:1357-1387`) | **Empty result callback** (`:385`) | Settings row deep link (`SettingsScreen.kt:410-418,437-439`) | Settings row checks again on resume (`SettingsScreen.kt:390-393`) | "Done" flag is per user, but the permission is per install (`UserAppearancePreferences.kt:307-310`); a manager's own submits never prompt (`SalarySaathiApp.kt:1039,1047,1052`); the token is registered before the permission (`:377-382`); the foreground push is dropped silently (`PushMessagingService.kt:126-130`) |

Other permission findings:
- The FileProvider `cache-path path="."` exposes the whole cache directory (`res/xml/file_paths.xml:5`).
- CameraX is commented out (`app/build.gradle.kts:91-94`), so the app cannot force the front camera.
- The onboarding tour does not explain any permission (`OnboardingTourDialog.kt`).

**Recommended permission flow** (Android best practice):
1. Do not ask at launch. Keep the current in-context triggers.
2. Before each system request:
   - If `shouldShowRequestPermissionRationale` is true, show a short rationale dialog that says why.
   - Otherwise, launch the system request directly.
3. On the result:
   - Granted: continue the action.
   - Denied, and rationale is now true: show a soft message and a retry button.
   - Denied, and rationale is false after a request this session: treat it as permanent. Show "Open settings".
4. On ON_RESUME, check every permission again:
   - Clear stale banners.
   - Start the location auto-fetch again.
   - Refresh the panel's push banner.
5. Location:
   - Ask for FINE and COARSE together.
   - If only COARSE is granted, explain why precise location is needed and ask again.
   - Use `SettingsClient` to turn on location services.
   - Add a geofence check if the owner wants one (product decision).
6. Notifications:
   - Store the "prompted" flag per install.
   - Handle the result: on denial, show a snackbar that points to the Settings row.
   - Add a prompt for a manager's own submits.
7. Expense camera: reuse the selfie path's handling for "permanently denied".

---

## 6. Missing notification scenarios and recommendations

Missing, with evidence:
- **Join requests:**
  - submit and cancel (`SalarySaathiRepository.kt:628-686,834-850`)
  - approve and reject (`:688-832,852-881`)
  - The server has no `join_requests` kind (`webhookHandler.js:8-15`, `functions/index.js:45-50`).
- **Role changes and membership removal:** `saveEmployee` and `deleteEmployee` (`SalarySaathiRepository.kt:900-1100`).
- **Attendance:**
  - attendance marked by the owner or a manager (`:1101-1158`)
  - one-date bulk mark (`:1360-1458`)
- **Salary and payslips:**
  - salary reversal (`:2910-2951`)
  - payslip and WhatsApp dispatch (`:2953-3054`)
- **Advances and expenses:**
  - advance repayment or settlement (`:1820-1900`)
  - expense reimbursement inside a salary payment (`:2713-2908`)
- **Billing:** Razorpay plan upgrade, payment failure and unmatched payment (`:2520-2711`).
- **Reminders:** there is no scheduler for reminders. The only `onSchedule` job is selfie cleanup (`functions/index.js:60-65`).

Recommended, by priority:
- **High:**
  - join request submitted (to Owner)
  - join request decided (to Requester)
  - salary reversed (to Staff)
  - attendance marked or changed by the owner or a manager (to Staff)
  - advance requested (also to Managers, if they review advances)
  - rejection reasons in all reject messages
- **Medium:**
  - role changed or removed from the company (to the affected user)
  - payslip shared (to Staff)
  - expense reimbursed (to Staff)
  - advance settled (to Staff)
  - Razorpay payment failure or unmatched payment (to Owner)
- **Reminders:** these need a scheduler. On Spark that means an external cron that calls the webhook. On Blaze it means `onSchedule`.
  - attendance not marked by a set time (to Staff, plus a summary to Owner and Managers)
  - approvals pending for more than N hours (to Owner and Managers)
  - payroll not generated by a set day (to Owner)
  - plan expiry (to Owner)

---

## 7. Complete notification matrix

Status meanings:
- **Implemented:** the code is complete. Delivery still needs a live server path (section 2).
- **Partial:** the code exists but has a known defect.
- **Missing:** there is no trigger.

| ID | Action/Event | Triggered By | Recipient | Message | Trigger Condition | Current Status | Delivery Channel |
|---|---|---|---|---|---|---|---|
| N1 | Attendance check-in submitted | Staff | Owner, Managers | "{emp} submitted attendance for {date}." | Create PENDING_APPROVAL | Implemented | Both |
| N2 | Attendance resubmitted after rejection | Staff | Owner, Managers | Same as N1 | REJECTED to PENDING_APPROVAL | Partial (2nd+ resubmit dropped, defect 3) | Both |
| N3 | Attendance approved | Owner/Manager | Staff | "...attendance for {date} was approved." | PENDING_APPROVAL to APPROVED | Implemented | Both |
| N4 | Attendance rejected | Owner/Manager | Staff | "...was rejected. Reason: {reason}" | PENDING_APPROVAL to REJECTED | Partial (no reason; repeat dropped) | Both |
| N5 | Attendance marked or edited by Owner/Manager | Owner/Manager | Staff | "Your attendance for {date} was marked {status} by {actor}." | `recordAttendance` write | Missing | Both |
| N6 | Bulk mark, one date, many staff | Owner | Each linked Staff | "Your attendance for {date} was marked {status}." | `bulkMarkAttendance` / audit `BULK_ATTENDANCE` | Missing | Both |
| N7 | Bulk range, one employee | Owner | Staff | "Attendance updated: {summary}" | audit `BULK_ATTENDANCE_RANGE` | Implemented | Both |
| N8 | Attendance not marked by X time | System (scheduler) | Staff | "You have not marked attendance today." | No record by the configured time on a workday | Missing | Push |
| N9 | Daily attendance summary or pending count | System (scheduler) | Owner, Managers | "{n} staff not marked, {m} pending approval." | Configured time | Missing | Both |
| N10 | Advance requested | Staff | Owner (+ Managers?) | "{emp} requested an advance of {amt}." | Create PENDING_OWNER | Partial (managers not told) | Both |
| N11 | Advance recorded directly | Owner | Staff | "An advance of {amt} was recorded for you." | Create ACTIVE | Implemented | Both |
| N12 | Advance approved | Owner | Staff | "...approved (requested X)." | PENDING_OWNER to ACTIVE | Implemented | Both |
| N13 | Advance rejected | Owner | Staff | "...rejected. Reason: {reason}" | PENDING_OWNER to REJECTED | Partial (no reason) | Both |
| N14 | Advance repayment or settled | Owner / payroll recovery | Staff | "{amt} recovered; balance {bal}." | `recordManualRepayment` / recovery in `markRecordPaid` | Missing | In-app |
| N15 | Expense submitted | Staff/Manager | Owner, Managers (not the actor) | "{emp} submitted an expense of {amt}." | Create PENDING_MANAGER | Implemented | Both |
| N16 | Expense forwarded | Manager | Owner | "...forwarded for your approval." | PENDING_MANAGER to PENDING_OWNER | Implemented | Both |
| N17 | Expense approved | Owner | Staff | "...expense of {amt} was approved." | to APPROVED | Implemented | Both |
| N18 | Expense rejected | Manager/Owner | Staff | "...rejected. Reason: ..." | to REJECTED | Implemented | Both |
| N19 | Expense reimbursed | Owner (salary payment) | Staff | "Your expense of {amt} was reimbursed." | Expense to REIMBURSED | Missing | Both |
| N20 | Salary generated | Owner | Staff | "Your salary for {month} is {amt}." | payroll_records created | Implemented | Both |
| N21 | Salary draft modified | Owner | Staff | "...changed from X to Y." | PENDING, net changed | Partial (A to B to A dropped) | Both |
| N22 | Salary approved | Owner/Manager | Staff | "...salary for {month} ({amt}) was approved." | PENDING to APPROVED | Partial (manager approval gets 403; re-approval dropped) | Both |
| N23 | Salary approval pending for manager | Owner generates payroll | Managers (if they approve) | "{n} salaries await approval." | PENDING records exist | Missing (and no client route, defect 17) | Both |
| N24 | Salary reopened | Owner | Staff | "...reopened for changes." | APPROVED to PENDING | Partial (repeat dropped) | Both |
| N25 | Salary paid | Owner (cash/Razorpay) | Staff | "...paid on {date}." | to PAID | Implemented | Both |
| N26 | Salary correction | Owner | Staff | "Correction of +/-{amt}. Reason: ..." | payroll_adjustments created | Implemented | Both |
| N27 | Salary reversed | Owner | Staff | "Your salary for {month} was reversed." | to REVERSED | Missing | Both |
| N28 | Salary slip shared | Owner | Staff | "Your salary slip for {month} is ready." | `recordPayslipAndWhatsAppDispatch` | Missing | Both |
| N29 | Payroll not generated by day X | System (scheduler) | Owner | "Payroll for {month} is not generated yet." | Configured day of month | Missing | Push |
| N30 | Join request submitted | Requester | Owner | "{name} asked to join {company}." | `submitJoinRequest` | Missing | Both |
| N31 | Join request cancelled | Requester | Owner | "{name} cancelled the join request." | `cancelJoinRequest` | Missing | In-app |
| N32 | Join request approved (role set) | Owner | Requester | "You joined {company} as {role}." | `approveJoinRequest` | Missing | Both |
| N33 | Join request rejected | Owner | Requester | "Your request to join {company} was declined." | `rejectJoinRequest` | Missing | Both |
| N34 | Promoted to manager or role changed | Owner | Affected user | "Your role in {company} is now {role}." | `managerUids` or role change | Missing | Both |
| N35 | Removed from company | Owner | Affected user | "You were removed from {company}." | `deleteEmployee` / membership removal | Missing | Push (in-app may be unreadable after removal) |
| N36 | Employee added or linked | Owner | Staff | "You were added to {company}." | `saveEmployee` links a `staffUid` | Missing | Both |
| N37 | Employee salary terms edited | Owner | Staff | "Your salary details were updated." | `saveEmployee` changes pay fields | Missing | In-app |
| N38 | Company details or branding updated | Owner | — | — | `updateCompany` / `updateBranding` | Missing (recommend: no notification) | — |
| N39 | Razorpay plan upgrade success | Owner | Owner (other devices) | "Plan upgraded to {plan}." | `recordRazorpayPlanUpgradeSuccess` | Missing | In-app |
| N40 | Razorpay payment failure | System | Owner | "Payment of {amt} failed: {reason}." | `recordRazorpayFailure` | Missing | Both |
| N41 | Unmatched salary payment | System | Owner | "A payment of {amt} could not be matched." | `recordUnmatchedSalaryPayment` | Missing | Both |
| N42 | Plan expiry or limit reached | System (scheduler) | Owner | "Your plan expires on {date}." | N days before expiry | Missing | Both |
| N43 | Approvals pending too long | System (scheduler) | Owner, Managers | "{n} items waiting more than {h} hours." | Age of the oldest pending item | Missing | Push |
| N44 | Push delivery for any in-app doc | System | Every device of the recipient | Title/body + data route | Notification doc created | Implemented (deploy state unverifiable) | Push |

**Duplicate prevention notes**
- D1: The in-app write uses `create()` with a dedupe key (`inAppDelivery.js:57-65`). The key must be unique for each transition, but must not be chosen by the client. Use a server-side transition counter or `updatedAt`, instead of the client `eventId` (defects 3 and 5).
- D2: Run **only one** server path, webhook or Cloud Functions. Running both duplicates update events (defect 6).
- D3: The push notify id is `notificationId.hashCode()` (`PushMessagingService.kt:150-151`), so a re-delivered push replaces the older one on the device.
- D4: The actor never gets their own notification (`inAppDelivery.js:36`). Keep this rule for the new events.
- D5: Bulk events (N6) need one notification per staff member per batch, not one per record.
- D6: Reminders (N8, N9, N29, N42, N43) need a key per day or per period, such as `REMINDER_ATT_{uid}_{yyyyMMdd}`, so a scheduler retry does not send twice.

---

## 8. Verification plan after approval

1. **Config check:**
   - Build with a real `.env` URL. Confirm that `BuildConfig.NOTIFICATION_WEBHOOK_URL` is not the placeholder.
   - Confirm that `GET /health` returns "configured".
   - Or confirm that the Cloud Functions are deployed in a region that matches Firestore.
2. **Device matrix:** test on Android 12 and on Android 13 or later, with 3 accounts: Owner, Manager, Staff. Use 2 devices for one account to test multi-device delivery.
3. **For each approved N-ID**, fire the trigger and check each item:
   - the doc appears in `users/{uid}/notifications` for the right recipients only, and not for the actor;
   - the push arrives in the **foreground** (built by the app), the **background** (system tray) and when the app is **killed** (system tray);
   - a tap opens the right tab and sub-tab, the right company and the right month, for each role;
   - the item is then marked read.
4. **Permission states:**
   - Notifications granted, denied, permanently denied, and revoked in Settings. With denial, the in-app panel still updates and push is not shown. The Settings row reflects each change on resume.
   - Camera and location granted, denied, and "Don't ask again". Then grant in Settings and return: banners must clear and the location fetch must start again.
   - COARSE-only location. Location services off.
5. **Duplicates and repeats:**
   - reject, resubmit and reject the same attendance;
   - approve, reopen and approve the same salary;
   - an A to B to A salary edit.
   Each step must create exactly one notification.
6. **Security:** replay the webhook POST with a new `eventId`. The fixed server must not create a new notification.
7. **Lifecycle:**
   - sign out while offline: sign-out must finish;
   - switch users on one phone: the old user's pushes must stop;
   - tap a notification after sign-out: the new user must not be routed to it.
8. **Unlinked staff:** an employee with no `staffUid` must not break the batch. Log the skip and confirm it.
9. **Resilience:** a cold start of the Render service, and the app killed right after a save. Confirm the outcome against the chosen retry design.
10. **Visuals:** a monochrome small icon in the status bar. A badge count above 100.

---

## 9. Things that could not be verified from code

- Whether the Cloud Functions are deployed, and whether the Firebase project is on the Blaze plan (there is no `.firebaserc`).
- Whether a Render or Vercel webhook service is live, and whether `FIREBASE_SERVICE_ACCOUNT_JSON` is set on it.
- Whether any distributed build used a private `.env` with a real `NOTIFICATION_WEBHOOK_URL`.
- Real FCM delivery on devices, and OEM battery restrictions.
- Whether a tray tap with the standard `launchMode` passes the data extras to `onNewIntent` while the app is in the background (defect list item from lane 1; needs a device test).
- How long the Render free-plan cold start takes, compared with the client timeouts (8 s connect, 12 s read).
- Whether the emulator tests in `functions/test/*.test.js` pass. They were not run, because this audit is read-only.

---

Not checked: I did not re-read every line number cited by the lanes. I spot-checked the main claims (webhook config, owner-only kinds, manager approval, recipient filter). Before work starts, the owner must decide which server path to keep (defect 2 / note D2), because every notification depends on it.

---

# Appendix: Reviewer corrections (evidence check)

## Corrections

Most of the cited evidence holds. I opened these citations and they match the code: `webhookHandler.js:8-31,117-123,142-163,178,185`, `notificationEvents.js:41-178`, `inAppDelivery.js:11-69`, `firestore.rules:251-273`, `NotificationWebhookClient.kt:31-97`, `BuildConfig.java:12` (debug build only), `PushMessagingService.kt:42-151`, `SalarySaathiApp.kt:378-401,439-444,625-672`, `AndroidManifest.xml:5-12,51-61`, `file_paths.xml:5`, `build.gradle.kts:18-19,91-94`, and the 17 `notifyAsync` call sites. There is no `.env` and no `.firebaserc` in the repo root.

Claims that are wrong, overstated or unsupported:

1. **Defect 3, N21, section 3 SALARY_MODIFIED ("A to B to A is dropped"): wrong.** For `payroll_records`, `defaultEventId` adds the new net amount to the key (`webhookHandler.js:119-122`). So A→B and B→A get different keys. A drop happens only when a net amount comes back that already had a key, for example A→B→A→B, where the third edit collides with the first. The same rule applies to "re-approval after reopen" (N22) and "repeat reopen" (N24): they are dropped only if `netPayable` did not change. The plain collision is real only for attendance and advances, because their keys have no amount (`notificationEvents.js:48`; `webhookHandler.js:118`).
2. **Defects 3, 4 and 5 apply to the webhook path only.** The Cloud Functions handler uses `event.id` as `eventId` (`functions/index.js:36`), so its keys do not collide. It also never calls `assertActorAuthorizedForEvents` or the OWNER_ONLY check (`functions/index.js:29-41`). On that path a manager's payroll approval notifies the staff member. N22 and section 3 should say "webhook: 403". Also note: the CF path has no actor-role check at all.
3. **Defect 4: the 403 has two causes.** The client passes the company owner's uid as `ownerUid` (`SalarySaathiRepository.kt:2353-2354,2399`). The request then hits `OWNER_ONLY_KINDS` (`webhookHandler.js:161-163`). If it got past that, the `default` branch would still return 403 for SALARY_* (`webhookHandler.js:109-112`).
4. **Defect 5 ("no App Check"): imprecise.** The app does set up App Check (`app/src/main/java/com/example/AppCheckInit.kt:18-41`). The real gap is narrower: the webhook client sends no App Check header (`NotificationWebhookClient.kt:81-82`), and the webhook does not check one (`webhookHandler.js:306-341`). The spam scenario itself is confirmed. A staff member is allowed to send ATTENDANCE_SUBMITTED for their own record (`webhookHandler.js:93-96`), and they choose `eventId` (`:142,178`).
5. **Defect 17: misframed.** Managers do have a salary-approval list: `salariesAwaitingMyApproval` on the Approvals tab (`SalarySaathiApp.kt:1349`). Managers get SALARY_* notifications only as payees, because the recipient is always `['STAFF']` (`notificationEvents.js:129-159`). So routing those to the manager's own payroll tab (`SalarySaathiApp.kt:660-664`) is correct. The real gap is N23: no notification is sent at all.
6. **D3: overstated.** Replacement by `notificationId.hashCode()` works only for foreground pushes the app builds (`PushMessagingService.kt:135-151`). The FCM payload has no `android.notification.tag` (`functions/src/pushDelivery.js:14-26`). So a re-delivered push in the background or killed state can stack in the tray.
7. **N36 trigger ("`saveEmployee` links a `staffUid`"): wrong.** `saveEmployee` never sets `staffUid` (`SalarySaathiRepository.kt:900-942`). The link is made in `approveJoinRequest`: `staffUid = request.requesterUid` (`SalarySaathiRepository.kt:~722`, offset +35 inside the function at 688). So N36 is the same trigger as N32.
8. **N34 ("promoted to manager or role changed"): no such action exists.** `managerUids` and role are set only in `approveJoinRequest` (`SalarySaathiRepository.kt:701-704,724,786`). They are reduced only in `deleteEmployee` (`:971-972,1061-1062`). There is no separate role-change function in the repository or the ViewModel. N34 should be merged into N32 and N35, or marked "no trigger exists".
9. **Section 5, recommendation 5 ("Ask for FINE and COARSE together"): already done.** See `StaffPortalScreens.kt:796-798`, and the result handling that accepts either at `:458-459`.
10. **Section 2, webhook check order: incomplete.** Two checks come before token verification: the Content-Type check and the Bearer-header check (`webhookHandler.js:315-326`). The role check runs after `buildEvents` (`:180-185`), not as a separate gate.
11. **Section 1 / defect 1 ("every build"): only partly checked.** Only the debug `BuildConfig` exists (`app/build/generated/source/buildConfig/debug/com/example/BuildConfig.java:12`). The claim for all builds rests on the secrets plugin falling back to `.env.example` (`app/build.gradle.kts:76-80`; `.env.example:11`). That is correct by config, but no release build was looked at.
12. **Minor citation drift.** `approvePayrollRecords` starts at `SalarySaathiRepository.kt:2346`; the "managers may approve" logic is at `:2352-2358`, not `:2351-2353`.

## Missing rows

Business actions in `SalarySaathiRepository.kt` and `SalarySaathiViewModel.kt` that the matrix does not list:
- `createCompany` / `registerCompany` (`SalarySaathiRepository.kt:463`; ViewModel `:711`). Not needed, but list it as "no notification".
- `addBranch` (`SalarySaathiRepository.kt:883`; ViewModel `:827`).
- `updateRazorpayEnvironment` / `switchRazorpayEnvironment` (`SalarySaathiRepository.kt:2520`; ViewModel `:1302`).
- `retryWhatsAppLog` / `retryWhatsAppDelivery` (`SalarySaathiRepository.kt:3012`; ViewModel `:1459`). The matrix covers payslip dispatch (N28) but not the retry or a failed dispatch.
- `reviewAdvanceRequest` approving a lower amount: covered inside N12's message, which is fine. But advance auto-recovery during `markRecordPaid` (`:2713-2908`) is folded into N14 with no evidence of what status it writes.
- `reopenPayrollRecord` takes a `reason` (`SalarySaathiRepository.kt:2417`), but the SALARY_REOPENED message drops it (`notificationEvents.js:144-145`). The rejection-reason gap is the same kind of problem, so add it as a defect next to item 11.
- `ensureCompanyDirectoryRegistered`, `lookupCompanyByJoinCode`, `previewAttendanceRange` and `generatePayslipPdf` are read-only or local. Listing them is optional.

Roles:
- Code defines only OWNER, MANAGER and STAFF (`SalarySaathiModels.kt:36-40`). The matrix also uses "Requester" and "System". Both are fine but should be labelled as non-roles. A requester has no membership yet, so in-app delivery would fail the `memberUids` filter (`inAppDelivery.js:37-40`) and needs a special case.
- **Manager as payee/submitter** is missing as a distinct role case. Managers submit attendance, expenses and advances (`SalarySaathiApp.kt:1036-1052`) and receive SALARY_* as payees. Because the actor is excluded (`inAppDelivery.js:36`), a manager's own submit reaches the owner and the *other* managers. The matrix does not say this.
- **"Other managers"** when one manager acts. This is the same exclusion rule. It should appear in N1, N15 and N16.

## Verdict

The report is mostly accurate, and its main findings hold:
- The webhook is off in builds from this repo.
- Manager payroll approval gets 403 on the webhook.
- The client chooses `eventId`, which allows spam.
- There are no notifications for reversal, join requests or owner-marked attendance.
- The permission gaps are as described.

It needs these corrections before anyone acts on it:
- The salary-key collision example is wrong (item 1).
- Defects 3, 4 and 5 must be scoped to the webhook path (item 2).
- Defect 17 is misframed (item 5).
- The N34 and N36 triggers do not exist as described (items 7 and 8).
- D3 holds only for foreground pushes (item 6).
- App Check exists in the app but is not enforced on the webhook (item 4).

I did not re-open every permissions citation in `SettingsScreen.kt`, `LocationAndImageHelper.kt`, `UserAppearancePreferences.kt` or `StaffPortalScreens.kt:1908-2024`, so treat those as spot-checked only. Deployed state is still unverifiable from code.
