import { initializeApp } from "firebase-admin/app";
import { getFirestore, FieldValue, Timestamp } from "firebase-admin/firestore";
import { getMessaging } from "firebase-admin/messaging";
import { onCall, HttpsError } from "firebase-functions/v2/https";
import { onSchedule } from "firebase-functions/v2/scheduler";

initializeApp();
const db = getFirestore();

function requireAdmin(request: { auth?: { token: Record<string, unknown> } | null }) {
  if (!request.auth || request.auth.token.admin !== true) {
    throw new HttpsError("permission-denied", "Admin access is required.");
  }
}

function validInstallationId(value: unknown): value is string {
  return typeof value === "string" &&
    /^[0-9a-f]{8}-[0-9a-f]{4}-[1-8][0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/i.test(value);
}
function validVersion(value: unknown): value is string {
  return typeof value === "string" && value.length > 0 && value.length <= 32 &&
    /^[0-9A-Za-z.+_-]+$/.test(value);
}

// Opt-in only: anonymous installation ID, app version and Android API level.
// No patient names, profiles, medication, diagnoses, measurements or GPS.
export const recordInstallHeartbeat = onCall(
  { enforceAppCheck: true, region: "asia-southeast1" },
  async (request) => {
    const { installationId, appVersion, androidSdk } = request.data ?? {};
    if (!validInstallationId(installationId) || !validVersion(appVersion) ||
        !Number.isInteger(androidSdk) || androidSdk < 26 || androidSdk > 100) {
      throw new HttpsError("invalid-argument", "Invalid anonymous analytics payload.");
    }
    await db.collection("analyticsInstallations").doc(installationId).set({
      appVersion, androidSdk,
      lastSeenAt: FieldValue.serverTimestamp(),
      updatedAt: FieldValue.serverTimestamp()
    }, { merge: true });
    return { accepted: true };
  }
);

export const deleteAnalyticsInstallation = onCall(
  { enforceAppCheck: true, region: "asia-southeast1" },
  async (request) => {
    const { installationId } = request.data ?? {};
    if (!validInstallationId(installationId)) {
      throw new HttpsError("invalid-argument", "Invalid installation ID.");
    }
    await db.collection("analyticsInstallations").doc(installationId).delete();
    return { deleted: true };
  }
);

export const registerDevice = onCall(
  { enforceAppCheck: true, region: "asia-southeast1" },
  async (request) => {
    const { installationId, fcmToken, appVersion } = request.data ?? {};
    if (!validInstallationId(installationId) || typeof fcmToken !== "string" ||
        fcmToken.length < 40 || fcmToken.length > 4096 || !validVersion(appVersion)) {
      throw new HttpsError("invalid-argument", "Invalid notification registration.");
    }
    await db.collection("deviceRegistrations").doc(installationId).set({
      fcmToken, appVersion, notificationsEnabled: true,
      updatedAt: FieldValue.serverTimestamp()
    }, { merge: true });
    return { registered: true };
  }
);

export const unregisterDevice = onCall(
  { enforceAppCheck: true, region: "asia-southeast1" },
  async (request) => {
    const { installationId } = request.data ?? {};
    if (!validInstallationId(installationId)) {
      throw new HttpsError("invalid-argument", "Invalid installation ID.");
    }
    await db.collection("deviceRegistrations").doc(installationId).delete();
    return { unregistered: true };
  }
);

export const sendBroadcast = onCall(
  { enforceAppCheck: true, region: "asia-southeast1", timeoutSeconds: 120 },
  async (request) => {
    requireAdmin(request);
    const { title, body, category, targetVersion } = request.data ?? {};
    if (typeof title !== "string" || title.trim().length < 3 || title.length > 90 ||
        typeof body !== "string" || body.trim().length < 5 || body.length > 1200 ||
        !["release", "announcement", "maintenance", "technical", "security"].includes(category)) {
      throw new HttpsError("invalid-argument", "Please provide a valid title, message and category.");
    }
    if (targetVersion != null && !validVersion(targetVersion)) {
      throw new HttpsError("invalid-argument", "Invalid target app version.");
    }
    const messageRef = db.collection("broadcasts").doc();
    await messageRef.set({
      title: title.trim(), body: body.trim(), category,
      targetVersion: targetVersion ?? "all",
      status: "published", createdAt: FieldValue.serverTimestamp(),
      createdBy: request.auth!.uid
    });

    const registrations = await db.collection("deviceRegistrations")
      .where("notificationsEnabled", "==", true).get();
    const eligible = registrations.docs.filter(doc =>
      !targetVersion || doc.get("appVersion") === targetVersion
    );
    const tokens = eligible.map(doc => doc.get("fcmToken") as string).filter(Boolean);
    let sent = 0;
    let failed = 0;
    for (let offset = 0; offset < tokens.length; offset += 500) {
      const response = await getMessaging().sendEachForMulticast({
        tokens: tokens.slice(offset, offset + 500),
        data: { messageId: messageRef.id, title: title.trim(), body: body.trim(), category },
        android: { priority: "high" }
      });
      sent += response.successCount;
      failed += response.failureCount;
    }
    await db.collection("adminAudit").add({
      action: "sendBroadcast", messageId: messageRef.id, category,
      targetVersion: targetVersion ?? "all", recipientCount: tokens.length,
      sent, failed, adminUid: request.auth!.uid,
      createdAt: FieldValue.serverTimestamp()
    });
    return { messageId: messageRef.id, recipients: tokens.length, sent, failed };
  }
);

export const getAdminAnalytics = onCall(
  { enforceAppCheck: true, region: "asia-southeast1", timeoutSeconds: 120 },
  async (request) => {
    requireAdmin(request);
    const now = Date.now();
    const windows = {
      day: now - 24 * 60 * 60 * 1000,
      week: now - 7 * 24 * 60 * 60 * 1000,
      month: now - 30 * 24 * 60 * 60 * 1000
    };
    const snapshot = await db.collection("analyticsInstallations").get();
    const active = (cutoff: number) => snapshot.docs.filter(doc => {
      const last = doc.get("lastSeenAt") as Timestamp | undefined;
      return !!last && last.toMillis() >= cutoff;
    });
    const active30 = active(windows.month);
    const versions: Record<string, number> = {};
    for (const doc of active30) {
      const version = String(doc.get("appVersion") ?? "unknown");
      versions[version] = (versions[version] ?? 0) + 1;
    }
    return {
      optedInInstallations: snapshot.size,
      active24h: active(windows.day).length,
      active7d: active(windows.week).length,
      active30d: active30.length,
      versions
    };
  }
);

export const snapshotDailyAnalytics = onSchedule(
  { schedule: "15 0 * * *", timeZone: "Asia/Kuala_Lumpur", region: "asia-southeast1" },
  async () => {
    const snapshot = await db.collection("analyticsInstallations").get();
    const versions: Record<string, number> = {};
    for (const doc of snapshot.docs) {
      const version = String(doc.get("appVersion") ?? "unknown");
      versions[version] = (versions[version] ?? 0) + 1;
    }
    await db.collection("analyticsDaily").doc(new Date().toISOString().slice(0, 10)).set({
      optedInInstallations: snapshot.size, versions,
      createdAt: FieldValue.serverTimestamp()
    });
  }
);

// Admin-only broadcast history. Return a minimal safe projection; never expose tokens or device IDs.
export const getBroadcastHistory = onCall(
  { enforceAppCheck: true, region: "asia-southeast1" },
  async (request) => {
    requireAdmin(request);
    const snapshot = await db.collection("broadcasts")
      .orderBy("createdAt", "desc").limit(50).get();
    return {
      items: snapshot.docs.map(doc => {
        const data = doc.data();
        const createdAt = data.createdAt as Timestamp | undefined;
        return {
          id: doc.id,
          title: String(data.title ?? ""),
          body: String(data.body ?? ""),
          category: String(data.category ?? "announcement"),
          targetVersion: String(data.targetVersion ?? "all"),
          status: String(data.status ?? "published"),
          createdAt: createdAt?.toDate().toISOString() ?? null
        };
      })
    };
  }
);
