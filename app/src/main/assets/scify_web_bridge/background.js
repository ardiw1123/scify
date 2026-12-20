(() => {
  const NATIVE_APP_NAME = "scify_bridge";
  const contentPorts = new Set();
  let nativePort = null;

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
      return;
    }
    contentPorts.add(port);
    ensureNativePort();

    port.onMessage.addListener((message) => {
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
