const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_123";
const BOB_UID = "bob_user_456";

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

const pastDate = (offsetMs = 2000) => new Date(Date.now() - offsetMs);

test("Unauthenticated user cannot read or write any collection", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  const now = pastDate();

  await assertFails(unauthDb.collection(`users/${ALICE_UID}/events`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/tasks`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/notes`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/places`).get());
  await assertFails(unauthDb.collection(`users/${ALICE_UID}/links`).get());

  await assertFails(
    unauthDb.collection(`users/${ALICE_UID}/tasks`).doc("t1").set({
      userId: ALICE_UID,
      title: "Unauthorized task",
      completed: false,
      priority: "MEDIUM",
      syncSource: "LOCAL",
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("ScheduleEvent: valid create, partial update, location attach, list, and security bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);
  const start = Date.now() + 3600_000;
  const end = start + 3600_000;

  // Create valid event matching Kotlin payload (no @DocumentId `id` key)
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/events`).doc("evt_1").set({
      userId: ALICE_UID,
      title: "企画レビュー会議",
      description: "Q1ロードマップ確認",
      startEpochMillis: start,
      endEpochMillis: end,
      allDay: false,
      colorKey: "INDIGO",
      syncSource: "GWS_CALENDAR",
      gwsEventId: "gcal_abc123",
      gwsCalendarId: "primary",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Attach map location via partial update
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/events`).doc("evt_1").update({
      locationName: "東京駅 丸の内北口",
      locationAddress: "東京都千代田区丸の内1丁目",
      latitude: 35.6812,
      longitude: 139.7671,
      placeId: "place_tokyo_1",
      updatedAt: pastDate(1000),
    })
  );

  // List own events succeeds
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/events`).get());

  // Reject ghost field shadow update
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/events`).doc("evt_1").update({
      isAdmin: true,
      updatedAt: pastDate(500),
    })
  );

  // Reject @DocumentId `id` field in create payload
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/events`).doc("evt_2").set({
      id: "evt_2",
      userId: ALICE_UID,
      title: "Invalid ID payload",
      startEpochMillis: start,
      endEpochMillis: end,
      allDay: false,
      colorKey: "INDIGO",
      syncSource: "LOCAL",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Reject future timestamp
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/events`).doc("evt_3").set({
      userId: ALICE_UID,
      title: "Future timestamp",
      startEpochMillis: start,
      endEpochMillis: end,
      allDay: false,
      colorKey: "INDIGO",
      syncSource: "LOCAL",
      createdAt: new Date(Date.now() + 60000),
      updatedAt: new Date(Date.now() + 60000),
    })
  );

  // Reject immutable createdAt modification
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/events`).doc("evt_1").update({
      createdAt: pastDate(500),
      updatedAt: pastDate(500),
    })
  );

  // Reject cross-user read and write
  await assertFails(bobDb.collection(`users/${ALICE_UID}/events`).doc("evt_1").get());
  await assertFails(bobDb.collection(`users/${ALICE_UID}/events`).get());
  await assertFails(
    bobDb.collection(`users/${ALICE_UID}/events`).doc("evt_1").update({
      title: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("TaskItem: valid create, completion toggle, partial edit, and bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_1").set({
      userId: ALICE_UID,
      title: "資料作成とメモ整理",
      notes: "会議前に確認する",
      completed: false,
      priority: "HIGH",
      dueEpochMillis: Date.now() + 86400_000,
      syncSource: "GWS_TASKS",
      gwsTaskId: "gtask_001",
      gwsTaskListId: "@default",
      gwsTaskListTitle: "マイタスク",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_1").update({
      completed: true,
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/tasks`).get());

  // Invalid priority rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/tasks`).doc("task_bad").set({
      userId: ALICE_UID,
      title: "Bad priority",
      completed: false,
      priority: "URGENT",
      syncSource: "LOCAL",
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("NoteItem: valid create, pin toggle, Drive sync update, and tag bounds", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/notes`).doc("note_1").set({
      userId: ALICE_UID,
      title: "プロジェクト議事録",
      content: "・スケジュール統合\n・GWS双方向同期",
      pinned: true,
      colorKey: "AMBER",
      tags: ["仕事", "議事録"],
      syncSource: "GWS_DRIVE",
      gwsFileId: "drive_file_123",
      gwsMimeType: "text/plain",
      createdAt: created,
      updatedAt: created,
    })
  );

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/notes`).doc("note_1").update({
      pinned: false,
      updatedAt: pastDate(1000),
    })
  );

  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/notes`).get());

  // Reject > 10 tags
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/notes`).doc("note_bad_tags").set({
      userId: ALICE_UID,
      title: "Too many tags",
      content: "Body",
      pinned: false,
      colorKey: "IVORY",
      tags: ["1", "2", "3", "4", "5", "6", "7", "8", "9", "10", "11"],
      syncSource: "LOCAL",
      createdAt: created,
      updatedAt: created,
    })
  );
});

test("SavedPlace & EntityLink: valid create, update, cross-linking, self-link block, and delete", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const created = pastDate(10000);

  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/places`).doc("place_1").set({
      userId: ALICE_UID,
      name: "渋谷スクランブルスクエア",
      address: "東京都渋谷区渋谷2-24-12",
      latitude: 35.6584,
      longitude: 139.7022,
      category: "MEETING",
      memo: "15階カフェで打ち合わせ",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Invalid latitude out of range rejected
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/places`).doc("place_bad").set({
      userId: ALICE_UID,
      name: "Invalid",
      address: "Nowhere",
      latitude: 120.0,
      longitude: 139.0,
      category: "CUSTOM",
      createdAt: created,
      updatedAt: created,
    })
  );

  // Valid link between Task and Note
  await assertSucceeds(
    aliceDb.collection(`users/${ALICE_UID}/links`).doc("NOTE_note_1__TASK_task_1").set({
      userId: ALICE_UID,
      sourceType: "NOTE",
      sourceId: "note_1",
      targetType: "TASK",
      targetId: "task_1",
      createdAt: created,
    })
  );

  // Reject self-link
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/links`).doc("TASK_task_1__TASK_task_1").set({
      userId: ALICE_UID,
      sourceType: "TASK",
      sourceId: "task_1",
      targetType: "TASK",
      targetId: "task_1",
      createdAt: created,
    })
  );

  // Reject updating immutable link
  await assertFails(
    aliceDb.collection(`users/${ALICE_UID}/links`).doc("NOTE_note_1__TASK_task_1").update({
      targetId: "task_2",
    })
  );

  // Cross-user delete blocked; owner delete succeeds
  await assertFails(bobDb.collection(`users/${ALICE_UID}/links`).doc("NOTE_note_1__TASK_task_1").delete());
  await assertSucceeds(aliceDb.collection(`users/${ALICE_UID}/links`).doc("NOTE_note_1__TASK_task_1").delete());
});
