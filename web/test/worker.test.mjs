import assert from "node:assert/strict";
import fs from "node:fs";
import path from "node:path";
import { afterEach, test } from "node:test";
import worker, {
  extractReleaseApks,
  fetchWithValidatedRedirects,
  isAllowedGithubDownloadUrl,
  isAllowedRedirectHopUrl,
  resetWorkerStateForTest,
  resolveDownloadTarget,
  sanitizeApkFileName,
} from "../src/worker.js";

const originalFetch = globalThis.fetch;

afterEach(() => {
  globalThis.fetch = originalFetch;
  resetWorkerStateForTest();
});

function createMockEnv(initialKv = {}) {
  const store = new Map(Object.entries(initialKv));
  return {
    store,
    STATS_KV: {
      async get(key, type) {
        if (!store.has(key)) return null;
        const val = store.get(key);
        if (type === "json") {
          return typeof val === "string" ? JSON.parse(val) : val;
        }
        return typeof val === "string" ? val : JSON.stringify(val);
      },
      async put(key, value) {
        store.set(key, value);
      },
    },
    ASSETS: {
      async fetch() {
        return new Response("<html>ok</html>", {
          status: 200,
          headers: { "Content-Type": "text/html; charset=utf-8" },
        });
      },
    },
  };
}

function createMockCtx() {
  const pending = [];
  return {
    pending,
    waitUntil(promise) {
      pending.push(promise);
    },
  };
}

function makeCompleteRelease(version = "1.3.0", overrides = {}) {
  return {
    tag_name: `v${version}`,
    draft: false,
    prerelease: false,
    assets: [
      {
        name: `scify-v${version}-arm64-v8a.apk`,
        size: 107_000_000,
        download_count: 10,
        browser_download_url: `https://github.com/ardiw1123/scify/releases/download/v${version}/scify-v${version}-arm64-v8a.apk`,
      },
      {
        name: `scify-v${version}-armeabi-v7a.apk`,
        size: 104_000_000,
        download_count: 5,
        browser_download_url: `https://github.com/ardiw1123/scify/releases/download/v${version}/scify-v${version}-armeabi-v7a.apk`,
      },
      {
        name: `scify-v${version}-x86_64.apk`,
        size: 112_000_000,
        download_count: 2,
        browser_download_url: `https://github.com/ardiw1123/scify/releases/download/v${version}/scify-v${version}-x86_64.apk`,
      },
    ],
    ...overrides,
  };
}

test("isAllowedGithubDownloadUrl enforces HTTPS, host, repo path, no creds, and ABI match", () => {
  assert.equal(
    isAllowedGithubDownloadUrl(
      "https://github.com/ardiw1123/scify/releases/download/v1.2.0/scify-v1.2.0-arm64-v8a.apk",
      "arm64-v8a"
    ),
    true
  );
  assert.equal(
    isAllowedGithubDownloadUrl(
      "https://github.com/ardiw1123/scify/releases/latest/download/scify-v1.2.0-x86_64.apk",
      "x86_64"
    ),
    true
  );
  assert.equal(
    isAllowedGithubDownloadUrl(
      "http://github.com/ardiw1123/scify/releases/download/v1.2.0/scify-v1.2.0-arm64-v8a.apk",
      "arm64-v8a"
    ),
    false
  );
  assert.equal(
    isAllowedGithubDownloadUrl(
      "https://evil.example/ardiw1123/scify/releases/download/v1.2.0/scify-v1.2.0-arm64-v8a.apk",
      "arm64-v8a"
    ),
    false
  );
  assert.equal(
    isAllowedGithubDownloadUrl(
      "https://user:pass@github.com/ardiw1123/scify/releases/download/v1.2.0/scify-v1.2.0-arm64-v8a.apk",
      "arm64-v8a"
    ),
    false
  );
  assert.equal(
    isAllowedGithubDownloadUrl(
      "https://github.com/ardiw1123/scify/releases/download/v1.2.0/../../other/scify-v1.2.0-arm64-v8a.apk",
      "arm64-v8a"
    ),
    false
  );
  assert.equal(
    isAllowedGithubDownloadUrl(
      "https://github.com/ardiw1123/scify/releases/download/v1.2.0/scify-v1.2.0-armeabi-v7a.apk",
      "arm64-v8a"
    ),
    false
  );
});

test("isAllowedRedirectHopUrl permits only allowlisted HTTPS GitHub release hosts", () => {
  assert.equal(
    isAllowedRedirectHopUrl("https://objects.githubusercontent.com/github-production-release-asset/123"),
    true
  );
  assert.equal(
    isAllowedRedirectHopUrl("https://release-assets.githubusercontent.com/foo.apk"),
    true
  );
  assert.equal(
    isAllowedRedirectHopUrl("https://evil.example/scify.apk"),
    false
  );
  assert.equal(
    isAllowedRedirectHopUrl("http://objects.githubusercontent.com/foo.apk"),
    false
  );
  assert.equal(
    isAllowedRedirectHopUrl("https://objects.githubusercontent.com:8443/foo.apk"),
    false
  );
});

test("sanitizeApkFileName rejects header injection and non-canonical filenames", () => {
  assert.equal(
    sanitizeApkFileName("scify-v1.3.0-arm64-v8a.apk", "arm64-v8a"),
    "scify-v1.3.0-arm64-v8a.apk"
  );
  assert.equal(
    sanitizeApkFileName('evil.apk"\r\nX-Injected: 1', "arm64-v8a"),
    "scify-v1.2.1-arm64-v8a.apk"
  );
  assert.equal(
    sanitizeApkFileName("scify-v1.3.0-x86_64.apk", "arm64-v8a"),
    "scify-v1.2.1-arm64-v8a.apk"
  );
});

test("extractReleaseApks rejects prereleases, drafts, incomplete ABI sets, and invalid tags", () => {
  assert.equal(extractReleaseApks(makeCompleteRelease("1.3.0", { prerelease: true })), null);
  assert.equal(extractReleaseApks(makeCompleteRelease("1.3.0", { draft: true })), null);
  assert.equal(extractReleaseApks(makeCompleteRelease("1.3.0-beta.1")), null);

  const partial = makeCompleteRelease("1.3.0");
  partial.assets.pop();
  assert.equal(extractReleaseApks(partial), null);

  const valid = extractReleaseApks(makeCompleteRelease("1.3.0"));
  assert.equal(valid.version, "1.3.0");
  assert.equal(Object.keys(valid.assets).length, 3);
});

test("resolveDownloadTarget falls back safely when cached KV data is tampered or incomplete", () => {
  const tampered = {
    version: "9.9.9",
    assets: {
      "arm64-v8a": {
        fileName: "scify-v9.9.9-arm64-v8a.apk",
        downloadUrl: "https://evil.example/malware.apk",
      },
    },
  };
  const resolved = resolveDownloadTarget(tampered, "arm64-v8a");
  assert.equal(
    resolved.downloadUrl,
    "https://github.com/ardiw1123/scify/releases/latest/download/scify-v1.2.1-arm64-v8a.apk"
  );
  assert.equal(resolved.fileName, "scify-v1.2.1-arm64-v8a.apk");
});

test("fetchWithValidatedRedirects blocks disallowed redirect targets", async () => {
  globalThis.fetch = async () =>
    new Response(null, {
      status: 302,
      headers: { Location: "https://attacker.example/evil.apk" },
    });

  await assert.rejects(
    () =>
      fetchWithValidatedRedirects(
        "https://github.com/ardiw1123/scify/releases/latest/download/scify-v1.2.0-arm64-v8a.apk",
        "GET"
      ),
    /disallowed_redirect_host/
  );
});

test("/api/stats omits github.com and ardiw1123, ignores prereleases, and adds security headers", async () => {
  const env = createMockEnv({ local_download_clicks: "10" });
  globalThis.fetch = async () =>
    new Response(
      JSON.stringify([
        makeCompleteRelease("9.9.9", { prerelease: true }),
        makeCompleteRelease("1.3.0"),
      ]),
      {
        status: 200,
        headers: { "Content-Type": "application/json" },
      }
    );

  const res = await worker.fetch(
    new Request("https://scify-download.my.id/api/stats"),
    env,
    createMockCtx()
  );
  assert.equal(res.status, 200);
  assert.equal(res.headers.get("X-Content-Type-Options"), "nosniff");
  assert.equal(res.headers.get("X-Frame-Options"), "DENY");
  assert.match(res.headers.get("Cache-Control") || "", /max-age=60/);

  const body = await res.text();
  assert.equal(body.includes("github.com"), false);
  assert.equal(body.includes("ardiw1123"), false);
  const parsed = JSON.parse(body);
  assert.equal(parsed.version, "1.3.0");
  assert.equal(parsed.downloads, 17);
});

test("/download returns 400 for invalid ABI, 405 for POST, 502 for HTML upstream, and increments only on 200 GET", async () => {
  const env = createMockEnv({ local_download_clicks: "5" });
  const ctx = createMockCtx();

  const badAbi = await worker.fetch(
    new Request("https://scify-download.my.id/download?abi=mips"),
    env,
    ctx
  );
  assert.equal(badAbi.status, 400);

  const badMethod = await worker.fetch(
    new Request("https://scify-download.my.id/download", { method: "POST" }),
    env,
    ctx
  );
  assert.equal(badMethod.status, 405);

  globalThis.fetch = async (url) => {
    if (String(url).includes("api.github.com")) {
      return new Response(JSON.stringify([makeCompleteRelease("1.2.0")]), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }
    return new Response("<html>error</html>", {
      status: 200,
      headers: { "Content-Type": "text/html; charset=utf-8" },
    });
  };
  const htmlUpstream = await worker.fetch(
    new Request("https://scify-download.my.id/download"),
    env,
    ctx
  );
  assert.equal(htmlUpstream.status, 502);
  await Promise.all(ctx.pending);
  assert.equal(env.store.get("local_download_clicks"), "5");

  globalThis.fetch = async (url) => {
    if (String(url).includes("api.github.com")) {
      return new Response(JSON.stringify([makeCompleteRelease("1.2.0")]), {
        status: 200,
        headers: { "Content-Type": "application/json" },
      });
    }
    return new Response("APKBYTES", {
      status: 200,
      headers: {
        "Content-Type": "application/vnd.android.package-archive",
        "Content-Length": "8",
      },
    });
  };
  const ok = await worker.fetch(
    new Request("https://scify-download.my.id/download?abi=arm64-v8a"),
    env,
    ctx
  );
  assert.equal(ok.status, 200);
  assert.equal(
    ok.headers.get("Content-Disposition"),
    'attachment; filename="scify-v1.2.0-arm64-v8a.apk"'
  );
  await Promise.all(ctx.pending);
  assert.equal(env.store.get("local_download_clicks"), "6");
});

test("web/public assets contain zero github.com, ardiw1123, fontshare, or inline style attributes", () => {
  const publicDir = path.resolve(import.meta.dirname, "../public");
  for (const file of ["index.html", "app.js", "styles.css"]) {
    const content = fs.readFileSync(path.join(publicDir, file), "utf8");
    assert.equal(content.toLowerCase().includes("github.com"), false, `${file} leaked github.com`);
    assert.equal(content.toLowerCase().includes("ardiw1123"), false, `${file} leaked ardiw1123`);
    assert.equal(content.toLowerCase().includes("api.fontshare.com"), false, `${file} still references fontshare`);
    if (file === "index.html") {
      assert.equal(/\sstyle\s*=/.test(content), false, "index.html still has inline style=");
    }
  }
});
