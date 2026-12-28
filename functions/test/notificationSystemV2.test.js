'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { buildEvents, buildLedgerEvents, categoryForType, priorityForType } = require('../src/notificationEvents');
const { CHANNEL_IDS, channelIdForCategory, buildMessage, isMutedByPreference } = require('../src/pushPolicy');
const { deliverInApp } = require('../src/inAppDelivery');

function createFakeDb(seed = {}) {
  const store = new Map(Object.entries(seed));
  const doc = (path) => ({
    path,
    async get() {
      const data = store.get(path);
      return { exists: data !== undefined, data: () => data, get: (f) => (data ? data[f] : undefined) };
    },
    async create(data) {
      if (store.has(path)) {
        const err = new Error('Already exists');
        err.code = 6;
        throw err;
      }
      store.set(path, data);
    },
    collection(name) {
      return { doc: (id) => doc(`${path}/${name}/${id}`) };
    },
  });
  return { doc, store };
}

test('new business events: COMPANY_REGISTERED, EMPLOYEE_ADDED, EXPENSE_REIMBURSED', () => {
  const reg = buildEvents({
    kind: 'audit_logs', ownerUid: 'o1', companyId: 'c1', docId: 'a1', eventId: 'e1',
    before: null, after: { action: 'REGISTER_COMPANY', summary: 'Registered Acme' },
  });
  assert.equal(reg.length, 1);
  assert.equal(reg[0].type, 'COMPANY_REGISTERED');
  assert.equal(reg[0].category, 'COMPANY');
  assert.equal(reg[0].allowActor, true);
  assert.equal(reg[0].isConfirmation, true);
  assert.equal(reg[0].pushMode, 'PUSH');

  const empAdd = buildEvents({
    kind: 'employees', ownerUid: 'o1', companyId: 'c1', docId: 'emp1', eventId: 'e2',
    before: null, after: { name: 'Asha', staffUid: 'u_asha', status: 'ACTIVE' },
  });
  assert.equal(empAdd.length, 1);
  assert.equal(empAdd[0].type, 'EMPLOYEE_ADDED');
  assert.equal(empAdd[0].category, 'TEAM');
  assert.deepEqual(empAdd[0].recipients, ['STAFF']);

  const reimb = buildEvents({
    kind: 'expenses', ownerUid: 'o1', companyId: 'c1', docId: 'exp1', eventId: 'e3',
    before: { status: 'APPROVED' }, after: { employeeName: 'Asha', staffUid: 'u_asha', status: 'REIMBURSED', amount: 450 },
  });
  assert.equal(reimb.length, 1);
  assert.equal(reimb[0].type, 'EXPENSE_REIMBURSED');
  assert.notEqual(reimb[0].pushMode, 'IN_APP_ONLY');
});

test('scopedManagerUids is preserved on attendance and expense submissions', () => {
  const att = buildEvents({
    kind: 'attendance', ownerUid: 'o1', companyId: 'c1', docId: 'att1', eventId: 'e1',
    before: null, after: { employeeName: 'Ravi', approvalStatus: 'PENDING_APPROVAL', date: '2026-12-01', managerUids: ['m1'] },
  });
  assert.deepEqual(att[0].scopedManagerUids, ['m1']);

  const exp = buildEvents({
    kind: 'expenses', ownerUid: 'o1', companyId: 'c1', docId: 'exp1', eventId: 'e2',
    before: null, after: { employeeName: 'Ravi', status: 'PENDING_MANAGER', amount: 900, managerUids: ['m2'] },
  });
  assert.deepEqual(exp[0].scopedManagerUids, ['m2']);
});

test('buildLedgerEvents covers full shared & personal ledger lifecycle', () => {
  const relBase = {
    ownerUid: 'owner1',
    scopeType: 'PERSONAL',
    ownerDisplayName: 'Govind',
    contactName: 'Rahul',
    shareStatus: 'CONNECTED',
    linkedUid: 'rahul1',
  };

  const created = buildLedgerEvents({
    relationshipId: 'r1', relationship: { ...relBase, shareStatus: 'PRIVATE', linkedUid: null },
    auditEvent: { action: 'CONTACT_CREATED', actorUid: 'owner1', actorName: 'Govind', summary: 'Added Rahul' },
    auditEventId: 'ev1',
  });
  assert.equal(created.length, 1);
  assert.equal(created[0].type, 'LEDGER_CONTACT_CREATED');
  assert.equal(created[0].recipientUid, 'owner1');
  assert.equal(created[0].pushMode, 'PUSH');

  const entry = buildLedgerEvents({
    relationshipId: 'r1', relationship: relBase,
    auditEvent: { action: 'ENTRY_GIVEN', actorUid: 'owner1', actorName: 'Govind', summary: 'Given to Rahul: ₹500' },
    auditEventId: 'ev2',
  });
  assert.equal(entry.length, 2);
  const recip = entry.find((e) => e.recipientUid === 'rahul1');
  const actor = entry.find((e) => e.recipientUid === 'owner1');
  assert.equal(recip.pushMode, 'PUSH');
  assert.equal(recip.route, 'ledger');
  assert.equal(recip.entityId, 'r1');
  assert.ok(!recip.lockScreenBody.includes('₹'));
  assert.equal(actor.isConfirmation, true);
  assert.equal(actor.pushMode, 'PUSH');

  const rev = buildLedgerEvents({
    relationshipId: 'r1', relationship: relBase,
    auditEvent: { action: 'ENTRY_REVERSED', actorUid: 'owner1', actorName: 'Govind', summary: 'Reversed ₹500' },
    auditEventId: 'ev3',
  });
  assert.equal(rev.length, 2);
  assert.equal(rev[0].type, 'LEDGER_ENTRY_REVERSED');
  assert.equal(rev.find((e) => e.recipientUid === 'owner1').pushMode, 'PUSH');

  const invited = buildLedgerEvents({
    relationshipId: 'r1', relationship: { ...relBase, shareStatus: 'INVITED', linkedUid: null },
    auditEvent: { action: 'SHARE_EMAIL_INVITED', actorUid: 'owner1', actorName: 'Govind' },
    auditEventId: 'ev4', invitedUid: 'rahul1',
  });
  assert.equal(invited.length, 1);
  assert.equal(invited[0].type, 'LEDGER_INVITE_SENT');
  assert.equal(invited[0].recipientUid, 'rahul1');

  const accepted = buildLedgerEvents({
    relationshipId: 'r1', relationship: relBase,
    auditEvent: { action: 'SHARE_ACCEPTED', actorUid: 'rahul1', actorName: 'Rahul' },
    auditEventId: 'ev5',
  });
  assert.equal(accepted.length, 2);
  assert.equal(accepted.find((e) => e.recipientUid === 'owner1').pushMode, 'PUSH');
  assert.equal(accepted.find((e) => e.recipientUid === 'rahul1').pushMode, 'PUSH');

  const declined = buildLedgerEvents({
    relationshipId: 'r1', relationship: { ...relBase, shareStatus: 'PRIVATE', linkedUid: null },
    auditEvent: { action: 'SHARE_DECLINED', actorUid: 'rahul1', actorName: 'Rahul' },
    auditEventId: 'ev6',
  });
  assert.equal(declined[0].type, 'LEDGER_SHARE_DECLINED');
  assert.equal(declined[0].recipientUid, 'owner1');

  const revoked = buildLedgerEvents({
    relationshipId: 'r1', relationship: { ...relBase, shareStatus: 'REVOKED' },
    auditEvent: { action: 'SHARE_REVOKED', actorUid: 'owner1', actorName: 'Govind' },
    auditEventId: 'ev7',
  });
  assert.equal(revoked[0].type, 'LEDGER_SHARE_REVOKED');
  assert.equal(revoked[0].recipientUid, 'rahul1');
  assert.equal(priorityForType('LEDGER_SHARE_REVOKED'), 'HIGH');

  const disconnected = buildLedgerEvents({
    relationshipId: 'r1', relationship: { ...relBase, shareStatus: 'REVOKED' },
    auditEvent: { action: 'SHARE_DISCONNECTED', actorUid: 'rahul1', actorName: 'Rahul' },
    auditEventId: 'ev8',
  });
  assert.equal(disconnected[0].type, 'LEDGER_SHARE_DISCONNECTED');
  assert.equal(disconnected[0].recipientUid, 'owner1');
});

test('notification preferences mute opt-out categories only and hide ₹ on lock screen', () => {
  const prefs = { ledgerUpdates: false, teamReminders: false, companyUpdates: false, hideAmountsOnLockScreen: true };
  assert.equal(isMutedByPreference({ type: 'LEDGER_ENTRY_RECORDED', category: 'LEDGER' }, prefs), true);
  assert.equal(isMutedByPreference({ type: 'ATTENDANCE_REMINDER', category: 'REMINDER' }, prefs), true);
  assert.equal(isMutedByPreference({ type: 'COMPANY_REGISTERED', category: 'COMPANY' }, prefs), true);

  // Critical notifications can NEVER be muted
  for (const critical of ['SALARY_PAID', 'SALARY_REVERSED', 'PAYMENT_FAILED', 'PAYMENT_UNMATCHED', 'PAYMENT_DETAILS_UPDATED', 'MEMBER_REMOVED', 'LEDGER_SHARE_REVOKED']) {
    assert.equal(isMutedByPreference({ type: critical, category: categoryForType(critical) }, prefs), false);
  }

  const fullMsg = buildMessage('tok', 'n1', {
    type: 'LEDGER_ENTRY_RECORDED', category: 'LEDGER', priority: 'NORMAL',
    title: 'New ledger transaction', body: 'Govind: Given ₹2,500',
    lockScreenBody: 'Govind recorded a new transaction in your shared ledger.', route: 'ledger', entityId: 'r1',
  }, { hideAmounts: false });
  assert.equal(fullMsg.notification.body, 'Govind: Given ₹2,500');
  assert.equal(fullMsg.android.notification.channelId, CHANNEL_IDS.LEDGER);
  assert.equal(fullMsg.android.notification.tag, 'n1');
  assert.equal(fullMsg.android.priority, 'normal');
  assert.equal(fullMsg.data.category, 'LEDGER');
  assert.equal(fullMsg.data.priority, 'NORMAL');

  const redactedMsg = buildMessage('tok', 'n1', {
    type: 'LEDGER_ENTRY_RECORDED', category: 'LEDGER', priority: 'HIGH',
    title: 'New ledger transaction', body: 'Govind: Given ₹2,500',
    lockScreenBody: 'Govind recorded a new transaction in your shared ledger.', route: 'ledger', entityId: 'r1',
  }, { hideAmounts: true });
  assert.equal(redactedMsg.notification.body, 'Govind recorded a new transaction in your shared ledger.');
  assert.ok(!redactedMsg.notification.body.includes('₹'));
  assert.equal(redactedMsg.android.priority, 'high');
});

test('channelIdForCategory maps every category to the right Android channel', () => {
  assert.equal(channelIdForCategory('PAYROLL'), 'salarysaathi_payroll');
  assert.equal(channelIdForCategory('EXPENSE'), 'salarysaathi_approvals');
  assert.equal(channelIdForCategory('ADVANCE'), 'salarysaathi_approvals');
  assert.equal(channelIdForCategory('TEAM'), 'salarysaathi_approvals');
  assert.equal(channelIdForCategory('ATTENDANCE'), 'salarysaathi_attendance');
  assert.equal(channelIdForCategory('SECURITY'), 'salarysaathi_security');
  assert.equal(channelIdForCategory('PAYMENT'), 'salarysaathi_security');
  assert.equal(channelIdForCategory('LEDGER'), 'salarysaathi_ledger');
  assert.equal(channelIdForCategory('REMINDER'), 'salarysaathi_reminders');
  assert.equal(channelIdForCategory('COMPANY'), 'salarysaathi_events');
  assert.equal(channelIdForCategory('GENERAL'), 'salarysaathi_events');
  assert.equal(channelIdForCategory('UNKNOWN'), 'salarysaathi_events');
});

test('deliverInApp sends non-duplicate actor confirmation notifications', async () => {
  const db = createFakeDb({
    'users/o1/companies/c1': { name: 'Acme', managerUids: ['m1'], memberUids: ['o1', 'm1', 's1'] },
  });
  const created = [];
  const expEvents = buildEvents({
    kind: 'expenses', ownerUid: 'o1', companyId: 'c1', docId: 'exp1', eventId: 'ev1',
    before: null, after: { employeeName: 'Ravi', staffUid: 's1', status: 'PENDING_MANAGER', amount: 500 },
  });
  const res = await deliverInApp({
    db, ownerUid: 'o1', companyId: 'c1', events: expEvents, actorUid: 's1',
    onCreated: (x) => created.push(x),
  });
  assert.equal(res.created, 3); // owner, manager, and actor confirmation for staff
  const actorDoc = db.store.get('users/s1/notifications/EXPENSE_SUBMITTED_exp1_actor');
  assert.ok(actorDoc, 'actor confirmation doc should exist');
  assert.equal(actorDoc.isConfirmation, true);
  assert.equal(actorDoc.push.status, 'PENDING');
  assert.match(actorDoc.body, /₹500/);
  assert.ok(!actorDoc.lockScreenBody.includes('₹'));
  assert.ok(created.some((x) => x.uid === 's1' && x.notificationId === 'EXPENSE_SUBMITTED_exp1_actor'));

  // When actor is already notified as a recipient (allowActor: true), no _actor duplicate is created.
  const payEvents = buildEvents({
    kind: 'payment_transactions', ownerUid: 'o1', companyId: 'c1', docId: 'pay1', eventId: 'ev2',
    before: null, after: { purpose: 'PLAN_UPGRADE', status: 'SUCCESS', amountInr: 499, environment: 'TEST' },
  });
  const res2 = await deliverInApp({ db, ownerUid: 'o1', companyId: 'c1', events: payEvents, actorUid: 'o1' });
  assert.equal(res2.created, 1);
  assert.equal(db.store.get('users/o1/notifications/PLAN_UPGRADED_pay1_actor'), undefined);

  // When COMPANY_REGISTERED fires with allowActor: true for owner, only one notification is created.
  const regEvents = buildEvents({
    kind: 'audit_logs', ownerUid: 'o1', companyId: 'c1', docId: 'a1', eventId: 'ev3',
    before: null, after: { action: 'REGISTER_COMPANY', summary: 'Registered Acme' },
  });
  const res3 = await deliverInApp({ db, ownerUid: 'o1', companyId: 'c1', events: regEvents, actorUid: 'o1' });
  assert.equal(res3.created, 1);
  assert.equal(db.store.get('users/o1/notifications/COMPANY_REGISTERED_a1').push.status, 'PENDING');
});
