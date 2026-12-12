const { getMessaging } = require("firebase-admin/messaging");
const { uniqueStrings } = require("./helpers");

const MUSIC_RELEASES_CHANNEL = "grandsoniq_music_releases";
const INVALID_TOKEN_CODES = new Set([
  "messaging/registration-token-not-registered",
  "messaging/invalid-registration-token"
]);
const WHERE_IN_LIMIT = 10;

function extractArtistIds(raw = {}) {
  const explicit = uniqueStrings(raw.artistIds || raw.artist_ids);
  if (explicit.length > 0) return explicit;
  return uniqueStrings([raw.artist_id, raw.artistId]);
}

function extractArtistLabel(raw = {}, fallback = "Nghệ sĩ bạn theo dõi") {
  const names = uniqueStrings(raw.artistNames || raw.artist_names);
  if (names.length > 0) return names.join(", ");
  const single = String(raw.artistName || raw.artist_name || "").trim();
  return single || fallback;
}

function extractSongNotificationInput(songId, songData = {}) {
  const cleanId = String(songId || songData.id || "").trim();
  const artistIds = extractArtistIds(songData);
  const title = String(songData.title || "").trim() || "Bài hát mới";
  const artistLabel = extractArtistLabel(songData);
  const dedupKey = `new_song_${cleanId}`;

  return {
    kind: "song",
    targetId: cleanId,
    artistIds,
    dedupKey,
    payload: {
      type: "new_song",
      title: `${artistLabel} vừa phát hành bài hát mới`,
      body: `Nghe ngay "${title}" trên GrandSoniq.`,
      songId: cleanId,
      albumId: String(songData.album_id ?? songData.albumId ?? "").trim(),
      artistId: artistIds[0] || ""
    }
  };
}

function extractAlbumNotificationInput(albumId, albumData = {}) {
  const cleanId = String(albumId || albumData.id || "").trim();
  const artistIds = extractArtistIds(albumData);
  const title = String(albumData.title || "").trim() || "Album mới";
  const artistLabel = extractArtistLabel(albumData);
  const dedupKey = `new_album_${cleanId}`;

  return {
    kind: "album",
    targetId: cleanId,
    artistIds,
    dedupKey,
    payload: {
      type: "new_album",
      title: `${artistLabel} vừa phát hành album mới`,
      body: `Khám phá album "${title}" ngay hôm nay.`,
      songId: "",
      albumId: cleanId,
      artistId: artistIds[0] || ""
    }
  };
}

async function fetchArtistNamesByIds(db, artistIds) {
  const cleanIds = uniqueStrings(artistIds);
  if (cleanIds.length === 0) return [];
  const snaps = await Promise.all(
    cleanIds.map((artistId) => db.collection("artists").doc(artistId).get())
  );
  return snaps
    .filter((snap) => snap.exists)
    .map((snap) => String(snap.data()?.name || "").trim())
    .filter(Boolean);
}

async function hydrateSongReleaseMetadata(db, songId, songData = {}) {
  const cleanId = String(songId || songData.id || "").trim();
  let artistIds = extractArtistIds(songData);
  if (artistIds.length === 0 && cleanId) {
    const saSnap = await db.collection("song_artists").where("song_id", "==", cleanId).get();
    const sorted = [...(saSnap.docs || [])]
      .map((doc) => doc.data() || {})
      .filter((row) => Boolean(row.artist_id))
      .sort((a, b) => Number(b.artist_role === "primary") - Number(a.artist_role === "primary"));
    artistIds = uniqueStrings(sorted.map((row) => row.artist_id));
  }

  let artistNames = uniqueStrings(songData.artistNames || songData.artist_names);
  if (artistNames.length === 0 && !songData.artistName && artistIds.length > 0) {
    artistNames = await fetchArtistNamesByIds(db, artistIds);
  }

  return {
    ...songData,
    artistIds,
    ...(artistNames.length > 0 ? { artistNames, artistName: artistNames.join(", ") } : {})
  };
}

async function hydrateAlbumReleaseMetadata(db, albumId, albumData = {}) {
  const artistIds = extractArtistIds(albumData);
  let artistNames = uniqueStrings(albumData.artistNames || albumData.artist_names);
  if (artistNames.length === 0 && !albumData.artistName && artistIds.length > 0) {
    artistNames = await fetchArtistNamesByIds(db, artistIds);
  }
  return {
    ...albumData,
    artistIds,
    ...(artistNames.length > 0 ? { artistNames, artistName: artistNames.join(", ") } : {})
  };
}

async function buildRecipientRecord(db, uid) {
  const [settingsSnap, devicesSnap] = await Promise.all([
    db.collection("user_settings").doc(uid).get(),
    db.collection("user_devices").where("user_id", "==", uid).get()
  ]);

  const settingsData = settingsSnap.exists ? settingsSnap.data() || {} : {};
  const notifNewReleases =
    settingsData.notif_new_releases !== undefined
      ? settingsData.notif_new_releases !== false
      : true;

  const tokenToRefs = new Map();
  for (const doc of devicesSnap.docs || []) {
    const data = doc.data() || {};
    const token = String(data.fcm_token || data.fcmToken || "").trim();
    if (!token) continue;
    const refs = tokenToRefs.get(token) || [];
    refs.push(doc.ref);
    tokenToRefs.set(token, refs);
  }

  return {
    uid,
    notifNewReleases,
    tokens: Array.from(tokenToRefs.keys()),
    tokenToRefs
  };
}

async function findFollowerRecipients(db, artistIds) {
  const cleanArtists = uniqueStrings(artistIds);
  if (cleanArtists.length === 0) return [];

  const followerUidSet = new Set();
  for (let i = 0; i < cleanArtists.length; i += WHERE_IN_LIMIT) {
    const chunk = cleanArtists.slice(i, i + WHERE_IN_LIMIT);
    const snap = await db
      .collection("user_following_artists")
      .where("artist_id", "in", chunk)
      .get();
    for (const doc of snap.docs || []) {
      const uid = String(doc.data()?.user_id || "").trim();
      if (uid) followerUidSet.add(uid);
    }
  }

  const uids = Array.from(followerUidSet);
  return Promise.all(uids.map((uid) => buildRecipientRecord(db, uid)));
}

async function deliverToRecipient({
  messaging = getMessaging(),
  recipient,
  dataMap,
  dedupKey = "",
  seenDedupKeys = null,
  dryRun = false
}) {
  if (recipient.notifNewReleases === false) {
    return { sent: 0, failed: 0, skippedMuted: 1, skippedNoTokens: 0, skippedDuplicate: 0 };
  }

  const tokens = uniqueStrings(recipient.tokens);
  if (tokens.length === 0) {
    return { sent: 0, failed: 0, skippedMuted: 0, skippedNoTokens: 1, skippedDuplicate: 0 };
  }

  const compositeDedup = dedupKey ? `${recipient.uid}__${dedupKey}` : "";
  if (compositeDedup && seenDedupKeys?.has(compositeDedup)) {
    return { sent: 0, failed: 0, skippedMuted: 0, skippedNoTokens: 0, skippedDuplicate: 1 };
  }

  if (dryRun) {
    if (compositeDedup) seenDedupKeys?.add(compositeDedup);
    return { sent: tokens.length, failed: 0, skippedMuted: 0, skippedNoTokens: 0, skippedDuplicate: 0 };
  }

  try {
    const response = await messaging.sendEachForMulticast({
      tokens,
      notification: {
        title: dataMap.title,
        body: dataMap.body
      },
      data: dataMap,
      android: {
        priority: "normal",
        notification: {
          channelId: MUSIC_RELEASES_CHANNEL,
          color: "#DFFF73"
        }
      }
    });

    if (compositeDedup) seenDedupKeys?.add(compositeDedup);

    const invalidRefs = [];
    (response.responses || []).forEach((item, index) => {
      const code = item?.error?.code || "";
      if (!item?.success && INVALID_TOKEN_CODES.has(code)) {
        const refs = recipient.tokenToRefs?.get(tokens[index]) || [];
        invalidRefs.push(...refs);
      }
    });

    if (invalidRefs.length > 0) {
      await Promise.all(
        invalidRefs.map((ref) => (typeof ref?.delete === "function" ? ref.delete() : Promise.resolve()))
      );
    }

    return {
      sent: Number(response.successCount || 0),
      failed: Number(response.failureCount || 0),
      skippedMuted: 0,
      skippedNoTokens: 0,
      skippedDuplicate: 0
    };
  } catch (err) {
    console.warn(`[fcm] Lỗi gửi tới ${recipient.uid}:`, err?.message || "unknown");
    return { sent: 0, failed: tokens.length, skippedMuted: 0, skippedNoTokens: 0, skippedDuplicate: 0 };
  }
}

function buildFcmDataMap(payload = {}, notificationId = "") {
  return {
    notificationId: String(notificationId || `${payload.type || "new_song"}_${Date.now()}`),
    type: String(payload.type || "new_song"),
    title: String(payload.title || "GrandSoniq"),
    body: String(payload.body || ""),
    songId: String(payload.songId || ""),
    albumId: String(payload.albumId || ""),
    artistId: String(payload.artistId || ""),
    playlistId: String(payload.playlistId || ""),
    targetRoute: String(payload.targetRoute || ""),
    critical: "false"
  };
}

async function notifyReleaseToFollowers({
  db,
  messaging = getMessaging(),
  artistIds,
  payload,
  dedupKey,
  seenDedupKeys = new Set(),
  dryRun = false
}) {
  const cleanArtists = uniqueStrings(artistIds);
  if (cleanArtists.length === 0) {
    return {
      artistIds: [],
      followersMatched: 0,
      sent: 0,
      failed: 0,
      skippedMuted: 0,
      skippedNoTokens: 0,
      skippedDuplicate: 0,
      dryRun
    };
  }

  const recipients = await findFollowerRecipients(db, cleanArtists);
  let sent = 0;
  let failed = 0;
  let skippedMuted = 0;
  let skippedNoTokens = 0;
  let skippedDuplicate = 0;

  const dataMap = buildFcmDataMap(payload, dedupKey);

  for (const recipient of recipients) {
    const res = await deliverToRecipient({
      messaging,
      recipient,
      dataMap,
      dedupKey,
      seenDedupKeys,
      dryRun
    });
    sent += res.sent;
    failed += res.failed;
    skippedMuted += res.skippedMuted;
    skippedNoTokens += res.skippedNoTokens;
    skippedDuplicate += res.skippedDuplicate;
  }

  return {
    artistIds: cleanArtists,
    followersMatched: recipients.length,
    sent,
    failed,
    skippedMuted,
    skippedNoTokens,
    skippedDuplicate,
    dryRun
  };
}

async function notifyUserById(
  db,
  uid,
  {
    songId = "",
    albumId = "",
    dryRun = false,
    skipDedup = true,
    seenDedupKeys = new Set(),
    messaging = getMessaging()
  } = {}
) {
  const cleanUid = String(uid || "").trim();
  if (!cleanUid) throw new Error("Thiếu uid người nhận.");

  const userRef = db.collection("users").doc(cleanUid);
  const userSnap = await userRef.get();
  if (!userSnap.exists) throw new Error(`Không tìm thấy người dùng: users/${cleanUid}`);

  let input;
  if (albumId) {
    const albSnap = await db.collection("albums").doc(String(albumId).trim()).get();
    if (!albSnap.exists) throw new Error(`Không tìm thấy album: albums/${albumId}`);
    const hydratedAlbum = await hydrateAlbumReleaseMetadata(db, albSnap.id, albSnap.data() || {});
    input = extractAlbumNotificationInput(albSnap.id, hydratedAlbum);
  } else if (songId) {
    const songSnap = await db.collection("songs").doc(String(songId).trim()).get();
    if (!songSnap.exists) throw new Error(`Không tìm thấy bài hát: songs/${songId}`);
    const hydratedSong = await hydrateSongReleaseMetadata(db, songSnap.id, songSnap.data() || {});
    input = extractSongNotificationInput(songSnap.id, hydratedSong);
  } else {
    throw new Error("Cần truyền --album <albumId> hoặc --song <songId> khi gửi test tới --uid.");
  }

  const notificationId = skipDedup ? `${input.dedupKey}_test_${Date.now()}` : input.dedupKey;
  const dataMap = buildFcmDataMap(input.payload, notificationId);
  const recipient = await buildRecipientRecord(db, cleanUid);
  const stats = await deliverToRecipient({
    messaging,
    recipient,
    dataMap,
    dedupKey: skipDedup ? "" : input.dedupKey,
    seenDedupKeys,
    dryRun: Boolean(dryRun)
  });

  return {
    ...input,
    uid: cleanUid,
    notificationId,
    followersMatched: 1,
    dryRun: Boolean(dryRun),
    ...stats
  };
}

async function notifyNewSongData(db, songId, songData, options = {}) {
  const hydrated = await hydrateSongReleaseMetadata(db, songId, songData);
  const input = extractSongNotificationInput(songId, hydrated);
  const stats = await notifyReleaseToFollowers({
    db,
    messaging: options.messaging,
    artistIds: input.artistIds,
    payload: input.payload,
    dedupKey: input.dedupKey,
    seenDedupKeys: options.seenDedupKeys,
    dryRun: Boolean(options.dryRun)
  });
  return { ...input, ...stats };
}

async function notifyNewAlbumData(db, albumId, albumData, options = {}) {
  const hydrated = await hydrateAlbumReleaseMetadata(db, albumId, albumData);
  const input = extractAlbumNotificationInput(albumId, hydrated);
  const stats = await notifyReleaseToFollowers({
    db,
    messaging: options.messaging,
    artistIds: input.artistIds,
    payload: input.payload,
    dedupKey: input.dedupKey,
    seenDedupKeys: options.seenDedupKeys,
    dryRun: Boolean(options.dryRun)
  });
  return { ...input, ...stats };
}

async function notifyNewSongById(db, songId, options = {}) {
  const cleanId = String(songId || "").trim();
  if (!cleanId) throw new Error("Thiếu songId.");
  const snap = await db.collection("songs").doc(cleanId).get();
  if (!snap.exists) throw new Error(`Không tìm thấy bài hát: songs/${cleanId}`);
  return notifyNewSongData(db, cleanId, snap.data() || {}, options);
}

async function notifyNewAlbumById(db, albumId, options = {}) {
  const cleanId = String(albumId || "").trim();
  if (!cleanId) throw new Error("Thiếu albumId.");
  const snap = await db.collection("albums").doc(cleanId).get();
  if (!snap.exists) throw new Error(`Không tìm thấy album: albums/${cleanId}`);
  return notifyNewAlbumData(db, cleanId, snap.data() || {}, options);
}

async function notifyRecentReleases(db, { sinceMinutes = 60, dryRun = false, messaging } = {}) {
  const cutoffMs = Date.now() - Math.max(1, Number(sinceMinutes) || 60) * 60 * 1000;
  const { Timestamp } = require("./helpers").admin.firestore;
  const cutoffTs = Timestamp.fromMillis(cutoffMs);
  const seenDedupKeys = new Set();

  const [songSnap, albumSnap] = await Promise.all([
    db.collection("songs").where("created_at", ">=", cutoffTs).get(),
    db.collection("albums").where("created_at", ">=", cutoffTs).get()
  ]);

  const isApproved = (data = {}) =>
    !data.moderation_status || data.moderation_status === "approved";

  const results = [];
  for (const doc of songSnap.docs || []) {
    const data = doc.data() || {};
    if (!isApproved(data)) continue;
    results.push(
      await notifyNewSongData(db, doc.id, data, { dryRun, messaging, seenDedupKeys })
    );
  }
  for (const doc of albumSnap.docs || []) {
    const data = doc.data() || {};
    if (!isApproved(data)) continue;
    results.push(
      await notifyNewAlbumData(db, doc.id, data, { dryRun, messaging, seenDedupKeys })
    );
  }
  return results;
}

function readHeader(req, name) {
  const headers = req?.headers || {};
  const direct = headers[name] ?? headers[name.toLowerCase()];
  return Array.isArray(direct) ? direct[0] : direct;
}

/**
 * Handler HTTP (tương thích Vercel Serverless / Express) để kích hoạt gửi FCM
 * từ webhook hoặc backend ngoài mà không cần Firebase Blaze Cloud Functions.
 */
async function handleNotifyReleaseHttpRequest(req, res, { db, messaging, secret = process.env.RELEASE_WEBHOOK_SECRET } = {}) {
  const method = String(req?.method || "POST").toUpperCase();
  if (method !== "POST") {
    return res.status(405).json({ error: "Method not allowed" });
  }

  const configuredSecret = String(secret || "").trim();
  if (!configuredSecret) {
    return res.status(500).json({ error: "RELEASE_WEBHOOK_SECRET is not configured" });
  }

  const authHeader = String(readHeader(req, "authorization") || "").trim();
  const customHeader = String(readHeader(req, "x-release-secret") || "").trim();
  const providedSecret = authHeader.startsWith("Bearer ")
    ? authHeader.slice("Bearer ".length).trim()
    : customHeader;

  if (!providedSecret || providedSecret !== configuredSecret) {
    return res.status(401).json({ error: "Unauthorized" });
  }

  try {
    const body = typeof req.body === "string" ? JSON.parse(req.body || "{}") : (req.body || {});
    const dryRun = Boolean(body.dryRun);
    const results = [];

    if (body.songId) {
      results.push(await notifyNewSongById(db, body.songId, { dryRun, messaging }));
    }
    if (body.albumId) {
      results.push(await notifyNewAlbumById(db, body.albumId, { dryRun, messaging }));
    }
    if (!body.songId && !body.albumId) {
      const recent = await notifyRecentReleases(db, {
        sinceMinutes: body.sinceMinutes || 60,
        dryRun,
        messaging
      });
      results.push(...recent);
    }

    return res.status(200).json({ ok: true, results });
  } catch (err) {
    return res.status(400).json({ error: err?.message || "Bad request" });
  }
}

module.exports = {
  MUSIC_RELEASES_CHANNEL,
  extractArtistIds,
  extractArtistLabel,
  extractSongNotificationInput,
  extractAlbumNotificationInput,
  hydrateSongReleaseMetadata,
  hydrateAlbumReleaseMetadata,
  findFollowerRecipients,
  notifyReleaseToFollowers,
  notifyUserById,
  notifyNewSongData,
  notifyNewAlbumData,
  notifyNewSongById,
  notifyNewAlbumById,
  notifyRecentReleases,
  handleNotifyReleaseHttpRequest
};
