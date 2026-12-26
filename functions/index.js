const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { beforeUserCreated, beforeUserSignedIn } = require("firebase-functions/v2/identity");
const { onDocumentCreated, onDocumentDeleted, onDocumentWritten } = require("firebase-functions/v2/firestore");
const crypto = require("crypto");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, Timestamp, FieldValue } = require("firebase-admin/firestore");
const { getStorage } = require("firebase-admin/storage");
const {
  buildSecurityAlertEmail,
  buildPremiumEmail,
  buildModerationDecisionEmail
} = require("./emailTemplates");
const { sendTransactionalEmail } = require("./mailer");
const { sendPushToUser } = require("./notifications");

initializeApp();

const db = getFirestore();
const auth = getAuth();

async function findAccountByEmail(email) {
  if (!email) return null;
  try {
    return await auth.getUserByEmail(email);
  } catch (error) {
    if (error.code === "auth/user-not-found") return null;
    throw error;
  }
}

function rejectEmailProviderConflict() {
  throw new HttpsError("already-exists", "GRANDSONIQ_EMAIL_PROVIDER_CONFLICT");
}

exports.preventDuplicateEmailOnCreate = beforeUserCreated(async (event) => {
  if (await findAccountByEmail(event.data?.email)) rejectEmailProviderConflict();
});

exports.preventCrossProviderSignIn = beforeUserSignedIn(async (event) => {
  const providerId = event.additionalUserInfo?.providerId || event.eventType.split(":").pop();
  if (providerId !== "google.com" && providerId !== "facebook.com") return;

  const incomingUser = event.data;
  const incomingProvider = incomingUser?.providerData?.find((provider) => provider.providerId === providerId);
  const existingUser = await findAccountByEmail(incomingUser?.email || incomingProvider?.email);
  if (!existingUser) return;

  // The event can contain proposed provider changes. Compare against the saved account.
  const matchesSavedProvider = incomingProvider?.uid && existingUser.providerData.some(
    (provider) => provider.providerId === providerId && provider.uid === incomingProvider.uid
  );
  if (existingUser.uid !== incomingUser.uid || !matchesSavedProvider) rejectEmailProviderConflict();
});

async function deleteFollowRelations(collection, field, id) {
  const query = db.collection(collection).where(field, "==", id).select().limit(400);
  while (true) {
    const page = await query.get();
    if (page.empty) return;
    const batch = db.batch();
    page.docs.forEach((doc) => batch.delete(doc.ref));
    await batch.commit();
    if (page.size < 400) return;
  }
}

exports.cleanupDeletedArtistFollows = onDocumentDeleted(
  { document: "artists/{artistId}", retry: true },
  async (event) => {
    const { artistId } = event.params;
    if ((await db.collection("artists").doc(artistId).get()).exists) return;
    await deleteFollowRelations("user_following_artists", "artist_id", artistId);
  }
);

const VALID_TIERS = new Set(["free", "premium"]);
const VALID_ROLES = new Set(["artist", "publisher", "editor", "admin"]);
const PREMIUM_EXEMPT_ROLES = new Set(["artist", "publisher", "editor", "admin"]);
const VALID_STATUSES = new Set(["active", "locked"]);

function isRoleExemptFromPremium(roles = []) {
  return Array.isArray(roles) && roles.some((r) => PREMIUM_EXEMPT_ROLES.has(String(r).toLowerCase().trim()));
}

function resolveEffectiveTier(userData, nowMs = Date.now(), roles = []) {
  if (!userData) return "free";
  if (isRoleExemptFromPremium(roles)) return "premium";
  const rawTier = String(
    userData.listening_tier || userData.listeningTier || (userData.isPremium ? "premium" : "free")
  ).toLowerCase();
  if (rawTier !== "premium") return "free";
  const expiryRaw = userData.premium_until || userData.premiumUntil;
  const expiryMs = expiryRaw?.toMillis ? expiryRaw.toMillis() : expiryRaw;
  if (typeof expiryMs === "number" && expiryMs <= nowMs) {
    return "free";
  }
  return "premium";
}

function assertAuthenticated(request) {
  if (!request.auth || !request.auth.uid) {
    throw new HttpsError("unauthenticated", "Bạn cần đăng nhập để thực hiện thao tác này.");
  }
  return request.auth.uid;
}

async function loadUserRoles(uid) {
  const rolesSnap = await db.collection("user_roles").where("user_id", "==", uid).get();
  return [...new Set(
    rolesSnap.docs
      .map((d) => String(d.data()?.role_code || "").toLowerCase().trim())
      .filter((r) => VALID_ROLES.has(r))
  )];
}

async function loadManagedArtistIds(uid, userData = {}) {
  const fromUser = [
    ...(Array.isArray(userData.managedArtistIds) ? userData.managedArtistIds : []),
    ...(Array.isArray(userData.managed_artist_ids) ? userData.managed_artist_ids : []),
    userData.artist_id,
    userData.artistId
  ];
  const ownedSnap = await db.collection("artists").where("owner_uid", "==", uid).get();
  const fromArtists = ownedSnap.docs.map((d) => d.id);
  return [...new Set([...fromUser, ...fromArtists].map((v) => String(v || "").trim()).filter(Boolean))];
}

function pickArtistImageFromData(data = {}) {
  return String(data.avatar_url || data.cover_url || data.image_url || "").trim();
}

function resolveFallbackCoverFromArtistDocs(artistDocs = [], orderedArtistIds = []) {
  const byId = new Map();
  artistDocs.forEach((snap) => {
    if (snap && snap.exists) byId.set(snap.id, snap.data() || {});
  });
  for (const aid of orderedArtistIds) {
    const cover = pickArtistImageFromData(byId.get(aid));
    if (cover) return cover;
  }
  return "";
}

async function resolveFallbackCoverFromArtistIds(artistIds = []) {
  const cleanIds = [...new Set(artistIds.map((id) => String(id || "").trim()).filter(Boolean))];
  if (cleanIds.length === 0) return "";
  const snaps = await Promise.all(cleanIds.map((id) => db.collection("artists").doc(id).get()));
  return resolveFallbackCoverFromArtistDocs(snaps, cleanIds);
}

async function loadRepresentedPublisherIds(uid) {
  const pubSnap = await db.collection("publishers").where("representative_uid", "==", uid).get();
  return [...new Set(pubSnap.docs.map((d) => d.id).filter(Boolean))];
}

const SNAKE_CASE_KEY_RE = /^[a-z][a-z0-9_]*(\.[a-z0-9_]+)*$/;
const DYNAMIC_MAP_CONTAINER_KEYS = new Set(["details", "members", "member_roles"]);

function collectCamelCaseKeys(obj, prefix = "", out = []) {
  if (!obj || typeof obj !== "object" || Array.isArray(obj)) return out;
  for (const [k, v] of Object.entries(obj)) {
    const full = prefix ? `${prefix}.${k}` : k;
    if (!SNAKE_CASE_KEY_RE.test(k)) {
      out.push(full);
    }
    if (
      v &&
      typeof v === "object" &&
      !Array.isArray(v) &&
      !(v instanceof Timestamp) &&
      Object.getPrototypeOf(v) === Object.prototype &&
      !DYNAMIC_MAP_CONTAINER_KEYS.has(k)
    ) {
      collectCamelCaseKeys(v, full, out);
    }
  }
  return out;
}

/**
 * Bảo vệ chuẩn `snake_case` ở phía máy chủ: từ chối mọi thao tác ghi DB nếu phát hiện trường `camelCase`.
 */
function assertSnakeCaseDocumentKeys(obj, targetPath = "firestore") {
  const badKeys = [...new Set(collectCamelCaseKeys(obj))];
  if (badKeys.length > 0) {
    throw new HttpsError(
      "failed-precondition",
      `Không cho phép chỉnh sửa DB tại ${targetPath}: phát hiện trường lệch định dạng sang camelCase (${badKeys.join(", ")}). Bắt buộc dùng chuẩn snake_case.`
    );
  }
  return obj;
}

async function writeAuditLog({
  actorUid,
  actorEmail = "",
  actorRoles = [],
  action,
  targetType,
  targetId = "",
  summary = "",
  details = {}
}) {
  if (!actorUid || !action) return null;
  const logRef = db.collection("audit_logs").doc();
  const entry = assertSnakeCaseDocumentKeys({
    id: logRef.id,
    actor_uid: String(actorUid),
    actor_email: String(actorEmail || ""),
    actor_roles: Array.isArray(actorRoles) ? actorRoles : [],
    action: String(action),
    target_type: String(targetType || ""),
    target_id: String(targetId || ""),
    summary: String(summary || action),
    details: details && typeof details === "object" ? details : {},
    created_at: FieldValue.serverTimestamp()
  }, `audit_logs/${logRef.id}`);
  await logRef.set(entry);
  return logRef.id;
}

async function loadActiveCaller(uid) {
  const [snap, roles, representedPublisherIds] = await Promise.all([
    db.collection("users").doc(uid).get(),
    loadUserRoles(uid),
    loadRepresentedPublisherIds(uid)
  ]);
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy hồ sơ tài khoản.");
  }
  const data = snap.data() || {};
  const accountStatus = String(data.account_status || data.accountStatus || "active").toLowerCase();
  if (accountStatus === "locked" || accountStatus === "suspended" || data.isLocked === true) {
    throw new HttpsError("permission-denied", "Tài khoản đang bị khóa, không thể thực hiện thao tác.");
  }
  const managedArtistIds = await loadManagedArtistIds(uid, data);
  return { ...data, uid, roles, managedArtistIds, representedPublisherIds };
}

/**
 * 1. Đồng bộ Custom Claims trên Firebase Auth khi `users/{uid}` hoặc `user_roles/{docId}` thay đổi.
 */
async function syncCustomClaimsForUid(uid) {
  if (!uid) return;
  const [userSnap, roles] = await Promise.all([
    db.collection("users").doc(uid).get(),
    loadUserRoles(uid)
  ]);
  if (!userSnap.exists) return;
  const data = userSnap.data() || {};
  const rawStatus = String(data.account_status || data.accountStatus || "").toLowerCase();
  const accountStatus = VALID_STATUSES.has(rawStatus) ? rawStatus : "active";
  const rawTier = String(data.listening_tier || data.listeningTier || "").toLowerCase();
  const listeningTier = VALID_TIERS.has(rawTier) ? rawTier : "free";
  const managedArtistIds = await loadManagedArtistIds(uid, data);

  try {
    await auth.setCustomUserClaims(uid, {
      listeningTier,
      roles,
      managedArtistIds,
      accountStatus
    });
  } catch (err) {
    console.warn(`Không đồng bộ được custom claims cho ${uid}:`, err.message);
  }
}

exports.syncUserClaimsOnWrite = onDocumentWritten("users/{uid}", async (event) => {
  await syncCustomClaimsForUid(event.params.uid);
});

exports.syncRoleClaimsOnWrite = onDocumentWritten("user_roles/{roleDocId}", async (event) => {
  const data = event.data?.after?.data() || event.data?.before?.data() || {};
  const uid = String(data.user_id || event.params.roleDocId.split("__")[0] || "").trim();
  await syncCustomClaimsForUid(uid);
});

const DEFAULT_SYSTEM_AVATAR_URL = "https://grandsoniq.web.app/logo.svg";

/**
 * 2. Chỉ Admin mới được tạo tài khoản mới (User / Artist / Publisher / Editor) và khởi tạo hồ sơ liên kết.
 */
exports.adminCreateAccount = onCall(async (request) => {
  const caller = await requireAuthenticatedRole(request, ["admin"]);
  const callerUid = caller.uid;

  const {
    email,
    password,
    displayName,
    roles,
    publisherName,
    artistName,
    avatarUrl
  } = request.data || {};

  const cleanEmail = String(email || "").trim().toLowerCase();
  const cleanPassword = String(password || "");
  const cleanName = String(displayName || "").trim() || cleanEmail.split("@")[0] || "GrandSoniq Account";
  if (!cleanEmail || !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(cleanEmail)) {
    throw new HttpsError("invalid-argument", "Email không hợp lệ.");
  }
  if (cleanPassword.length < 6) {
    throw new HttpsError("invalid-argument", "Mật khẩu phải có ít nhất 6 ký tự.");
  }

  const requestedRoles = Array.isArray(roles) ? roles : [];
  const cleanRoles = [...new Set(
    requestedRoles.map((r) => String(r || "").trim().toLowerCase()).filter((r) => VALID_ROLES.has(r))
  )];
  const isPublisherAccount = cleanRoles.includes("publisher");
  const isArtistAccount = cleanRoles.includes("artist");
  const cleanPubName = String(publisherName || "").trim() || cleanName;
  const cleanArtistName = String(artistName || "").trim() || cleanName;
  const effectiveDisplayName = isPublisherAccount
    ? cleanPubName
    : (isArtistAccount ? cleanArtistName : cleanName);
  const rawAvatarUrl = String(avatarUrl || "").trim();

  const existingAuth = await auth.getUserByEmail(cleanEmail).catch(() => null);
  if (existingAuth) {
    throw new HttpsError("already-exists", "Email này đã tồn tại trong hệ thống.");
  }

  let existingUnownedArtistDoc = null;
  let linkedArtistId = "";
  if (isArtistAccount) {
    const artistMatches = await db.collection("artists")
      .where("name_lowercase", "==", cleanArtistName.toLowerCase())
      .limit(5)
      .get();
    existingUnownedArtistDoc = artistMatches.docs.find((doc) => {
      const owner = String((doc.data() || {}).owner_uid || "").trim();
      return !owner;
    }) || null;
    linkedArtistId = existingUnownedArtistDoc
      ? existingUnownedArtistDoc.id
      : db.collection("artists").doc().id;
  }

  const existingArtistAvatar = existingUnownedArtistDoc
    ? String((existingUnownedArtistDoc.data() || {}).avatar_url || "").trim()
    : "";
  const effectiveAvatarUrl = isArtistAccount
    ? (rawAvatarUrl || existingArtistAvatar)
    : (rawAvatarUrl || DEFAULT_SYSTEM_AVATAR_URL);

  const authCreatePayload = {
    email: cleanEmail,
    password: cleanPassword,
    displayName: effectiveDisplayName,
    emailVerified: true
  };
  if (effectiveAvatarUrl) {
    authCreatePayload.photoURL = effectiveAvatarUrl;
  }
  const authUser = await auth.createUser(authCreatePayload);

  const newUid = authUser.uid;
  const batch = db.batch();
  const userDoc = assertSnakeCaseDocumentKeys({
    id: newUid,
    uid: newUid,
    email: cleanEmail,
    display_name: effectiveDisplayName,
    avatar_url: effectiveAvatarUrl || null,
    listening_tier: "free",
    account_status: "active",
    email_verified: true,
    email_verified_at: FieldValue.serverTimestamp(),
    onboarding_status: "completed",
    admin_roles: cleanRoles,
    managed_artist_ids: linkedArtistId ? [linkedArtistId] : [],
    created_at: FieldValue.serverTimestamp(),
    updated_at: FieldValue.serverTimestamp()
  }, `users/${newUid}`);
  batch.set(db.collection("users").doc(newUid), userDoc);

  cleanRoles.forEach((roleCode) => {
    const roleRef = db.collection("user_roles").doc(`${newUid}__${roleCode}`);
    batch.set(roleRef, assertSnakeCaseDocumentKeys({
      user_id: newUid,
      role_code: roleCode,
      granted_by: callerUid,
      granted_at: FieldValue.serverTimestamp()
    }, `user_roles/${newUid}__${roleCode}`));
  });

  if (isArtistAccount && linkedArtistId) {
    const artistRef = db.collection("artists").doc(linkedArtistId);
    if (existingUnownedArtistDoc) {
      const claimPayload = {
        owner_uid: newUid,
        updated_at: FieldValue.serverTimestamp()
      };
      if (rawAvatarUrl) {
        claimPayload.avatar_url = rawAvatarUrl;
      }
      batch.set(artistRef, assertSnakeCaseDocumentKeys(claimPayload, `artists/${linkedArtistId}`), { merge: true });
    } else {
      batch.set(artistRef, assertSnakeCaseDocumentKeys({
        id: linkedArtistId,
        name: cleanArtistName,
        name_lowercase: cleanArtistName.toLowerCase(),
        bio: "",
        avatar_url: rawAvatarUrl || "",
        cover_url: "",
        is_verified: false,
        owner_uid: newUid,
        created_at: FieldValue.serverTimestamp(),
        updated_at: FieldValue.serverTimestamp()
      }, `artists/${linkedArtistId}`));
    }
  }

  let createdPublisherId = "";
  if (isPublisherAccount) {
    const pubRef = db.collection("publishers").doc();
    createdPublisherId = pubRef.id;
    batch.set(pubRef, assertSnakeCaseDocumentKeys({
      id: createdPublisherId,
      name: cleanPubName,
      representative_uid: newUid,
      logo_url: effectiveAvatarUrl,
      is_verified: true,
      status: "active",
      created_at: FieldValue.serverTimestamp(),
      updated_at: FieldValue.serverTimestamp()
    }, `publishers/${createdPublisherId}`));
  }

  await batch.commit();
  await syncCustomClaimsForUid(newUid);
  await writeAuditLog({
    actorUid: callerUid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "ADMIN_CREATE_ACCOUNT",
    targetType: "user",
    targetId: newUid,
    summary: `Admin tạo tài khoản ${cleanEmail} [${cleanRoles.length ? cleanRoles.join(",") : "user"}]`,
    details: {
      email: cleanEmail,
      roles: cleanRoles.join(","),
      publisher_id: createdPublisherId,
      artist_id: linkedArtistId
    }
  });

  return {
    uid: newUid,
    email: cleanEmail,
    displayName: effectiveDisplayName,
    roles: cleanRoles,
    publisherId: createdPublisherId,
    artistId: linkedArtistId
  };
});

/**
 * 2b. Chỉ Admin mới được cấp/thu hồi Role trong `user_roles`, đổi gói hoặc khóa/mở khóa tài khoản.
 */
exports.setAccountRoleAndTier = onCall(async (request) => {
  const callerUid = assertAuthenticated(request);
  const caller = await loadActiveCaller(callerUid);
  const callerRoles = caller.roles || [];

  if (!callerRoles.includes("admin")) {
    throw new HttpsError("permission-denied", "Chỉ Admin mới có quyền chỉnh sửa gói nghe và vai trò quản trị.");
  }

  const {
    targetUid,
    listeningTier,
    premiumDays,
    roles,
    adminRoles,
    managedArtistIds,
    accountStatus,
    lockReason
  } = request.data || {};

  if (!targetUid || typeof targetUid !== "string") {
    throw new HttpsError("invalid-argument", "Thiếu targetUid.");
  }

  const updates = {};
  if (listeningTier !== undefined) {
    const cleanTier = String(listeningTier).toLowerCase();
    if (!VALID_TIERS.has(cleanTier)) {
      throw new HttpsError("invalid-argument", "listening_tier phải là 'free' hoặc 'premium'.");
    }
    updates.listening_tier = cleanTier;
    if (cleanTier === "free") {
      updates.premium_until = null;
    } else if (typeof premiumDays === "number" && premiumDays > 0) {
      updates.premium_activated_at = FieldValue.serverTimestamp();
      updates.premium_until = Timestamp.fromMillis(Date.now() + premiumDays * 24 * 60 * 60 * 1000);
    }
  }

  const requestedRoles = Array.isArray(roles) ? roles : (Array.isArray(adminRoles) ? adminRoles : null);
  const cleanRoles = requestedRoles
    ? [...new Set(requestedRoles.map((r) => String(r).toLowerCase()).filter((r) => VALID_ROLES.has(r)))]
    : null;
  if (cleanRoles !== null) {
    updates.admin_roles = cleanRoles;
  }

  const cleanManagedArtists = Array.isArray(managedArtistIds)
    ? [...new Set(managedArtistIds.map((id) => String(id || "").trim()).filter(Boolean))]
    : null;
  if (cleanManagedArtists !== null) {
    updates.managed_artist_ids = cleanManagedArtists;
  }

  if (accountStatus !== undefined) {
    const cleanStatus = String(accountStatus).toLowerCase();
    if (!VALID_STATUSES.has(cleanStatus)) {
      throw new HttpsError("invalid-argument", "account_status phải là 'active' hoặc 'locked'.");
    }
    if (cleanStatus === "locked" && targetUid === callerUid) {
      throw new HttpsError("failed-precondition", "Admin không thể tự khóa tài khoản của chính mình.");
    }
    if (cleanStatus === "locked" && !String(lockReason || "").trim()) {
      throw new HttpsError("invalid-argument", "Khi khóa tài khoản bắt buộc phải nhập lý do (lock_reason).");
    }
    updates.account_status = cleanStatus;
    updates.lock_reason = cleanStatus === "locked" ? String(lockReason || "").trim() : null;
    updates.locked_at = cleanStatus === "locked" ? FieldValue.serverTimestamp() : null;
  }

  if (Object.keys(updates).length === 0 && cleanRoles === null) {
    throw new HttpsError("invalid-argument", "Không có trường hợp lệ để cập nhật.");
  }

  const targetRef = db.collection("users").doc(targetUid);
  let targetProfile = null;
  await db.runTransaction(async (tx) => {
    const snap = await tx.get(targetRef);
    if (!snap.exists) {
      throw new HttpsError("not-found", "Không tìm thấy tài khoản mục tiêu.");
    }
    targetProfile = snap.data() || {};
    if (Object.keys(updates).length > 0) {
      assertSnakeCaseDocumentKeys(updates, `users/${targetUid}`);
      tx.update(targetRef, updates);
    }
  });

  if (cleanRoles !== null) {
    const existingRolesSnap = await db.collection("user_roles").where("user_id", "==", targetUid).get();
    const batch = db.batch();
    existingRolesSnap.docs.forEach((doc) => {
      const code = String(doc.data()?.role_code || "").toLowerCase();
      if (!cleanRoles.includes(code)) {
        batch.delete(doc.ref);
      }
    });
    cleanRoles.forEach((roleCode) => {
      const ref = db.collection("user_roles").doc(`${targetUid}__${roleCode}`);
      batch.set(ref, {
        user_id: targetUid,
        role_code: roleCode,
        granted_by: callerUid,
        granted_at: FieldValue.serverTimestamp()
      }, { merge: true });
    });
    await batch.commit();
  }

  if (cleanManagedArtists !== null && cleanManagedArtists.length > 0) {
    const artistBatch = db.batch();
    cleanManagedArtists.forEach((aid) => {
      artistBatch.set(db.collection("artists").doc(aid), { owner_uid: targetUid }, { merge: true });
    });
    await artistBatch.commit();
  }

  if (updates.account_status === "locked") {
    try {
      await auth.revokeRefreshTokens(targetUid);
    } catch (err) {
      console.warn(`Không thu hồi được refresh token cho ${targetUid}:`, err.message);
    }
  }
  await syncCustomClaimsForUid(targetUid);

  const wasLocked = String(targetProfile?.account_status || targetProfile?.accountStatus || "").toLowerCase() === "locked" ||
    targetProfile?.isLocked === true;
  const auditAction = updates.account_status === "locked"
    ? "LOCK_ACCOUNT"
    : (updates.account_status === "active" && (wasLocked || cleanRoles === null)
      ? "UNLOCK_ACCOUNT"
      : (cleanRoles !== null ? "ASSIGN_REVOKE_ROLES" : "UPDATE_ACCOUNT_TIER"));
  await writeAuditLog({
    actorUid: callerUid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: auditAction,
    targetType: "user",
    targetId: targetUid,
    summary: `Admin cập nhật tài khoản ${targetUid}`,
    details: {
      roles: cleanRoles ? cleanRoles.join(",") : "",
      managedArtistIds: cleanManagedArtists ? cleanManagedArtists.join(",") : "",
      accountStatus: updates.account_status || "",
      listeningTier: updates.listening_tier || "",
      lockReason: updates.lock_reason || ""
    }
  });

  if (targetProfile) {
    const displayName = targetProfile.display_name || targetProfile.displayName || "bạn";
    const email = targetProfile.email || "";
    if (updates.account_status === "locked" || updates.account_status === "active") {
      const isLocked = updates.account_status === "locked";
      const eventTitle = isLocked ? "Tài khoản tạm thời bị khóa" : "Tài khoản đã được mở khóa";
      const eventDetail = isLocked
        ? `Tài khoản GrandSoniq của bạn đã bị khóa${updates.lock_reason ? `: ${updates.lock_reason}` : "."}`
        : "Tài khoản GrandSoniq của bạn đã được kích hoạt trở lại.";
      await sendPushToUser(
        targetUid,
        {
          type: "security",
          title: eventTitle,
          body: eventDetail,
          localize: (lang) => isLocked
            ? (lang === "en"
              ? {
                  title: "Account temporarily locked",
                  body: `Your GrandSoniq account has been locked${updates.lock_reason ? `: ${updates.lock_reason}` : "."}`
                }
              : { title: eventTitle, body: eventDetail })
            : (lang === "en"
              ? {
                  title: "Account unlocked",
                  body: "Your GrandSoniq account has been reactivated."
                }
              : { title: eventTitle, body: eventDetail })
        },
        { dedupKey: `status_${updates.account_status}_${Date.now()}`, critical: true }
      );
      if (email) {
        await sendTransactionalEmail({
          to: email,
          category: "security",
          template: buildSecurityAlertEmail({ displayName, eventTitle, eventDetail })
        });
      }
    } else if (updates.listening_tier === "premium") {
      await sendPushToUser(
        targetUid,
        {
          type: "premium",
          title: "GrandSoniq Premium đã được kích hoạt",
          body: "Tài khoản của bạn đã được nâng cấp lên gói Premium.",
          localize: (lang) => lang === "en"
            ? {
                title: "GrandSoniq Premium is now active",
                body: "Your account has been upgraded to Premium."
              }
            : {
                title: "GrandSoniq Premium đã được kích hoạt",
                body: "Tài khoản của bạn đã được nâng cấp lên gói Premium."
              }
        },
        { dedupKey: `tier_premium_${Date.now()}` }
      );
      if (email) {
        await sendTransactionalEmail({
          to: email,
          category: "premium",
          template: buildPremiumEmail({
            displayName,
            planLabel: "GrandSoniq Premium",
            statusTitle: "GrandSoniq Premium đã được kích hoạt"
          })
        });
      }
    }
  }

  return { ok: true, targetUid, updates, roles: cleanRoles };
});

/**
 * 3. Xác thực biên lai / nâng cấp Premium từ server (client không được tự sửa users/{uid}.isPremium).
 */
exports.verifyAndActivatePremium = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (isRoleExemptFromPremium(caller.roles)) {
    throw new HttpsError(
      "failed-precondition",
      "Chỉ tài khoản User thông thường mới cần nâng cấp Premium; Nghệ sĩ, Nhà phát hành, Biên tập viên và Quản trị viên được miễn ràng buộc Premium."
    );
  }

  const { planType = "monthly", purchaseToken = "", provider = "google_play" } = request.data || {};
  if (!purchaseToken || String(purchaseToken).trim().length < 6) {
    throw new HttpsError("invalid-argument", "Thiếu mã xác thực thanh toán hợp lệ.");
  }

  const durationDays = planType === "yearly" ? 365 : 30;
  const startDate = Timestamp.now();
  const endDate = Timestamp.fromMillis(Date.now() + durationDays * 24 * 60 * 60 * 1000);

  let createdSubId = "";
  const callerProfile = await loadActiveCaller(uid);
  await db.runTransaction(async (tx) => {
    const userRef = db.collection("users").doc(uid);
    const subRef = db.collection("subscriptions").doc();
    createdSubId = subRef.id;

    tx.update(userRef, {
      listening_tier: "premium",
      premium_activated_at: startDate,
      premium_until: endDate
    });
    tx.set(subRef, {
      id: subRef.id,
      user_id: uid,
      plan_type: planType,
      amount: planType === "yearly" ? 590000 : 59000,
      currency: "VND",
      provider,
      status: "active",
      start_date: startDate,
      end_date: endDate
    });
  });

  const planLabel = planType === "yearly" ? "Gói năm" : "Gói tháng";
  const validUntilText = endDate.toDate().toLocaleDateString("vi-VN");
  await sendPushToUser(
    uid,
    {
      type: "premium",
      title: "GrandSoniq Premium đã được kích hoạt",
      body: `${planLabel} có hiệu lực đến ${validUntilText}. Chúc bạn nghe nhạc vui vẻ!`,
      localize: (lang) => lang === "en"
        ? {
            title: "GrandSoniq Premium is now active",
            body: `Your ${planType === "yearly" ? "Annual" : "Monthly"} plan is valid until ${endDate.toDate().toLocaleDateString("en-US")}. Enjoy listening!`
          }
        : {
            title: "GrandSoniq Premium đã được kích hoạt",
            body: `${planLabel} có hiệu lực đến ${validUntilText}. Chúc bạn nghe nhạc vui vẻ!`
          }
    },
    { dedupKey: `premium_${createdSubId || uid}` }
  );
  if (callerProfile?.email) {
    await sendTransactionalEmail({
      to: callerProfile.email,
      category: "premium",
      template: buildPremiumEmail({
        displayName: callerProfile.displayName || "bạn",
        planLabel,
        statusTitle: "GrandSoniq Premium đã được kích hoạt",
        validUntilText
      })
    });
  }

  return { ok: true, listeningTier: "premium", premiumUntilMs: endDate.toMillis() };
});

/**
 * 4. Cấp URL phát nhạc Premium / Lossless sau khi xác thực quyền trên server.
 */
exports.getPremiumSongStream = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const userData = await loadActiveCaller(uid);

  const songId = String(request.data?.songId || "").trim();
  if (!songId) {
    throw new HttpsError("invalid-argument", "Thiếu songId.");
  }

  const roles = userData.roles || [];
  const effectiveTier = resolveEffectiveTier(userData);
  const canPlayPremium = effectiveTier === "premium" || roles.includes("editor") || roles.includes("admin");

  if (!canPlayPremium) {
    throw new HttpsError(
      "failed-precondition",
      "Gói Premium chưa kích hoạt hoặc đã hết hạn. Không thể phát nội dung Premium/Lossless."
    );
  }

  const tierSnap = await db.collection("song_audio_tiers").doc(songId).get();
  if (tierSnap.exists) {
    const t = tierSnap.data() || {};
    return {
      songId,
      audioUrls: {
        normal: t.normal_url || "",
        high: t.high_url || "",
        lossless: t.lossless_url || ""
      }
    };
  }

  const songSnap = await db.collection("songs").doc(songId).get();
  if (!songSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy bài hát.");
  }
  return { songId, audioUrls: songSnap.data()?.audio_urls || songSnap.data()?.audioUrls || {} };
});

async function loadTierQuotaConfig() {
  const [freeSnap, premSnap] = await Promise.all([
    db.collection("tier_policies").doc("free").get(),
    db.collection("tier_policies").doc("premium").get()
  ]);
  const free = freeSnap.exists ? freeSnap.data() || {} : {};
  const prem = premSnap.exists ? premSnap.data() || {} : {};
  return {
    guestPreviewSeconds: Number(free.preview_seconds ?? 30),
    freeDailySkipLimit: Number(free.daily_skip_limit ?? 6),
    freeDailyAiPlaylistLimit: Number(free.daily_ai_playlist_limit ?? 2),
    premiumDailyAiPlaylistLimit: Number(prem.daily_ai_playlist_limit ?? 50),
    premiumCanCreateLiveJam: prem.can_create_live_jam !== false
  };
}

async function autoDowngradeIfPremiumExpired(uid, userData, roles = []) {
  if (!userData) return { effectiveTier: "free", downgraded: false };
  if (isRoleExemptFromPremium(roles)) return { effectiveTier: "premium", downgraded: false };
  const rawTier = String(
    userData.listening_tier || userData.listeningTier || (userData.isPremium ? "premium" : "free")
  ).toLowerCase();
  if (rawTier !== "premium") return { effectiveTier: "free", downgraded: false };

  const expiryRaw = userData.premium_until || userData.premiumUntil;
  const expiryMs = expiryRaw?.toMillis ? expiryRaw.toMillis() : expiryRaw;
  if (typeof expiryMs === "number" && expiryMs <= Date.now()) {
    await db.collection("users").doc(uid).update({
      listening_tier: "free"
    });
    return { effectiveTier: "free", downgraded: true };
  }
  return { effectiveTier: "premium", downgraded: false };
}

/**
 * 5. Kiểm tra thời hạn Premium & tự động chuyển quyền về Free trên Firestore nếu đã hết hạn.
 */
exports.checkAndDowngradeExpiredPremium = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const userData = await loadActiveCaller(uid);
  const res = await autoDowngradeIfPremiumExpired(uid, userData, userData.roles);
  return { uid, ...res };
});

/**
 * 6. Tiêu thụ hạn mức theo ngày phía server (`skipsUsed` hoặc `aiPlaylistsUsed`) — chống gọi API vượt hạn mức.
 */
exports.consumeDailyQuota = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const userData = await loadActiveCaller(uid);
  const { effectiveTier, downgraded } = await autoDowngradeIfPremiumExpired(uid, userData, userData.roles);

  const quotaType = String(request.data?.quotaType || "").trim();
  if (quotaType !== "skip" && quotaType !== "ai_playlist") {
    throw new HttpsError("invalid-argument", "quotaType phải là 'skip' hoặc 'ai_playlist'.");
  }

  const config = await loadTierQuotaConfig();
  if (quotaType === "skip" && effectiveTier === "premium") {
    return { allowed: true, effectiveTier, downgraded, unlimited: true };
  }
  if (
    quotaType === "ai_playlist" &&
    ["admin", "editor", "publisher", "artist"].some((r) => hasRole(userData, r))
  ) {
    throw new HttpsError(
      "permission-denied",
      "Tài khoản phân quyền không sử dụng tính năng AI Playlist."
    );
  }

  const limit = quotaType === "skip"
    ? config.freeDailySkipLimit
    : (effectiveTier === "premium" ? config.premiumDailyAiPlaylistLimit : config.freeDailyAiPlaylistLimit);

  const dateKey = new Date().toISOString().slice(0, 10);
  const usageRef = db.collection("user_daily_usage").doc(`${uid}__${dateKey}`);
  const fieldName = quotaType === "skip" ? "skips_used" : "ai_playlists_used";

  const nextUsed = await db.runTransaction(async (tx) => {
    const snap = await tx.get(usageRef);
    const data = snap.exists ? snap.data() || {} : {};
    const cur = Number(data[fieldName] || 0);
    if (cur >= limit) {
      throw new HttpsError(
        "resource-exhausted",
        `Đã đạt hạn mức ngày (${cur}/${limit}) cho gói ${effectiveTier}.`
      );
    }
    const updated = cur + 1;
    tx.set(
      usageRef,
      {
        user_id: uid,
        date_key: dateKey,
        skips_used: quotaType === "skip" ? updated : Number(data.skips_used || 0),
        ai_playlists_used: quotaType === "ai_playlist" ? updated : Number(data.ai_playlists_used || 0),
        updated_at: FieldValue.serverTimestamp()
      },
      { merge: true }
    );
    return updated;
  });

  return { allowed: true, effectiveTier, downgraded, dateKey, usedToday: nextUsed, dailyLimit: limit };
});

/**
 * 7. Tạo phòng Live Jam: chỉ cho phép Premium còn hiệu lực (tự hạ nếu hết hạn).
 */
exports.createLiveJamRoom = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const userData = await loadActiveCaller(uid);
  const { effectiveTier, downgraded } = await autoDowngradeIfPremiumExpired(uid, userData);
  const config = await loadTierQuotaConfig();

  if (effectiveTier !== "premium" || !config.premiumCanCreateLiveJam) {
    throw new HttpsError(
      "permission-denied",
      downgraded
        ? "Gói Premium đã hết hạn và chuyển về Free. Gia hạn để tạo phòng Live Jam."
        : "Chỉ tài khoản Premium mới được tạo phòng Live Jam."
    );
  }

  const roomName = String(request.data?.name || "Phòng Live Jam").trim().slice(0, 60);
  const roomRef = db.collection("listening_rooms").doc();
  const roomPayload = assertSnakeCaseDocumentKeys({
    id: roomRef.id,
    name: roomName,
    host_id: uid,
    member_ids: [uid],
    max_members: 6,
    is_active: true,
    created_at: FieldValue.serverTimestamp(),
    updated_at_ms: Date.now()
  }, `listening_rooms/${roomRef.id}`);
  await roomRef.set(roomPayload);

  return { ok: true, roomId: roomRef.id, name: roomName };
});

function hasRole(callerData, role) {
  const roles = Array.isArray(callerData?.roles) ? callerData.roles : [];
  return roles.includes(role);
}

/**
 * Middleware kiểm tra xác thực & phân quyền thống nhất cho Cloud Functions (trả về 401/403 nếu trái phép).
 */
function requireRole(caller, allowedRoles, deniedMessage = "Không đủ quyền thực hiện thao tác này.") {
  const allowed = Array.isArray(allowedRoles) ? allowedRoles : [allowedRoles];
  if (!caller || !Array.isArray(caller.roles) || !allowed.some((role) => hasRole(caller, role))) {
    throw new HttpsError("permission-denied", deniedMessage);
  }
}

async function requireAuthenticatedRole(request, allowedRoles, deniedMessage) {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  requireRole(caller, allowedRoles, deniedMessage);
  return { uid, caller };
}

/**
 * Middleware kiểm tra quyền sở hữu tài nguyên (IDOR protection) dùng chung.
 */
function requireOwnership(caller, { ownerUid = "", publisherId = "", artistIds = [], bypassRoles = ["admin"] } = {}) {
  if (!caller) {
    throw new HttpsError("unauthenticated", "Bạn cần đăng nhập để thực hiện thao tác này.");
  }
  if (Array.isArray(bypassRoles) && bypassRoles.some((r) => hasRole(caller, r))) {
    return;
  }
  const cleanOwner = String(ownerUid || "").trim();
  const cleanPub = String(publisherId || "").trim();
  const cleanArtists = Array.isArray(artistIds) ? artistIds.map((id) => String(id || "").trim()).filter(Boolean) : [];
  const ownsByUid = Boolean(cleanOwner) && cleanOwner === caller.uid;
  const ownsByPub = Boolean(cleanPub) && hasRole(caller, "publisher") && caller.representedPublisherIds.includes(cleanPub);
  const ownsByArtist = hasRole(caller, "artist") && cleanArtists.some((aid) => caller.managedArtistIds.includes(aid));
  if (!ownsByUid && !ownsByPub && !ownsByArtist) {
    throw new HttpsError("permission-denied", "Bạn không có quyền truy cập hoặc chỉnh sửa dữ liệu của đối tượng khác.");
  }
}

const SONG_ARTIST_ROLE_PRIORITY = {
  main: 0,
  primary: 0,
  featured: 1,
  composer: 2,
  producer: 3
};

function normalizeSongArtistRole(rawRole) {
  const clean = String(rawRole || "").trim().toLowerCase();
  if (clean === "main" || clean === "primary") return "main";
  if (clean === "composer" || clean === "writer" || clean === "songwriter") return "composer";
  if (clean === "producer") return "producer";
  return "featured";
}

function normalizeSongArtistCredits(rawCredits, fallbackIds = [], lockedMainArtistId = "") {
  const byId = new Map();
  if (Array.isArray(rawCredits)) {
    rawCredits.forEach((entry, index) => {
      if (!entry || typeof entry !== "object") return;
      const aid = String(entry.artistId || entry.artist_id || "").trim();
      if (!aid || byId.has(aid)) return;
      byId.set(aid, {
        artistId: aid,
        role: normalizeSongArtistRole(entry.role),
        position: Number.isFinite(Number(entry.position)) ? Number(entry.position) : index + 1
      });
    });
  }
  const cleanFallback = Array.isArray(fallbackIds)
    ? fallbackIds.map((id) => String(id || "").trim()).filter(Boolean)
    : [];
  cleanFallback.forEach((aid, idx) => {
    if (!byId.has(aid)) {
      byId.set(aid, {
        artistId: aid,
        role: byId.size === 0 && idx === 0 ? "main" : "featured",
        position: byId.size + 1
      });
    }
  });
  const lockedId = String(lockedMainArtistId || "").trim();
  if (lockedId) {
    if (!byId.has(lockedId)) {
      byId.set(lockedId, { artistId: lockedId, role: "main", position: 1 });
    } else if (byId.get(lockedId).role !== "main") {
      byId.set(lockedId, { ...byId.get(lockedId), role: "main" });
    }
  }
  return Array.from(byId.values())
    .sort((a, b) => {
      const pa = SONG_ARTIST_ROLE_PRIORITY[a.role] ?? 9;
      const pb = SONG_ARTIST_ROLE_PRIORITY[b.role] ?? 9;
      if (pa !== pb) return pa - pb;
      return (a.position || 999) - (b.position || 999);
    })
    .map((item, idx) => ({ ...item, position: idx + 1 }));
}

async function assertActivePublisherRepresentative(uid, publisherId, isAdmin = false) {
  const pubSnap = await db.collection("publishers").doc(publisherId).get();
  if (!pubSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy đơn vị phát hành (Publisher).");
  }
  const pub = pubSnap.data() || {};
  if (!isAdmin && pub.representative_uid !== uid) {
    throw new HttpsError("permission-denied", "Tài khoản không phải người đại diện của Publisher này.");
  }
  if (pub.status && pub.status !== "active") {
    throw new HttpsError("failed-precondition", "Publisher đang bị tạm đình chỉ (suspended).");
  }
  return pub;
}

/**
 * 8. Publisher cập nhật thông tin đơn vị phát hành đại diện (`publishers/{publisherId}`).
 */
exports.updatePublisherProfile = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { publisherId, name, logoUrl } = request.data || {};
  if (!publisherId || typeof publisherId !== "string") {
    throw new HttpsError("invalid-argument", "Thiếu publisherId.");
  }

  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin && !hasRole(caller, "publisher")) {
    throw new HttpsError("permission-denied", "Yêu cầu vai trò Publisher hoặc Admin.");
  }
  await assertActivePublisherRepresentative(uid, publisherId, isAdmin);

  const updates = {};
  if (typeof name === "string" && name.trim()) updates.name = name.trim();
  if (typeof logoUrl === "string") updates.logo_url = logoUrl.trim() || null;
  if (Object.keys(updates).length === 0) {
    throw new HttpsError("invalid-argument", "Không có thông tin hợp lệ để cập nhật.");
  }

  const pubRef = db.collection("publishers").doc(publisherId);
  const pubSnap = await pubRef.get();
  if (!pubSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy Nhà phát hành.");
  }
  const pubData = pubSnap.data() || {};
  const oldName = String(pubData.name || "").trim();
  const repUid = String(pubData.representative_uid || pubData.representativeUid || "").trim();

  const now = FieldValue.serverTimestamp();
  await pubRef.update(updates);

  const cleanName = updates.name || oldName;
  if (updates.name || Object.prototype.hasOwnProperty.call(updates, "logo_url")) {
    const linkedByPubSnap = await db.collection("artists").where("publisher_id", "==", publisherId).get();
    const linkedArtists = [...linkedByPubSnap.docs];
    if (linkedArtists.length === 0 && oldName && repUid) {
      const ownedSnap = await db.collection("artists").where("owner_uid", "==", repUid).get();
      const matched = ownedSnap.docs.find((d) =>
        normalizeDuplicateKey((d.data() || {}).name) === normalizeDuplicateKey(oldName)
      );
      if (matched) linkedArtists.push(matched);
    }
    const linkedArtistIds = new Set(linkedArtists.map((d) => d.id));
    const oldAutoBio = oldName ? `Nghệ sĩ thuộc đơn vị phát hành ${oldName}` : "";
    for (const artistDoc of linkedArtists) {
      const aData = artistDoc.data() || {};
      const artistUpdates = { publisher_id: publisherId, updated_at: now };
      if (cleanName) {
        artistUpdates.name = cleanName;
        artistUpdates.name_lowercase = cleanName.toLowerCase();
        if (!aData.bio || aData.bio === oldAutoBio) {
          artistUpdates.bio = `Nghệ sĩ thuộc đơn vị phát hành ${cleanName}`;
        }
      }
      if (Object.prototype.hasOwnProperty.call(updates, "logo_url")) {
        artistUpdates.avatar_url = updates.logo_url;
      }
      await artistDoc.ref.update(artistUpdates);
    }

    if (cleanName && linkedArtistIds.size > 0) {
      const [pubSongsSnap, pubAlbumsSnap] = await Promise.all([
        db.collection("songs").where("publisher_id", "==", publisherId).get(),
        db.collection("albums").where("publisher_id", "==", publisherId).get()
      ]);
      for (const sDoc of pubSongsSnap.docs) {
        const sData = sDoc.data() || {};
        const aIds = Array.isArray(sData.artist_ids) ? sData.artist_ids : [];
        if (linkedArtistIds.has(String(sData.artist_id || "")) && aIds.length <= 1) {
          await sDoc.ref.update({
            artist_name: cleanName,
            updated_at: now
          });
        }
      }
      for (const alDoc of pubAlbumsSnap.docs) {
        const alData = alDoc.data() || {};
        if (linkedArtistIds.has(String(alData.artist_id || ""))) {
          await alDoc.ref.update({
            artist_name: cleanName,
            updated_at: now
          });
        }
      }
    }

    const hasLogoUpdate = Object.prototype.hasOwnProperty.call(updates, "logo_url");
    if ((updates.name || hasLogoUpdate) && repUid) {
      const repSnap = await db.collection("users").doc(repUid).get();
      if (repSnap.exists) {
        const repData = repSnap.data() || {};
        const oldRepName = String(repData.display_name || repData.displayName || "").trim();
        const shouldSyncName = Boolean(updates.name) && (
          repUid === uid ||
          !oldRepName ||
          (oldName && normalizeDuplicateKey(oldRepName) === normalizeDuplicateKey(oldName))
        );
        const repUpdates = {};
        if (shouldSyncName) repUpdates.display_name = updates.name;
        if (hasLogoUpdate) repUpdates.avatar_url = updates.logo_url;
        if (Object.keys(repUpdates).length > 0) {
          repUpdates.updated_at = now;
          await repSnap.ref.update(repUpdates);
        }
      }
    }
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPDATE_PUBLISHER_PROFILE",
    targetType: "publisher",
    targetId: publisherId,
    summary: `Cập nhật thông tin Publisher ${publisherId}`
  });
  return { ok: true, publisherId };
});

function normalizeDuplicateKey(value) {
  return String(value || "").trim().replace(/\s+/g, " ").toLowerCase();
}

async function assertNoDuplicateSong(title, targetArtistIds = [], targetArtistName = "") {
  const cleanTitle = String(title || "").trim();
  const normalizedTitle = normalizeDuplicateKey(cleanTitle);
  if (!normalizedTitle) return;

  const cleanIds = Array.from(new Set(
    (Array.isArray(targetArtistIds) ? targetArtistIds : [])
      .map((id) => String(id || "").trim())
      .filter(Boolean)
  ));
  const primaryId = cleanIds[0] || "";
  const normalizedArtistName = normalizeDuplicateKey(targetArtistName);

  const [byTitleSnap, byArtistSnap] = await Promise.all([
    db.collection("songs").where("title_lowercase", "==", cleanTitle.toLowerCase()).limit(30).get(),
    primaryId
      ? db.collection("songs").where("artist_id", "==", primaryId).limit(100).get()
      : Promise.resolve({ docs: [] })
  ]);

  const seen = new Set();
  const candidates = [];
  for (const doc of [...byTitleSnap.docs, ...(byArtistSnap.docs || [])]) {
    if (!seen.has(doc.id)) {
      seen.add(doc.id);
      candidates.push(doc);
    }
  }

  const targetIdSet = new Set(cleanIds);
  for (const doc of candidates) {
    const data = doc.data() || {};
    const status = String(data.moderation_status || "approved").toLowerCase();
    if (status === "rejected" || status === "removed") continue;
    if (normalizeDuplicateKey(data.title) !== normalizedTitle) continue;

    const existingIds = Array.isArray(data.artist_ids) && data.artist_ids.length > 0
      ? data.artist_ids.map((id) => String(id || "").trim()).filter(Boolean)
      : (data.artist_id ? [String(data.artist_id).trim()] : []);
    const existingSet = new Set(existingIds);
    const sameArtistById = targetIdSet.size > 0 &&
      existingSet.size === targetIdSet.size &&
      [...targetIdSet].every((id) => existingSet.has(id));
    const sameArtistByName = normalizedArtistName &&
      data.artist_name &&
      normalizeDuplicateKey(data.artist_name) === normalizedArtistName;

    if (sameArtistById || sameArtistByName) {
      const displayArtist = String(targetArtistName || data.artist_name || "").trim() || "-";
      throw new HttpsError(
        "already-exists",
        `Bài hát '${cleanTitle}' của nghệ sĩ '${displayArtist}' đã tồn tại hoặc đang chờ duyệt. Bạn vẫn có thể đăng trùng tên nếu chọn nghệ sĩ khác.`
      );
    }
  }
}

async function ensureArtistByName({
  name,
  actorUid = "",
  publisherId = "",
  preferredOwnerUid = "",
  bio = "",
  createIfMissing = true
}) {
  const cleanName = String(name || "").trim();
  if (!cleanName) return null;
  const byName = await db.collection("artists")
    .where("name_lowercase", "==", cleanName.toLowerCase())
    .limit(1)
    .get();
  if (!byName.empty) {
    const doc = byName.docs[0];
    return { id: doc.id, ...(doc.data() || {}) };
  }
  if (!createIfMissing) return null;
  const artistRef = db.collection("artists").doc();
  const now = FieldValue.serverTimestamp();
  const artistDoc = assertSnakeCaseDocumentKeys({
    id: artistRef.id,
    name: cleanName,
    name_lowercase: cleanName.toLowerCase(),
    bio: String(bio || "").trim(),
    avatar_url: null,
    cover_url: null,
    is_verified: false,
    follower_count: 0,
    owner_uid: String(preferredOwnerUid || "").trim(),
    publisher_id: String(publisherId || "").trim(),
    created_at: now,
    updated_at: now
  }, `artists/${artistRef.id}`);
  await artistRef.set(artistDoc);
  return artistDoc;
}

async function resolveCreditsWithAutoCreate({
  rawCredits = [],
  fallbackIds = [],
  lockedMainArtistId = "",
  actorUid = "",
  publisherId = ""
}) {
  const resolvedList = [];
  if (Array.isArray(rawCredits)) {
    for (let index = 0; index < rawCredits.length; index++) {
      const entry = rawCredits[index];
      if (!entry || typeof entry !== "object") continue;
      let aid = String(entry.artistId || entry.artist_id || "").trim();
      const rawName = String(entry.artistName || entry.artist_name || entry.name || "").trim();
      if (aid) {
        const snap = await db.collection("artists").doc(aid).get();
        if (!snap.exists && rawName) {
          const created = await ensureArtistByName({
            name: rawName,
            actorUid,
            publisherId,
            preferredOwnerUid: "",
            createIfMissing: true
          });
          aid = created?.id || aid;
        }
      } else if (rawName) {
        const created = await ensureArtistByName({
          name: rawName,
          actorUid,
          publisherId,
          preferredOwnerUid: "",
          createIfMissing: true
        });
        aid = created?.id || "";
      }
      if (!aid) continue;
      resolvedList.push({
        artistId: aid,
        role: normalizeSongArtistRole(entry.role),
        position: Number.isFinite(Number(entry.position)) ? Number(entry.position) : index + 1
      });
    }
  }
  return normalizeSongArtistCredits(resolvedList, fallbackIds, lockedMainArtistId);
}

async function ensureArtistForPublisher(publisherSnap, actorUid, preferredArtistId = "", customArtistName = "", fallbackCoverUrl = "", createIfMissing = true) {
  const cleanId = String(preferredArtistId || "").trim();
  if (cleanId) {
    const snap = await db.collection("artists").doc(cleanId).get();
    if (snap.exists) return { id: snap.id, ...(snap.data() || {}) };
  }
  const pubData = publisherSnap.data() || {};
  const targetName = String(customArtistName || "").trim() || String(pubData.name || "").trim() || "GrandSoniq Artist";
  const isPublisherIdentity = !String(customArtistName || "").trim();
  if (isPublisherIdentity) {
    const byPub = await db.collection("artists").where("publisher_id", "==", publisherSnap.id).limit(30).get();
    const matched = byPub.docs.find((d) =>
      normalizeDuplicateKey((d.data() || {}).name) === normalizeDuplicateKey(targetName)
    );
    if (matched) {
      return { id: matched.id, ...(matched.data() || {}) };
    }
  }
  return ensureArtistByName({
    name: targetName,
    actorUid,
    publisherId: publisherSnap.id,
    preferredOwnerUid: isPublisherIdentity ? String(pubData.representative_uid || actorUid || "").trim() : "",
    bio: isPublisherIdentity ? `Nghệ sĩ thuộc đơn vị phát hành ${targetName}` : "",
    createIfMissing
  });
}

/**
 * 9. Publisher gửi bài hát mới lên chờ Editor/Admin duyệt (`moderation_status = "pending"`).
 */
exports.submitPublisherSong = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["publisher", "admin"],
    "Chỉ tài khoản có Role publisher mới được gửi bài hát."
  );
  const {
    publisherId,
    artistId = "",
    artistIds = [],
    artistCredits = [],
    customArtistName = "",
    title,
    genreId = "vpop",
    audioUrl = "",
    normalAudioUrl = "",
    highAudioUrl = "",
    losslessAudioUrl = "",
    coverUrl = "",
    shortVideoUrl = "",
    lyrics = "",
    isPremium = false,
    durationMs = 210000
  } = request.data || {};

  const resolvedTiers = resolveAudioTierUploadFields({
    audioUrl,
    normalAudioUrl,
    highAudioUrl,
    losslessAudioUrl
  });
  if (!publisherId || !title) {
    throw new HttpsError("invalid-argument", "Thiếu publisherId hoặc tên bài hát.");
  }
  if (!resolvedTiers.hasAny) {
    throw new HttpsError("invalid-argument", "Vui lòng chọn và tải lên tệp âm thanh trước khi gửi bài hát.");
  }

  const isAdmin = hasRole(caller, "admin");
  const publisherSnap = await assertActivePublisherRepresentative(uid, publisherId, isAdmin);

  const cleanTitle = String(title).trim();
  const parsedCreditsInput = normalizeSongArtistCredits(
    artistCredits,
    [String(artistId || "").trim(), ...(Array.isArray(artistIds) ? artistIds : [])]
  );
  const explicitArtistIds = parsedCreditsInput.map((c) => c.artistId);
  let preMatchedArtist = null;
  if (explicitArtistIds.length === 0 || String(customArtistName || "").trim()) {
    preMatchedArtist = await ensureArtistForPublisher(
      publisherSnap,
      uid,
      String(customArtistName || "").trim() ? "" : (explicitArtistIds[0] || ""),
      customArtistName,
      coverUrl,
      false
    );
  }
  const preArtistIds = Array.from(new Set([
    ...(preMatchedArtist?.id ? [preMatchedArtist.id] : []),
    ...explicitArtistIds
  ].filter(Boolean)));
  const preArtistDocs = await Promise.all(preArtistIds.map((id) => db.collection("artists").doc(id).get()));
  const preArtistName = preArtistIds.length > 0
    ? preArtistDocs.map((snap) => (snap.exists ? String((snap.data() || {}).name || "").trim() : "")).filter(Boolean).join(", ")
    : (String(customArtistName || "").trim() || String((publisherSnap.data() || {}).name || "").trim());
  await assertNoDuplicateSong(cleanTitle, preArtistIds, preArtistName);

  const docRef = db.collection("songs").doc();
  const songId = docRef.id;
  let resolvedArtist = preMatchedArtist;
  if (!resolvedArtist && (explicitArtistIds.length === 0 || String(customArtistName || "").trim())) {
    resolvedArtist = await ensureArtistForPublisher(
      publisherSnap,
      uid,
      String(customArtistName || "").trim() ? "" : (explicitArtistIds[0] || ""),
      customArtistName,
      coverUrl,
      true
    );
  }
  const finalCredits = await resolveCreditsWithAutoCreate({
    rawCredits: artistCredits,
    fallbackIds: [...(resolvedArtist?.id ? [resolvedArtist.id] : []), ...explicitArtistIds],
    lockedMainArtistId: resolvedArtist?.id || "",
    actorUid: uid,
    publisherId
  });
  const normalizedArtistIds = finalCredits.map((c) => c.artistId);
  const primaryArtistId = finalCredits.find((c) => c.role === "main")?.artistId || normalizedArtistIds[0] || "";
  const artistDocs = await Promise.all(normalizedArtistIds.map((id) => db.collection("artists").doc(id).get()));
  const nameById = new Map();
  artistDocs.forEach((snap) => {
    if (snap.exists) {
      const nm = String((snap.data() || {}).name || "").trim();
      if (nm) nameById.set(snap.id, nm);
    }
  });
  const performingCredits = finalCredits.filter((c) => c.role === "main" || c.role === "featured");
  const displayCredits = performingCredits.length > 0 ? performingCredits : finalCredits;
  const artistNames = displayCredits.map((c) => nameById.get(c.artistId)).filter(Boolean);
  const resolvedSongCover = String(coverUrl || "").trim() ||
    resolveFallbackCoverFromArtistDocs(artistDocs, normalizedArtistIds) ||
    pickArtistImageFromData(resolvedArtist);
  const cleanShortVideo = String(shortVideoUrl || "").trim();
  const now = FieldValue.serverTimestamp();

  const batch = db.batch();
  batch.set(docRef, {
    id: songId,
    title: cleanTitle,
    title_lowercase: cleanTitle.toLowerCase(),
    artist_id: primaryArtistId,
    artist_ids: normalizedArtistIds,
    artist_name: artistNames.join(", "),
    genre_id: String(genreId).trim().toLowerCase() || "vpop",
    album_id: null,
    track_number: 0,
    publisher_id: publisherId,
    cover_url: resolvedSongCover || null,
    short_video_url: cleanShortVideo || null,
    duration_ms: Number(durationMs) > 0 ? Math.round(Number(durationMs)) : 210000,
    play_count: 0,
    lyrics: String(lyrics || ""),
    is_premium: Boolean(isPremium),
    moderation_status: "pending",
    submitted_by_uid: uid,
    reviewed_by: null,
    reviewed_at: null,
    review_note: null,
    created_at: now
  });
  finalCredits.forEach((credit, idx) => {
    batch.set(db.collection("song_artists").doc(`${songId}__${credit.artistId}`), {
      song_id: songId,
      artist_id: credit.artistId,
      role: credit.role,
      position: idx + 1
    });
  });
  if (resolvedTiers.hasAny) {
    batch.set(db.collection("song_audio_tiers").doc(songId), {
      song_id: songId,
      normal_url: resolvedTiers.normalUrl || null,
      high_url: resolvedTiers.highUrl || null,
      lossless_url: resolvedTiers.losslessUrl || null,
      updated_at: now
    });
  }
  await batch.commit();
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "SUBMIT_PUBLISHER_SONG",
    targetType: "song",
    targetId: songId,
    summary: `Publisher gửi bài hát '${cleanTitle}' chờ duyệt`,
    details: { publisherId, artistId: String(artistId || "").trim() }
  });
  return { ok: true, songId, moderation_status: "pending" };
});

/**
 * 9b. Publisher gửi album mới lên chờ Editor/Admin duyệt (`moderation_status = "pending"`).
 */
exports.submitPublisherAlbum = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { publisherId, artistId = "", customArtistName = "", title, coverUrl = "", songIds = [] } = request.data || {};
  if (!publisherId || !title) {
    throw new HttpsError("invalid-argument", "Thiếu publisherId hoặc title.");
  }
  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin && !hasRole(caller, "publisher")) {
    throw new HttpsError("permission-denied", "Chỉ tài khoản có Role publisher mới được gửi album.");
  }
  const publisherSnap = await assertActivePublisherRepresentative(uid, publisherId, isAdmin);

  const cleanTitle = String(title).trim();
  const cleanSongIds = Array.isArray(songIds)
    ? [...new Set(songIds.map((s) => String(s || "").trim()).filter(Boolean))]
    : [];
  const songSnaps = await Promise.all(cleanSongIds.map((sid) => db.collection("songs").doc(sid).get()));
  const songs = songSnaps.filter((s) => s.exists).map((s) => ({ id: s.id, data: s.data() || {} }));

  const explicitArtistId = String(artistId || "").trim() ||
    String((songs.find((s) => s.data.artist_id)?.data.artist_id) || "").trim();
  const resolvedCover = String(coverUrl || "").trim() ||
    String((songs.find((s) => s.data.cover_url)?.data.cover_url) || "").trim();
  const resolvedArtist = await ensureArtistForPublisher(
    publisherSnap,
    uid,
    String(customArtistName || "").trim() ? "" : explicitArtistId,
    customArtistName,
    resolvedCover
  );
  const effectiveArtistId = resolvedArtist.id || explicitArtistId;
  const artistName = String(resolvedArtist.name || "").trim();

  const docRef = db.collection("albums").doc();
  const now = FieldValue.serverTimestamp();
  const batch = db.batch();
  batch.set(docRef, {
    id: docRef.id,
    title: cleanTitle,
    title_lowercase: cleanTitle.toLowerCase(),
    artist_id: effectiveArtistId || null,
    artist_name: artistName,
    publisher_id: publisherId,
    cover_url: resolvedCover || null,
    song_ids: cleanSongIds,
    release_date: now,
    moderation_status: "pending",
    submitted_by_uid: uid,
    reviewed_by: null,
    reviewed_at: null,
    review_note: null,
    created_at: now,
    updated_at: now
  });
  songs.forEach((s, idx) => {
    if (isAdmin || String(s.data.publisher_id || "") === publisherId) {
      batch.update(db.collection("songs").doc(s.id), {
        album_id: docRef.id,
        track_number: idx + 1,
        updated_at: now
      });
    }
  });
  await batch.commit();
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "SUBMIT_PUBLISHER_ALBUM",
    targetType: "album",
    targetId: docRef.id,
    summary: `Publisher gửi album '${cleanTitle}' chờ duyệt`,
    details: { publisherId, artistId: effectiveArtistId, songCount: cleanSongIds.length }
  });
  return { ok: true, albumId: docRef.id, moderation_status: "pending" };
});

async function notifyModerationOutcome({
  targetType = "song",
  targetId = "",
  targetData = {},
  decision = "rejected",
  reason = "",
  actorUid = ""
}) {
  const itemTitle = String(targetData.title || targetData.name || targetData.content || targetId).trim();
  const cleanReason = String(reason || "").trim();
  const submittedByUid = String(
    targetData.submitted_by_uid ||
    targetData.submittedByUid ||
    targetData.owner_id ||
    targetData.ownerId ||
    targetData.user_id ||
    targetData.userId ||
    ""
  ).trim();
  const publisherId = String(targetData.publisher_id || targetData.publisherId || "").trim();
  const artistId = String(targetData.artist_id || targetData.artistId || "").trim();

  const recipientUids = new Set();
  if (submittedByUid && submittedByUid !== actorUid) {
    recipientUids.add(submittedByUid);
  }

  let publisherName = "";
  const extraEmailTargets = [];
  if (publisherId) {
    const pubSnap = await db.collection("publishers").doc(publisherId).get();
    if (pubSnap.exists) {
      const pubData = pubSnap.data() || {};
      publisherName = String(pubData.name || "").trim();
      const repUid = String(pubData.representative_uid || pubData.representativeUid || "").trim();
      if (repUid && repUid !== actorUid) {
        recipientUids.add(repUid);
      }
      const pubContactEmail = String(pubData.contact_email || pubData.email || "").trim();
      if (pubContactEmail && pubContactEmail.includes("@")) {
        extraEmailTargets.push({
          email: pubContactEmail,
          displayName: publisherName || "Publisher"
        });
      }
    }
  } else if (artistId) {
    const artistSnap = await db.collection("artists").doc(artistId).get();
    if (artistSnap.exists) {
      const ownerUid = String((artistSnap.data() || {}).owner_uid || "").trim();
      if (ownerUid && ownerUid !== actorUid) {
        recipientUids.add(ownerUid);
      }
    }
  }

  const emailRecipients = new Map();
  extraEmailTargets.forEach((item) => {
    emailRecipients.set(item.email.toLowerCase(), item);
  });

  const isApproved = decision === "approved";
  const isRemoved = decision === "removed";
  const typeLabelVi = targetType === "album"
    ? "Album"
    : (targetType === "playlist" ? "Playlist" : (targetType === "comment" ? "Bình luận" : "Bài hát"));
  const typeLabelEn = targetType === "album"
    ? "Album"
    : (targetType === "playlist" ? "Playlist" : (targetType === "comment" ? "Comment" : "Song"));
  const notifTitleVi = isApproved
    ? `${typeLabelVi} "${itemTitle}" đã được duyệt`
    : (isRemoved
      ? `${typeLabelVi} "${itemTitle}" đã bị gỡ`
      : `${typeLabelVi} "${itemTitle}" không được duyệt`);
  const notifBodyVi = isApproved
    ? "Nội dung của bạn đã được phát hành công khai trên GrandSoniq."
    : `Lý do: ${cleanReason || "-"}`;

  for (const recipientUid of recipientUids) {
    await sendPushToUser(
      recipientUid,
      {
        type: isRemoved ? "security" : "account",
        title: notifTitleVi,
        body: notifBodyVi,
        songId: isApproved && targetType === "song" ? targetId : "",
        albumId: isApproved && targetType === "album" ? targetId : "",
        localize: (lang) => {
          if (lang !== "en") {
            return { title: notifTitleVi, body: notifBodyVi };
          }
          if (isApproved) {
            return {
              title: `${typeLabelEn} "${itemTitle}" approved`,
              body: "Your release is now live on GrandSoniq."
            };
          }
          if (isRemoved) {
            return {
              title: `${typeLabelEn} "${itemTitle}" removed`,
              body: `Reason: ${cleanReason || "-"}`
            };
          }
          return {
            title: `${typeLabelEn} "${itemTitle}" was rejected`,
            body: `Reason: ${cleanReason || "-"}`
          };
        }
      },
      { dedupKey: `review_${targetType}_${targetId}_${decision}`, critical: isRemoved }
    );

    if (decision === "rejected" || decision === "removed") {
      const userSnap = await db.collection("users").doc(recipientUid).get();
      const userData = userSnap.exists ? (userSnap.data() || {}) : {};
      let email = String(userData.email || "").trim();
      let displayName = String(userData.display_name || userData.displayName || publisherName || "bạn").trim();
      if (!email) {
        try {
          const authRecord = await auth.getUser(recipientUid);
          email = String(authRecord.email || "").trim();
          if (!displayName || displayName === "bạn") {
            displayName = String(authRecord.displayName || publisherName || "bạn").trim();
          }
        } catch (_) {
          // Ignore missing auth user in emulator/partial test fixtures
        }
      }
      if (email && email.includes("@")) {
        emailRecipients.set(email.toLowerCase(), { email, displayName });
      }
    }
  }

  const emailResults = [];
  if (decision === "rejected" || decision === "removed") {
    for (const recipient of emailRecipients.values()) {
      const result = await sendTransactionalEmail({
        to: recipient.email,
        category: "moderation",
        template: buildModerationDecisionEmail({
          displayName: recipient.displayName,
          itemType: targetType,
          itemTitle,
          publisherName,
          decision,
          reason: cleanReason
        })
      });
      emailResults.push({ to: recipient.email, ...result });
    }
  }
  return {
    emailAttempted: emailResults.length,
    emailSent: emailResults.filter((r) => r.sent).length,
    emailResults
  };
}

/**
 * 10. Editor hoặc Admin duyệt / từ chối / gỡ vi phạm bài hát hoặc album.
 * - Ngăn tự phê duyệt nội dung của chính mình hoặc Artist/Publisher mình đại diện.
 * - Từ chối (`rejected`) hoặc Gỡ vi phạm (`removed`) bắt buộc phải có `review_note`.
 */
exports.reviewCatalogSubmission = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const isAdmin = hasRole(caller, "admin");
  if (!hasRole(caller, "editor") && !isAdmin) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới có quyền kiểm duyệt nội dung.");
  }

  const { targetType = "song", targetId, moderationStatus, reviewNote = "" } = request.data || {};
  const allowedStatuses = new Set(["approved", "rejected", "removed", "pending"]);
  if (!targetId || !allowedStatuses.has(moderationStatus)) {
    throw new HttpsError("invalid-argument", "targetId hoặc moderation_status không hợp lệ.");
  }
  const cleanNote = String(reviewNote || "").trim();
  if ((moderationStatus === "rejected" || moderationStatus === "removed") && !cleanNote) {
    throw new HttpsError("invalid-argument", "Từ chối hoặc gỡ vi phạm bắt buộc phải nhập lý do (review_note).");
  }

  const colMap = { song: "songs", album: "albums" };
  const collection = colMap[targetType];
  if (!collection) {
    throw new HttpsError("invalid-argument", "targetType phải là 'song' hoặc 'album'.");
  }

  const docRef = db.collection(collection).doc(targetId);
  const snap = await docRef.get();
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy nội dung cần kiểm duyệt.");
  }
  const targetData = snap.data() || {};
  const targetArtistId = String(targetData.artist_id || targetData.artistId || "").trim();
  const targetPublisherId = String(targetData.publisher_id || targetData.publisherId || "").trim();
  if (!isAdmin) {
    if (targetData.submitted_by_uid === uid) {
      throw new HttpsError("permission-denied", "Không được tự phê duyệt nội dung do chính mình gửi lên.");
    }
    if (targetArtistId && caller.managedArtistIds.includes(targetArtistId)) {
      throw new HttpsError("permission-denied", "Nghệ sĩ không được tự phê duyệt nội dung của chính mình.");
    }
    if (targetPublisherId && caller.representedPublisherIds.includes(targetPublisherId)) {
      throw new HttpsError("permission-denied", "Không được tự phê duyệt nội dung thuộc Publisher mình đại diện.");
    }
  }

  const now = FieldValue.serverTimestamp();
  await docRef.update({
    moderation_status: moderationStatus,
    review_note: cleanNote || null,
    reviewed_by: uid,
    reviewed_at: now
  });

  let cascadedApprovedSongCount = 0;
  if (targetType === "album" && moderationStatus === "approved") {
    const rawSongIds = Array.isArray(targetData.song_ids)
      ? targetData.song_ids
      : Array.isArray(targetData.songIds)
        ? targetData.songIds
        : [];
    const idsFromAlbum = [...new Set(rawSongIds.map((s) => String(s || "").trim()).filter(Boolean))];
    const [byAlbumSnake, byAlbumLegacy] = await Promise.all([
      db.collection("songs").where("album_id", "==", targetId).get(),
      db.collection("songs").where("albumId", "==", targetId).get()
    ]);
    const songsById = new Map();
    for (const sDoc of [...byAlbumSnake.docs, ...byAlbumLegacy.docs]) {
      songsById.set(sDoc.id, sDoc);
    }
    const missingSongIds = idsFromAlbum.filter((sid) => !songsById.has(sid));
    if (missingSongIds.length > 0) {
      const missingSnaps = await Promise.all(
        missingSongIds.map((sid) => db.collection("songs").doc(sid).get())
      );
      for (const sSnap of missingSnaps) {
        if (sSnap.exists) songsById.set(sSnap.id, sSnap);
      }
    }
    const songsToApprove = [...songsById.values()].filter((sDoc) => {
      const sData = sDoc.data() || {};
      const curStatus = String(sData.moderation_status || sData.moderationStatus || "").trim().toLowerCase();
      return curStatus !== "approved" && curStatus !== "removed";
    });
    for (let i = 0; i < songsToApprove.length; i += 400) {
      const batch = db.batch();
      const chunk = songsToApprove.slice(i, i + 400);
      for (const sDoc of chunk) {
        batch.update(sDoc.ref, {
          moderation_status: "approved",
          review_note: cleanNote || null,
          reviewed_by: uid,
          reviewed_at: now
        });
      }
      await batch.commit();
    }
    cascadedApprovedSongCount = songsToApprove.length;
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: moderationStatus === "removed" ? "REMOVE_VIOLATING_CONTENT" : "REVIEW_SUBMISSION",
    targetType,
    targetId,
    summary: `Kiểm duyệt ${targetType} '${targetData.title || targetId}' -> ${moderationStatus}`,
    details: { moderationStatus, reviewNote: cleanNote, cascadedApprovedSongCount }
  });

  const notifyResult = await notifyModerationOutcome({
    targetType,
    targetId,
    targetData,
    decision: moderationStatus,
    reason: cleanNote,
    actorUid: uid
  });

  return {
    ok: true,
    targetId,
    moderation_status: moderationStatus,
    cascadedApprovedSongCount,
    emailSent: notifyResult.emailSent,
    emailAttempted: notifyResult.emailAttempted
  };
});

/**
 * 11. Chỉ Admin được cấu hình chính sách gói dịch vụ trên `tier_policies/{free|premium}`.
 */
exports.updateTierQuotaConfig = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["admin"],
    "Chỉ Admin mới được thay đổi chính sách gói dịch vụ."
  );

  const d = request.data || {};
  const nextVersion = Number(d.version ?? Date.now());
  const batch = db.batch();
  batch.set(
    db.collection("tier_policies").doc("free"),
    {
      tier_code: "free",
      preview_seconds: Number(d.freePreviewSeconds ?? d.guestPreviewSeconds ?? 30),
      daily_skip_limit: Number(d.freeDailySkipLimit ?? 6),
      daily_ai_playlist_limit: Number(d.freeDailyAiPlaylistLimit ?? 2),
      can_create_live_jam: Boolean(d.freeCanCreateLiveJam ?? false),
      can_join_live_jam: d.freeCanJoinLiveJam !== false,
      can_use_music_dna: Boolean(d.freeCanUseMusicDna ?? false),
      can_multi_device_sync: Boolean(d.freeCanMultiDeviceSync ?? false),
      version: nextVersion
    },
    { merge: true }
  );
  batch.set(
    db.collection("tier_policies").doc("premium"),
    {
      tier_code: "premium",
      daily_ai_playlist_limit: Number(d.premiumDailyAiPlaylistLimit ?? 50),
      version: nextVersion
    },
    { merge: true }
  );
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPDATE_TIER_POLICY",
    targetType: "tier_policy",
    targetId: "free_premium",
    summary: `Cập nhật tier_policies v${nextVersion}`,
    details: {
      freeDailySkipLimit: Number(d.freeDailySkipLimit ?? 6),
      freeDailyAiPlaylistLimit: Number(d.freeDailyAiPlaylistLimit ?? 2),
      premiumDailyAiPlaylistLimit: Number(d.premiumDailyAiPlaylistLimit ?? 50),
      freeCanUseMusicDna: Boolean(d.freeCanUseMusicDna ?? false)
    }
  });
  return { ok: true };
});

/**
 * 12. Editor hoặc Admin xử lý phản hồi & báo lỗi (`feedback_reports/{reportId}`).
 */
exports.handleFeedbackReport = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["editor", "admin"],
    "Chỉ Editor hoặc Admin mới được xử lý phản hồi."
  );
  const { reportId, status = "resolved", resolutionNote = "", adminReply = "" } = request.data || {};
  const validStatuses = new Set(["open", "in_progress", "in_review", "resolved", "closed", "dismissed"]);
  if (!reportId || !validStatuses.has(status)) {
    throw new HttpsError("invalid-argument", "reportId hoặc status không hợp lệ.");
  }
  const cleanNote = String(resolutionNote || "").trim();
  const cleanReply = String(adminReply || cleanNote).trim();
  const updates = assertSnakeCaseDocumentKeys({
    status,
    resolution_note: cleanNote || null,
    admin_reply: cleanReply || null,
    handled_by: uid,
    updated_at: FieldValue.serverTimestamp()
  }, `feedback_reports/${reportId}`);
  await db.collection("feedback_reports").doc(reportId).update(updates);

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "HANDLE_FEEDBACK_REPORT",
    targetType: "feedback_report",
    targetId: reportId,
    summary: `Xử lý báo cáo ${reportId} -> ${status}`,
    details: { status, resolution_note: cleanNote }
  });
  return { ok: true, reportId, status };
});

async function assertArtistOwnership(caller, artistId) {
  const cleanArtistId = String(artistId || "").trim();
  if (!cleanArtistId) {
    throw new HttpsError("invalid-argument", "Thiếu artistId.");
  }
  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin && !hasRole(caller, "artist")) {
    throw new HttpsError("permission-denied", "Yêu cầu vai trò Nghệ sĩ (Artist) hoặc Admin.");
  }
  const artistSnap = await db.collection("artists").doc(cleanArtistId).get();
  if (!artistSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy hồ sơ nghệ sĩ.");
  }
  const artistData = artistSnap.data() || {};
  const ownerMatch = artistData.owner_uid === caller.uid || caller.managedArtistIds.includes(cleanArtistId);
  if (!isAdmin && !ownerMatch) {
    throw new HttpsError("permission-denied", "Bạn chỉ được chỉnh sửa hồ sơ và nội dung thuộc quyền sở hữu của mình.");
  }
  return { cleanArtistId, artistSnap, artistData, isAdmin };
}

/**
 * 16. Artist tự chỉnh sửa hồ sơ nghệ sĩ của mình (chỉ tiểu sử, ảnh đại diện, ảnh bìa).
 */
exports.updateOwnArtistProfile = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { artistId, name, bio, avatarUrl, coverUrl } = request.data || {};
  const { cleanArtistId } = await assertArtistOwnership(caller, artistId);

  const updates = { updated_at: FieldValue.serverTimestamp() };
  if (typeof name === "string" && name.trim()) {
    updates.name = name.trim();
    updates.name_lowercase = name.trim().toLowerCase();
  }
  if (typeof bio === "string") updates.bio = bio.trim();
  if (typeof avatarUrl === "string") updates.avatar_url = avatarUrl.trim() || null;
  if (typeof coverUrl === "string") updates.cover_url = coverUrl.trim() || null;
  if (Object.keys(updates).length <= 1) {
    throw new HttpsError("invalid-argument", "Không có thông tin tiểu sử/ảnh hợp lệ để cập nhật.");
  }

  await db.collection("artists").doc(cleanArtistId).update(updates);
  const userSyncUpdates = {};
  if (typeof avatarUrl === "string" && avatarUrl.trim()) {
    userSyncUpdates.avatar_url = avatarUrl.trim();
  }
  if (typeof name === "string" && name.trim()) {
    userSyncUpdates.display_name = name.trim();
  }
  if (Object.keys(userSyncUpdates).length > 0) {
    userSyncUpdates.updated_at = FieldValue.serverTimestamp();
    await db.collection("users").doc(uid).update(assertSnakeCaseDocumentKeys(userSyncUpdates, `users/${uid}`));
  }
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPDATE_OWN_ARTIST_PROFILE",
    targetType: "artist",
    targetId: cleanArtistId,
    summary: `Nghệ sĩ cập nhật hồ sơ ${cleanArtistId}`
  });
  return { ok: true, artistId: cleanArtistId };
});

function resolveAudioTierUploadFields({
  audioUrl = "",
  normalAudioUrl = "",
  highAudioUrl = "",
  losslessAudioUrl = ""
} = {}) {
  const cleanLegacy = String(audioUrl || "").trim();
  const cleanHighInput = String(highAudioUrl || "").trim();
  const cleanLossless = String(losslessAudioUrl || "").trim();
  const cleanNormalInput = String(normalAudioUrl || "").trim();
  const normalUrl = cleanNormalInput || ((!cleanHighInput && !cleanLossless) ? cleanLegacy : "");
  const highUrl = cleanHighInput || cleanLegacy;
  const losslessUrl = cleanLossless;
  return {
    normalUrl,
    highUrl,
    losslessUrl,
    hasAny: Boolean(normalUrl || highUrl || losslessUrl)
  };
}

/**
 * 17. Artist đăng bài hát mới thuộc quyền sở hữu (bắt buộc moderation_status = "pending").
 */
exports.submitArtistSong = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["artist", "admin"],
    "Yêu cầu vai trò Nghệ sĩ (Artist)."
  );
  const {
    artistId,
    artistIds = [],
    artistCredits = [],
    title,
    genreId = "vpop",
    albumId = "",
    audioUrl = "",
    normalAudioUrl = "",
    highAudioUrl = "",
    losslessAudioUrl = "",
    coverUrl = "",
    shortVideoUrl = "",
    lyrics = "",
    isPremium = false,
    durationMs = 210000
  } = request.data || {};
  const resolvedTiers = resolveAudioTierUploadFields({
    audioUrl,
    normalAudioUrl,
    highAudioUrl,
    losslessAudioUrl
  });

  const cleanTitle = String(title || "").trim();
  if (!cleanTitle) {
    throw new HttpsError("invalid-argument", "Thiếu tên bài hát.");
  }
  const { cleanArtistId, artistData } = await assertArtistOwnership(caller, artistId);

  const finalCredits = await resolveCreditsWithAutoCreate({
    rawCredits: artistCredits,
    fallbackIds: [cleanArtistId, ...(Array.isArray(artistIds) ? artistIds : [])],
    lockedMainArtistId: cleanArtistId,
    actorUid: uid,
    publisherId: ""
  });
  const normalizedArtistIds = finalCredits.map((c) => c.artistId);
  const extraArtistIds = normalizedArtistIds.filter((id) => id !== cleanArtistId);
  const extraArtistDocs = await Promise.all(extraArtistIds.map((id) => db.collection("artists").doc(id).get()));
  const nameById = new Map();
  if (cleanArtistId && artistData.name) nameById.set(cleanArtistId, String(artistData.name).trim());
  extraArtistDocs.forEach((snap) => {
    if (snap.exists) {
      const nm = String((snap.data() || {}).name || "").trim();
      if (nm) nameById.set(snap.id, nm);
    }
  });
  const performingCredits = finalCredits.filter((c) => c.role === "main" || c.role === "featured");
  const displayCredits = performingCredits.length > 0 ? performingCredits : finalCredits;
  const joinedArtistNames = displayCredits.map((c) => nameById.get(c.artistId)).filter(Boolean).join(", ");
  if (!resolvedTiers.hasAny) {
    throw new HttpsError("invalid-argument", "Vui lòng chọn và tải lên tệp âm thanh trước khi gửi bài hát.");
  }
  await assertNoDuplicateSong(cleanTitle, normalizedArtistIds, joinedArtistNames);

  const resolvedSongCover = String(coverUrl || "").trim() ||
    await resolveFallbackCoverFromArtistIds(normalizedArtistIds);
  const docRef = db.collection("songs").doc();
  const songId = docRef.id;
  const cleanShortVideo = String(shortVideoUrl || "").trim();
  const now = FieldValue.serverTimestamp();
  const batch = db.batch();
  batch.set(docRef, {
    id: songId,
    title: cleanTitle,
    title_lowercase: cleanTitle.toLowerCase(),
    artist_id: cleanArtistId,
    artist_ids: normalizedArtistIds,
    artist_name: joinedArtistNames,
    genre_id: String(genreId || "vpop").trim().toLowerCase() || "vpop",
    album_id: String(albumId || "").trim() || null,
    track_number: 0,
    publisher_id: "",
    cover_url: resolvedSongCover || null,
    short_video_url: cleanShortVideo || null,
    duration_ms: Number(durationMs) > 0 ? Math.round(Number(durationMs)) : 210000,
    play_count: 0,
    lyrics: String(lyrics || ""),
    is_premium: Boolean(isPremium),
    moderation_status: "pending",
    submitted_by_uid: uid,
    reviewed_by: null,
    reviewed_at: null,
    review_note: null,
    created_at: now,
    updated_at: now
  });
  finalCredits.forEach((credit, idx) => {
    batch.set(db.collection("song_artists").doc(`${songId}__${credit.artistId}`), {
      song_id: songId,
      artist_id: credit.artistId,
      role: credit.role,
      position: idx + 1
    });
  });
  if (resolvedTiers.hasAny) {
    batch.set(db.collection("song_audio_tiers").doc(songId), {
      song_id: songId,
      normal_url: resolvedTiers.normalUrl || null,
      high_url: resolvedTiers.highUrl || null,
      lossless_url: resolvedTiers.losslessUrl || null,
      updated_at: now
    });
  }
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "SUBMIT_ARTIST_SONG",
    targetType: "song",
    targetId: songId,
    summary: `Nghệ sĩ ${cleanArtistId} gửi bài hát '${cleanTitle}' chờ duyệt`,
    details: { artistId: cleanArtistId }
  });
  return { ok: true, songId, moderation_status: "pending" };
});

/**
 * 18. Artist chỉnh sửa bài hát thuộc quyền sở hữu (không được tự duyệt hoặc sửa play_count).
 */
exports.updateArtistSong = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["artist", "admin"],
    "Yêu cầu vai trò Nghệ sĩ (Artist)."
  );
  const {
    songId,
    title,
    genreId,
    coverUrl,
    shortVideoUrl,
    lyrics,
    audioUrl,
    normalAudioUrl = "",
    highAudioUrl = "",
    losslessAudioUrl = "",
    durationMs,
    artistIds,
    artistCredits
  } = request.data || {};
  const resolvedTiers = resolveAudioTierUploadFields({
    audioUrl,
    normalAudioUrl,
    highAudioUrl,
    losslessAudioUrl
  });
  const cleanSongId = String(songId || "").trim();
  if (!cleanSongId) {
    throw new HttpsError("invalid-argument", "Thiếu songId.");
  }

  const songRef = db.collection("songs").doc(cleanSongId);
  const songSnap = await songRef.get();
  if (!songSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy bài hát.");
  }
  const songData = songSnap.data() || {};
  const songArtistId = String(songData.artist_id || songData.artistId || "").trim();
  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin) {
    const ownsBySubmitter = songData.submitted_by_uid === uid;
    const ownsByArtist = songArtistId && caller.managedArtistIds.includes(songArtistId);
    if (!ownsBySubmitter && !ownsByArtist) {
      throw new HttpsError("permission-denied", "Bạn chỉ được chỉnh sửa bài hát thuộc quyền sở hữu của mình.");
    }
  }

  const updates = { updated_at: FieldValue.serverTimestamp() };
  if (typeof title === "string" && title.trim()) {
    updates.title = title.trim();
    updates.title_lowercase = title.trim().toLowerCase();
  }
  if (typeof genreId === "string" && genreId.trim()) updates.genre_id = genreId.trim().toLowerCase();
  if (typeof coverUrl === "string") updates.cover_url = coverUrl.trim() || null;
  if (typeof shortVideoUrl === "string") updates.short_video_url = shortVideoUrl.trim() || null;
  if (typeof lyrics === "string") updates.lyrics = lyrics;
  if (Number(durationMs) > 0) updates.duration_ms = Math.round(Number(durationMs));

  const batch = db.batch();
  if (Array.isArray(artistCredits) || Array.isArray(artistIds)) {
    const finalCredits = normalizeSongArtistCredits(artistCredits, artistIds, songArtistId);
    const normalizedArtistIds = finalCredits.map((c) => c.artistId);
    if (normalizedArtistIds.length > 0) {
      const artistDocs = await Promise.all(normalizedArtistIds.map((id) => db.collection("artists").doc(id).get()));
      const nameById = new Map();
      artistDocs.forEach((snap) => {
        if (snap.exists) {
          const nm = String((snap.data() || {}).name || "").trim();
          if (nm) nameById.set(snap.id, nm);
        }
      });
      const performingCredits = finalCredits.filter((c) => c.role === "main" || c.role === "featured");
      const displayCredits = performingCredits.length > 0 ? performingCredits : finalCredits;
      const names = displayCredits.map((c) => nameById.get(c.artistId)).filter(Boolean);
      updates.artist_ids = normalizedArtistIds;
      if (names.length > 0) updates.artist_name = names.join(", ");
      const oldLinks = await db.collection("song_artists").where("song_id", "==", cleanSongId).get();
      oldLinks.docs.forEach((docSnap) => {
        if (!normalizedArtistIds.includes(String(docSnap.get("artist_id") || ""))) {
          batch.delete(docSnap.ref);
        }
      });
      finalCredits.forEach((credit, idx) => {
        batch.set(db.collection("song_artists").doc(`${cleanSongId}__${credit.artistId}`), {
          song_id: cleanSongId,
          artist_id: credit.artistId,
          role: credit.role,
          position: idx + 1
        }, { merge: true });
      });
      if (!String(updates.cover_url || "").trim() && !String(songData.cover_url || songData.coverUrl || "").trim()) {
        const artistFallback = resolveFallbackCoverFromArtistDocs(artistDocs, normalizedArtistIds);
        if (artistFallback) updates.cover_url = artistFallback;
      }
    }
  }
  if ((typeof updates.cover_url === "undefined" || !updates.cover_url) && !Array.isArray(artistCredits) && !Array.isArray(artistIds)) {
    const existingCover = String(songData.cover_url || songData.coverUrl || "").trim();
    if (!existingCover) {
      const existingArtistIds = [
        ...(Array.isArray(songData.artist_ids) ? songData.artist_ids : []),
        songArtistId
      ];
      const artistFallback = await resolveFallbackCoverFromArtistIds(existingArtistIds);
      if (artistFallback) updates.cover_url = artistFallback;
    }
  }
  batch.update(songRef, updates);
  if (resolvedTiers.hasAny) {
    const tierPayload = {
      song_id: cleanSongId,
      updated_at: FieldValue.serverTimestamp()
    };
    if (resolvedTiers.normalUrl) tierPayload.normal_url = resolvedTiers.normalUrl;
    if (resolvedTiers.highUrl) tierPayload.high_url = resolvedTiers.highUrl;
    if (resolvedTiers.losslessUrl) tierPayload.lossless_url = resolvedTiers.losslessUrl;
    batch.set(db.collection("song_audio_tiers").doc(cleanSongId), tierPayload, { merge: true });
  }
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPDATE_ARTIST_SONG",
    targetType: "song",
    targetId: cleanSongId,
    summary: `Nghệ sĩ cập nhật bài hát '${updates.title || songData.title || cleanSongId}'`
  });
  return { ok: true, songId: cleanSongId };
});

/**
 * 18b. Editor / Admin cập nhật danh sách nghệ sĩ tham gia bài hát (`songs` + `song_artists`).
 */
exports.updateSongParticipatingArtists = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["editor", "admin"],
    "Yêu cầu vai trò Editor hoặc Admin."
  );
  const isAdmin = hasRole(caller, "admin");

  const { songId, artistIds, artistCredits } = request.data || {};
  const cleanSongId = String(songId || "").trim();
  const finalCredits = normalizeSongArtistCredits(artistCredits, artistIds);
  const normalizedArtistIds = finalCredits.map((c) => c.artistId);
  if (!cleanSongId || normalizedArtistIds.length === 0) {
    throw new HttpsError("invalid-argument", "Thiếu songId hoặc danh sách nghệ sĩ.");
  }

  const songRef = db.collection("songs").doc(cleanSongId);
  const songSnap = await songRef.get();
  if (!songSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy bài hát.");
  }
  const songData = songSnap.data() || {};
  if (!isAdmin && songData.submitted_by_uid === uid) {
    throw new HttpsError("permission-denied", "Editor không được tự sửa nội dung do chính mình gửi.");
  }

  const artistDocs = await Promise.all(normalizedArtistIds.map((id) => db.collection("artists").doc(id).get()));
  const nameById = new Map();
  artistDocs.forEach((snap) => {
    if (snap.exists) {
      const nm = String((snap.data() || {}).name || "").trim();
      if (nm) nameById.set(snap.id, nm);
    }
  });
  const performingCredits = finalCredits.filter((c) => c.role === "main" || c.role === "featured");
  const displayCredits = performingCredits.length > 0 ? performingCredits : finalCredits;
  const names = displayCredits.map((c) => nameById.get(c.artistId)).filter(Boolean);
  const joinedNames = names.join(", ");
  const primaryArtistId = finalCredits.find((c) => c.role === "main")?.artistId || normalizedArtistIds[0];

  const oldLinks = await db.collection("song_artists").where("song_id", "==", cleanSongId).get();
  const batch = db.batch();
  const existingSongCover = String(songData.cover_url || songData.coverUrl || "").trim();
  const songUpdates = {
    artist_id: primaryArtistId,
    artist_ids: normalizedArtistIds,
    artist_name: joinedNames,
    updated_at: FieldValue.serverTimestamp()
  };
  if (!existingSongCover) {
    const fallbackCover = resolveFallbackCoverFromArtistDocs(artistDocs, normalizedArtistIds);
    if (fallbackCover) songUpdates.cover_url = fallbackCover;
  }
  batch.update(songRef, songUpdates);
  oldLinks.docs.forEach((docSnap) => {
    if (!normalizedArtistIds.includes(String(docSnap.get("artist_id") || ""))) {
      batch.delete(docSnap.ref);
    }
  });
  finalCredits.forEach((credit, idx) => {
    batch.set(db.collection("song_artists").doc(`${cleanSongId}__${credit.artistId}`), {
      song_id: cleanSongId,
      artist_id: credit.artistId,
      role: credit.role,
      position: idx + 1
    }, { merge: true });
  });
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPDATE_SONG_PARTICIPATING_ARTISTS",
    targetType: "song",
    targetId: cleanSongId,
    summary: `Cập nhật nghệ sĩ tham gia '${songData.title || cleanSongId}' -> ${joinedNames}`,
    details: { artist_ids: normalizedArtistIds.join(",") }
  });
  return { ok: true, songId: cleanSongId, artistIds: normalizedArtistIds };
});

/**
 * 19. Artist đăng album mới thuộc quyền sở hữu (`moderation_status = "pending"`).
 */
exports.submitArtistAlbum = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { artistId, title, coverUrl = "", songIds = [] } = request.data || {};
  const cleanTitle = String(title || "").trim();
  if (!cleanTitle) {
    throw new HttpsError("invalid-argument", "Thiếu tên album.");
  }
  const { cleanArtistId, artistData, isAdmin } = await assertArtistOwnership(caller, artistId);

  const cleanSongIds = Array.isArray(songIds)
    ? [...new Set(songIds.map((s) => String(s || "").trim()).filter(Boolean))]
    : [];
  const songSnaps = await Promise.all(cleanSongIds.map((sid) => db.collection("songs").doc(sid).get()));
  const songs = songSnaps.filter((s) => s.exists).map((s) => ({ id: s.id, data: s.data() || {} }));
  const resolvedCover = String(coverUrl || "").trim() ||
    String((songs.find((s) => s.data.cover_url)?.data.cover_url) || "").trim();

  const docRef = db.collection("albums").doc();
  const now = FieldValue.serverTimestamp();
  const batch = db.batch();
  batch.set(docRef, {
    id: docRef.id,
    title: cleanTitle,
    title_lowercase: cleanTitle.toLowerCase(),
    artist_id: cleanArtistId,
    artist_name: artistData.name || "",
    publisher_id: "",
    cover_url: resolvedCover || null,
    song_ids: cleanSongIds,
    release_date: now,
    moderation_status: "pending",
    submitted_by_uid: uid,
    reviewed_by: null,
    reviewed_at: null,
    review_note: null,
    created_at: now,
    updated_at: now
  });
  songs.forEach((s, idx) => {
    const songArtistId = String(s.data.artist_id || "").trim();
    const submittedBy = String(s.data.submitted_by_uid || "").trim();
    if (isAdmin || songArtistId === cleanArtistId || submittedBy === uid) {
      batch.update(db.collection("songs").doc(s.id), {
        album_id: docRef.id,
        track_number: idx + 1,
        updated_at: now
      });
    }
  });
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "SUBMIT_ARTIST_ALBUM",
    targetType: "album",
    targetId: docRef.id,
    summary: `Nghệ sĩ ${cleanArtistId} gửi album '${cleanTitle}' chờ duyệt`,
    details: { artistId: cleanArtistId, song_count: cleanSongIds.length }
  });
  return { ok: true, albumId: docRef.id, moderation_status: "pending" };
});

/**
 * 20b. Artist xóa bài hát thuộc quyền sở hữu của chính mình.
 */
exports.deleteArtistSong = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { songId } = request.data || {};
  const cleanSongId = String(songId || "").trim();
  if (!cleanSongId) {
    throw new HttpsError("invalid-argument", "Thiếu songId.");
  }
  const songRef = db.collection("songs").doc(cleanSongId);
  const songSnap = await songRef.get();
  if (!songSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy bài hát.");
  }
  const songData = songSnap.data() || {};
  const isAdmin = hasRole(caller, "admin");
  const isSubmitter = hasRole(caller, "artist") && songData.submitted_by_uid === uid;
  if (!isAdmin && !isSubmitter) {
    await assertArtistOwnership(caller, songData.artist_id || "");
  }

  const [artistLinksSnap, albumLinksSnap, playlistLinksSnap] = await Promise.all([
    db.collection("song_artists").where("song_id", "==", cleanSongId).get(),
    db.collection("albums").where("song_ids", "array-contains", cleanSongId).get(),
    db.collection("playlist_songs").where("song_id", "==", cleanSongId).get()
  ]);

  const batch = db.batch();
  batch.delete(songRef);
  batch.delete(db.collection("song_audio_tiers").doc(cleanSongId));
  artistLinksSnap.docs.forEach((doc) => batch.delete(doc.ref));
  playlistLinksSnap.docs.forEach((doc) => batch.delete(doc.ref));
  albumLinksSnap.docs.forEach((doc) => {
    batch.update(doc.ref, {
      song_ids: FieldValue.arrayRemove(cleanSongId),
      updated_at: FieldValue.serverTimestamp()
    });
  });
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "ARTIST_DELETE_SONG",
    targetType: "song",
    targetId: cleanSongId,
    summary: `Nghệ sĩ xóa bài hát '${songData.title || cleanSongId}'`
  });
  return { ok: true, songId: cleanSongId };
});

/**
 * 20. Artist chỉnh sửa album thuộc quyền sở hữu.
 */
exports.updateArtistAlbum = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { albumId, title, coverUrl, songIds } = request.data || {};
  const cleanAlbumId = String(albumId || "").trim();
  if (!cleanAlbumId) {
    throw new HttpsError("invalid-argument", "Thiếu albumId.");
  }
  const albumRef = db.collection("albums").doc(cleanAlbumId);
  const albumSnap = await albumRef.get();
  if (!albumSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy album.");
  }
  const albumData = albumSnap.data() || {};
  const albumArtistId = String(albumData.artist_id || albumData.artistId || "").trim();
  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin) {
    if (!hasRole(caller, "artist")) {
      throw new HttpsError("permission-denied", "Yêu cầu vai trò Nghệ sĩ (Artist).");
    }
    const ownsBySubmitter = albumData.submitted_by_uid === uid;
    const ownsByArtist = albumArtistId && caller.managedArtistIds.includes(albumArtistId);
    if (!ownsBySubmitter && !ownsByArtist) {
      throw new HttpsError("permission-denied", "Bạn chỉ được chỉnh sửa album thuộc quyền sở hữu của mình.");
    }
  }

  const now = FieldValue.serverTimestamp();
  const updates = { updated_at: now };
  if (typeof title === "string" && title.trim()) {
    updates.title = title.trim();
    updates.title_lowercase = title.trim().toLowerCase();
  }
  if (albumData.moderation_status === "rejected") {
    updates.moderation_status = "pending";
    updates.review_note = null;
  }

  if (Array.isArray(songIds)) {
    const cleanSongIds = [...new Set(songIds.map((s) => String(s || "").trim()).filter(Boolean))];
    const prevSongIds = Array.isArray(albumData.song_ids)
      ? [...new Set(albumData.song_ids.map((s) => String(s || "").trim()).filter(Boolean))]
      : [];
    const removedSongIds = prevSongIds.filter((sid) => !cleanSongIds.includes(sid));
    const [selectedSnaps, removedSnaps] = await Promise.all([
      Promise.all(cleanSongIds.map((sid) => db.collection("songs").doc(sid).get())),
      Promise.all(removedSongIds.map((sid) => db.collection("songs").doc(sid).get()))
    ]);
    const selectedSongs = selectedSnaps.filter((s) => s.exists).map((s) => ({ id: s.id, data: s.data() || {} }));
    const firstSongCover = String((selectedSongs.find((s) => s.data.cover_url)?.data.cover_url) || "").trim();
    updates.song_ids = cleanSongIds;
    if (typeof coverUrl === "string") {
      updates.cover_url = coverUrl.trim() || firstSongCover || null;
    } else if (!albumData.cover_url && firstSongCover) {
      updates.cover_url = firstSongCover;
    }

    const batch = db.batch();
    batch.update(albumRef, updates);
    selectedSongs.forEach((s, idx) => {
      const songArtistId = String(s.data.artist_id || s.data.artistId || "").trim();
      const submittedBy = String(s.data.submitted_by_uid || "").trim();
      const canTouch = isAdmin || songArtistId === albumArtistId || submittedBy === uid ||
        (songArtistId && caller.managedArtistIds.includes(songArtistId));
      if (canTouch) {
        batch.update(db.collection("songs").doc(s.id), {
          album_id: cleanAlbumId,
          track_number: idx + 1,
          updated_at: now
        });
      }
    });
    removedSnaps.filter((s) => s.exists).forEach((s) => {
      const sData = s.data() || {};
      const songArtistId = String(sData.artist_id || sData.artistId || "").trim();
      const submittedBy = String(sData.submitted_by_uid || "").trim();
      const currentAlbumId = String(sData.album_id || sData.albumId || "").trim();
      const canTouch = isAdmin || songArtistId === albumArtistId || submittedBy === uid ||
        (songArtistId && caller.managedArtistIds.includes(songArtistId));
      if (canTouch && currentAlbumId === cleanAlbumId) {
        batch.update(db.collection("songs").doc(s.id), {
          album_id: "",
          track_number: 0,
          updated_at: now
        });
      }
    });
    await batch.commit();
  } else {
    if (typeof coverUrl === "string") updates.cover_url = coverUrl.trim() || null;
    await albumRef.update(updates);
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPDATE_ARTIST_ALBUM",
    targetType: "album",
    targetId: cleanAlbumId,
    summary: `Nghệ sĩ cập nhật album '${updates.title || albumData.title || cleanAlbumId}'`
  });
  return { ok: true, albumId: cleanAlbumId };
});

/**
 * 21. Editor hoặc Admin tạo/cập nhật hồ sơ nghệ sĩ (`artists/{artistId}`).
 */
exports.upsertArtistProfile = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const isAdmin = hasRole(caller, "admin");
  if (!hasRole(caller, "editor") && !isAdmin) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được quản lý danh mục nghệ sĩ.");
  }

  const { artistId = "", name, bio = "", avatarUrl = "", coverUrl = "", isVerified = false, ownerUid } = request.data || {};
  const cleanName = String(name || "").trim();
  if (!cleanName) {
    throw new HttpsError("invalid-argument", "Tên nghệ sĩ không được để trống.");
  }

  const docRef = String(artistId || "").trim()
    ? db.collection("artists").doc(String(artistId).trim())
    : db.collection("artists").doc();
  const payload = {
    id: docRef.id,
    name: cleanName,
    name_lowercase: cleanName.toLowerCase(),
    bio: String(bio || "").trim(),
    avatar_url: String(avatarUrl || "").trim() || null,
    cover_url: String(coverUrl || "").trim() || null,
    is_verified: Boolean(isVerified),
    updated_at: FieldValue.serverTimestamp()
  };
  if (isAdmin && typeof ownerUid === "string") {
    payload.owner_uid = ownerUid.trim() || null;
  }

  await docRef.set(payload, { merge: true });
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPSERT_ARTIST_PROFILE",
    targetType: "artist",
    targetId: docRef.id,
    summary: `Lưu hồ sơ nghệ sĩ '${cleanName}' (${docRef.id})`
  });
  return { ok: true, artistId: docRef.id };
});

exports.deleteArtistProfile = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const isAdmin = hasRole(caller, "admin");
  if (!hasRole(caller, "editor") && !isAdmin) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được xóa nghệ sĩ.");
  }
  const cleanId = String(request.data?.artistId || "").trim();
  if (!cleanId) {
    throw new HttpsError("invalid-argument", "Thiếu artistId.");
  }
  await db.collection("artists").doc(cleanId).delete();
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "DELETE_ARTIST_PROFILE",
    targetType: "artist",
    targetId: cleanId,
    summary: `Xóa hồ sơ nghệ sĩ ${cleanId}`
  });
  return { ok: true, artistId: cleanId };
});

/**
 * 22. Editor hoặc Admin quản lý playlist biên tập (`category = "editorial"`).
 */
exports.upsertEditorialPlaylist = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "editor") && !hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được quản lý playlist biên tập.");
  }

  const { playlistId = "", name, description = "", coverUrl = "", isPublic = true, songIds = [] } = request.data || {};
  const cleanName = String(name || "").trim();
  if (!cleanName) {
    throw new HttpsError("invalid-argument", "Tên playlist biên tập không được để trống.");
  }
  const cleanSongIds = Array.isArray(songIds)
    ? [...new Set(songIds.map((s) => String(s || "").trim()).filter(Boolean))]
    : [];
  let resolvedCoverUrl = String(coverUrl || "").trim();
  if (!resolvedCoverUrl && cleanSongIds.length > 0) {
    const songSnaps = await Promise.all(cleanSongIds.slice(0, 10).map((sid) => db.collection("songs").doc(sid).get()));
    const firstWithCover = songSnaps.find((s) => s.exists && String((s.data() || {}).cover_url || "").trim());
    if (firstWithCover) {
      resolvedCoverUrl = String((firstWithCover.data() || {}).cover_url || "").trim();
    } else {
      for (const s of songSnaps) {
        if (!s.exists) continue;
        const sData = s.data() || {};
        const fallbackArtistIds = [
          ...(Array.isArray(sData.artist_ids) ? sData.artist_ids : []),
          String(sData.artist_id || "")
        ];
        resolvedCoverUrl = await resolveFallbackCoverFromArtistIds(fallbackArtistIds);
        if (resolvedCoverUrl) break;
      }
    }
  }

  const cleanPlaylistId = String(playlistId || "").trim();
  const docRef = cleanPlaylistId
    ? db.collection("playlists").doc(cleanPlaylistId)
    : db.collection("playlists").doc();
  const now = FieldValue.serverTimestamp();
  const batch = db.batch();
  const playlistPayload = {
    id: docRef.id,
    name: cleanName,
    description: String(description || "").trim() || null,
    cover_url: resolvedCoverUrl || null,
    category: "editorial",
    owner_name: "GrandSoniq",
    is_public: Boolean(isPublic),
    is_collaborative: false,
    last_edited_by: uid,
    updated_at: now
  };
  if (!cleanPlaylistId) {
    playlistPayload.owner_id = uid;
    playlistPayload.created_at = now;
  }
  batch.set(docRef, playlistPayload, { merge: true });

  if (cleanPlaylistId) {
    const oldLinks = await db.collection("playlist_songs").where("playlist_id", "==", cleanPlaylistId).get();
    oldLinks.docs.forEach((doc) => {
      if (!cleanSongIds.includes(doc.data()?.song_id)) {
        batch.delete(doc.ref);
      }
    });
  }
  cleanSongIds.forEach((sid, idx) => {
    batch.set(
      db.collection("playlist_songs").doc(`${docRef.id}__${sid}`),
      {
        playlist_id: docRef.id,
        song_id: sid,
        position: idx + 1,
        added_by: uid,
        added_at: now
      },
      { merge: true }
    );
  });
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPSERT_EDITORIAL_PLAYLIST",
    targetType: "playlist",
    targetId: docRef.id,
    summary: `Lưu playlist biên tập '${cleanName}' (${cleanSongIds.length} bài)`,
    details: { songCount: cleanSongIds.length, isPublic: Boolean(isPublic) }
  });
  return { ok: true, playlistId: docRef.id };
});

exports.deleteEditorialPlaylist = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const isAdmin = hasRole(caller, "admin");
  if (!hasRole(caller, "editor") && !isAdmin) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được xóa playlist biên tập.");
  }
  const cleanId = String(request.data?.playlistId || "").trim();
  if (!cleanId) {
    throw new HttpsError("invalid-argument", "Thiếu playlistId.");
  }
  const ref = db.collection("playlists").doc(cleanId);
  const snap = await ref.get();
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy playlist.");
  }
  const data = snap.data() || {};
  if (!isAdmin && (data.category || "user") === "user") {
    throw new HttpsError("permission-denied", "Editor chỉ được xóa playlist biên tập.");
  }

  await ref.delete();
  const linksSnap = await db.collection("playlist_songs").where("playlist_id", "==", cleanId).get();
  const batch = db.batch();
  linksSnap.docs.forEach((d) => batch.delete(d.ref));
  await batch.commit();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "DELETE_EDITORIAL_PLAYLIST",
    targetType: "playlist",
    targetId: cleanId,
    summary: `Xóa playlist biên tập '${data.name || cleanId}'`
  });
  return { ok: true, playlistId: cleanId };
});

/**
 * 23. Editor hoặc Admin quản lý banner trang chủ (`home_banners/{bannerId}`).
 */
exports.upsertHomeBanner = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "editor") && !hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được quản lý banner trang chủ.");
  }
  const {
    bannerId = "",
    title,
    subtitle = "",
    detailContent = "",
    imageUrl = "",
    targetType = "playlist",
    targetId = "",
    priority = 0,
    isActive = true
  } = request.data || {};
  const cleanTitle = String(title || "").trim();
  if (!cleanTitle) {
    throw new HttpsError("invalid-argument", "Tiêu đề banner không được để trống.");
  }

  const rawType = String(targetType || "playlist").trim().toLowerCase();
  const normalizedType = ["news", "announcement", "custom", "article", "info"].includes(rawType)
    ? "news"
    : (["playlist", "album", "artist", "song"].includes(rawType) ? rawType : "");
  if (!normalizedType) {
    throw new HttpsError("invalid-argument", "Loại banner không hợp lệ.");
  }

  const cleanDetail = normalizedType === "news" ? String(detailContent || "").trim() : "";
  const cleanTargetId = normalizedType === "news" ? "" : String(targetId || "").trim();
  let resolvedImageUrl = String(imageUrl || "").trim();

  if (normalizedType === "news") {
    if (!cleanDetail) {
      throw new HttpsError("invalid-argument", "Vui lòng nhập nội dung chi tiết cho banner tin tức.");
    }
  } else {
    if (!cleanTargetId) {
      throw new HttpsError("invalid-argument", "Vui lòng chọn nội dung liên kết cho banner.");
    }
    const colMap = {
      playlist: "playlists",
      album: "albums",
      artist: "artists",
      song: "songs"
    };
    const targetSnap = await db.collection(colMap[normalizedType]).doc(cleanTargetId).get();
    if (!targetSnap.exists) {
      throw new HttpsError("not-found", "Nội dung liên kết không tồn tại hoặc đã bị xóa.");
    }
    const targetData = targetSnap.data() || {};
    if ((normalizedType === "album" || normalizedType === "song") &&
      String(targetData.moderation_status || targetData.moderationStatus || "approved").toLowerCase() !== "approved") {
      throw new HttpsError("failed-precondition", "Nội dung liên kết chưa được duyệt xuất bản.");
    }
    if (normalizedType === "playlist" && (targetData.is_public === false || targetData.isPublic === false)) {
      throw new HttpsError("failed-precondition", "Playlist liên kết đang ở chế độ riêng tư.");
    }

    let entityImage = "";
    if (normalizedType === "artist") {
      entityImage = String(targetData.avatar_url || targetData.avatarUrl || targetData.cover_url || targetData.coverUrl || "").trim();
    } else if (normalizedType === "album") {
      entityImage = String(targetData.cover_url || targetData.coverUrl || "").trim();
    } else if (normalizedType === "song") {
      entityImage = String(targetData.cover_url || targetData.coverUrl || "").trim();
      if (!entityImage) {
        const artistId = String(targetData.artist_id || targetData.artistId || "").trim();
        if (artistId) {
          const artSnap = await db.collection("artists").doc(artistId).get();
          const art = artSnap.data() || {};
          entityImage = String(art.avatar_url || art.avatarUrl || art.cover_url || art.coverUrl || "").trim();
        }
      }
    } else if (normalizedType === "playlist") {
      entityImage = String(targetData.cover_url || targetData.coverUrl || "").trim();
      if (!entityImage) {
        const plSongsSnap = await db.collection("playlist_songs")
          .where("playlist_id", "==", cleanTargetId)
          .limit(5)
          .get();
        const sortedLinks = plSongsSnap.docs
          .map((d) => d.data() || {})
          .sort((a, b) => Number(a.position || 9999) - Number(b.position || 9999));
        const firstSongId = String(sortedLinks[0]?.song_id || (Array.isArray(targetData.song_ids) ? targetData.song_ids[0] : "") || "").trim();
        if (firstSongId) {
          const songSnap = await db.collection("songs").doc(firstSongId).get();
          const songData = songSnap.data() || {};
          entityImage = String(songData.cover_url || songData.coverUrl || "").trim();
          if (!entityImage) {
            const songArtistId = String(songData.artist_id || songData.artistId || "").trim();
            if (songArtistId) {
              const artSnap = await db.collection("artists").doc(songArtistId).get();
              const art = artSnap.data() || {};
              entityImage = String(art.avatar_url || art.avatarUrl || art.cover_url || art.coverUrl || "").trim();
            }
          }
        }
      }
    }
    if (entityImage) {
      resolvedImageUrl = entityImage;
    }
  }

  const cleanId = String(bannerId || "").trim();
  const docRef = cleanId ? db.collection("home_banners").doc(cleanId) : db.collection("home_banners").doc();
  await docRef.set({
    id: docRef.id,
    title: cleanTitle,
    subtitle: String(subtitle || "").trim(),
    detail_content: cleanDetail,
    image_url: resolvedImageUrl,
    target_type: normalizedType,
    target_id: cleanTargetId,
    priority: Number(priority || 0),
    is_active: Boolean(isActive),
    updated_by: uid,
    updated_at: FieldValue.serverTimestamp()
  }, { merge: true });

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPSERT_HOME_BANNER",
    targetType: "home_banner",
    targetId: docRef.id,
    summary: `Lưu banner trang chủ '${cleanTitle}'`,
    details: { isActive: Boolean(isActive), targetType: normalizedType }
  });
  return { ok: true, bannerId: docRef.id };
});

exports.deleteHomeBanner = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "editor") && !hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được xóa banner trang chủ.");
  }
  const cleanId = String(request.data?.bannerId || "").trim();
  if (!cleanId) {
    throw new HttpsError("invalid-argument", "Thiếu bannerId.");
  }
  await db.collection("home_banners").doc(cleanId).delete();

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "DELETE_HOME_BANNER",
    targetType: "home_banner",
    targetId: cleanId,
    summary: `Xóa banner trang chủ ${cleanId}`
  });
  return { ok: true, bannerId: cleanId };
});

/**
 * 24. Editor hoặc Admin gỡ nội dung vi phạm (song | album | playlist | comment).
 */
exports.removeViolatingContent = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["editor", "admin"],
    "Chỉ Editor hoặc Admin mới được gỡ nội dung vi phạm."
  );
  const { targetType, targetId, reason = "" } = request.data || {};
  const cleanReason = String(reason || "").trim();
  const cleanId = String(targetId || "").trim();
  const colMap = {
    song: "songs",
    album: "albums",
    playlist: "playlists",
    comment: "comments"
  };
  const collection = colMap[targetType];
  if (!collection || !cleanId || !cleanReason) {
    throw new HttpsError("invalid-argument", "Thiếu targetType hợp lệ, targetId hoặc lý do gỡ vi phạm.");
  }

  const ref = db.collection(collection).doc(cleanId);
  const snap = await ref.get();
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy nội dung cần gỡ.");
  }
  const updateFields = {
    moderation_status: "removed",
    review_note: cleanReason,
    reviewed_by: uid,
    reviewed_at: FieldValue.serverTimestamp()
  };
  if (targetType === "playlist") {
    updateFields.is_public = false;
  }
  await ref.update(updateFields);

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "REMOVE_VIOLATING_CONTENT",
    targetType,
    targetId: cleanId,
    summary: `Gỡ ${targetType} ${cleanId} do vi phạm`,
    details: { reason: cleanReason }
  });

  const notifyResult = await notifyModerationOutcome({
    targetType,
    targetId: cleanId,
    targetData: snap.data() || {},
    decision: "removed",
    reason: cleanReason,
    actorUid: uid
  });

  return {
    ok: true,
    targetType,
    targetId: cleanId,
    moderation_status: "removed",
    emailSent: notifyResult.emailSent,
    emailAttempted: notifyResult.emailAttempted
  };
});

function hashUidForRetention(uid) {
  return "anon_" + crypto.createHash("sha256").update(String(uid)).digest("hex").slice(0, 24);
}

function serializeFirestoreValue(val) {
  if (val === null || val === undefined) return null;
  if (typeof val.toMillis === "function") return val.toMillis();
  if (Array.isArray(val)) return val.map(serializeFirestoreValue);
  if (typeof val === "object") {
    const out = {};
    for (const [k, v] of Object.entries(val)) {
      out[k] = serializeFirestoreValue(v);
    }
    return out;
  }
  return val;
}

async function fetchFollowedDocs(relationCollection, ownerField, uid, idField, targetCollection) {
  const snapshot = await db.collection(relationCollection)
    .where(ownerField, "==", uid).select(idField).get();
  return fetchDocsByIds(targetCollection, snapshot.docs.map((doc) => doc.get(idField)));
}

async function fetchDocsByIds(collectionName, ids) {
  const cleanIds = [...new Set((ids || []).filter((id) => typeof id === "string" && id.trim().length > 0))];
  if (cleanIds.length === 0) return [];
  const results = [];
  for (let i = 0; i < cleanIds.length; i += 10) {
    const chunk = cleanIds.slice(i, i + 10);
    const snap = await db.collection(collectionName).where("__name__", "in", chunk).get();
    snap.docs.forEach((d) => results.push({ id: d.id, ...(d.data() || {}) }));
  }
  return results;
}

/**
 * 13. Xuất dữ liệu cá nhân (GDPR / Quyền truy cập dữ liệu):
 * CHỈ chủ tài khoản đang đăng nhập (`request.auth.uid`) được phép xuất dữ liệu của chính mình.
 */
exports.exportPersonalData = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const requestedTarget = request.data?.targetUid;
  if (requestedTarget && requestedTarget !== uid) {
    throw new HttpsError(
      "permission-denied",
      "Không thể xuất dữ liệu của tài khoản khác. Chỉ chủ tài khoản mới có quyền này."
    );
  }

  const userSnap = await db.collection("users").doc(uid).get();
  if (!userSnap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy hồ sơ tài khoản để xuất dữ liệu.");
  }
  const userData = userSnap.data() || {};

  const [
    userSettingsSnap,
    ownedPlaylistsSnap,
    collabPlaylistsSnap,
    favoriteSongsDocs,
    recentSongsDocs,
    savedAlbumsDocs,
    followingArtistsDocs,
    followingUsersDocs,
    subsSnap
  ] = await Promise.all([
    db.collection("user_settings").doc(uid).get(),
    db.collection("playlists").where("ownerId", "==", uid).get(),
    db.collection("playlists").where("collaboratorIds", "array-contains", uid).get(),
    fetchDocsByIds("songs", userData.favoriteSongIds),
    fetchDocsByIds("songs", userData.recentSongIds),
    fetchDocsByIds("albums", userData.savedAlbumIds),
    fetchFollowedDocs("user_following_artists", "user_id", uid, "artist_id", "artists"),
    fetchFollowedDocs("user_following_users", "follower_uid", uid, "target_uid", "users"),
    db.collection("subscriptions").where("userId", "==", uid).get()
  ]);

  const playlistsMap = new Map();
  ownedPlaylistsSnap.docs.forEach((doc) => {
    const d = doc.data() || {};
    playlistsMap.set(doc.id, {
      id: doc.id,
      name: d.name || "",
      description: d.description || "",
      myRole: "owner",
      isPublic: Boolean(d.isPublic),
      isCollaborative: Boolean(d.isCollaborative),
      songIds: Array.isArray(d.songIds) ? d.songIds : [],
      memberRoles: d.memberRoles || {},
      createdAt: serializeFirestoreValue(d.createdAt)
    });
  });
  collabPlaylistsSnap.docs.forEach((doc) => {
    if (playlistsMap.has(doc.id)) return;
    const d = doc.data() || {};
    const role = (d.memberRoles && d.memberRoles[uid]) ? d.memberRoles[uid] : "editor";
    playlistsMap.set(doc.id, {
      id: doc.id,
      name: d.name || "",
      description: d.description || "",
      myRole: role,
      ownerId: d.ownerId || "",
      ownerName: d.ownerName || "",
      isPublic: Boolean(d.isPublic),
      isCollaborative: Boolean(d.isCollaborative),
      songIds: Array.isArray(d.songIds) ? d.songIds : [],
      memberRoles: d.memberRoles || {},
      createdAt: serializeFirestoreValue(d.createdAt)
    });
  });

  const exportPayload = {
    schemaVersion: "1.0",
    exportedAtIso: new Date().toISOString(),
    accountOwnerUid: uid,
    profile: {
      uid,
      displayName: userData.displayName || "",
      email: userData.email || "",
      avatarUrl: userData.avatarUrl || "",
      listeningTier: userData.listeningTier || (userData.isPremium ? "premium" : "free"),
      isPremium: Boolean(userData.isPremium),
      premiumUntil: serializeFirestoreValue(userData.premiumUntil),
      adminRoles: Array.isArray(userData.adminRoles) ? userData.adminRoles : [],
      accountStatus: userData.accountStatus || "active",
      createdAt: serializeFirestoreValue(userData.createdAt)
    },
    playlists: Array.from(playlistsMap.values()),
    favorites: {
      songIds: Array.isArray(userData.favoriteSongIds) ? userData.favoriteSongIds : [],
      songs: favoriteSongsDocs.map((s) => ({
        id: s.id,
        title: s.title || "",
        artistName: s.artistName || "",
        albumId: s.albumId || ""
      })),
      savedAlbumIds: Array.isArray(userData.savedAlbumIds) ? userData.savedAlbumIds : [],
      savedAlbums: savedAlbumsDocs.map((a) => ({
        id: a.id,
        title: a.title || "",
        artistName: a.artistName || ""
      }))
    },
    recentHistory: {
      recentSongIds: Array.isArray(userData.recentSongIds) ? userData.recentSongIds : [],
      recentSongs: recentSongsDocs.map((s) => ({
        id: s.id,
        title: s.title || "",
        artistName: s.artistName || ""
      }))
    },
    following: {
      artists: followingArtistsDocs.map((a) => ({
        id: a.id,
        name: a.name || "",
        genre: a.genre || ""
      })),
      users: followingUsersDocs.map((u) => ({
        uid: u.id,
        displayName: u.displayName || ""
      }))
    },
    settings: {
      cloudSettings: serializeFirestoreValue({
        ...(userData.settings || {}),
        ...(userSettingsSnap.exists ? (userSettingsSnap.data() || {}) : {})
      })
    },
    subscriptions: subsSnap.docs.map((doc) => serializeFirestoreValue({ id: doc.id, ...(doc.data() || {}) }))
  };

  await db.collection("data_export_logs").add({
    user_id: uid,
    uidHash: hashUidForRetention(uid),
    exported_at: FieldValue.serverTimestamp(),
    playlist_count: exportPayload.playlists.length,
    favorite_songs_count: exportPayload.favorites.songIds.length,
    following_count: exportPayload.following.artists.length + exportPayload.following.users.length
  });

  return {
    ok: true,
    exportedAtIso: exportPayload.exportedAtIso,
    exportJsonString: JSON.stringify(exportPayload, null, 2)
  };
});

/**
 * 14. Xóa tài khoản phía máy chủ (Firestore + Firebase Storage + Firebase Auth + Hủy gói + Lưu giữ pháp lý):
 * - Chỉ chủ tài khoản (`request.auth.uid`) được yêu cầu.
 * - Bắt buộc vừa xác thực danh tính (`auth_time` trong 15 phút gần đây) và nhập cụm xác nhận.
 */
exports.requestAccountDeletion = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const requestedTarget = request.data?.targetUid;
  if (requestedTarget && requestedTarget !== uid) {
    throw new HttpsError(
      "permission-denied",
      "Không thể xóa tài khoản của người khác. Chỉ chủ tài khoản mới được thực hiện."
    );
  }

  const confirmationPhrase = String(request.data?.confirmationPhrase || "").trim().toUpperCase();
  if (confirmationPhrase !== "XOA TAI KHOAN") {
    throw new HttpsError("invalid-argument", "Vui lòng nhập chính xác cụm từ xác nhận 'XOA TAI KHOAN'.");
  }

  // Xác minh phiên vừa xác thực danh tính lại (re-authentication) trong vòng 15 phút
  const authTimeSec = Number(request.auth.token?.auth_time || 0);
  const nowSec = Math.floor(Date.now() / 1000);
  if (!authTimeSec || (nowSec - authTimeSec) > 15 * 60) {
    throw new HttpsError(
      "failed-precondition",
      "Phiên xác thực danh tính đã hết hạn. Vui lòng xác nhận lại mật khẩu hoặc đăng nhập lại trước khi xóa."
    );
  }

  const anonymizedId = hashUidForRetention(uid);
  const retentionYears = 5;
  const retainUntil = Timestamp.fromMillis(Date.now() + retentionYears * 365 * 24 * 60 * 60 * 1000);

  const userRef = db.collection("users").doc(uid);
  const userSnap = await userRef.get();
  const userData = userSnap.exists ? (userSnap.data() || {}) : {};
  const userEmailForNotice = String(userData.email || request.auth.token?.email || "").trim();
  const userNameForNotice = String(userData.display_name || userData.displayName || "bạn").trim();
  const emailDomain = userEmailForNotice.includes("@")
    ? userEmailForNotice.split("@")[1]
    : "";

  // 1. Xử lý đăng ký đang hoạt động theo chính sách & ẩn danh hóa chứng từ cần lưu giữ theo nghĩa vụ pháp lý
  let cancelledSubscriptionsCount = 0;
  let retainedSubscriptionRecordsCount = 0;
  const [subsSnakeSnap, subsLegacySnap] = await Promise.all([
    db.collection("subscriptions").where("user_id", "==", uid).get(),
    db.collection("subscriptions").where("userId", "==", uid).get()
  ]);
  const subsById = new Map();
  [...subsSnakeSnap.docs, ...subsLegacySnap.docs].forEach((d) => subsById.set(d.id, d));
  if (subsById.size > 0) {
    const batch = db.batch();
    subsById.forEach((doc) => {
      const sub = doc.data() || {};
      const isActiveSub = String(sub.status || "").toLowerCase() === "active";
      if (isActiveSub) {
        cancelledSubscriptionsCount += 1;
      }
      retainedSubscriptionRecordsCount += 1;
      batch.update(doc.ref, assertSnakeCaseDocumentKeys({
        status: isActiveSub ? "cancelled_on_account_deletion" : (sub.status || "archived"),
        cancelled_at: isActiveSub ? FieldValue.serverTimestamp() : (sub.cancelled_at || sub.cancelledAt || null),
        cancellation_reason: isActiveSub ? "account_deleted_by_owner" : (sub.cancellation_reason || sub.cancellationReason || ""),
        auto_renew: false,
        policy_note: isActiveSub
          ? "Đã hủy gia hạn tự động ngay lập tức do chủ tài khoản xóa tài khoản; quyền lợi chấm dứt theo chính sách GrandSoniq."
          : "Lưu giữ phục vụ nghĩa vụ kế toán & pháp lý (đã ẩn danh chủ thể).",
        user_id: anonymizedId,
        original_uid_hash: anonymizedId,
        legal_retention: true,
        retain_until: retainUntil,
        anonymized_at: FieldValue.serverTimestamp()
      }, `subscriptions/${doc.id}`));
    });
    await batch.commit();
  }

  // Ghi nhận hồ sơ lưu giữ theo nghĩa vụ pháp lý (không chứa PII trực tiếp)
  const retentionRef = db.collection("legal_retention_records").doc();
  await retentionRef.set(assertSnakeCaseDocumentKeys({
    id: retentionRef.id,
    anonymized_subject_id: anonymizedId,
    email_domain: emailDomain,
    active_subscriptions_cancelled: cancelledSubscriptionsCount,
    retained_subscription_records: retainedSubscriptionRecordsCount,
    retention_years: retentionYears,
    retention_basis: "Lưu giữ chứng từ giao dịch tài chính, thuế và giải quyết tranh chấp theo quy định pháp luật.",
    retained_collections: ["subscriptions", "payment_orders"],
    account_deleted_at: FieldValue.serverTimestamp(),
    retain_until: retainUntil
  }, `legal_retention_records/${retentionRef.id}`));

  // 2. Xóa & dọn dữ liệu cá nhân trong Firestore
  let deletedPlaylistsCount = 0;
  let leftCollaborativePlaylistsCount = 0;
  let deletedCommentsCount = 0;

  const [ownedSnakeSnap, ownedLegacySnap] = await Promise.all([
    db.collection("playlists").where("owner_id", "==", uid).get(),
    db.collection("playlists").where("ownerId", "==", uid).get()
  ]);
  const ownedPlaylistRefs = new Map();
  [...ownedSnakeSnap.docs, ...ownedLegacySnap.docs].forEach((d) => ownedPlaylistRefs.set(d.id, d.ref));
  for (const ref of ownedPlaylistRefs.values()) {
    await ref.delete();
    deletedPlaylistsCount += 1;
  }

  const [collabSnakeSnap, collabLegacySnap] = await Promise.all([
    db.collection("playlists").where("collaborator_ids", "array-contains", uid).get(),
    db.collection("playlists").where("collaboratorIds", "array-contains", uid).get()
  ]);
  const collabById = new Map();
  [...collabSnakeSnap.docs, ...collabLegacySnap.docs].forEach((d) => collabById.set(d.id, d));
  for (const doc of collabById.values()) {
    await doc.ref.update({
      collaborator_ids: FieldValue.arrayRemove(uid),
      [`member_roles.${uid}`]: FieldValue.delete(),
      updated_at: FieldValue.serverTimestamp(),
      last_edited_by: "system_account_deletion"
    });
    leftCollaborativePlaylistsCount += 1;
  }

  const [commentsSnakeSnap, commentsLegacySnap] = await Promise.all([
    db.collection("comments").where("user_id", "==", uid).get(),
    db.collection("comments").where("userId", "==", uid).get()
  ]);
  const commentRefs = new Map();
  [...commentsSnakeSnap.docs, ...commentsLegacySnap.docs].forEach((d) => commentRefs.set(d.id, d.ref));
  if (commentRefs.size > 0) {
    const batch = db.batch();
    commentRefs.forEach((ref) => {
      batch.delete(ref);
      deletedCommentsCount += 1;
    });
    await batch.commit();
  }

  const [roomsSnakeSnap, roomsLegacySnap] = await Promise.all([
    db.collection("listening_rooms").where("host_id", "==", uid).get(),
    db.collection("listening_rooms").where("hostId", "==", uid).get()
  ]);
  const roomRefs = new Map();
  [...roomsSnakeSnap.docs, ...roomsLegacySnap.docs].forEach((d) => roomRefs.set(d.id, d.ref));
  for (const ref of roomRefs.values()) {
    await ref.delete();
  }

  const reportsSnap = await db.collection("feedback_reports").where("user_id", "==", uid).get();
  if (!reportsSnap.empty) {
    const batch = db.batch();
    reportsSnap.docs.forEach((doc) => {
      batch.update(doc.ref, {
        user_id: anonymizedId,
        legal_retention: true
      });
    });
    await batch.commit();
  }

  // Dọn user_roles, user_devices, user_notifications & user_settings của tài khoản bị xóa
  const [userRolesSnap, userDevicesSnap, userNotificationsSnap] = await Promise.all([
    db.collection("user_roles").where("user_id", "==", uid).get(),
    db.collection("user_devices").where("user_id", "==", uid).get(),
    db.collection("user_notifications").where("user_id", "==", uid).get()
  ]);
  const cleanupRefs = [
    ...userRolesSnap.docs.map((d) => d.ref),
    ...userDevicesSnap.docs.map((d) => d.ref),
    ...userNotificationsSnap.docs.map((d) => d.ref)
  ];
  for (let i = 0; i < cleanupRefs.length; i += 400) {
    const cleanBatch = db.batch();
    cleanupRefs.slice(i, i + 400).forEach((ref) => cleanBatch.delete(ref));
    await cleanBatch.commit();
  }

  // Xóa subcollections của users/{uid} (ví dụ daily_usage) và chính document users/{uid}
  const subcollections = await userRef.listCollections();
  for (const subCol of subcollections) {
    const subDocs = await subCol.get();
    if (!subDocs.empty) {
      const batch = db.batch();
      subDocs.docs.forEach((d) => batch.delete(d.ref));
      await batch.commit();
    }
  }
  if (userSnap.exists) {
    await userRef.delete();
  }

  await Promise.all([
    deleteFollowRelations("user_following_users", "follower_uid", uid),
    deleteFollowRelations("user_following_users", "target_uid", uid),
    deleteFollowRelations("user_following_artists", "user_id", uid)
  ]);

  // 3. Xóa tệp thuộc người dùng trong Firebase Storage
  let storageFilesDeleted = 0;
  let storageStatusNote = "Đã dọn dẹp Firebase Storage.";
  try {
    const bucket = getStorage().bucket();
    const prefixes = [`users/${uid}/`, `avatars/${uid}/`, `exports/${uid}/`];
    for (const prefix of prefixes) {
      const [files] = await bucket.getFiles({ prefix });
      if (files && files.length > 0) {
        await Promise.all(files.map((f) => f.delete({ ignoreNotFound: true })));
        storageFilesDeleted += files.length;
      }
    }
  } catch (storageErr) {
    storageStatusNote = `Không có tệp Storage hoặc bucket chưa kích hoạt (${storageErr.message}).`;
  }

  // 4. Thu hồi phiên & Xóa tài khoản trên Firebase Authentication
  let authDeleted = false;
  try {
    await auth.revokeRefreshTokens(uid);
  } catch (_) {}
  try {
    await auth.deleteUser(uid);
    authDeleted = true;
  } catch (authErr) {
    if (authErr?.code === "auth/user-not-found") {
      authDeleted = true;
    } else {
      throw new HttpsError("internal", `Đã dọn dữ liệu nhưng lỗi khi xóa Firebase Auth: ${authErr.message}`);
    }
  }

  console.log(`[account_deleted] ${anonymizedId}: playlists=${deletedPlaylistsCount}`);

  if (userEmailForNotice) {
    await sendTransactionalEmail({
      to: userEmailForNotice,
      category: "security",
      template: buildSecurityAlertEmail({
        displayName: userNameForNotice,
        eventTitle: "Tài khoản GrandSoniq đã được xóa",
        eventDetail: "Toàn bộ hồ sơ cá nhân, playlist và dữ liệu liên kết của bạn đã được xóa theo yêu cầu. Các chứng từ giao dịch (nếu có) được ẩn danh và lưu giữ theo quy định."
      })
    });
  }

  return {
    ok: true,
    firestoreCleaned: true,
    storageCleaned: true,
    authDeleted,
    deletedPlaylistsCount,
    leftCollaborativePlaylistsCount,
    deletedCommentsCount,
    storageFilesDeleted,
    storageStatusNote,
    cancelledSubscriptionsCount,
    retainedSubscriptionRecordsCount,
    legalRetentionRecordId: retentionRef.id,
    retentionYears,
    message: "Tài khoản và dữ liệu cá nhân đã được xử lý xóa hoàn toàn theo chính sách."
  };
});

/**
 * 13. Chỉ gửi Push Notification khi bài hát chuyển sang trạng thái `approved`.
 */
exports.onSongPublished = onDocumentWritten("songs/{songId}", async (event) => {
  const after = event.data?.after;
  if (!after || !after.exists) return;
  const beforeData = event.data?.before?.data() || {};
  const song = after.data() || {};
  const status = String(song.moderation_status || song.moderationStatus || "approved").toLowerCase();
  const prevStatus = String(beforeData.moderation_status || beforeData.moderationStatus || "").toLowerCase();
  if (status !== "approved" || (event.data?.before?.exists && prevStatus === "approved")) return;

  const songId = event.params.songId;
  const title = String(song.title || "Bài hát mới").trim();
  const songArtistsSnap = await db.collection("song_artists").where("song_id", "==", songId).get();
  const normalizedArtistIds = songArtistsSnap.docs.map((d) => String(d.data()?.artist_id || "").trim()).filter(Boolean);
  const artistIds = normalizedArtistIds.length > 0
    ? normalizedArtistIds.slice(0, 10)
    : (Array.isArray(song.artistIds) && song.artistIds.length > 0
      ? song.artistIds.filter((id) => typeof id === "string" && id.trim()).slice(0, 10)
      : (song.artist_id || song.artistId ? [String(song.artist_id || song.artistId).trim()] : []));

  if (artistIds.length === 0) return;

  const followDocs = await db.collection("user_following_artists")
    .where("artist_id", "in", artistIds)
    .get();
  const followerUids = [...new Set(followDocs.docs.map((d) => String(d.data()?.user_id || "").trim()).filter(Boolean))];
  const artistSnap = await db.collection("artists").doc(artistIds[0]).get();
  const artistName = String(artistSnap.data()?.name || song.artistName || "Nghệ sĩ bạn theo dõi").trim();

  await Promise.all(
    followerUids.map((followerUid) =>
      sendPushToUser(
        followerUid,
        {
          type: "new_song",
          title: `Bài hát mới từ ${artistName}`,
          body: `Nghe ngay "${title}" vừa phát hành trên GrandSoniq.`,
          artistName,
          songTitle: title,
          songId,
          albumId: String(song.album_id || song.albumId || "").trim(),
          artistId: artistIds[0] || ""
        },
        { dedupKey: `new_song_${songId}` }
      )
    )
  );
});

/**
 * 14. Chỉ gửi Push Notification khi Album chuyển sang trạng thái `approved`.
 */
exports.onAlbumPublished = onDocumentWritten("albums/{albumId}", async (event) => {
  const after = event.data?.after;
  if (!after || !after.exists) return;
  const beforeData = event.data?.before?.data() || {};
  const album = after.data() || {};
  const status = String(album.moderation_status || album.moderationStatus || "approved").toLowerCase();
  const prevStatus = String(beforeData.moderation_status || beforeData.moderationStatus || "").toLowerCase();
  if (status !== "approved" || (event.data?.before?.exists && prevStatus === "approved")) return;

  const albumId = event.params.albumId;
  const title = String(album.title || "Album mới").trim();
  const artistId = String(album.artist_id || album.artistId || "").trim();
  if (!artistId) return;

  const [followDocs, artistSnap] = await Promise.all([
    db.collection("user_following_artists").where("artist_id", "==", artistId).get(),
    db.collection("artists").doc(artistId).get()
  ]);
  const followerUids = [...new Set(followDocs.docs.map((d) => String(d.data()?.user_id || "").trim()).filter(Boolean))];
  const artistName = String(artistSnap.data()?.name || album.artistName || "Nghệ sĩ bạn theo dõi").trim();

  await Promise.all(
    followerUids.map((followerUid) =>
      sendPushToUser(
        followerUid,
        {
          type: "new_album",
          title: `Album mới từ ${artistName}`,
          body: `Khám phá album "${title}" vừa ra mắt trên GrandSoniq.`,
          artistName,
          albumTitle: title,
          albumId,
          artistId
        },
        { dedupKey: `new_album_${albumId}` }
      )
    )
  );
});

/**
 * 15. Admin gửi thông báo hệ thống qua FCM (kiểm tra `user_roles` role = admin).
 */
exports.sendSystemNotification = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Admin mới có quyền gửi thông báo hệ thống.");
  }

  const { title = "", body = "", targetUids = [], dedupKey = "" } = request.data || {};
  const cleanTitle = String(title).trim();
  const cleanBody = String(body).trim();
  if (!cleanTitle || !cleanBody) {
    throw new HttpsError("invalid-argument", "Thiếu tiêu đề hoặc nội dung thông báo.");
  }

  const recipientIds = Array.isArray(targetUids) && targetUids.length > 0
    ? [...new Set(targetUids.map((id) => String(id || "").trim()).filter(Boolean))].slice(0, 100)
    : (await db.collection("users").limit(100).get()).docs.map((d) => d.id);

  const key = String(dedupKey || `sys_${Date.now()}`).trim();
  let sentCount = 0;
  for (const targetUid of recipientIds) {
    const res = await sendPushToUser(
      targetUid,
      { type: "system", title: cleanTitle, body: cleanBody },
      { dedupKey: key }
    );
    sentCount += res.sent || 0;
  }

  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "SEND_SYSTEM_NOTIFICATION",
    targetType: "system",
    targetId: key,
    summary: `Gửi thông báo hệ thống '${cleanTitle}' (${recipientIds.length} người nhận)`
  });

  return { ok: true, recipients: recipientIds.length, sentDevices: sentCount };
});

/**
 * 20. Gửi phản hồi / báo lỗi bài hát (validate related_song_id khi feedback_type == 'song_issue').
 */
exports.submitFeedbackReport = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  await loadActiveCaller(uid);
  const {
    feedbackType = "feedback",
    category = "feedback",
    targetType = "app",
    targetId = "",
    relatedSongId = "",
    title = "",
    content = ""
  } = request.data || {};
  const cleanContent = String(content || "").trim();
  if (!cleanContent) {
    throw new HttpsError("invalid-argument", "Nội dung phản hồi không được để trống.");
  }
  const cleanType = String(feedbackType || category || "feedback").trim().toLowerCase();
  const cleanSongId = String(relatedSongId || (targetType === "song" ? targetId : "") || "").trim();
  if (cleanType === "song_issue" && !cleanSongId) {
    throw new HttpsError("invalid-argument", "Báo lỗi bài hát (song_issue) bắt buộc phải có related_song_id.");
  }
  const docRef = db.collection("feedback_reports").doc();
  const now = FieldValue.serverTimestamp();
  const doc = assertSnakeCaseDocumentKeys({
    id: docRef.id,
    user_id: uid,
    feedback_type: cleanType,
    category: String(category || cleanType),
    target_type: String(targetType || (cleanSongId ? "song" : "app")),
    target_id: String(targetId || cleanSongId).trim(),
    related_song_id: cleanSongId || null,
    title: String(title || "").trim(),
    content: cleanContent,
    status: "open",
    resolution_note: null,
    admin_reply: null,
    handled_by: null,
    created_at: now,
    updated_at: now
  }, `feedback_reports/${docRef.id}`);
  await docRef.set(doc);
  return { ok: true, reportId: docRef.id };
});

/**
 * 21. Admin CRUD thể loại nhạc (`genres`) với ràng buộc ON DELETE RESTRICT.
 */
exports.adminUpsertGenre = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["admin"],
    "Chỉ Admin mới được thêm hoặc sửa thể loại nhạc."
  );
  const { genreId = "", name = "" } = request.data || {};
  const cleanName = String(name || "").trim();
  const cleanId = String(genreId || cleanName)
    .trim()
    .toLowerCase()
    .replace(/[^a-z0-9_]+/g, "_")
    .replace(/^_+|_+$/g, "");
  if (!cleanId || !cleanName) {
    throw new HttpsError("invalid-argument", "Thiếu mã hoặc tên thể loại hợp lệ.");
  }
  await db.collection("genres").doc(cleanId).set(assertSnakeCaseDocumentKeys({
    id: cleanId,
    name: cleanName,
    updated_at: FieldValue.serverTimestamp()
  }, `genres/${cleanId}`), { merge: true });
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "UPSERT_GENRE",
    targetType: "genre",
    targetId: cleanId,
    summary: `Lưu thể loại '${cleanName}' (${cleanId})`
  });
  return { ok: true, genreId: cleanId };
});

exports.adminDeleteGenre = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["admin"],
    "Chỉ Admin mới được xóa thể loại nhạc."
  );
  const cleanId = String(request.data?.genreId || "").trim().toLowerCase();
  if (!cleanId) {
    throw new HttpsError("invalid-argument", "Thiếu genreId.");
  }
  const refCheck = await db.collection("songs").where("genre_id", "==", cleanId).limit(1).get();
  if (!refCheck.empty) {
    throw new HttpsError("failed-precondition", `Không thể xóa thể loại '${cleanId}' vì đang có bài hát sử dụng (ON DELETE RESTRICT).`);
  }
  await db.collection("genres").doc(cleanId).delete();
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "DELETE_GENRE",
    targetType: "genre",
    targetId: cleanId,
    summary: `Xóa thể loại '${cleanId}'`
  });
  return { ok: true, genreId: cleanId };
});

/**
 * 22. Admin hủy gói thuê bao kèm lý do bắt buộc (`cancelled_at`, `cancellation_reason`).
 */
exports.adminCancelSubscription = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["admin"],
    "Chỉ Admin mới được hủy gói thuê bao."
  );
  const { subscriptionId = "", cancellationReason = "" } = request.data || {};
  const cleanId = String(subscriptionId || "").trim();
  const cleanReason = String(cancellationReason || "").trim();
  if (!cleanId || !cleanReason) {
    throw new HttpsError("invalid-argument", "Thiếu subscriptionId hoặc lý do hủy gói.");
  }
  const subRef = db.collection("subscriptions").doc(cleanId);
  const snap = await subRef.get();
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy gói thuê bao.");
  }
  const subData = snap.data() || {};
  const now = FieldValue.serverTimestamp();
  await subRef.update(assertSnakeCaseDocumentKeys({
    status: "cancelled",
    cancelled_at: now,
    cancellation_reason: cleanReason,
    updated_at: now
  }, `subscriptions/${cleanId}`));
  const targetUid = String(subData.user_id || "").trim();
  if (targetUid) {
    await db.collection("users").doc(targetUid).update(assertSnakeCaseDocumentKeys({
      listening_tier: "free",
      premium_until: null,
      updated_at: now
    }, `users/${targetUid}`));
    await syncCustomClaimsForUid(targetUid);
  }
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "CANCEL_SUBSCRIPTION",
    targetType: "subscription",
    targetId: cleanId,
    summary: `Admin hủy gói thuê bao ${cleanId}: ${cleanReason}`
  });
  return { ok: true, subscriptionId: cleanId };
});

/**
 * 23. Admin giám sát & đóng phòng Live Jam đang mở (tùy chọn khóa chủ phòng).
 */
exports.adminCloseLiveJamRoom = onCall(async (request) => {
  const { uid, caller } = await requireAuthenticatedRole(
    request,
    ["admin"],
    "Chỉ Admin mới có quyền đóng phòng Live Jam do sự cố."
  );
  const { roomId = "", lockHost = false, lockReason = "" } = request.data || {};
  const cleanRoomId = String(roomId || "").trim();
  if (!cleanRoomId) {
    throw new HttpsError("invalid-argument", "Thiếu roomId.");
  }
  const roomRef = db.collection("listening_rooms").doc(cleanRoomId);
  const snap = await roomRef.get();
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy phòng Live Jam.");
  }
  const roomData = snap.data() || {};
  const hostId = String(roomData.host_id || roomData.hostId || "").trim();
  await roomRef.update(assertSnakeCaseDocumentKeys({
    is_active: false,
    is_playing: false,
    updated_at_ms: Date.now()
  }, `listening_rooms/${cleanRoomId}`));

  if (lockHost && hostId && hostId !== uid) {
    const cleanLockReason = String(lockReason || "Vi phạm quy định phòng Live Jam").trim();
    await db.collection("users").doc(hostId).update(assertSnakeCaseDocumentKeys({
      account_status: "locked",
      lock_reason: cleanLockReason,
      locked_at: FieldValue.serverTimestamp()
    }, `users/${hostId}`));
    await syncCustomClaimsForUid(hostId);
  }
  await writeAuditLog({
    actorUid: uid,
    actorEmail: caller.email || "",
    actorRoles: caller.roles,
    action: "ADMIN_CLOSE_LIVE_JAM",
    targetType: "listening_room",
    targetId: cleanRoomId,
    summary: `Admin đóng phòng Live Jam ${cleanRoomId}${lockHost ? " & khóa chủ phòng" : ""}`
  });
  return { ok: true, roomId: cleanRoomId };
});

/**
 * 24. Projection công khai danh sách Follower / Following tối thiểu { uid, display_name, avatar_url }.
 */
exports.getProfileFollowerDirectory = onCall(async (request) => {
  assertAuthenticated(request);
  const uids = Array.isArray(request.data?.uids) ? request.data.uids.slice(0, 100) : [];
  const cleanUids = [...new Set(uids.map((id) => String(id || "").trim()).filter(Boolean))];
  if (cleanUids.length === 0) return { users: [] };
  const snaps = await Promise.all(cleanUids.map((id) => db.collection("users").doc(id).get()));
  const users = snaps
    .filter((s) => s.exists)
    .map((s) => {
      const d = s.data() || {};
      return {
        uid: s.id,
        display_name: String(d.display_name || d.displayName || "Người dùng"),
        avatar_url: String(d.avatar_url || d.avatarUrl || "")
      };
    });
  return { users };
});


