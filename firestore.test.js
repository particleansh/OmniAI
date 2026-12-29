const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_user_1";
const BOB_UID = "bob_user_2";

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

function validConversation(userId, now = new Date(Date.now() - 1000)) {
  return {
    userId,
    title: "Learn Jetpack Compose",
    modelName: "gemini-4-hydrogen",
    personaName: "Omni Assistant",
    lastPreview: "Start with composables and state hoisting.",
    messageCount: 2,
    createdAt: now,
    updatedAt: now,
  };
}

function validPrompt(userId, now = new Date(Date.now() - 1000)) {
  return {
    userId,
    title: "Hinglish Explainer",
    promptText: "Explain this concept in simple Hinglish with examples.",
    category: "Study",
    systemInstruction: "Be friendly and concise.",
    createdAt: now,
    updatedAt: now,
  };
}

test("Unauthenticated users cannot read or write any collection", async () => {
  const unauth = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("conversations").get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1").set(validConversation(ALICE_UID))
  );
  await assertFails(unauth.collection("users").doc(ALICE_UID).collection("prompts").get());
  await assertFails(
    unauth.collection("users").doc(ALICE_UID).collection("prompts").doc("prompt_1").set(validPrompt(ALICE_UID))
  );
});

test("Owner can create, read, list, update, and delete conversations", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_1");

  await assertSucceeds(convRef.set(validConversation(ALICE_UID)));
  await assertSucceeds(convRef.get());
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).collection("conversations").get());

  // Partial update preserves immutable userId & createdAt
  await assertSucceeds(
    convRef.update({
      lastPreview: "Updated preview text",
      messageCount: 4,
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject ghost field on create
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_ghost").set({
      ...validConversation(ALICE_UID),
      isAdmin: true,
    })
  );

  // Reject @DocumentId 'id' written to document body
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_with_id").set({
      id: "conv_with_id",
      ...validConversation(ALICE_UID),
    })
  );

  // Reject future timestamp
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_future").set(
      validConversation(ALICE_UID, new Date(Date.now() + 60000))
    )
  );

  // Reject immutable createdAt modification
  await assertFails(
    convRef.update({
      createdAt: new Date(Date.now() - 200),
      updatedAt: new Date(Date.now() - 200),
    })
  );

  await assertSucceeds(convRef.delete());
});

test("Messages enforce parent conversation gate and immutable turns", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const convRef = alice.collection("users").doc(ALICE_UID).collection("conversations").doc("conv_msg");
  const msgRef = convRef.collection("messages").doc("msg_1");

  // Orphaned message without parent conversation must fail
  await assertFails(
    msgRef.set({
      userId: ALICE_UID,
      role: "user",
      text: "Hello AI",
      createdAt: new Date(Date.now() - 1000),
    })
  );

  await assertSucceeds(convRef.set(validConversation(ALICE_UID)));

  // Create valid user & model turns (optional fields omitted or present)
  await assertSucceeds(
    msgRef.set({
      userId: ALICE_UID,
      role: "user",
      text: "Hello AI",
      hasAttachment: true,
      createdAt: new Date(Date.now() - 900),
    })
  );
  await assertSucceeds(
    convRef.collection("messages").doc("msg_2").set({
      userId: ALICE_UID,
      role: "model",
      text: "Namaste! How can I help you today?",
      modelUsed: "gemini-4-hydrogen",
      hasAttachment: false,
      createdAt: new Date(Date.now() - 800),
    })
  );

  // Reject invalid role
  await assertFails(
    convRef.collection("messages").doc("msg_bad").set({
      userId: ALICE_UID,
      role: "system",
      text: "Spoofed role",
      createdAt: new Date(Date.now() - 700),
    })
  );

  // Updates to historical messages are denied
  await assertFails(msgRef.update({ text: "Tampered" }));

  // Owner can list and delete messages
  await assertSucceeds(convRef.collection("messages").get());
  await assertSucceeds(msgRef.delete());
});

test("Cross-user access is strictly denied for conversations, messages, and prompts", async () => {
  await testEnv.withSecurityRulesDisabled(async (ctx) => {
    const db = ctx.firestore();
    await db.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").set(validConversation(BOB_UID));
    await db.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").collection("messages").doc("bob_msg").set({
      userId: BOB_UID,
      role: "user",
      text: "Private message",
      createdAt: new Date(Date.now() - 1000),
    });
    await db.collection("users").doc(BOB_UID).collection("prompts").doc("bob_prompt").set(validPrompt(BOB_UID));
  });

  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(alice.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").get());
  await assertFails(alice.collection("users").doc(BOB_UID).collection("conversations").get());
  await assertFails(
    alice.collection("users").doc(BOB_UID).collection("conversations").doc("bob_conv").collection("messages").get()
  );
  await assertFails(alice.collection("users").doc(BOB_UID).collection("prompts").doc("bob_prompt").get());
  await assertFails(alice.collection("users").doc(BOB_UID).collection("prompts").get());
});

test("Saved prompts enforce valid category allowlist and partial updates", async () => {
  const alice = testEnv.authenticatedContext(ALICE_UID).firestore();
  const promptRef = alice.collection("users").doc(ALICE_UID).collection("prompts").doc("p_1");

  await assertSucceeds(promptRef.set(validPrompt(ALICE_UID)));
  await assertSucceeds(alice.collection("users").doc(ALICE_UID).collection("prompts").get());

  // Partial update without optional systemInstruction
  await assertSucceeds(
    promptRef.update({
      title: "Updated Hinglish Explainer",
      category: "Translation",
      updatedAt: new Date(Date.now() - 500),
    })
  );

  // Reject invalid category
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("prompts").doc("p_bad").set({
      ...validPrompt(ALICE_UID),
      category: "Hacking",
    })
  );

  // Reject mismatched userId inside document
  await assertFails(
    alice.collection("users").doc(ALICE_UID).collection("prompts").doc("p_spoof").set(validPrompt(BOB_UID))
  );

  await assertSucceeds(promptRef.delete());
});
