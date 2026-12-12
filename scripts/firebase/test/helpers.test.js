const test = require("node:test");
const assert = require("node:assert/strict");
const fs = require("node:fs");
const os = require("node:os");
const path = require("node:path");
const {
  slugify,
  splitArtistNames,
  resolveSongArtists,
  resolveUploadedArtists,
  cleanUploadedTitle,
  isJunkAlbumTitle,
  syncPlaylistLinksInCatalog,
  normalizeGenre,
  parseAudioQualityFromFilename,
  groupAudioFilesByTrack,
  findUntypedAudioFiles,
  parseSongFilename,
  parseSidecarAssetName,
  parsePlaylistListContent,
  resolvePlaylistSongIds,
  buildSongDoc,
  buildSongArtistDocs,
  buildSongAudioTierDocs,
  buildArtistDoc,
  buildAlbumDoc,
  buildPlaylistDoc,
  buildPlaylistSongDocs,
  buildUserDoc,
  buildUserSettingsDoc
} = require("../lib/helpers");
const {
  extractSongNotificationInput,
  extractAlbumNotificationInput,
  hydrateSongReleaseMetadata,
  notifyReleaseToFollowers,
  handleNotifyReleaseHttpRequest
} = require("../lib/releaseNotifier");

test("slugify removes Vietnamese diacritics and symbols cleanly", () => {
  assert.equal(slugify("Đêm Mưa Phố"), "dem_mua_pho");
  assert.equal(slugify("Đường Về Nhà - An Nhiên"), "duong_ve_nha_an_nhien");
  assert.equal(slugify("Top V-Pop Nổi Bật"), "top_v_pop_noi_bat");
});

test("normalizeGenre maps common Vietnamese and English labels consistently", () => {
  assert.deepEqual(normalizeGenre("V-Pop"), { id: "vpop", name: "V-Pop" });
  assert.deepEqual(normalizeGenre("Ballad"), { id: "ballad", name: "Ballad" });
  assert.deepEqual(normalizeGenre("Lo-fi"), { id: "chill", name: "Chill" });
  assert.deepEqual(normalizeGenre("Jazz"), { id: "jazz", name: "Jazz" });
});

test("parseSongFilename splits Title - Artist cleanly", () => {
  assert.deepEqual(parseSongFilename("Sau Cơn Mưa - An Nhiên"), {
    title: "Sau Cơn Mưa",
    artistName: "An Nhiên"
  });
  assert.deepEqual(parseSongFilename("BaiHatDon"), {
    title: "BaiHatDon",
    artistName: "Nghệ sĩ"
  });
});

test("parseSidecarAssetName identifies album, artist avatar/cover, and playlist assets", () => {
  assert.deepEqual(parseSidecarAssetName("Album - Đường Về - An Nhiên"), {
    type: "album",
    albumTitle: "Đường Về",
    artistName: "An Nhiên"
  });
  assert.deepEqual(parseSidecarAssetName("Artist - An Nhiên - avatar"), {
    type: "artist_avatar",
    artistName: "An Nhiên"
  });
  assert.deepEqual(parseSidecarAssetName("Artist - An Nhiên - cover"), {
    type: "artist_cover",
    artistName: "An Nhiên"
  });
  assert.deepEqual(parseSidecarAssetName("Playlist - Top V-Pop Nổi Bật"), {
    type: "playlist",
    playlistName: "Top V-Pop Nổi Bật"
  });
  assert.equal(parseSidecarAssetName("Sau Cơn Mưa - An Nhiên"), null);
});

test("builders produce Firestore-compatible schemas matching app mappers", () => {
  const tmpDir = fs.mkdtempSync(path.join(os.tmpdir(), "grandsoniq-seed-test-"));
  try {
    const lyricsDir = path.join(tmpDir, "lyrics");
    fs.mkdirSync(lyricsDir, { recursive: true });
    fs.writeFileSync(
      path.join(lyricsDir, "song_test_artist.lrc"),
      "[00:05.00]Câu hát mở đầu\n[00:12.50]Câu hát tiếp theo\n",
      "utf8"
    );

    const artist = buildArtistDoc({ name: "An Nhiên", avatarUrl: "https://cdn/av.webp" }, 1000);
    assert.equal(artist.id, "art_an_nhien");
    assert.equal(artist.data.avatar_url, "https://cdn/av.webp");
    assert.equal(artist.data.cover_url, "https://cdn/av.webp");
    assert.equal(Object.hasOwn(artist.data, "followerCount"), false);
    assert.equal(Object.hasOwn(artist.data, "nameLowercase"), false);

    const album = buildAlbumDoc({ title: "Đường Về", artistName: "An Nhiên", songIds: ["s1"] }, 1000);
    assert.equal(album.id, "alb_duong_ve_an_nhien");
    assert.equal(album.data.artist_id, "art_an_nhien");
    assert.equal(album.data.publisher_id, "pub_grandsoniq");
    assert.match(album.data.release_date, /^\d{4}-\d{2}-\d{2}$/);
    assert.equal(album.data.moderation_status, "approved");

    const song = buildSongDoc(
      {
        id: "song_test_artist",
        title: "Bài Test",
        artistName: "An Nhiên",
        audioUrl: "https://cdn/test.mp3",
        duration: 210000,
        lyricsFile: "lyrics/song_test_artist.lrc"
      },
      tmpDir,
      2000
    );
    assert.equal(song.data.genre_id, "vpop");
    assert.equal(song.data.duration_ms, 210000);
    assert.equal(song.data.publisher_id, "pub_grandsoniq");
    assert.equal(song.data.moderation_status, "approved");
    assert.equal(Object.hasOwn(song.data, "audioUrls"), false);
    assert.equal(Object.hasOwn(song.data, "artistIds"), false);
    assert.equal(Object.hasOwn(song.data, "playlistIds"), false);
    assert.match(song.data.lyrics, /\[00:05\.00\]Câu hát mở đầu/);

    const songArtists = buildSongArtistDocs(
      { id: "song_test_artist", artistName: "An Nhiên, Khách Mời" },
      "song_test_artist"
    );
    assert.deepEqual(
      songArtists.map((d) => ({ id: d.id, role: d.data.artist_role })),
      [
        { id: "song_test_artist__art_an_nhien", role: "primary" },
        { id: "song_test_artist__art_khach_moi", role: "featured" }
      ]
    );

    const tiers = buildSongAudioTierDocs({
      id: "song_test_artist",
      audioUrl: "https://cdn/test.mp3"
    });
    assert.equal(tiers.length, 1);
    assert.equal(tiers[0].id, "song_test_artist__high");
    assert.equal(tiers[0].data.bitrate_kbps, 320);

    const collabAlbum = buildAlbumDoc(
      { title: "Single Chung", artistName: "HIEUTHUHAI, marzuz", songIds: ["song_1"] },
      2500
    );
    assert.equal(collabAlbum.id, "alb_single_chung_hieuthuhai");
    assert.equal(collabAlbum.data.artist_id, "art_hieuthuhai");

    const playlist = buildPlaylistDoc({ name: "Top V-Pop Nổi Bật", songIds: ["song_1", "song_2"] }, 3000);
    assert.equal(playlist.id, "pl_top_v_pop_noi_bat");
    assert.equal(playlist.data.is_public, true);
    assert.equal(playlist.data.owner_id, "demo_admin_01");
    assert.equal(Object.hasOwn(playlist.data, "songIds"), false);

    const plSongs = buildPlaylistSongDocs({ id: playlist.id, songIds: ["song_1", "song_2"] });
    assert.equal(plSongs.length, 2);
    assert.equal(plSongs[0].id, "pl_top_v_pop_noi_bat__song_1");
    assert.equal(plSongs[0].data.position, 0);
    assert.equal(plSongs[1].data.position, 1);

    const userDoc = buildUserDoc({ uid: "u1", displayName: "Demo", isPremium: true }, 4000);
    assert.equal(userDoc.data.listening_tier, "premium");
    assert.equal(userDoc.data.account_status, "active");

    const settingsDoc = buildUserSettingsDoc({ uid: "u1", settings: { audioQuality: "lossless", dataSaver: true } }, "u1", 4000);
    assert.equal(settingsDoc.data.audio_quality, "lossless");
    assert.equal(settingsDoc.data.data_saver, true);
    assert.equal(settingsDoc.data.notif_new_releases, true);
  } finally {
    fs.rmSync(tmpDir, { recursive: true, force: true });
  }
});

test("parsePlaylistListContent parses directives, comments, BOM, and song queries", () => {
  const raw =
    "\uFEFF# Danh sách mẫu\r\n" +
    "@description: Tuyển chọn nhạc Việt hot\r\n" +
    "@category: top\r\n" +
    "@genre: Rap\r\n" +
    "@artist: buitruonglinh\r\n" +
    "\r\n" +
    "Exit Sign - HIEUTHUHAI.mp3\r\n" +
    "Mất Kết Nối\r\n" +
    "song_luu_nien_jack_j97\r\n";

  const parsed = parsePlaylistListContent(raw);
  assert.equal(parsed.description, "Tuyển chọn nhạc Việt hot");
  assert.equal(parsed.category, "top");
  assert.deepEqual(parsed.genreRules, ["rap"]);
  assert.deepEqual(parsed.artistRules, ["buitruonglinh"]);
  assert.equal(parsed.includeAll, false);
  assert.deepEqual(parsed.songQueries, [
    "Exit Sign - HIEUTHUHAI.mp3",
    "Mất Kết Nối",
    "song_luu_nien_jack_j97"
  ]);
});

test("resolvePlaylistSongIds matches songs by rules, id, title-artist, filename, and flags ambiguous or missing entries", () => {
  const catalog = [
    {
      id: "song_exit_sign_hieuthuhai_marzuz",
      title: "Exit Sign",
      artistName: "HIEUTHUHAI, marzuz",
      artistId: "art_hieuthuhai_marzuz",
      genreId: "rap",
      filenameTitle: "Exit Sign",
      filenameArtistName: "HIEUTHUHAI"
    },
    {
      id: "song_gio_thi_buitruonglinh",
      title: "Giờ Thì",
      artistName: "buitruonglinh",
      artistId: "art_buitruonglinh",
      genreId: "ballad"
    },
    {
      id: "song_mat_ket_noi_duong_domic",
      title: "Mất Kết Nối",
      artistName: "Dương Domic",
      artistId: "art_duong_domic",
      genreId: "ballad"
    },
    {
      id: "song_tim_em_hngle_feat_bao_anh",
      title: "Tìm Em",
      artistName: "Hngle feat. Bảo Anh",
      artistId: "art_hngle_feat_bao_anh",
      genreId: "vpop"
    },
    {
      id: "song_tim_em_an_nhien",
      title: "Tìm Em",
      artistName: "An Nhiên",
      artistId: "art_an_nhien",
      genreId: "indie"
    }
  ];

  const spec = parsePlaylistListContent(
    [
      "@genre: Rap / Hip-Hop",
      "@artist: An",
      "Exit Sign - HIEUTHUHAI.mp3",
      "Giờ Thì",
      "song_mat_ket_noi_duong_domic",
      "Tìm Em - Hngle",
      "Tìm Em",
      "Bài Không Tồn Tại"
    ].join("\n")
  );

  const resolved = resolvePlaylistSongIds(spec, catalog);
  assert.deepEqual(resolved.songIds, [
    "song_exit_sign_hieuthuhai_marzuz",
    "song_gio_thi_buitruonglinh",
    "song_mat_ket_noi_duong_domic",
    "song_tim_em_hngle_feat_bao_anh"
  ]);
  assert.equal(resolved.ambiguous.length, 1);
  assert.equal(resolved.ambiguous[0].query, "Tìm Em");
  assert.deepEqual(resolved.unmatched, ["Bài Không Tồn Tại"]);
});

test("splitArtistNames & resolveSongArtists handle collaborations without splitting hyphenated names", () => {
  assert.deepEqual(splitArtistNames("Jack - J97"), ["Jack - J97"]);
  assert.deepEqual(splitArtistNames("HIEUTHUHAI, marzuz"), ["HIEUTHUHAI", "marzuz"]);
  assert.deepEqual(splitArtistNames("Hngle (feat. Bảo Anh)"), ["Hngle", "Bảo Anh"]);
  assert.deepEqual(splitArtistNames("Sơn Tùng M-TP [ft. Snoop Dogg]"), [
    "Sơn Tùng M-TP",
    "Snoop Dogg"
  ]);
  assert.deepEqual(
    splitArtistNames("HIEUTHUHAI/marzuz × Dương Domic featuring Wren Evans"),
    ["HIEUTHUHAI", "marzuz", "Dương Domic", "Wren Evans"]
  );
  assert.deepEqual(splitArtistNames("Hngle feat. Bảo Anh & Dương Domic x Wren Evans"), [
    "Hngle",
    "Bảo Anh",
    "Dương Domic",
    "Wren Evans"
  ]);

  const resolved = resolveSongArtists({ artistName: "HIEUTHUHAI, marzuz" });
  assert.deepEqual(resolved.artistIds, ["art_hieuthuhai", "art_marzuz"]);
  assert.deepEqual(resolved.artistNames, ["HIEUTHUHAI", "marzuz"]);
  assert.equal(resolved.artistName, "HIEUTHUHAI, marzuz");
  assert.equal(resolved.primaryArtistId, "art_hieuthuhai");

  const collabArtistDocs = buildSongArtistDocs(
    { title: "Exit Sign", artistName: "HIEUTHUHAI, marzuz" },
    "song_exit_sign_hieuthuhai_marzuz"
  );
  assert.deepEqual(
    collabArtistDocs.map((d) => d.data),
    [
      { song_id: "song_exit_sign_hieuthuhai_marzuz", artist_id: "art_hieuthuhai", artist_role: "primary" },
      { song_id: "song_exit_sign_hieuthuhai_marzuz", artist_id: "art_marzuz", artist_role: "featured" }
    ]
  );

  const fromCollab = buildSongDoc(
    {
      title: "Exit Sign",
      artistName: "HIEUTHUHAI, marzuz",
      playlistIds: ["pl_top", "pl_top"],
      audioUrl: "https://cdn/exit.mp3"
    },
    os.tmpdir(),
    5000
  );
  assert.equal(fromCollab.id, "song_exit_sign_hieuthuhai_marzuz");
  assert.equal(fromCollab.data.title, "Exit Sign");
  assert.equal(Object.hasOwn(fromCollab.data, "artistId"), false);
});

test("resolvePlaylistSongIds matches featured artists by artistIds and syncPlaylistLinksInCatalog syncs two-way", () => {
  const catalog = [
    {
      id: "song_exit_sign_hieuthuhai_marzuz",
      title: "Exit Sign",
      artistIds: ["art_hieuthuhai", "art_marzuz"],
      artistNames: ["HIEUTHUHAI", "marzuz"],
      artistName: "HIEUTHUHAI, marzuz",
      genreId: "rap"
    }
  ];

  const byFeaturedRule = resolvePlaylistSongIds(
    parsePlaylistListContent("@artist: marzuz"),
    catalog
  );
  assert.deepEqual(byFeaturedRule.songIds, ["song_exit_sign_hieuthuhai_marzuz"]);

  const byFeaturedPair = resolvePlaylistSongIds(
    parsePlaylistListContent("Exit Sign - marzuz"),
    catalog
  );
  assert.deepEqual(byFeaturedPair.songIds, ["song_exit_sign_hieuthuhai_marzuz"]);

  const synced = syncPlaylistLinksInCatalog(
    [
      { id: "s1", playlistIds: ["pl_b"] },
      { id: "s2" }
    ],
    [
      { id: "pl_a", songIds: ["s1", "s2"] },
      { id: "pl_b", songIds: [] }
    ]
  );
  assert.deepEqual(synced.songs[0].playlistIds, ["pl_a", "pl_b"]);
  assert.deepEqual(synced.songs[1].playlistIds, ["pl_a"]);
  assert.deepEqual(synced.playlists[1].songIds, ["s1"]);
});

test("cleanUploadedTitle, isJunkAlbumTitle, and resolveUploadedArtists sanitize dirty MP3 tags", () => {
  assert.equal(cleanUploadedTitle("Lạ Lùng - Vũ", "Lạ Lùng", ["Vũ"]), "Lạ Lùng");
  assert.equal(
    cleanUploadedTitle("Nơi Này Có Anh - Sơn Tùng M-TP", "Nơi Này Có Anh", ["Sơn Tùng M-TP"]),
    "Nơi Này Có Anh"
  );
  assert.equal(
    cleanUploadedTitle("De Mi Noi Cho Ma Nghe", "Để Mị Nói Cho Mà Nghe", ["Hoàng Thùy Linh"]),
    "Để Mị Nói Cho Mà Nghe"
  );

  assert.equal(isJunkAlbumTitle("NhacCuaTui.com", "Mình Yêu Nhau Đi"), true);
  assert.equal(isJunkAlbumTitle("Bùa Yêu", "Bùa Yêu"), true);
  assert.equal(isJunkAlbumTitle("Single", "Bùa Yêu"), true);
  assert.equal(isJunkAlbumTitle("Tuyển tập buitruonglinh", "Giờ Thì"), false);

  const vnMeta = resolveUploadedArtists(
    { artist: "Hoang Thuy Linh" },
    "Để Mị Nói Cho Mà Nghe - Hoàng Thùy Linh"
  );
  assert.deepEqual(vnMeta.artistNames, ["Hoàng Thùy Linh"]);

  const multiMeta = resolveUploadedArtists(
    { artist: "Tóc Tiên" },
    "Có Ai Thương Em Như Anh - Tóc Tiên, Touliver"
  );
  assert.deepEqual(multiMeta.artistIds, ["art_toc_tien", "art_touliver"]);
});

test("parseAudioQualityFromFilename & groupAudioFilesByTrack group multi-quality tracks cleanly", () => {
  assert.deepEqual(parseAudioQualityFromFilename("Sau Cơn Mưa - An Nhiên [128]", ".mp3"), {
    cleanBasename: "Sau Cơn Mưa - An Nhiên",
    explicitTier: "normal"
  });
  assert.deepEqual(parseAudioQualityFromFilename("Sau Cơn Mưa - An Nhiên (320k)", ".mp3"), {
    cleanBasename: "Sau Cơn Mưa - An Nhiên",
    explicitTier: "high"
  });
  assert.deepEqual(parseAudioQualityFromFilename("Sau Cơn Mưa - An Nhiên", ".flac"), {
    cleanBasename: "Sau Cơn Mưa - An Nhiên",
    explicitTier: "lossless"
  });
  assert.deepEqual(parseAudioQualityFromFilename("Sau Cơn Mưa - An Nhiên [lossless]", ".flac"), {
    cleanBasename: "Sau Cơn Mưa - An Nhiên",
    explicitTier: "lossless"
  });
  assert.deepEqual(parseAudioQualityFromFilename("Sau Cơn Mưa - An Nhiên", ".mp3"), {
    cleanBasename: "Sau Cơn Mưa - An Nhiên",
    explicitTier: null
  });

  const grouped = groupAudioFilesByTrack([
    "inbox/Ballad/Sau Cơn Mưa - An Nhiên [128].mp3",
    "inbox/Ballad/Sau Cơn Mưa - An Nhiên [320].mp3",
    "inbox/Ballad/Sau Cơn Mưa - An Nhiên.flac",
    "inbox/V-Pop/Bài Khác - Ca Sĩ B.mp3",
    "inbox/V-Pop/Bài Thiếu Hậu Tố - Ca Sĩ C [128].mp3",
    "inbox/V-Pop/Bài Thiếu Hậu Tố - Ca Sĩ C.mp3"
  ]);

  assert.equal(grouped.length, 3);
  assert.equal(grouped[0].cleanBasename, "Sau Cơn Mưa - An Nhiên");
  assert.equal(grouped[0].allPaths.length, 3);
  assert.equal(grouped[0].files.normal, "inbox/Ballad/Sau Cơn Mưa - An Nhiên [128].mp3");
  assert.equal(grouped[0].files.high, "inbox/Ballad/Sau Cơn Mưa - An Nhiên [320].mp3");
  assert.equal(grouped[0].files.lossless, "inbox/Ballad/Sau Cơn Mưa - An Nhiên.flac");
  assert.equal(grouped[0].primaryPath, "inbox/Ballad/Sau Cơn Mưa - An Nhiên [320].mp3");

  assert.equal(grouped[1].cleanBasename, "Bài Khác - Ca Sĩ B");
  assert.equal(grouped[1].files.untyped, "inbox/V-Pop/Bài Khác - Ca Sĩ B.mp3");

  assert.equal(grouped[2].files.normal, "inbox/V-Pop/Bài Thiếu Hậu Tố - Ca Sĩ C [128].mp3");
  assert.equal(grouped[2].files.high, null);
  assert.deepEqual(findUntypedAudioFiles(grouped), [
    "inbox/V-Pop/Bài Khác - Ca Sĩ B.mp3",
    "inbox/V-Pop/Bài Thiếu Hậu Tố - Ca Sĩ C.mp3"
  ]);
});

test("buildSongAudioTierDocs preserves 3 distinct quality tiers and optional replayGainDb", () => {
  const tiers = buildSongAudioTierDocs({
    id: "song_nang_tho_hoang_dung",
    title: "Nàng Thơ",
    artistName: "Hoàng Dũng",
    audioUrls: {
      normal: "https://cdn/128.mp3",
      high: "https://cdn/320.mp3",
      lossless: "https://cdn/lossless.flac"
    },
    is_premium: false
  });

  assert.equal(tiers.length, 3);
  assert.deepEqual(tiers[0].data, {
    song_id: "song_nang_tho_hoang_dung",
    quality_tier: "normal",
    audio_url: "https://cdn/128.mp3",
    bitrate_kbps: 128,
    requires_premium: false
  });
  assert.deepEqual(tiers[1].data, {
    song_id: "song_nang_tho_hoang_dung",
    quality_tier: "high",
    audio_url: "https://cdn/320.mp3",
    bitrate_kbps: 320,
    requires_premium: false
  });
  assert.deepEqual(tiers[2].data, {
    song_id: "song_nang_tho_hoang_dung",
    quality_tier: "lossless",
    audio_url: "https://cdn/lossless.flac",
    bitrate_kbps: 1411,
    requires_premium: true
  });

  const twoQualityTiers = buildSongAudioTierDocs({
    id: "song_noi_nay_co_anh_son_tung_m_tp",
    audioUrls: {
      normal: "https://cdn/128.mp3",
      high: "https://cdn/320.mp3"
    }
  });
  assert.deepEqual(
    twoQualityTiers.map((t) => t.data.quality_tier),
    ["normal", "high"]
  );
});

function createMockDb({
  follows = [],
  settings = {},
  devices = [],
  songArtists = [],
  artists = {}
} = {}) {
  const deletedDeviceIds = [];

  return {
    deletedDeviceIds,
    collection(name) {
      if (name === "user_following_artists") {
        return {
          where(field, _op, values) {
            return {
              async get() {
                const docs = follows
                  .filter((row) => field === "artist_id" && values.includes(row.artist_id))
                  .map((row) => ({
                    id: `${row.user_id}__${row.artist_id}`,
                    data: () => row
                  }));
                return { docs };
              }
            };
          }
        };
      }
      if (name === "user_settings") {
        return {
          doc(uid) {
            return {
              async get() {
                const row = settings[uid];
                return row ? { exists: true, id: uid, data: () => row } : { exists: false, id: uid };
              }
            };
          }
        };
      }
      if (name === "user_devices") {
        return {
          where(field, _op, value) {
            return {
              async get() {
                const docs = devices
                  .filter((d) => field === "user_id" && d.user_id === value)
                  .map((d) => ({
                    id: d.device_id,
                    data: () => d,
                    ref: {
                      async delete() {
                        deletedDeviceIds.push(d.device_id);
                      }
                    }
                  }));
                return { docs };
              }
            };
          }
        };
      }
      if (name === "song_artists") {
        return {
          where(field, _op, value) {
            return {
              async get() {
                const docs = songArtists
                  .filter((row) => field === "song_id" && row.song_id === value)
                  .map((row) => ({ id: `${row.song_id}__${row.artist_id}`, data: () => row }));
                return { docs };
              }
            };
          }
        };
      }
      if (name === "artists") {
        return {
          doc(id) {
            return {
              async get() {
                const row = artists[id];
                return row ? { exists: true, id, data: () => row } : { exists: false, id };
              }
            };
          }
        };
      }
      throw new Error(`Unexpected collection: ${name}`);
    }
  };
}

test("extractSongNotificationInput, hydrateSongReleaseMetadata & extractAlbumNotificationInput build expected PushNotificationParser payload", async () => {
  const db = createMockDb({
    songArtists: [
      { song_id: "song_test_1", artist_id: "art_guest", artist_role: "featured" },
      { song_id: "song_test_1", artist_id: "art_mtp", artist_role: "primary" }
    ],
    artists: {
      art_mtp: { id: "art_mtp", name: "Sơn Tùng M-TP" },
      art_guest: { id: "art_guest", name: "Guest" }
    }
  });
  const hydrated = await hydrateSongReleaseMetadata(db, "song_test_1", {
    title: "Âm Thầm Bên Em",
    album_id: "alb_sky"
  });
  const songInput = extractSongNotificationInput("song_test_1", hydrated);
  assert.equal(songInput.dedupKey, "new_song_song_test_1");
  assert.deepEqual(songInput.artistIds, ["art_mtp", "art_guest"]);
  assert.equal(songInput.payload.type, "new_song");
  assert.equal(songInput.payload.songId, "song_test_1");
  assert.equal(songInput.payload.albumId, "alb_sky");
  assert.equal(songInput.payload.artistId, "art_mtp");

  const albumInput = extractAlbumNotificationInput("alb_test_1", {
    title: "m-tp M-TP",
    artist_id: "art_mtp",
    artistName: "Sơn Tùng M-TP"
  });
  assert.equal(albumInput.dedupKey, "new_album_alb_test_1");
  assert.deepEqual(albumInput.artistIds, ["art_mtp"]);
  assert.equal(albumInput.payload.type, "new_album");
  assert.equal(albumInput.payload.albumId, "alb_test_1");
});

test("notifyReleaseToFollowers queries 3NF user_following_artists/user_settings/user_devices, deduplicates in memory, respects muted setting, and deletes invalid devices", async () => {
  const mockDb = createMockDb({
    follows: [
      { user_id: "u_follower", artist_id: "art_1" },
      { user_id: "u_no_device", artist_id: "art_1" },
      { user_id: "u_muted", artist_id: "art_1" },
      { user_id: "u_duplicate", artist_id: "art_1" }
    ],
    settings: {
      u_follower: { notif_new_releases: true },
      u_muted: { notif_new_releases: false },
      u_duplicate: { notif_new_releases: true }
    },
    devices: [
      { user_id: "u_follower", device_id: "dev_valid", fcm_token: "tok_valid" },
      { user_id: "u_follower", device_id: "dev_stale", fcm_token: "tok_stale" },
      { user_id: "u_muted", device_id: "dev_muted", fcm_token: "tok_muted" },
      { user_id: "u_duplicate", device_id: "dev_dup", fcm_token: "tok_dup" }
    ]
  });
  const sentMessages = [];
  const mockMessaging = {
    async sendEachForMulticast(msg) {
      sentMessages.push(msg);
      if (msg.tokens.includes("tok_stale")) {
        return {
          successCount: 1,
          failureCount: 1,
          responses: [
            { success: true },
            { success: false, error: { code: "messaging/registration-token-not-registered" } }
          ]
        };
      }
      return {
        successCount: msg.tokens.length,
        failureCount: 0,
        responses: msg.tokens.map(() => ({ success: true }))
      };
    }
  };

  const songInput = extractSongNotificationInput("song_1", {
    title: "Bài Mới",
    artistIds: ["art_1"],
    artistNames: ["Ca Sĩ 1"]
  });
  const seenDedupKeys = new Set(["u_duplicate__new_song_song_1"]);
  const stats = await notifyReleaseToFollowers({
    db: mockDb,
    messaging: mockMessaging,
    artistIds: songInput.artistIds,
    payload: songInput.payload,
    dedupKey: songInput.dedupKey,
    seenDedupKeys
  });

  assert.equal(stats.followersMatched, 4);
  assert.equal(stats.sent, 1);
  assert.equal(stats.failed, 1);
  assert.equal(stats.skippedMuted, 1);
  assert.equal(stats.skippedNoTokens, 1);
  assert.equal(stats.skippedDuplicate, 1);
  assert.equal(sentMessages.length, 1);
  assert.equal(sentMessages[0].data.notificationId, "new_song_song_1");
  assert.equal(sentMessages[0].android.notification.channelId, "grandsoniq_music_releases");
  assert.deepEqual(mockDb.deletedDeviceIds, ["dev_stale"]);
});

test("handleNotifyReleaseHttpRequest enforces secret auth and validates method", async () => {
  const createRes = () => {
    const out = { statusCode: 200, body: null };
    return {
      out,
      status(code) {
        out.statusCode = code;
        return this;
      },
      json(data) {
        out.body = data;
        return out;
      }
    };
  };

  const getRes = createRes();
  await handleNotifyReleaseHttpRequest(
    { method: "GET", headers: {} },
    getRes,
    { db: createMockDb(), secret: "topsecret" }
  );
  assert.equal(getRes.out.statusCode, 405);

  const unauthRes = createRes();
  await handleNotifyReleaseHttpRequest(
    { method: "POST", headers: { authorization: "Bearer wrong" }, body: {} },
    unauthRes,
    { db: createMockDb(), secret: "topsecret" }
  );
  assert.equal(unauthRes.out.statusCode, 401);

  const okRes = createRes();
  await handleNotifyReleaseHttpRequest(
    { method: "POST", headers: { authorization: "Bearer topsecret" }, body: { songId: "missing" } },
    okRes,
    {
      db: {
        collection() {
          return {
            doc() {
              return { async get() { return { exists: false }; } };
            }
          };
        }
      },
      secret: "topsecret"
    }
  );
  assert.equal(okRes.out.statusCode, 400);
});
