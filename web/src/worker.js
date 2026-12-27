const GITHUB_RELEASES_API = "https://api.github.com/repos/ardiw1123/scify/releases";
const ALLOWED_GITHUB_RELEASE_PREFIXES = [
  "/ardiw1123/scify/releases/download/",
  "/ardiw1123/scify/releases/latest/download/",
];
const ALLOWED_REDIRECT_HOSTS = new Set([
  "github.com",
  "objects.githubusercontent.com",
  "release-assets.githubusercontent.com",
  "github-releases.githubusercontent.com",
]);
const SUPPORTED_ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"];
const DEFAULT_ABI = "arm64-v8a";
const DEFAULT_VERSION = "1.2.0";
const STRICT_VERSION_RE = /^\d{1,4}\.\d{1,4}\.\d{1,4}$/;
const CANONICAL_APK_RE =
  /^scify-v(\d{1,4}\.\d{1,4}\.\d{1,4})-(arm64-v8a|armeabi-v7a|x86_64)\.apk$/;
const MAX_APK_SIZE_BYTES = 262_144_000;
const MAX_REDIRECT_HOPS = 3;
const GITHUB_API_TIMEOUT_MS = 8_000;
const DOWNLOAD_TIMEOUT_MS = 15_000;

const FALLBACK_ASSETS = {
  "arm64-v8a": {
    fileName: "scify-v1.2.0-arm64-v8a.apk",
    sizeBytes: 107282976,
    downloadUrl:
      "https://github.com/ardiw1123/scify/releases/latest/download/scify-v1.2.0-arm64-v8a.apk",
  },
  "armeabi-v7a": {
    fileName: "scify-v1.2.0-armeabi-v7a.apk",
    sizeBytes: 104342902,
    downloadUrl:
      "https://github.com/ardiw1123/scify/releases/latest/download/scify-v1.2.0-armeabi-v7a.apk",
  },
  x86_64: {
    fileName: "scify-v1.2.0-x86_64.apk",
    sizeBytes: 112382765,
    downloadUrl:
      "https://github.com/ardiw1123/scify/releases/latest/download/scify-v1.2.0-x86_64.apk",
  },
};

const DEFAULT_FILE_NAME = FALLBACK_ASSETS[DEFAULT_ABI].fileName;
const DEFAULT_SIZE_BYTES = FALLBACK_ASSETS[DEFAULT_ABI].sizeBytes;
const CACHE_TTL_MS = 300_000;
const RATE_LIMIT_BACKOFF_MS = 60_000;
const CACHE_KEY = "github_release_stats";
const CLICKS_KEY = "local_download_clicks";

let inflightStatsPromise = null;
let memoryBackoffUntil = 0;

function applySecurityHeaders(headers) {
  headers.set("X-Content-Type-Options", "nosniff");
  headers.set("X-Frame-Options", "DENY");
  headers.set("Referrer-Policy", "no-referrer");
  headers.set("Permissions-Policy", "camera=(), microphone=(), geolocation=()");
  headers.set(
    "Strict-Transport-Security",
    "max-age=31536000; includeSubDomains"
  );
  return headers;
}

function jsonResponse(
  data,
  status = 200,
  cacheControl = "no-store"
) {
  const headers = applySecurityHeaders(
    new Headers({
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": cacheControl,
    })
  );
  return new Response(JSON.stringify(data), { status, headers });
}

function textResponse(message, status = 500, extraHeaders = {}) {
  const headers = applySecurityHeaders(
    new Headers({
      "Content-Type": "text/plain; charset=utf-8",
      "Cache-Control": "no-store",
      ...extraHeaders,
    })
  );
  return new Response(message, { status, headers });
}

export function sanitizeApkFileName(rawName, abi) {
  const fallback = FALLBACK_ASSETS[abi]?.fileName || DEFAULT_FILE_NAME;
  if (typeof rawName !== "string") return fallback;
  const trimmed = rawName.trim();
  const match = CANONICAL_APK_RE.exec(trimmed);
  if (!match || match[2] !== abi) {
    return fallback;
  }
  return trimmed;
}

export function isAllowedGithubDownloadUrl(rawUrl, expectedAbi) {
  if (typeof rawUrl !== "string" || !SUPPORTED_ABIS.includes(expectedAbi)) {
    return false;
  }
  let parsed;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    return false;
  }
  if (parsed.protocol !== "https:") return false;
  if (parsed.username !== "" || parsed.password !== "") return false;
  if (parsed.port !== "") return false;
  if (parsed.hostname.toLowerCase() !== "github.com") return false;
  if (parsed.search !== "" || parsed.hash !== "") return false;

  const pathname = parsed.pathname;
  if (pathname.includes("..") || pathname.includes("\\")) return false;
  const hasAllowedPrefix = ALLOWED_GITHUB_RELEASE_PREFIXES.some((prefix) =>
    pathname.startsWith(prefix)
  );
  if (!hasAllowedPrefix) return false;

  const segments = pathname.split("/");
  const fileName = segments[segments.length - 1] || "";
  const match = CANONICAL_APK_RE.exec(fileName);
  return Boolean(match && match[2] === expectedAbi);
}

export function isAllowedRedirectHopUrl(rawUrl) {
  if (typeof rawUrl !== "string") return false;
  let parsed;
  try {
    parsed = new URL(rawUrl.trim());
  } catch {
    return false;
  }
  if (parsed.protocol !== "https:") return false;
  if (parsed.username !== "" || parsed.password !== "") return false;
  if (parsed.port !== "") return false;
  return ALLOWED_REDIRECT_HOSTS.has(parsed.hostname.toLowerCase());
}

function normalizeAsset(asset, abi, version) {
  if (
    !asset ||
    typeof asset.name !== "string" ||
    typeof asset.browser_download_url !== "string"
  ) {
    return null;
  }
  const expectedName = `scify-v${version}-${abi}.apk`;
  if (asset.name.trim().toLowerCase() !== expectedName) {
    return null;
  }
  if (!isAllowedGithubDownloadUrl(asset.browser_download_url, abi)) {
    return null;
  }
  const sizeBytes =
    typeof asset.size === "number" &&
    Number.isFinite(asset.size) &&
    asset.size > 0 &&
    asset.size <= MAX_APK_SIZE_BYTES
      ? Math.trunc(asset.size)
      : 0;
  return {
    fileName: expectedName,
    sizeBytes,
    downloadUrl: asset.browser_download_url.trim(),
  };
}

export function extractReleaseApks(release) {
  if (!release || release.draft || release.prerelease) return null;
  if (!Array.isArray(release.assets)) return null;

  const rawTag =
    typeof release.tag_name === "string" ? release.tag_name.trim() : "";
  const version = rawTag.replace(/^v/i, "");
  if (!STRICT_VERSION_RE.test(version)) return null;

  const map = {};
  for (const abi of SUPPORTED_ABIS) {
    const expectedName = `scify-v${version}-${abi}.apk`;
    const matched = release.assets.find(
      (asset) =>
        typeof asset?.name === "string" &&
        asset.name.trim().toLowerCase() === expectedName &&
        typeof asset.browser_download_url === "string"
    );
    const normalized = normalizeAsset(matched, abi, version);
    if (!normalized) {
      return null;
    }
    map[abi] = normalized;
  }

  return { version, assets: map };
}

function hasCompleteReleaseAssets(cached) {
  if (!cached || typeof cached !== "object") return false;
  if (typeof cached.version !== "string" || !STRICT_VERSION_RE.test(cached.version)) {
    return false;
  }
  if (!cached.assets || typeof cached.assets !== "object") return false;
  for (const abi of SUPPORTED_ABIS) {
    const item = cached.assets[abi];
    if (
      !item ||
      typeof item.fileName !== "string" ||
      typeof item.downloadUrl !== "string" ||
      item.fileName !== `scify-v${cached.version}-${abi}.apk` ||
      !isAllowedGithubDownloadUrl(item.downloadUrl, abi)
    ) {
      return false;
    }
  }
  return true;
}

export function buildPublicAssets(releaseStats) {
  const sourceAssets = hasCompleteReleaseAssets(releaseStats)
    ? releaseStats.assets
    : FALLBACK_ASSETS;
  const result = {};
  for (const abi of SUPPORTED_ABIS) {
    const item = sourceAssets[abi];
    const fallback = FALLBACK_ASSETS[abi];
    const fileName = sanitizeApkFileName(item?.fileName, abi);
    const sizeBytes =
      typeof item?.sizeBytes === "number" &&
      Number.isFinite(item.sizeBytes) &&
      item.sizeBytes > 0 &&
      item.sizeBytes <= MAX_APK_SIZE_BYTES
        ? Math.trunc(item.sizeBytes)
        : fallback.sizeBytes;
    result[abi] = { fileName, sizeBytes };
  }
  return result;
}

export function resolveDownloadTarget(releaseStats, abi) {
  const fallback = FALLBACK_ASSETS[abi];
  if (hasCompleteReleaseAssets(releaseStats)) {
    const fromCache = releaseStats.assets[abi];
    if (
      fromCache &&
      isAllowedGithubDownloadUrl(fromCache.downloadUrl, abi)
    ) {
      return {
        downloadUrl: fromCache.downloadUrl.trim(),
        fileName: sanitizeApkFileName(fromCache.fileName, abi),
      };
    }
  }
  return {
    downloadUrl: fallback.downloadUrl,
    fileName: fallback.fileName,
  };
}

async function fetchReleaseStatsFromUpstream(env, cached) {
  try {
    const headers = {
      "User-Agent": "scify-landing-worker",
      Accept: "application/vnd.github+json",
    };
    if (cached?.etag && hasCompleteReleaseAssets(cached)) {
      headers["If-None-Match"] = cached.etag;
    }

    const response = await fetch(GITHUB_RELEASES_API, {
      headers,
      redirect: "manual",
      signal: AbortSignal.timeout(GITHUB_API_TIMEOUT_MS),
    });

    if (response.status === 304 && hasCompleteReleaseAssets(cached)) {
      const refreshed = { ...cached, fetchedAt: Date.now() };
      try {
        await env.STATS_KV.put(CACHE_KEY, JSON.stringify(refreshed));
      } catch (err) {
        console.error(
          JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) })
        );
      }
      return refreshed;
    }

    if (!response.ok) {
      console.warn(
        JSON.stringify({ event: "github_api_non_ok", status: response.status })
      );
      memoryBackoffUntil = Date.now() + RATE_LIMIT_BACKOFF_MS;
      const backedOff = hasCompleteReleaseAssets(cached)
        ? {
            ...cached,
            fetchedAt: Date.now() - CACHE_TTL_MS + RATE_LIMIT_BACKOFF_MS,
          }
        : {
            backoffUntil: memoryBackoffUntil,
            fetchedAt: 0,
          };
      try {
        await env.STATS_KV.put(CACHE_KEY, JSON.stringify(backedOff));
      } catch (err) {
        console.error(
          JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) })
        );
      }
      return hasCompleteReleaseAssets(cached) ? backedOff : null;
    }

    const releases = await response.json();
    if (!Array.isArray(releases)) {
      return hasCompleteReleaseAssets(cached) ? cached : null;
    }

    const publishedReleases = releases.filter(
      (r) => r && !r.draft && !r.prerelease
    );
    let githubDownloads = 0;

    for (const release of publishedReleases) {
      if (!Array.isArray(release.assets)) continue;
      for (const asset of release.assets) {
        if (
          typeof asset?.name === "string" &&
          asset.name.toLowerCase().endsWith(".apk")
        ) {
          const count = Number(asset.download_count);
          if (Number.isFinite(count) && count > 0) {
            githubDownloads += count;
          }
        }
      }
    }

    let latest = null;
    for (const release of publishedReleases) {
      const extracted = extractReleaseApks(release);
      if (extracted) {
        latest = extracted;
        break;
      }
    }

    if (!latest) {
      if (hasCompleteReleaseAssets(cached)) {
        const retained = {
          ...cached,
          githubDownloads,
          etag: response.headers.get("ETag") || cached.etag || null,
          fetchedAt: Date.now(),
        };
        try {
          await env.STATS_KV.put(CACHE_KEY, JSON.stringify(retained));
        } catch (err) {
          console.error(
            JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) })
          );
        }
        return retained;
      }
      return null;
    }

    const defaultAsset = latest.assets[DEFAULT_ABI];
    const completeAssets = {};
    for (const abi of SUPPORTED_ABIS) {
      const item = latest.assets[abi];
      completeAssets[abi] = {
        fileName: item.fileName,
        sizeBytes: item.sizeBytes > 0 ? item.sizeBytes : 0,
        downloadUrl: item.downloadUrl,
      };
    }

    const fresh = {
      version: latest.version,
      fileName: defaultAsset.fileName,
      sizeBytes:
        defaultAsset.sizeBytes > 0 ? defaultAsset.sizeBytes : DEFAULT_SIZE_BYTES,
      downloadUrl: defaultAsset.downloadUrl,
      assets: completeAssets,
      githubDownloads,
      etag: response.headers.get("ETag") || cached?.etag || null,
      fetchedAt: Date.now(),
    };

    try {
      await env.STATS_KV.put(CACHE_KEY, JSON.stringify(fresh));
    } catch (err) {
      console.error(
        JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) })
      );
    }

    return fresh;
  } catch (err) {
    console.error(
      JSON.stringify({ event: "github_fetch_error", message: String(err) })
    );
    memoryBackoffUntil = Date.now() + RATE_LIMIT_BACKOFF_MS;
    return hasCompleteReleaseAssets(cached) ? cached : null;
  }
}

async function getReleaseStats(env, forceRefresh = false) {
  let cached = null;
  try {
    cached = await env.STATS_KV.get(CACHE_KEY, "json");
  } catch (err) {
    console.error(
      JSON.stringify({ event: "kv_read_error", key: CACHE_KEY, message: String(err) })
    );
  }

  const now = Date.now();
  if (!forceRefresh) {
    if (
      hasCompleteReleaseAssets(cached) &&
      typeof cached.fetchedAt === "number" &&
      now - cached.fetchedAt < CACHE_TTL_MS
    ) {
      return cached;
    }
    if (
      !hasCompleteReleaseAssets(cached) &&
      ((typeof cached?.backoffUntil === "number" && now < cached.backoffUntil) ||
        now < memoryBackoffUntil)
    ) {
      return null;
    }
  }

  if (inflightStatsPromise) {
    return inflightStatsPromise;
  }

  inflightStatsPromise = fetchReleaseStatsFromUpstream(env, cached).finally(
    () => {
      inflightStatsPromise = null;
    }
  );
  return inflightStatsPromise;
}

export function resetWorkerStateForTest() {
  inflightStatsPromise = null;
  memoryBackoffUntil = 0;
}

async function incrementLocalDownloads(env) {
  try {
    const raw = await env.STATS_KV.get(CLICKS_KEY);
    const current = Number.parseInt(raw || "0", 10);
    const next = Number.isFinite(current) && current >= 0 ? current + 1 : 1;
    await env.STATS_KV.put(CLICKS_KEY, String(next));
  } catch (err) {
    console.error(
      JSON.stringify({ event: "kv_increment_error", message: String(err) })
    );
  }
}

async function handleStats(env) {
  let kvReadFailed = false;
  const [releaseStats, localClicksRaw] = await Promise.all([
    getReleaseStats(env),
    env.STATS_KV.get(CLICKS_KEY).catch((err) => {
      kvReadFailed = true;
      console.error(
        JSON.stringify({ event: "kv_read_error", key: CLICKS_KEY, message: String(err) })
      );
      return null;
    }),
  ]);

  if (kvReadFailed && !releaseStats) {
    return jsonResponse({ error: "stats_unavailable" }, 503, "no-store");
  }

  const parsedLocal = Number.parseInt(localClicksRaw || "0", 10);
  const localClicks =
    Number.isFinite(parsedLocal) && parsedLocal >= 0 ? parsedLocal : 0;
  const githubDownloads =
    typeof releaseStats?.githubDownloads === "number" &&
    releaseStats.githubDownloads >= 0
      ? releaseStats.githubDownloads
      : 0;
  const downloads = Math.max(githubDownloads, localClicks);
  const completeStats = hasCompleteReleaseAssets(releaseStats)
    ? releaseStats
    : null;
  const publicAssets = buildPublicAssets(completeStats);

  return jsonResponse(
    {
      downloads,
      version: completeStats?.version || DEFAULT_VERSION,
      fileName: completeStats?.fileName || publicAssets[DEFAULT_ABI].fileName,
      sizeBytes:
        completeStats?.sizeBytes > 0
          ? completeStats.sizeBytes
          : publicAssets[DEFAULT_ABI].sizeBytes,
      assets: publicAssets,
      updatedAt: completeStats?.fetchedAt || Date.now(),
    },
    200,
    "public, max-age=60, stale-while-revalidate=240"
  );
}

export async function fetchWithValidatedRedirects(initialUrl, method) {
  let currentUrl = initialUrl;
  for (let hop = 0; hop <= MAX_REDIRECT_HOPS; hop++) {
    if (hop > 0 && !isAllowedRedirectHopUrl(currentUrl)) {
      throw new Error("disallowed_redirect_host");
    }
    const response = await fetch(currentUrl, {
      method,
      headers: {
        "User-Agent": "scify-landing-worker",
      },
      redirect: "manual",
      signal: AbortSignal.timeout(DOWNLOAD_TIMEOUT_MS),
    });
    if (
      response.status === 301 ||
      response.status === 302 ||
      response.status === 303 ||
      response.status === 307 ||
      response.status === 308
    ) {
      if (hop === MAX_REDIRECT_HOPS) {
        throw new Error("too_many_redirects");
      }
      const location = response.headers.get("Location");
      if (!location) {
        throw new Error("missing_redirect_location");
      }
      const nextUrl = new URL(location, currentUrl).toString();
      if (!isAllowedRedirectHopUrl(nextUrl)) {
        throw new Error("disallowed_redirect_host");
      }
      currentUrl = nextUrl;
      continue;
    }
    return response;
  }
  throw new Error("too_many_redirects");
}

async function handleDownload(request, env, ctx, url) {
  const rawAbi = url.searchParams.get("abi");
  const normalizedAbi =
    typeof rawAbi === "string" ? rawAbi.trim().toLowerCase() : "";
  const abi = normalizedAbi === "" ? DEFAULT_ABI : normalizedAbi;

  if (!SUPPORTED_ABIS.includes(abi)) {
    return textResponse(
      `Unsupported ABI "${normalizedAbi}". Use one of: ${SUPPORTED_ABIS.join(", ")}.`,
      400
    );
  }

  let downloadUrl;
  let safeFileName;
  try {
    const releaseStats = await getReleaseStats(env);
    const resolved = resolveDownloadTarget(releaseStats, abi);
    if (!isAllowedGithubDownloadUrl(resolved.downloadUrl, abi)) {
      downloadUrl = FALLBACK_ASSETS[abi].downloadUrl;
      safeFileName = FALLBACK_ASSETS[abi].fileName;
    } else {
      downloadUrl = resolved.downloadUrl;
      safeFileName = sanitizeApkFileName(resolved.fileName, abi);
    }
  } catch (err) {
    console.error(
      JSON.stringify({ event: "download_resolve_error", abi, message: String(err) })
    );
    downloadUrl = FALLBACK_ASSETS[abi].downloadUrl;
    safeFileName = FALLBACK_ASSETS[abi].fileName;
  }

  let upstream;
  try {
    upstream = await fetchWithValidatedRedirects(downloadUrl, request.method);
  } catch (err) {
    console.error(
      JSON.stringify({ event: "download_fetch_error", abi, message: String(err) })
    );
    return textResponse(
      "Download temporarily unavailable. Please try again.",
      502
    );
  }

  if (upstream.status !== 200) {
    console.warn(
      JSON.stringify({ event: "download_upstream_non_ok", abi, status: upstream.status })
    );
    return textResponse(
      "Download temporarily unavailable. Please try again.",
      502
    );
  }

  const upstreamType = (upstream.headers.get("Content-Type") || "")
    .trim()
    .toLowerCase();
  if (upstreamType.startsWith("text/html")) {
    console.warn(
      JSON.stringify({ event: "download_upstream_html", abi })
    );
    return textResponse(
      "Download temporarily unavailable. Please try again.",
      502
    );
  }

  const contentLengthRaw = upstream.headers.get("Content-Length");
  let validContentLength = null;
  if (contentLengthRaw !== null) {
    const parsedLength = Number.parseInt(contentLengthRaw, 10);
    if (
      !Number.isFinite(parsedLength) ||
      parsedLength <= 0 ||
      parsedLength > MAX_APK_SIZE_BYTES
    ) {
      console.warn(
        JSON.stringify({
          event: "download_upstream_invalid_length",
          abi,
          contentLength: contentLengthRaw,
        })
      );
      return textResponse(
        "Download temporarily unavailable. Please try again.",
        502
      );
    }
    validContentLength = String(parsedLength);
  }

  const headers = applySecurityHeaders(new Headers());
  headers.set("Content-Type", "application/vnd.android.package-archive");
  headers.set("Content-Disposition", `attachment; filename="${safeFileName}"`);
  headers.set("Cache-Control", "no-store");
  if (validContentLength !== null) {
    headers.set("Content-Length", validContentLength);
  }

  if (request.method === "GET") {
    ctx.waitUntil(incrementLocalDownloads(env));
  }

  return new Response(request.method === "HEAD" ? null : upstream.body, {
    status: 200,
    headers,
  });
}

export default {
  async fetch(request, env, ctx) {
    const url = new URL(request.url);

    if (url.pathname === "/api/stats") {
      if (request.method !== "GET") {
        return jsonResponse({ error: "method_not_allowed" }, 405, "no-store");
      }
      return handleStats(env);
    }

    if (url.pathname === "/download") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return textResponse("Method Not Allowed", 405, { Allow: "GET, HEAD" });
      }
      return handleDownload(request, env, ctx, url);
    }

    const assetResponse = await env.ASSETS.fetch(request);
    const headers = applySecurityHeaders(new Headers(assetResponse.headers));
    return new Response(assetResponse.body, {
      status: assetResponse.status,
      statusText: assetResponse.statusText,
      headers,
    });
  },
};
