const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_uid_001";
const BOB_UID = "bob_uid_002";
const CHARLIE_UID = "charlie_uid_003";

const [emulatorHost, emulatorPortStr] = (process.env.FIRESTORE_EMULATOR_HOST || "127.0.0.1:8085").split(":");
const emulatorPort = parseInt(emulatorPortStr, 10);

function pastDate(offsetMs = 2000) {
  return new Date(Date.now() - offsetMs);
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

test("Unauthenticated requests are denied across all collections", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("user_handles").doc("exy_alice").get());
  await assertFails(unauthDb.collection("group_invites").doc("EXY123").get());
  await assertFails(unauthDb.collection("conversations").where("memberUids", "array-contains", ALICE_UID).get());
  await assertFails(
    unauthDb.collection("conversations").doc("conv_1").collection("messages").get()
  );
});

test("User profile enforces strict PII isolation and owner-only CRUD", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).set({
      userId: ALICE_UID,
      handle: "exy_alice1",
      displayName: "Alice",
      email: "alice@example.com",
      fcmToken: "fcm_token_abc",
      notificationsEnabled: true,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Bob cannot read or update Alice's PII profile
  await assertFails(bobDb.collection("users").doc(ALICE_UID).get());
  await assertFails(
    bobDb.collection("users").doc(ALICE_UID).update({
      displayName: "Hacked",
      updatedAt: pastDate(500),
    })
  );

  // Alice can update her Telegram-style profile (username, bio, showEmail) and FCM token,
  // but cannot mutate createdAt or immutable exynos handle
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      displayName: "Alice Dev",
      username: "alice_dev",
      bio: "Hemat kuota selalu",
      showEmail: false,
      fcmToken: "fcm_token_xyz",
      notificationsEnabled: false,
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      username: "Bad Name!",
      updatedAt: pastDate(500),
    })
  );
  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      handle: "exy_other",
      updatedAt: pastDate(500),
    })
  );

  // Alice reserves her @alice_dev handle; Bob cannot hijack it
  await assertSucceeds(
    aliceDb.collection("user_handles").doc("alice_dev").set({
      userId: ALICE_UID,
      handle: "alice_dev",
      displayName: "Alice Dev",
      updatedAt: pastDate(400),
    })
  );
  await assertFails(
    bobDb.collection("user_handles").doc("alice_dev").set({
      userId: BOB_UID,
      handle: "alice_dev",
      displayName: "Bob Hijack",
      updatedAt: pastDate(300),
    })
  );

  // Ghost field rejected
  await assertFails(
    bobDb.collection("users").doc(BOB_UID).set({
      userId: BOB_UID,
      handle: "exy_bob001",
      displayName: "Bob",
      notificationsEnabled: true,
      isAdmin: true,
      createdAt: now,
      updatedAt: now,
    })
  );
});

test("User handles allow exact get lookup only and block list scraping", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const now = pastDate();

  await assertSucceeds(
    aliceDb.collection("user_handles").doc("exy_alice1").set({
      userId: ALICE_UID,
      handle: "exy_alice1",
      displayName: "Alice",
      updatedAt: now,
    })
  );

  await assertSucceeds(bobDb.collection("user_handles").doc("exy_alice1").get());
  await assertFails(bobDb.collection("user_handles").get());
  await assertFails(
    bobDb.collection("user_handles").doc("exy_alice1").update({
      displayName: "Hijacked",
      updatedAt: pastDate(500),
    })
  );
});

test("Conversations enforce membership scoping, invite-code join, and creator/member actions", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);

  // Alice creates a GROUP conversation and its invite code
  await assertSucceeds(
    aliceDb.collection("conversations").doc("grp_exynos").set({
      type: "GROUP",
      title: "Exynos Devs",
      description: "Low-data chat room",
      creatorId: ALICE_UID,
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      inviteCode: "EXY777",
      lastMessageText: "Grup dibuat",
      lastMessageSenderId: ALICE_UID,
      lastMessageType: "SYSTEM",
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  await assertSucceeds(
    aliceDb.collection("group_invites").doc("EXY777").set({
      inviteCode: "EXY777",
      conversationId: "grp_exynos",
      groupName: "Exynos Devs",
      creatorId: ALICE_UID,
      createdAt: now,
    })
  );

  // Unfiltered conversation list query must fail
  await assertFails(aliceDb.collection("conversations").get());

  // Filtered memberUids query succeeds for Alice
  await assertSucceeds(
    aliceDb.collection("conversations").where("memberUids", "array-contains", ALICE_UID).get()
  );

  // Bob is not a member yet so he cannot get existing conversation or join without invite code
  await assertSucceeds(bobDb.collection("conversations").doc("dm_nonexistent").get());
  await assertFails(bobDb.collection("conversations").doc("grp_exynos").get());
  await assertFails(
    bobDb.collection("conversations").doc("grp_exynos").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastJoinCode: "WRONG1",
      updatedAt: pastDate(1000),
    })
  );

  // Bob looks up invite code and joins with matching inviteCode
  await assertSucceeds(bobDb.collection("group_invites").doc("EXY777").get());
  await assertSucceeds(
    bobDb.collection("conversations").doc("grp_exynos").update({
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastJoinCode: "EXY777",
      updatedAt: pastDate(1000),
    })
  );

  // Now Bob can read the conversation
  await assertSucceeds(bobDb.collection("conversations").doc("grp_exynos").get());

  // Charlie still cannot read
  await assertFails(charlieDb.collection("conversations").doc("grp_exynos").get());

  // Bob can leave the group (non-creator)
  await assertSucceeds(
    bobDb.collection("conversations").doc("grp_exynos").update({
      memberUids: [ALICE_UID],
      memberNames: { [ALICE_UID]: "Alice" },
      updatedAt: pastDate(500),
    })
  );
});

test("Messages enforce parent conversation membership, valid image bounds, and immutability", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const charlieDb = testEnv.authenticatedContext(CHARLIE_UID).firestore();
  const now = pastDate(5000);

  await assertSucceeds(
    aliceDb.collection("conversations").doc("dm_ab").set({
      type: "DIRECT",
      title: "Alice & Bob",
      creatorId: ALICE_UID,
      memberUids: [ALICE_UID, BOB_UID],
      memberNames: { [ALICE_UID]: "Alice", [BOB_UID]: "Bob" },
      lastMessageText: "",
      lastMessageSenderId: ALICE_UID,
      lastMessageType: "TEXT",
      lastMessageAt: now,
      createdAt: now,
      updatedAt: now,
    })
  );

  // Text message succeeds
  await assertSucceeds(
    aliceDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_1").set({
      conversationId: "dm_ab",
      senderId: ALICE_UID,
      senderName: "Alice",
      type: "TEXT",
      text: "Halo, hemat kuota!",
      createdAt: pastDate(1000),
    })
  );

  // Compressed WebP image message succeeds
  await assertSucceeds(
    bobDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_2").set({
      conversationId: "dm_ab",
      senderId: BOB_UID,
      senderName: "Bob",
      type: "IMAGE",
      text: "Foto kompresi",
      imageData: "UklGRiIAAABXRUJQVlA4IBYAAAAwAQCdASoBAAEADsD+JaQAA3AAAAAA",
      imageWidth: 480,
      imageHeight: 360,
      originalBytes: 1200000,
      compressedBytes: 24500,
      createdAt: pastDate(500),
    })
  );

  // Oversized imageData (>350000 chars) is rejected
  await assertFails(
    bobDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_big").set({
      conversationId: "dm_ab",
      senderId: BOB_UID,
      senderName: "Bob",
      type: "IMAGE",
      text: "",
      imageData: "A".repeat(350001),
      imageWidth: 4000,
      imageHeight: 3000,
      originalBytes: 5000000,
      compressedBytes: 350001,
      createdAt: pastDate(400),
    })
  );

  // Non-member Charlie cannot read or send messages
  await assertFails(
    charlieDb.collection("conversations").doc("dm_ab").collection("messages").get()
  );
  await assertFails(
    charlieDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_3").set({
      conversationId: "dm_ab",
      senderId: CHARLIE_UID,
      senderName: "Charlie",
      type: "TEXT",
      text: "Intruder",
      createdAt: pastDate(300),
    })
  );

  // Reply & downloadedBy relay payload succeeds
  await assertSucceeds(
    aliceDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_reply").set({
      conversationId: "dm_ab",
      senderId: ALICE_UID,
      senderName: "Alice",
      type: "TEXT",
      text: "Siap dicatat",
      replyToId: "msg_1",
      replyToSender: "Alice",
      replyToText: "Halo, hemat kuota!",
      downloadedBy: [ALICE_UID],
      reactions: {},
      createdAt: pastDate(250),
    })
  );

  // Content edit is forbidden, but member can ack download / add reaction, and recipient can delete after download
  await assertFails(
    aliceDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_1").update({
      text: "Edited",
    })
  );
  await assertSucceeds(
    bobDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_reply").update({
      downloadedBy: [ALICE_UID, BOB_UID],
      reactions: { [BOB_UID]: "❤️" },
    })
  );
  // Non-member Charlie still cannot delete Alice's message
  await assertFails(
    charlieDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_1").delete()
  );
  // Recipient Bob deletes message from server relay once downloaded locally
  await assertSucceeds(
    bobDb.collection("conversations").doc("dm_ab").collection("messages").doc("msg_1").delete()
  );
});
