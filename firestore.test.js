const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_123";
const BOB_UID = "bob_456";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function validReportPayload(uid = ALICE_UID, overrides = {}) {
  return {
    userId: uid,
    category: "CONNECTION",
    title: "Wireless handshake stalls",
    description: "Phone discovers the head unit over Wi-Fi Direct but stalls before Android Auto video starts.",
    deviceModel: "Google Pixel 8",
    androidVersion: "Android 14 (API 34)",
    appVersion: "1.3.0 (abc1234)",
    connectionSummary: "phase=ATTACHED link=WIRELESS wireless=CONNECTING",
    logExcerpt: "[car-session] hello answered: own\n[aa-probe] handshake timeout",
    status: "submitted",
    createdAt: new Date(Date.now() - 1000),
    ...overrides,
  };
}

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
  if (testEnv) {
    await testEnv.cleanup();
  }
});

beforeEach(async () => {
  if (testEnv) {
    await testEnv.clearFirestore();
  }
});

test("Unauthenticated user cannot read or write bug reports", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("bugReports").get()
  );
  await assertFails(
    unauthDb.collection("users").doc(ALICE_UID).collection("bugReports").doc("rep_1").set(validReportPayload())
  );
});

test("Authenticated owner can create, list, get, and delete own bug reports", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("bugReports");

  await assertSucceeds(col.doc("rep_1").set(validReportPayload()));
  await assertSucceeds(col.orderBy("createdAt", "desc").limit(30).get());
  await assertSucceeds(col.doc("rep_1").get());
  await assertSucceeds(col.doc("rep_1").delete());
});

test("Cross-user access is denied for get, list, create, and delete", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context.firestore().collection("users").doc(BOB_UID).collection("bugReports").doc("bob_rep").set(
      validReportPayload(BOB_UID)
    );
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobCol = aliceDb.collection("users").doc(BOB_UID).collection("bugReports");
  await assertFails(bobCol.get());
  await assertFails(bobCol.doc("bob_rep").get());
  await assertFails(bobCol.doc("bob_rep").delete());
  await assertFails(bobCol.doc("alice_forged").set(validReportPayload(ALICE_UID)));
});

test("Rejects updates, ghost fields, invalid category, future timestamps, and oversized payloads", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const col = aliceDb.collection("users").doc(ALICE_UID).collection("bugReports");

  await assertSucceeds(col.doc("rep_ok").set(validReportPayload()));

  // Updates are immutable
  await assertFails(col.doc("rep_ok").update({ title: "Edited" }));

  // Ghost field (@DocumentId 'id' or arbitrary field)
  await assertFails(col.doc("rep_ghost").set(validReportPayload(ALICE_UID, { id: "rep_ghost" })));
  await assertFails(col.doc("rep_admin").set(validReportPayload(ALICE_UID, { isAdmin: true })));

  // Invalid category or status
  await assertFails(col.doc("rep_cat").set(validReportPayload(ALICE_UID, { category: "HACK" })));
  await assertFails(col.doc("rep_status").set(validReportPayload(ALICE_UID, { status: "resolved" })));

  // Future timestamp rejected
  await assertFails(col.doc("rep_future").set(validReportPayload(ALICE_UID, { createdAt: new Date(Date.now() + 60000) })));

  // Too short title / description or oversized logExcerpt
  await assertFails(col.doc("rep_short").set(validReportPayload(ALICE_UID, { title: "ab" })));
  await assertFails(col.doc("rep_desc").set(validReportPayload(ALICE_UID, { description: "abc" })));
  await assertFails(col.doc("rep_big").set(validReportPayload(ALICE_UID, { logExcerpt: "x".repeat(64001) })));
});
