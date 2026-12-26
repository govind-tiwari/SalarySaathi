'use strict';

const { FieldValue } = require('firebase-admin/firestore');
const logger = require('firebase-functions/logger');

const {
  CHANNEL_ID,
  TERMINAL,
  INVALID_TOKEN_CODES,
  NON_MUTABLE_TYPES,
  isMutedByPreference,
  buildMessage,
} = require('./pushPolicy');

/**
 * Sends FCM for one in-app notification to every active device of the recipient.
 * Note: 'SENT' means the FCM API accepted the message (message ID returned), not confirmed device display.
 * Throws on transient failure (before maxAttempts) so the platform retries the trigger.
 */
async function sendPush({ db, messaging, uid, notificationId, maxAttempts = 5 }) {
  const ref = db.doc(`users/${uid}/notifications/${notificationId}`);
  const snap = await ref.get();
  if (!snap.exists) return { status: 'MISSING' };
  const n = snap.data();
  const push = n.push || {};
  if (TERMINAL.has(push.status)) return { status: push.status, skipped: true };

  // Respect per-user notification preferences (never mutes critical security/payment/payroll notices).
  const prefSnap = await db.doc(`users/${uid}/preferences/notifications`).get().catch(() => null);
  const prefs = prefSnap && prefSnap.exists ? prefSnap.data() : null;
  if (isMutedByPreference(n, prefs)) {
    await ref.update({
      'push.status': 'MUTED_BY_PREF',
      'push.updatedAt': FieldValue.serverTimestamp(),
    });
    return { status: 'MUTED_BY_PREF', skipped: true };
  }
  const hideAmounts = !!(prefs && prefs.hideAmountsOnLockScreen === true);

  const sentTokens = new Set(Array.isArray(push.sentTokens) ? push.sentTokens : []);
  const messageIds = Array.isArray(push.messageIds) ? [...push.messageIds] : [];
  const attempts = (push.attempts || 0) + 1;

  const devices = await db.collection(`users/${uid}/devices`).get();
  const refsByToken = new Map();
  for (const d of devices.docs) {
    if (d.get('status') === 'REVOKED') continue;
    const token = d.get('token');
    if (typeof token !== 'string' || !token) continue;
    if (!refsByToken.has(token)) refsByToken.set(token, []);
    refsByToken.get(token).push(d.ref);
  }

  let permanent = 0;
  const transient = [];
  for (const [token, refs] of refsByToken) {
    if (sentTokens.has(token)) continue;
    try {
      const msgId = await messaging.send(buildMessage(token, notificationId, n, { hideAmounts }));
      sentTokens.add(token);
      if (typeof msgId === 'string' && msgId) messageIds.push(msgId);
    } catch (err) {
      if (INVALID_TOKEN_CODES.has(err && err.code)) {
        permanent++;
        logger.info('Removing invalid FCM token', { uid, deviceIds: refs.map((r) => r.id), code: err.code });
        await Promise.all(refs.map((r) => r.delete()));
      } else {
        transient.push(err);
      }
    }
  }

  let status;
  let lastError = null;
  if (transient.length > 0) {
    lastError = String((transient[0] && (transient[0].code || transient[0].message)) || transient[0]);
    status = attempts < maxAttempts ? 'RETRYING' : 'FAILED';
  } else if (sentTokens.size > 0) {
    status = 'SENT';
  } else if (refsByToken.size === 0) {
    status = 'NO_DEVICES';
  } else {
    status = 'FAILED_PERMANENT';
    lastError = 'All device tokens are invalid';
  }

  const updateData = {
    'push.status': status,
    'push.attempts': attempts,
    'push.sentTokens': [...sentTokens],
    'push.lastError': lastError,
    'push.updatedAt': FieldValue.serverTimestamp(),
  };
  if (messageIds.length > 0) updateData['push.messageIds'] = messageIds;
  await ref.update(updateData);

  const result = { status, attempts, sent: sentTokens.size, permanent, transient: transient.length };
  if (status === 'RETRYING') {
    logger.warn('Push send failed; will retry', { uid, notificationId, ...result, lastError });
    throw new Error(`Transient push failure for ${notificationId}: ${lastError}`);
  }
  logger.info('Push delivery finished', { uid, notificationId, ...result });
  return result;
}

module.exports = { sendPush, buildMessage, isMutedByPreference };
