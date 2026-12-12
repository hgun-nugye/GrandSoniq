const fs = require("fs");
const path = require("path");
const admin = require("firebase-admin");

function findServiceAccountPath() {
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
    `Không tìm thấy serviceAccountKey.json trong ${__dirname}.`
  );
}

function splitCsv(raw) {
  return [...new Set(String(raw || "").split(",").map((s) => s.trim()).filter(Boolean))];
}

function printUsage() {
  console.log(`Cách dùng:
  1. Gán danh sách nhiều nghệ sĩ cho 1 bài hát:
     node link_song_relations.js set-artists <songId> <artistId1,artistId2,...>

  2. Thêm 1 (hoặc nhiều) nghệ sĩ kết hợp vào bài hát đang có:
     node link_song_relations.js add-artists <songId> <artistId1,artistId2,...>

  3. Gán 1 bài hát vào nhiều playlist (đồng bộ 2 chiều songs <-> playlists):
     node link_song_relations.js add-playlists <songId> <playlistId1,playlistId2,...>`);
}

async function resolveArtists(db, artistIds) {
  const names = [];
  for (const artistId of artistIds) {
    const snap = await db.collection("artists").doc(artistId).get();
    if (!snap.exists) {
      throw new Error(`Không tìm thấy nghệ sĩ artists/${artistId} trên Firestore.`);
    }
    const name = (snap.data()?.name || "").trim();
    if (!name) {
      throw new Error(`Nghệ sĩ artists/${artistId} chưa có trường name.`);
    }
    names.push(name);
  }
  return names;
}

async function run() {
  const [command, songId, idsCsv] = process.argv.slice(2);
  if (!command || !songId || !idsCsv) {
    printUsage();
    process.exit(1);
  }

  admin.initializeApp({
    credential: admin.credential.cert(findServiceAccountPath()),
  });
  const db = admin.firestore();

  const songRef = db.collection("songs").doc(songId);
  const songSnap = await songRef.get();
  if (!songSnap.exists) {
    throw new Error(`Không tìm thấy bài hát songs/${songId} trên Firestore.`);
  }
  const songData = songSnap.data() || {};
  const inputIds = splitCsv(idsCsv);
  if (inputIds.length === 0) {
    throw new Error("Danh sách ID truyền vào đang rỗng.");
  }

  if (command === "set-artists" || command === "add-artists") {
    const existingSaSnap = await db.collection("song_artists").where("song_id", "==", songId).get();
    const existingPrimary = [];
    const existingFeatured = [];
    for (const doc of existingSaSnap.docs) {
      const data = doc.data() || {};
      const aid = String(data.artist_id || "").trim();
      if (!aid) continue;
      if (data.artist_role === "primary") existingPrimary.push(aid);
      else existingFeatured.push(aid);
    }
    const existingIds = [...new Set([...existingPrimary, ...existingFeatured])];
    const targetIds =
      command === "add-artists"
        ? [...new Set([...existingIds, ...inputIds])]
        : inputIds;

    const targetNames = await resolveArtists(db, targetIds);
    const targetDocIds = new Set(targetIds.map((aid) => `${songId}__${aid}`));
    const batch = db.batch();
    for (const staleDoc of existingSaSnap.docs) {
      if (!targetDocIds.has(staleDoc.id)) {
        batch.delete(staleDoc.ref);
      }
    }
    targetIds.forEach((artistId, index) => {
      const docId = `${songId}__${artistId}`;
      batch.set(
        db.collection("song_artists").doc(docId),
        {
          song_id: songId,
          artist_id: artistId,
          artist_role: index === 0 ? "primary" : "featured"
        },
        { merge: true }
      );
    });
    await batch.commit();
    console.log(`Đã cập nhật song_artists cho songs/${songId}:`, {
      artistIds: targetIds,
      artistNames: targetNames,
      artistName: targetNames.join(", ")
    });
    process.exit(0);
  }

  if (command === "add-playlists") {
    const batch = db.batch();
    const nowTs = admin.firestore.FieldValue.serverTimestamp();
    for (const plId of inputIds) {
      const plRef = db.collection("playlists").doc(plId);
      const plSnap = await plRef.get();
      if (!plSnap.exists) {
        throw new Error(`Không tìm thấy playlist playlists/${plId} trên Firestore.`);
      }
      const existingPlSongs = await db.collection("playlist_songs").where("playlist_id", "==", plId).get();
      const alreadyLinked = existingPlSongs.docs.some(
        (d) => String(d.data()?.song_id || "").trim() === songId
      );
      if (!alreadyLinked) {
        let nextPos = 0;
        for (const psDoc of existingPlSongs.docs) {
          const p = psDoc.data()?.position;
          if (typeof p === "number" && p >= nextPos) nextPos = p + 1;
        }
        batch.set(
          db.collection("playlist_songs").doc(`${plId}__${songId}`),
          {
            playlist_id: plId,
            song_id: songId,
            position: nextPos,
            added_by: "demo_admin_01",
            added_at: nowTs
          },
          { merge: true }
        );
      }
      batch.set(plRef, { updated_at: nowTs }, { merge: true });
    }
    await batch.commit();
    console.log(
      `Đã đồng bộ playlist_songs cho songs/${songId} vào các playlist: ${inputIds.join(", ")}`
    );
    process.exit(0);
  }

  printUsage();
  process.exit(1);
}

run().catch((err) => {
  console.error("Lỗi:", err.message || err);
  process.exit(1);
});
