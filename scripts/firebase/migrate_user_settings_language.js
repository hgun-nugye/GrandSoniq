const fs = require("fs");
const path = require("path");
const admin = require("firebase-admin");

const isDryRun = process.argv.includes("--dry-run");
const customKeyArg = process.argv.slice(2).find((arg) => arg !== "--dry-run");
const VALID_LANGUAGES = new Set(["vi", "en"]);

function findServiceAccountPath() {
  if (customKeyArg) {
    const resolved = path.resolve(customKeyArg);
    if (!fs.existsSync(resolved)) {
      throw new Error(`Không tìm thấy file key tại: ${resolved}`);
    }
    return resolved;
  }

  const searchDirs = [__dirname, path.resolve(__dirname, "../..")];
  for (const dir of searchDirs) {
    const explicit = path.join(dir, "serviceAccountKey.json");
    if (fs.existsSync(explicit)) return explicit;

    const files = fs.readdirSync(dir);
    const adminSdkFile = files.find(
      (f) => f.endsWith(".json") && f.includes("firebase-adminsdk")
    );
    if (adminSdkFile) return path.join(dir, adminSdkFile);
  }

  throw new Error(
    "Chưa tìm thấy file Service Account JSON.\n" +
      `Hãy đặt serviceAccountKey.json vào ${__dirname}, hoặc chạy: node migrate_user_settings_language.js "<đường_dẫn_file.json>"`
  );
}

function normalizeLanguageCode(raw) {
  if (typeof raw !== "string") return "";
  const clean = raw.trim().toLowerCase();
  if (clean === "en" || clean.startsWith("en-") || clean.startsWith("en_")) {
    return "en";
  }
  if (clean === "vi" || clean.startsWith("vi-") || clean.startsWith("vi_")) {
    return "vi";
  }
  return "";
}

async function commitBatches(db, operations) {
  const BATCH_LIMIT = 400;
  for (let i = 0; i < operations.length; i += BATCH_LIMIT) {
    const chunk = operations.slice(i, i + BATCH_LIMIT);
    const batch = db.batch();
    for (const op of chunk) {
      batch.set(op.ref, op.data, { merge: true });
    }
    await batch.commit();
  }
}

async function migrate() {
  const keyPath = findServiceAccountPath();
  const serviceAccount = JSON.parse(fs.readFileSync(keyPath, "utf8"));
  if (serviceAccount.type !== "service_account") {
    throw new Error(`File ${keyPath} không phải Service Account Key.`);
  }

  admin.initializeApp({
    credential: admin.credential.cert(serviceAccount)
  });

  const db = admin.firestore();
  const FieldValue = admin.firestore.FieldValue;

  const [usersSnap, settingsSnap] = await Promise.all([
    db.collection("users").get(),
    db.collection("user_settings").get()
  ]);

  const settingsByUid = new Map();
  for (const doc of settingsSnap.docs) {
    settingsByUid.set(doc.id, doc.data() || {});
  }

  const operations = [];

  // 1. Bổ sung `language_code` cho các document `user_settings` đã tồn tại nhưng thiếu/sai chuẩn,
  // dùng `set(..., { merge: true })` để bảo toàn toàn bộ cài đặt cũ.
  for (const doc of settingsSnap.docs) {
    const data = doc.data() || {};
    const normalizedCurrent = normalizeLanguageCode(data.language_code);
    if (VALID_LANGUAGES.has(normalizedCurrent) && data.user_id === doc.id) {
      continue;
    }

    const fallbackFromLegacy = normalizeLanguageCode(data.languageCode);
    const resolvedLanguage = VALID_LANGUAGES.has(normalizedCurrent)
      ? normalizedCurrent
      : (VALID_LANGUAGES.has(fallbackFromLegacy) ? fallbackFromLegacy : "vi");

    const patch = {
      user_id: typeof data.user_id === "string" && data.user_id.trim() ? data.user_id.trim() : doc.id,
      language_code: resolvedLanguage,
      updated_at: FieldValue.serverTimestamp()
    };

    operations.push({
      ref: doc.ref,
      data: patch,
      summary: `user_settings/${doc.id} -> language_code=${resolvedLanguage}`
    });
  }

  // 2. Tạo bổ sung `user_settings/{uid}` cho user cũ chưa có document cài đặt (bảo toàn dữ liệu legacy nếu có).
  for (const userDoc of usersSnap.docs) {
    const uid = userDoc.id;
    if (settingsByUid.has(uid)) continue;

    const userData = userDoc.data() || {};
    const legacySettings = typeof userData.settings === "object" && userData.settings !== null
      ? userData.settings
      : {};
    const legacyNotif = typeof userData.notificationSettings === "object" && userData.notificationSettings !== null
      ? userData.notificationSettings
      : {};

    const resolvedLanguage =
      normalizeLanguageCode(legacySettings.language_code || legacySettings.languageCode) || "vi";

    const docData = {
      user_id: uid,
      language_code: resolvedLanguage,
      audio_quality: legacySettings.audio_quality || legacySettings.audioQuality || "high",
      wifi_only_download:
        legacySettings.wifi_only_download !== undefined
          ? Boolean(legacySettings.wifi_only_download)
          : (legacySettings.wifiOnlyDownload !== undefined ? Boolean(legacySettings.wifiOnlyDownload) : true),
      data_saver:
        legacySettings.data_saver !== undefined
          ? Boolean(legacySettings.data_saver)
          : Boolean(legacySettings.dataSaver),
      notif_account_security:
        legacySettings.notif_account_security !== undefined
          ? Boolean(legacySettings.notif_account_security)
          : (legacyNotif.accountSecurity !== undefined ? Boolean(legacyNotif.accountSecurity) : true),
      notif_new_releases:
        legacySettings.notif_new_releases !== undefined
          ? Boolean(legacySettings.notif_new_releases)
          : (legacyNotif.newReleases !== undefined ? Boolean(legacyNotif.newReleases) : true),
      notif_premium_updates:
        legacySettings.notif_premium_updates !== undefined
          ? Boolean(legacySettings.notif_premium_updates)
          : (legacyNotif.premiumUpdates !== undefined ? Boolean(legacyNotif.premiumUpdates) : true),
      notif_system_announcements:
        legacySettings.notif_system_announcements !== undefined
          ? Boolean(legacySettings.notif_system_announcements)
          : (legacyNotif.systemAnnouncements !== undefined ? Boolean(legacyNotif.systemAnnouncements) : true),
      updated_at: FieldValue.serverTimestamp()
    };

    operations.push({
      ref: db.collection("user_settings").doc(uid),
      data: docData,
      summary: `create user_settings/${uid} -> language_code=${resolvedLanguage}`
    });
  }

  console.log(`Tổng số user_settings hiện có: ${settingsSnap.size}`);
  console.log(`Tổng số users hiện có: ${usersSnap.size}`);
  console.log(`Số bản ghi cần cập nhật/bổ sung language_code: ${operations.length}`);

  if (operations.length > 0) {
    operations.slice(0, 20).forEach((op) => console.log(` - ${op.summary}`));
    if (operations.length > 20) {
      console.log(` ... và ${operations.length - 20} bản ghi khác.`);
    }
  }

  if (isDryRun) {
    console.log("[DRY-RUN] Chưa ghi thay đổi nào lên Firestore.");
    return;
  }

  if (operations.length > 0) {
    await commitBatches(db, operations);
  }
  console.log("Hoàn tất chuẩn hóa USER_SETTINGS.language_code.");
}

migrate().catch((err) => {
  console.error("Migration thất bại:", err);
  process.exit(1);
});
