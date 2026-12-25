import { test, before, after, beforeEach } from "node:test";
import assert from "node:assert/strict";
import fs from "node:fs";
import {
  initializeTestEnvironment,
  assertSucceeds,
  assertFails,
} from "@firebase/rules-unit-testing";
import { doc, getDoc, setDoc, updateDoc, deleteDoc, collection, getDocs, query, where, Timestamp } from "firebase/firestore";

const PROJECT_ID = "salarysaathi-ledger-rules-test";
let testEnv;

before(async () => {
  testEnv = await initializeTestEnvironment({
    projectId: PROJECT_ID,
    firestore: {
      rules: fs.readFileSync("./firestore.rules", "utf8"),
    },
  });
});

after(async () => {
  if (testEnv) await testEnv.cleanup();
});

beforeEach(async () => {
  await testEnv.clearFirestore();
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await setDoc(doc(db, "users/owner1/companies/comp1"), {
      ownerId: "owner1",
      name: "Acme Co",
      managerUids: ["manager1"],
      staffUids: ["staff1"],
    });
    await setDoc(doc(db, "users/owner1/companies/comp2"), {
      ownerId: "owner1",
      name: "Other Co",
      managerUids: [],
      staffUids: [],
    });
    await setDoc(doc(db, "ledger_relationships/rel_priv"), {
      ownerUid: "owner1",
      scopeType: "COMPANY",
      companyId: "comp1",
      ownerDisplayName: "Acme Co",
      contactName: "Rahul",
      contactMobile: "9876543210",
      contactMobileNormalized: "9876543210",
      relationshipLabel: "CUSTOMER",
      shareStatus: "PRIVATE",
      totalGivenPaise: 500000,
      totalReceivedPaise: 0,
      netPaise: 500000,
      entryCount: 1,
    });
    await setDoc(doc(db, "ledger_relationships/rel_priv/entries/e1"), {
      relationshipId: "rel_priv",
      ownerUid: "owner1",
      entryType: "ENTRY",
      direction: "GIVEN",
      amountPaise: 500000,
      categoryId: "other",
      categoryName: "Other",
      date: "2026-12-25",
      createdByUid: "owner1",
      createdByName: "Owner",
    });
    await setDoc(doc(db, "ledger_relationships/rel_invited"), {
      ownerUid: "owner1",
      scopeType: "PERSONAL",
      ownerDisplayName: "Govind",
      contactName: "Kiran",
      contactMobile: "9111111111",
      contactMobileNormalized: "9111111111",
      pendingEmail: "kiran@example.com",
      relationshipLabel: "PERSONAL",
      shareStatus: "INVITED",
      totalGivenPaise: 200000,
      totalReceivedPaise: 0,
      netPaise: 200000,
      entryCount: 1,
    });
    await setDoc(doc(db, "ledger_relationships/rel_invited/entries/e1"), {
      relationshipId: "rel_invited",
      ownerUid: "owner1",
      entryType: "ENTRY",
      direction: "GIVEN",
      amountPaise: 200000,
      categoryId: "travel",
      categoryName: "Travel",
      date: "2026-12-25",
      createdByUid: "owner1",
      createdByName: "Govind",
    });
    await setDoc(doc(db, "ledger_relationships/rel_connected"), {
      ownerUid: "owner1",
      scopeType: "PERSONAL",
      ownerDisplayName: "Govind",
      contactName: "Sita",
      contactMobile: "9222222222",
      contactMobileNormalized: "9222222222",
      linkedUid: "sita_uid",
      linkedEmail: "sita@example.com",
      relationshipLabel: "PERSONAL",
      shareStatus: "CONNECTED",
      totalGivenPaise: 300000,
      totalReceivedPaise: 0,
      netPaise: 300000,
      entryCount: 1,
    });
    await setDoc(doc(db, "ledger_relationships/rel_connected/entries/e1"), {
      relationshipId: "rel_connected",
      ownerUid: "owner1",
      entryType: "ENTRY",
      direction: "GIVEN",
      amountPaise: 300000,
      categoryId: "food",
      categoryName: "Food",
      date: "2026-12-25",
      createdByUid: "owner1",
      createdByName: "Govind",
    });
    await setDoc(doc(db, "ledger_invites/CODE123456"), {
      inviteCode: "CODE123456",
      ownerUid: "owner1",
      relationshipId: "rel_invited",
      ownerDisplayName: "Govind",
      contactName: "Kiran",
      scopeType: "PERSONAL",
      status: "OPEN",
      expiresAt: Timestamp.fromMillis(Date.now() + 86400000),
    });
  });
});

test("unlinked stranger and manager/staff cannot read owner company ledger", async () => {
  const stranger = testEnv.authenticatedContext("stranger", { email: "s@example.com", email_verified: true }).firestore();
  const manager = testEnv.authenticatedContext("manager1", { email: "m@example.com", email_verified: true }).firestore();
  await assertFails(getDoc(doc(stranger, "ledger_relationships/rel_priv")));
  await assertFails(getDoc(doc(stranger, "ledger_relationships/rel_priv/entries/e1")));
  await assertFails(getDoc(doc(manager, "ledger_relationships/rel_priv")));
  await assertFails(setDoc(doc(manager, "ledger_relationships/new_comp_rel"), {
    ownerUid: "manager1",
    scopeType: "COMPANY",
    companyId: "comp1",
    ownerDisplayName: "Manager",
    contactName: "X",
    contactMobile: "9000000000",
    contactMobileNormalized: "9000000000",
    relationshipLabel: "OTHER",
    shareStatus: "PRIVATE",
    totalGivenPaise: 0,
    totalReceivedPaise: 0,
    netPaise: 0,
    entryCount: 0,
  }));
});

test("unverified email cannot read pending invite or entries", async () => {
  const unverified = testEnv.authenticatedContext("kiran_uid", { email: "kiran@example.com", email_verified: false }).firestore();
  await assertFails(getDoc(doc(unverified, "ledger_relationships/rel_invited")));
  await assertFails(getDoc(doc(unverified, "ledger_relationships/rel_invited/entries/e1")));
});

test("verified email can preview invite metadata but CANNOT read entries before accepting", async () => {
  const kiran = testEnv.authenticatedContext("kiran_uid", { email: "kiran@example.com", email_verified: true }).firestore();
  await assertSucceeds(getDoc(doc(kiran, "ledger_relationships/rel_invited")));
  await assertFails(getDoc(doc(kiran, "ledger_relationships/rel_invited/entries/e1")));
});

test("connected recipient can read ONLY their relationship and entries, never write or delete", async () => {
  const sita = testEnv.authenticatedContext("sita_uid", { email: "sita@example.com", email_verified: true }).firestore();
  await assertSucceeds(getDoc(doc(sita, "ledger_relationships/rel_connected")));
  await assertSucceeds(getDoc(doc(sita, "ledger_relationships/rel_connected/entries/e1")));
  await assertFails(getDoc(doc(sita, "ledger_relationships/rel_priv")));
  await assertFails(deleteDoc(doc(sita, "ledger_relationships/rel_connected/entries/e1")));
  await assertFails(updateDoc(doc(sita, "ledger_relationships/rel_connected/entries/e1"), { amountPaise: 100 }));
});

test("owner cannot hard-delete or edit financial amount on existing entry", async () => {
  const owner = testEnv.authenticatedContext("owner1", { email: "o@example.com", email_verified: true }).firestore();
  await assertFails(deleteDoc(doc(owner, "ledger_relationships/rel_priv/entries/e1")));
  await assertFails(updateDoc(doc(owner, "ledger_relationships/rel_priv/entries/e1"), { amountPaise: 999 }));
});

test("ledger_invites cannot be listed globally; single get works", async () => {
  const user = testEnv.authenticatedContext("someone", { email: "x@example.com", email_verified: true }).firestore();
  await assertFails(getDocs(query(collection(user, "ledger_invites"), where("ownerUid", "==", "owner1"))));
  await assertSucceeds(getDoc(doc(user, "ledger_invites/CODE123456")));
});
