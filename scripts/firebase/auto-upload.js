const fs = require("fs");
const os = require("os");
const path = require("path");
const { execFileSync } = require("child_process");
const dotenv = require("dotenv");
const { v2: cloudinary } = require("cloudinary");
const {
  admin,
  slugify,
  uniqueStrings,
  resolveSongArtists,
  resolveUploadedArtists,
  cleanUploadedTitle,
  isJunkAlbumTitle,
  normalizeGenre,
  groupAudioFilesByTrack,
  findUntypedAudioFiles,
  parseSongFilename,
  parseSidecarAssetName,
  parsePlaylistListContent,
  resolvePlaylistSongIds,
  buildGenreDoc,
  buildArtistDoc,
  buildAlbumDoc,
  buildSongDoc,
  buildSongArtistDocs,
  buildSongAudioTierDocs,
  buildPlaylistDoc,
  buildPlaylistSongDocs,
  initFirestore
} = require("./lib/helpers");
const { notifyNewSongData, notifyNewAlbumData } = require("./lib/releaseNotifier");

const BASE_DIR = __dirname;
const INBOX_DIR = path.join(BASE_DIR, "inbox");
const UPLOADED_DIR = path.join(BASE_DIR, "uploaded");
const DEFAULT_COVERS_DIR = path.join(BASE_DIR, "default-covers");
const LYRICS_DIR = path.join(BASE_DIR, "lyrics");
const DATA_PATH = path.join(BASE_DIR, "data.json");

const AUDIO_EXTS = new Set([".mp3", ".m4a", ".flac", ".wav", ".ogg"]);
const IMAGE_EXTS = new Set([".jpg", ".jpeg", ".png", ".webp"]);
const LYRIC_EXTS = new Set([".lrc", ".txt"]);
const PLAYLIST_LIST_EXTS = new Set([".txt", ".m3u"]);
const SPECIAL_FOLDERS = new Set(["_albums", "_artists", "_playlists", "_default-covers"]);

dotenv.config({ path: path.join(BASE_DIR, ".env") });

function ensureWorkspaceDirs() {
  [INBOX_DIR, UPLOADED_DIR, DEFAULT_COVERS_DIR, LYRICS_DIR].forEach((dir) => {
    fs.mkdirSync(dir, { recursive: true });
  });
}

function configureCloudinary(isDryRun) {
  const cloudName = process.env.CLOUDINARY_CLOUD_NAME;
  const apiKey = process.env.CLOUDINARY_API_KEY;
  const apiSecret = process.env.CLOUDINARY_API_SECRET;
  if (!cloudName || !apiKey || !apiSecret) {
    if (isDryRun) return false;
    throw new Error(
      "Thiếu cấu hình Cloudinary trong scripts/firebase/.env.\n" +
        "Hãy copy .env.example thành .env và điền CLOUDINARY_CLOUD_NAME, CLOUDINARY_API_KEY, CLOUDINARY_API_SECRET."
    );
  }
  cloudinary.config({
    cloud_name: cloudName,
    api_key: apiKey,
    api_secret: apiSecret,
    secure: true
  });
  return true;
}

function walkFiles(dir) {
  if (!fs.existsSync(dir)) return [];
  const results = [];
  for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
    const fullPath = path.join(dir, entry.name);
    if (entry.isDirectory()) {
      results.push(...walkFiles(fullPath));
    } else if (entry.isFile()) {
      results.push(fullPath);
    }
  }
  return results;
}

function detectGenreFolder(filePath) {
  const rel = path.relative(INBOX_DIR, filePath);
  const parts = rel.split(path.sep);
  if (parts.length <= 1) return "";
  const topFolder = parts[0];
  if (SPECIAL_FOLDERS.has(topFolder.toLowerCase())) return "";
  return topFolder;
}

function detectAlbumFolder(filePath) {
  const rel = path.relative(INBOX_DIR, filePath);
  const parts = rel.split(path.sep);
  if (parts.length >= 3 && parts[0].toLowerCase() === "_albums") {
    return parseSongFilename(parts[1]).title;
  }
  return "";
}

function findMatchingDefaultCover(genreId) {
  if (!fs.existsSync(DEFAULT_COVERS_DIR)) return null;
  const files = fs.readdirSync(DEFAULT_COVERS_DIR);
  const exact = files.find((f) => {
    const ext = path.extname(f).toLowerCase();
    return IMAGE_EXTS.has(ext) && slugify(path.basename(f, ext)) === genreId;
  });
  if (exact) return path.join(DEFAULT_COVERS_DIR, exact);

  const fallback = files.find((f) => {
    const ext = path.extname(f).toLowerCase();
    return IMAGE_EXTS.has(ext) && slugify(path.basename(f, ext)) === "default";
  });
  return fallback ? path.join(DEFAULT_COVERS_DIR, fallback) : null;
}

const QUALITY_PROFILES = {
  normal: {
    tier: "normal",
    ext: ".mp3",
    format: "mp3",
    ffmpegArgs: ["-vn", "-c:a", "libmp3lame", "-b:a", "128k"],
    cloudinaryTransform: { audio_codec: "mp3", bit_rate: "128k", format: "mp3" }
  },
  high: {
    tier: "high",
    ext: ".mp3",
    format: "mp3",
    ffmpegArgs: ["-vn", "-c:a", "libmp3lame", "-b:a", "320k"],
    cloudinaryTransform: { audio_codec: "mp3", bit_rate: "320k", format: "mp3" }
  },
  lossless: {
    tier: "lossless",
    ext: ".flac",
    format: "flac",
    ffmpegArgs: ["-vn", "-c:a", "flac"],
    cloudinaryTransform: { audio_codec: "flac", format: "flac" }
  }
};

function detectFfmpegBinary() {
  const candidates = uniqueStrings([process.env.FFMPEG_PATH, "ffmpeg"]);
  for (const bin of candidates) {
    try {
      execFileSync(bin, ["-version"], { stdio: "ignore" });
      return bin;
    } catch {
      // Thử ứng viên tiếp theo
    }
  }
  return null;
}

function transcodeAudioWithFfmpeg(ffmpegBin, inputPath, outputPath, tier) {
  const profile = QUALITY_PROFILES[tier];
  if (!profile) throw new Error(`Chất lượng không hợp lệ: ${tier}`);
  execFileSync(
    ffmpegBin,
    ["-y", "-i", inputPath, ...profile.ffmpegArgs, outputPath],
    { stdio: "ignore" }
  );
}

function extractReplayGainDb(common = {}, nativeTags = {}) {
  const dB = common?.replaygain_track_gain?.dB;
  if (typeof dB === "number" && Number.isFinite(dB)) return Number(dB.toFixed(2));

  for (const tagList of Object.values(nativeTags || {})) {
    if (!Array.isArray(tagList)) continue;
    for (const tag of tagList) {
      if (String(tag?.id || "").toUpperCase().includes("REPLAYGAIN_TRACK_GAIN")) {
        const match = String(tag?.value || "").match(/([+-]?\d+(?:[.,]\d+)?)/);
        if (match) {
          const parsed = Number(match[1].replace(",", "."));
          if (Number.isFinite(parsed)) return Number(parsed.toFixed(2));
        }
      }
    }
  }
  return undefined;
}

function uploadFileToCloudinary(filePath, options) {
  return cloudinary.uploader.upload(filePath, options).then((res) => res.secure_url);
}

function uploadFileToCloudinaryFull(filePath, options) {
  return cloudinary.uploader.upload(filePath, options);
}

function uploadBufferToCloudinary(buffer, options) {
  return new Promise((resolve, reject) => {
    const stream = cloudinary.uploader.upload_stream(options, (error, result) => {
      if (error) reject(error);
      else resolve(result.secure_url);
    });
    stream.end(buffer);
  });
}

async function fetchItunesMetadata(title, artistNames) {
  const candidates = uniqueStrings([
    Array.isArray(artistNames) ? artistNames.join(" ") : artistNames,
    Array.isArray(artistNames) ? artistNames[0] : ""
  ]);
  for (const artistQuery of candidates) {
    try {
      const term = encodeURIComponent(`${title} ${artistQuery}`.trim());
      const res = await fetch(
        `https://itunes.apple.com/search?term=${term}&country=vn&entity=song&limit=3`,
        { signal: AbortSignal.timeout(8000) }
      );
      if (!res.ok) continue;
      const json = await res.json();
      const hit = json.results?.[0];
      if (!hit) continue;
      const artwork = hit.artworkUrl100
        ? String(hit.artworkUrl100).replace(/100x100bb/i, "600x600bb")
        : "";
      return {
        albumTitle: hit.collectionName || "",
        coverUrl: artwork,
        durationMs: typeof hit.trackTimeMillis === "number" ? hit.trackTimeMillis : 0,
        genre: hit.primaryGenreName || ""
      };
    } catch {
      // Thử tiếp tên nghệ sĩ chính nếu truy vấn gộp bị timeout/lỗi
    }
  }
  return null;
}

async function fetchSyncedLyricsFromLrclib(title, artistNames) {
  const candidates = uniqueStrings([
    Array.isArray(artistNames) ? artistNames.join(", ") : artistNames,
    Array.isArray(artistNames) ? artistNames.join(" ") : "",
    Array.isArray(artistNames) ? artistNames[0] : ""
  ]);
  for (const artistQuery of candidates) {
    try {
      const params = new URLSearchParams({
        track_name: title,
        artist_name: artistQuery
      });
      const getRes = await fetch(`https://lrclib.net/api/get?${params.toString()}`, {
        signal: AbortSignal.timeout(8000)
      });
      if (getRes.ok) {
        const data = await getRes.json();
        if (data.syncedLyrics) return String(data.syncedLyrics).trim();
        if (data.plainLyrics) return String(data.plainLyrics).trim();
      }

      const searchQuery = encodeURIComponent(`${title} ${artistQuery}`.trim());
      const searchRes = await fetch(`https://lrclib.net/api/search?q=${searchQuery}`, {
        signal: AbortSignal.timeout(8000)
      });
      if (!searchRes.ok) continue;
      const list = await searchRes.json();
      const first = Array.isArray(list) ? list[0] : null;
      const found = String(first?.syncedLyrics || first?.plainLyrics || "").trim();
      if (found) return found;
    } catch {
      // Thử tiếp ứng viên tiếp theo
    }
  }
  return "";
}

function upsertArtistJsonPreserveExisting(list, entry) {
  const idx = list.findIndex((item) => item.id === entry.doc.id);
  const avatarUrl = entry.doc.data.avatar_url || "";
  const coverUrl = entry.doc.data.cover_url || "";
  if (idx < 0) {
    list.push({
      id: entry.doc.id,
      name: entry.doc.data.name,
      nameLowercase: entry.doc.data.name.toLowerCase(),
      avatarUrl,
      coverUrl,
      bio: entry.doc.data.bio,
      isVerified: entry.doc.data.is_verified
    });
    return;
  }
  const prev = list[idx];
  const next = {
    ...prev,
    name: entry.doc.data.name,
    nameLowercase: entry.doc.data.name.toLowerCase()
  };
  if (entry.hasAvatar || (!prev.avatarUrl && entry.avatarUrl)) {
    next.avatarUrl = entry.avatarUrl;
  }
  if (entry.hasBanner || (!prev.coverUrl && entry.coverUrl)) {
    next.coverUrl = entry.coverUrl;
  }
  list[idx] = next;
}

function moveToUploaded(filePath) {
  const rel = path.relative(INBOX_DIR, filePath);
  const dest = path.join(UPLOADED_DIR, rel);
  fs.mkdirSync(path.dirname(dest), { recursive: true });
  fs.renameSync(filePath, dest);
}

function upsertJsonEntry(list, keyField, nextItem) {
  const idx = list.findIndex((item) => item[keyField] === nextItem[keyField]);
  if (idx >= 0) list[idx] = { ...list[idx], ...nextItem };
  else list.push(nextItem);
}

function loadLocalDataJson() {
  if (!fs.existsSync(DATA_PATH)) {
    return { genres: [], artists: [], albums: [], songs: [], playlists: [] };
  }
  const parsed = JSON.parse(fs.readFileSync(DATA_PATH, "utf8"));
  return {
    genres: [],
    artists: [],
    albums: [],
    songs: [],
    playlists: [],
    ...parsed
  };
}

function ensurePlaylistEntry(playlistsMap, playlistName) {
  const cleanName = String(playlistName || "").trim();
  const key = slugify(cleanName);
  if (!key) return null;
  if (!playlistsMap.has(key)) {
    playlistsMap.set(key, {
      name: cleanName,
      imagePath: null,
      listPaths: []
    });
  }
  return playlistsMap.get(key);
}

function readCombinedPlaylistSpec(listPaths) {
  const combined = {
    description: "",
    category: "",
    genreRules: [],
    artistRules: [],
    includeAll: false,
    songQueries: []
  };
  for (const listPath of listPaths) {
    const spec = parsePlaylistListContent(fs.readFileSync(listPath, "utf8"));
    if (spec.description) combined.description = spec.description;
    if (spec.category) combined.category = spec.category;
    if (spec.includeAll) combined.includeAll = true;
    combined.genreRules.push(...spec.genreRules);
    combined.artistRules.push(...spec.artistRules);
    combined.songQueries.push(...spec.songQueries);
  }
  return combined;
}

function getArgValue(args, flag) {
  const eqPrefix = `${flag}=`;
  for (let i = 0; i < args.length; i += 1) {
    const current = args[i];
    if (current.startsWith(eqPrefix)) {
      return current.slice(eqPrefix.length).trim();
    }
    if (current === flag && i + 1 < args.length && !args[i + 1].startsWith("--")) {
      return args[i + 1].trim();
    }
  }
  return "";
}

function findServiceAccountArg(args) {
  for (let i = 0; i < args.length; i += 1) {
    const current = args[i];
    if (current.startsWith("--")) {
      if (!current.includes("=") && (current === "--publisher" || current === "--submitted-by") && i + 1 < args.length) {
        i += 1;
      }
      continue;
    }
    return current;
  }
  return undefined;
}

async function run() {
  const args = process.argv.slice(2);
  const isDryRun = args.includes("--dry-run");
  const keepFiles = args.includes("--keep");
  const skipDataJsonSync = args.includes("--no-sync-data");
  const withAlbumsFlag = args.includes("--with-albums") || args.includes("--albums");
  const noAlbumFlag = args.includes("--no-album");
  const autoQualitiesMode = args.includes("--auto-qualities") || args.includes("--transcode");
  const noLosslessMode = args.includes("--no-lossless");
  const noFfmpegMode = args.includes("--no-ffmpeg") || args.includes("--cloudinary-eager");
  const forceNotify = args.includes("--notify");
  const noNotify = args.includes("--no-notify");
  const publisherId = getArgValue(args, "--publisher") || "pub_grandsoniq";
  const submittedByUid = getArgValue(args, "--submitted-by") || "demo_admin_01";
  if (args.includes("--single-url")) {
    throw new Error(
      "Cờ --single-url đã được bỏ để tránh tạo chất lượng trùng/ảo.\n" +
        "Hãy đặt đúng tên file theo chất lượng thật: [128].mp3 -> normal, [320].mp3 -> high, .flac (hoặc [lossless].flac) -> lossless."
    );
  }
  const keyArg = findServiceAccountArg(args);
  const targetTiers = noLosslessMode ? ["normal", "high"] : ["normal", "high", "lossless"];
  const ffmpegBin = autoQualitiesMode && !noFfmpegMode ? detectFfmpegBinary() : null;

  ensureWorkspaceDirs();
  const allFiles = walkFiles(INBOX_DIR);

  if (allFiles.length === 0) {
    console.log(
      `Thư mục inbox đang trống (${INBOX_DIR}).\n` +
        "Hãy thả file audio đặt hậu tố chất lượng ([128].mp3, [320].mp3, .flac) kèm ảnh .jpg/.webp và lời .lrc cùng tên gốc rồi chạy lại."
    );
    return;
  }

  const audioFiles = [];
  const pairedImages = new Map();
  const pairedLyrics = new Map();
  const albumImages = new Map();
  const artistAvatars = new Map();
  const artistCovers = new Map();
  const playlistsMap = new Map();

  for (const filePath of allFiles) {
    const ext = path.extname(filePath).toLowerCase();
    const baseName = path.basename(filePath, ext);
    const dirName = path.dirname(filePath);
    const relTopFolder = path.relative(INBOX_DIR, filePath).split(path.sep)[0] || "";
    const isInPlaylistsFolder = relTopFolder.toLowerCase() === "_playlists";

    if (AUDIO_EXTS.has(ext)) {
      audioFiles.push(filePath);
      continue;
    }

    if (PLAYLIST_LIST_EXTS.has(ext)) {
      const sidecar = parseSidecarAssetName(baseName);
      if (sidecar?.type === "playlist" || isInPlaylistsFolder) {
        const playlistName = sidecar?.type === "playlist" ? sidecar.playlistName : baseName.trim();
        const entry = ensurePlaylistEntry(playlistsMap, playlistName);
        if (entry) entry.listPaths.push(filePath);
        continue;
      }
    }

    if (LYRIC_EXTS.has(ext)) {
      pairedLyrics.set(path.join(dirName, baseName).toLowerCase(), filePath);
      continue;
    }

    if (IMAGE_EXTS.has(ext)) {
      const sidecar = parseSidecarAssetName(baseName);
      if (!sidecar) {
        if (isInPlaylistsFolder) {
          const entry = ensurePlaylistEntry(playlistsMap, baseName.trim());
          if (entry) entry.imagePath = filePath;
        } else {
          pairedImages.set(path.join(dirName, baseName).toLowerCase(), filePath);
        }
      } else if (sidecar.type === "album") {
        const key = `${slugify(sidecar.albumTitle)}::${slugify(sidecar.artistName)}`;
        albumImages.set(key, filePath);
      } else if (sidecar.type === "artist_avatar") {
        artistAvatars.set(slugify(sidecar.artistName), filePath);
      } else if (sidecar.type === "artist_cover") {
        artistCovers.set(slugify(sidecar.artistName), filePath);
      } else if (sidecar.type === "playlist") {
        const entry = ensurePlaylistEntry(playlistsMap, sidecar.playlistName);
        if (entry) entry.imagePath = filePath;
      }
    }
  }

  const needsCloudinary =
    audioFiles.length > 0 || Array.from(playlistsMap.values()).some((pl) => Boolean(pl.imagePath));
  const hasCloudinary = configureCloudinary(isDryRun || !needsCloudinary);
  const db = isDryRun ? null : initFirestore(BASE_DIR, keyArg);
  const { parseFile } = await import("music-metadata");
  const localData = loadLocalDataJson();
  const processedFilesToMove = [];
  const uploadedArtistMedia = new Map();
  const uploadedAlbumCovers = new Map();
  const songCatalogMap = new Map();
  for (const existingSong of localData.songs || []) {
    if (existingSong && existingSong.id) {
      const artistsMeta = resolveSongArtists(existingSong);
      songCatalogMap.set(existingSong.id, {
        ...existingSong,
        artistIds: artistsMeta.artistIds,
        artistNames: artistsMeta.artistNames,
        artistName: artistsMeta.artistName,
        playlistIds: uniqueStrings(existingSong.playlistIds)
      });
    }
  }

  if (!isDryRun && playlistsMap.size > 0) {
    const [existingSongsSnap, songArtistsSnap, artistsSnap] = await Promise.all([
      db.collection("songs").get(),
      db.collection("song_artists").get(),
      db.collection("artists").get()
    ]);

    const artistNameById = new Map();
    for (const doc of artistsSnap.docs) {
      const data = doc.data() || {};
      const name = String(data.name || "").trim();
      if (name) artistNameById.set(doc.id, name);
    }

    const songArtistsMap = new Map();
    for (const doc of songArtistsSnap.docs) {
      const data = doc.data() || {};
      const sId = String(data.song_id || "").trim();
      const aId = String(data.artist_id || "").trim();
      if (!sId || !aId) continue;
      const list = songArtistsMap.get(sId) || [];
      list.push({ artistId: aId, isPrimary: data.artist_role === "primary" });
      songArtistsMap.set(sId, list);
    }

    for (const doc of existingSongsSnap.docs) {
      const data = doc.data() || {};
      const id = data.id || doc.id;
      const prev = songCatalogMap.get(id) || {};
      const linkedRows = (songArtistsMap.get(id) || []).sort((a, b) => Number(b.isPrimary) - Number(a.isPrimary));
      const linkedIds = uniqueStrings(linkedRows.map((r) => r.artistId));
      const linkedNames = linkedIds.map((aid) => artistNameById.get(aid) || prev.artistName || "").filter(Boolean);
      const artistsMeta = resolveSongArtists({
        artistIds: linkedIds.length > 0 ? linkedIds : (data.artistIds || prev.artistIds),
        artistNames: linkedNames.length > 0 ? linkedNames : (data.artistNames || prev.artistNames),
        artistName: linkedNames.length > 0 ? linkedNames.join(", ") : (data.artistName || prev.artistName),
        artistId: data.artistId || prev.artistId
      });
      const resolvedGenreId = data.genre_id || data.genreId || prev.genreId || "";
      songCatalogMap.set(id, {
        id,
        title: data.title || prev.title || "",
        artistIds: artistsMeta.artistIds,
        artistNames: artistsMeta.artistNames,
        artistName: artistsMeta.artistName,
        genre: data.genre || prev.genre || normalizeGenre(resolvedGenreId).name,
        genreId: resolvedGenreId,
        coverUrl: data.cover_url || data.coverUrl || prev.coverUrl || "",
        playlistIds: prev.playlistIds || [],
        filenameTitle: prev.filenameTitle,
        filenameArtistName: prev.filenameArtistName
      });
    }
  }

  const trackGroups = groupAudioFilesByTrack(audioFiles);
  if (!autoQualitiesMode) {
    const untypedFiles = findUntypedAudioFiles(trackGroups);
    if (untypedFiles.length > 0) {
      const fileList = untypedFiles.map((f) => `  - ${path.relative(BASE_DIR, f)}`).join("\n");
      throw new Error(
        `Các file audio sau chưa đặt hậu tố chất lượng đúng quy ước:\n${fileList}\n\n` +
          "Hãy đặt đúng tên cho từng chất lượng thực tế cần upload (vẫn dùng chung 1 file .jpg và .lrc theo tên gốc):\n" +
          "  • <Tên Bài> - <Nghệ Sĩ> [128].mp3                -> audioUrls.normal (Thường)\n" +
          "  • <Tên Bài> - <Nghệ Sĩ> [320].mp3                -> audioUrls.high (Cao)\n" +
          "  • <Tên Bài> - <Nghệ Sĩ>.flac (hoặc [lossless].flac) -> audioUrls.lossless (Lossless)\n" +
          "(Có chất lượng nào thì thả đúng file chất lượng đó. Hoặc thêm --auto-qualities nếu muốn tự chuyển đổi từ 1 file nguồn.)"
      );
    }
  }

  console.log(
    `Phát hiện ${audioFiles.length} file audio -> gom thành ${trackGroups.length} bài hát ` +
      `(chế độ chất lượng: ${
        autoQualitiesMode
          ? `tự động đủ ${targetTiers.join(" / ")} (${ffmpegBin ? "ffmpeg local" : "Cloudinary eager"})`
          : "đúng theo từng hậu tố chất lượng thật ([128], [320], .flac)"
      }).`
  );

  const newlyPublishedSongs = [];
  const newlyPublishedAlbums = new Map();

  for (const track of trackGroups) {
    const audioPath = track.primaryPath;
    const ext = path.extname(audioPath).toLowerCase();
    const baseName = track.cleanBasename;
    const keyClean = path.join(track.dirName, baseName).toLowerCase();
    const keyRawPrimary = path
      .join(path.dirname(audioPath), path.basename(audioPath, ext))
      .toLowerCase();
    const folderGenre = detectGenreFolder(audioPath);
    const folderAlbum = detectAlbumFolder(audioPath);
    const nameMeta = parseSongFilename(baseName);

    const parsed = await parseFile(audioPath, { duration: true });
    const common = parsed.common || {};
    const replayGainDb = extractReplayGainDb(common, parsed.native);
    const songArtistMeta = resolveUploadedArtists(common, baseName, nameMeta);
    const { artistIds, artistNames, artistName, primaryArtistId } = songArtistMeta;
    const title = cleanUploadedTitle(common.title, nameMeta.title, artistNames);
    const primaryArtistSlug = slugify(artistNames[0] || artistName) || "nghe_si";
    const embeddedPicture = common.picture?.[0] || null;
    let durationMs = parsed.format?.duration ? Math.round(parsed.format.duration * 1000) : 0;

    const genreInfo = normalizeGenre(
      folderGenre || (Array.isArray(common.genre) ? common.genre[0] : common.genre) || "V-Pop"
    );

    const artistSlug = slugify(artistName) || "nghe_si";
    const songSlug = `${slugify(title)}_${artistSlug}`;
    const songId = `song_${songSlug}`;
    const localSongExisting = (localData.songs || []).find((s) => s.id === songId);
    const localLyricsPath = path.join(BASE_DIR, "lyrics", `${songId}.lrc`);

    let lyricsText = "";
    const matchedLyricPath = pairedLyrics.get(keyClean) || pairedLyrics.get(keyRawPrimary);
    if (matchedLyricPath) {
      lyricsText = fs.readFileSync(matchedLyricPath, "utf8").replace(/\r\n/g, "\n").trim();
      processedFilesToMove.push(matchedLyricPath);
    } else if (fs.existsSync(localLyricsPath)) {
      lyricsText = fs.readFileSync(localLyricsPath, "utf8").replace(/\r\n/g, "\n").trim();
    } else {
      lyricsText = await fetchSyncedLyricsFromLrclib(title, artistNames);
    }

    let itunesMeta = null;
    const matchedImagePath = pairedImages.get(keyClean) || pairedImages.get(keyRawPrimary);
    const existingLocalCover = localSongExisting?.coverUrl || "";
    const rawTagAlbum = !isJunkAlbumTitle(common.album, title) ? String(common.album || "").trim() : "";
    const prelimAlbumTitle = folderAlbum || rawTagAlbum;
    const prelimMatchedAlbumImg = prelimAlbumTitle
      ? albumImages.get(`${slugify(prelimAlbumTitle)}::${primaryArtistSlug}`) ||
        albumImages.get(`${slugify(prelimAlbumTitle)}::${artistSlug}`) ||
        albumImages.get(`${slugify(prelimAlbumTitle)}::`)
      : null;
    if (!matchedImagePath && !prelimMatchedAlbumImg && !embeddedPicture && !existingLocalCover) {
      itunesMeta = await fetchItunesMetadata(title, artistNames);
      if (durationMs <= 0 && itunesMeta?.durationMs > 0) durationMs = itunesMeta.durationMs;
    }

    const rawItunesAlbum = !isJunkAlbumTitle(itunesMeta?.albumTitle, title)
      ? String(itunesMeta?.albumTitle || "").trim()
      : "";
    const candidateAlbumTitle = prelimAlbumTitle || rawItunesAlbum;
    const matchedAlbumImg =
      prelimMatchedAlbumImg ||
      (candidateAlbumTitle
        ? albumImages.get(`${slugify(candidateAlbumTitle)}::${primaryArtistSlug}`) ||
          albumImages.get(`${slugify(candidateAlbumTitle)}::${artistSlug}`) ||
          albumImages.get(`${slugify(candidateAlbumTitle)}::`)
        : null);

    const shouldAttachAlbum =
      !noAlbumFlag &&
      Boolean(
        folderAlbum ||
          matchedAlbumImg ||
          (withAlbumsFlag && candidateAlbumTitle)
      );
    const albumTitle = shouldAttachAlbum ? candidateAlbumTitle : "";
    const albumId = albumTitle ? `alb_${slugify(albumTitle)}_${primaryArtistSlug}` : "";

    console.log(
      `\n▶ Đang xử lý: "${title}" - ${artistName} (${durationMs} ms, thể loại: ${genreInfo.name}` +
        `${replayGainDb !== undefined ? `, ReplayGain: ${replayGainDb} dB` : ""})`
    );

    const hasExplicitNormal = Boolean(track.files.normal);
    const hasExplicitHigh = Boolean(track.files.high);
    const hasExplicitLossless = Boolean(!noLosslessMode && track.files.lossless);

    const audioUrls = {
      normal:
        hasExplicitNormal || autoQualitiesMode
          ? `[DRY-RUN] grandsoniq/songs/${songId}_normal.mp3`
          : "",
      high:
        hasExplicitHigh || autoQualitiesMode
          ? `[DRY-RUN] grandsoniq/songs/${songId}_high.mp3`
          : "",
      lossless:
        noLosslessMode
          ? ""
          : hasExplicitLossless || autoQualitiesMode
            ? `[DRY-RUN] grandsoniq/songs/${songId}_lossless.flac`
            : ""
    };
    let audioUrl = audioUrls.high || audioUrls.normal || audioUrls.lossless;
    let albumCoverUrl = "";
    if (shouldAttachAlbum && albumId && matchedAlbumImg) {
      processedFilesToMove.push(matchedAlbumImg);
      if (uploadedAlbumCovers.has(albumId)) {
        albumCoverUrl = uploadedAlbumCovers.get(albumId);
      } else if (!isDryRun && hasCloudinary) {
        albumCoverUrl = await uploadFileToCloudinary(matchedAlbumImg, {
          resource_type: "image",
          folder: "grandsoniq/covers",
          public_id: `cover_${albumId}`,
          overwrite: true
        });
        uploadedAlbumCovers.set(albumId, albumCoverUrl);
      } else if (isDryRun) {
        albumCoverUrl = `[DRY-RUN] grandsoniq/covers/cover_${albumId}`;
        uploadedAlbumCovers.set(albumId, albumCoverUrl);
      }
    }

    let coverUrl =
      existingLocalCover ||
      albumCoverUrl ||
      `[DRY-RUN] grandsoniq/covers/cover_${songId}`;

    if (matchedImagePath) {
      processedFilesToMove.push(matchedImagePath);
    }

    if (!isDryRun && hasCloudinary) {
      const explicitUrlByTier = {};
      const explicitMetaByTier = {};
      for (const tier of targetTiers) {
        const explicitFile = track.files[tier];
        if (explicitFile) {
          const uploadedRes = await uploadFileToCloudinaryFull(explicitFile, {
            resource_type: "video",
            folder: "grandsoniq/songs",
            public_id: `${songId}_${tier}`,
            overwrite: true
          });
          explicitUrlByTier[tier] = uploadedRes.secure_url;
          explicitMetaByTier[tier] = uploadedRes;
          console.log(`  ↑ Upload file gốc [${tier}]: ${path.basename(explicitFile)}`);
        }
      }

      const missingTiers = autoQualitiesMode ? targetTiers.filter((t) => !explicitUrlByTier[t]) : [];
      if (missingTiers.length > 0) {
        const alreadyUploadedMaster =
          explicitMetaByTier.lossless || explicitMetaByTier.high || explicitMetaByTier.normal || null;
        const sourceForMissing =
          track.files.lossless || track.files.high || track.files.untyped || track.files.normal;

        if (ffmpegBin) {
          const tempDir = fs.mkdtempSync(path.join(os.tmpdir(), "grandsoniq-3q-"));
          try {
            for (const tier of missingTiers) {
              const profile = QUALITY_PROFILES[tier];
              const outFile = path.join(tempDir, `${songId}_${tier}${profile.ext}`);
              transcodeAudioWithFfmpeg(ffmpegBin, sourceForMissing, outFile, tier);
              explicitUrlByTier[tier] = await uploadFileToCloudinary(outFile, {
                resource_type: "video",
                folder: "grandsoniq/songs",
                public_id: `${songId}_${tier}`,
                overwrite: true
              });
              console.log(`  ↑ Encode & upload [${tier}] qua ffmpeg.`);
            }
          } finally {
            fs.rmSync(tempDir, { recursive: true, force: true });
          }
        } else {
          const eagerSpecs = missingTiers.map((tier) => QUALITY_PROFILES[tier].cloudinaryTransform);
          let masterRes = alreadyUploadedMaster;
          try {
            if (alreadyUploadedMaster?.public_id) {
              masterRes = await cloudinary.uploader.explicit(alreadyUploadedMaster.public_id, {
                type: "upload",
                resource_type: "video",
                eager: eagerSpecs,
                eager_async: false
              });
            } else {
              masterRes = await uploadFileToCloudinaryFull(sourceForMissing, {
                resource_type: "video",
                folder: "grandsoniq/songs",
                public_id: songId,
                overwrite: true,
                eager: eagerSpecs,
                eager_async: false
              });
            }
          } catch (eagerErr) {
            console.warn(
              `  ⚠ Cloudinary eager không khả dụng (${eagerErr.message || eagerErr}); dùng URL gốc & biến đổi dẫn xuất.`
            );
            if (!masterRes) {
              masterRes = await uploadFileToCloudinaryFull(sourceForMissing, {
                resource_type: "video",
                folder: "grandsoniq/songs",
                public_id: songId,
                overwrite: true
              });
            }
          }

          const eagerOutputs = Array.isArray(masterRes?.eager) ? masterRes.eager : [];
          missingTiers.forEach((tier, idx) => {
            const profile = QUALITY_PROFILES[tier];
            const eagerUrl = eagerOutputs[idx]?.secure_url;
            if (eagerUrl) {
              explicitUrlByTier[tier] = eagerUrl;
            } else if (masterRes?.public_id) {
              explicitUrlByTier[tier] = cloudinary.url(masterRes.public_id, {
                resource_type: "video",
                version: masterRes.version,
                format: profile.format,
                transformation: [profile.cloudinaryTransform],
                secure: true,
                analytics: false
              });
            }
          });
          console.log(
            `  ↑ Đã tạo đủ ${targetTiers.length} chất lượng trên Cloudinary (${missingTiers.join(", ")}).`
          );
        }
      }

      audioUrls.normal = explicitUrlByTier.normal || "";
      audioUrls.high = explicitUrlByTier.high || "";
      audioUrls.lossless = noLosslessMode ? "" : (explicitUrlByTier.lossless || "");
      audioUrl = audioUrls.high || audioUrls.normal || audioUrls.lossless;

      if (matchedImagePath) {
        coverUrl = await uploadFileToCloudinary(matchedImagePath, {
          resource_type: "image",
          folder: "grandsoniq/covers",
          public_id: `cover_${songId}`,
          overwrite: true
        });
      } else if (albumCoverUrl) {
        coverUrl = albumCoverUrl;
      } else if (embeddedPicture?.data) {
        coverUrl = await uploadBufferToCloudinary(Buffer.from(embeddedPicture.data), {
          resource_type: "image",
          folder: "grandsoniq/covers",
          public_id: `cover_${songId}`,
          overwrite: true
        });
      } else if (existingLocalCover) {
        coverUrl = existingLocalCover;
      } else if (itunesMeta?.coverUrl) {
        coverUrl = await uploadFileToCloudinary(itunesMeta.coverUrl, {
          resource_type: "image",
          folder: "grandsoniq/covers",
          public_id: `cover_${songId}`,
          overwrite: true
        });
      } else {
        const defaultCover = findMatchingDefaultCover(genreInfo.id);
        if (defaultCover) {
          coverUrl = await uploadFileToCloudinary(defaultCover, {
            resource_type: "image",
            folder: "grandsoniq/covers",
            public_id: `default_${genreInfo.id}`,
            overwrite: false
          });
        } else {
          coverUrl = "";
        }
      }
    }
    if (!albumCoverUrl) {
      albumCoverUrl = coverUrl;
    }

    const artistEntries = [];
    for (let i = 0; i < artistIds.length; i++) {
      const singleArtistId = artistIds[i];
      const singleArtistName = artistNames[i];
      const singleArtistSlug = slugify(singleArtistName) || singleArtistId.replace(/^art_/, "");
      const avatarPath = artistAvatars.get(singleArtistSlug);
      const bannerPath = artistCovers.get(singleArtistSlug);

      let singleAvatarUrl = coverUrl;
      let singleCoverUrl = coverUrl;
      const cachedMedia = uploadedArtistMedia.get(singleArtistId) || {};

      if (avatarPath) {
        processedFilesToMove.push(avatarPath);
        if (cachedMedia.avatarUrl) {
          singleAvatarUrl = cachedMedia.avatarUrl;
        } else if (!isDryRun && hasCloudinary) {
          singleAvatarUrl = await uploadFileToCloudinary(avatarPath, {
            resource_type: "image",
            folder: "grandsoniq/artists",
            public_id: `${singleArtistId}_avatar`,
            overwrite: true
          });
          cachedMedia.avatarUrl = singleAvatarUrl;
        }
      }
      if (bannerPath) {
        processedFilesToMove.push(bannerPath);
        if (cachedMedia.coverUrl) {
          singleCoverUrl = cachedMedia.coverUrl;
        } else if (!isDryRun && hasCloudinary) {
          singleCoverUrl = await uploadFileToCloudinary(bannerPath, {
            resource_type: "image",
            folder: "grandsoniq/artists",
            public_id: `${singleArtistId}_cover`,
            overwrite: true
          });
          cachedMedia.coverUrl = singleCoverUrl;
        }
      }
      if (avatarPath || bannerPath) {
        uploadedArtistMedia.set(singleArtistId, cachedMedia);
      }

      artistEntries.push({
        doc: buildArtistDoc({
          id: singleArtistId,
          name: singleArtistName,
          avatarUrl: singleAvatarUrl,
          coverUrl: singleCoverUrl
        }),
        hasAvatar: Boolean(avatarPath),
        hasBanner: Boolean(bannerPath),
        avatarUrl: singleAvatarUrl,
        coverUrl: singleCoverUrl
      });
    }

    const nowMs = Date.now();
    const genreDoc = buildGenreDoc(genreInfo);
    const trackNumber = Number(common.track?.no) > 0 ? Math.round(Number(common.track.no)) : 1;
    const albumDoc = shouldAttachAlbum && albumId
      ? buildAlbumDoc(
          {
            id: albumId,
            title: albumTitle,
            artist_id: primaryArtistId,
            publisher_id: publisherId,
            cover_url: albumCoverUrl,
            submitted_by_uid: submittedByUid,
            reviewed_by: submittedByUid
          },
          nowMs
        )
      : null;
    const basePlaylistIds = uniqueStrings(localSongExisting?.playlistIds);
    const preservedPlayCount =
      typeof localSongExisting?.playCount === "number" ? localSongExisting.playCount : 0;
    const songDoc = buildSongDoc(
      {
        id: songId,
        title,
        album_id: albumId,
        track_number: trackNumber,
        publisher_id: publisherId,
        genre: genreInfo.name,
        genre_id: genreInfo.id,
        duration_ms: durationMs,
        play_count: preservedPlayCount,
        is_premium: Boolean(localSongExisting?.isPremium),
        cover_url: coverUrl,
        lyrics: lyricsText,
        submitted_by_uid: submittedByUid,
        reviewed_by: submittedByUid
      },
      BASE_DIR,
      nowMs
    );
    const songArtistDocs = buildSongArtistDocs({ id: songId, artistIds }, songId);
    const songAudioTierDocs = buildSongAudioTierDocs(
      { id: songId, audioUrls, audioUrl, is_premium: songDoc.data.is_premium },
      songId
    );

    if (isDryRun) {
      console.log(
        `  [DRY-RUN] song=${songDoc.id}, publisher=${publisherId}, sourceFiles=${track.allPaths.length}, ` +
          `qualities=[N:${Boolean(audioUrls.normal)}, H:${Boolean(audioUrls.high)}, L:${Boolean(audioUrls.lossless)}] (${songAudioTierDocs.length} tiers), ` +
          `song_artists=[${artistIds.join(", ")}], album=${albumDoc ? albumDoc.id : "none"}, ` +
          `lyricsLines=${lyricsText ? lyricsText.split("\n").length : 0}, ` +
          `coverSource=${matchedImagePath ? "file" : matchedAlbumImg ? "album-image" : embeddedPicture ? "mp3-tag" : existingLocalCover ? "existing" : itunesMeta?.coverUrl ? "itunes" : "default"}`
      );
    } else {
      await db.collection("genres").doc(genreDoc.id).set(genreDoc.data, { merge: true });

      for (const entry of artistEntries) {
        const artistRef = db.collection("artists").doc(entry.doc.id);
        const existingArtist = await artistRef.get();
        if (existingArtist.exists) {
          const prevArtist = existingArtist.data() || {};
          const prevAvatar = prevArtist.avatar_url || prevArtist.avatarUrl || "";
          const prevCover = prevArtist.cover_url || prevArtist.coverUrl || "";
          const updates = { updated_at: entry.doc.data.updated_at };
          if (entry.hasAvatar || (!prevAvatar && entry.avatarUrl)) {
            updates.avatar_url = entry.avatarUrl;
          }
          if (entry.hasBanner || (!prevCover && entry.coverUrl)) {
            updates.cover_url = entry.coverUrl;
          }
          await artistRef.set(updates, { merge: true });
        } else {
          await artistRef.set(entry.doc.data, { merge: true });
        }
      }

      if (albumDoc) {
        const albumRef = db.collection("albums").doc(albumDoc.id);
        const existingAlbum = await albumRef.get();
        if (existingAlbum.exists) {
          if (matchedAlbumImg) {
            await albumRef.set({ cover_url: albumCoverUrl }, { merge: true });
          }
        } else {
          await albumRef.set(albumDoc.data, { merge: true });
        }
        if (!existingAlbum.exists || forceNotify) {
          newlyPublishedAlbums.set(albumDoc.id, {
            ...albumDoc.data,
            artistIds: [primaryArtistId],
            artistNames: [artistName],
            artistName
          });
        }
      }

      const songRef = db.collection("songs").doc(songDoc.id);
      const existingSongSnap = await songRef.get();
      const existingSongData = existingSongSnap.exists ? existingSongSnap.data() || {} : {};
      const existingPlayCount = existingSongData.play_count ?? existingSongData.playCount ?? 0;
      if (typeof existingPlayCount === "number" && existingPlayCount > songDoc.data.play_count) {
        songDoc.data.play_count = existingPlayCount;
      }
      const existingCoverUrl = existingSongData.cover_url || existingSongData.coverUrl || "";
      if (!songDoc.data.cover_url && existingCoverUrl) {
        songDoc.data.cover_url = existingCoverUrl;
        coverUrl = existingCoverUrl;
      }
      if (!songDoc.data.lyrics && existingSongData.lyrics) {
        songDoc.data.lyrics = existingSongData.lyrics;
      }
      const existingPremium = existingSongData.is_premium ?? existingSongData.isPremium;
      if (existingPremium !== undefined) {
        songDoc.data.is_premium = Boolean(existingPremium);
      }

      await songRef.set(songDoc.data, { merge: true });

      const existingSaSnap = await db.collection("song_artists").where("song_id", "==", songDoc.id).get();
      const targetSaIds = new Set(songArtistDocs.map((item) => item.id));
      const relBatch = db.batch();
      for (const staleDoc of existingSaSnap.docs) {
        if (!targetSaIds.has(staleDoc.id)) {
          relBatch.delete(staleDoc.ref);
        }
      }
      for (const saDoc of songArtistDocs) {
        relBatch.set(db.collection("song_artists").doc(saDoc.id), saDoc.data, { merge: true });
      }
      for (const tierDoc of songAudioTierDocs) {
        relBatch.set(
          db.collection("song_audio_tiers").doc(tierDoc.id),
          { ...tierDoc.data, requires_premium: tierDoc.data.quality_tier === "lossless" || songDoc.data.is_premium },
          { merge: true }
        );
      }
      await relBatch.commit();

      console.log(
        `  ✓ Đã lưu Firestore 3NF: songs/${songDoc.id} (${songArtistDocs.length} song_artists, ${songAudioTierDocs.length} audio_tiers)`
      );
      if (!existingSongSnap.exists || forceNotify) {
        newlyPublishedSongs.push({
          id: songDoc.id,
          data: { ...songDoc.data, artistIds, artistNames, artistName }
        });
      }

      if (!skipDataJsonSync) {
        let lyricsFileRel = "";
        if (lyricsText) {
          lyricsFileRel = `lyrics/${songId}.lrc`;
          fs.writeFileSync(path.join(BASE_DIR, lyricsFileRel), `${lyricsText}\n`, "utf8");
        }
        upsertJsonEntry(localData.genres, "id", { id: genreDoc.id, ...genreDoc.data });
        for (const entry of artistEntries) {
          upsertArtistJsonPreserveExisting(localData.artists, entry);
        }
        if (albumDoc) {
          const prevAlbumJson = (localData.albums || []).find((a) => a.id === albumId);
          const mergedSongIds = Array.from(new Set([...(prevAlbumJson?.songIds || []), songId]));
          upsertJsonEntry(localData.albums, "id", {
            id: albumDoc.id,
            title: albumDoc.data.title,
            titleLowercase: albumDoc.data.title.toLowerCase(),
            artistId: primaryArtistId,
            artistName: prevAlbumJson?.artistName || artistName,
            publisherId,
            coverUrl: matchedAlbumImg ? albumCoverUrl : (prevAlbumJson?.coverUrl || albumCoverUrl),
            songIds: mergedSongIds
          });
        }
        upsertJsonEntry(localData.songs, "id", {
          id: songId,
          title,
          artistIds,
          artistNames,
          artistName,
          albumId,
          publisherId,
          trackNumber,
          playlistIds: basePlaylistIds,
          genre: genreInfo.name,
          genreId: genreInfo.id,
          mood: localSongExisting?.mood || "Chill",
          duration: durationMs,
          playCount: songDoc.data.play_count,
          audioUrl,
          audioUrls,
          coverUrl,
          ...(replayGainDb !== undefined ? { replayGainDb } : {}),
          ...(lyricsFileRel ? { lyricsFile: lyricsFileRel } : { lyrics: "" }),
          isPremium: songDoc.data.is_premium
        });
        const savedSongEntry = localData.songs.find((s) => s.id === songId);
        if (savedSongEntry) delete savedSongEntry.artistId;
      }
    }

    songCatalogMap.set(songId, {
      id: songId,
      title,
      artistIds,
      artistNames,
      artistName,
      genre: genreInfo.name,
      genreId: genreInfo.id,
      coverUrl: isDryRun ? "" : coverUrl,
      playlistIds: basePlaylistIds,
      filenameTitle: nameMeta.title,
      filenameArtistName: nameMeta.artistName
    });

    for (const trackFilePath of track.allPaths) {
      processedFilesToMove.push(trackFilePath);
    }
  }

  const songCatalog = Array.from(songCatalogMap.values());
  for (const [, plInfo] of playlistsMap.entries()) {
    const plId = `pl_${slugify(plInfo.name)}`;
    if (plInfo.imagePath) processedFilesToMove.push(plInfo.imagePath);
    for (const listPath of plInfo.listPaths) {
      processedFilesToMove.push(listPath);
    }

    const spec = readCombinedPlaylistSpec(plInfo.listPaths);
    const resolved =
      plInfo.listPaths.length > 0
        ? resolvePlaylistSongIds(spec, songCatalog)
        : { songIds: [], unmatched: [], ambiguous: [] };

    if (resolved.unmatched.length > 0) {
      console.warn(
        `  ⚠ Playlist "${plInfo.name}" không tìm thấy ${resolved.unmatched.length} bài: ${resolved.unmatched.join(" | ")}`
      );
    }
    for (const amb of resolved.ambiguous) {
      console.warn(
        `  ⚠ Playlist "${plInfo.name}" bị trùng tên "${amb.query}", hãy ghi rõ "<Tên Bài> - <Nghệ Sĩ>": ${amb.candidates.join("; ")}`
      );
    }

    if (isDryRun) {
      console.log(
        `  [DRY-RUN] Playlist ${plId} ("${plInfo.name}"): ` +
          `cover=${plInfo.imagePath ? path.basename(plInfo.imagePath) : "giữ cũ/fallback"}, ` +
          `listFiles=${plInfo.listPaths.length}, matchedSongs=${resolved.songIds.length}` +
          (resolved.songIds.length ? ` [${resolved.songIds.join(", ")}]` : "")
      );
      continue;
    }

    const plRef = db.collection("playlists").doc(plId);
    const existingPl = await plRef.get();
    const existingPlData = existingPl.exists ? existingPl.data() || {} : {};
    const localExisting = (localData.playlists || []).find((p) => p.id === plId);

    let plCoverUrl =
      existingPlData.cover_url || existingPlData.coverUrl || localExisting?.coverUrl || "";
    if (plInfo.imagePath && hasCloudinary) {
      plCoverUrl = await uploadFileToCloudinary(plInfo.imagePath, {
        resource_type: "image",
        folder: "grandsoniq/covers",
        public_id: `cover_${plId}`,
        overwrite: true
      });
    } else if (!plCoverUrl && resolved.songIds.length > 0) {
      const firstSong = songCatalogMap.get(resolved.songIds[0]);
      if (firstSong?.coverUrl) plCoverUrl = firstSong.coverUrl;
    }

    const ownerId =
      existingPlData.owner_id || existingPlData.ownerId || localExisting?.ownerId || submittedByUid;
    const isPublic =
      existingPlData.is_public !== undefined
        ? Boolean(existingPlData.is_public)
        : existingPlData.isPublic !== undefined
          ? Boolean(existingPlData.isPublic)
          : localExisting?.isPublic !== undefined
            ? Boolean(localExisting.isPublic)
            : true;
    const isCollaborative =
      existingPlData.is_collaborative !== undefined
        ? Boolean(existingPlData.is_collaborative)
        : existingPlData.isCollaborative !== undefined
          ? Boolean(existingPlData.isCollaborative)
          : Boolean(localExisting?.isCollaborative);

    const plDoc = buildPlaylistDoc({
      id: plId,
      name: plInfo.name,
      description: spec.description || existingPlData.description || localExisting?.description,
      cover_url: plCoverUrl,
      owner_id: ownerId,
      is_public: isPublic,
      is_collaborative: isCollaborative,
      last_edited_by: submittedByUid
    });

    if (existingPl.exists) {
      const updates = {
        name: plInfo.name,
        last_edited_by: submittedByUid,
        updated_at: plDoc.data.updated_at
      };
      if (plInfo.imagePath || (!(existingPlData.cover_url || existingPlData.coverUrl) && plCoverUrl)) {
        updates.cover_url = plCoverUrl;
      }
      if (spec.description) updates.description = spec.description;
      await plRef.set(updates, { merge: true });
    } else {
      await plRef.set(plDoc.data, { merge: true });
    }

    const existingPlSongsSnap = await db
      .collection("playlist_songs")
      .where("playlist_id", "==", plId)
      .get();
    const existingPosBySongId = new Map();
    let maxPosition = -1;
    for (const psDoc of existingPlSongsSnap.docs) {
      const psData = psDoc.data() || {};
      const psSongId = String(psData.song_id || "").trim();
      const pos = typeof psData.position === "number" ? psData.position : existingPosBySongId.size;
      if (psSongId) existingPosBySongId.set(psSongId, pos);
      if (pos > maxPosition) maxPosition = pos;
    }

    if (resolved.songIds.length > 0) {
      const plSongDocs = buildPlaylistSongDocs(
        { songIds: resolved.songIds },
        plId,
        submittedByUid
      ).map((item) => {
        const existingPos = existingPosBySongId.get(item.data.song_id);
        const position = existingPos !== undefined ? existingPos : ++maxPosition;
        return {
          ...item,
          data: { ...item.data, position }
        };
      });
      const BATCH_LIMIT = 400;
      for (let i = 0; i < plSongDocs.length; i += BATCH_LIMIT) {
        const batch = db.batch();
        for (const psItem of plSongDocs.slice(i, i + BATCH_LIMIT)) {
          batch.set(db.collection("playlist_songs").doc(psItem.id), psItem.data, { merge: true });
        }
        await batch.commit();
      }
      for (const songId of resolved.songIds) {
        const catEntry = songCatalogMap.get(songId);
        if (catEntry) {
          catEntry.playlistIds = uniqueStrings([...(catEntry.playlistIds || []), plId]);
        }
      }
    }

    if (!skipDataJsonSync) {
      const baseSongIds =
        existingPosBySongId.size > 0
          ? Array.from(existingPosBySongId.keys())
          : localExisting?.songIds || [];
      const mergedSongIds = Array.from(new Set([...baseSongIds, ...resolved.songIds]));
      upsertJsonEntry(localData.playlists, "id", {
        id: plId,
        name: plInfo.name,
        description: plDoc.data.description,
        ownerId: plDoc.data.owner_id,
        ownerName: localExisting?.ownerName || "GrandSoniq",
        coverUrl: plCoverUrl,
        category: spec.category || localExisting?.category || "mood",
        songIds: mergedSongIds,
        isPublic: plDoc.data.is_public,
        isCollaborative: plDoc.data.is_collaborative
      });
      for (const songId of mergedSongIds) {
        const localSong = (localData.songs || []).find((s) => s.id === songId);
        if (localSong) {
          localSong.playlistIds = uniqueStrings([...(localSong.playlistIds || []), plId]);
        }
      }
    }

    console.log(
      `  ✓ Đã cập nhật Playlist 3NF: playlists/${plId} (+${resolved.songIds.length} playlist_songs)`
    );
  }

  if (!isDryRun && !skipDataJsonSync) {
    localData.albums = (localData.albums || []).map(({ releaseDate, ...rest }) => rest);
    fs.writeFileSync(DATA_PATH, `${JSON.stringify(localData, null, 2)}\n`, "utf8");
    console.log(`\n✓ Đã đồng bộ lại scripts/firebase/data.json cho cả nhóm.`);
  }

  if (!isDryRun && !noNotify && (newlyPublishedSongs.length > 0 || newlyPublishedAlbums.size > 0)) {
    console.log("\n Đang gửi thông báo FCM phát hành mới tới follower...");
    for (const [pubAlbumId, pubAlbumData] of newlyPublishedAlbums.entries()) {
      const stats = await notifyNewAlbumData(db, pubAlbumId, pubAlbumData);
      console.log(
        `  ✓ FCM album/${pubAlbumId}: followers=${stats.followersMatched}, sent=${stats.sent}, dup=${stats.skippedDuplicate}`
      );
    }
    for (const item of newlyPublishedSongs) {
      const stats = await notifyNewSongData(db, item.id, item.data);
      console.log(
        `  ✓ FCM songs/${item.id}: followers=${stats.followersMatched}, sent=${stats.sent}, dup=${stats.skippedDuplicate}`
      );
    }
  }

  if (!isDryRun && !keepFiles) {
    for (const filePath of new Set(processedFilesToMove)) {
      if (fs.existsSync(filePath)) {
        moveToUploaded(filePath);
      }
    }
    console.log(`Đã chuyển các file vừa xử lý sang scripts/firebase/uploaded/.`);
  }
}

run().catch((err) => {
  console.error("Lỗi auto-upload:", err.message || err);
  process.exit(1);
});
