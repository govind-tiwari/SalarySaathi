'use strict';

const CHANNEL_IDS = {
  PAYROLL: 'salarysaathi_payroll',
  APPROVALS: 'salarysaathi_approvals',
  ATTENDANCE: 'salarysaathi_attendance',
  SECURITY: 'salarysaathi_security',
  LEDGER: 'salarysaathi_ledger',
  REMINDERS: 'salarysaathi_reminders',
  EVENTS: 'salarysaathi_events',
};

const CHANNEL_ID = CHANNEL_IDS.EVENTS;

function channelIdForCategory(category) {
  switch (category) {
    case 'PAYROLL': return CHANNEL_IDS.PAYROLL;
    case 'EXPENSE':
    case 'ADVANCE':
    case 'TEAM': return CHANNEL_IDS.APPROVALS;
    case 'ATTENDANCE': return CHANNEL_IDS.ATTENDANCE;
    case 'SECURITY':
    case 'PAYMENT': return CHANNEL_IDS.SECURITY;
    case 'LEDGER': return CHANNEL_IDS.LEDGER;
    case 'REMINDER': return CHANNEL_IDS.REMINDERS;
    default: return CHANNEL_IDS.EVENTS;
  }
}

const TERMINAL = new Set(['SENT', 'NO_DEVICES', 'FAILED_PERMANENT', 'FAILED', 'IN_APP_ONLY', 'MUTED_BY_PREF']);
const INVALID_TOKEN_CODES = new Set([
  'messaging/registration-token-not-registered',
  'messaging/invalid-registration-token',
  'messaging/invalid-argument',
]);
const NON_MUTABLE_TYPES = new Set([
  'SALARY_PAID',
  'SALARY_REVERSED',
  'PAYMENT_FAILED',
  'PAYMENT_UNMATCHED',
  'PAYMENT_DETAILS_UPDATED',
  'MEMBER_REMOVED',
  'LEDGER_SHARE_REVOKED',
]);

function isMutedByPreference(n, prefs) {
  if (!prefs || NON_MUTABLE_TYPES.has(n.type)) return false;
  const category = n.category || '';
  if (category === 'LEDGER' && prefs.ledgerUpdates === false) return true;
  if (category === 'REMINDER' && prefs.teamReminders === false) return true;
  if (category === 'COMPANY' && prefs.companyUpdates === false) return true;
  return false;
}

function buildMessage(token, notificationId, n, opts = {}) {
  const data = {
    notificationId,
    type: n.type,
    category: n.category || 'GENERAL',
    priority: n.priority || 'HIGH',
    route: n.route,
    companyId: n.companyId,
    ownerUid: n.ownerUid,
    entityId: n.entityId,
    periodKey: n.periodKey,
  };
  for (const k of Object.keys(data)) data[k] = data[k] == null ? '' : String(data[k]);
  const bodyText = opts.hideAmounts && n.lockScreenBody ? n.lockScreenBody : (n.body || '');
  const androidPriority = !n.priority || n.priority === 'HIGH' ? 'high' : 'normal';
  return {
    token,
    notification: { title: n.title || '', body: bodyText },
    data,
    android: {
      priority: androidPriority,
      notification: {
        channelId: channelIdForCategory(n.category),
        tag: notificationId,
      },
    },
  };
}

module.exports = {
  CHANNEL_ID,
  CHANNEL_IDS,
  channelIdForCategory,
  TERMINAL,
  INVALID_TOKEN_CODES,
  NON_MUTABLE_TYPES,
  isMutedByPreference,
  buildMessage,
};
