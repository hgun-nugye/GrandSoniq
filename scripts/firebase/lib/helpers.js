const fs = require("fs");
const path = require("path");
const admin = require("firebase-admin");

const KNOWN_GENRES = {
  vpop: { id: "vpop", name: "V-Pop" },
  nhactre: { id: "vpop", name: "V-Pop" },
  pop: { id: "vpop", name: "V-Pop" },
  ballad: { id: "ballad", name: "Ballad" },
  indie: { id: "indie", name: "Indie" },
  chill: { id: "chill", name: "Chill" },
  lofi: { id: "chill", name: "Chill" },
  acoustic: { id: "acoustic", name: "Acoustic" },
  rap: { id: "rap", name: "Rap / Hip-Hop" },
  hiphop: { id: "rap", name: "Rap / Hip-Hop" }
};

function stripVietnamese(input) {
  if (!input) return "";
  return String(input)
    .normalize("NFD")
    .replace(/[\u0300-\u036f]/g, "")
    .replace(/đ/g, "d")
    .replace(/Đ/g, "D");
}

const VIETNAMESE_DIACRITICS_RE = /[\u00C0-\u024F\u1E00-\u1EFF]/;

function hasDiacritics(input) {
  return VIETNAMESE_DIACRITICS_RE.test(String(input || ""));
}

function slugify(input) {
  return stripVietnamese(input)
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "_")
    .replace(/^_+|_+$/g, "");
}

function normalizeGenre(rawGenre) {
  const trimmed = String(rawGenre || "").trim();
  if (!trimmed) return { id: "vpop", name: "V-Pop" };
  const key = slugify(trimmed).replace(/_/g, "");
  if (KNOWN_GENRES[key]) return { ...KNOWN_GENRES[key] };
  return {
    id: slugify(trimmed) || "vpop",
    name: trimmed
  };
}

const ARTIST_PAREN_COLLAB_RE = /(?:\(|\[)\s*(?:feat\.?|ft\.?|featuring|with)\s+([^)\]]+)(?:\)|\])/gi;
const ARTIST_SPLIT_RE = /\s*[,;&×/]\s*|\s+(?:feat\.?|ft\.?|featuring|with|x)\s+/i;

function uniqueStrings(values) {
  const result = [];
  const seen = new Set();
  for (const raw of Array.isArray(values) ? values : []) {
    if (typeof raw !== "string") continue;
    const trimmed = raw.trim();
    if (!trimmed || seen.has(trimmed)) continue;
    seen.add(trimmed);
    result.push(trimmed);
  }
  return result;
}

function splitArtistNames(input) {
  const chunks = Array.isArray(input) ? input : [input];
  const names = [];
  const seenKeys = new Set();

  for (const chunk of chunks) {
    if (typeof chunk !== "string") continue;
    const normalizedChunk = chunk.replace(ARTIST_PAREN_COLLAB_RE, ", $1");
    for (const part of normalizedChunk.split(ARTIST_SPLIT_RE)) {
      const clean = part.replace(/^[([]+|[)\]]+$/g, "").trim();
      if (!clean) continue;
      const key = slugify(clean) || clean.toLowerCase();
      if (seenKeys.has(key)) continue;
      seenKeys.add(key);
      names.push(clean);
    }
  }

  return names;
}

function resolveSongArtists(raw = {}) {
  const explicitIds = uniqueStrings(raw.artistIds);
  const explicitNames = uniqueStrings(raw.artistNames);

  let names = [];
  let ids = [];

  if (explicitNames.length > 0 || explicitIds.length > 0) {
    names =
      explicitNames.length > 0
        ? explicitNames
        : splitArtistNames(raw.artists || raw.artistName);
    if (names.length === 0 && explicitIds.length > 0) {
      names = explicitIds.map((id) => id.replace(/^art_/, "").replace(/_/g, " ") || "Nghệ sĩ");
    }

    if (explicitIds.length > 0) {
      ids = [...explicitIds];
      for (let i = ids.length; i < names.length; i++) {
        ids.push(`art_${slugify(names[i]) || "nghe_si"}`);
      }
    } else {
      ids = names.map((name) => `art_${slugify(name) || "nghe_si"}`);
    }
  } else {
    names = splitArtistNames(raw.artists || raw.artistName);
    if (names.length === 0) {
      names = ["Nghệ sĩ"];
    }
    ids = names.map((name, idx) => {
      if (names.length === 1 && idx === 0 && typeof raw.artistId === "string" && raw.artistId.trim()) {
        return raw.artistId.trim();
      }
      return `art_${slugify(name) || "nghe_si"}`;
    });
  }

  const artistIds = [];
  const artistNames = [];
  const seenIds = new Set();
  const limit = Math.max(ids.length, names.length);
  for (let i = 0; i < limit; i++) {
    const id = ids[i] || `art_${slugify(names[i]) || "nghe_si"}`;
    const name = names[i] || id;
    if (seenIds.has(id)) continue;
    seenIds.add(id);
    artistIds.push(id);
    artistNames.push(name);
  }

  return {
    artistIds,
    artistNames,
    artistName: artistNames.join(", "),
    primaryArtistId: artistIds[0] || ""
  };
}

function syncPlaylistLinksInCatalog(songs, playlists) {
  const songList = Array.isArray(songs) ? songs : [];
  const playlistList = Array.isArray(playlists) ? playlists : [];

  const songIdsByPlaylistId = new Map();
  const playlistIdsBySongId = new Map();

  for (const pl of playlistList) {
    if (!pl || !pl.id) continue;
    const ids = uniqueStrings(pl.songIds);
    songIdsByPlaylistId.set(pl.id, ids);
    for (const songId of ids) {
      if (!playlistIdsBySongId.has(songId)) {
        playlistIdsBySongId.set(songId, []);
      }
      const list = playlistIdsBySongId.get(songId);
      if (!list.includes(pl.id)) list.push(pl.id);
    }
  }

  for (const song of songList) {
    if (!song || !song.id) continue;
    const fromSong = uniqueStrings(song.playlistIds);
    for (const plId of fromSong) {
      if (songIdsByPlaylistId.has(plId)) {
        const list = songIdsByPlaylistId.get(plId);
        if (!list.includes(song.id)) list.push(song.id);
      }
      if (!playlistIdsBySongId.has(song.id)) {
        playlistIdsBySongId.set(song.id, []);
      }
      const plList = playlistIdsBySongId.get(song.id);
      if (!plList.includes(plId)) plList.push(plId);
    }
  }

  return {
    songs: songList.map((song) => {
      if (!song || !song.id) return song;
      return {
        ...song,
        playlistIds: playlistIdsBySongId.get(song.id) || uniqueStrings(song.playlistIds)
      };
    }),
    playlists: playlistList.map((pl) => {
      if (!pl || !pl.id) return pl;
      return {
        ...pl,
        songIds: songIdsByPlaylistId.get(pl.id) || uniqueStrings(pl.songIds)
      };
    })
  };
}

const QUALITY_SUFFIX_PATTERNS = [
  { tier: "normal", re: /(?:\s*[-_.]?\s*(?:\[(?:128k?(?:bps)?|normal)\]|\((?:128k?(?:bps)?|normal)\))|\s+-\s*(?:128k?|normal)|_(?:128k?|normal)|\.(?:128k?|normal))$/i },
  { tier: "high", re: /(?:\s*[-_.]?\s*(?:\[(?:320k?(?:bps)?|high)\]|\((?:320k?(?:bps)?|high)\))|\s+-\s*(?:320k?|high)|_(?:320k?|high)|\.(?:320k?|high))$/i },
  { tier: "lossless", re: /(?:\s*[-_.]?\s*(?:\[(?:lossless|flac|hires)\]|\((?:lossless|flac|hires)\))|\s+-\s*(?:lossless|flac)|_(?:lossless|flac)|\.(?:lossless|flac))$/i }
];

function parseAudioQualityFromFilename(basename, ext = "") {
  const raw = String(basename || "").trim();
  const normalizedExt = String(ext || "").toLowerCase();

  for (const rule of QUALITY_SUFFIX_PATTERNS) {
    if (rule.re.test(raw)) {
      const cleanBasename = raw.replace(rule.re, "").trim();
      if (cleanBasename) {
        return {
          cleanBasename,
          explicitTier: rule.tier
        };
      }
    }
  }

  if (normalizedExt === ".flac" || normalizedExt === ".wav") {
    return {
      cleanBasename: raw,
      explicitTier: "lossless"
    };
  }

  return {
    cleanBasename: raw,
    explicitTier: null
  };
}

function groupAudioFilesByTrack(audioFiles) {
  const groups = new Map();

  for (const filePath of Array.isArray(audioFiles) ? audioFiles : []) {
    const ext = path.extname(filePath).toLowerCase();
    const rawBase = path.basename(filePath, ext);
    const dirName = path.dirname(filePath);
    const { cleanBasename, explicitTier } = parseAudioQualityFromFilename(rawBase, ext);
    const groupKey = `${dirName.toLowerCase()}::${slugify(cleanBasename) || cleanBasename.toLowerCase()}`;

    if (!groups.has(groupKey)) {
      groups.set(groupKey, {
        dirName,
        cleanBasename,
        files: {
          normal: null,
          high: null,
          lossless: null,
          untyped: null
        },
        untypedPaths: [],
        allPaths: []
      });
    }

    const entry = groups.get(groupKey);
    entry.allPaths.push(filePath);

    if (explicitTier === "normal") {
      entry.files.normal = entry.files.normal || filePath;
    } else if (explicitTier === "high") {
      entry.files.high = entry.files.high || filePath;
    } else if (explicitTier === "lossless") {
      entry.files.lossless = entry.files.lossless || filePath;
    } else {
      entry.untypedPaths.push(filePath);
      if (!entry.files.untyped) {
        entry.files.untyped = filePath;
      }
    }
  }

  return Array.from(groups.values()).map((entry) => ({
    ...entry,
    primaryPath:
      entry.files.high ||
      entry.files.normal ||
      entry.files.lossless ||
      entry.files.untyped ||
      entry.allPaths[0]
  }));
}

function findUntypedAudioFiles(trackGroups) {
  const invalid = [];
  for (const track of Array.isArray(trackGroups) ? trackGroups : []) {
    for (const filePath of track?.untypedPaths || []) {
      invalid.push(filePath);
    }
  }
  return invalid;
}

function parseSongFilename(basename) {
  const clean = String(basename || "").trim();
  const parts = clean
    .split(" - ")
    .map((p) => p.trim())
    .filter(Boolean);
  if (parts.length >= 2) {
    return {
      title: parts[0],
      artistName: parts.slice(1).join(" - ")
    };
  }
  return {
    title: clean || "Bài hát chưa đặt tên",
    artistName: "Nghệ sĩ"
  };
}

const JUNK_ALBUM_RE = /^(?:single|unknown|album|unknown album|va|various artists|nhaccuatui(?:\.com)?|zingmp3(?:\.vn)?|chiasenhac(?:\.(?:vn|com))?|keeng(?:\.vn)?|soundcloud|youtube|spotify|tiktok)$/i;
const DOMAIN_LIKE_RE = /\.(?:com|vn|net|org|io|info)\b/i;

function isJunkAlbumTitle(rawAlbum, songTitle = "") {
  const clean = String(rawAlbum || "").trim();
  if (!clean) return true;
  if (JUNK_ALBUM_RE.test(clean) || DOMAIN_LIKE_RE.test(clean)) return true;
  const albumSlug = slugify(clean);
  if (!albumSlug) return true;
  if (songTitle && albumSlug === slugify(songTitle)) return true;
  return false;
}

function cleanUploadedTitle(tagTitle, filenameTitle, artistNames = []) {
  const rawFile = String(filenameTitle || "").trim();
  let cleanedTag = String(tagTitle || "").trim();

  if (cleanedTag) {
    const artistVariants = uniqueStrings([
      ...(Array.isArray(artistNames) ? artistNames : []),
      Array.isArray(artistNames) ? artistNames.join(", ") : ""
    ]);
    const sepIdx = cleanedTag.lastIndexOf(" - ");
    if (sepIdx > 0) {
      const suffix = cleanedTag.slice(sepIdx + 3).trim();
      const suffixSlug = slugify(suffix);
      if (suffixSlug && artistVariants.some((a) => slugify(a) === suffixSlug)) {
        cleanedTag = cleanedTag.slice(0, sepIdx).trim();
      }
    }
  }

  if (!cleanedTag) return rawFile || "Bài hát chưa đặt tên";
  if (
    rawFile &&
    hasDiacritics(rawFile) &&
    !hasDiacritics(cleanedTag) &&
    slugify(rawFile) === slugify(cleanedTag)
  ) {
    return rawFile;
  }
  return cleanedTag;
}

function resolveUploadedArtists(common = {}, baseName = "", nameMeta = parseSongFilename(baseName)) {
  const rawTagArtists =
    Array.isArray(common.artists) && common.artists.length > 0 ? common.artists : common.artist;
  const hasTagArtists = Array.isArray(rawTagArtists)
    ? rawTagArtists.some((v) => typeof v === "string" && v.trim().length > 0)
    : typeof rawTagArtists === "string" && rawTagArtists.trim().length > 0;
  const hasFilenameArtists = String(baseName || "").includes(" - ");

  if (!hasTagArtists) {
    return resolveSongArtists({ artistName: nameMeta.artistName });
  }

  const tagMeta = resolveSongArtists({ artists: rawTagArtists });
  if (hasFilenameArtists) {
    const fileMeta = resolveSongArtists({ artistName: nameMeta.artistName });
    if (fileMeta.artistIds.length > tagMeta.artistIds.length) {
      return fileMeta;
    }
    if (
      fileMeta.artistIds.length === tagMeta.artistIds.length &&
      hasDiacritics(fileMeta.artistName) &&
      !hasDiacritics(tagMeta.artistName) &&
      slugify(fileMeta.artistName) === slugify(tagMeta.artistName)
    ) {
      return fileMeta;
    }
  }
  return tagMeta;
}

function parseSidecarAssetName(basename) {
  const clean = String(basename || "").trim();
  const lower = clean.toLowerCase();

  if (lower.startsWith("album - ")) {
    const rest = clean.slice("album - ".length).split(" - ").map((s) => s.trim()).filter(Boolean);
    if (rest.length >= 2) {
      return { type: "album", albumTitle: rest[0], artistName: rest.slice(1).join(" - ") };
    }
    if (rest.length === 1) {
      return { type: "album", albumTitle: rest[0], artistName: "" };
    }
  }

  if (lower.startsWith("artist - ")) {
    const rest = clean.slice("artist - ".length).split(" - ").map((s) => s.trim()).filter(Boolean);
    if (rest.length >= 2) {
      const kind = rest[rest.length - 1].toLowerCase();
      const artistName = rest.slice(0, -1).join(" - ");
      if (kind === "avatar") return { type: "artist_avatar", artistName };
      if (kind === "cover" || kind === "banner") return { type: "artist_cover", artistName };
    }
    if (rest.length === 1) {
      return { type: "artist_avatar", artistName: rest[0] };
    }
  }

  if (lower.startsWith("playlist - ")) {
    const playlistName = clean.slice("playlist - ".length).trim();
    if (playlistName) {
      return { type: "playlist", playlistName };
    }
  }

  return null;
}

const AUDIO_EXT_SUFFIX_RE = /\.(mp3|m4a|flac|wav|ogg)$/i;

function parsePlaylistListContent(content) {
  const cleanText = String(content || "").replace(/^\uFEFF/, "");
  const lines = cleanText.split(/\r?\n/);
  const result = {
    description: "",
    category: "",
    genreRules: [],
    artistRules: [],
    includeAll: false,
    songQueries: []
  };

  for (const rawLine of lines) {
    const line = rawLine.trim();
    if (!line || line.startsWith("#")) continue;

    const lower = line.toLowerCase();
    if (lower === "@all") {
      result.includeAll = true;
      continue;
    }
    if (lower.startsWith("@description:")) {
      result.description = line.slice("@description:".length).trim();
      continue;
    }
    if (lower.startsWith("@category:")) {
      result.category = line.slice("@category:".length).trim();
      continue;
    }
    if (lower.startsWith("@genre:")) {
      const rawGenre = line.slice("@genre:".length).trim();
      if (rawGenre) result.genreRules.push(normalizeGenre(rawGenre).id);
      continue;
    }
    if (lower.startsWith("@artist:")) {
      const rawArtist = line.slice("@artist:".length).trim();
      const artistSlug = slugify(rawArtist);
      if (artistSlug) result.artistRules.push(artistSlug);
      continue;
    }

    result.songQueries.push(line);
  }

  return result;
}

function addUniqueId(target, seen, id) {
  if (!id || seen.has(id)) return;
  seen.add(id);
  target.push(id);
}

function extractArtistSlugs(artistInput) {
  const inputs = Array.isArray(artistInput) ? artistInput : [artistInput];
  const slugs = new Set();
  for (const raw of inputs) {
    if (typeof raw !== "string") continue;
    const clean = raw.trim();
    if (!clean) continue;
    const full = slugify(clean);
    if (full) slugs.add(full);
    for (const part of splitArtistNames(clean)) {
      const partSlug = slugify(part);
      if (partSlug) slugs.add(partSlug);
    }
  }
  return slugs;
}

function addToBucketMap(map, key, entry) {
  if (!key) return;
  const list = map.get(key) || [];
  if (!list.some((item) => item.id === entry.id)) {
    list.push(entry);
    map.set(key, list);
  }
}

function getSongArtistSlugSet(song) {
  const slugs = extractArtistSlugs([song.artistName, ...(Array.isArray(song.artistNames) ? song.artistNames : [])]);
  for (const id of uniqueStrings(song.artistIds)) {
    const stripped = id.replace(/^art_/, "");
    if (stripped) slugs.add(stripped);
  }
  if (typeof song.artistId === "string" && song.artistId.trim()) {
    const stripped = song.artistId.trim().replace(/^art_/, "");
    if (stripped) slugs.add(stripped);
  }
  return slugs;
}

function resolvePlaylistSongIds(listSpec, songCatalog) {
  const songs = Array.isArray(songCatalog) ? songCatalog : [];
  const byId = new Map();
  const byPair = new Map();
  const byFullSlug = new Map();
  const byTitleSlug = new Map();

  for (const song of songs) {
    if (!song || !song.id) continue;
    byId.set(String(song.id).toLowerCase(), song.id);

    const titleSlug = slugify(song.title);
    const resolvedArtists = resolveSongArtists(song);
    const artistSlug = slugify(resolvedArtists.artistName);
    if (titleSlug && artistSlug) {
      byPair.set(`${titleSlug}::${artistSlug}`, song.id);
      byFullSlug.set(`${titleSlug}_${artistSlug}`, song.id);
    }
    if (titleSlug) {
      for (const singleArtistName of resolvedArtists.artistNames) {
        const singleSlug = slugify(singleArtistName);
        if (singleSlug && !byPair.has(`${titleSlug}::${singleSlug}`)) {
          byPair.set(`${titleSlug}::${singleSlug}`, song.id);
        }
      }
    }
    addToBucketMap(byTitleSlug, titleSlug, song);

    if (song.filenameTitle && song.filenameArtistName) {
      const fnTitleSlug = slugify(song.filenameTitle);
      const fnArtistSlug = slugify(song.filenameArtistName);
      if (fnTitleSlug && fnArtistSlug) {
        if (!byPair.has(`${fnTitleSlug}::${fnArtistSlug}`)) {
          byPair.set(`${fnTitleSlug}::${fnArtistSlug}`, song.id);
        }
        if (!byFullSlug.has(`${fnTitleSlug}_${fnArtistSlug}`)) {
          byFullSlug.set(`${fnTitleSlug}_${fnArtistSlug}`, song.id);
        }
      }
      addToBucketMap(byTitleSlug, fnTitleSlug, song);
    }
  }

  const songIds = [];
  const seen = new Set();
  const unmatched = [];
  const ambiguous = [];

  if (listSpec.includeAll) {
    for (const song of songs) {
      addUniqueId(songIds, seen, song.id);
    }
  }

  for (const ruleGenreId of listSpec.genreRules || []) {
    for (const song of songs) {
      const songGenreId = normalizeGenre(song.genreId || song.genre || "").id;
      if (songGenreId === ruleGenreId) {
        addUniqueId(songIds, seen, song.id);
      }
    }
  }

  for (const ruleArtistSlug of listSpec.artistRules || []) {
    for (const song of songs) {
      const artistSlugs = getSongArtistSlugSet(song);
      const fnArtistSlug = slugify(song.filenameArtistName || "");
      const targetArtistId = `art_${ruleArtistSlug}`;
      if (
        artistSlugs.has(ruleArtistSlug) ||
        uniqueStrings(song.artistIds).includes(targetArtistId) ||
        song.artistId === targetArtistId ||
        (fnArtistSlug && fnArtistSlug === ruleArtistSlug)
      ) {
        addUniqueId(songIds, seen, song.id);
      }
    }
  }

  for (const rawQuery of listSpec.songQueries || []) {
    const cleaned = String(rawQuery || "").replace(AUDIO_EXT_SUFFIX_RE, "").trim();
    if (!cleaned) continue;

    const idHit = byId.get(cleaned.toLowerCase());
    if (idHit) {
      addUniqueId(songIds, seen, idHit);
      continue;
    }

    if (cleaned.includes(" - ")) {
      const parsed = parseSongFilename(cleaned);
      const parsedTitleSlug = slugify(parsed.title);
      const parsedArtistSlug = slugify(parsed.artistName);
      const pairKey = `${parsedTitleSlug}::${parsedArtistSlug}`;
      const pairHit = byPair.get(pairKey);
      if (pairHit) {
        addUniqueId(songIds, seen, pairHit);
        continue;
      }

      const titleMatches = byTitleSlug.get(parsedTitleSlug) || [];
      const artistFiltered = titleMatches.filter((s) =>
        getSongArtistSlugSet(s).has(parsedArtistSlug)
      );
      if (artistFiltered.length === 1) {
        addUniqueId(songIds, seen, artistFiltered[0].id);
        continue;
      }
      if (artistFiltered.length > 1) {
        ambiguous.push({
          query: rawQuery,
          candidates: artistFiltered.map((s) => `${s.title} - ${resolveSongArtists(s).artistName} (${s.id})`)
        });
        continue;
      }
    }

    const fullSlugHit = byFullSlug.get(slugify(cleaned));
    if (fullSlugHit) {
      addUniqueId(songIds, seen, fullSlugHit);
      continue;
    }

    const titleHits = byTitleSlug.get(slugify(cleaned)) || [];
    if (titleHits.length === 1) {
      addUniqueId(songIds, seen, titleHits[0].id);
      continue;
    }
    if (titleHits.length > 1) {
      ambiguous.push({
        query: rawQuery,
        candidates: titleHits.map((s) => `${s.title} - ${resolveSongArtists(s).artistName} (${s.id})`)
      });
      continue;
    }

    unmatched.push(rawQuery);
  }

  return { songIds, unmatched, ambiguous };
}

function resolveLyricsContent(entry, baseDir) {
  if (entry.lyricsFile) {
    const filePath = path.resolve(baseDir, entry.lyricsFile);
    if (fs.existsSync(filePath)) {
      return fs.readFileSync(filePath, "utf8").replace(/\r\n/g, "\n").trim();
    }
  }
  if (entry.id) {
    const conventionPath = path.resolve(baseDir, "lyrics", `${entry.id}.lrc`);
    if (fs.existsSync(conventionPath)) {
      return fs.readFileSync(conventionPath, "utf8").replace(/\r\n/g, "\n").trim();
    }
  }
  return String(entry.lyrics || "").replace(/\r\n/g, "\n").trim();
}

function toTimestamp(value, fallbackMs = Date.now()) {
  if (value instanceof admin.firestore.Timestamp) return value;
  if (typeof value === "number" && Number.isFinite(value)) {
    return admin.firestore.Timestamp.fromMillis(value);
  }
  if (typeof value === "string" && value.trim()) {
    const parsed = Date.parse(value);
    if (!Number.isNaN(parsed)) {
      return admin.firestore.Timestamp.fromMillis(parsed);
    }
  }
  return admin.firestore.Timestamp.fromMillis(fallbackMs);
}

function toReleaseDateString(value, fallbackMs = Date.now()) {
  if (typeof value === "string" && value.trim()) {
    const clean = value.trim();
    if (/^\d{4}-\d{2}-\d{2}/.test(clean)) {
      return clean.slice(0, 10);
    }
    const parsed = Date.parse(clean);
    if (!Number.isNaN(parsed)) {
      return new Date(parsed).toISOString().slice(0, 10);
    }
  }
  if (value instanceof admin.firestore.Timestamp) {
    return value.toDate().toISOString().slice(0, 10);
  }
  if (typeof value === "number" && Number.isFinite(value)) {
    return new Date(value).toISOString().slice(0, 10);
  }
  return new Date(fallbackMs).toISOString().slice(0, 10);
}

const AUDIO_TIER_META = {
  normal: { bitrate_kbps: 128 },
  high: { bitrate_kbps: 320 },
  lossless: { bitrate_kbps: 1411 }
};

function resolveAudioTierUrls(raw = {}) {
  const rawAudioUrls = raw.audioUrls || raw.audio_urls || {};
  const scopedNormal = String(rawAudioUrls.normal || "").trim();
  const scopedHigh = String(rawAudioUrls.high || "").trim();
  const scopedLossless = String(rawAudioUrls.lossless || "").trim();
  const hasScopedUrls = Boolean(scopedNormal || scopedHigh || scopedLossless);
  const fallbackUrl = String(raw.audioUrl || raw.audio_url || "").trim();
  if (hasScopedUrls) {
    return {
      normal: scopedNormal,
      high: scopedHigh,
      lossless: scopedLossless
    };
  }
  const isLegacyLosslessOnly = /\.(flac|wav)(?:$|[?#])/i.test(fallbackUrl);
  return {
    normal: "",
    high: isLegacyLosslessOnly ? "" : fallbackUrl,
    lossless: isLegacyLosslessOnly ? fallbackUrl : ""
  };
}

function buildGenreDoc(raw) {
  const genre = normalizeGenre(raw.name || raw.id);
  const id = raw.id || genre.id;
  return {
    id,
    data: {
      name: raw.name || genre.name
    }
  };
}

function buildArtistDoc(raw, fallbackMs = Date.now()) {
  const name = String(raw.name || "Nghệ sĩ").trim();
  const id = raw.id || `art_${slugify(name)}`;
  const avatarUrl = raw.avatar_url ?? raw.avatarUrl ?? "";
  const coverUrl = raw.cover_url ?? raw.coverUrl ?? avatarUrl ?? "";
  const isVerified =
    raw.is_verified !== undefined
      ? Boolean(raw.is_verified)
      : raw.isVerified !== undefined
        ? Boolean(raw.isVerified)
        : true;
  return {
    id,
    data: {
      id,
      name,
      bio: raw.bio || `Hồ sơ nghệ sĩ ${name}.`,
      avatar_url: avatarUrl,
      cover_url: coverUrl,
      is_verified: isVerified,
      updated_at: toTimestamp(raw.updated_at ?? raw.updatedAt, fallbackMs)
    }
  };
}

function buildAlbumDoc(raw, fallbackMs = Date.now()) {
  const title = String(raw.title || "Single").trim();
  const hasArtist = Boolean(
    String(raw.artistName || "").trim() ||
      String(raw.artist_id || raw.artistId || "").trim() ||
      (Array.isArray(raw.artistNames) && raw.artistNames.length > 0) ||
      (Array.isArray(raw.artistIds) && raw.artistIds.length > 0)
  );
  const artistMeta = hasArtist ? resolveSongArtists(raw) : null;
  const artistName = artistMeta ? artistMeta.artistName : "";
  const artistId = raw.artist_id || raw.artistId || (artistMeta ? artistMeta.primaryArtistId : "");
  const primaryArtistSlug = artistMeta
    ? slugify(artistMeta.artistNames[0] || artistName)
    : artistId.replace(/^art_/, "");
  const id = raw.id || `alb_${slugify(title)}${primaryArtistSlug ? `_${primaryArtistSlug}` : ""}`;
  const submittedByUid = raw.submitted_by_uid || raw.submittedByUid || "demo_admin_01";
  const createdAtTs = toTimestamp(raw.created_at ?? raw.createdAt, fallbackMs);

  return {
    id,
    data: {
      id,
      title,
      artist_id: artistId,
      publisher_id: raw.publisher_id ?? raw.publisherId ?? "pub_grandsoniq",
      cover_url: raw.cover_url ?? raw.coverUrl ?? "",
      release_date: toReleaseDateString(raw.release_date ?? raw.releaseDate, fallbackMs),
      moderation_status: raw.moderation_status || "approved",
      submitted_by_uid: submittedByUid,
      reviewed_by: raw.reviewed_by !== undefined ? raw.reviewed_by : submittedByUid,
      reviewed_at: raw.reviewed_at ? toTimestamp(raw.reviewed_at, fallbackMs) : createdAtTs,
      review_note: raw.review_note || "",
      created_at: createdAtTs
    }
  };
}

function buildSongDoc(raw, baseDir, fallbackMs = Date.now()) {
  const title = String(raw.title || "Bài hát").trim();
  const artistMeta = resolveSongArtists(raw);
  const id = raw.id || `song_${slugify(title)}_${slugify(artistMeta.artistName)}`;
  const genreInfo = normalizeGenre(raw.genre || raw.genre_id || raw.genreId || "V-Pop");
  const lyrics = resolveLyricsContent({ ...raw, id }, baseDir);
  const rawTrack = Number(raw.track_number ?? raw.trackNumber);
  const trackNumber = Number.isFinite(rawTrack) && rawTrack > 0 ? Math.round(rawTrack) : 1;
  const rawDuration = raw.duration_ms ?? raw.duration;
  const rawPlayCount = raw.play_count ?? raw.playCount;
  const submittedByUid = raw.submitted_by_uid || raw.submittedByUid || "demo_admin_01";
  const createdAtTs = toTimestamp(raw.created_at ?? raw.createdAt, fallbackMs);

  return {
    id,
    data: {
      id,
      title,
      genre_id: raw.genre_id || raw.genreId || genreInfo.id,
      album_id: raw.album_id ?? raw.albumId ?? "",
      track_number: trackNumber,
      publisher_id: raw.publisher_id ?? raw.publisherId ?? "pub_grandsoniq",
      cover_url: raw.cover_url ?? raw.coverUrl ?? "",
      duration_ms: typeof rawDuration === "number" ? Math.round(rawDuration) : 0,
      play_count: typeof rawPlayCount === "number" ? rawPlayCount : 0,
      lyrics,
      is_premium: Boolean(raw.is_premium ?? raw.isPremium),
      moderation_status: raw.moderation_status || "approved",
      submitted_by_uid: submittedByUid,
      reviewed_by: raw.reviewed_by !== undefined ? raw.reviewed_by : submittedByUid,
      reviewed_at: raw.reviewed_at ? toTimestamp(raw.reviewed_at, fallbackMs) : createdAtTs,
      review_note: raw.review_note || "",
      created_at: createdAtTs
    }
  };
}

function buildSongArtistDocs(raw, songIdOverride = "") {
  const title = String(raw.title || "Bài hát").trim();
  const artistMeta = resolveSongArtists(raw);
  const songId = songIdOverride || raw.id || `song_${slugify(title)}_${slugify(artistMeta.artistName)}`;
  return artistMeta.artistIds.map((artistId, index) => ({
    id: `${songId}__${artistId}`,
    data: {
      song_id: songId,
      artist_id: artistId,
      artist_role: index === 0 ? "primary" : "featured"
    }
  }));
}

function buildSongAudioTierDocs(raw, songIdOverride = "") {
  const title = String(raw.title || "Bài hát").trim();
  const artistMeta = resolveSongArtists(raw);
  const songId = songIdOverride || raw.id || `song_${slugify(title)}_${slugify(artistMeta.artistName)}`;
  const urls = resolveAudioTierUrls(raw);
  const isSongPremium = Boolean(raw.is_premium ?? raw.isPremium);

  return ["normal", "high", "lossless"]
    .filter((tier) => Boolean(urls[tier]))
    .map((tier) => ({
      id: `${songId}__${tier}`,
      data: {
        song_id: songId,
        quality_tier: tier,
        audio_url: urls[tier],
        bitrate_kbps: AUDIO_TIER_META[tier].bitrate_kbps,
        requires_premium: tier === "lossless" || isSongPremium
      }
    }));
}

function normalizeOwnerId(rawOwnerId) {
  const clean = String(rawOwnerId || "").trim();
  if (!clean || clean === "system" || clean === "user_demo_01") return "demo_admin_01";
  return clean;
}

function buildPlaylistDoc(raw, fallbackMs = Date.now()) {
  const name = String(raw.name || "Playlist mới").trim();
  const id = raw.id || `pl_${slugify(name)}`;
  const ownerId = normalizeOwnerId(raw.owner_id ?? raw.ownerId);
  const lastEditedBy = String(raw.last_edited_by ?? raw.lastEditedBy ?? "").trim() || ownerId;
  const createdAtTs = toTimestamp(raw.created_at ?? raw.createdAt, fallbackMs);

  return {
    id,
    data: {
      id,
      name,
      description: raw.description || `Tuyển chọn ${name}.`,
      owner_id: ownerId,
      cover_url: raw.cover_url ?? raw.coverUrl ?? "",
      is_public:
        raw.is_public !== undefined
          ? Boolean(raw.is_public)
          : raw.isPublic !== undefined
            ? Boolean(raw.isPublic)
            : true,
      is_collaborative: Boolean(raw.is_collaborative ?? raw.isCollaborative),
      last_edited_by: lastEditedBy,
      created_at: createdAtTs,
      updated_at: toTimestamp(raw.updated_at ?? raw.updatedAt, fallbackMs)
    }
  };
}

function buildPlaylistSongDocs(
  raw,
  playlistIdOverride = "",
  addedByOverride = "demo_admin_01",
  fallbackMs = Date.now()
) {
  const name = String(raw.name || "Playlist mới").trim();
  const playlistId = playlistIdOverride || raw.id || `pl_${slugify(name)}`;
  const songIds = uniqueStrings(raw.songIds || raw.song_ids);
  const addedBy = String(raw.added_by ?? raw.owner_id ?? raw.ownerId ?? addedByOverride).trim() || "demo_admin_01";
  const addedAtTs = toTimestamp(raw.added_at ?? raw.created_at ?? raw.createdAt, fallbackMs);

  return songIds.map((songId, index) => ({
    id: `${playlistId}__${songId}`,
    data: {
      playlist_id: playlistId,
      song_id: songId,
      position: index,
      added_by: addedBy,
      added_at: addedAtTs
    }
  }));
}

function buildUserDoc(raw, fallbackMs = Date.now()) {
  const uid = raw.uid || "user_demo_01";
  const isPremium = Boolean(raw.is_premium ?? raw.isPremium);
  const createdAtTs = toTimestamp(raw.created_at ?? raw.createdAt, fallbackMs);

  return {
    id: uid,
    data: {
      uid,
      display_name: raw.display_name ?? raw.displayName ?? "Nguyễn Văn A",
      email: raw.email || "demo@grandsoniq.app",
      email_verified: Boolean(raw.email_verified ?? raw.emailVerified ?? true),
      email_verified_at: toTimestamp(raw.email_verified_at ?? raw.created_at ?? raw.createdAt, fallbackMs),
      avatar_url: raw.avatar_url ?? raw.avatarUrl ?? "",
      gender: raw.gender ?? null,
      birth_date: raw.birth_date ?? null,
      onboarding_status: raw.onboarding_status || "completed",
      listening_tier: raw.listening_tier || (isPremium ? "premium" : "free"),
      premium_activated_at: isPremium ? toTimestamp(raw.premium_activated_at ?? raw.createdAt, fallbackMs) : null,
      premium_until: raw.premium_until ?? raw.premiumUntil ?? null,
      account_status: raw.account_status || "active",
      lock_reason: null,
      locked_at: null,
      created_at: createdAtTs
    }
  };
}

function buildUserSettingsDoc(raw, uidOverride = "", fallbackMs = Date.now()) {
  const uid = uidOverride || raw.user_id || raw.uid || "user_demo_01";
  const settings = raw.settings || raw || {};
  return {
    id: uid,
    data: {
      user_id: uid,
      audio_quality: settings.audio_quality || settings.audioQuality || "high",
      wifi_only_download:
        settings.wifi_only_download !== undefined
          ? Boolean(settings.wifi_only_download)
          : settings.wifiOnlyDownload !== undefined
            ? Boolean(settings.wifiOnlyDownload)
            : true,
      data_saver: Boolean(settings.data_saver ?? settings.dataSaver ?? false),
      notif_account_security:
        settings.notif_account_security !== undefined ? Boolean(settings.notif_account_security) : true,
      notif_new_releases:
        settings.notif_new_releases !== undefined ? Boolean(settings.notif_new_releases) : true,
      notif_premium_updates:
        settings.notif_premium_updates !== undefined ? Boolean(settings.notif_premium_updates) : true,
      notif_system_announcements:
        settings.notif_system_announcements !== undefined ? Boolean(settings.notif_system_announcements) : true,
      updated_at: toTimestamp(settings.updated_at, fallbackMs)
    }
  };
}

function findServiceAccountPath(baseDir, explicitArg) {
  if (explicitArg) {
    const resolved = path.resolve(explicitArg);
    if (!fs.existsSync(resolved)) {
      throw new Error(`Không tìm thấy file key tại: ${resolved}`);
    }
    return resolved;
  }

  const searchDirs = [baseDir, path.resolve(baseDir, "../..")];
  for (const dir of searchDirs) {
    const explicit = path.join(dir, "serviceAccountKey.json");
    if (fs.existsSync(explicit)) return explicit;

    if (fs.existsSync(dir)) {
      const files = fs.readdirSync(dir);
      const adminSdkFile = files.find(
        (f) => f.endsWith(".json") && f.includes("firebase-adminsdk")
      );
      if (adminSdkFile) return path.join(dir, adminSdkFile);
    }
  }

  throw new Error(
    "Chưa tìm thấy file Service Account JSON.\n" +
      "Hãy copy file *firebase-adminsdk*.json (hoặc đổi tên thành serviceAccountKey.json) " +
      `vào thư mục ${baseDir}, hoặc truyền đường dẫn file key làm tham số.`
  );
}

function initFirestore(baseDir, explicitArg) {
  const keyPath = findServiceAccountPath(baseDir, explicitArg);
  const serviceAccount = JSON.parse(fs.readFileSync(keyPath, "utf8"));
  if (serviceAccount.type !== "service_account") {
    throw new Error(
      `File ${keyPath} không phải Service Account Key (type != "service_account").`
    );
  }
  if (!admin.apps.length) {
    admin.initializeApp({
      credential: admin.credential.cert(serviceAccount)
    });
  }
  return admin.firestore();
}

module.exports = {
  admin,
  stripVietnamese,
  hasDiacritics,
  slugify,
  uniqueStrings,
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
  resolveLyricsContent,
  resolveAudioTierUrls,
  toReleaseDateString,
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
  findServiceAccountPath,
  initFirestore
};
