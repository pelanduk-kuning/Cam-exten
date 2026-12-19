const {
  initializeTestEnvironment,
  assertFails,
  assertSucceeds,
} = require("@firebase/rules-unit-testing");
const { test, before, after, beforeEach } = require("node:test");
const fs = require("node:fs");

let testEnv;
const PROJECT_ID = process.env.GCP_PROJECT || "demo-no-project";
const ALICE_UID = "alice_google_123";
const BOB_UID = "bob_google_456";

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

function buildValidProfilePayload(uid, email, overrides = {}) {
  const now = new Date(Date.now() - 2000);
  return {
    uid,
    email,
    displayName: "Pengguna Google",
    photoUrl: "https://lh3.googleusercontent.com/a/example",
    authProvider: "google.com",
    registrationStatus: "ACTIVE",
    loginCount: 1,
    createdAt: now,
    lastLoginAt: now,
    ...overrides,
  };
}

test("Unauthenticated user: cannot read, list, create, or update /users", async () => {
  const unauthDb = testEnv.unauthenticatedContext().firestore();
  await assertFails(unauthDb.collection("users").doc(ALICE_UID).get());
  await assertFails(unauthDb.collection("users").get());
  await assertFails(
    unauthDb
      .collection("users")
      .doc(ALICE_UID)
      .set(buildValidProfilePayload(ALICE_UID, "alice@gmail.com"))
  );
});

test("Authenticated owner: valid Google registration create & partial login update succeed", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdTime = new Date(Date.now() - 10000);

  // Mirror GoogleRegistrationRepository create payload (NO @DocumentId `id` key)
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .set(
        buildValidProfilePayload(ALICE_UID, "alice@gmail.com", {
          createdAt: createdTime,
          lastLoginAt: createdTime,
        })
      )
  );

  // Read own profile
  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).get());

  // Mirror GoogleRegistrationRepository returning-user partial update
  await assertSucceeds(
    aliceDb.collection("users").doc(ALICE_UID).update({
      email: "alice@gmail.com",
      displayName: "Alice Updated",
      registrationStatus: "COMPLETED",
      loginCount: 2,
      lastLoginAt: new Date(Date.now() - 1000),
    })
  );

  // Scoped list query matching allow list rule succeeds; unfiltered fails
  await assertSucceeds(
    aliceDb.collection("users").where("uid", "==", ALICE_UID).get()
  );
  await assertFails(aliceDb.collection("users").get());
});

test("Authenticated owner: optional photoUrl omitted succeeds on create", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const payload = buildValidProfilePayload(ALICE_UID, "alice@gmail.com");
  delete payload.photoUrl;

  await assertSucceeds(aliceDb.collection("users").doc(ALICE_UID).set(payload));
});

test("Security bounds: blocks shadow fields, @DocumentId 'id', immutable createdAt mutation, and future timestamp", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const createdTime = new Date(Date.now() - 10000);

  // Reject ghost/role escalation field
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .set(
        buildValidProfilePayload(ALICE_UID, "alice@gmail.com", {
          role: "admin",
        })
      )
  );

  // Reject forbidden 'id' field when @DocumentId is used
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .set(
        buildValidProfilePayload(ALICE_UID, "alice@gmail.com", {
          id: ALICE_UID,
        })
      )
  );

  // Reject tampered future timestamp
  await assertFails(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .set(
        buildValidProfilePayload(ALICE_UID, "alice@gmail.com", {
          createdAt: new Date(Date.now() + 60000),
        })
      )
  );

  // Create valid doc first, then verify createdAt & uid immutability on update
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .set(
        buildValidProfilePayload(ALICE_UID, "alice@gmail.com", {
          createdAt: createdTime,
          lastLoginAt: createdTime,
        })
      )
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      createdAt: new Date(Date.now() - 500),
      lastLoginAt: new Date(Date.now() - 500),
    })
  );

  await assertFails(
    aliceDb.collection("users").doc(ALICE_UID).update({
      uid: BOB_UID,
      lastLoginAt: new Date(Date.now() - 500),
    })
  );
});

test("Cross-user PII isolation: Alice cannot read, create, update, or delete Bob's profile", async () => {
  await testEnv.withSecurityRulesDisabled(async (context) => {
    await context
      .firestore()
      .collection("users")
      .doc(BOB_UID)
      .set(buildValidProfilePayload(BOB_UID, "bob@gmail.com"));
  });

  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  await assertFails(aliceDb.collection("users").doc(BOB_UID).get());
  await assertFails(
    aliceDb.collection("users").where("uid", "==", BOB_UID).get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .update({ displayName: "Hijacked" })
  );
  await assertFails(aliceDb.collection("users").doc(BOB_UID).delete());
});

function buildValidMapPinPayload(uid, overrides = {}) {
  return {
    uid,
    title: "Lokasi Inspeksi Menara A",
    note: "Foto otomatis tergeotag dari CameraX",
    latitude: -6.2088,
    longitude: 106.8456,
    accuracyMeters: 12.5,
    source: "CAMERA_GEOTAG",
    captureUri: "content://media/external/images/media/101",
    createdAt: new Date(Date.now() - 2000),
    ...overrides,
  };
}

test("Map pins: authenticated owner can create, list, update note, and delete own pins", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const pinRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("map_pins")
    .doc("pin_001");

  await assertSucceeds(pinRef.set(buildValidMapPinPayload(ALICE_UID)));
  await assertSucceeds(
    aliceDb
      .collection("users")
      .doc(ALICE_UID)
      .collection("map_pins")
      .orderBy("createdAt", "desc")
      .get()
  );
  await assertSucceeds(
    pinRef.update({ title: "Menara A - Terverifikasi", note: "Kondisi aman" })
  );
  await assertSucceeds(pinRef.delete());
});

test("Map pins: blocks invalid coordinates, shadow fields, and cross-user access", async () => {
  const aliceDb = testEnv.authenticatedContext(ALICE_UID).firestore();
  const bobDb = testEnv.authenticatedContext(BOB_UID).firestore();
  const alicePinRef = aliceDb
    .collection("users")
    .doc(ALICE_UID)
    .collection("map_pins")
    .doc("pin_bad");

  // Out-of-range latitude must fail
  await assertFails(
    alicePinRef.set(buildValidMapPinPayload(ALICE_UID, { latitude: 120.5 }))
  );

  // Forbidden 'id' or unknown field must fail
  await assertFails(
    alicePinRef.set(buildValidMapPinPayload(ALICE_UID, { id: "pin_bad" }))
  );

  // Create valid pin for Bob, ensure Alice cannot read or delete Bob's pins
  await assertSucceeds(
    bobDb
      .collection("users")
      .doc(BOB_UID)
      .collection("map_pins")
      .doc("bob_pin_1")
      .set(buildValidMapPinPayload(BOB_UID))
  );

  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("map_pins")
      .doc("bob_pin_1")
      .get()
  );
  await assertFails(
    aliceDb.collection("users").doc(BOB_UID).collection("map_pins").get()
  );
  await assertFails(
    aliceDb
      .collection("users")
      .doc(BOB_UID)
      .collection("map_pins")
      .doc("bob_pin_1")
      .delete()
  );
});
