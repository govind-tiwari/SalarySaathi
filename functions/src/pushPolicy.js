'use strict';

const CHANNEL_ID = 'salarysaathi_events';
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
    notificationId, type: n.type, route: n.route, companyId: n.companyId,
    ownerUid: n.ownerUid, entityId: n.entityId, periodKey: n.periodKey,
  };
  for (const k of Object.keys(data)) data[k] = data[k] == null ? '' : String(data[k]);
  const bodyText = opts.hideAmounts && n.lockScreenBody ? n.lockScreenBody : (n.body || '');
  return {
    token,
    notification: { title: n.title || '', body: bodyText },
    data,
    android: { priority: 'high', notification: { channelId: CHANNEL_ID } },
  };
}

module.exports = {
  CHANNEL_ID,
  TERMINAL,
  INVALID_TOKEN_CODES,
  NON_MUTABLE_TYPES,
  isMutedByPreference,
  buildMessage,
};
