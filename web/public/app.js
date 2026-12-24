(() => {
  const DEFAULT_VERSION = "1.2.0";
  const MIN_REPEAT = 2;
  const MAX_REPEAT = 99;
  const DEFAULT_REPEAT = 3;

  const countEl = document.getElementById("download-count");
  const retryBtn = document.getElementById("retry-stats-btn");
  const metaEl = document.getElementById("release-meta");
  const footerVersionEl = document.getElementById("footer-version");
  const downloadBtn = document.getElementById("download-btn");
  const navCta = document.querySelector(".nav-cta");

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

    const version =
      typeof data.version === "string" && data.version.trim()
        ? data.version.trim()
        : DEFAULT_VERSION;
    const arm64Asset = data.assets && data.assets["arm64-v8a"];
    const sizeText =
      formatMegabytes(arm64Asset?.sizeBytes) ||
      formatMegabytes(data.sizeBytes) ||
      "102.3 MB";
    const fileName =
      (typeof arm64Asset?.fileName === "string" && arm64Asset.fileName.trim()) ||
      (typeof data.fileName === "string" && data.fileName.trim()) ||
      `scify-v${version}-arm64-v8a.apk`;

    if (metaEl) {
      metaEl.textContent = `Version ${version} \u00B7 ${sizeText} \u00B7 Android 8.0+`;
    }
    if (footerVersionEl) {
      footerVersionEl.textContent = `Scify \u00B7 Version ${version}`;
    }
    if (downloadBtn) {
      downloadBtn.setAttribute("download", fileName);
    }
    if (navCta) {
      navCta.setAttribute("download", fileName);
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

  function scheduleStatsRefresh() {
    window.setTimeout(() => {
      fetchStats();
    }, 2500);
  }

  if (retryBtn) {
    retryBtn.addEventListener("click", fetchStats);
  }

  [downloadBtn, navCta].forEach((link) => {
    if (link) {
      link.addEventListener("click", scheduleStatsRefresh);
    }
  });

  // Interactive phone preview (Hero)
  const previewTabs = Array.from(document.querySelectorAll("[data-preview-target]"));
  const topTabs = Array.from(document.querySelectorAll(".preview-tab:not(.feature-preview-tab)"));
  const homePanel = document.getElementById("preview-panel-home");
  const playerPanel = document.getElementById("preview-panel-player");
  const captionEl = document.getElementById("preview-caption");

  function setActivePreview(target) {
    const isHome = target === "home";
    if (homePanel) homePanel.hidden = !isHome;
    if (playerPanel) playerPanel.hidden = isHome;

    previewTabs.forEach((btn) => {
      const matches = btn.getAttribute("data-preview-target") === target;
      btn.classList.toggle("is-active", matches);
      if (btn.getAttribute("role") === "tab") {
        btn.setAttribute("aria-selected", String(matches));
        btn.setAttribute("tabindex", matches ? "0" : "-1");
      } else {
        btn.setAttribute("aria-pressed", String(matches));
      }
    });

    if (captionEl) {
      captionEl.textContent = isHome
        ? "Interactive preview: Home mode monitors Spotify locally."
        : "Interactive preview: try Auto-Mute, Shuffle, and Repeat (2 to 99).";
    }
  }

  previewTabs.forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.getAttribute("data-preview-target");
      if (target) setActivePreview(target);
    });
  });

  topTabs.forEach((tab, index) => {
    tab.addEventListener("keydown", (event) => {
      if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
      event.preventDefault();
      const nextIndex =
        event.key === "ArrowRight"
          ? (index + 1) % topTabs.length
          : (index - 1 + topTabs.length) % topTabs.length;
      const nextTab = topTabs[nextIndex];
      const target = nextTab.getAttribute("data-preview-target");
      if (target) {
        setActivePreview(target);
        nextTab.focus();
      }
    });
  });

  // Home preview state
  const homeHero = document.getElementById("demo-home-hero");
  const homeBadge = document.getElementById("demo-home-badge");
  const homeBadgeText = document.getElementById("demo-home-badge-text");
  const homeStateTitle = document.getElementById("demo-home-state-title");
  const homeStateDesc = document.getElementById("demo-home-state-desc");
  const homeToggle = document.getElementById("demo-home-toggle");
  const homeMuteNote = document.getElementById("demo-home-mute-note");
  const signalBadge = document.getElementById("demo-signal-badge");

  let homeActive = true;
  if (homeToggle) {
    homeToggle.addEventListener("click", () => {
      homeActive = !homeActive;
      if (homeHero) homeHero.classList.toggle("is-paused", !homeActive);
      if (homeBadge) {
        homeBadge.classList.toggle("is-green", homeActive);
        homeBadge.classList.toggle("is-amber", !homeActive);
      }
      if (homeBadgeText) homeBadgeText.textContent = homeActive ? "Active" : "Paused";
      if (homeStateTitle) homeStateTitle.textContent = homeActive ? "Active" : "Paused";
      if (homeStateDesc) {
        homeStateDesc.textContent = homeActive
          ? "Scify is monitoring Spotify Playback Signals and muting detected Ad Segments automatically."
          : "Protection is Paused. Automatic muting is temporarily suspended until you tap Resume.";
      }
      homeToggle.textContent = homeActive ? "Pause" : "Resume";
      if (homeMuteNote) {
        homeMuteNote.textContent = homeActive
          ? "Managed Mute is active for the current Ad Segment."
          : "Resume protection to keep muting upcoming Ad Segments.";
      }
      if (signalBadge) {
        signalBadge.textContent = homeActive ? "Ad Playing" : "Paused";
      }
    });
  }

  // Player preview state
  const autoMuteBtn = document.getElementById("demo-automute-btn");
  const playBtn = document.getElementById("demo-play-btn");
  const playbackLabel = document.getElementById("demo-playback-label");
  const shuffleBtn = document.getElementById("demo-shuffle-btn");
  const repeatPill = document.getElementById("demo-repeat-pill");
  const repeatToggle = document.getElementById("demo-repeat-toggle");
  const repeatProgress = document.getElementById("demo-repeat-progress");
  const repeatDec = document.getElementById("demo-repeat-dec");
  const repeatInc = document.getElementById("demo-repeat-inc");
  const repeatReset = document.getElementById("demo-repeat-reset");

  let autoMuteOn = false;
  let playing = false;
  let shuffleOn = true;
  let repeatOn = true;
  let repeatTarget = DEFAULT_REPEAT;

  function renderRepeat() {
    if (repeatPill) repeatPill.classList.toggle("is-active", repeatOn);
    if (repeatToggle) {
      repeatToggle.textContent = repeatOn ? "Repeat: ON" : "Repeat: OFF";
      repeatToggle.setAttribute("aria-pressed", String(repeatOn));
    }
    if (repeatProgress) {
      repeatProgress.textContent = repeatOn ? `1/${repeatTarget}` : String(repeatTarget);
    }
    if (repeatDec) repeatDec.disabled = repeatTarget <= MIN_REPEAT;
    if (repeatInc) repeatInc.disabled = repeatTarget >= MAX_REPEAT;
    if (repeatReset) {
      repeatReset.disabled = repeatTarget === DEFAULT_REPEAT && !repeatOn;
    }
  }

  if (autoMuteBtn) {
    autoMuteBtn.addEventListener("click", () => {
      autoMuteOn = !autoMuteOn;
      autoMuteBtn.classList.toggle("is-on", autoMuteOn);
      autoMuteBtn.setAttribute("aria-pressed", String(autoMuteOn));
      autoMuteBtn.textContent = autoMuteOn ? "Auto-Mute ON" : "Auto-Mute OFF";
    });
  }

  if (playBtn) {
    playBtn.addEventListener("click", () => {
      playing = !playing;
      playBtn.setAttribute("aria-pressed", String(playing));
      playBtn.textContent = playing ? "Pause preview" : "Play preview";
      if (playbackLabel) {
        playbackLabel.textContent = playing ? "Playing in preview" : "Paused in preview";
      }
    });
  }

  if (shuffleBtn) {
    shuffleBtn.addEventListener("click", () => {
      shuffleOn = !shuffleOn;
      shuffleBtn.classList.toggle("is-filled", shuffleOn);
      shuffleBtn.classList.toggle("is-outline", !shuffleOn);
      shuffleBtn.setAttribute("aria-pressed", String(shuffleOn));
      shuffleBtn.textContent = shuffleOn ? "Shuffle: ON" : "Shuffle: OFF";
    });
  }

  if (repeatToggle) {
    repeatToggle.addEventListener("click", () => {
      repeatOn = !repeatOn;
      renderRepeat();
    });
  }

  if (repeatDec) {
    repeatDec.addEventListener("click", () => {
      if (repeatTarget > MIN_REPEAT) {
        repeatTarget -= 1;
        renderRepeat();
      }
    });
  }

  if (repeatInc) {
    repeatInc.addEventListener("click", () => {
      if (repeatTarget < MAX_REPEAT) {
        repeatTarget += 1;
        renderRepeat();
      }
    });
  }

  if (repeatReset) {
    repeatReset.addEventListener("click", () => {
      repeatTarget = DEFAULT_REPEAT;
      repeatOn = false;
      renderRepeat();
    });
  }

  setActivePreview("player");
  renderRepeat();

  // Interactive phone preview (Features: Activity & Settings)
  const featurePreviewTabs = Array.from(document.querySelectorAll("[data-feature-preview-target]"));
  const featureTopTabs = Array.from(document.querySelectorAll(".feature-preview-tab"));
  const activityPanel = document.getElementById("feature-panel-activity");
  const settingsPanel = document.getElementById("feature-panel-settings");
  const featureCaptionEl = document.getElementById("feature-preview-caption");

  function setActiveFeaturePreview(target) {
    const isActivity = target === "activity";
    if (activityPanel) activityPanel.hidden = !isActivity;
    if (settingsPanel) settingsPanel.hidden = isActivity;

    featurePreviewTabs.forEach((btn) => {
      const matches = btn.getAttribute("data-feature-preview-target") === target;
      btn.classList.toggle("is-active", matches);
      if (btn.getAttribute("role") === "tab") {
        btn.setAttribute("aria-selected", String(matches));
        btn.setAttribute("tabindex", matches ? "0" : "-1");
      } else {
        btn.setAttribute("aria-pressed", String(matches));
      }
    });

    if (featureCaptionEl) {
      featureCaptionEl.textContent = isActivity
        ? "Sample preview of Activity history and 7-day mute counts."
        : "Interactive preview of Bluetooth mode and unmute delay.";
    }
  }

  featurePreviewTabs.forEach((btn) => {
    btn.addEventListener("click", () => {
      const target = btn.getAttribute("data-feature-preview-target");
      if (target) setActiveFeaturePreview(target);
    });
  });

  featureTopTabs.forEach((tab, index) => {
    tab.addEventListener("keydown", (event) => {
      if (event.key !== "ArrowLeft" && event.key !== "ArrowRight") return;
      event.preventDefault();
      const nextIndex =
        event.key === "ArrowRight"
          ? (index + 1) % featureTopTabs.length
          : (index - 1 + featureTopTabs.length) % featureTopTabs.length;
      const nextTab = featureTopTabs[nextIndex];
      const target = nextTab.getAttribute("data-feature-preview-target");
      if (target) {
        setActiveFeaturePreview(target);
        nextTab.focus();
      }
    });
  });

  const btToggleBtn = document.getElementById("demo-bt-toggle");
  let btModeOn = true;
  if (btToggleBtn) {
    btToggleBtn.addEventListener("click", () => {
      btModeOn = !btModeOn;
      btToggleBtn.classList.toggle("is-on", btModeOn);
      btToggleBtn.setAttribute("aria-pressed", String(btModeOn));
      btToggleBtn.textContent = btModeOn ? "ON" : "OFF";
    });
  }

  const delayButtons = Array.from(document.querySelectorAll("[data-delay-value]"));
  const delayValueEl = document.getElementById("demo-delay-value");
  delayButtons.forEach((btn) => {
    btn.addEventListener("click", () => {
      const val = btn.getAttribute("data-delay-value");
      if (!val) return;
      if (delayValueEl) delayValueEl.textContent = val;
      delayButtons.forEach((other) => {
        const active = other === btn;
        other.classList.toggle("is-active", active);
        other.setAttribute("aria-pressed", String(active));
      });
    });
  });

  setActiveFeaturePreview("activity");

  document.addEventListener("DOMContentLoaded", fetchStats);
})();
