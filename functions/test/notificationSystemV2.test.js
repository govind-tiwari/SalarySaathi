'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const { buildEvents, buildLedgerEvents, categoryForType, priorityForType } = require('../src/notificationEvents');
const { buildMessage, isMutedByPreference } = require('../src/pushPolicy');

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
  assert.equal(reg[0].pushMode, 'IN_APP_ONLY');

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
  assert.equal(reimb[0].pushMode, 'IN_APP_ONLY');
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
  assert.equal(created[0].pushMode, 'IN_APP_ONLY');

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
  assert.equal(actor.pushMode, 'IN_APP_ONLY');

  const rev = buildLedgerEvents({
    relationshipId: 'r1', relationship: relBase,
    auditEvent: { action: 'ENTRY_REVERSED', actorUid: 'owner1', actorName: 'Govind', summary: 'Reversed ₹500' },
    auditEventId: 'ev3',
  });
  assert.equal(rev.length, 2);
  assert.equal(rev[0].type, 'LEDGER_ENTRY_REVERSED');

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
  assert.equal(accepted.find((e) => e.recipientUid === 'rahul1').pushMode, 'IN_APP_ONLY');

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
    type: 'LEDGER_ENTRY_RECORDED', title: 'New ledger transaction', body: 'Govind: Given ₹2,500',
    lockScreenBody: 'Govind recorded a new transaction in your shared ledger.', route: 'ledger', entityId: 'r1',
  }, { hideAmounts: false });
  assert.equal(fullMsg.notification.body, 'Govind: Given ₹2,500');

  const redactedMsg = buildMessage('tok', 'n1', {
    type: 'LEDGER_ENTRY_RECORDED', title: 'New ledger transaction', body: 'Govind: Given ₹2,500',
    lockScreenBody: 'Govind recorded a new transaction in your shared ledger.', route: 'ledger', entityId: 'r1',
  }, { hideAmounts: true });
  assert.equal(redactedMsg.notification.body, 'Govind recorded a new transaction in your shared ledger.');
  assert.ok(!redactedMsg.notification.body.includes('₹'));
});
