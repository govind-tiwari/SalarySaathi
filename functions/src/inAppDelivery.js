'use strict';

const { FieldValue } = require('firebase-admin/firestore');
const { sanitizeKey } = require('./notificationEvents');

const ALREADY_EXISTS = 6; // gRPC status code

/**
 * Writes one in-app notification per recipient. Doc id = dedupeKey, written with create(),
 * so a retried trigger cannot create a second copy.
 */
async function deliverInApp({ db, ownerUid, companyId, events, actorUid, onCreated, onDuplicate }) {
  const counts = { created: 0, duplicates: 0, notMember: 0 };
  if (!events || events.length === 0) return counts;

  const companyRef = db.doc(`users/${ownerUid}/companies/${companyId}`);
  const companySnap = await companyRef.get();
  const company = companySnap.exists ? companySnap.data() : {};
  const companyName = company.name || '';
  const managerUids = Array.isArray(company.managerUids) ? company.managerUids : [];
  // Only the owner and current members of this business may receive its notifications.
  const memberUids = new Set(Array.isArray(company.memberUids) ? company.memberUids : []);

  const writeNotification = async (uid, notificationId, ev, overrides = {}) => {
    const inAppOnly = ev.pushMode === 'IN_APP_ONLY' && !overrides.forcePush;
    const rawBody = overrides.body !== undefined ? overrides.body : ev.body;
    const doc = {
      recipientUid: uid,
      ownerUid,
      companyId,
      companyName,
      type: ev.type,
      title: overrides.title !== undefined ? overrides.title : ev.title,
      body: String(rawBody || '').replaceAll('{company}', companyName || 'the business'),
      route: ev.route,
      entityId: ev.entityId,
      read: false,
      createdAt: FieldValue.serverTimestamp(),
      push: { status: inAppOnly ? 'IN_APP_ONLY' : 'PENDING', attempts: 0, sentTokens: [] },
    };
    if (ev.category) doc.category = ev.category;
    if (ev.priority) doc.priority = ev.priority;
    if (ev.isConfirmation === true || overrides.isConfirmation === true) doc.isConfirmation = true;
    const lockScreenBody = overrides.lockScreenBody !== undefined ? overrides.lockScreenBody : ev.lockScreenBody;
    if (lockScreenBody) doc.lockScreenBody = lockScreenBody;
    if (ev.periodKey) doc.periodKey = ev.periodKey;
    try {
      await db.doc(`users/${uid}/notifications/${notificationId}`).create(doc);
      counts.created++;
      if (typeof onCreated === 'function' && !inAppOnly) {
        onCreated({ uid, notificationId });
      }
    } catch (err) {
      if (err.code !== ALREADY_EXISTS) throw err;
      counts.duplicates++;
      if (typeof onDuplicate === 'function') {
        onDuplicate({ uid, notificationId });
      }
    }
  };

  for (const ev of events) {
    let staffUid = ev.staffUid;
    if (!staffUid && ev.staffEmployeeId) {
      const emp = await companyRef.collection('employees').doc(ev.staffEmployeeId).get();
      staffUid = emp.exists ? emp.get('staffUid') : null;
    }
    const scopedManagers = Array.isArray(ev.scopedManagerUids) && ev.scopedManagerUids.length > 0
      ? managerUids.filter((u) => ev.scopedManagerUids.includes(u))
      : managerUids;
    const uids = new Set();
    for (const r of ev.recipients) {
      if (r === 'OWNER') uids.add(ownerUid);
      else if (r === 'MANAGERS') scopedManagers.forEach((u) => uids.add(u));
      else if (r === 'STAFF') uids.add(staffUid);
      else if (r === 'REQUESTER') uids.add(ev.requesterUid);
    }
    // A join requester or removed member is not in memberUids; only these events may reach them.
    const requesterOk = (uid) => /^(JOIN_REQUEST_|MEMBER_REMOVED$)/.test(ev.type) && uid === ev.requesterUid;
    let notifiedActor = false;
    for (const uid of uids) {
      if (typeof uid !== 'string' || !uid.trim() || (uid === actorUid && !ev.allowActor) || uid === ev.excludeUid) continue;
      if (uid !== ownerUid && !memberUids.has(uid) && !requesterOk(uid)) {
        counts.notMember++;
        continue;
      }
      if (uid === actorUid) notifiedActor = true;
      await writeNotification(uid, ev.dedupeKey, ev);
    }

    // Send a single non-duplicate confirmation push to the actor if they were not already notified.
    if (
      ev.actorConfirmation &&
      typeof actorUid === 'string' &&
      actorUid.trim() &&
      !notifiedActor &&
      actorUid !== ev.excludeUid &&
      (actorUid === ownerUid || memberUids.has(actorUid) || requesterOk(actorUid))
    ) {
      const ac = ev.actorConfirmation;
      const acBody = String(ac.body || '');
      const acLockScreen = ac.lockScreenBody !== undefined
        ? ac.lockScreenBody
        : (acBody.includes('₹') ? `${ac.title || ev.title}. Open the app for details.` : null);
      const actorKey = sanitizeKey(`${ev.dedupeKey}_actor`);
      await writeNotification(actorUid, actorKey, ev, {
        title: ac.title || ev.title,
        body: acBody,
        lockScreenBody: acLockScreen,
        isConfirmation: true,
        forcePush: true,
      });
    }
  }
  return counts;
}

module.exports = { deliverInApp };
