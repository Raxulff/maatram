import React, { useEffect, useRef, useState } from "react";
import { api, saveFile, snack, showTick } from "./shared.jsx";
import { Ico, points } from "./parts.jsx";
import { qrModules } from "./qr.jsx";
import logoUrl from "./assets/maatram-logo.png";
import "./show.css";

/* Certificates are drawn on the phone itself, so any name in any script looks right and the server has nothing to do.
   The QR on the paper opens /v/<number>, where everybody can see whether it is real. */
const SERIF = '"Fraunces Variable", Georgia, serif', SANS = '"Plus Jakarta Sans Variable", system-ui, sans-serif', INK = "#17130b", SOFT = "#6b6250", GOLD = "#e0a200";
export const shownNumber = n => `${n.slice(0, 5)}-${n.slice(5)}`;
const longDate = iso => new Date(iso).toLocaleDateString("en-IN", { day: "numeric", month: "long", year: "numeric" });
export const hoursText = h => `${h} ${h === 1 ? "hour" : "hours"}`;
let logo = null;
const loadLogo = () => logo || (logo = new Promise((ok, no) => { const i = new Image(); i.onload = () => ok(i); i.onerror = no; i.src = logoUrl; }));

/** Draws one certificate, 2480 x 1754 (A4 across) or smaller. */
async function draw(c, width = 2480) {
  const [img, qr] = await Promise.all([loadLogo(), qrModules(`${window.location.origin}/v/${c.number}`), document.fonts.load(`600 100px ${SERIF}`), document.fonts.load(`600 40px ${SANS}`), document.fonts.load(`700 40px ${SANS}`)]);
  const cv = document.createElement("canvas"), k = width / 2480; cv.width = width; cv.height = Math.round(1754 * k);
  const g = cv.getContext("2d"); g.scale(k, k); const W = 2480, H = 1754, mid = W / 2;
  g.fillStyle = "#fffdf8"; g.fillRect(0, 0, W, H);
  g.strokeStyle = INK; g.lineWidth = 7; g.strokeRect(64, 64, W - 128, H - 128); g.strokeStyle = GOLD; g.lineWidth = 3; g.strokeRect(88, 88, W - 176, H - 176);
  const text = (t, x, y, font, color = INK, align = "center") => { g.font = font; g.fillStyle = color; g.textAlign = align; g.fillText(t, x, y); };
  /** The biggest size that still fits. */
  const fit = (t, size, weight, face, room) => { for (; size > 30; size -= 2) { g.font = `${weight} ${size}px ${face}`; if (g.measureText(t).width <= room) break; } return `${weight} ${size}px ${face}`; };
  const lw = 560, lh = lw * img.height / img.width; g.drawImage(img, mid - lw / 2, 150, lw, lh);
  text("Certificate of volunteering", mid, 560, `600 104px ${SERIF}`);
  text("This certifies that", mid, 668, `500 42px ${SANS}`, SOFT);
  text(c.name, mid, 830, fit(c.name, 148, 600, SERIF, 1900));
  g.fillStyle = GOLD; g.fillRect(mid - 330, 872, 660, 5);
  if (c.college) text(c.college, mid, 948, fit(c.college, 46, 600, SANS, 1900));
  // the sentence, broken into lines where it has to be
  const say = [["took part in ", 500], [c.title, 700], [` on ${longDate(c.startAt)}${c.venue ? ` at ${c.venue}` : ""} and gave `, 500], [`${hoursText(c.hours)} of volunteering.`, 700]];
  const words = say.flatMap(([t, w]) => t.split(/(?<= )/).map(x => [x, w])), lines = [[]]; let at = 0;
  for (const [x, w] of words) { g.font = `${w} 50px ${SANS}`; const n = g.measureText(x).width; if (at + n > 1720 && at) { lines.push([]); at = 0; } lines.at(-1).push([x, w, n]); at += n; }
  lines.forEach((l, i) => { let x = mid - l.reduce((s, p) => s + p[2], 0) / 2; for (const [t, w, n] of l) { text(t, x, 1068 + i * 76, `${w} 50px ${SANS}`, "#2c261a", "left"); x += n; } });
  // who stands behind it, and the QR that proves it
  const y = 1392;
  g.fillStyle = "#d9cfb6"; g.fillRect(210, y + 92, 560, 3);
  text(c.lead || "Maatram Foundation", 210, y + 66, fit(c.lead || "Maatram Foundation", 48, 600, SERIF, 560), INK, "left"); text(c.lead ? "Zone in-charge, Maatram Foundation" : "Attendance checked at the venue", 210, y + 146, `500 32px ${SANS}`, SOFT, "left");
  const s = 250, qx = W - 210 - s, qy = y - 62, m = s / qr.size; g.fillStyle = INK;
  for (let r = 0; r < qr.size; r++) for (let q = 0; q < qr.size; q++) if (qr.at(q, r)) g.fillRect(qx + q * m, qy + r * m, m + .6, m + .6);
  text("Scan to check it is real", qx - 34, y + 62, `600 34px ${SANS}`, INK, "right"); text(`No. ${shownNumber(c.number)}`, qx - 34, y + 114, `500 32px ${SANS}`, SOFT, "right");
  if (c.sample) {
    g.save(); g.translate(mid, H / 2); g.rotate(-.42); g.globalAlpha = .13; text("SAMPLE", 0, 150, `800 500px ${SANS}`, "#b3261e"); g.restore();
    text("Made with sample data. Not a real certificate.", mid, H - 118, `700 36px ${SANS}`, "#b3261e");
  }
  return cv;
}

/** A PDF with one picture on each page. It is short enough to write by hand, so no library has to be loaded. */
function pdfOf(pages) {
  const enc = new TextEncoder(), parts = [], at = [], W = 841.89, H = 595.28; let size = 0;
  const put = x => { const b = typeof x === "string" ? enc.encode(x) : x; parts.push(b); size += b.length; };
  const obj = (n, head, stream) => { at[n] = size; put(`${n} 0 obj\n${head}\n`); if (stream) { put("stream\n"); put(stream); put("\nendstream\n"); } put("endobj\n"); };
  put("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");
  obj(1, "<< /Type /Catalog /Pages 2 0 R >>"); obj(2, `<< /Type /Pages /Count ${pages.length} /Kids [${pages.map((_, i) => `${4 + i * 3} 0 R`).join(" ")}] >>`); obj(3, "<< /Title (Maatram certificate of volunteering) /Producer (Maatram planner) >>");
  pages.forEach((p, i) => {
    const a = 4 + i * 3, show = enc.encode(`q ${W} 0 0 ${H} 0 0 cm /P Do Q`);
    obj(a, `<< /Type /Page /Parent 2 0 R /MediaBox [0 0 ${W} ${H}] /Resources << /XObject << /P ${a + 2} 0 R >> >> /Contents ${a + 1} 0 R >>`); obj(a + 1, `<< /Length ${show.length} >>`, show);
    obj(a + 2, `<< /Type /XObject /Subtype /Image /Width ${p.w} /Height ${p.h} /ColorSpace /DeviceRGB /BitsPerComponent 8 /Filter /DCTDecode /Length ${p.jpeg.length} >>`, p.jpeg);
  });
  const xref = size, n = 4 + pages.length * 3; put(`xref\n0 ${n}\n0000000000 65535 f \n`); for (let i = 1; i < n; i++) put(`${String(at[i]).padStart(10, "0")} 00000 n \n`);
  put(`trailer\n<< /Size ${n} /Root 1 0 R /Info 3 0 R >>\nstartxref\n${xref}\n%%EOF\n`);
  return new Blob(parts, { type: "application/pdf" });
}
const jpeg = (cv, quality) => new Promise((ok, no) => cv.toBlob(async b => b ? ok({ jpeg: new Uint8Array(await b.arrayBuffer()), w: cv.width, h: cv.height }) : no(new Error("The certificate could not be drawn. Please try again.")), "image/jpeg", quality));
const fileName = c => `maatram-certificate-${c.name.toLowerCase().replace(/[^\p{L}\p{N}]+/gu, "-")}.pdf`;

/** One certificate as a picture. */
export function Paper({ c }) {
  const box = useRef(null);
  useEffect(() => { let live = true; draw(c, 1240).then(cv => { if (live && box.current) { cv.setAttribute("role", "img"); cv.setAttribute("aria-label", `Certificate for ${c.name}`); box.current.replaceChildren(cv); } }).catch(() => {}); return () => { live = false; }; }, [c]);
  return <div ref={box} style={{ height: "100%" }}/>;
}
/** For the student who was there: see it, download it, share it. */
export function MyCertificate({ ev }) {
  const [c, setC] = useState(null), [busy, setBusy] = useState(false);
  useEffect(() => { let live = true; api(`/api/student/events/${ev.id}/certificate`, { quiet: true }).then(x => live && setC(x)).catch(() => {}); return () => { live = false; }; }, [ev.id]);
  if (!c) return null;
  const make = async () => new File([pdfOf([await jpeg(await draw(c), .92)])], fileName(c), { type: "application/pdf" });
  const canShare = !!navigator.canShare && window.matchMedia("(pointer: coarse)").matches;
  async function get(share) {
    setBusy(true);
    try {
      const f = await make();
      if (share && navigator.canShare({ files: [f] })) await navigator.share({ files: [f], title: "My Maatram certificate" }); else { saveFile(f, f.name); showTick("Certificate saved"); }
    } catch (e) { if (e?.name !== "AbortError") snack(e.message || "Please try again."); } finally { setBusy(false); }
  }
  return <section className="card certCard"><h2>Your certificate</h2>{ev.worth > 0 && <p className="deal"><Ico n="medal"/><span>Thank you for coming! You got <b>{points(ev.worth)}</b>.</span></p>}<div className="certPaper"><Paper c={c}/></div><p className="dim">{c.sample ? "A sample from the practice run. A real one has no red stamp." : "The QR on it proves that it is real."}</p>
    <div className="do"><button type="button" className="b gold big" disabled={busy} onClick={() => get(false)}>{busy ? "One moment…" : "Download (PDF)"}</button>{canShare && <button type="button" className="b light" disabled={busy} onClick={() => get(true)}>Share</button>}</div></section>;
}

/** For the in-charge: one file with a page for everybody who came. */
export function AllCertificates({ ev, className = "b light" }) {
  const [n, setN] = useState(null);
  async function all() {
    setN("…");
    try {
      const list = await api(`/api/office/events/${ev.id}/certificates`), pages = [];
      if (!list.length) { snack("Nobody was present, so there are no certificates."); return; }
      for (const c of list) { pages.push(await jpeg(await draw(c, 1754), .86)); setN(`${pages.length} of ${list.length}`); await new Promise(r => setTimeout(r)); }
      saveFile(pdfOf(pages), `maatram-certificates-${ev.id}.pdf`); showTick(`${pages.length} ${pages.length === 1 ? "certificate" : "certificates"} saved`);
    } catch (e) { snack(e.message); } finally { setN(null); }
  }
  return <button type="button" className={className} disabled={n !== null} onClick={all}>{n === null ? "Certificates (PDF)" : `Drawing ${n}`}</button>;
}
