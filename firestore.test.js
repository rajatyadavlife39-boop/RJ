const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_rj_123";
const BOB_UID = "bob_rj_456";

const [emulatorHost, emulatorPortStr] = (
  process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085"
).split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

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

test("Unauthenticated user cannot read or write any RJ Assistant data", async () => {
  const db = testEnv.unauthenticatedContext().firestore();
  const now = new Date(Date.now() - 1000);

  await assertFails(db.collection("users").doc(ALICE_UID).get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("memories").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("reminders").get());
  await assertFails(db.collection("users").doc(ALICE_UID).collection("messages").get());
  await assertFails(
    db.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1").set({
      userId: ALICE_UID,
      title: "Bijli bill",
      completed: false,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("UserProfile create, update, and cross-user denial", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      displayName: "Rajat",
      preferredLanguage: "HINGLISH",
      voiceEnabled: true,
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "HINDI",
      voiceEnabled: false,
      updatedAt: now,
    })
  );

  // Reject immutable createdAt tamper & ghost fields & invalid enum
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: now,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      isAdmin: true,
      updatedAt: now,
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      preferredLanguage: "FRENCH",
      updatedAt: now,
    })
  );
  // Reject cross-user read/write
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(bobDb.collection("users").doc(ALICE_UID).update({ displayName: "Hack", updatedAt: now }));
  // Reject top-level user list
  await assertFails(aliceDb.collection("users").get());
});

test("Memories CRUD, validation bounds, and ownership isolation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").set({
      userId: ALICE_UID,
      category: "LANGUAGE",
      key: "Pasandida Bhasha",
      value: "Hinglish mein chhote jawab",
      createdAt: past,
      updatedAt: past,
    })
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").orderBy("updatedAt", "desc").get()
  );

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").update({
      value: "Hindi mein jawab",
      updatedAt: now,
    })
  );

  // Reject future timestamp, extra @DocumentId field, and invalid category
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_future").set({
      userId: ALICE_UID,
      category: "HABIT",
      key: "Coffee",
      value: "Morning",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_id").set({
      id: "mem_id",
      userId: ALICE_UID,
      category: "HABIT",
      key: "Tea",
      value: "Evening",
      createdAt: past,
      updatedAt: past,
    })
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").get()
  );
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).collection("memories").doc("mem_1").delete()
  );
});

test("Reminders CRUD with optional fields and partial completion toggle", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const past = new Date(Date.now() - 5000);
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1").set({
      userId: ALICE_UID,
      title: "Bijli bill bharna hai",
      dueText: "Kal shaam 5 baje",
      completed: false,
      createdAt: past,
      updatedAt: past,
    })
  );

  // Toggle completed via partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_1").update({
      completed: true,
      updatedAt: now,
    })
  );

  // Empty list succeeds for owner
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").orderBy("createdAt", "desc").get()
  );

  // Reject wrong userId inside payload
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("reminders").doc("rem_bad").set({
      userId: BOB_UID,
      title: "Spoof",
      completed: false,
      createdAt: past,
      updatedAt: past,
    })
  );
});

test("Chat messages immutable create, list, delete, and sourceUrls validation", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const now = new Date(Date.now() - 1000);

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").set({
      userId: ALICE_UID,
      role: "ASSISTANT",
      text: "Aaj Mausam saaf hai.",
      language: "HINGLISH",
      actionSummary: "Google Search se jankari li",
      sourceTitle: "Google Search",
      sourceUrls: ["https://example.com/weather"],
      safetyFlag: false,
      createdAt: now,
    })
  );

  // Updates to messages are forbidden
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").update({
      text: "Tampered text",
    })
  );

  // Delete allowed for owner
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_1").delete()
  );

  // Reject more than 8 sourceUrls
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).collection("messages").doc("msg_2").set({
      userId: ALICE_UID,
      role: "ASSISTANT",
      text: "Too many sources",
      sourceUrls: ["1", "2", "3", "4", "5", "6", "7", "8", "9"],
      safetyFlag: false,
      createdAt: now,
    })
  );
});
