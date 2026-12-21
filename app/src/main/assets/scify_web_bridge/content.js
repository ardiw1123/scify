(() => {
  const POLL_INTERVAL_MS = 400;
  const MUTATION_DEBOUNCE_MS = 50;
  const REPEAT_STEP_DELAY_MS = 85;
  const BUILT_IN_AD_TITLES = new Set([
    "advertisement",
    "spotify",
    "iklan",
    "spotify free",
    "sponsored",
  ]);

  let bridgePort = null;
  let mutationTimer = null;
  let repeatStepTimer = null;

  function connectBridgePort() {
    if (bridgePort) {
      return bridgePort;
    }
    try {
      const port = browser.runtime.connect({ name: "scify-content" });
      port.onMessage.addListener((rawCommand) => {
        handleCommand(rawCommand);
      });
      port.onDisconnect.addListener(() => {
        if (bridgePort === port) {
          bridgePort = null;
        }
      });
      bridgePort = port;
    } catch (_err) {
      bridgePort = null;
    }
    return bridgePort;
  }

  function queryFirst(selectors) {
    for (const selector of selectors) {
      const el = document.querySelector(selector);
      if (el) {
        return el;
      }
    }
    return null;
  }

  function isElementEnabled(el) {
    if (!el) {
      return false;
    }
    if (el.disabled === true) {
      return false;
    }
    return el.getAttribute("aria-disabled") !== "true";
  }

  function parseTimeToMs(rawText) {
    if (!rawText) {
      return 0;
    }
    const cleaned = String(rawText).trim();
    if (!cleaned) {
      return 0;
    }
    const parts = cleaned.split(":").map((part) => Number(part.trim()));
    if (parts.some((n) => !Number.isFinite(n) || n < 0)) {
      return 0;
    }
    if (parts.length === 2) {
      return Math.round((parts[0] * 60 + parts[1]) * 1000);
    }
    if (parts.length === 3) {
      return Math.round((parts[0] * 3600 + parts[1] * 60 + parts[2]) * 1000);
    }
    return 0;
  }

  function getShuffleButton() {
    return queryFirst([
      '[data-testid="control-button-shuffle"]',
      'button[aria-label*="Shuffle" i]',
      'button[aria-label*="Acak" i]',
    ]);
  }

  function getRepeatButton() {
    return queryFirst([
      '[data-testid="control-button-repeat"]',
      'button[aria-label*="Repeat" i]',
      'button[aria-label*="Ulangi" i]',
    ]);
  }

  function getPlayPauseButton() {
    return queryFirst([
      '[data-testid="control-button-playpause"]',
    ]);
  }

  function getSkipForwardButton() {
    return queryFirst([
      '[data-testid="control-button-skip-forward"]',
    ]);
  }

  function getSkipBackButton() {
    return queryFirst([
      '[data-testid="control-button-skip-back"]',
    ]);
  }

  function readShuffleEnabled(shuffleBtn) {
    if (!shuffleBtn) {
      return false;
    }
    const ariaChecked = shuffleBtn.getAttribute("aria-checked");
    if (ariaChecked === "true" || ariaChecked === "false") {
      return ariaChecked === "true";
    }
    const ariaPressed = shuffleBtn.getAttribute("aria-pressed");
    if (ariaPressed === "true" || ariaPressed === "false") {
      return ariaPressed === "true";
    }
    return shuffleBtn.dataset && shuffleBtn.dataset.active === "true";
  }

  function readRepeatMode(repeatBtn) {
    if (!repeatBtn) {
      return "off";
    }
    const explicitMode = repeatBtn.getAttribute("data-repeat-mode");
    if (explicitMode) {
      const normalized = explicitMode.trim().toLowerCase();
      if (normalized === "track" || normalized === "context" || normalized === "off") {
        return normalized;
      }
    }
    const ariaChecked = repeatBtn.getAttribute("aria-checked");
    if (ariaChecked === "mixed") {
      return "track";
    }
    if (ariaChecked === "true") {
      return "context";
    }
    return "off";
  }

  function readIsPlaying(playPauseBtn) {
    if (playPauseBtn) {
      const ariaLabel = (playPauseBtn.getAttribute("aria-label") || "").trim().toLowerCase();
      const mentionsPause = /\bpause\b|\bjeda\b/.test(ariaLabel);
      const mentionsPlay = /\bplay\b|\bputar\b/.test(ariaLabel);
      if (mentionsPause && !mentionsPlay) {
        return true;
      }
      if (mentionsPlay && !mentionsPause) {
        return false;
      }
      const ariaPressed = playPauseBtn.getAttribute("aria-pressed");
      if (ariaPressed === "true" || ariaPressed === "false") {
        return ariaPressed === "true";
      }
    }

    if (navigator.mediaSession && navigator.mediaSession.playbackState) {
      if (navigator.mediaSession.playbackState === "playing") {
        return true;
      }
      if (navigator.mediaSession.playbackState === "paused") {
        return false;
      }
    }

    const mediaElements = document.querySelectorAll("audio, video");
    for (const media of mediaElements) {
      if (!media.paused && !media.ended && media.readyState > 0) {
        return true;
      }
    }
    return false;
  }

  function readMetadata() {
    const titleEl = queryFirst([
      '[data-testid="context-item-info-title"]',
      '[data-testid="now-playing-widget"] a[data-testid="context-item-link"]',
    ]);
    const artistEl = queryFirst([
      '[data-testid="context-item-info-subtitles"]',
      '[data-testid="context-item-info-artist"]',
    ]);

    const mediaMeta = navigator.mediaSession ? navigator.mediaSession.metadata : null;
    const domTitle = titleEl ? (titleEl.textContent || "").trim() : "";
    const domArtist = artistEl ? (artistEl.textContent || "").trim() : "";

    const title = domTitle || (mediaMeta && mediaMeta.title ? String(mediaMeta.title).trim() : "");
    const artist = domTitle
      ? domArtist
      : (domArtist || (mediaMeta && mediaMeta.artist ? String(mediaMeta.artist).trim() : ""));
    const album = mediaMeta && mediaMeta.album ? String(mediaMeta.album).trim() : "";

    return { title, artist, album };
  }

  function readTimingMs() {
    const positionEl = document.querySelector('[data-testid="playback-position"]');
    const durationEl = document.querySelector('[data-testid="playback-duration"]');

    let positionMs = positionEl ? parseTimeToMs(positionEl.textContent) : 0;
    let durationMs = durationEl ? parseTimeToMs(durationEl.textContent) : 0;

    if (durationMs === 0) {
      const progressEl = document.querySelector('[data-testid="playback-progressbar"] [role="slider"], [data-testid="playback-progressbar"] input[type="range"]');
      if (progressEl) {
        const maxVal = Number(progressEl.getAttribute("aria-valuemax") || progressEl.max || 0);
        const nowVal = Number(progressEl.getAttribute("aria-valuenow") || progressEl.value || 0);
        const isMillis = maxVal > 10000;
        const unitMultiplier = isMillis ? 1 : 1000;
        if (Number.isFinite(maxVal) && maxVal > 0) {
          durationMs = Math.round(maxVal * unitMultiplier);
        }
        if (positionMs === 0 && Number.isFinite(nowVal) && nowVal > 0) {
          positionMs = Math.round(nowVal * unitMultiplier);
        }
      }
    }

    return {
      positionMs: Math.max(0, positionMs),
      durationMs: Math.max(0, durationMs),
    };
  }

  function isVisibleAdSlot(el) {
    if (!el) {
      return false;
    }
    const style = window.getComputedStyle ? window.getComputedStyle(el) : el.style;
    if (style && (style.display === "none" || style.visibility === "hidden")) {
      return false;
    }
    if (el.style && (el.style.display === "none" || el.style.visibility === "hidden")) {
      return false;
    }
    const rect = typeof el.getBoundingClientRect === "function" ? el.getBoundingClientRect() : null;
    const hasLayout = el.offsetParent !== null || (rect !== null && rect.width > 0 && rect.height > 0);
    if (!hasLayout) {
      return false;
    }
    const hasText = Boolean((el.textContent || "").trim());
    const hasChildContent = Boolean(el.querySelector && el.querySelector("img, video, iframe, svg, a, button"));
    return hasText || hasChildContent;
  }

  function detectAd(title, artist) {
    const adSlots = document.querySelectorAll('[data-testid="ad-slot"]');
    for (const adSlot of adSlots) {
      if (isVisibleAdSlot(adSlot)) {
        return true;
      }
    }
    if (document.querySelector('[data-scify-ad="true"]') !== null) {
      return true;
    }
    const normalizedTitle = title.trim().toLowerCase();
    const normalizedArtist = artist.trim().toLowerCase();
    if (
      normalizedTitle &&
      BUILT_IN_AD_TITLES.has(normalizedTitle) &&
      (normalizedArtist === "" || normalizedArtist === "spotify")
    ) {
      return true;
    }
    return false;
  }

  function detectLoggedIn(controlsAvailable) {
    const markerEl = document.querySelector("[data-scify-logged-in]");
    if (markerEl) {
      return markerEl.getAttribute("data-scify-logged-in") === "true";
    }
    if (document.querySelector('[data-testid="login-button"]') !== null) {
      return false;
    }
    if (controlsAvailable) {
      return true;
    }
    return Boolean(
      queryFirst([
        '[data-testid="user-widget-link"]',
        '[data-testid="user-widget-avatar"]',
        '[data-testid="now-playing-bar"]',
      ]),
    );
  }

  function collectSnapshot() {
    const shuffleBtn = getShuffleButton();
    const repeatBtn = getRepeatButton();
    const playPauseBtn = getPlayPauseButton();

    const { title, artist, album } = readMetadata();
    const { positionMs, durationMs } = readTimingMs();
    const controlsAvailable = Boolean(playPauseBtn);
    const repeatControlAvailable = isElementEnabled(repeatBtn);
    const isPlaying = readIsPlaying(playPauseBtn);
    const isAd = detectAd(title, artist);
    const isLoggedIn = detectLoggedIn(controlsAvailable);

    return {
      type: "snapshot",
      title,
      artist,
      album,
      durationMs,
      positionMs,
      isPlaying,
      isAd,
      shuffleEnabled: readShuffleEnabled(shuffleBtn),
      repeatMode: readRepeatMode(repeatBtn),
      controlsAvailable,
      repeatControlAvailable,
      isLoggedIn,
    };
  }

  function emitSnapshot() {
    const port = connectBridgePort();
    if (!port) {
      return;
    }
    try {
      port.postMessage(collectSnapshot());
    } catch (_err) {
      bridgePort = null;
    }
  }

  function scheduleDebouncedEmit() {
    if (mutationTimer !== null) {
      return;
    }
    mutationTimer = window.setTimeout(() => {
      mutationTimer = null;
      emitSnapshot();
    }, MUTATION_DEBOUNCE_MS);
  }

  function applyShuffle(enabled) {
    const shuffleBtn = getShuffleButton();
    if (!isElementEnabled(shuffleBtn)) {
      return;
    }
    const current = readShuffleEnabled(shuffleBtn);
    if (current !== Boolean(enabled)) {
      shuffleBtn.click();
      scheduleDebouncedEmit();
    }
  }

  function clearPendingRepeatSteps() {
    if (repeatStepTimer !== null) {
      window.clearTimeout(repeatStepTimer);
      repeatStepTimer = null;
    }
  }

  function applyRepeatMode(targetMode, remainingAttempts = 3) {
    clearPendingRepeatSteps();
    const normalizedTarget = String(targetMode || "off").trim().toLowerCase();
    if (normalizedTarget !== "off" && normalizedTarget !== "context" && normalizedTarget !== "track") {
      return;
    }
    const repeatBtn = getRepeatButton();
    if (!isElementEnabled(repeatBtn)) {
      return;
    }
    if (readRepeatMode(repeatBtn) === normalizedTarget || remainingAttempts <= 0) {
      emitSnapshot();
      return;
    }
    repeatBtn.click();
    if (readRepeatMode(repeatBtn) === normalizedTarget) {
      emitSnapshot();
      return;
    }
    if (remainingAttempts > 1) {
      repeatStepTimer = window.setTimeout(() => {
        repeatStepTimer = null;
        applyRepeatMode(normalizedTarget, remainingAttempts - 1);
      }, REPEAT_STEP_DELAY_MS);
    } else {
      scheduleDebouncedEmit();
    }
  }

  function restartCurrentTrack() {
    const { positionMs } = readTimingMs();
    const skipBackBtn = getSkipBackButton();
    if (isElementEnabled(skipBackBtn) && positionMs > 3000) {
      skipBackBtn.click();
      scheduleDebouncedEmit();
      return;
    }

    const mediaElements = document.querySelectorAll("audio, video");
    let soughtMedia = false;
    for (const media of mediaElements) {
      if (Number.isFinite(media.duration) && media.duration > 0) {
        try {
          media.currentTime = 0;
          soughtMedia = true;
        } catch (_err) {
          // Ignore protected/unseekable media elements.
        }
      }
    }
    if (!soughtMedia && isElementEnabled(skipBackBtn)) {
      skipBackBtn.click();
    }
    scheduleDebouncedEmit();
  }

  function handleCommand(rawCommand) {
    let command = rawCommand;
    if (typeof rawCommand === "string") {
      try {
        command = JSON.parse(rawCommand);
      } catch (_err) {
        return;
      }
    }
    if (!command || typeof command !== "object") {
      return;
    }

    switch (command.type) {
      case "setShuffle":
        applyShuffle(Boolean(command.enabled));
        break;
      case "setRepeat":
        applyRepeatMode(command.value);
        break;
      case "playPause": {
        const btn = getPlayPauseButton();
        if (isElementEnabled(btn)) {
          btn.click();
          scheduleDebouncedEmit();
        }
        break;
      }
      case "next": {
        const btn = getSkipForwardButton();
        if (isElementEnabled(btn)) {
          btn.click();
          scheduleDebouncedEmit();
        }
        break;
      }
      case "previous": {
        const btn = getSkipBackButton();
        if (isElementEnabled(btn)) {
          btn.click();
          scheduleDebouncedEmit();
        }
        break;
      }
      case "restartTrack":
        restartCurrentTrack();
        break;
      default:
        break;
    }
  }

  function startObserver() {
    const target = document.body || document.documentElement;
    if (!target || typeof MutationObserver === "undefined") {
      return;
    }
    const observer = new MutationObserver(() => {
      scheduleDebouncedEmit();
    });
    observer.observe(target, {
      childList: true,
      subtree: true,
      characterData: true,
      attributes: true,
      attributeFilter: [
        "aria-checked",
        "aria-label",
        "aria-disabled",
        "aria-pressed",
        "data-repeat-mode",
        "data-scify-ad",
        "data-scify-logged-in",
      ],
    });
  }

  connectBridgePort();
  startObserver();
  emitSnapshot();
  window.setInterval(emitSnapshot, POLL_INTERVAL_MS);
})();
