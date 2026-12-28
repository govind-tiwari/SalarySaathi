'use strict';

const crypto = require('node:crypto');

const MONTHS = ['January', 'February', 'March', 'April', 'May', 'June', 'July',
  'August', 'September', 'October', 'November', 'December'];

const inr = new Intl.NumberFormat('en-IN', {
  style: 'currency', currency: 'INR', minimumFractionDigits: 0, maximumFractionDigits: 2,
});

function money(n) {
  return inr.format(Number(n) || 0);
}

function signedMoney(n) {
  const v = Number(n) || 0;
  return (v < 0 ? '-' : '+') + money(Math.abs(v));
}

function periodLabel(periodKey) {
  const m = /^(\d{4})-(\d{2})$/.exec(periodKey || '');
  if (!m || +m[2] < 1 || +m[2] > 12) return periodKey || '';
  return `${MONTHS[+m[2] - 1]} ${m[1]}`;
}

const ATTENDANCE_LABELS = {
  PRESENT: 'Present', ABSENT: 'Absent', HALF_DAY: 'Half day', PAID_LEAVE: 'Paid leave',
  UNPAID_LEAVE: 'Unpaid leave', WEEKLY_OFF: 'Weekly off', HOLIDAY: 'Holiday',
};

// '2026-12-15' -> '15 Dec 2026'
function dateLabel(iso) {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(iso || '');
  if (!m || +m[2] < 1 || +m[2] > 12) return iso || '';
  return `${+m[3]} ${MONTHS[+m[2] - 1].slice(0, 3)} ${m[1]}`;
}

function reasonText(reason) {
  return typeof reason === 'string' && reason.trim() ? ` Reason: ${reason.trim()}` : '';
}

function sanitizeKey(raw) {
  const clean = String(raw).replace(/[^A-Za-z0-9_-]/g, '_');
  if (clean.length <= 140) return clean;
  const hash = crypto.createHash('sha1').update(clean.slice(99)).digest('hex'); // 40 chars
  return `${clean.slice(0, 99)}_${hash}`; // 99 + 1 + 40 = 140
}

function name(doc) {
  return (doc && (doc.employeeName || doc.name)) || 'Employee';
}

const PAY_FIELDS = ['employmentType', 'dailyWage', 'monthlySalary', 'overtimeHourlyRate', 'epfApplicable'];
const SLIP_SHARED_STATUSES = new Set(['QUEUED', 'SENT', 'DELIVERED']); // QUEUED = the app opened WhatsApp with the slip
const RAZORPAY_CANCELED = 0; // com.razorpay.Checkout.PAYMENT_CANCELED

const EVENT_CATEGORY = {
  EXPENSE_SUBMITTED: 'EXPENSE',
  EXPENSE_RECORDED: 'EXPENSE',
  EXPENSE_FORWARDED: 'EXPENSE',
  EXPENSE_APPROVED: 'EXPENSE',
  EXPENSE_REJECTED: 'EXPENSE',
  EXPENSE_REIMBURSED: 'EXPENSE',
  ADVANCE_REQUESTED: 'ADVANCE',
  ADVANCE_RECORDED: 'ADVANCE',
  ADVANCE_APPROVED: 'ADVANCE',
  ADVANCE_REJECTED: 'ADVANCE',
  ADVANCE_REPAID: 'ADVANCE',
  ATTENDANCE_SUBMITTED: 'ATTENDANCE',
  ATTENDANCE_APPROVED: 'ATTENDANCE',
  ATTENDANCE_REJECTED: 'ATTENDANCE',
  ATTENDANCE_MARKED: 'ATTENDANCE',
  ATTENDANCE_BULK_UPDATED: 'ATTENDANCE',
  ATTENDANCE_REMINDER: 'REMINDER',
  SALARY_GENERATED: 'PAYROLL',
  SALARY_PAID: 'PAYROLL',
  SALARY_APPROVED: 'PAYROLL',
  SALARY_READY_TO_PAY: 'PAYROLL',
  SALARY_REOPENED: 'PAYROLL',
  SALARY_APPROVAL_PENDING: 'PAYROLL',
  SALARY_REVERSED: 'PAYROLL',
  SALARY_MODIFIED: 'PAYROLL',
  SALARY_CORRECTION: 'PAYROLL',
  SALARY_SLIP_SHARED: 'PAYROLL',
  SALARY_TERMS_UPDATED: 'PAYROLL',
  PAYROLL_REMINDER: 'REMINDER',
  APPROVALS_PENDING: 'REMINDER',
  EMPLOYEE_ADDED: 'TEAM',
  EMPLOYMENT_STATUS_CHANGED: 'TEAM',
  PAYMENT_DETAILS_UPDATED: 'SECURITY',
  MEMBER_ROLE_CHANGED: 'TEAM',
  MEMBER_REMOVED: 'SECURITY',
  JOIN_REQUEST_SUBMITTED: 'TEAM',
  JOIN_REQUEST_APPROVED: 'TEAM',
  JOIN_REQUEST_REJECTED: 'TEAM',
  JOIN_REQUEST_CANCELLED: 'TEAM',
  COMPANY_REGISTERED: 'COMPANY',
  PLAN_UPGRADED: 'PAYMENT',
  PAYMENT_FAILED: 'PAYMENT',
  PAYMENT_UNMATCHED: 'PAYMENT',
  LEDGER_CONTACT_CREATED: 'LEDGER',
  LEDGER_ENTRY_RECORDED: 'LEDGER',
  LEDGER_ENTRY_REVERSED: 'LEDGER',
  LEDGER_INVITE_SENT: 'LEDGER',
  LEDGER_SHARE_ACCEPTED: 'LEDGER',
  LEDGER_SHARE_DECLINED: 'LEDGER',
  LEDGER_SHARE_REVOKED: 'LEDGER',
  LEDGER_SHARE_DISCONNECTED: 'LEDGER',
};

const CRITICAL_TYPES = new Set([
  'SALARY_PAID',
  'SALARY_REVERSED',
  'PAYMENT_FAILED',
  'PAYMENT_UNMATCHED',
  'PAYMENT_DETAILS_UPDATED',
  'MEMBER_REMOVED',
  'LEDGER_SHARE_REVOKED',
]);

function categoryForType(type) {
  return EVENT_CATEGORY[type] || 'GENERAL';
}

function priorityForType(type) {
  if (CRITICAL_TYPES.has(type)) return 'HIGH';
  if (/_(SUBMITTED|REQUESTED|FORWARDED|APPROVAL_PENDING|READY_TO_PAY)$/.test(type)) return 'HIGH';
  return 'NORMAL';
}

function safeLockScreenBody(type, body) {
  if (!body || !body.includes('₹')) return null;
  switch (type) {
    case 'EXPENSE_SUBMITTED': return 'A new expense was submitted for approval.';
    case 'EXPENSE_FORWARDED': return 'An expense was forwarded for your approval.';
    case 'EXPENSE_RECORDED': return 'An expense was recorded for you.';
    case 'EXPENSE_APPROVED': return 'Your expense was approved.';
    case 'EXPENSE_REJECTED': return 'Your expense was rejected. Open the app for details.';
    case 'EXPENSE_REIMBURSED': return 'Your expense was reimbursed in payroll.';
    case 'ADVANCE_REQUESTED': return 'A new advance request needs your approval.';
    case 'ADVANCE_RECORDED': return 'An advance was recorded for you.';
    case 'ADVANCE_APPROVED': return 'Your advance request was approved.';
    case 'ADVANCE_REJECTED': return 'Your advance request was rejected. Open the app for details.';
    case 'ADVANCE_REPAID': return 'Your advance repayment was recorded.';
    case 'SALARY_GENERATED': return 'Your salary details are now available.';
    case 'SALARY_PAID': return 'Your salary has been marked paid. Open the app for details.';
    case 'SALARY_APPROVED': return 'Your salary has been approved.';
    case 'SALARY_MODIFIED': return 'Your salary draft was updated.';
    case 'SALARY_CORRECTION': return 'A salary correction was recorded.';
    case 'PLAN_UPGRADED': return 'Your plan upgrade payment was received.';
    case 'PAYMENT_FAILED': return 'A payment failed. Open the app to check details.';
    case 'PAYMENT_UNMATCHED': return 'A payment needs verification before retrying.';
    case 'LEDGER_ENTRY_RECORDED': return 'A new transaction was recorded in your shared ledger.';
    case 'LEDGER_ENTRY_REVERSED': return 'A transaction was reversed in your shared ledger.';
    default: return null;
  }
}

/**
 * Pure: maps one Firestore write to zero or more notification events.
 */
function buildEvents({ kind, ownerUid, companyId, docId, before, after, eventId, eventTime }) {
  if (!after) return []; // deletes produce no events
  const created = !before;
  const events = [];
  const emp = name(after);

  const add = (type, recipients, title, body, route, extra = {}) => {
    let key = created ? `${type}_${docId}` : `${type}_${docId}_${eventId}`;
    // The requester can delete and re-create a join request at will, so allow one notice per request per day
    // (server time); a per-event key would let them flood the owner.
    // The request id is the requester's uid, the same in every company, so the company is part of the key.
    if (created && kind === 'join_requests') key += `_${companyId}_${String(eventTime || eventId).slice(0, 10)}`;
    // The same month key exists in every company, so the company must be part of the key.
    if (kind === 'payroll_periods') key += `_${companyId}`;
    if (extra.key) key = `${type}_${extra.key}`;
    const lockScreenBody = extra.lockScreenBody !== undefined ? extra.lockScreenBody : safeLockScreenBody(type, body);
    // staffUid / staffEmployeeId / requesterUid / allowActor / scopedManagerUids are routing hints for deliverInApp; they are not stored.
    events.push({
      type,
      category: extra.category || categoryForType(type),
      priority: extra.priority || priorityForType(type),
      recipients,
      title,
      body,
      ...(lockScreenBody ? { lockScreenBody } : {}),
      route,
      entityId: docId,
      staffUid: after.staffUid || null,
      ...extra,
      dedupeKey: sanitizeKey(key),
    });
  };

  switch (kind) {
    case 'expenses': {
      const s0 = before && before.status;
      const s1 = after.status;
      const amt = money(after.amount);
      if (created) {
        if (s1 === 'PENDING_MANAGER') {
          const scoped = Array.isArray(after.managerUids) && after.managerUids.length > 0 ? after.managerUids : null;
          add('EXPENSE_SUBMITTED', ['OWNER', 'MANAGERS'], 'Expense submitted',
            `${emp} submitted an expense of ${amt}.`, 'expenses', {
              ...(scoped ? { scopedManagerUids: scoped } : {}),
              actorConfirmation: {
                title: 'Expense submitted',
                body: `Your expense of ${amt} was submitted for approval.`,
              },
            });
        } else if (s1 === 'APPROVED') {
          add('EXPENSE_RECORDED', ['STAFF'], 'Expense recorded',
            `${emp}, an expense of ${amt} was recorded for you.`, 'expenses', {
              actorConfirmation: {
                title: 'Expense recorded',
                body: `Expense of ${amt} recorded for ${emp}.`,
              },
            });
        }
        break;
      }
      if (s0 === s1) break;
      if (s0 === 'PENDING_MANAGER' && s1 === 'PENDING_OWNER') {
        add('EXPENSE_FORWARDED', ['OWNER'], 'Expense forwarded',
          `${emp}'s expense of ${amt} was forwarded for your approval.`, 'expenses', {
            actorConfirmation: {
              title: 'Expense forwarded',
              body: `Forwarded ${emp}'s expense of ${amt} to the owner.`,
            },
          });
      } else if (s1 === 'APPROVED' && /^(PENDING_|REJECTED$)/.test(s0 || '')) {
        add('EXPENSE_APPROVED', ['STAFF'], 'Expense approved',
          `${emp}, your expense of ${amt} was approved.`, 'expenses', {
            actorConfirmation: {
              title: 'Expense approved',
              body: `Approved ${emp}'s expense of ${amt}.`,
            },
          });
      } else if (s0 === 'APPROVED' && s1 === 'REIMBURSED') {
        add('EXPENSE_REIMBURSED', ['STAFF'], 'Expense reimbursed',
          `${emp}, your expense of ${amt} was settled in payroll.`, 'expenses');
      } else if (s1 === 'REJECTED') {
        const reason = after.rejectionReason ? ` Reason: ${after.rejectionReason}` : '';
        add('EXPENSE_REJECTED', ['STAFF'], 'Expense rejected',
          `${emp}, your expense of ${amt} was rejected.${reason}`, 'expenses', {
            actorConfirmation: {
              title: 'Expense rejected',
              body: `Rejected ${emp}'s expense of ${amt}.`,
            },
          });
      }
      break;
    }
    case 'advances': {
      const s0 = before && before.status;
      const s1 = after.status;
      if (created) {
        if (s1 === 'PENDING_OWNER') {
          add('ADVANCE_REQUESTED', ['OWNER'], 'Advance requested',
            `${emp} requested an advance of ${money(after.requestedAmount ?? after.amount)}.`, 'advances', {
              actorConfirmation: {
                title: 'Advance requested',
                body: `Your advance request of ${money(after.requestedAmount ?? after.amount)} was submitted.`,
              },
            });
        } else if (s1 === 'ACTIVE') {
          add('ADVANCE_RECORDED', ['STAFF'], 'Advance recorded',
            `${emp}, an advance of ${money(after.amount)} was recorded for you.`, 'advances', {
              actorConfirmation: {
                title: 'Advance recorded',
                body: `Advance of ${money(after.amount)} recorded for ${emp}.`,
              },
            });
        }
        break;
      }
      if (s0 !== 'PENDING_OWNER' || s0 === s1) break;
      if (s1 === 'ACTIVE') {
        const req = Number(after.requestedAmount);
        const lower = Number.isFinite(req) && Number(after.amount) < req
          ? ` (requested ${money(req)})` : '';
        add('ADVANCE_APPROVED', ['STAFF'], 'Advance approved',
          `${emp}, your advance of ${money(after.amount)} was approved${lower}.`, 'advances', {
            actorConfirmation: {
              title: 'Advance approved',
              body: `Approved ${emp}'s advance of ${money(after.amount)}.`,
            },
          });
      } else if (s1 === 'REJECTED') {
        add('ADVANCE_REJECTED', ['STAFF'], 'Advance rejected',
          `${emp}, your advance request of ${money(after.requestedAmount ?? after.amount)} was rejected.${reasonText(after.rejectionReason)}`,
          'advances', {
            actorConfirmation: {
              title: 'Advance rejected',
              body: `Rejected ${emp}'s advance request.`,
            },
          });
      }
      break;
    }
    case 'attendance': {
      const s0 = before && before.approvalStatus;
      const s1 = after.approvalStatus;
      const date = dateLabel(after.date);
      const overtimeChanged = !created && before.overtimeHours !== undefined
        && before.overtimeHours !== (Number(after.overtimeHours) || 0);
      if (s1 === 'PENDING_APPROVAL' && (created || s0 === 'REJECTED')) {
        const scoped = Array.isArray(after.managerUids) && after.managerUids.length > 0 ? after.managerUids : null;
        add('ATTENDANCE_SUBMITTED', ['OWNER', 'MANAGERS'], 'Attendance submitted',
          `${emp} submitted attendance for ${date}.`, 'attendance', {
            ...(scoped ? { scopedManagerUids: scoped } : {}),
            actorConfirmation: {
              title: 'Attendance submitted',
              body: `Your attendance for ${date} was submitted for approval.`,
            },
          });
      } else if (!created && s0 === 'PENDING_APPROVAL' && s1 === 'APPROVED') {
        add('ATTENDANCE_APPROVED', ['STAFF'], 'Attendance approved',
          `${emp}, your attendance for ${date} was approved.`, 'attendance', {
            actorConfirmation: {
              title: 'Attendance approved',
              body: `Approved ${emp}'s attendance for ${date}.`,
            },
          });
      } else if (!created && s0 === 'PENDING_APPROVAL' && s1 === 'REJECTED') {
        add('ATTENDANCE_REJECTED', ['STAFF'], 'Attendance rejected',
          `${emp}, your attendance for ${date} was rejected.${reasonText(after.rejectionReason)}`, 'attendance', {
            actorConfirmation: {
              title: 'Attendance rejected',
              body: `Rejected ${emp}'s attendance for ${date}.`,
            },
          });
      } else if (s1 === 'APPROVED' && s0 !== 'PENDING_APPROVAL'
        // A range entry writes a new rangeAuditId; its single ATTENDANCE_BULK_UPDATED replaces per-day events.
        && !(after.rangeAuditId && after.rangeAuditId !== (before && before.rangeAuditId))
        // before.status is checked so a partial `before` (webhook path) cannot look like a change.
        // An owner override of a rejected record notifies even when the status is unchanged.
        && (created || s0 === 'REJECTED' || (before.status && before.status !== after.status) || overtimeChanged)) {
        const label = (ATTENDANCE_LABELS[after.status] || after.status || '')
          + (overtimeChanged || after.overtimeHours > 0 ? ` with ${Number(after.overtimeHours) || 0} overtime hours` : '');
        add('ATTENDANCE_MARKED', ['STAFF'], 'Attendance marked',
          `${emp}, your attendance for ${date} was marked ${label}.`, 'attendance', {
            actorConfirmation: {
              title: 'Attendance saved',
              body: `Marked ${emp} as ${label} for ${date}.`,
            },
          });
      }
      break;
    }
    case 'payroll_records': {
      const periodKey = after.periodKey;
      const label = periodLabel(periodKey);
      const extra = { periodKey };
      if (created) {
        add('SALARY_GENERATED', ['STAFF'], 'Salary generated',
          `${emp}, your salary for ${label} is ${money(after.netPayable)}.`, 'payroll', extra);
        break;
      }
      const p0 = before.paymentStatus;
      const p1 = after.paymentStatus;
      if (p0 !== p1) {
        if (p1 === 'PAID') {
          add('SALARY_PAID', ['STAFF'], 'Salary paid',
            `${emp}, your salary of ${money(after.netPayable)} for ${label} was paid on ${after.paymentDate || ''}.${
              after.reimbursements > 0 ? ` It includes ${money(after.reimbursements)} of expenses.` : ''}${
              after.advanceRecovery > 0 ? ` ${money(after.advanceRecovery)} was deducted for your advance.` : ''}${
              after.carryForwardBalance > 0 ? ` ${money(after.carryForwardBalance)} will be deducted from your next salary.` : ''}`,
            'payroll', {
              ...extra,
              actorConfirmation: {
                title: 'Salary marked paid',
                body: `Marked ${emp}'s salary of ${money(after.netPayable)} for ${label} as paid.`,
              },
            });
        } else if (p0 === 'PENDING' && p1 === 'APPROVED') {
          add('SALARY_APPROVED', ['STAFF'], 'Salary approved',
            `${emp}, your salary for ${label} (${money(after.netPayable)}) was approved.`, 'payroll', {
              ...extra,
              actorConfirmation: {
                title: 'Salary approved',
                body: `Approved ${emp}'s salary for ${label}.`,
              },
            });
          // A manager approved it, so the owner can pay now. One notice per month and day, not one per salary.
          if (after.approvedByUid && after.approvedByUid !== ownerUid) {
            add('SALARY_READY_TO_PAY', ['OWNER'], 'Salaries ready to pay',
              `A manager approved salaries for ${label} at {company}. You can pay them now.`, 'payroll',
              { ...extra, key: `${companyId}_${periodKey}_${String(eventTime || eventId).slice(0, 10)}` });
          }
        } else if (p0 === 'APPROVED' && p1 === 'PENDING') {
          add('SALARY_REOPENED', ['STAFF'], 'Salary reopened',
            `${emp}, your salary for ${label} was reopened for changes.`, 'payroll', extra);
          add('SALARY_APPROVAL_PENDING', ['MANAGERS'], 'Salary to approve',
            `The salary of ${emp} for ${label} was reopened and needs approval again.`, 'payroll',
            { ...extra, excludeUid: after.staffUid }); // a manager cannot approve their own salary
        } else if (p1 === 'REVERSED') {
          add('SALARY_REVERSED', ['STAFF'], 'Salary reversed',
            `${emp}, your salary for ${label} was reversed.${reasonText(after.adjustmentReason)}`, 'payroll', {
              ...extra,
              actorConfirmation: {
                title: 'Salary reversed',
                body: `Reversed ${emp}'s salary for ${label}.`,
              },
            });
        }
      } else if (p1 === 'PENDING' && Number(before.netPayable) !== Number(after.netPayable)) {
        add('SALARY_MODIFIED', ['STAFF'], 'Salary updated',
          `${emp}, your salary for ${label} changed from ${money(before.netPayable)} to ${money(after.netPayable)}.`,
          'payroll', extra);
      }
      break;
    }
    case 'payroll_adjustments': {
      if (!created || String(docId).startsWith('CARRY_')) break; // the carried amount is part of SALARY_PAID
      const periodKey = after.periodKey || after.sourcePeriodKey;
      const reason = after.reason ? ` Reason: ${after.reason}` : '';
      const forPeriod = periodKey ? ` for ${periodLabel(periodKey)}` : '';
      add('SALARY_CORRECTION', ['STAFF'], 'Salary correction',
        `${emp}, a salary correction of ${signedMoney(after.amount)} was recorded${forPeriod}.${reason}`,
        'payroll', {
          periodKey,
          actorConfirmation: {
            title: 'Salary correction saved',
            body: `Recorded ${signedMoney(after.amount)} correction for ${emp}${forPeriod}.`,
          },
        });
      break;
    }
    case 'payroll_periods': {
      // The caller only sends this when a payroll run added new drafts.
      if (created || Number(before.totalEmployees) !== Number(after.totalEmployees)) {
        add('SALARY_APPROVAL_PENDING', ['MANAGERS'], 'Salaries to approve',
          `Salaries for ${periodLabel(after.periodKey || docId)} are ready for your approval.`, 'payroll',
          { periodKey: after.periodKey || docId });
      }
      break;
    }
    case 'advance_transactions': {
      // Payroll recovery is part of the SALARY_PAID message.
      if (!created || after.type !== 'MANUAL_REPAYMENT') break;
      const left = Number(after.balanceAfter) > 0
        ? `You still owe ${money(after.balanceAfter)}.` : 'Your advance is fully repaid.';
      add('ADVANCE_REPAID', ['STAFF'], 'Advance repayment recorded',
        `${emp}, your advance repayment of ${money(after.amount)} was recorded. ${left}`, 'advances', {
          actorConfirmation: {
            title: 'Repayment recorded',
            body: `Recorded ${money(after.amount)} advance repayment for ${emp}.`,
          },
        });
      break;
    }
    case 'whatsapp_logs': {
      if (!SLIP_SHARED_STATUSES.has(after.status)) break;
      // PayrollScreen also logs each PDF preview by the owner, with the status of the last share.
      if (created && after.messagePreview === 'PDF payslip generated') break;
      if (!created && !(Number(after.attemptCount) > Number(before.attemptCount))) break;
      add('SALARY_SLIP_SHARED', ['STAFF'], 'Salary slip shared',
        `${emp}, your salary slip for ${periodLabel(after.periodKey)} was shared with you.`, 'payroll',
        {
          periodKey: after.periodKey,
          staffEmployeeId: after.employeeId,
          actorConfirmation: {
            title: 'Salary slip shared',
            body: `Shared ${emp}'s salary slip for ${periodLabel(after.periodKey)}.`,
          },
        });
      break;
    }
    case 'employees': {
      if (created && after.staffUid) {
        add('EMPLOYEE_ADDED', ['STAFF'], 'Added to business',
          `${emp}, your profile is ready at {company}.`, 'home', {
            actorConfirmation: {
              title: 'Employee added',
              body: `Added ${emp} to {company}.`,
            },
          });
        break;
      }
      if (!created && before.status !== undefined && before.status !== after.status && after.staffUid) {
        const active = after.status === 'ACTIVE';
        add('EMPLOYMENT_STATUS_CHANGED', ['STAFF'], active ? 'You are active again' : 'You were marked inactive',
          active ? `${emp}, you are active again at {company}.`
            : `${emp}, you were marked inactive at {company}. New payrolls do not include you.`, 'home');
      }
      if (!created && before.paymentDetailsChanged === true) {
        add('PAYMENT_DETAILS_UPDATED', ['STAFF'], 'Payment details changed',
          `${emp}, your bank or UPI details at {company} were changed. Contact the owner if this is wrong.`, 'home');
      }
      // A field missing from `before` is unknown, not changed. Amounts stay out of the lock-screen text.
      if (created || !PAY_FIELDS.some((f) => before[f] !== undefined && before[f] !== after[f])) break;
      add('SALARY_TERMS_UPDATED', ['STAFF'], 'Salary details updated',
        `${emp}, your salary details at {company} were updated.`, 'payroll');
      break;
    }
    case 'memberships': {
      if (created) break;
      if (after.status === 'APPROVED' && before.status === 'APPROVED') {
        const manager = after.role === 'MANAGER';
        add('MEMBER_ROLE_CHANGED', ['REQUESTER'], 'Your role changed',
          `You are now ${manager ? 'a manager' : 'staff'} at {company}.`, 'home', {
            requesterUid: docId,
            actorConfirmation: {
              title: 'Role updated',
              body: `Updated member role to ${manager ? 'manager' : 'staff'} at {company}.`,
            },
          });
        break;
      }
      if (after.status !== 'REMOVED' || before.status === 'REMOVED') break;
      add('MEMBER_REMOVED', ['REQUESTER'], 'Removed from business',
        'You were removed from {company}. You can no longer open its records.', 'home', {
          requesterUid: docId,
          actorConfirmation: {
            title: 'Member removed',
            body: 'Removed member from {company}.',
          },
        });
      break;
    }
    case 'payment_transactions': {
      if (!created) break;
      const amt = money(after.amountInr);
      const test = after.environment === 'TEST' ? ' (test mode)' : '';
      // The owner made the payment, but still needs the record on every device.
      const extra = { allowActor: true };
      if (after.status === 'SUCCESS' && after.purpose === 'PLAN_UPGRADE') {
        add('PLAN_UPGRADED', ['OWNER'], 'Plan upgraded',
          `Payment of ${amt} received${test}. ${after.description || 'Your plan is upgraded.'}`, 'home', extra);
      } else if (after.status === 'FAILED' && after.failureCode !== RAZORPAY_CANCELED) {
        add('PAYMENT_FAILED', ['OWNER'], 'Payment failed',
          `Payment of ${amt} failed${test}.${reasonText(after.failureReason)}`,
          after.purpose === 'SALARY_PAYOUT' ? 'payroll' : 'home', extra);
      } else if (after.status === 'PENDING_VERIFICATION') {
        add('PAYMENT_UNMATCHED', ['OWNER'], 'Check a payment',
          `Payment of ${amt}${test} could not be confirmed. Do not pay again before you check it.`,
          after.purpose === 'SALARY_PAYOUT' ? 'payroll' : 'home', extra);
      }
      break;
    }
    case 'join_requests': {
      const s0 = before && before.status;
      const s1 = after.status;
      if (s0 === s1) break;
      const who = after.requesterName || 'Someone';
      const role = after.assignedRole === 'MANAGER' ? 'manager' : 'staff';
      // {company} is filled in by deliverInApp, which reads the company name.
      const hint = { requesterUid: after.requesterUid || docId, staffUid: null };
      if (s1 === 'PENDING') {
        add('JOIN_REQUEST_SUBMITTED', ['OWNER'], 'New join request',
          `${who} asked to join {company} as ${role}.`, 'staff', {
            ...hint,
            actorConfirmation: {
              title: 'Join request sent',
              body: `Your request to join {company} as ${role} was sent.`,
            },
          });
      } else if (s0 === 'PENDING' && s1 === 'APPROVED') {
        add('JOIN_REQUEST_APPROVED', ['REQUESTER'], 'Join request approved',
          `You joined {company} as ${role}.`, 'home', {
            ...hint,
            actorConfirmation: {
              title: 'Join request approved',
              body: `${who} joined {company} as ${role}.`,
            },
          });
      } else if (s0 === 'PENDING' && s1 === 'REJECTED') {
        add('JOIN_REQUEST_REJECTED', ['REQUESTER'], 'Join request declined',
          `Your request to join {company} was declined.${reasonText(after.rejectionReason)}`, 'home', {
            ...hint,
            actorConfirmation: {
              title: 'Join request declined',
              body: `Declined ${who}'s request to join {company}.`,
            },
          });
      }
      break;
    }
    case 'audit_logs': {
      if (!created) break;
      if (after.action === 'REGISTER_COMPANY') {
        add('COMPANY_REGISTERED', ['OWNER'], 'Business registered',
          after.summary || 'Your business {company} is registered and ready.', 'home',
          { allowActor: true, isConfirmation: true, pushMode: 'PUSH' });
        break;
      }
      if (after.action !== 'BULK_ATTENDANCE_RANGE') break;
      // Audit logs carry no employeeName field; the app writes the employee name into `summary`.
      const body = after.employeeName
        ? `${after.employeeName}: ${after.summary || 'attendance was updated.'}`
        : (after.summary || 'Your attendance was updated.');
      add('ATTENDANCE_BULK_UPDATED', ['STAFF'], 'Attendance updated', body, 'attendance',
        { entityId: after.entityId, staffUid: null, staffEmployeeId: after.entityId });
      break;
    }
    default:
      break;
  }
  return events;
}

/**
 * Pure: maps one ledger audit event + authoritative relationship doc to zero or more
 * notification events for the creator, linked recipient, or verified email invitee.
 */
function buildLedgerEvents({ relationshipId, relationship, auditEvent, auditEventId, invitedUid = null }) {
  if (!relationship || !auditEvent || !auditEvent.action) return [];
  const ownerUid = relationship.ownerUid;
  const linkedUid = relationship.linkedUid || null;
  const connected = relationship.shareStatus === 'CONNECTED' && !!linkedUid;
  const ownerName = relationship.ownerDisplayName || 'Someone';
  const contactName = relationship.contactName || 'contact';
  const actorName = auditEvent.actorName || ownerName;
  const summary = typeof auditEvent.summary === 'string' && auditEvent.summary.trim()
    ? auditEvent.summary.trim()
    : 'Your shared ledger was updated.';
  const companyId = relationship.scopeType === 'COMPANY' && relationship.companyId ? relationship.companyId : '';
  const events = [];

  const pushEvent = (type, recipientUid, title, body, opts = {}) => {
    if (!recipientUid || typeof recipientUid !== 'string') return;
    const isConfirmation = opts.isConfirmation === true;
    const lockScreenBody = opts.lockScreenBody !== undefined ? opts.lockScreenBody : safeLockScreenBody(type, body);
    events.push({
      recipientUid,
      ownerUid,
      companyId,
      companyName: relationship.scopeType === 'COMPANY' ? 'Business Ledger' : 'Personal Ledger',
      type,
      category: 'LEDGER',
      priority: priorityForType(type),
      title,
      body,
      ...(lockScreenBody ? { lockScreenBody } : {}),
      route: 'ledger',
      entityId: relationshipId,
      isConfirmation,
      pushMode: opts.pushMode || 'PUSH',
      dedupeKey: sanitizeKey(`${type}_${auditEventId}_${recipientUid}`),
    });
  };

  switch (auditEvent.action) {
    case 'CONTACT_CREATED':
      pushEvent('LEDGER_CONTACT_CREATED', ownerUid, 'Ledger contact added',
        `Added ${contactName} to your ledger.`, { isConfirmation: true, pushMode: 'PUSH' });
      break;
    case 'ENTRY_GIVEN':
    case 'ENTRY_RECEIVED':
      if (connected) {
        pushEvent('LEDGER_ENTRY_RECORDED', linkedUid, 'New ledger transaction',
          `${ownerName}: ${summary}`, {
            lockScreenBody: `${ownerName} recorded a new transaction in your shared ledger.`,
          });
      }
      pushEvent('LEDGER_ENTRY_RECORDED', ownerUid, 'Ledger entry saved', summary,
        { isConfirmation: true, pushMode: 'PUSH' });
      break;
    case 'ENTRY_REVERSED':
      if (connected) {
        pushEvent('LEDGER_ENTRY_REVERSED', linkedUid, 'Ledger entry reversed',
          `${ownerName}: ${summary}`, {
            lockScreenBody: `${ownerName} reversed an entry in your shared ledger.`,
          });
      }
      pushEvent('LEDGER_ENTRY_REVERSED', ownerUid, 'Entry reversed', summary,
        { isConfirmation: true, pushMode: 'PUSH' });
      break;
    case 'SHARE_EMAIL_INVITED':
      if (invitedUid && invitedUid !== ownerUid) {
        pushEvent('LEDGER_INVITE_SENT', invitedUid, 'Shared ledger invite',
          `${ownerName} invited you to view a shared ledger. Open the app to accept or decline.`,
          { lockScreenBody: `${ownerName} invited you to view a shared ledger.` });
      }
      break;
    case 'SHARE_ACCEPTED':
      if (auditEvent.actorUid && auditEvent.actorUid !== ownerUid) {
        pushEvent('LEDGER_SHARE_ACCEPTED', ownerUid, 'Ledger invite accepted',
          `${actorName} accepted access to ${contactName}'s shared ledger.`);
        pushEvent('LEDGER_SHARE_ACCEPTED', auditEvent.actorUid, 'Shared ledger connected',
          `You are now connected to ${ownerName}'s shared ledger.`,
          { isConfirmation: true, pushMode: 'PUSH' });
      }
      break;
    case 'SHARE_DECLINED':
      if (auditEvent.actorUid && auditEvent.actorUid !== ownerUid) {
        pushEvent('LEDGER_SHARE_DECLINED', ownerUid, 'Ledger invite declined',
          `${actorName} declined the shared ledger invite for ${contactName}.`);
      }
      break;
    case 'SHARE_REVOKED':
      if (linkedUid && linkedUid !== ownerUid) {
        pushEvent('LEDGER_SHARE_REVOKED', linkedUid, 'Shared ledger access removed',
          `${ownerName} removed your access to the shared ledger.`);
      }
      break;
    case 'SHARE_DISCONNECTED':
      if (auditEvent.actorUid && auditEvent.actorUid !== ownerUid) {
        pushEvent('LEDGER_SHARE_DISCONNECTED', ownerUid, 'Contact disconnected',
          `${actorName} disconnected from ${contactName}'s shared ledger.`);
      }
      break;
    default:
      break;
  }
  return events;
}

module.exports = {
  buildEvents,
  buildLedgerEvents,
  categoryForType,
  priorityForType,
  safeLockScreenBody,
  sanitizeKey,
  money,
  periodLabel,
  dateLabel,
};
