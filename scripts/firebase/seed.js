const fs = require("fs");
const path = require("path");
const {
  admin,
  syncPlaylistLinksInCatalog,
  buildGenreDoc,
  buildArtistDoc,
  buildAlbumDoc,
  buildSongDoc,
  buildSongArtistDocs,
  buildSongAudioTierDocs,
  buildPlaylistDoc,
  buildPlaylistSongDocs,
  buildUserDoc,
  buildUserSettingsDoc,
  initFirestore
} = require("./lib/helpers");

const BASE_DIR = __dirname;
const DATA_PATH = path.join(BASE_DIR, "data.json");
const BATCH_LIMIT = 400;

async function commitOperations(db, operations, isDryRun) {
  if (isDryRun) {
    console.log(`[DRY-RUN] Tổng cộng ${operations.length} document sẽ được ghi lên Firestore:`);
    const counts = operations.reduce((acc, op) => {
      acc[op.collection] = (acc[op.collection] || 0) + 1;
      return acc;
    }, {});
    Object.entries(counts).forEach(([col, count]) => {
      console.log(`  • ${col}: ${count} doc`);
    });
    return;
  }

  for (let i = 0; i < operations.length; i += BATCH_LIMIT) {
    const chunk = operations.slice(i, i + BATCH_LIMIT);
    const batch = db.batch();
    for (const op of chunk) {
      const ref = db.collection(op.collection).doc(op.id);
      batch.set(ref, op.data, { merge: true });
    }
    await batch.commit();
  }
}

async function seed() {
  const args = process.argv.slice(2);
  const isDryRun = args.includes("--dry-run");
  const keyArg = args.find((arg) => !arg.startsWith("--"));

  if (!fs.existsSync(DATA_PATH)) {
    throw new Error(`Không tìm thấy file dữ liệu: ${DATA_PATH}`);
  }

  const rawData = JSON.parse(fs.readFileSync(DATA_PATH, "utf8"));
  const baseMs = Date.now();
  const operations = [];
  const syncedCatalog = syncPlaylistLinksInCatalog(rawData.songs || [], rawData.playlists || []);

  (rawData.genres || []).forEach((item) => {
    const doc = buildGenreDoc(item);
    operations.push({ collection: "genres", id: doc.id, data: doc.data });
  });

  (rawData.artists || []).forEach((item, index) => {
    const doc = buildArtistDoc(item, baseMs - index * 60_000);
    operations.push({ collection: "artists", id: doc.id, data: doc.data });
  });

  (rawData.albums || []).forEach((item, index) => {
    const doc = buildAlbumDoc(item, baseMs - index * 60_000);
    operations.push({ collection: "albums", id: doc.id, data: doc.data });
  });

  syncedCatalog.songs.forEach((item, index) => {
    const tsMs = baseMs - index * 60_000;
    const doc = buildSongDoc(item, BASE_DIR, tsMs);
    operations.push({ collection: "songs", id: doc.id, data: doc.data });

    buildSongArtistDocs(item, doc.id).forEach((saDoc) => {
      operations.push({ collection: "song_artists", id: saDoc.id, data: saDoc.data });
    });

    buildSongAudioTierDocs(item, doc.id).forEach((tierDoc) => {
      operations.push({ collection: "song_audio_tiers", id: tierDoc.id, data: tierDoc.data });
    });
  });

  syncedCatalog.playlists.forEach((item, index) => {
    const tsMs = baseMs - index * 60_000;
    const doc = buildPlaylistDoc(item, tsMs);
    operations.push({ collection: "playlists", id: doc.id, data: doc.data });

    buildPlaylistSongDocs(item, doc.id, doc.data.owner_id, tsMs).forEach((psDoc) => {
      operations.push({ collection: "playlist_songs", id: psDoc.id, data: psDoc.data });
    });
  });

  if (rawData.demoUser) {
    const userDoc = buildUserDoc(rawData.demoUser, baseMs);
    const settingsDoc = buildUserSettingsDoc(rawData.demoUser, userDoc.id, baseMs);
    operations.push({ collection: "users", id: userDoc.id, data: userDoc.data });
    operations.push({ collection: "user_settings", id: settingsDoc.id, data: settingsDoc.data });
  }

  const primarySongId = rawData.songs?.[0]?.id || "";
  const primaryUserId = rawData.demoUser?.uid || "user_demo_01";
  const nowTs = admin.firestore.Timestamp.fromMillis(baseMs);
  const oneMonthLaterTs = admin.firestore.Timestamp.fromMillis(
    baseMs + 30 * 24 * 60 * 60 * 1000
  );

  if (primarySongId) {
    operations.push({
      collection: "listening_rooms",
      id: "JAM889",
      data: {
        id: "JAM889",
        host_id: primaryUserId,
        room_name: "Phòng nhạc cuối tuần",
        is_active: true,
        current_song_id: primarySongId,
        is_playing: false,
        position_ms: 0,
        created_at: nowTs,
        updated_at: nowTs
      }
    });

    operations.push({
      collection: "room_members",
      id: `JAM889__${primaryUserId}`,
      data: {
        room_id: "JAM889",
        user_id: primaryUserId,
        joined_at: nowTs
      }
    });

    operations.push({
      collection: "room_queue",
      id: "JAM889__00001",
      data: {
        room_id: "JAM889",
        position: 0,
        song_id: primarySongId,
        added_by: primaryUserId,
        added_at: nowTs
      }
    });
  }

  if (rawData.demoUser) {
    operations.push({
      collection: "subscriptions",
      id: "sub_001",
      data: {
        id: "sub_001",
        user_id: primaryUserId,
        order_id: null,
        amount: 59000,
        status: "active",
        start_date: nowTs,
        end_date: oneMonthLaterTs,
        cancelled_at: null,
        cancellation_reason: null
      }
    });
  }

  const db = isDryRun ? null : initFirestore(BASE_DIR, keyArg);
  await commitOperations(db, operations, isDryRun);

  if (!isDryRun) {
    console.log(`Đã đồng bộ thành công ${operations.length} document lên Firestore.`);
  }
}

seed().catch((err) => {
  console.error("Lỗi khi seed Firestore:", err.message || err);
  process.exit(1);
});
