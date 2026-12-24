const GITHUB_RELEASES_API = "https://api.github.com/repos/ardiw1123/scify/releases";
const SUPPORTED_ABIS = ["arm64-v8a", "armeabi-v7a", "x86_64"];
const DEFAULT_ABI = "arm64-v8a";
const DEFAULT_VERSION = "1.2.0";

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

function jsonResponse(data, status = 200) {
  return new Response(JSON.stringify(data), {
    status,
    headers: {
      "Content-Type": "application/json; charset=utf-8",
      "Cache-Control": "no-store",
      "X-Content-Type-Options": "nosniff",
    },
  });
}

function normalizeAsset(asset) {
  if (
    !asset ||
    typeof asset.name !== "string" ||
    typeof asset.browser_download_url !== "string"
  ) {
    return null;
  }
  const sizeBytes =
    typeof asset.size === "number" && Number.isFinite(asset.size) && asset.size > 0
      ? asset.size
      : 0;
  return {
    fileName: asset.name,
    sizeBytes,
    downloadUrl: asset.browser_download_url,
  };
}

function extractReleaseApks(release) {
  if (!release || !Array.isArray(release.assets)) return null;
  const apkAssets = release.assets.filter(
    (asset) =>
      typeof asset?.name === "string" &&
      asset.name.toLowerCase().endsWith(".apk") &&
      typeof asset.browser_download_url === "string"
  );
  if (apkAssets.length === 0) return null;

  const map = {};
  for (const abi of SUPPORTED_ABIS) {
    const matched = apkAssets.find((asset) =>
      asset.name.toLowerCase().includes(abi)
    );
    if (matched) {
      map[abi] = normalizeAsset(matched);
    }
  }

  if (!map[DEFAULT_ABI]) {
    map[DEFAULT_ABI] = normalizeAsset(apkAssets[0]);
  }

  return map;
}

function buildPublicAssets(cachedAssets) {
  const result = {};
  for (const abi of SUPPORTED_ABIS) {
    const cached = cachedAssets && cachedAssets[abi];
    const fallback = FALLBACK_ASSETS[abi];
    const fileName =
      typeof cached?.fileName === "string" && cached.fileName.trim()
        ? cached.fileName.trim()
        : fallback.fileName;
    const sizeBytes =
      typeof cached?.sizeBytes === "number" && cached.sizeBytes > 0
        ? cached.sizeBytes
        : fallback.sizeBytes;
    result[abi] = { fileName, sizeBytes };
  }
  return result;
}

function resolveDownloadTarget(releaseStats, abi) {
  const fromCache = releaseStats?.assets?.[abi];
  if (
    fromCache &&
    typeof fromCache.downloadUrl === "string" &&
    fromCache.downloadUrl.trim() &&
    typeof fromCache.fileName === "string" &&
    fromCache.fileName.trim()
  ) {
    return {
      downloadUrl: fromCache.downloadUrl.trim(),
      fileName: fromCache.fileName.trim(),
    };
  }

  if (
    abi === DEFAULT_ABI &&
    typeof releaseStats?.downloadUrl === "string" &&
    releaseStats.downloadUrl.trim()
  ) {
    return {
      downloadUrl: releaseStats.downloadUrl.trim(),
      fileName: releaseStats?.fileName || FALLBACK_ASSETS[DEFAULT_ABI].fileName,
    };
  }

  return {
    downloadUrl: FALLBACK_ASSETS[abi].downloadUrl,
    fileName: FALLBACK_ASSETS[abi].fileName,
  };
}

async function getReleaseStats(env, forceRefresh = false) {
  let cached = null;
  try {
    cached = await env.STATS_KV.get(CACHE_KEY, "json");
  } catch (err) {
    console.error(JSON.stringify({ event: "kv_read_error", key: CACHE_KEY, message: String(err) }));
  }

  if (!forceRefresh && cached && typeof cached.fetchedAt === "number") {
    if (Date.now() - cached.fetchedAt < CACHE_TTL_MS) {
      return cached;
    }
  }

  try {
    const headers = {
      "User-Agent": "scify-landing-worker",
      Accept: "application/vnd.github+json",
    };
    if (cached?.etag) {
      headers["If-None-Match"] = cached.etag;
    }

    const response = await fetch(GITHUB_RELEASES_API, { headers });

    if (response.status === 304 && cached) {
      const refreshed = { ...cached, fetchedAt: Date.now() };
      try {
        await env.STATS_KV.put(CACHE_KEY, JSON.stringify(refreshed));
      } catch (err) {
        console.error(JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) }));
      }
      return refreshed;
    }

    if (!response.ok) {
      console.warn(
        JSON.stringify({ event: "github_api_non_ok", status: response.status })
      );
      if (cached) {
        const backedOff = {
          ...cached,
          fetchedAt: Date.now() - CACHE_TTL_MS + RATE_LIMIT_BACKOFF_MS,
        };
        try {
          await env.STATS_KV.put(CACHE_KEY, JSON.stringify(backedOff));
        } catch (err) {
          console.error(JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) }));
        }
        return backedOff;
      }
      return null;
    }

    const releases = await response.json();
    if (!Array.isArray(releases)) {
      return cached || null;
    }

    const publishedReleases = releases.filter((r) => r && !r.draft);
    let githubDownloads = 0;

    for (const release of publishedReleases) {
      if (!Array.isArray(release.assets)) continue;
      for (const asset of release.assets) {
        if (typeof asset?.name === "string" && asset.name.toLowerCase().endsWith(".apk")) {
          const count = Number(asset.download_count);
          if (Number.isFinite(count) && count > 0) {
            githubDownloads += count;
          }
        }
      }
    }

    let latestRelease = null;
    let latestAssets = null;
    for (const release of publishedReleases) {
      const extracted = extractReleaseApks(release);
      if (extracted) {
        latestRelease = release;
        latestAssets = extracted;
        break;
      }
    }

    const rawTag =
      typeof latestRelease?.tag_name === "string" ? latestRelease.tag_name.trim() : "";
    const version = rawTag.replace(/^v/i, "") || cached?.version || DEFAULT_VERSION;
    const defaultAsset = latestAssets?.[DEFAULT_ABI] || null;

    const mergedAssets = {};
    for (const abi of SUPPORTED_ABIS) {
      const item = latestAssets?.[abi] || cached?.assets?.[abi] || FALLBACK_ASSETS[abi];
      mergedAssets[abi] = {
        fileName: item.fileName,
        sizeBytes: item.sizeBytes > 0 ? item.sizeBytes : FALLBACK_ASSETS[abi].sizeBytes,
        downloadUrl: item.downloadUrl,
      };
    }

    const fresh = {
      version,
      fileName: defaultAsset?.fileName || cached?.fileName || DEFAULT_FILE_NAME,
      sizeBytes:
        defaultAsset?.sizeBytes > 0
          ? defaultAsset.sizeBytes
          : cached?.sizeBytes || DEFAULT_SIZE_BYTES,
      downloadUrl:
        defaultAsset?.downloadUrl ||
        cached?.downloadUrl ||
        FALLBACK_ASSETS[DEFAULT_ABI].downloadUrl,
      assets: mergedAssets,
      githubDownloads,
      etag: response.headers.get("ETag") || cached?.etag || null,
      fetchedAt: Date.now(),
    };

    try {
      await env.STATS_KV.put(CACHE_KEY, JSON.stringify(fresh));
    } catch (err) {
      console.error(JSON.stringify({ event: "kv_write_error", key: CACHE_KEY, message: String(err) }));
    }

    return fresh;
  } catch (err) {
    console.error(JSON.stringify({ event: "github_fetch_error", message: String(err) }));
    return cached || null;
  }
}

async function incrementLocalDownloads(env) {
  try {
    const raw = await env.STATS_KV.get(CLICKS_KEY);
    const current = Number.parseInt(raw || "0", 10);
    const next = Number.isFinite(current) && current >= 0 ? current + 1 : 1;
    await env.STATS_KV.put(CLICKS_KEY, String(next));
  } catch (err) {
    console.error(JSON.stringify({ event: "kv_increment_error", message: String(err) }));
  }
}

async function handleStats(env) {
  let kvReadFailed = false;
  const [releaseStats, localClicksRaw] = await Promise.all([
    getReleaseStats(env),
    env.STATS_KV.get(CLICKS_KEY).catch((err) => {
      kvReadFailed = true;
      console.error(JSON.stringify({ event: "kv_read_error", key: CLICKS_KEY, message: String(err) }));
      return null;
    }),
  ]);

  if (kvReadFailed && !releaseStats) {
    return jsonResponse({ error: "stats_unavailable" }, 503);
  }

  const parsedLocal = Number.parseInt(localClicksRaw || "0", 10);
  const localClicks = Number.isFinite(parsedLocal) && parsedLocal >= 0 ? parsedLocal : 0;
  const githubDownloads =
    typeof releaseStats?.githubDownloads === "number" && releaseStats.githubDownloads >= 0
      ? releaseStats.githubDownloads
      : 0;
  const downloads = Math.max(githubDownloads, localClicks);
  const publicAssets = buildPublicAssets(releaseStats?.assets);

  return jsonResponse({
    downloads,
    version: releaseStats?.version || DEFAULT_VERSION,
    fileName: releaseStats?.fileName || publicAssets[DEFAULT_ABI].fileName,
    sizeBytes: releaseStats?.sizeBytes || publicAssets[DEFAULT_ABI].sizeBytes,
    assets: publicAssets,
    updatedAt: releaseStats?.fetchedAt || Date.now(),
  });
}

async function handleDownload(request, env, ctx, url) {
  const rawAbi = url.searchParams.get("abi");
  const normalizedAbi = typeof rawAbi === "string" ? rawAbi.trim().toLowerCase() : "";
  const abi = normalizedAbi === "" ? DEFAULT_ABI : normalizedAbi;

  if (!SUPPORTED_ABIS.includes(abi)) {
    return new Response(
      `Unsupported ABI "${normalizedAbi}". Use one of: ${SUPPORTED_ABIS.join(", ")}.`,
      {
        status: 400,
        headers: {
          "Content-Type": "text/plain; charset=utf-8",
          "Cache-Control": "no-store",
        },
      }
    );
  }

  const releaseStats = await getReleaseStats(env);
  const { downloadUrl, fileName } = resolveDownloadTarget(releaseStats, abi);

  let upstream;
  try {
    upstream = await fetch(downloadUrl, {
      method: request.method,
      headers: {
        "User-Agent": "scify-landing-worker",
      },
      redirect: "follow",
    });
  } catch (err) {
    console.error(JSON.stringify({ event: "download_fetch_error", abi, message: String(err) }));
    return new Response("Download temporarily unavailable. Please try again.", {
      status: 502,
      headers: {
        "Content-Type": "text/plain; charset=utf-8",
        "Cache-Control": "no-store",
      },
    });
  }

  if (!upstream.ok) {
    console.warn(
      JSON.stringify({ event: "download_upstream_non_ok", abi, status: upstream.status })
    );
    return new Response("Download temporarily unavailable. Please try again.", {
      status: 502,
      headers: {
        "Content-Type": "text/plain; charset=utf-8",
        "Cache-Control": "no-store",
      },
    });
  }

  const headers = new Headers();
  headers.set("Content-Type", "application/vnd.android.package-archive");
  headers.set("Content-Disposition", `attachment; filename="${fileName}"`);
  headers.set("Cache-Control", "no-store");
  headers.set("X-Content-Type-Options", "nosniff");

  const contentLength = upstream.headers.get("Content-Length");
  if (contentLength) {
    headers.set("Content-Length", contentLength);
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
        return jsonResponse({ error: "method_not_allowed" }, 405);
      }
      return handleStats(env);
    }

    if (url.pathname === "/download") {
      if (request.method !== "GET" && request.method !== "HEAD") {
        return new Response("Method Not Allowed", {
          status: 405,
          headers: { Allow: "GET, HEAD" },
        });
      }
      return handleDownload(request, env, ctx, url);
    }

    return env.ASSETS.fetch(request);
  },
};
