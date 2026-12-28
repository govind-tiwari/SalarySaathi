# Why the Payroll screen shows "Access denied"

## 1. Why you see Access denied

**Short answer:** You are the owner, and the owner has full rights to every payroll button you saw. The problem is not your role. The most likely cause is that **the Firestore rules on the live server are older than the app**. The current app sends some new fields to the server. The old rules do not know these fields, so the server refuses the save.

**Evidence (checked in the code)**
- The message says "Unable to **complete this action**". That text is the default label in `launchWork` (SalarySaathiViewModel.kt:1470).
- Only two buttons on the Payroll screen use this default label:
  - **Recalculate**: `generatePayroll` calls `launchWork(appPlural(...)) {` with no label (SalarySaathiViewModel.kt:1090).
  - **Approve 1** (the header button): `approveAllDraftPayroll` also has no label (SalarySaathiViewModel.kt:1152).
- Every other button has its own label, so its message would read differently:
  - Payslip and Send again: "log payslip dispatch" (:1448).
  - Per-row approve: "approve salary" (:1159).
  - Salary slip for one person: "generate salary slip" (:1139).
- So the failed action was **Recalculate or Approve 1**. It was **not** Payslip or Send again on Jai Ho's paid row.
- Both of these actions send fields that the rules accept only since commit `fbc0e8a` (2026-12-14 00:01). That commit added `managerUids`, `generationMode`, `customInputs`, `systemValues` and `approvedByUid` to the list of keys that may change on a PENDING salary record (firestore.rules:592). I checked this with `git show fbc0e8a`.
  - Recalculate writes `managerUids`, `generationMode`, `customInputs` and `systemValues` (Repository:2122-2124, via `toDraftUpdateMap`).
  - Approve writes `approvedByUid` (Repository:2378-2385).
- The rules file last changed in `c206e43` (2026-12-14 00:13). The repo has no rules deploy script or CI step. If nobody ran `firebase deploy --only firestore:rules` after that, the server still has the old rules.

**Does the OWNER role lack permission?** No. Under the rules in the repo, the owner can do every visible Payroll action:
- Recalculate: rules:558-559, 571-592.
- Approve: rules:590-592.
- Payslip and Send again on a PAID record: rules:600-604, 654, 663-673.

**Does a paid-record lock cause it?** No. The PAID lock (rules:600-604) lets the owner change only `payslipGenerated`, `whatsappStatus` and `updatedAt`. The Payslip and Send again write changes exactly these three keys (Repository:2964-2971). Recalculate skips the paid record for Jai Ho (Repository:2123).

**Other possible causes, most likely first**
1. Stale server rules + **Recalculate** (main cause, explained above).
2. Stale server rules + **Approve 1**. The server rejects `approvedByUid`.
3. Bad data stored on yshhsh's PENDING record or on its employee record. For example, an empty `employeeCode` fails rules:161. Every update checks the whole record (rules:581). This is unlikely, because the record was created under the same check (rules:577).
4. The month's period record has status REVERSED. Then period updates are blocked (rules:559). Nothing in the screenshot suggests this.
5. The phone clock is ahead of server time. `updatedAt` must be no later than the server time (rules:587). This is rare.
6. Payslip or Send again on the paid row. The evidence does not support this: the label does not match, and the rules allow it.

The warning "no attendance for yshhsh" does **not** cause the denial. The app limits pay days and amounts to valid ranges (PayrollEngine.kt:73-95, 178-186). This warning shows in the UI only (PayrollScreen.kt:149-152).

## 2. Recommended fix (not applied)

1. **Deploy the current rules. No code change is needed.**
   - Run `firebase deploy --only firestore:rules` (firebase.json:2-8 points to the database).
   - Then tap Recalculate and Approve 1 again. Both should work.
2. **Optional, small app change:** give the two actions their own labels, so the next error names the action.
   - SalarySaathiViewModel.kt:1090: add `"recalculate payroll"` as the second argument.
   - SalarySaathiViewModel.kt:1152: add `"approve salaries"`.
3. **Optional:** reword `validation_error_access_denied` (strings_validation.xml:103). The current text tells an owner to "check your role" and "the values you entered". In this case both hints are wrong. Also, `canRetry = false` (AppErrorHandler.kt:66) discourages a retry that would work after the deploy.

## 3. Roles in this app

| Role | How a user gets it | What the app checks | What the server rules check |
|---|---|---|---|
| **Owner** | Registers the company. | The company's `userId` is your id, or it is blank (VM:424-426). | The company path `users/{yourId}/companies/...` (rules:15-17). There is no role field. |
| **Manager** | Asks to join with the company code. The owner approves the request and picks "Manager" (JoinRequestApprovalDialog:120-140, Repository:752-801). | Your membership role is MANAGER, **or** your id is in `company.managerUids` (VM:428-430). | `members/{yourId}` has `role == MANAGER` and `status == ACTIVE` (rules:37-42). |
| **Staff** | Same join flow. The owner picks "Staff". | Any signed-in user who is not owner or manager (VM:432). | `members/{yourId}` exists and is ACTIVE (rules:31-35). Records are matched by `staffUid`. |
| Applicant | Any signed-in user who sends a join request. | — | Can create, read and delete only their own request (rules:312-344). |
| Admin | **Does not exist.** "ADMIN" is only an allowed employee label and gives no rights (rules:72). | — | — |

## 4. Who can do what

✅ = allowed, ❌ = not allowed, ⚠️ = allowed with a condition.

| Area | Action | Owner | Manager | Staff |
|---|---|---|---|---|
| Attendance | Mark attendance for staff, bulk mark, date range | ✅ | ❌ | ❌ |
| Attendance | Delete attendance | ✅ | ❌ | ❌ |
| Attendance | See attendance | ✅ all | ⚠️ team only (`managerUids`) | ⚠️ own only |
| Staff check-in/approval | Apply own check-in (selfie, location) | ❌ no screen | ✅ | ✅ |
| Staff check-in/approval | Re-apply after rejection | — | ✅ own | ✅ own |
| Staff check-in/approval | Approve or reject a check-in | ✅ any | ⚠️ team only, not own, PENDING only, within 24 h (rules:416-424). The app also needs the same calendar date (Repository:1310). | ❌ |
| Advances | Give an advance, record a repayment | ✅ | ❌ | ❌ |
| Advances | Request an advance | ❌ | ✅ own | ✅ own |
| Advances | Approve or reject an advance request | ✅ | ❌ | ❌ |
| Advances | See advances | ✅ all | ⚠️ own only | ⚠️ own only |
| Expenses | Submit an expense | ✅ for anyone | ⚠️ own, not category OTHER | ⚠️ own, not category OTHER |
| Expenses | First review (forward to owner or reject) | — | ⚠️ team, not own, PENDING_MANAGER only | ❌ |
| Expenses | Final approve or reject, reimburse | ✅ | ❌ | ❌ |
| Payroll | Recalculate, edit draft, salary slip for one person | ✅ | ❌ | ❌ |
| Payroll | Approve a draft salary | ✅ rules allow any. ⚠️ The app hides it for staff who have a manager. | ⚠️ assigned staff only, not own salary | ❌ |
| Payroll | Mark paid, Razorpay payout, reopen, correction | ✅ | ❌ | ❌ |
| Payroll | Change a PAID salary | ⚠️ only payslip/WhatsApp status. Corrections go through adjustments (rules:600-604). | ❌ | ❌ |
| Payroll | See salary records | ✅ all | ⚠️ team only | ⚠️ own only |
| Payslips | Open PDF, Send again (WhatsApp) | ✅ | ❌ | ⚠️ view own PDF only, no write (StaffPortalScreens:1250) |
| Staff management | Add, edit, archive, delete staff | ✅ | ❌ | ❌ |
| Join requests | Send or cancel a join request | ✅ | ✅ | ✅ |
| Join requests | Approve or reject, pick Manager/Staff | ✅ | ❌ | ❌ |
| Managers | Promote, demote or remove a member (without deleting the employee) | ⚠️ rules allow it, but the app has no screen | ❌ | ❌ |
| Company/branding | Edit company, branding, branches, invite code | ✅ | ❌ | ❌ |
| Billing | Upgrade plan, payment records | ✅ | ❌ | ❌ |
| Notifications | Read your own, mark as read | ✅ | ✅ | ✅ |
| Notifications | Create notifications | ❌ server only (rules:258) | ❌ | ❌ |
| Audit logs | Read | ✅ | ❌ | ❌ |
| Audit logs | Write (automatic, with an action) | ✅ | ⚠️ active member; not bulk range | ⚠️ active member; not bulk range |
| Audit logs | Edit or delete | ❌ | ❌ | ❌ |

## 5. UI vs rules mismatches

1. **The live rules are older than the app (your case).** All Recalculate and Approve actions fail with Access denied until you deploy the rules. This affects every owner.
2. **Two sources decide "Manager".** The app also treats you as a manager when your id is in `company.managerUids` (VM:429). The rules check only the `members` record (rules:37-42). If the two do not match (old or missing members record, manual console edit), the manager sees the Approvals tab, but approving attendance, expenses or salaries shows Access denied.
3. **Manager check-in approval window.** The app and the rules allow 24 hours. The save code requires the same calendar date (Repository:1310). The approve button shows, then the save fails. This error is a local one, not Access denied.
4. **Owner cannot approve some drafts (rules allow).** The app shows "awaiting manager" for staff who have a manager (VM:193, PayrollScreen:754-758). The rules let the owner approve them (rules:590-592). This shows no error. The button is hidden.
5. **Security risk: removed managers keep read access.** Removing a manager clears only the company lists (Repository:967-975). The manager's id stays on employee, attendance, expense and salary records. The read rules check only that list (rules:356-359, 381-388, 500-503, 565-569). Outside the app, a removed manager can still read team pay and attendance.
6. **No screen for role changes.** The rules let the owner promote, demote or remove members (rules:300-308, 235-245). The app has no screen for this.

## 6. Could not verify from code

- **Which rules are live on the server.** The repo cannot show this. The "stale rules" cause is a strong inference from the error label and the git history. Compare the rules in Firebase Console > Firestore > Rules with `firestore.rules`.
- **The stored data** for yshhsh's salary record and employee record (for example, an empty `employeeCode`).
- **Logcat** for the exact failed document path. I did not run the rules emulator.
- **Whether you tapped Recalculate or Approve 1.** Both give the same message text.

Not checked: the live server rules, the stored Firestore data and Logcat. Main risk: until you deploy the rules, every owner gets Access denied on Recalculate and Approve.

---

# Appendix A: Full Firestore rules matrix

# Firestore rules: role-permission matrix (firestore.rules, 697 lines, all read)

## 1. Roles and how the rules decide them

| Role | How the rules decide it | Lines |
|---|---|---|
| **Owner** | `isOwner(userId)` means `request.auth.uid == {userId}` in the path `/users/{userId}/companies/...`. There is no role field. Ownership is the path segment only. | 15-17 |
| **Manager** | `isCompanyManager(ownerUid, companyId)`: the doc `users/{owner}/companies/{cid}/members/{auth.uid}` exists, its `status=='ACTIVE'` and its `role=='MANAGER'`. Some collections also use a per-document check, `auth.uid in resource.data.managerUids` (employees, attendance, expenses, payroll_records). | 37-42; 357, 382, 501, 566 |
| **Staff (active member)** | `isCompanyMemberDoc`: the members doc exists and `status=='ACTIVE'`. The role is not checked, so a manager also passes. Per-document checks use `resource.data.staffUid == auth.uid`. | 31-35 |
| **Join-request applicant** | Any signed-in user where `auth.uid == {requesterUid}` (join_requests), or `isOwner(memberUid)` (memberships). | 312-344, 217-248 |
| **Company-list member** | `auth.uid in existing().memberUids` on the company doc. Used only for company `get`. | 279 |
| **Admin / superuser** | **None.** No rule refers to custom claims or an admin role. `'ADMIN'` appears only as an allowed value of `employees.role` (72) and gives no rights. | — |
| **Unauthenticated** | Denied everywhere. Every allow needs `isSignedIn()` or `isOwner()`, both of which need `request.auth != null` (12). | — |
| **Server (Admin SDK)** | Bypasses the rules. The notifications `create`/`delete` are `false` because the server writes them (250-258). | 258 |

Default: `match /{document=**}` denies everything (6-8).

## 2. Helper functions

| Helper | Purpose | Lines |
|---|---|---|
| `isSignedIn()` | `request.auth != null` | 11-13 |
| `isOwner(id)` | signed in and `auth.uid == id` | 15-17 |
| `isValidId(id)` | string of 1-128 chars, `[A-Za-z0-9_-]` | 19-21 |
| `incoming()` / `existing()` | `request.resource.data` / `resource.data` | 23-29 |
| `isCompanyMemberDoc` | members doc exists and is ACTIVE (2 reads) | 31-35 |
| `isCompanyManager` | members doc ACTIVE and role MANAGER (3 reads) | 37-42 |
| `isValidCompany` | company schema; `userId` must equal the path value | 45-63 |
| `isValidEmployee` | employee schema | 65-81 |
| `isValidAttendance` | attendance schema | 83-101 |
| `isValidAdvance` | advance schema; `recoveredAmount<=amount`, `remainingBalance<=amount` | 103-120 |
| `isValidExpense` | expense schema | 122-138 |
| `isValidPayrollPeriod` | period schema; all totals `>=0` | 140-154 |
| `isValidPayrollRecord` | record schema, checked on the **whole incoming doc** (details below) | 156-191 |

Required fields and limits in `isValidPayrollRecord` (156-191):
- Required: `userId`, `companyId`, `periodKey` (7 chars), `employeeId`, `employeeName`, `employeeCode` (1-40 chars), `employmentType` DAILY/MONTHLY.
- `payableDays` must be 0-31.
- These must all be `>=0`: base, overtime, bonus, incentive, otherAdditions, gross, reimbursements, advanceRecovery, loanRecovery, epf, otherDeductions, **netPayable**, **carryForwardBalance**.
- `previousPeriodAdjustment` is a number and may be negative.
- `paymentStatus` must be one of PENDING, APPROVED, PAID, REVERSED.
- **`payslipGenerated` must be a bool** (189).
- **`whatsappStatus` must be one of NOT_SENT, QUEUED, SENT, DELIVERED, FAILED** (190).
- Optional fields: `expenseDeductions>=0`, `expenseIds<=200`, `adjustmentIds<=50`, `advanceAllocations` (map, <=50), `managerUids<=50`, `generationMode` AUTO/CUSTOM, `customInputs`/`systemValues` (maps, <=9 keys), `approvedByUid<=128`.

Rules that apply to almost every write:
- `createdAt`/`updatedAt` must be a `timestamp` and `<= request.time`. A client timestamp ahead of server time is rejected.
- `createdAt` is immutable on update.
- `userId` and `companyId` are immutable on update.

---

## 3. Per-collection tables

### `/company_directory/{joinCode}` (194-214)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | No | No | No | No | `false` (195) |
| get | Yes | Yes | Yes | Any signed-in user | valid id (196) |
| create | Yes (as `ownerUid`) | — | — | Any signed-in user can create one with `ownerUid==self` | `joinCode` field == doc id; companyId <=128; companyName <=120; businessType <=80; timestamps (197-205) |
| update | Yes, if `existing.ownerUid==auth.uid` | No | No | No | `ownerUid`, `joinCode`, `companyId` immutable; `updatedAt` is a timestamp (206-212). Key set is not restricted. |
| delete | Yes, if `ownerUid==auth.uid` | No | No | No | (213) |

### `/users/{memberUid}/memberships/{companyId}` (217-248)
| Operation | Owner (company owner) | Manager | Staff (memberUid self) | Others | Conditions |
|---|---|---|---|---|---|
| list | No | No | Yes (self) | No | (218) |
| get | Yes, if `resource.ownerUid==auth.uid` | No | Yes (self) | No | (219-220) |
| create | No | No | Yes (self) | No | `userId==memberUid`, `companyId==id`, `role=='STAFF'`, `status=='PENDING'`, timestamps, company doc must exist (222-233) |
| update | Yes (`existing.ownerUid==auth.uid`) | No | No | No | ownerUid/userId/companyId/createdAt immutable; `role` MANAGER/STAFF; `status` must be one of APPROVED/REJECTED/REMOVED; changed keys only `role,status,employeeId,companyName,updatedAt` (235-245) |
| delete | No | No | Yes (self), only if `status != 'APPROVED'` | No | (247) |

### `/users/{uid}/notifications/{id}` (251-259)
| Operation | Self | Others | Conditions |
|---|---|---|---|
| list/get | Yes | No | (252-253) |
| update | Yes | No | `read==true`, `readAt` timestamp <= now, changed keys only `read,readAt` (254-257) |
| create/delete | No | No | `false`; only the server writes (258) |

### `/users/{uid}/devices/{deviceId}` (262-273)
| Operation | Self | Others | Conditions |
|---|---|---|---|
| list/get/delete | Yes | No | (263-264, 272) |
| create/update | Yes | No | keys only `token,platform,appVersion,updatedAt`; token 1-4096 chars; `platform=='android'`; appVersion <=40; updatedAt timestamp (265-271) |

### `/users/{userId}/companies/{companyId}` (276-294)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | Yes | No | No | No | (277) |
| get | Yes | Yes, if in `memberUids` | Yes, if in `memberUids` | No | uses the doc array, not the members doc (278-279) |
| create | Yes | No | No | No | `isValidCompany`; timestamps (281-285) |
| update | Yes | No | No | No | `isValidCompany` on the whole doc; `userId` and `createdAt` immutable; key set not restricted (287-292) |
| delete | Yes | No | No | No | (294) |

### `.../members/{memberUid}` (297-309): the authoritative RBAC table
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | Yes | No | No | No | (298) |
| get | Yes | Own doc only | Own doc only | No | (299) |
| create/update | Yes | No | No | No | `userId==owner`, `companyId`, `memberUid` match the path; `role` MANAGER/STAFF; `status` ACTIVE/REMOVED; updatedAt timestamp (300-307) |
| delete | Yes | No | No | No | (308) |

### `.../join_requests/{requesterUid}` (312-344)
| Operation | Owner | Manager | Staff | Applicant (self) | Conditions |
|---|---|---|---|---|---|
| list | Yes | No | No | No | (313) |
| get | Yes | No | No | Yes | (314) |
| create | No (unless the owner is the requester) | — | — | Yes | `assignedRole=='STAFF'`, `status=='PENDING'`, name 1-120, email <=150, phone 5-24, timestamps, company must exist (316-330) |
| update | Yes | No | No | No | userId/companyId/requesterUid/createdAt immutable; role MANAGER/STAFF; status APPROVED/REJECTED; changed keys only `assignedRole,status,employeeId,updatedAt` (332-341) |
| delete | Yes | No | No | Yes | (343) |

### `.../branches/{branchId}` (347-352)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | Yes | No | No | No | (348) |
| get | Yes | Yes (ACTIVE member) | Yes (ACTIVE member) | No | (349) |
| create/update | Yes | No | No | No | userId/companyId match; name <=120 (350) |
| delete | Yes | No | No | No | (351) |

### `.../employees/{employeeId}` (355-377)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | Yes | Yes, if in `managerUids` | Yes, if `staffUid==self` | No | the query must filter so that every result matches (356-357) |
| get | Yes | Yes, if in `managerUids` | Yes, if own | No | (358-359) |
| create | Yes | No | No | No | `isValidEmployee`; timestamps (361-366) |
| update | Yes | No | No | No | `isValidEmployee` on the whole doc; userId/companyId/createdAt immutable; `outstandingAdvance>=0` (80) (368-374) |
| delete | Yes | No | No | No | (376) |

### `.../attendance/{attendanceId}` (380-439)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | Yes | Yes, if in `managerUids` | Yes, if own `staffUid` | No | (381-382) |
| get | Yes | Yes, if in `managerUids`; any ACTIVE member when the doc does not exist | Yes, if own; ACTIVE member when the doc does not exist | No | (383-388) |
| create | Yes (any approvalStatus) | Yes, as self-submit only | Yes: `staffUid==self`, `submittedByUid==self`, `approvalStatus=='PENDING_APPROVAL'`, ACTIVE member | No | `isValidAttendance`; timestamps (390-403) |
| update (owner) | Yes | — | — | — | Common immutables: userId, companyId, employeeId, date, monthKey, createdAt. updatedAt is a timestamp (405-415) |
| update (manager approve) | — | Yes | — | — | Not own record (`staffUid` and `submittedByUid` != self). `existing` must be PENDING_APPROVAL and the new value APPROVED/REJECTED. `approvedByUid==self`. **Within 24h of `createdAt`**. Changed keys only `status,approvalStatus,approvedByUid,approvedByName,rejectionReason,editedBy,updatedAt`. `isCompanyManager` (416-425) |
| update (staff resubmit) | — | Yes (own) | Yes (own) | — | `existing` must be REJECTED and the new value PENDING_APPROVAL. staffUid/submittedByUid unchanged. Changed keys limited to the list at 433. ACTIVE member (426-435) |
| delete | Yes | No | No | No | (438) |

### `.../advances/{advanceId}` (442-481)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | Own only (`staffUid`) | Own only | No | managers get no extra access (443-444) |
| create | Yes | As staff | Yes: `staffUid==self`, status PENDING_OWNER, `recoveredAmount==0`, `remainingBalance==amount`, `requestedAmount==amount`, ACTIVE member | No | `isValidAdvance`; timestamps (446-461) |
| update | Yes | No | No | No | `isValidAdvance`; userId/companyId/employeeId/createdAt immutable. Either `amount` and `requestedAmount` stay unchanged, or the transition PENDING_OWNER to ACTIVE grants `amount <= requestedAmount`. No status-transition lock beyond that. Key set not restricted (463-478) |
| delete | Yes | No | No | No | (480) |

### `.../advance_transactions/{txId}` (484-496)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | Own | Own (`staffUid`) | No | (485-486) |
| create | Yes | No | No | No | type must be one of DISBURSEMENT/PAYROLL_RECOVERY/MANUAL_REPAYMENT/CARRY_FORWARD; amount 0-1e8, not 0; `balanceAfter>=0`; date 8-20 chars; createdAt timestamp (487-493) |
| update | No | No | No | No | `false`, append-only (494) |
| delete | Yes | No | No | No | (495) |

### `.../expenses/{expenseId}` (499-552)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | Yes, if in `managerUids` | Own | No | (500-503) |
| create | Yes | As staff | Yes: `staffUid==self`, status PENDING_MANAGER, ACTIVE member | No | `isValidExpense`; **`category != 'OTHER'`**; timestamps (505-518) |
| update (owner) | Yes | — | — | — | Allowed changes: (a) PENDING_MANAGER/PENDING_OWNER to APPROVED/REJECTED, keys `status,ownerApprovedBy,rejectionReason,updatedAt`; (b) APPROVED to REIMBURSED with valid `reimbursedPayrollId`, keys `status,reimbursedPayrollId,updatedAt`; (c) same status, keys `managerUids,updatedAt` only (528-541) |
| update (manager) | — | Yes | — | — | `existing` must be PENDING_MANAGER, not own expense, new status PENDING_OWNER/REJECTED, keys `status,managerApprovedBy,rejectionReason,updatedAt`, `isCompanyManager` (542-548) |
| Common | | | | | userId/companyId/employeeId/createdAt immutable; `isValidExpense` (520-526) |
| delete | Yes | No | No | No | (551) |

### `.../payroll_periods/{periodId}` (555-561)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | No | No | No | (556-557) |
| create | Yes | No | No | No | `isValidPayrollPeriod`; timestamps (558) |
| update | Yes | No | No | No | `isValidPayrollPeriod` on the whole doc (status DRAFT/APPROVED/PAID/REVERSED, totals >=0, `totalEmployees` int). userId/companyId/periodKey/createdAt immutable. **`existing.status != 'REVERSED'`**. No transition or key restriction otherwise (559) |
| delete | Yes, only if `status=='DRAFT'` | No | No | No | (560) |

### `.../payroll_records/{recordId}` (564-621): main candidate for the screenshot
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list | Yes | Yes, if in `managerUids` | Yes, if `staffUid==self` | No | (565-566) |
| get | Yes | Yes, if in `managerUids` (defaults to []) | Yes, if `staffUid` matches (defaults to '') | No | (567-569) |
| create | Yes | No | No | No | **`paymentStatus=='PENDING'` only**; `isValidPayrollRecord`; timestamps (571-577) |
| update, owner (579-605) | Yes | — | — | — | Common: `isValidPayrollRecord` on the whole incoming doc; userId/companyId/periodKey/employeeId/createdAt immutable; updatedAt timestamp <= now; **`existing.paymentStatus != 'REVERSED'`** (581-588). The allowed transitions follow this table. |
| delete | Yes, in any status, PAID included | No | No | No | (620) |

Owner payroll-record transitions (579-605):

| From | To | Only these keys may change | Line |
|---|---|---|---|
| PENDING | PENDING or APPROVED | the long list (payable/attendance counts, earnings, deductions, `expenseIds`, `adjustmentIds`, `previousPeriodAdjustment`, `adjustmentReason`, `netPayable`, `carryForwardBalance`, `paymentStatus`, `payslipGenerated`, `whatsappStatus`, `explanationSummary`, `managerUids`, `generationMode`, `customInputs`, `systemValues`, `approvedByUid`, `updatedAt`). **Not** `employeeName`, `employeeCode`, `employmentType`, `advanceAllocations`, `paymentMethod` or `paymentDate`. | 590-592 |
| APPROVED | APPROVED | `payslipGenerated`, `whatsappStatus`, `updatedAt` | 595 |
| APPROVED | PAID | `paymentStatus`, `paymentMethod`, `paymentDate`, `razorpayPaymentId`, `razorpayEnvironment`, `advanceAllocations`, `payslipGenerated`, `whatsappStatus`, `updatedAt` | 596 |
| APPROVED | PENDING | `paymentStatus`, `approvedByUid`, `updatedAt` | 597 |
| APPROVED | REVERSED | `paymentStatus`, `adjustmentReason`, `updatedAt` | 598 |
| **PAID** | **PAID only** | **`payslipGenerated`, `whatsappStatus`, `updatedAt`** | 600-604 |

- PAID is locked. Corrections go through `payroll_adjustments` (602).
- There is no PAID to REVERSED transition for the owner.
- PENDING cannot go directly to PAID.

Manager update (607-618):
- `isCompanyManager` must pass.
- The transition is PENDING to APPROVED only.
- `approvedByUid==self`.
- Only `paymentStatus`, `approvedByUid` and `updatedAt` may change.
- The record must not be the manager's own: neither the record's nor the live employee doc's `staffUid` may be the manager.
- The manager must be in the live employee doc's `managerUids`.

### `.../payroll_adjustments/{adjustmentId}` (624-648)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | Own | Own (`staffUid`) | No | (625-626) |
| create | Yes | No | No | No | userId/companyId match; valid employeeId and sourceRecordId; sourcePeriodKey 7 chars; amount not 0, ±1e7; reason 3-300 chars; `status=='PENDING'`; **`getAfter(source record).paymentStatus=='PAID'`**; timestamps (627-640) |
| update | Yes | No | No | No | PENDING to APPLIED only; valid `appliedPayrollId`; keys `status,appliedPayrollId,updatedAt` (641-646) |
| delete | No | No | No | No | `false` (647) |

### `.../whatsapp_logs/{logId}` (651-657)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | No | No | No | (652-653) |
| create | Yes | No | No | No | userId/companyId match; `createdAt` and `updatedAt` timestamps <= now (654) |
| update | Yes | No | No | No | userId/companyId immutable; updatedAt timestamp (655) |
| delete | Yes | No | No | No | (656) |

### `.../audit_logs/{logId}` (660-675)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | No | No | No | (661-662) |
| create | Yes | Yes (ACTIVE member) | Yes (ACTIVE member) | No | entityType <=40, entityId <=128, action <=80, summary <=500, **`actorEmail` is a string <=150** (a null value fails), createdAt timestamp. Members cannot write action `BULK_ATTENDANCE_RANGE` (663-673) |
| update/delete | No | No | No | No | `false` (674) |

### `.../payment_transactions/{txId}` (678-694)
| Operation | Owner | Manager | Staff | Others | Conditions |
|---|---|---|---|---|---|
| list/get | Yes | No | No | No | (679-680) |
| create | Yes | No | No | No | purpose PLAN_UPGRADE/SALARY_PAYOUT; environment TEST/LIVE; status SUCCESS/FAILED/PENDING_VERIFICATION; `amountInr>=0` (number); **`amountPaise` int >=0**; timestamps (681-692) |
| update/delete | No | No | No | No | immutable (693) |

---

## 4. Rules that can deny an OWNER on a PAID record ("Payslip" / "Send again")

The rules allow only these causes. Mapping each cause to the actual write path needs the repository code, which I did not check.

1. The write changes any key other than `payslipGenerated`, `whatsappStatus` and `updatedAt` (603). Examples: `explanationSummary`, `managerUids`, `approvedByUid`, `paymentDate`, `advanceAllocations`, `employeeName`, `netPayable`, or a full-doc `set` whose recomputed values differ.
2. `whatsappStatus` is not in NOT_SENT/QUEUED/SENT/DELIVERED/FAILED, or `payslipGenerated` is not a bool (189-190).
3. The whole incoming doc fails `isValidPayrollRecord`. For example, a legacy PAID doc has no `employeeCode`, `whatsappStatus` or `carryForwardBalance`, or has a negative value (156-191). A merge-update is validated against the merged doc, so old bad data also fails.
4. `updatedAt` is not a Firestore timestamp, or a client clock is ahead of server time (587).
5. `existing.paymentStatus == 'REVERSED'` (588).
6. Side writes in the same flow fail on their own rules:
   - `whatsapp_logs` create needs both `createdAt` and `updatedAt` (654).
   - `audit_logs` create needs a string `actorEmail` and `entityType` <=40 chars (667-672).
   - Any write that would move the PAID record to another status fails (600-604).
7. The company path `userId` is not the signed-in uid. The user is then not the "owner" by the rules (15-17), whatever the UI shows.

Not checked: the Kotlin write paths (repository, ViewModel, PayrollScreen, SalarySlipSheet, AppErrorHandler). This report covers the rules file only. Risk: causes 1, 3 and 6 are the most likely, but which one applies depends on the exact fields the repository writes.
