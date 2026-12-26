'use strict';

const { FieldValue } = require('firebase-admin/firestore');
const { buildLedgerEvents } = require('./notificationEvents');

const ALREADY_EXISTS = 6; // gRPC status code

/**
 * Resolves the authoritative relationship + audit event and writes idempotent
 * in-app notifications for creator, connected recipient, or verified email invitee.
 * Reuses the exact same users/{uid}/notifications collection and push pipeline.
 */
async function deliverLedgerEvent({
  db,
  auth = null,
  relationshipId,
  auditEventId,
  actorUid = null,
  verifyActor = false,
  onCreated = null,
}) {
  const counts = { created: 0, duplicates: 0, skipped: 0 };
  const relRef = db.doc(`ledger_relationships/${relationshipId}`);
  const auditRef = db.doc(`ledger_relationships/${relationshipId}/audit_events/${auditEventId}`);
  const [relSnap, auditSnap] = await Promise.all([relRef.get(), auditRef.get()]);
  if (!relSnap.exists || !auditSnap.exists) return counts;

  const relationship = relSnap.data() || {};
  const auditEvent = auditSnap.data() || {};

  // Webhook callers must be the exact actor recorded on the authoritative audit event.
  if (verifyActor && (!actorUid || auditEvent.actorUid !== actorUid)) {
    const err = new Error('Forbidden');
    err.status = 403;
    throw err;
  }

  let invitedUid = null;
  if (auditEvent.action === 'SHARE_EMAIL_INVITED' && relationship.pendingEmail && auth && typeof auth.getUserByEmail === 'function') {
    try {
      const user = await auth.getUserByEmail(String(relationship.pendingEmail).toLowerCase());
      if (user && user.uid && user.emailVerified === true) {
        invitedUid = user.uid;
      }
    } catch (_err) {
      // Recipient may not have signed up yet; they will see the invite inside Ledger after signing in.
      invitedUid = null;
    }
  }

  const events = buildLedgerEvents({
    relationshipId,
    relationship,
    auditEvent,
    auditEventId,
    invitedUid,
  });

  for (const ev of events) {
    const inAppOnly = ev.pushMode === 'IN_APP_ONLY';
    const doc = {
      recipientUid: ev.recipientUid,
      ownerUid: ev.ownerUid,
      companyId: ev.companyId || '',
      companyName: ev.companyName || '',
      type: ev.type,
      category: ev.category || 'LEDGER',
      priority: ev.priority || 'NORMAL',
      title: ev.title,
      body: ev.body,
      route: ev.route,
      entityId: ev.entityId,
      read: false,
      createdAt: FieldValue.serverTimestamp(),
      push: { status: inAppOnly ? 'IN_APP_ONLY' : 'PENDING', attempts: 0, sentTokens: [] },
    };
    if (ev.isConfirmation) doc.isConfirmation = true;
    if (ev.lockScreenBody) doc.lockScreenBody = ev.lockScreenBody;

    try {
      await db.doc(`users/${ev.recipientUid}/notifications/${ev.dedupeKey}`).create(doc);
      counts.created++;
      if (typeof onCreated === 'function' && !inAppOnly) {
        onCreated({ uid: ev.recipientUid, notificationId: ev.dedupeKey });
      }
    } catch (err) {
      if (err.code !== ALREADY_EXISTS) throw err;
      counts.duplicates++;
    }
  }
  return counts;
}

module.exports = { deliverLedgerEvent };
