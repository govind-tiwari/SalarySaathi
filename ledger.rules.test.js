const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");

const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

let testEnv;

before(async () => {
  const rules = fs.readFileSync("./firestore.rules", "utf8");
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules,
      host: emulatorHost,
      port: emulatorPort,
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  if (testEnv) await testEnv.clearFirestore();
});

const past = (msAgo = 5000) => new Date(Date.now() - msAgo);
const future = (msAhead = 86400000) => new Date(Date.now() + msAhead);

function makeRelData(overrides = {}) {
  return {
    ownerUid: "owner1",
    scopeType: "PERSONAL",
    ownerDisplayName: "Govind Tiwari",
    contactName: "Rahul Sharma",
    contactMobile: "9876543210",
    contactMobileNormalized: "9876543210",
    relationshipLabel: "PERSONAL",
    shareStatus: "PRIVATE",
    totalGivenPaise: 0,
    totalReceivedPaise: 0,
    netPaise: 0,
    entryCount: 0,
    createdAt: past(),
    updatedAt: past(),
    ...overrides,
  };
}

function makeAuditData(relationshipId, actorUid, action, summary) {
  return {
    relationshipId,
    actorUid,
    actorName: "Actor",
    action,
    summary,
    createdAt: past(),
  };
}

async function seedCompany(ownerUid, companyId) {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc(`users/${ownerUid}/companies/${companyId}`).set({
      userId: ownerUid,
      name: "Acme Co",
      managerUids: ["manager1"],
      memberUids: [ownerUid, "manager1", "staff1"],
    });
  });
}

test("1. createContact atomic batch succeeds for PERSONAL and COMPANY", async () => {
  await seedCompany("owner1", "comp1");
  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();

  // PERSONAL
  const b1 = owner.batch();
  b1.set(owner.doc("ledger_relationships/rel_p1"), makeRelData());
  b1.set(owner.doc("ledger_relationships/rel_p1/audit_events/aud_1"), makeAuditData("rel_p1", "owner1", "CONTACT_CREATED", "Added Rahul"));
  await assertSucceeds(b1.commit());

  // COMPANY
  const b2 = owner.batch();
  b2.set(owner.doc("ledger_relationships/rel_c1"), makeRelData({ scopeType: "COMPANY", companyId: "comp1", relationshipLabel: "CUSTOMER" }));
  b2.set(owner.doc("ledger_relationships/rel_c1/audit_events/aud_1"), makeAuditData("rel_c1", "owner1", "CONTACT_CREATED", "Added Rahul"));
  await assertSucceeds(b2.commit());

  // Manager / stranger cannot create COMPANY ledger
  const manager = testEnv.authenticatedContext("manager1", { email: "m@example.com", email_verified: true }).firestore();
  await assertFails(
    manager.doc("ledger_relationships/rel_mgr").set(
      makeRelData({ ownerUid: "manager1", scopeType: "COMPANY", companyId: "comp1", relationshipLabel: "CUSTOMER" })
    )
  );
  // Stranger cannot piggyback CONTACT_CREATED audit event onto owner's doc
  await assertFails(
    manager.doc("ledger_relationships/rel_p1/audit_events/aud_spoof").set(
      makeAuditData("rel_p1", "manager1", "CONTACT_CREATED", "Spoof")
    )
  );
});

test("2. list queries match LedgerRepository exactly; unfiltered list fails", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc("ledger_relationships/r_owned").set(makeRelData({ ownerUid: "owner1" }));
    await db.doc("ledger_relationships/r_shared").set(makeRelData({
      ownerUid: "owner2",
      shareStatus: "CONNECTED",
      linkedUid: "owner1",
      linkedEmail: "owner1@example.com",
    }));
    await db.doc("ledger_relationships/r_invited").set(makeRelData({
      ownerUid: "owner2",
      shareStatus: "INVITED",
      pendingEmail: "owner1@example.com",
    }));
    await db.doc("ledger_relationships/r_other").set(makeRelData({ ownerUid: "stranger" }));
  });

  const owner1 = testEnv.authenticatedContext("owner1", { email: "Owner1@Example.com", email_verified: true }).firestore();
  assert.equal((await assertSucceeds(owner1.collection("ledger_relationships").where("ownerUid", "==", "owner1").get())).size, 1);
  assert.equal((await assertSucceeds(owner1.collection("ledger_relationships").where("linkedUid", "==", "owner1").where("shareStatus", "==", "CONNECTED").get())).size, 1);
  assert.equal((await assertSucceeds(owner1.collection("ledger_relationships").where("pendingEmail", "==", "owner1@example.com").where("shareStatus", "==", "INVITED").get())).size, 1);
  await assertFails(owner1.collection("ledger_relationships").get());
});

test("3. addEntry + reverseEntry atomic transactions + immutability", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc("ledger_relationships/rel_1").set(makeRelData());
  });
  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  const relRef = owner.doc("ledger_relationships/rel_1");
  const entryRef = owner.doc("ledger_relationships/rel_1/entries/le_1");

  // addEntry
  const addBatch = owner.batch();
  addBatch.set(entryRef, {
    relationshipId: "rel_1",
    ownerUid: "owner1",
    entryType: "ENTRY",
    direction: "GIVEN",
    amountPaise: 500000,
    categoryId: "other",
    categoryName: "Other",
    date: "2026-12-25",
    createdByUid: "owner1",
    createdByName: "Govind",
    createdAt: past(),
  });
  addBatch.update(relRef, {
    totalGivenPaise: 500000,
    totalReceivedPaise: 0,
    netPaise: 500000,
    entryCount: 1,
    updatedAt: past(),
  });
  addBatch.set(owner.doc("ledger_relationships/rel_1/audit_events/aud_e1"), makeAuditData("rel_1", "owner1", "ENTRY_GIVEN", "Given ₹5,000"));
  await assertSucceeds(addBatch.commit());

  // observeEntries
  const snap = await assertSucceeds(owner.collection("ledger_relationships/rel_1/entries").orderBy("createdAt", "desc").get());
  assert.equal(snap.size, 1);

  // reverseEntry
  const revBatch = owner.batch();
  revBatch.set(owner.doc("ledger_relationships/rel_1/entries/rev_1"), {
    relationshipId: "rel_1",
    ownerUid: "owner1",
    entryType: "REVERSAL",
    direction: "RECEIVED",
    amountPaise: 500000,
    categoryId: "other",
    categoryName: "Other",
    date: "2026-12-25",
    createdByUid: "owner1",
    createdByName: "Govind",
    reversesEntryId: "le_1",
    reversalReason: "Entered wrong amount",
    createdAt: past(),
  });
  revBatch.update(entryRef, {
    reversedByEntryId: "rev_1",
    reversalReason: "Entered wrong amount",
    reversedAt: past(),
  });
  revBatch.update(relRef, {
    totalGivenPaise: 0,
    totalReceivedPaise: 0,
    netPaise: 0,
    entryCount: 2,
    updatedAt: past(),
  });
  revBatch.set(owner.doc("ledger_relationships/rel_1/audit_events/aud_r1"), makeAuditData("rel_1", "owner1", "ENTRY_REVERSED", "Reversed ₹5,000"));
  await assertSucceeds(revBatch.commit());

  await assertFails(entryRef.delete());
  await assertFails(entryRef.update({ amountPaise: 100 }));
});

test("4. invite code lifecycle: create -> lookup -> accept -> read entries -> disconnect -> revoke/re-invite", async () => {
  const createdAt = past(20000);
  const relBase = makeRelData({ createdAt, updatedAt: createdAt });
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc("ledger_relationships/r_code").set(relBase);
    await db.doc("ledger_relationships/r_code/entries/e1").set({
      relationshipId: "r_code", ownerUid: "owner1", entryType: "ENTRY", direction: "GIVEN",
      amountPaise: 100000, categoryId: "travel", categoryName: "Travel", date: "2026-12-25",
      createdByUid: "owner1", createdByName: "Govind", createdAt,
    });
  });

  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  const rec = testEnv.authenticatedContext("rec1", { email: "rec1@example.com", email_verified: true }).firestore();

  // createInviteCode
  const invBatch = owner.batch();
  invBatch.set(owner.doc("ledger_invites/CODE234567"), {
    inviteCode: "CODE234567", ownerUid: "owner1", relationshipId: "r_code",
    ownerDisplayName: "Govind Tiwari", contactName: "Rahul Sharma", scopeType: "PERSONAL",
    status: "OPEN", expiresAt: future(), createdAt: past(), updatedAt: past(),
  });
  invBatch.update(owner.doc("ledger_relationships/r_code"), {
    shareStatus: "INVITED", activeInviteCode: "CODE234567", updatedAt: past(),
  });
  invBatch.set(owner.doc("ledger_relationships/r_code/audit_events/aud_inv"), makeAuditData("r_code", "owner1", "SHARE_INVITE_CREATED", "Created code"));
  await assertSucceeds(invBatch.commit());

  // lookup works, global list fails, entries blocked before accept
  await assertSucceeds(rec.doc("ledger_invites/CODE234567").get());
  await assertFails(rec.collection("ledger_invites").where("ownerUid", "==", "owner1").get());
  await assertFails(rec.collection("ledger_relationships/r_code/entries").get());

  // acceptInviteCode (use set() on rel to represent FieldValue.delete() removing activeInviteCode)
  const accBatch = rec.batch();
  accBatch.update(rec.doc("ledger_invites/CODE234567"), {
    status: "CLAIMED", claimedByUid: "rec1", claimedAt: past(), updatedAt: past(),
  });
  accBatch.set(rec.doc("ledger_relationships/r_code"), {
    ...relBase,
    shareStatus: "CONNECTED",
    linkedUid: "rec1",
    linkedEmail: "rec1@example.com",
    linkedAt: past(),
    updatedAt: past(),
  });
  accBatch.set(rec.doc("ledger_relationships/r_code/audit_events/aud_acc"), makeAuditData("r_code", "rec1", "SHARE_ACCEPTED", "Accepted"));
  await assertSucceeds(accBatch.commit());

  // Connected recipient can read entries, cannot edit/delete
  await assertSucceeds(rec.collection("ledger_relationships/r_code/entries").get());
  await assertFails(rec.doc("ledger_relationships/r_code/entries/e1").update({ amountPaise: 999 }));
  await assertFails(rec.doc("ledger_relationships/r_code/entries/e1").delete());

  // disconnectSharedLedger
  const discBatch = rec.batch();
  discBatch.update(rec.doc("ledger_relationships/r_code"), { shareStatus: "REVOKED", updatedAt: past() });
  discBatch.set(rec.doc("ledger_relationships/r_code/audit_events/aud_disc"), makeAuditData("r_code", "rec1", "SHARE_DISCONNECTED", "Disconnected"));
  await assertSucceeds(discBatch.commit());

  // After disconnect, entries are blocked again
  await assertFails(rec.collection("ledger_relationships/r_code/entries").get());

  // Owner re-invites after REVOKED (clears linkedUid/linkedEmail/linkedAt via set())
  const reInvBatch = owner.batch();
  reInvBatch.set(owner.doc("ledger_invites/CODE888999"), {
    inviteCode: "CODE888999", ownerUid: "owner1", relationshipId: "r_code",
    ownerDisplayName: "Govind Tiwari", contactName: "Rahul Sharma", scopeType: "PERSONAL",
    status: "OPEN", expiresAt: future(), createdAt: past(), updatedAt: past(),
  });
  reInvBatch.set(owner.doc("ledger_relationships/r_code"), {
    ...relBase,
    shareStatus: "INVITED",
    activeInviteCode: "CODE888999",
    updatedAt: past(),
  });
  reInvBatch.set(owner.doc("ledger_relationships/r_code/audit_events/aud_reinv"), makeAuditData("r_code", "owner1", "SHARE_INVITE_CREATED", "Re-invited"));
  await assertSucceeds(reInvBatch.commit());

  // Owner cancels invite
  const cancelBatch = owner.batch();
  cancelBatch.update(owner.doc("ledger_invites/CODE888999"), { status: "REVOKED", updatedAt: past() });
  cancelBatch.set(owner.doc("ledger_relationships/r_code"), {
    ...relBase,
    shareStatus: "PRIVATE",
    updatedAt: past(),
  });
  cancelBatch.set(owner.doc("ledger_relationships/r_code/audit_events/aud_cancel"), makeAuditData("r_code", "owner1", "SHARE_CANCELLED", "Cancelled"));
  await assertSucceeds(cancelBatch.commit());
});

test("5. email invite flow: send -> preview (no entries) -> accept -> revoke, and decline", async () => {
  const createdAt = past(20000);
  const relBase = makeRelData({ createdAt, updatedAt: createdAt });
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc("ledger_relationships/r_email").set(relBase);
    await db.doc("ledger_relationships/r_email/entries/e1").set({
      relationshipId: "r_email", ownerUid: "owner1", entryType: "ENTRY", direction: "GIVEN",
      amountPaise: 200000, categoryId: "food", categoryName: "Food", date: "2026-12-25",
      createdByUid: "owner1", createdByName: "Govind", createdAt,
    });
    await db.doc("ledger_relationships/r_decl").set(relBase);
  });

  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  const kiran = testEnv.authenticatedContext("kiran", { email: "kiran@example.com", email_verified: true }).firestore();
  const unverified = testEnv.authenticatedContext("kiran", { email: "kiran@example.com", email_verified: false }).firestore();

  // sendEmailInvite on both
  for (const id of ["r_email", "r_decl"]) {
    const b = owner.batch();
    b.update(owner.doc(`ledger_relationships/${id}`), { shareStatus: "INVITED", pendingEmail: "kiran@example.com", updatedAt: past() });
    b.set(owner.doc(`ledger_relationships/${id}/audit_events/a_send`), makeAuditData(id, "owner1", "SHARE_EMAIL_INVITED", "Sent"));
    await assertSucceeds(b.commit());
  }

  // Unverified denied
  await assertFails(unverified.doc("ledger_relationships/r_email").get());
  await assertFails(unverified.collection("ledger_relationships").where("pendingEmail", "==", "kiran@example.com").where("shareStatus", "==", "INVITED").get());

  // Verified previews metadata but NOT entries
  await assertSucceeds(kiran.doc("ledger_relationships/r_email").get());
  await assertFails(kiran.collection("ledger_relationships/r_email/entries").get());

  // acceptEmailInvite
  const accB = kiran.batch();
  accB.set(kiran.doc("ledger_relationships/r_email"), {
    ...relBase,
    shareStatus: "CONNECTED",
    linkedUid: "kiran",
    linkedEmail: "kiran@example.com",
    linkedAt: past(),
    updatedAt: past(),
  });
  accB.set(kiran.doc("ledger_relationships/r_email/audit_events/a_acc"), makeAuditData("r_email", "kiran", "SHARE_ACCEPTED", "Accepted"));
  await assertSucceeds(accB.commit());
  await assertSucceeds(kiran.collection("ledger_relationships/r_email/entries").get());

  // owner revokes active share
  const revB = owner.batch();
  revB.update(owner.doc("ledger_relationships/r_email"), { shareStatus: "REVOKED", updatedAt: past() });
  revB.set(owner.doc("ledger_relationships/r_email/audit_events/a_rev"), makeAuditData("r_email", "owner1", "SHARE_REVOKED", "Revoked"));
  await assertSucceeds(revB.commit());
  await assertFails(kiran.collection("ledger_relationships/r_email/entries").get());

  // declineEmailInvite
  const declB = kiran.batch();
  declB.set(kiran.doc("ledger_relationships/r_decl"), {
    ...relBase,
    shareStatus: "PRIVATE",
    updatedAt: past(),
  });
  declB.set(kiran.doc("ledger_relationships/r_decl/audit_events/a_decl"), makeAuditData("r_decl", "kiran", "SHARE_DECLINED", "Declined"));
  await assertSucceeds(declB.commit());

  // deleteEmptyContact works on PRIVATE + entryCount == 0; fails when entryCount > 0
  await assertSucceeds(owner.doc("ledger_relationships/r_decl").delete());
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    await ctx.firestore().doc("ledger_relationships/r_nonempty").set(makeRelData({ entryCount: 1, totalGivenPaise: 100, netPaise: 100 }));
  });
  await assertFails(owner.doc("ledger_relationships/r_nonempty").delete());
});

test("6. custom categories personal & company scoped", async () => {
  await seedCompany("owner1", "comp1");
  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  const stranger = testEnv.authenticatedContext("stranger", { email: "s@example.com", email_verified: true }).firestore();

  await assertSucceeds(owner.doc("users/owner1/ledger_categories/stationery").set({
    ownerUid: "owner1", scopeType: "PERSONAL", name: "Stationery", slug: "stationery", createdAt: past(),
  }));
  await assertFails(stranger.collection("users/owner1/ledger_categories").get());

  await assertSucceeds(owner.doc("users/owner1/companies/comp1/ledger_categories/delivery").set({
    ownerUid: "owner1", scopeType: "COMPANY", companyId: "comp1", name: "Delivery", slug: "delivery", createdAt: past(),
  }));
  await assertFails(stranger.collection("users/owner1/companies/comp1/ledger_categories").get());
});

test("7. feature preferences strict schema & payroll ledgerSettlement locking", async () => {
  await seedCompany("owner1", "comp1");
  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  const stranger = testEnv.authenticatedContext("stranger", { email: "s@example.com", email_verified: true }).firestore();

  // Feature preferences allow owner boolean toggle only
  await assertSucceeds(owner.doc("users/owner1/preferences/features").set({
    sharedLedgerEnabled: true,
    updatedAt: past(),
  }));
  await assertFails(owner.doc("users/owner1/preferences/features").set({
    sharedLedgerEnabled: "yes",
    updatedAt: past(),
  }));
  await assertFails(owner.doc("users/owner1/preferences/features").set({
    sharedLedgerEnabled: false,
    extraField: 123,
    updatedAt: past(),
  }));
  await assertFails(stranger.doc("users/owner1/preferences/features").get());
  await assertFails(stranger.doc("users/owner1/preferences/features").set({
    sharedLedgerEnabled: true,
    updatedAt: past(),
  }));

  // Payroll record with ledgerSettlement allowed on PENDING and locked on APPROVED -> PAID
  const prPath = "users/owner1/companies/comp1/payroll_records/2026-12_emp1";
  const basePayroll = {
    userId: "owner1",
    companyId: "comp1",
    periodKey: "2026-12",
    employeeId: "emp1",
    employeeName: "Ramesh",
    employeeCode: "EMP-1",
    employmentType: "DAILY",
    payableDays: 1,
    baseEarnings: 1000,
    overtimeEarnings: 0,
    bonusAmount: 0,
    incentiveAmount: 0,
    otherAdditions: 0,
    grossEarnings: 1000,
    reimbursements: 0,
    advanceRecovery: 0,
    loanRecovery: 0,
    epfDeduction: 0,
    otherDeductions: 0,
    previousPeriodAdjustment: 0,
    ledgerSettlement: 600,
    ledgerSettlementAllocations: { rel_c1: 60000 },
    netPayable: 1600,
    carryForwardBalance: 0,
    paymentStatus: "PENDING",
    payslipGenerated: false,
    whatsappStatus: "NOT_SENT",
    createdAt: past(),
    updatedAt: past(),
  };
  await assertSucceeds(owner.doc(prPath).set(basePayroll));
  await assertSucceeds(owner.doc(prPath).update({
    ledgerSettlement: -600,
    ledgerSettlementAllocations: { rel_c1: -60000 },
    netPayable: 400,
    updatedAt: past(),
  }));
  await assertSucceeds(owner.doc(prPath).update({
    paymentStatus: "APPROVED",
    updatedAt: past(),
  }));
  // Mutating ledgerSettlement after APPROVED must fail
  await assertFails(owner.doc(prPath).update({
    ledgerSettlement: 0,
    updatedAt: past(),
  }));
});

test("8. owner can link COMPANY ledger to active company member matching employeeId; PERSONAL and invalid links denied", async () => {
  await seedCompany("owner1", "comp1");
  const createdAt = past(20000);
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.doc("users/owner1/companies/comp1/members/staff1").set({
      memberUid: "staff1",
      userId: "owner1",
      companyId: "comp1",
      role: "STAFF",
      status: "ACTIVE",
      employeeId: "emp1",
      displayName: "Ramesh",
      email: "ramesh@example.com",
    });
    await db.doc("ledger_relationships/rel_co").set(
      makeRelData({ scopeType: "COMPANY", companyId: "comp1", relationshipLabel: "EMPLOYEE", createdAt, updatedAt: createdAt })
    );
    await db.doc("ledger_relationships/rel_co/entries/e1").set({
      relationshipId: "rel_co",
      ownerUid: "owner1",
      entryType: "ENTRY",
      direction: "GIVEN",
      amountPaise: 60000,
      categoryId: "advance",
      categoryName: "Advance",
      date: "2026-12-25",
      createdByUid: "owner1",
      createdByName: "Acme Co",
      createdAt,
    });
    await db.doc("ledger_relationships/rel_personal").set(
      makeRelData({ scopeType: "PERSONAL", createdAt, updatedAt: createdAt })
    );
  });

  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  const staff = testEnv.authenticatedContext("staff1", { email: "ramesh@example.com", email_verified: true }).firestore();

  // Before linking, staff cannot read COMPANY ledger or entries
  await assertFails(staff.doc("ledger_relationships/rel_co").get());
  await assertFails(staff.collection("ledger_relationships/rel_co/entries").get());

  // Cannot direct-link a PERSONAL ledger without recipient consent
  await assertFails(owner.doc("ledger_relationships/rel_personal").update({
    shareStatus: "CONNECTED",
    linkedUid: "staff1",
    linkedEmployeeId: "emp1",
    linkedAt: past(),
    updatedAt: past(),
  }));

  // Cannot direct-link a COMPANY ledger to a non-member
  await assertFails(owner.doc("ledger_relationships/rel_co").update({
    shareStatus: "CONNECTED",
    linkedUid: "stranger1",
    linkedEmployeeId: "emp1",
    linkedAt: past(),
    updatedAt: past(),
  }));

  // Cannot direct-link a COMPANY ledger with mismatched employeeId
  await assertFails(owner.doc("ledger_relationships/rel_co").update({
    shareStatus: "CONNECTED",
    linkedUid: "staff1",
    linkedEmployeeId: "emp_other",
    linkedAt: past(),
    updatedAt: past(),
  }));

  // Valid link to ACTIVE member matching employeeId succeeds atomically with EMPLOYEE_LINKED audit event
  const linkBatch = owner.batch();
  linkBatch.update(owner.doc("ledger_relationships/rel_co"), {
    shareStatus: "CONNECTED",
    linkedUid: "staff1",
    linkedEmail: "ramesh@example.com",
    linkedEmployeeId: "emp1",
    linkedAt: past(),
    updatedAt: past(),
  });
  linkBatch.set(
    owner.doc("ledger_relationships/rel_co/audit_events/aud_link"),
    makeAuditData("rel_co", "owner1", "EMPLOYEE_LINKED", "Linked Ramesh")
  );
  await assertSucceeds(linkBatch.commit());

  // Linked staff can list/read relationship and entries, but cannot edit/delete entries
  assert.equal((await assertSucceeds(
    staff.collection("ledger_relationships")
      .where("linkedUid", "==", "staff1")
      .where("shareStatus", "==", "CONNECTED")
      .get()
  )).size, 1);
  assert.equal((await assertSucceeds(staff.collection("ledger_relationships/rel_co/entries").get())).size, 1);
  await assertFails(staff.doc("ledger_relationships/rel_co/entries/e1").update({ amountPaise: 100 }));
  await assertFails(staff.doc("ledger_relationships/rel_co/entries/e1").delete());

  // Owner revoking access blocks staff immediately (set() models FieldValue.delete() removing linkedUid/linkedEmail/linkedAt)
  await assertSucceeds(owner.doc("ledger_relationships/rel_co").set(
    makeRelData({
      scopeType: "COMPANY",
      companyId: "comp1",
      relationshipLabel: "EMPLOYEE",
      linkedEmployeeId: "emp1",
      shareStatus: "REVOKED",
      createdAt,
      updatedAt: past(),
    })
  ));
  await assertFails(staff.collection("ledger_relationships/rel_co/entries").get());
});

