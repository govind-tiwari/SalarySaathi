'use strict';

const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const path = require('node:path');
const {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} = require('@firebase/rules-unit-testing');

const PROJECT_ID = process.env.GCP_PROJECT || 'demo-no-project';
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || '127.0.0.1:8085').split(':');
const emulatorPort = parseInt(emulatorPortStr, 10);
const past = (msAgo = 5000) => new Date(Date.now() - msAgo);

let testEnv;

test.before(async () => {
  const rules = fs.readFileSync(path.join(__dirname, 'firestore.rules'), 'utf8');
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

test.after(async () => {
  if (testEnv) await testEnv.cleanup();
});

test.beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

test('1. notifications collection: owner read & mark-read only, no client create/delete/tamper', async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc('users/alice/notifications/n1').set({
      type: 'SALARY_PAID',
      title: 'Salary paid',
      body: 'Paid ₹20,000',
      read: false,
      readAt: null,
      createdAt: past(),
    });
  });

  const alice = testEnv.authenticatedContext('alice').firestore();
  const bob = testEnv.authenticatedContext('bob').firestore();

  await assertSucceeds(alice.doc('users/alice/notifications/n1').get());
  await assertFails(bob.doc('users/alice/notifications/n1').get());

  // Client cannot create or delete notifications
  await assertFails(alice.doc('users/alice/notifications/n2').set({
    type: 'SALARY_PAID',
    title: 'Fake',
    body: 'Fake',
    read: false,
  }));
  await assertFails(alice.doc('users/alice/notifications/n1').delete());

  // Owner cannot tamper with notification content
  await assertFails(alice.doc('users/alice/notifications/n1').update({
    body: 'Tampered',
    read: true,
  }));

  // Owner can mark read
  await assertSucceeds(alice.doc('users/alice/notifications/n1').update({
    read: true,
    readAt: past(),
  }));
  const snap = await alice.doc('users/alice/notifications/n1').get();
  assert.equal(snap.data().read, true);
});

test('2. devices collection: legacy 4-field and new 6-field payloads allowed; invalid status & cross-user denied', async () => {
  const alice = testEnv.authenticatedContext('alice').firestore();
  const bob = testEnv.authenticatedContext('bob').firestore();

  // Legacy 4-field write
  await assertSucceeds(alice.doc('users/alice/devices/dev_legacy').set({
    token: 'tok-12345',
    platform: 'android',
    appVersion: '9.0',
    updatedAt: past(),
  }));

  // New 6-field write with status and lastActiveAt
  await assertSucceeds(alice.doc('users/alice/devices/dev_v2').set({
    token: 'tok-67890',
    platform: 'android',
    appVersion: '9.0',
    status: 'ACTIVE',
    lastActiveAt: past(),
    updatedAt: past(),
  }));

  // Revoke allowed by owner
  await assertSucceeds(alice.doc('users/alice/devices/dev_v2').update({
    status: 'REVOKED',
    updatedAt: past(),
  }));

  // Invalid status denied
  await assertFails(alice.doc('users/alice/devices/dev_v2').update({
    status: 'UNKNOWN',
    updatedAt: past(),
  }));

  // Extra unallowed field denied
  await assertFails(alice.doc('users/alice/devices/dev_bad').set({
    token: 'tok-bad',
    platform: 'android',
    appVersion: '9.0',
    evil: true,
    updatedAt: past(),
  }));

  // Cross-user read/write denied
  await assertFails(bob.doc('users/alice/devices/dev_v2').get());
  await assertFails(bob.doc('users/alice/devices/dev_bob').set({
    token: 'tok-bob',
    platform: 'android',
    appVersion: '9.0',
    updatedAt: past(),
  }));
});

test('3. notification preferences: owner read/write strict allowlist, wrong id & cross-user denied', async () => {
  const alice = testEnv.authenticatedContext('alice').firestore();
  const bob = testEnv.authenticatedContext('bob').firestore();

  // Valid write
  await assertSucceeds(alice.doc('users/alice/preferences/notifications').set({
    ledgerUpdates: true,
    teamReminders: false,
    companyUpdates: true,
    hideAmountsOnLockScreen: true,
    updatedAt: past(),
  }));
  const snap = await alice.doc('users/alice/preferences/notifications').get();
  assert.equal(snap.data().hideAmountsOnLockScreen, true);
  assert.equal(snap.data().teamReminders, false);

  // Wrong preference doc ID denied
  await assertFails(alice.doc('users/alice/preferences/other').set({
    ledgerUpdates: true,
    teamReminders: true,
    companyUpdates: true,
    hideAmountsOnLockScreen: false,
    updatedAt: past(),
  }));

  // Extra field denied
  await assertFails(alice.doc('users/alice/preferences/notifications').set({
    ledgerUpdates: true,
    teamReminders: true,
    companyUpdates: true,
    hideAmountsOnLockScreen: false,
    muteCritical: true,
    updatedAt: past(),
  }));

  // Wrong type denied
  await assertFails(alice.doc('users/alice/preferences/notifications').set({
    ledgerUpdates: 'yes',
    teamReminders: true,
    companyUpdates: true,
    hideAmountsOnLockScreen: false,
    updatedAt: past(),
  }));

  // Cross-user read/write denied
  await assertFails(bob.doc('users/alice/preferences/notifications').get());
  await assertFails(bob.doc('users/alice/preferences/notifications').set({
    ledgerUpdates: false,
    teamReminders: false,
    companyUpdates: false,
    hideAmountsOnLockScreen: true,
    updatedAt: past(),
  }));
});
