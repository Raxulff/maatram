import React, { useEffect, useState } from "react";

/* Drawing QR codes. The library is only loaded when a QR is needed. */
let lib = null;
const load = () => lib || (lib = import("qrcode").then(m => m.default || m).catch(e => { lib = null; throw e; }));
export const warmQr = () => load().catch(() => {});

/** The black squares of a QR, for drawing it somewhere else. */
export async function qrModules(text) { const { size, data } = (await load()).create(text, { errorCorrectionLevel: "M" }).modules; return { size, at: (x, y) => !!data[y * size + x] }; }

/** One sharp shape at any size; when the code changes, nothing flickers. */
export function QrImage({ text, label = "QR code", className = "", quiet = 4 }) {
  const [q, setQ] = useState(null);
  useEffect(() => {
    if (!text) return;
    let live = true;
    load().then(Q => {
      const { size, data } = Q.create(text, { errorCorrectionLevel: "L" }).modules; let d = "";
      for (let y = 0; y < size; y++) for (let x = 0; x < size; x++) {
        if (!data[y * size + x]) continue;
        let w = 1; while (x + w < size && data[y * size + x + w]) w++;
        d += `M${x} ${y}h${w}v1h-${w}z`; x += w;
      }
      if (live) setQ({ size, d });
    }).catch(() => {});
    return () => { live = false; };
  }, [text]);
  return <div className={`qrPaper ${className}`}>
    {q ? <svg viewBox={`${-quiet} ${-quiet} ${q.size + 2 * quiet} ${q.size + 2 * quiet}`} role="img" aria-label={label} shapeRendering="crispEdges"><path d={q.d} fill="#000"/></svg> : <span className="qrWait" aria-label="Loading"/>}
  </div>;
}

const LETTERS = "abcdefghijklmnopqrstuvwxyz234567";
function letters(bytes, n) {
  let s = "", buf = 0, bits = 0;
  for (const b of bytes) {
    buf = (buf << 8) | b; bits += 8;
    while (bits >= 5) { if (s.length === n) return s; s += LETTERS[(buf >> (bits - 5)) & 31]; bits -= 5; }
  }
  return s;
}
/** The student's own QR, made on the phone itself, so it works without internet (the same rule as AttendanceCodes.own on the server). */
export async function ownCode(qr, now) {
  if (!window.crypto?.subtle) return qr.token;
  const raw = Uint8Array.from(atob(qr.key.replace(/-/g, "+").replace(/_/g, "/")), c => c.charCodeAt(0)), slot = Math.floor(now / qr.step);
  const key = await crypto.subtle.importKey("raw", raw, { name: "HMAC", hash: "SHA-256" }, false, ["sign"]);
  const sig = new Uint8Array(await crypto.subtle.sign("HMAC", key, new TextEncoder().encode(String(slot))));
  return `me-${qr.eventId.toString(36)}-${qr.studentId.toString(36)}-${slot.toString(36)}-${letters(sig, 8)}`;
}
