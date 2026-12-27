(() => {
  const NATIVE_APP_NAME = "scify_bridge";
  const contentPorts = new Set();
  let nativePort = null;

  function isAllowedSenderUrl(rawUrl) {
    if (typeof rawUrl !== "string" || !rawUrl) {
      return false;
    }
    try {
      const parsed = new URL(rawUrl);
      if (parsed.username !== "" || parsed.password !== "") {
        return false;
      }
      if (
        parsed.protocol === "https:" &&
        parsed.hostname === "open.spotify.com" &&
        (parsed.port === "" || parsed.port === "443")
      ) {
        return true;
      }
      if (parsed.protocol === "http:" && parsed.hostname === "127.0.0.1") {
        return true;
      }
      return false;
    } catch (_err) {
      return false;
    }
  }

  function parseIncomingMessage(message) {
    if (typeof message === "string") {
      try {
        return JSON.parse(message);
      } catch (_err) {
        return null;
      }
    }
    if (message && typeof message === "object") {
      return message;
    }
    return null;
  }

  function ensureNativePort() {
    if (nativePort) {
      return nativePort;
    }
    try {
      const port = browser.runtime.connectNative(NATIVE_APP_NAME);
      port.onMessage.addListener((rawMessage) => {
        const command = parseIncomingMessage(rawMessage);
        if (!command) {
          return;
        }
        for (const contentPort of contentPorts) {
          try {
            contentPort.postMessage(command);
          } catch (_err) {
            contentPorts.delete(contentPort);
          }
        }
      });
      port.onDisconnect.addListener(() => {
        if (nativePort === port) {
          nativePort = null;
        }
      });
      nativePort = port;
    } catch (_err) {
      nativePort = null;
    }
    return nativePort;
  }

  browser.runtime.onConnect.addListener((port) => {
    if (port.name !== "scify-content") {
      try {
        port.disconnect();
      } catch (_err) {
        // ignore
      }
      return;
    }
    const sender = port.sender;
    const senderIdOk = Boolean(sender && sender.id === browser.runtime.id);
    const senderUrlOk = Boolean(sender && isAllowedSenderUrl(sender.url || (sender.tab && sender.tab.url)));
    if (!senderIdOk || !senderUrlOk) {
      try {
        port.disconnect();
      } catch (_err) {
        // ignore
      }
      return;
    }
    contentPorts.add(port);
    ensureNativePort();

    port.onMessage.addListener((message) => {
      if (!contentPorts.has(port)) {
        return;
      }
      const native = ensureNativePort();
      if (!native) {
        return;
      }
      try {
        native.postMessage(message);
      } catch (_err) {
        nativePort = null;
      }
    });

    port.onDisconnect.addListener(() => {
      contentPorts.delete(port);
    });
  });

  ensureNativePort();
})();
