import React, { useEffect, useRef, useState } from "react";
import { loc, on, shortMonth, when } from "./words/words.js";
import { createPortal } from "react-dom";

/* What every screen of the planner uses: talking to the server, dialogs, ticks, dates. */
export const API = import.meta.env.VITE_API_URL || "";
// the free server sleeps when nobody uses it: start waking it the moment the page opens
fetch(API + "/api/auth/config").catch(() => {});
let pending = 0, slowTimer = null;
export function busyStart() { pending++; if (!slowTimer) slowTimer = setTimeout(() => document.body.classList.add("serverWaking"), 3500); }
export function busyEnd() { pending = Math.max(0, pending - 1); if (!pending) { clearTimeout(slowTimer); slowTimer = null; document.body.classList.remove("serverWaking"); } }
/** quiet: a check in the background, never shows "waking the server". stay: a sign-in that ran out is handled by the caller. */
export async function api(path, { quiet, ...options } = {}) {
  if (quiet) return apiCall(path, options);
  busyStart();
  try { return await apiCall(path, options); } finally { busyEnd(); }
}
/* What the server said last time is shown at once; the newest replaces it as soon as it is here. A student's own data also stays on the phone,
   so the planner opens even without internet. Lists of the office stay in memory only. */
const OWN = ["/api/me", "/api/student/dashboard", "/api/student/events", "/api/student/availability", "/api/student/credits"], kept = new Map(), shelf = path => "maatram_kept_" + path;
const who = () => (localStorage.getItem("maatram_token") || "").slice(-16);
export function last(path) {
  if (!kept.has(path) && OWN.includes(path)) try { const x = JSON.parse(localStorage.getItem(shelf(path))); if (x && Date.now() - x.at < 3 * 864e5) kept.set(path, x); } catch {}
  const x = kept.get(path); return x && x.who === who() ? x.v : null;
}
export function keep(path, v) {
  const x = { who: who(), at: Date.now(), v }; kept.set(path, x);
  if (OWN.includes(path)) try { localStorage.setItem(shelf(path), JSON.stringify(x)); } catch {}
  return v;
}
export const fresh = async (path, options) => keep(path, await api(path, options));
export const post = (path, body, options) => api(path, { method: "POST", body: body === undefined ? undefined : JSON.stringify(body), ...options });
/* The free server may be asleep: keep asking until it is awake (up to 3 minutes) instead of failing. Only for requests that are safe to repeat. */
/* within: how long to wait and try again (milliseconds) before the caller hears about it. */
const SAFE_POSTS = ["/api/auth/login", "/api/auth/google", "/api/auth/demo", "/api/student/check-in", "/api/check-in/hold"];
async function fetchAwake(path, { within = 180000, ...options }) {
  const safe = !options.method || options.method === "GET" || SAFE_POSTS.includes(path);
  const until = Date.now() + within;
  for (let wait = 2000; ; wait = Math.min(wait * 1.5, 8000)) {
    const again = () => safe && Date.now() < until && navigator.onLine !== false;
    try {
      const r = await fetch(API + path, within < 60000 ? { ...options, signal: AbortSignal.timeout(Math.max(3000, until - Date.now())) } : options);
      if (![502, 503, 504].includes(r.status) || !again()) return r;
    } catch (e) { if (!again()) throw e; }
    await new Promise(done => setTimeout(done, wait));
  }
}
/* Officials go back to the officials' sign-in page, students to theirs. */
export const loginPath = () => localStorage.getItem("maatram_portal") === "ADMIN" ? "/admin" : "/login";
/* A student's own phone stays signed in for 30 days, so the QR at the venue works at once. Computers are often shared: they do not. */
const ownPhone = () => window.matchMedia("(pointer: coarse)").matches && Math.min(window.screen.width, window.screen.height) < 600;
export function signOut() {
  localStorage.removeItem("maatram_token"); kept.clear();
  for (const k of Object.keys(localStorage)) if (/^maatram_(today|kept)_/.test(k)) localStorage.removeItem(k);
}
/** A guest of a practice run leaves: whoever was signed in on this phone before is signed in again. Returns where to go. */
export function leaveGuest(over) {
  let was = null; try { was = JSON.parse(localStorage.getItem("maatram_before")); } catch {}
  signOut(); localStorage.removeItem("maatram_before");
  if (!was?.token) return over ? "/p/over" : "/login";
  localStorage.setItem("maatram_token", was.token); if (was.portal) localStorage.setItem("maatram_portal", was.portal);
  return "/";
}
async function apiCall(path, { stay, ...options } = {}) {
  const token = localStorage.getItem("maatram_token");
  let response;
  try {
    response = await fetchAwake(path, {
      ...options,
      headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}),
        ...(path.startsWith("/api/auth/") && ownPhone() ? { "X-Own-Phone": "1" } : {}), ...options.headers }
    });
  } catch {
    const error = new Error("Cannot reach the server. Check your connection and try again.");
    error.status = 0; throw error;
  }
  const text = await response.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }      // e.g. an HTML error page from a proxy
  if (!response.ok) {
    const fallback = response.status >= 500 ? "The server had a problem. Please try again in a moment." : "Request failed";
    const error = new Error(data?.detail || data?.message || fallback);
    error.status = response.status;
    // an expired or invalid login: go back to sign-in instead of leaving a half-working page
    if (response.status === 401 && token && !stay && !path.startsWith("/api/auth/") && !path.startsWith("/api/me/password")) {
      if (localStorage.getItem("maatram_before")) { window.location.href = leaveGuest(true); throw error; }
      signOut();
      if (!window.location.pathname.startsWith("/login") && !window.location.pathname.startsWith("/admin")) window.location.href = loginPath();
    }
    throw error;
  }
  return data;
}

const DEMO_DOMAIN = "@demo-tour.maatram.invalid";
export const isDemoEmail = e => !!e && e.endsWith(DEMO_DOMAIN);

export const shownEmail = e => (e && !/\.invalid$/i.test(e)) ? e : "";
/* In-page dialogs instead of the browser's pop-ups. askConfirm -> true/false, askText -> text or null. */
let dialogSink = null;
export const askConfirm = (message, opts = {}) => new Promise(res => dialogSink ? dialogSink({ kind: "confirm", message, ...opts, res }) : res(true));
export const askText = (message, opts = {}) => new Promise(res => dialogSink ? dialogSink({ kind: "text", message, ...opts, res }) : res(null));

export function DialogHost() {
  const [d, setD] = useState(null); const [val, setVal] = useState("");
  useEffect(() => { dialogSink = x => { setVal(""); setD(x); }; return () => { dialogSink = null; }; }, []);
  useEffect(() => {
    if (!d) return;
    const esc = e => { if (e.key === "Escape") { const r = d.res; setD(null); r(d.kind === "text" ? null : false); } };
    document.addEventListener("keydown", esc); return () => document.removeEventListener("keydown", esc);
  }, [d]);
  if (!d) return null;
  const done = v => { const r = d.res; setD(null); r(v); };
  const cancel = () => done(d.kind === "text" ? null : false);
  const ok = e => { e.preventDefault(); if (d.kind === "text") { if (!val.trim()) return; done(val.trim()); } else done(true); };
  return <div className="dlgBack" onMouseDown={e => { if (e.target === e.currentTarget) cancel(); }}>
    <form className="dlg" role="dialog" aria-modal="true" aria-label={d.title || "Confirm"} onSubmit={ok}>
      <button type="button" className="dlgClose" aria-label="Close" onClick={cancel}>&#10005;</button>
      <h3>{d.title || (d.kind === "text" ? "Please enter" : "Please confirm")}</h3>
      <p>{d.message}</p>
      {d.kind === "text" && <input autoFocus placeholder={d.placeholder || ""} value={val} onChange={e => setVal(e.target.value)} maxLength={500}/>}
      <div className="dlgActions">
        <button type="button" className="btn" onClick={cancel}>Close</button>
        <button className={`btn primary ${d.danger ? "dangerSolid" : ""}`} type="submit" autoFocus={d.kind !== "text"}>{d.confirmText || "OK"}</button>
      </div>
    </form>
  </div>;
}

export function Notice({ text, onClose }) {
  if (!text) return null;
  return <p className="toast" role="status"><span>{text}</span><button type="button" className="toastClose" aria-label="Close message" onClick={onClose}>&#10005;</button></p>;
}

export const fmt = (iso) => iso ? new Date(iso).toLocaleString(loc()) : "";

export const safeUrl = (u) => /^https?:\/\//i.test(u || "") ? u : null;

export const dayOf = iso => iso ? new Date(iso).getDate() : "";
export const monOf = iso => iso && on() ? shortMonth(new Date(iso)) : iso ? new Date(iso).toLocaleString(loc(), { month: "short" }).toUpperCase() : "";
export const clock = iso => iso && on() ? when(new Date(iso), "time") : iso ? new Date(iso).toLocaleTimeString(loc(), { hour: "numeric", minute: "2-digit" }) : "";
export const longDay = iso => iso && on() ? when(new Date(iso), "day", "date", "year") : iso ? new Date(iso).toLocaleDateString(loc(), { weekday: "short", day: "numeric", month: "short", year: "numeric" }) : "";
export function timeLeft(iso) {
  const ms = new Date(iso) - new Date();
  if (ms <= 0) return "Closed";
  const d = Math.floor(ms / 864e5), h = Math.floor(ms % 864e5 / 36e5);
  return d > 0 ? `${d}d ${h}h left` : `${h}h left`;
}

let tickSink = null;
/** A big animated tick after something was done (accepted, submitted, verified...). */
export const showTick = text => tickSink && tickSink(text);
export function TickHost() {
  const [t, setT] = useState(null);
  useEffect(() => { tickSink = text => setT({ text, k: Date.now() }); return () => { tickSink = null; }; }, []);
  useEffect(() => { if (!t) return; const h = setTimeout(() => setT(null), 1500); return () => clearTimeout(h); }, [t]);
  if (!t) return null;
  return createPortal(<div className="tickHost" key={t.k} role="status" aria-live="polite">
    <div className="tickCard"><svg viewBox="0 0 80 80" className="tickSvgBig" aria-hidden="true"><circle cx="40" cy="40" r="34"/><path d="M24 41l11 11 22-24"/></svg>
      {Array.from({ length: 10 }).map((_, i) => <i key={i} className="tickRay" style={{ "--a": `${i * 36}deg` }}/>)}
      <b>{t.text}</b></div></div>, document.body);
}

let snackSink = null;
/** A small line at the bottom that can be undone, instead of asking "are you sure?" first. */
export const snack = (text, undo) => snackSink && snackSink({ text, undo, k: Date.now() });
export function SnackHost() {
  const [s, setS] = useState(null);
  useEffect(() => { snackSink = setS; return () => { snackSink = null; }; }, []);
  useEffect(() => { if (!s) return; const h = setTimeout(() => setS(null), s.undo ? 6000 : 3200); return () => clearTimeout(h); }, [s]);
  if (!s) return null;
  return createPortal(<div className="nu snack" key={s.k} role="status"><span>{s.text}</span>
    {s.undo && <button type="button" onClick={() => { setS(null); s.undo(); }}>Undo</button>}</div>, document.body);
}

/** Runs fn now and then every ms, but only while somebody is looking at the page. */
export function useWhileVisible(fn, ms, on = true) {
  const ref = useRef(fn); ref.current = fn;
  useEffect(() => {
    if (!on) return;
    let t, gone = false; const run = () => { clearTimeout(t); if (gone || document.visibilityState !== "visible") return; Promise.resolve(ref.current()).finally(() => { clearTimeout(t); if (!gone) t = setTimeout(run, ms); }); };       // a page that was left meanwhile never asks again
    run(); document.addEventListener("visibilitychange", run); window.addEventListener("online", run);
    return () => { gone = true; clearTimeout(t); document.removeEventListener("visibilitychange", run); window.removeEventListener("online", run); };
  }, [ms, on]);
}

/** Follows a media query, for example the width of the screen. */
export function useMedia(query) {
  const [yes, setYes] = useState(() => window.matchMedia(query).matches);
  useEffect(() => { const m = window.matchMedia(query), f = () => setYes(m.matches); f(); m.addEventListener("change", f); return () => m.removeEventListener("change", f); }, [query]);
  return yes;
}

export function Skeleton({ rows = 3 }) {
  return <div className="skel" aria-busy="true" aria-label="Loading">{Array.from({ length: rows }).map((_, i) => <div key={i} className="skelRow"><span/><span/><span/></div>)}</div>;
}
/** Nothing came from the server: say that, instead of looking empty. */
export const Failed = ({ onRetry }) => <section className="nu card failed" role="alert"><h2>This could not be loaded</h2><p className="dim">The internet or the server is slow right now. Nothing is lost.</p><button type="button" className="b dark" onClick={onRetry}>Try again</button></section>;
export const pct = (a, b) => b ? Math.round(a * 100 / b) : 0;

export const dueText = d => on() ? when(new Date(d), "date", "time") : new Date(d).toLocaleString(loc(), { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });

/* The phone's Back button closes an open sheet instead of leaving the page. */
let sheetDepth = 0;
export function useBackToClose(onClose) {
  const ref = useRef(onClose); ref.current = onClose;
  useEffect(() => {
    sheetDepth++;
    if (!(window.history.state && window.history.state.maatramSheet)) window.history.pushState({ ...(window.history.state || {}), maatramSheet: true }, "");
    const onPop = () => { if (!(window.history.state && window.history.state.maatramSheet)) ref.current(); };
    window.addEventListener("popstate", onPop);
    return () => { window.removeEventListener("popstate", onPop); sheetDepth--;
      setTimeout(() => { if (sheetDepth === 0 && window.history.state && window.history.state.maatramSheet) window.history.back(); }, 60); };
  }, []);
}

/** Puts a file into the downloads of this phone or computer. */
export function saveFile(blob, name) { const a = document.createElement("a"); a.href = URL.createObjectURL(blob); a.download = name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 10000); }
/* Download an Excel file from the server (needs the sign-in, so it is fetched, then saved). */
export async function downloadFile(path, name) {
  busyStart();
  try {
    const token = localStorage.getItem("maatram_token");
    const r = await fetch(API + path, { headers: token ? { Authorization: `Bearer ${token}` } : {} });
    if (!r.ok) { let m = "Could not make the file. Please try again."; try { m = (await r.json()).message || m; } catch { /* not json */ } throw new Error(m); }
    saveFile(await r.blob(), name);
    showTick("File downloaded");
  } finally { busyEnd(); }
}
export function ExcelButton({ path, name, label, className = "btn" }) {
  const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  return <span className="xlWrap"><button type="button" className={`${className} xlBtn`} disabled={busy} onClick={async () => { setBusy(true); setErr(""); try { await downloadFile(path, name); } catch (e) { setErr(e.message); } finally { setBusy(false); } }}>
    <span className="xlIcon" aria-hidden="true">X</span>{busy ? "Preparing..." : label}</button>{err && <small className="formError">{err}</small>}</span>;
}

/* Days as "2026-12-27", the way the server writes them. */
export const localDate = (d = new Date()) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
export const localInput = d => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
const noon = s => new Date(s + "T12:00:00");
export const niceDay = s => on() ? when(noon(s), "day", "date") : noon(s).toLocaleDateString(loc(), { weekday: "short", day: "numeric", month: "short" });
export const addDays = (s, n) => { const d = noon(s); d.setDate(d.getDate() + n); return localDate(d); };
/** Monday = 0. */
export const dowOf = s => (noon(s).getDay() + 6) % 7;
/** Every day something takes, from its first to its last. */
export const daysBetween = (startIso, endIso) => {
  const last = localDate(new Date(endIso || startIso)), out = [localDate(new Date(startIso))];
  while (out[out.length - 1] < last && out.length < 40) out.push(addDays(out[out.length - 1], 1));
  return out;
};

/** A four-point sparkle, centred on x,y. */
export const starPath = (x, y, r) => `M${x} ${y - r}L${x + r * .28} ${y - r * .28}L${x + r} ${y}L${x + r * .28} ${y + r * .28}L${x} ${y + r}L${x - r * .28} ${y + r * .28}L${x - r} ${y}L${x - r * .28} ${y - r * .28}Z`;
