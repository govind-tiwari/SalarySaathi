# SalarySaathi Android FCM Notification Matrix

> **Scope:** Android system push notifications via Firebase Cloud Messaging (FCM) only.  
> No web push and no new in-app notification UI were added.

Every meaningful business action in SalarySaathi delivers an Android system notification via FCM (`push.status: 'PENDING' -> 'SENT'`). Previously `IN_APP_ONLY` confirmation events (`COMPANY_REGISTERED`, `EXPENSE_REIMBURSED`, `LEDGER_CONTACT_CREATED`, `LEDGER_ENTRY_RECORDED`, `LEDGER_ENTRY_REVERSED`, and `LEDGER_SHARE_ACCEPTED`) now deliver via FCM push.

---

## 1. Audited Modules

1. **Auth, Company & Join Requests** (`audit_logs`, `join_requests`)
2. **Employees & Roles** (`employees`, `memberships`)
3. **Attendance** (`attendance`, `audit_logs` for bulk range updates)
4. **Expenses** (`expenses`)
5. **Advances** (`advances`, `advance_transactions`)
6. **Payroll & Adjustments** (`payroll_records`, `payroll_adjustments`, `payroll_periods`)
7. **Payslips / WhatsApp Sharing** (`whatsapp_logs`)
8. **Payments / Razorpay** (`payment_transactions`)
9. **Shared & Personal Ledger** (`ledger_relationships/{id}/audit_events`)
10. **Scheduled Reminders** (scheduled attendance, payroll, and pending-approval reminders)

---

## 2. Roles

| Role | Description |
| --- | --- |
| **Owner** | Business creator/admin (`ownerUid`). Receives approvals, ready-to-pay notices, payment alerts, and company confirmations. |
| **Manager** | Approved member with `role === 'MANAGER'`. Receives scoped approval queues (expenses, attendance, payroll approval) when in `managerUids` / `scopedManagerUids`. |
| **Staff** | Linked employee (`staffUid` in `memberUids`). Receives personal attendance, expense, advance, payroll, slip, and security notices. |
| **Join Requester** | User requesting to join a company (`join_requests`). Allowed to receive `JOIN_REQUEST_*` and `MEMBER_REMOVED` events even when not in `memberUids`. |
| **Ledger Owner** | Creator of a personal or business ledger relationship (`relationship.ownerUid`). |
| **Linked Contact** | Connected counterparty on a shared ledger (`relationship.shareStatus === 'CONNECTED'` and `linkedUid`). |
| **Email Invitee** | Verified Firebase Auth user matching `relationship.pendingEmail` on a `SHARE_EMAIL_INVITED` action. |

---

## 3. Android Notification Channels

Defined in [`functions/src/pushPolicy.js`](../../functions/src/pushPolicy.js):

| Channel ID | Categories | Purpose |
| --- | --- | --- |
| `salarysaathi_payroll` | `PAYROLL` | Salary generation, approval, payout, reversal, corrections, slips, salary terms. |
| `salarysaathi_approvals` | `EXPENSE`, `ADVANCE`, `TEAM` | Expense/advance submissions, approvals, rejections, employee & role updates, join requests. |
| `salarysaathi_attendance` | `ATTENDANCE` | Attendance submissions, approvals, rejections, direct marks, bulk updates. |
| `salarysaathi_security` | `SECURITY`, `PAYMENT` | Payment details changed, member removed, plan upgrade, payment failures/unmatched. |
| `salarysaathi_ledger` | `LEDGER` | Ledger contacts, entries, reversals, invites, share acceptance/decline/revocation/disconnect. |
| `salarysaathi_reminders` | `REMINDER` | Scheduled attendance, payroll, and pending-approvals reminders. |
| `salarysaathi_events` | `COMPANY`, `GENERAL` (fallback) | Company registration and any uncategorized event. |

Every FCM message also includes:
- `android.notification.tag = notificationId` (deduplicates on device).
- `android.priority = 'high'` when `priority === 'HIGH'` (or missing), `'normal'` otherwise.
- `data.category` and `data.priority` as strings alongside `notificationId`, `type`, `route`, `companyId`, `ownerUid`, `entityId`, `periodKey`.
- `lockScreenBody` redaction when `hideAmountsOnLockScreen === true` (never leaks `₹` amounts).

---

## 4. Complete Business-Event-to-Recipient Matrix

| Event | Trigger / Collection | Actor | Recipients | Role | Condition | Title | Message | Channel | Navigation (`route`) | Priority |
| --- | --- | --- | --- | --- | --- | --- | --- | --- | --- | --- |
| `COMPANY_REGISTERED` | `audit_logs` (`REGISTER_COMPANY`) | Owner | Owner (`allowActor: true`) | Owner | On create | Business registered | `{summary}` or `Your business {company} is registered and ready.` | `salarysaathi_events` | `home` | `NORMAL` |
| `JOIN_REQUEST_SUBMITTED` | `join_requests` | Requester | Owner + Actor confirmation (`_actor`) | Owner, Join Requester | `status == 'PENDING'` (max 1/day/company) | New join request | `{who} asked to join {company} as {role}.` | `salarysaathi_approvals` | `staff` | `HIGH` |
| `JOIN_REQUEST_APPROVED` | `join_requests` | Owner | Requester + Actor confirmation (`_actor`) | Join Requester, Owner | `PENDING -> APPROVED` | Join request approved | `You joined {company} as {role}.` | `salarysaathi_approvals` | `home` | `NORMAL` |
| `JOIN_REQUEST_REJECTED` | `join_requests` | Owner | Requester + Actor confirmation (`_actor`) | Join Requester, Owner | `PENDING -> REJECTED` | Join request declined | `Your request to join {company} was declined.{reason}` | `salarysaathi_approvals` | `home` | `NORMAL` |
| `EMPLOYEE_ADDED` | `employees` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | On create with `staffUid` | Added to business | `{emp}, your profile is ready at {company}.` | `salarysaathi_approvals` | `home` | `NORMAL` |
| `EMPLOYMENT_STATUS_CHANGED` | `employees` | Owner | Staff | Staff | `status` changed with `staffUid` | You are active again / You were marked inactive | Status change summary | `salarysaathi_approvals` | `home` | `NORMAL` |
| `PAYMENT_DETAILS_UPDATED` | `employees` | Owner | Staff | Staff | `before.paymentDetailsChanged === true` | Payment details changed | `{emp}, your bank or UPI details at {company} were changed...` | `salarysaathi_security` | `home` | `HIGH` (non-mutable) |
| `SALARY_TERMS_UPDATED` | `employees` | Owner | Staff | Staff | Any pay field changed | Salary details updated | `{emp}, your salary details at {company} were updated.` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `MEMBER_ROLE_CHANGED` | `memberships` | Owner | Member + Actor confirmation (`_actor`) | Staff/Manager, Owner | `APPROVED -> APPROVED` role change | Your role changed | `You are now {role} at {company}.` | `salarysaathi_approvals` | `home` | `NORMAL` |
| `MEMBER_REMOVED` | `memberships` | Owner | Removed member + Actor confirmation (`_actor`) | Join Requester / Removed, Owner | `status -> REMOVED` | Removed from business | `You were removed from {company}.` | `salarysaathi_security` | `home` | `HIGH` (non-mutable) |
| `ATTENDANCE_SUBMITTED` | `attendance` | Staff | Owner, Scoped Managers + Actor confirmation (`_actor`) | Owner, Manager, Staff | `approvalStatus == 'PENDING_APPROVAL'` | Attendance submitted | `{emp} submitted attendance for {date}.` | `salarysaathi_attendance` | `attendance` | `HIGH` |
| `ATTENDANCE_APPROVED` | `attendance` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | `PENDING_APPROVAL -> APPROVED` | Attendance approved | `{emp}, your attendance for {date} was approved.` | `salarysaathi_attendance` | `attendance` | `NORMAL` |
| `ATTENDANCE_REJECTED` | `attendance` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | `PENDING_APPROVAL -> REJECTED` | Attendance rejected | `{emp}, your attendance for {date} was rejected.{reason}` | `salarysaathi_attendance` | `attendance` | `NORMAL` |
| `ATTENDANCE_MARKED` | `attendance` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | Direct mark or override (non-range) | Attendance marked | `{emp}, your attendance for {date} was marked {label}.` | `salarysaathi_attendance` | `attendance` | `NORMAL` |
| `ATTENDANCE_BULK_UPDATED` | `audit_logs` (`BULK_ATTENDANCE_RANGE`) | Owner/Manager | Staff | Staff | On create | Attendance updated | Bulk range summary | `salarysaathi_attendance` | `attendance` | `NORMAL` |
| `EXPENSE_SUBMITTED` | `expenses` | Staff | Owner, Scoped Managers + Actor confirmation (`_actor`) | Owner, Manager, Staff | Created with `PENDING_MANAGER` | Expense submitted | `{emp} submitted an expense of {amt}.` | `salarysaathi_approvals` | `expenses` | `HIGH` |
| `EXPENSE_RECORDED` | `expenses` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | Created with `APPROVED` | Expense recorded | `{emp}, an expense of {amt} was recorded for you.` | `salarysaathi_approvals` | `expenses` | `NORMAL` |
| `EXPENSE_FORWARDED` | `expenses` | Manager | Owner + Actor confirmation (`_actor`) | Owner, Manager | `PENDING_MANAGER -> PENDING_OWNER` | Expense forwarded | `{emp}'s expense of {amt} was forwarded for your approval.` | `salarysaathi_approvals` | `expenses` | `HIGH` |
| `EXPENSE_APPROVED` | `expenses` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | `-> APPROVED` | Expense approved | `{emp}, your expense of {amt} was approved.` | `salarysaathi_approvals` | `expenses` | `NORMAL` |
| `EXPENSE_REJECTED` | `expenses` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | `-> REJECTED` | Expense rejected | `{emp}, your expense of {amt} was rejected.{reason}` | `salarysaathi_approvals` | `expenses` | `NORMAL` |
| `EXPENSE_REIMBURSED` | `expenses` | Owner (via payroll) | Staff | Staff | `APPROVED -> REIMBURSED` | Expense reimbursed | `{emp}, your expense of {amt} was settled in payroll.` | `salarysaathi_approvals` | `expenses` | `NORMAL` |
| `ADVANCE_REQUESTED` | `advances` | Staff | Owner + Actor confirmation (`_actor`) | Owner, Staff | Created with `PENDING_OWNER` | Advance requested | `{emp} requested an advance of {amt}.` | `salarysaathi_approvals` | `advances` | `HIGH` |
| `ADVANCE_RECORDED` | `advances` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | Created with `ACTIVE` | Advance recorded | `{emp}, an advance of {amt} was recorded for you.` | `salarysaathi_approvals` | `advances` | `NORMAL` |
| `ADVANCE_APPROVED` | `advances` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | `PENDING_OWNER -> ACTIVE` | Advance approved | `{emp}, your advance of {amt} was approved.` | `salarysaathi_approvals` | `advances` | `NORMAL` |
| `ADVANCE_REJECTED` | `advances` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | `PENDING_OWNER -> REJECTED` | Advance rejected | `{emp}, your advance request of {amt} was rejected.{reason}` | `salarysaathi_approvals` | `advances` | `NORMAL` |
| `ADVANCE_REPAID` | `advance_transactions` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | Created `MANUAL_REPAYMENT` | Advance repayment recorded | `{emp}, your advance repayment of {amt} was recorded.` | `salarysaathi_approvals` | `advances` | `NORMAL` |
| `SALARY_GENERATED` | `payroll_records` | Owner | Staff | Staff | On create | Salary generated | `{emp}, your salary for {period} is {amt}.` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `SALARY_APPROVED` | `payroll_records` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | `PENDING -> APPROVED` | Salary approved | `{emp}, your salary for {period} ({amt}) was approved.` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `SALARY_READY_TO_PAY` | `payroll_records` | Manager | Owner | Owner | Manager approved (`approvedByUid !== ownerUid`, 1/day/period) | Salaries ready to pay | `A manager approved salaries for {period} at {company}.` | `salarysaathi_payroll` | `payroll` | `HIGH` |
| `SALARY_REOPENED` | `payroll_records` | Owner | Staff | Staff | `APPROVED -> PENDING` | Salary reopened | `{emp}, your salary for {period} was reopened for changes.` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `SALARY_APPROVAL_PENDING` | `payroll_periods` / `payroll_records` | Owner | Managers (excluding self on reopen) | Manager | New drafts or reopened | Salaries to approve | `Salaries for {period} are ready for your approval.` | `salarysaathi_payroll` | `payroll` | `HIGH` |
| `SALARY_PAID` | `payroll_records` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | `-> PAID` | Salary paid | `{emp}, your salary of {amt} for {period} was paid...` | `salarysaathi_payroll` | `payroll` | `HIGH` (non-mutable) |
| `SALARY_REVERSED` | `payroll_records` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | `-> REVERSED` | Salary reversed | `{emp}, your salary for {period} was reversed.{reason}` | `salarysaathi_payroll` | `payroll` | `HIGH` (non-mutable) |
| `SALARY_MODIFIED` | `payroll_records` | Owner | Staff | Staff | `PENDING` netPayable changed | Salary updated | `{emp}, your salary for {period} changed from {old} to {new}.` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `SALARY_CORRECTION` | `payroll_adjustments` | Owner | Staff + Actor confirmation (`_actor`) | Staff, Owner | Non-`CARRY_` created | Salary correction | `{emp}, a salary correction of {amt} was recorded...` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `SALARY_SLIP_SHARED` | `whatsapp_logs` | Owner/Manager | Staff + Actor confirmation (`_actor`) | Staff, Owner/Manager | Shared (`QUEUED`/`SENT`/`DELIVERED`, not PDF preview) | Salary slip shared | `{emp}, your salary slip for {period} was shared with you.` | `salarysaathi_payroll` | `payroll` | `NORMAL` |
| `PLAN_UPGRADED` | `payment_transactions` | Owner | Owner (`allowActor: true`) | Owner | `SUCCESS` + `PLAN_UPGRADE` | Plan upgraded | `Payment of {amt} received...` | `salarysaathi_security` | `home` | `NORMAL` |
| `PAYMENT_FAILED` | `payment_transactions` | Owner | Owner (`allowActor: true`) | Owner | `FAILED` (non-canceled) | Payment failed | `Payment of {amt} failed.{reason}` | `salarysaathi_security` | `payroll` or `home` | `HIGH` (non-mutable) |
| `PAYMENT_UNMATCHED` | `payment_transactions` | Owner | Owner (`allowActor: true`) | Owner | `PENDING_VERIFICATION` | Check a payment | `Payment of {amt} could not be confirmed...` | `salarysaathi_security` | `payroll` or `home` | `HIGH` (non-mutable) |
| `LEDGER_CONTACT_CREATED` | `ledger_relationships/audit_events` | Ledger Owner | Ledger Owner | Ledger Owner | `CONTACT_CREATED` | Ledger contact added | `Added {contactName} to your ledger.` | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `LEDGER_ENTRY_RECORDED` | `ledger_relationships/audit_events` | Ledger Owner | Linked Contact (if connected) + Ledger Owner | Linked Contact, Ledger Owner | `ENTRY_GIVEN` / `ENTRY_RECEIVED` | New ledger transaction / Ledger entry saved | `{ownerName}: {summary}` / `{summary}` | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `LEDGER_ENTRY_REVERSED` | `ledger_relationships/audit_events` | Ledger Owner | Linked Contact (if connected) + Ledger Owner | Linked Contact, Ledger Owner | `ENTRY_REVERSED` | Ledger entry reversed / Entry reversed | `{ownerName}: {summary}` / `{summary}` | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `LEDGER_INVITE_SENT` | `ledger_relationships/audit_events` | Ledger Owner | Verified Email Invitee | Email Invitee | `SHARE_EMAIL_INVITED` (verified email) | Shared ledger invite | `{ownerName} invited you to view a shared ledger...` | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `LEDGER_SHARE_ACCEPTED` | `ledger_relationships/audit_events` | Invitee | Ledger Owner + Invitee confirmation | Ledger Owner, Invitee | `SHARE_ACCEPTED` | Ledger invite accepted / Shared ledger connected | Acceptance / connection confirmation | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `LEDGER_SHARE_DECLINED` | `ledger_relationships/audit_events` | Invitee | Ledger Owner | Ledger Owner | `SHARE_DECLINED` | Ledger invite declined | `{actorName} declined the shared ledger invite...` | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `LEDGER_SHARE_REVOKED` | `ledger_relationships/audit_events` | Ledger Owner | Linked Contact | Linked Contact | `SHARE_REVOKED` | Shared ledger access removed | `{ownerName} removed your access to the shared ledger.` | `salarysaathi_ledger` | `ledger` | `HIGH` (non-mutable) |
| `LEDGER_SHARE_DISCONNECTED` | `ledger_relationships/audit_events` | Linked Contact | Ledger Owner | Ledger Owner | `SHARE_DISCONNECTED` | Contact disconnected | `{actorName} disconnected from {contactName}'s shared ledger.` | `salarysaathi_ledger` | `ledger` | `NORMAL` |
| `ATTENDANCE_REMINDER` | Scheduled job | System | Owner/Manager/Staff | Varies | Scheduled | Attendance reminder | Scheduled reminder | `salarysaathi_reminders` | `attendance` | `NORMAL` |
| `PAYROLL_REMINDER` | Scheduled job | System | Owner/Manager | Owner/Manager | Scheduled | Payroll reminder | Scheduled reminder | `salarysaathi_reminders` | `payroll` | `NORMAL` |
| `APPROVALS_PENDING` | Scheduled job | System | Owner/Manager | Owner/Manager | Scheduled | Pending approvals | Scheduled reminder | `salarysaathi_reminders` | `home` | `NORMAL` |

---

## 5. Android Lifecycle & Platform Restrictions

- **Foreground:** FCM delivers to `FirebaseMessagingService.onMessageReceived`; the app posts a notification using the matching `channelId` and `tag`.
- **Background:** Because every FCM payload includes a `notification` object with `android.notification.channelId` and `tag`, Android system tray displays it automatically even while the app process is backgrounded.
- **Closed / Swiped Away:** System tray displays the notification automatically via Google Play Services.
- **Normal Process Termination vs. Force-Stop:** After normal OS process termination, FCM wakes the device and delivers messages normally. After an explicit user **Force-Stop** in Android Settings, Android blocks delivery until the user manually re-opens the app.
- **Device Restart:** FCM registration tokens persist across reboots; pending messages within TTL are delivered once connectivity resumes.
- **Multi-Device:** `pushDelivery.js` iterates over all non-`REVOKED` device docs under `users/{uid}/devices`, deduplicating identical tokens and tracking `sentTokens` so retries never double-send to a device that already succeeded.
- **Android 13+ `POST_NOTIFICATIONS`:** Runtime permission must be granted on API 33+ for system notifications to appear; server-side FCM acceptance (`status: 'SENT'`) only confirms FCM accepted the payload, not that the user allowed display.
- **Actor Confirmation Deduplication:** When `deliverInApp` processes an event with `actorConfirmation`, it tracks `notifiedActor` across the main recipient loop and only writes the `${dedupeKey}_actor` confirmation when the actor was **not** already notified in the main set.
