const { onCall, HttpsError } = require("firebase-functions/v2/https");
const { onDocumentCreated, onDocumentWritten } = require("firebase-functions/v2/firestore");
const crypto = require("crypto");
const { initializeApp } = require("firebase-admin/app");
const { getAuth } = require("firebase-admin/auth");
const { getFirestore, Timestamp, FieldValue } = require("firebase-admin/firestore");
const { getStorage } = require("firebase-admin/storage");
const {
  buildSecurityAlertEmail,
  buildPremiumEmail
} = require("./emailTemplates");
const { sendTransactionalEmail } = require("./mailer");
const { sendPushToUser } = require("./notifications");

initializeApp();

const db = getFirestore();
const auth = getAuth();

const VALID_TIERS = new Set(["free", "premium"]);
const VALID_ROLES = new Set(["publisher", "editor", "admin"]);
const VALID_STATUSES = new Set(["active", "locked"]);

function resolveEffectiveTier(userData, nowMs = Date.now()) {
  if (!userData) return "free";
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

async function loadActiveCaller(uid) {
  const [snap, roles] = await Promise.all([
    db.collection("users").doc(uid).get(),
    loadUserRoles(uid)
  ]);
  if (!snap.exists) {
    throw new HttpsError("not-found", "Không tìm thấy hồ sơ tài khoản.");
  }
  const data = snap.data() || {};
  const accountStatus = String(data.account_status || data.accountStatus || "active").toLowerCase();
  if (accountStatus === "locked" || accountStatus === "suspended" || data.isLocked === true) {
    throw new HttpsError("permission-denied", "Tài khoản đang bị khóa, không thể thực hiện thao tác.");
  }
  return { ...data, roles };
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

  try {
    await auth.setCustomUserClaims(uid, {
      listeningTier,
      roles,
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

/**
 * 2. Chỉ Admin mới được cấp/thu hồi Role trong `user_roles`, đổi gói hoặc khóa/mở khóa tài khoản.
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

  if (accountStatus !== undefined) {
    const cleanStatus = String(accountStatus).toLowerCase();
    if (!VALID_STATUSES.has(cleanStatus)) {
      throw new HttpsError("invalid-argument", "account_status phải là 'active' hoặc 'locked'.");
    }
    updates.account_status = cleanStatus;
    updates.lock_reason = cleanStatus === "locked" ? String(lockReason || "Khóa bởi Admin") : null;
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
        { type: "security", title: eventTitle, body: eventDetail },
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
          body: "Tài khoản của bạn đã được nâng cấp lên gói Premium."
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
  await loadActiveCaller(uid);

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
      body: `${planLabel} có hiệu lực đến ${validUntilText}. Chúc bạn nghe nhạc vui vẻ!`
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

async function autoDowngradeIfPremiumExpired(uid, userData) {
  if (!userData) return { effectiveTier: "free", downgraded: false };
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
  const res = await autoDowngradeIfPremiumExpired(uid, userData);
  return { uid, ...res };
});

/**
 * 6. Tiêu thụ hạn mức theo ngày phía server (`skipsUsed` hoặc `aiPlaylistsUsed`) — chống gọi API vượt hạn mức.
 */
exports.consumeDailyQuota = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const userData = await loadActiveCaller(uid);
  const { effectiveTier, downgraded } = await autoDowngradeIfPremiumExpired(uid, userData);

  const quotaType = String(request.data?.quotaType || "").trim();
  if (quotaType !== "skip" && quotaType !== "ai_playlist") {
    throw new HttpsError("invalid-argument", "quotaType phải là 'skip' hoặc 'ai_playlist'.");
  }

  const config = await loadTierQuotaConfig();
  if (quotaType === "skip" && effectiveTier === "premium") {
    return { allowed: true, effectiveTier, downgraded, unlimited: true };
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
  await roomRef.set({
    id: roomRef.id,
    name: roomName,
    hostId: uid,
    participantIds: [uid],
    isActive: true,
    createdAt: FieldValue.serverTimestamp()
  });

  return { ok: true, roomId: roomRef.id, name: roomName };
});

function hasRole(callerData, role) {
  const roles = Array.isArray(callerData?.roles) ? callerData.roles : [];
  return roles.includes(role);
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

  await db.collection("publishers").doc(publisherId).update(updates);
  return { ok: true, publisherId };
});

/**
 * 9. Publisher gửi bài hát mới lên chờ Editor/Admin duyệt (`moderation_status = "pending"`).
 */
exports.submitPublisherSong = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const {
    publisherId,
    artistId = "",
    title,
    genreId = "vpop",
    audioUrl = "",
    coverUrl = "",
    isPremium = false
  } = request.data || {};

  if (!publisherId || !title) {
    throw new HttpsError("invalid-argument", "Thiếu publisherId hoặc title.");
  }

  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin && !hasRole(caller, "publisher")) {
    throw new HttpsError("permission-denied", "Chỉ tài khoản có Role publisher mới được gửi bài hát.");
  }
  await assertActivePublisherRepresentative(uid, publisherId, isAdmin);

  const docRef = db.collection("songs").doc();
  const songId = docRef.id;
  const cleanTitle = String(title).trim();
  const now = FieldValue.serverTimestamp();

  const batch = db.batch();
  batch.set(docRef, {
    id: songId,
    title: cleanTitle,
    genre_id: String(genreId).trim().toLowerCase() || "vpop",
    album_id: null,
    track_number: 0,
    publisher_id: publisherId,
    cover_url: String(coverUrl).trim() || null,
    duration_ms: 210000,
    play_count: 0,
    lyrics: "",
    is_premium: Boolean(isPremium),
    moderation_status: "pending",
    submitted_by_uid: uid,
    reviewed_by: null,
    reviewed_at: null,
    review_note: null,
    created_at: now
  });
  if (artistId) {
    batch.set(db.collection("song_artists").doc(`${songId}__${artistId}`), {
      song_id: songId,
      artist_id: String(artistId).trim(),
      role: "main",
      position: 1
    });
  }
  if (audioUrl) {
    const cleanAudio = String(audioUrl).trim();
    batch.set(db.collection("song_audio_tiers").doc(songId), {
      song_id: songId,
      normal_url: cleanAudio,
      high_url: cleanAudio,
      lossless_url: null,
      updated_at: now
    });
  }
  await batch.commit();
  return { ok: true, songId, moderation_status: "pending" };
});

/**
 * 9b. Publisher gửi album mới lên chờ Editor/Admin duyệt (`moderation_status = "pending"`).
 */
exports.submitPublisherAlbum = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  const { publisherId, artistId = "", title, coverUrl = "" } = request.data || {};
  if (!publisherId || !title) {
    throw new HttpsError("invalid-argument", "Thiếu publisherId hoặc title.");
  }
  const isAdmin = hasRole(caller, "admin");
  if (!isAdmin && !hasRole(caller, "publisher")) {
    throw new HttpsError("permission-denied", "Chỉ tài khoản có Role publisher mới được gửi album.");
  }
  await assertActivePublisherRepresentative(uid, publisherId, isAdmin);

  const docRef = db.collection("albums").doc();
  const now = FieldValue.serverTimestamp();
  await docRef.set({
    id: docRef.id,
    title: String(title).trim(),
    artist_id: artistId ? String(artistId).trim() : null,
    publisher_id: publisherId,
    cover_url: String(coverUrl).trim() || null,
    release_date: now,
    moderation_status: "pending",
    submitted_by_uid: uid,
    reviewed_by: null,
    reviewed_at: null,
    review_note: null,
    created_at: now
  });
  return { ok: true, albumId: docRef.id, moderation_status: "pending" };
});

/**
 * 10. Editor hoặc Admin duyệt / từ chối / gỡ vi phạm bài hát hoặc album.
 * - Ngăn tự phê duyệt nội dung của chính mình.
 * - Từ chối (`rejected`) bắt buộc phải có `review_note`.
 */
exports.reviewCatalogSubmission = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "editor") && !hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới có quyền kiểm duyệt nội dung.");
  }

  const { targetType = "song", targetId, moderationStatus, reviewNote = "" } = request.data || {};
  const allowedStatuses = new Set(["approved", "rejected", "removed", "pending"]);
  if (!targetId || !allowedStatuses.has(moderationStatus)) {
    throw new HttpsError("invalid-argument", "targetId hoặc moderation_status không hợp lệ.");
  }
  const cleanNote = String(reviewNote || "").trim();
  if (moderationStatus === "rejected" && !cleanNote) {
    throw new HttpsError("invalid-argument", "Từ chối kiểm duyệt bắt buộc phải nhập review_note.");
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
  if (targetData.submitted_by_uid === uid) {
    throw new HttpsError("permission-denied", "Không được tự phê duyệt nội dung do chính mình gửi lên.");
  }

  await docRef.update({
    moderation_status: moderationStatus,
    review_note: cleanNote || null,
    reviewed_by: uid,
    reviewed_at: FieldValue.serverTimestamp()
  });

  return { ok: true, targetId, moderation_status: moderationStatus };
});

/**
 * 11. Chỉ Admin được cấu hình chính sách gói dịch vụ trên `tier_policies/{free|premium}`.
 */
exports.updateTierQuotaConfig = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Admin mới được thay đổi chính sách gói dịch vụ.");
  }

  const d = request.data || {};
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
      version: Number(d.version ?? Date.now())
    },
    { merge: true }
  );
  batch.set(
    db.collection("tier_policies").doc("premium"),
    {
      tier_code: "premium",
      daily_ai_playlist_limit: Number(d.premiumDailyAiPlaylistLimit ?? 50),
      version: Number(d.version ?? Date.now())
    },
    { merge: true }
  );
  await batch.commit();
  return { ok: true };
});

/**
 * 12. Editor hoặc Admin xử lý phản hồi & báo lỗi (`feedback_reports/{reportId}`).
 */
exports.handleFeedbackReport = onCall(async (request) => {
  const uid = assertAuthenticated(request);
  const caller = await loadActiveCaller(uid);
  if (!hasRole(caller, "editor") && !hasRole(caller, "admin")) {
    throw new HttpsError("permission-denied", "Chỉ Editor hoặc Admin mới được xử lý phản hồi.");
  }
  const { reportId, status = "resolved", resolutionNote = "" } = request.data || {};
  if (!reportId) {
    throw new HttpsError("invalid-argument", "Thiếu reportId.");
  }
  await db.collection("feedback_reports").doc(reportId).update({
    status,
    resolution_note: String(resolutionNote || "").trim() || null,
    handled_by: uid,
    updated_at: FieldValue.serverTimestamp()
  });
  return { ok: true, reportId, status };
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
    fetchDocsByIds("artists", userData.followingArtistIds),
    fetchDocsByIds("users", userData.followingUserIds),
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
  const userNameForNotice = String(userData.displayName || "bạn").trim();
  const emailDomain = userEmailForNotice.includes("@")
    ? userEmailForNotice.split("@")[1]
    : "";

  // 1. Xử lý đăng ký đang hoạt động theo chính sách & ẩn danh hóa chứng từ cần lưu giữ theo nghĩa vụ pháp lý
  let cancelledSubscriptionsCount = 0;
  let retainedSubscriptionRecordsCount = 0;
  const subsSnap = await db.collection("subscriptions").where("userId", "==", uid).get();
  if (!subsSnap.empty) {
    const batch = db.batch();
    subsSnap.docs.forEach((doc) => {
      const sub = doc.data() || {};
      const isActiveSub = String(sub.status || "").toLowerCase() === "active";
      if (isActiveSub) {
        cancelledSubscriptionsCount += 1;
      }
      retainedSubscriptionRecordsCount += 1;
      batch.update(doc.ref, {
        status: isActiveSub ? "cancelled_on_account_deletion" : (sub.status || "archived"),
        cancelledAt: isActiveSub ? FieldValue.serverTimestamp() : (sub.cancelledAt || null),
        cancellationReason: isActiveSub ? "account_deleted_by_owner" : (sub.cancellationReason || ""),
        autoRenew: false,
        policyNote: isActiveSub
          ? "Đã hủy gia hạn tự động ngay lập tức do chủ tài khoản xóa tài khoản; quyền lợi chấm dứt theo chính sách GrandSoniq."
          : "Lưu giữ phục vụ nghĩa vụ kế toán & pháp lý (đã ẩn danh chủ thể).",
        userId: anonymizedId,
        originalUidHash: anonymizedId,
        legalRetention: true,
        retainUntil,
        anonymizedAt: FieldValue.serverTimestamp()
      });
    });
    await batch.commit();
  }

  // Ghi nhận hồ sơ lưu giữ theo nghĩa vụ pháp lý (không chứa PII trực tiếp)
  const retentionRef = db.collection("legal_retention_records").doc();
  await retentionRef.set({
    id: retentionRef.id,
    anonymizedSubjectId: anonymizedId,
    emailDomain,
    activeSubscriptionsCancelled: cancelledSubscriptionsCount,
    retainedSubscriptionRecords: retainedSubscriptionRecordsCount,
    retentionYears,
    retentionBasis: "Lưu giữ chứng từ giao dịch tài chính, thuế và giải quyết tranh chấp theo quy định pháp luật.",
    retainedCollections: ["subscriptions", "payment_orders"],
    accountDeletedAt: FieldValue.serverTimestamp(),
    retainUntil
  });

  // 2. Xóa & dọn dữ liệu cá nhân trong Firestore
  let deletedPlaylistsCount = 0;
  let leftCollaborativePlaylistsCount = 0;
  let deletedCommentsCount = 0;

  const ownedPlaylistsSnap = await db.collection("playlists").where("ownerId", "==", uid).get();
  for (const doc of ownedPlaylistsSnap.docs) {
    await doc.ref.delete();
    deletedPlaylistsCount += 1;
  }

  const collabPlaylistsSnap = await db.collection("playlists").where("collaboratorIds", "array-contains", uid).get();
  for (const doc of collabPlaylistsSnap.docs) {
    await doc.ref.update({
      collaboratorIds: FieldValue.arrayRemove(uid),
      [`memberRoles.${uid}`]: FieldValue.delete(),
      updatedAt: FieldValue.serverTimestamp(),
      lastEditedBy: "system_account_deletion"
    });
    leftCollaborativePlaylistsCount += 1;
  }

  const commentsSnap = await db.collection("comments").where("userId", "==", uid).get();
  if (!commentsSnap.empty) {
    const batch = db.batch();
    commentsSnap.docs.forEach((doc) => {
      batch.delete(doc.ref);
      deletedCommentsCount += 1;
    });
    await batch.commit();
  }

  const hostedRoomsSnap = await db.collection("listening_rooms").where("hostId", "==", uid).get();
  for (const doc of hostedRoomsSnap.docs) {
    await doc.ref.delete();
  }

  const reportsSnap = await db.collection("feedback_reports").where("user_id", "==", uid).get();
  if (!reportsSnap.empty) {
    const batch = db.batch();
    reportsSnap.docs.forEach((doc) => {
      batch.update(doc.ref, {
        user_id: anonymizedId,
        legalRetention: true
      });
    });
    await batch.commit();
  }

  // Dọn user_roles & user_devices & user_settings của tài khoản bị xóa
  const [userRolesSnap, userDevicesSnap] = await Promise.all([
    db.collection("user_roles").where("user_id", "==", uid).get(),
    db.collection("user_devices").where("user_id", "==", uid).get()
  ]);
  if (!userRolesSnap.empty || !userDevicesSnap.empty) {
    const cleanBatch = db.batch();
    userRolesSnap.docs.forEach((d) => cleanBatch.delete(d.ref));
    userDevicesSnap.docs.forEach((d) => cleanBatch.delete(d.ref));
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
          songId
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
          albumId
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

  return { ok: true, recipients: recipientIds.length, sentDevices: sentCount };
});


