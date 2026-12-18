(() => {
  const countEl = document.getElementById("download-count");
  const retryBtn = document.getElementById("retry-stats-btn");
  const metaEl = document.getElementById("release-meta");
  const footerVersionEl = document.getElementById("footer-version");
  const downloadBtn = document.getElementById("download-btn");

  const numberFormat = new Intl.NumberFormat("en-US");

  function formatMegabytes(bytes) {
    if (typeof bytes !== "number" || !Number.isFinite(bytes) || bytes <= 0) {
      return null;
    }
    return `${(bytes / (1024 * 1024)).toFixed(1)} MB`;
  }

  function setLoadingState() {
    if (!countEl) return;
    countEl.textContent = "Loading download count...";
    countEl.className = "stats-value is-loading";
    if (retryBtn) retryBtn.hidden = true;
  }

  function setErrorState() {
    if (!countEl) return;
    countEl.textContent = "Download count unavailable";
    countEl.className = "stats-value is-error";
    if (retryBtn) retryBtn.hidden = false;
  }

  function setSuccessState(data) {
    if (!countEl) return;
    const rawCount = Number(data.downloads);
    const downloads = Number.isFinite(rawCount) && rawCount >= 0 ? Math.floor(rawCount) : 0;

    if (downloads === 0) {
      countEl.textContent = "0 downloads yet";
      countEl.className = "stats-value";
    } else if (downloads === 1) {
      countEl.textContent = "1 download";
      countEl.className = "stats-value is-populated";
    } else {
      countEl.textContent = `${numberFormat.format(downloads)} downloads`;
      countEl.className = "stats-value is-populated";
    }

    if (retryBtn) retryBtn.hidden = true;

    const version = typeof data.version === "string" && data.version.trim() ? data.version.trim() : "1.0.2";
    const sizeText = formatMegabytes(data.sizeBytes) || "10.5 MB";

    if (metaEl) {
      metaEl.textContent = `Version ${version} \u00B7 ${sizeText} \u00B7 Android 8.0+`;
    }
    if (footerVersionEl) {
      footerVersionEl.textContent = `Scify \u00B7 Version ${version}`;
    }
    if (downloadBtn && typeof data.fileName === "string" && data.fileName.trim()) {
      downloadBtn.setAttribute("download", data.fileName.trim());
    }
  }

  async function fetchStats() {
    setLoadingState();
    try {
      const response = await fetch("/api/stats", {
        method: "GET",
        headers: { Accept: "application/json" },
        cache: "no-store",
      });
      if (!response.ok) {
        throw new Error(`HTTP ${response.status}`);
      }
      const data = await response.json();
      setSuccessState(data);
    } catch {
      setErrorState();
    }
  }

  if (retryBtn) {
    retryBtn.addEventListener("click", () => {
      fetchStats();
    });
  }

  if (downloadBtn) {
    downloadBtn.addEventListener("click", () => {
      window.setTimeout(() => {
        fetchStats();
      }, 2500);
    });
  }

  document.addEventListener("DOMContentLoaded", () => {
    fetchStats();
  });
})();
