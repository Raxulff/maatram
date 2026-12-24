/* Reads QR codes away from the screen, so the camera picture never freezes on phones without a built-in reader. */
import jsQR from "jsqr";
self.onmessage = e => {
  const { data, w, h } = e.data;
  const found = jsQR(new Uint8ClampedArray(data), w, h, { inversionAttempts: "dontInvert" });
  self.postMessage(found ? found.data : null);
};
