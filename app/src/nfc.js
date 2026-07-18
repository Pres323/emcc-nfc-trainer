// NFC scanning. Tags are written by /nfc-writer with a plain text
// record: "emcc:card:<N>". This module only reads.
//
// Two backends, picked automatically:
//  - Web NFC (NDEFReader) — Chrome on Android over HTTPS/localhost.
//  - The native bridge (window.EmccNative) injected by the Android app
//    in /android, which reads tags with the platform NfcAdapter and
//    delivers results through the global __emccNativeScan callbacks.

function nativeBridge() {
  return window.EmccNative && window.EmccNative.hasNfc() ? window.EmccNative : null;
}

export function nfcSupported() {
  return !!nativeBridge() || "NDEFReader" in window;
}

/**
 * Start an NFC scan session. Calls onCard(cardId) for each recognized
 * tag, onError(err) on failure. Returns an abort() function.
 */
export function startScan(onCard, onError) {
  if (nativeBridge()) {
    window.__emccNativeScan = (cardId) => onCard(cardId);
    window.__emccNativeScanError = (msg) => onError(new Error(msg));
    return () => {
      delete window.__emccNativeScan;
      delete window.__emccNativeScanError;
    };
  }

  if (!nfcSupported()) {
    onError(new Error("Web NFC is not supported in this browser."));
    return () => {};
  }

  const controller = new AbortController();
  const reader = new NDEFReader();

  reader
    .scan({ signal: controller.signal })
    .then(() => {
      reader.onreading = (event) => {
        try {
          const cardId = decodeEmccPayload(event.message);
          if (cardId != null) onCard(cardId);
          else onError(new Error("Tag read, but it isn't an EMCC card tag."));
        } catch (err) {
          onError(err);
        }
      };
      reader.onreadingerror = () => onError(new Error("Failed to read tag — try again."));
    })
    .catch((err) => onError(err));

  return () => controller.abort();
}

function decodeEmccPayload(message) {
  const decoder = new TextDecoder();
  for (const record of message.records) {
    if (record.recordType === "text" || record.recordType === "url") {
      const text = decoder.decode(record.data);
      const match = text.match(/emcc:card:(\d+)/);
      if (match) return parseInt(match[1], 10);
    }
  }
  return null;
}
