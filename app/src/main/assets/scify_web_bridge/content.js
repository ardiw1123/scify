(() => {
  const POLL_INTERVAL_MS = 1000;
  const MUTATION_DEBOUNCE_MS = 120;
  const SNAPSHOT_MIN_POSITION_INTERVAL_MS = 800;
  const POSITION_JUMP_THRESHOLD_MS = 2000;
  const NEAR_END_FAST_WINDOW_MS = 10000;
  const REPEAT_STEP_DELAY_MS = 260;
  const SHUFFLE_STEP_DELAY_MS = 260;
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
  let pendingRepeatTarget = null;
  let shuffleStepTimer = null;
  let pendingShuffleTarget = null;
  let observer = null;
  let observedRoot = null;
  let lastSnapshotStateKey = "";
  let lastSnapshotPositionMs = -1;
  let lastEmitTimestampMs = 0;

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

  function getPlayerBarRoot() {
    return queryFirst([
      '[data-testid="now-playing-bar"]',
      "footer",
    ]);
  }

  function queryScopedFirst(selectors) {
    const root = getPlayerBarRoot();
    if (root) {
      for (const selector of selectors) {
        const el = root.querySelector(selector);
        if (el) {
          return el;
        }
      }
    }
    return queryFirst(selectors);
  }

  function getShuffleButton() {
    return queryScopedFirst([
      '[data-testid="control-button-shuffle"]',
      'button[aria-label*="Shuffle" i]',
      'button[aria-label*="Acak" i]',
    ]);
  }

  function getRepeatButton() {
    return queryScopedFirst([
      '[data-testid="control-button-repeat"]',
      'button[aria-label*="Repeat" i]',
      'button[aria-label*="Ulangi" i]',
    ]);
  }

  function getPlayPauseButton() {
    return queryScopedFirst([
      '[data-testid="control-button-playpause"]',
    ]);
  }

  function getSkipForwardButton() {
    return queryScopedFirst([
      '[data-testid="control-button-skip-forward"]',
    ]);
  }

  function getSkipBackButton() {
    return queryScopedFirst([
      '[data-testid="control-button-skip-back"]',
    ]);
  }

  function readShuffleEnabled(shuffleBtn) {
    if (!shuffleBtn) {
      return false;
    }
    const ariaChecked = shuffleBtn.getAttribute("aria-checked");
    if (ariaChecked === "true" || ariaChecked === "mixed") {
      return true;
    }
    if (ariaChecked === "false") {
      return false;
    }
    const ariaPressed = shuffleBtn.getAttribute("aria-pressed");
    if (ariaPressed === "true" || ariaPressed === "false") {
      return ariaPressed === "true";
    }
    const ariaLabel = (shuffleBtn.getAttribute("aria-label") || "").trim().toLowerCase();
    if (/\bdisable\b|\bnonaktifkan\b|\bmatikan\b/.test(ariaLabel)) {
      return true;
    }
    if (/\benable\b|\baktifkan\b/.test(ariaLabel)) {
      return false;
    }
    return Boolean(shuffleBtn.dataset && shuffleBtn.dataset.active === "true");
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
    const ariaLabel = (repeatBtn.getAttribute("aria-label") || "").trim().toLowerCase();
    if (/\bdisable repeat\b|\bnonaktifkan ulangi\b/.test(ariaLabel)) {
      return "track";
    }
    if (/\brepeat one\b|\bulangi satu\b/.test(ariaLabel)) {
      return "context";
    }
    if (/\benable repeat\b|\baktifkan ulangi\b/.test(ariaLabel)) {
      return "off";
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
    let durationMs = 0;
    if (durationEl) {
      const rawDuration = String(durationEl.textContent || "").trim();
      if (rawDuration.startsWith("-") || rawDuration.startsWith("\u2212")) {
        const remainingMs = parseTimeToMs(rawDuration.slice(1));
        if (remainingMs > 0 || positionMs > 0) {
          durationMs = positionMs + remainingMs;
        }
      } else {
        durationMs = parseTimeToMs(rawDuration);
      }
    }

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

    if (durationMs === 0) {
      const mediaElements = document.querySelectorAll("audio, video");
      for (const media of mediaElements) {
        if (Number.isFinite(media.duration) && media.duration > 0) {
          durationMs = Math.round(media.duration * 1000);
          if (positionMs === 0 && Number.isFinite(media.currentTime) && media.currentTime >= 0) {
            positionMs = Math.round(media.currentTime * 1000);
          }
          break;
        }
      }
    }

    return {
      positionMs: Math.max(0, positionMs),
      durationMs: Math.max(0, durationMs),
    };
  }

  function allowTestFixtureHooks() {
    return (
      typeof window !== "undefined" &&
      window.location &&
      window.location.protocol === "http:" &&
      window.location.hostname === "127.0.0.1"
    );
  }

  function detectRemoteConnectPlayback() {
    if (allowTestFixtureHooks()) {
      const markerEl = document.querySelector("[data-scify-remote-connect]");
      if (markerEl) {
        return markerEl.getAttribute("data-scify-remote-connect") === "true";
      }
    }
    const connectCandidates = document.querySelectorAll(
      '[data-testid="connect-bar"], [data-testid="remote-device-picker"], footer [aria-live="polite"], footer [data-testid="device-picker-bar"]',
    );
    for (const el of connectCandidates) {
      const text = (el.textContent || "").trim().toLowerCase();
      if (!text) {
        continue;
      }
      if (/\blistening on\b|\bmendengarkan di\b/.test(text) && !/web browser|browser web/.test(text)) {
        return true;
      }
    }
    return false;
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
    if (allowTestFixtureHooks() && document.querySelector('[data-scify-ad="true"]') !== null) {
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
    if (allowTestFixtureHooks()) {
      const markerEl = document.querySelector("[data-scify-logged-in]");
      if (markerEl) {
        return markerEl.getAttribute("data-scify-logged-in") === "true";
      }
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
    const shuffleControlAvailable = isElementEnabled(shuffleBtn);
    const repeatControlAvailable = isElementEnabled(repeatBtn);
    const isPlaying = readIsPlaying(playPauseBtn);
    const isAd = detectAd(title, artist);
    const isLoggedIn = detectLoggedIn(controlsAvailable);
    const isRemoteConnectPlayback = detectRemoteConnectPlayback();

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
      shuffleControlAvailable,
      repeatControlAvailable,
      isLoggedIn,
      isRemoteConnectPlayback,
    };
  }

  function buildSnapshotStateKey(snapshot) {
    return [
      snapshot.title,
      snapshot.artist,
      snapshot.durationMs,
      snapshot.isPlaying,
      snapshot.isAd,
      snapshot.shuffleEnabled,
      snapshot.repeatMode,
      snapshot.controlsAvailable,
      snapshot.shuffleControlAvailable,
      snapshot.repeatControlAvailable,
      snapshot.isLoggedIn,
      snapshot.isRemoteConnectPlayback,
    ].join("\u001f");
  }

  function shouldEmitSnapshot(snapshot, nowMs) {
    const stateKey = buildSnapshotStateKey(snapshot);
    if (stateKey !== lastSnapshotStateKey) {
      return { emit: true, stateKey };
    }
    const posJump = Math.abs(snapshot.positionMs - lastSnapshotPositionMs);
    if (posJump >= POSITION_JUMP_THRESHOLD_MS) {
      return { emit: true, stateKey };
    }
    const nearEnd = snapshot.durationMs > 0 &&
      (snapshot.durationMs - snapshot.positionMs) <= NEAR_END_FAST_WINDOW_MS;
    if (nearEnd && snapshot.positionMs !== lastSnapshotPositionMs) {
      return { emit: true, stateKey };
    }
    if ((nowMs - lastEmitTimestampMs) >= SNAPSHOT_MIN_POSITION_INTERVAL_MS) {
      return { emit: true, stateKey };
    }
    return { emit: false, stateKey };
  }

  function emitSnapshot(force = false) {
    ensureObserverBound();
    const port = connectBridgePort();
    if (!port) {
      return;
    }
    const snapshot = collectSnapshot();
    const nowMs = Date.now();
    const decision = force
      ? { emit: true, stateKey: buildSnapshotStateKey(snapshot) }
      : shouldEmitSnapshot(snapshot, nowMs);
    if (!decision.emit) {
      return;
    }
    try {
      port.postMessage(snapshot);
      lastSnapshotStateKey = decision.stateKey;
      lastSnapshotPositionMs = snapshot.positionMs;
      lastEmitTimestampMs = nowMs;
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

  function clearPendingShuffleSteps() {
    if (shuffleStepTimer !== null) {
      window.clearTimeout(shuffleStepTimer);
      shuffleStepTimer = null;
    }
    pendingShuffleTarget = null;
  }

  function applyShuffle(enabled, remainingAttempts = 3, isContinuation = false) {
    const targetEnabled = Boolean(enabled);
    if (!isContinuation && shuffleStepTimer !== null && pendingShuffleTarget === targetEnabled) {
      return;
    }
    clearPendingShuffleSteps();
    const shuffleBtn = getShuffleButton();
    if (!isElementEnabled(shuffleBtn)) {
      return;
    }
    if (readShuffleEnabled(shuffleBtn) === targetEnabled || remainingAttempts <= 0) {
      emitSnapshot(true);
      return;
    }
    shuffleBtn.click();
    if (readShuffleEnabled(shuffleBtn) === targetEnabled) {
      emitSnapshot(true);
      return;
    }
    if (remainingAttempts > 1) {
      pendingShuffleTarget = targetEnabled;
      shuffleStepTimer = window.setTimeout(() => {
        shuffleStepTimer = null;
        applyShuffle(targetEnabled, remainingAttempts - 1, true);
      }, SHUFFLE_STEP_DELAY_MS);
    } else {
      scheduleDebouncedEmit();
    }
  }

  function clearPendingRepeatSteps() {
    if (repeatStepTimer !== null) {
      window.clearTimeout(repeatStepTimer);
      repeatStepTimer = null;
    }
    pendingRepeatTarget = null;
  }

  function applyRepeatMode(targetMode, remainingAttempts = 3, isContinuation = false) {
    const normalizedTarget = String(targetMode || "off").trim().toLowerCase();
    if (normalizedTarget !== "off" && normalizedTarget !== "context" && normalizedTarget !== "track") {
      return;
    }
    if (!isContinuation && repeatStepTimer !== null && pendingRepeatTarget === normalizedTarget) {
      return;
    }
    clearPendingRepeatSteps();
    const repeatBtn = getRepeatButton();
    if (!isElementEnabled(repeatBtn)) {
      return;
    }
    if (readRepeatMode(repeatBtn) === normalizedTarget || remainingAttempts <= 0) {
      emitSnapshot(true);
      return;
    }
    repeatBtn.click();
    if (readRepeatMode(repeatBtn) === normalizedTarget) {
      emitSnapshot(true);
      return;
    }
    if (remainingAttempts > 1) {
      pendingRepeatTarget = normalizedTarget;
      repeatStepTimer = window.setTimeout(() => {
        repeatStepTimer = null;
        applyRepeatMode(normalizedTarget, remainingAttempts - 1, true);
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

  function pickObserverTarget() {
    if (allowTestFixtureHooks() && document.querySelector("[data-scify-logged-in]") !== null) {
      return document.body || document.documentElement;
    }
    return getPlayerBarRoot() || document.body || document.documentElement;
  }

  function ensureObserverBound() {
    if (typeof MutationObserver === "undefined") {
      return;
    }
    const target = pickObserverTarget();
    if (!target || target === observedRoot) {
      return;
    }
    if (observer) {
      observer.disconnect();
    } else {
      observer = new MutationObserver(() => {
        scheduleDebouncedEmit();
      });
    }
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
        "data-scify-remote-connect",
      ],
    });
    observedRoot = target;
  }

  function startObserver() {
    ensureObserverBound();
  }

  connectBridgePort();
  startObserver();
  emitSnapshot(true);
  window.setInterval(() => emitSnapshot(false), POLL_INTERVAL_MS);
})();
