import React, { useEffect, useRef, useState } from "react";
import { loc, on, shortDay, shortMonth } from "./words/words.js";
import { api } from "./shared.jsx";

/* Pieces that both the student pages and the office pages use. */
export const CAT_ICONS = {
  PHYSICAL_VERIFICATION: "M12 21s-7-5.2-7-11a7 7 0 0 1 14 0c0 5.8-7 11-7 11Zm0-8.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Z",
  TELE_VERIFICATION: "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2Z",
  PALM_SEED: "M12 21v-9m0 0c0-4 3-7 8-7 0 5-3 8-8 7Zm0 3c0-3-2-5-6-5 0 4 2 6 6 5Z",
  SCHOOL_VISIT: "M3 9l9-5 9 5-9 5-9-5Zm4 3v4c0 1.5 2.5 3 5 3s5-1.5 5-3v-4",
  OTHER: "M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.5 6.6 19.5l1.2-6L3.3 9.3l6.1-.7L12 3Z",
};
export const CATEGORIES = [["PHYSICAL_VERIFICATION", "Physical verification"], ["TELE_VERIFICATION", "Tele verification"], ["PALM_SEED", "Palm seed plantation"], ["SCHOOL_VISIT", "School visit"], ["SPOC", "SPOC"], ["OTHER", "Other volunteering"]];
export const EAGER = [["LOW", "Low"], ["MEDIUM", "Medium"], ["HIGH", "High"]];
export const STATUS_TEXT = { DRAFT: "Draft", PUBLISHED: "Open", APPLICATIONS_CLOSED: "Closed", ALLOCATED: "Seats given", ONGOING: "Happening now", COMPLETED: "Finished" };
/* ---------- shared building blocks ---------- */
const HERO_ART = {
  ticket: <g className="artInner"><rect x="14" y="22" width="92" height="50" rx="10" fill="#ffd45a"/><path d="M14 47a7 7 0 0 0 0-0" /><circle cx="14" cy="47" r="8" fill="#1c150a"/><circle cx="106" cy="47" r="8" fill="#1c150a"/>
    <path d="M70 26v42" stroke="#1c150a" strokeWidth="2" strokeDasharray="4 4"/><path d="M26 38h34M26 48h26M26 58h20" stroke="#1c150a" strokeWidth="4" strokeLinecap="round"/><path d="M80 40l4 8 9 1-7 6 2 9-8-5-8 5 2-9-7-6 9-1z" fill="#1c150a"/></g>,
  shield: <g className="artInner"><path d="M60 10l38 14v24c0 22-16 36-38 44-22-8-38-22-38-44V24z" fill="#ffd45a"/><path d="M60 18l30 11v19c0 17-12 29-30 36z" fill="#f0a800"/>
    <path d="M43 50l12 12 24-26" stroke="#1c150a" strokeWidth="7" fill="none" strokeLinecap="round" strokeLinejoin="round"/></g>,
  people: <g className="artInner"><circle cx="40" cy="38" r="13" fill="#ffd45a"/><path d="M18 80c2-16 12-24 22-24s20 8 22 24z" fill="#ffd45a"/><circle cx="80" cy="34" r="15" fill="#f0a800"/><path d="M56 80c2-18 13-27 24-27s22 9 24 27z" fill="#f0a800"/></g>,
};
export function HeroArt({ kind }) {
  return <div className={`heroArt ha-${kind}`} aria-hidden="true">
    <span className="capGlow"/>
    <svg viewBox="0 0 120 96" width="120" height="96">{HERO_ART[kind]}</svg>
    {Array.from({ length: 7 }).map((_, i) => <i key={i} className={`gc g${i}`}/>)}
    {Array.from({ length: 5 }).map((_, i) => <b key={i} className={`spark k${i}`}/>)}
  </div>;
}
export function PageHead({ kicker, title, sub, children, art }) {
  return <header className={`pageHead ${art ? "hasArt" : ""}`}>
    {art && <HeroArt kind={art}/>}
    <div className="phText"><p className="phKicker">{kicker}</p><h2>{title}</h2>{sub && <p className="phSub">{sub}</p>}</div>
    {children && <div className="phSide">{children}</div>}
  </header>;
}
/** Counts up once. It writes the number itself, so nothing else on the page is drawn again. */
export function CountUp({ value }) {
  const el = useRef(null), from = useRef(0);
  useEffect(() => {
    const target = Number(value) || 0, start = from.current, t0 = performance.now(); let raf;
    const step = t => { const k = Math.min(1, (t - t0) / 600), v = Math.round(start + (target - start) * (1 - Math.pow(1 - k, 3)));
      if (el.current) el.current.textContent = v; if (k < 1) raf = requestAnimationFrame(step); else from.current = target; };
    raf = requestAnimationFrame(step); return () => cancelAnimationFrame(raf);
  }, [value]);
  return <bdi ref={el}>{Number(value) || 0}</bdi>;
}
export function Kpi({ label, value, hint, tone = "", onClick }) {
  const Tag = onClick ? "button" : "div";
  return <Tag type={onClick ? "button" : undefined} className={`kpi ${tone} ${onClick ? "click" : ""}`} onClick={onClick}>
    <strong>{typeof value === "number" ? <CountUp value={value}/> : (value ?? 0)}</strong><span>{label}</span>{hint && <small>{hint}</small>}{onClick && <i className="kpiGo" aria-hidden="true">&rarr;</i>}
  </Tag>;
}
/* Small line icons, the same everywhere (emoji look different on every phone). */
const LINES = {
  clock: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18ZM12 7.5V12l3 1.8",
  pin: "M12 21s-6.5-5.3-6.5-10.8a6.5 6.5 0 0 1 13 0C18.5 15.7 12 21 12 21ZM12 12.6a2.4 2.4 0 1 0 0-4.8 2.4 2.4 0 0 0 0 4.8Z",
  way: "M4.5 18.5v-5a3 3 0 0 1 3-3h9a3 3 0 0 1 3 3v5M5 16.5h14M6.6 10.5 8 6.8a2 2 0 0 1 1.9-1.3h4.2A2 2 0 0 1 16 6.8l1.4 3.7M8 13.5h.01M16 13.5h.01",
  end: "M7 3.5h10M7 20.5h10M8 3.5v3.2c0 2.3 4 3.2 4 5.3 0-2.1 4-3 4-5.3V3.5M8 20.5v-3.2c0-2.3 4-3.2 4-5.3 0 2.1 4 3 4 5.3v3.2",
  lock: "M7 11h10a1.5 1.5 0 0 1 1.5 1.5v6A1.5 1.5 0 0 1 17 20H7a1.5 1.5 0 0 1-1.5-1.5v-6A1.5 1.5 0 0 1 7 11ZM8.5 11V8a3.5 3.5 0 0 1 7 0v3",
  bolt: "M13 3 5.5 13.5H12L11 21l7.5-10.5H12L13 3Z",
  star: "M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.5 6.6 19.5l1.2-6L3.3 9.3l6.1-.7L12 3Z",
  people: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Zm-6.5 9a6.5 6.5 0 0 1 13 0M16 4.3a3.5 3.5 0 0 1 0 6.4M17.5 14.2A6.5 6.5 0 0 1 21.5 20",
  calendar: "M8 3v3M16 3v3M4 9h16M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1Z",
  medal: "M8.5 13.5 7 21l5-2.6L17 21l-1.5-7.5M12 14.5a5.75 5.75 0 1 0 0-11.5 5.75 5.75 0 0 0 0 11.5Z",
  share: "M8 12h.01M12 3v12M7.5 7.5 12 3l4.5 4.5M5 13v6a1.5 1.5 0 0 0 1.5 1.5h11A1.5 1.5 0 0 0 19 19v-6",
  chat: "M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Z",
  info: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18ZM12 11v5M12 8h.01",
};
export const Ico = ({ n }) => <svg className="ico" viewBox="0 0 24 24" aria-hidden="true"><path d={LINES[n]}/></svg>;
/** The day as a small calendar leaf. */
export const DateTile = ({ iso }) => { const d = new Date(iso);
  return <span className="dt"><small>{on() ? shortDay(d) : d.toLocaleDateString(loc(), { weekday: "short" })}</small><b>{d.getDate()}</b><small>{on() ? shortMonth(d) : d.toLocaleDateString(loc(), { month: "short" })}</small></span>; };
/** Where something stands, in one word or two. tone: gold, green, amber, red, grey, live. */
export const Pill = ({ tone, children }) => <span className={`pill p-${tone}`}>{tone === "live" && <i aria-hidden="true"/>}{children}</span>;
/** Its day is over and nobody ever got a seat. */
export const notHeld = ev => ["DRAFT", "PUBLISHED", "APPLICATIONS_CLOSED"].includes(ev.status) && new Date(ev.endAt || ev.startAt) < new Date();
export const seats = n => `${n} ${n === 1 ? "seat" : "seats"}`;
/** "in 2 days", "in 5 hours", "in 12 minutes". */
export function inTime(iso) {
  const min = Math.max(1, Math.round((new Date(iso) - Date.now()) / 6e4)), h = Math.floor(min / 60), say = (n, w) => `in ${n} ${w}${n === 1 ? "" : "s"}`;
  return h >= 36 ? say(Math.round(h / 24), "day") : h > 1 ? say(h, "hour") : say(min, "minute");
}
export const TickMark = () => <svg className="tickSvg" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.2 4.2L19 7"/></svg>;
export const eagerName = k => (EAGER.find(x => x[0] === k) || ["", "Medium"])[1];
/* Credits are whole numbers here: a seat costs 100. */
export const whole = c => Math.round(c * 100);
export const signed = v => v > 0 ? `+${v}` : v < 0 ? `\u2212${Math.abs(v)}` : "0";
export const creditText = c => { const v = whole(c); return v < 0 ? `\u2212${Math.abs(v)}` : `${v}`; };
const num = v => v < 0 ? `\u2212${Math.abs(v)}` : String(v ?? 0), times = n => n === 1 ? "once" : `${n} times`;
/** "Why did I get this seat?" Said to the student, with the numbers of the moment the seats were given (see SeatReason on the server). */
export function whyMe(w, seat) {
  const c = num(w.credits), e = num(w.edge), before = w.asked > 0 ? `Before this you said yes ${times(w.asked)} and had ${w.seats === 0 ? "no seat" : seats(w.seats)}${w.missed > 0 ? `, and ${times(w.missed)} you did not come` : ""}.` : "You are new here, so you started with 0 credits.";
  switch (w.by) {
    case "ROOM": return ["There was a seat for everybody who said yes."];
    case "MOVED": return ["Somebody gave a seat back, and you were next in line."];
    case "FIRST": return ["A seat was free, and you were the first to say yes."];
    case "ADDED": return ["Your zone in-charge gave you this seat."];
    case "CREDITS": return seat ? [`You had ${c} credits, more than those who are waiting.`, before] : [`You had ${c} credits. The last seat went to somebody with ${e}.`, `${before} This yes earned you credits, so your turn comes sooner.`];
    case "POINTS": return seat ? [`Others had the same credits as you. You have more volunteering points (${w.points}), so you went first.`, before] : [`You had the same credits as the last student with a seat, who has more volunteering points: ${e}, and you have ${w.points}.`, "This yes earned you credits, so your turn comes sooner."];
    case "DRAW": return seat ? ["You and others were exactly level, so a draw decided. It was you!", before] : ["You and others were exactly level, so a draw decided. This time it was not you.", "This yes earned you credits, so your turn comes sooner."];
    case "EXPERIENCE": return seat ? [`Here the most experienced students go first, and you have ${w.points} volunteering points.`] : [`Here the most experienced students go first. The last seat went to somebody with ${e} points, and you have ${w.points}.`];
    case "WISH": return seat ? ["You had the same points as others, and you wanted it more."] : ["You had the same points as others, and they wanted it more."];
    case "EARLIER": return seat ? ["You had the same points as others, and you said yes earlier."] : ["You had the same points as others, and they said yes earlier."];
    default: return null;
  }
}
/** The same for the office, short enough for a list. */
export function whyThem(w, seat) {
  const c = num(w.credits), e = num(w.edge);
  switch (w.by) {
    case "ROOM": return "Seats for everybody";
    case "MOVED": return "Moved up from the waiting list";
    case "FIRST": return "First to take a free seat";
    case "ADDED": return "Added by hand";
    case "CREDITS": return seat ? `${c} credits, more than those waiting` : `${c} credits, the last seat went to ${e}`;
    case "POINTS": return seat ? `Same credits, more points (${w.points})` : `Same credits, fewer points (${w.points}, not ${e})`;
    case "DRAW": return seat ? "Exactly level, won the draw" : "Exactly level, lost the draw";
    case "EXPERIENCE": return seat ? `${w.points} volunteering points` : `${w.points} points, the last seat went to ${e}`;
    case "WISH": return seat ? "Same points, wanted it more" : "Same points, others wanted it more";
    case "EARLIER": return seat ? "Same points, said yes earlier" : "Same points, others said yes earlier";
    default: return "";
  }
}
export const creditTone = c => c > 0 ? "up" : c < 0 ? "down" : "level";
/* ---------- year-wise previous work (physical verification by place, tele-verification calls) ---------- */
const YEARLY = ["PHYSICAL_VERIFICATION", "TELE_VERIFICATION"];
export const contribMeta = c => [c.kind === "OUTSIDE" ? "Outside Maatram" : (CATEGORIES.find(x => x[0] === c.category) || [0, "Other"])[1], c.year ? String(c.year) : c.date, c.place,
  c.count ? `${c.count} ${c.category === "TELE_VERIFICATION" ? (c.count === 1 ? "call" : "calls") : (c.count === 1 ? "verification" : "verifications")}` : null,
  c.period, c.description].filter(Boolean).join(" · ");
export function YearSummary({ list }) {
  const by = {};
  for (const c of list) {
    if (!c.year || !YEARLY.includes(c.category) || c.status === "REJECTED") continue;
    const y = by[c.year] || (by[c.year] = { pv: 0, places: 0, calls: 0 });
    if (c.category === "PHYSICAL_VERIFICATION") { y.pv += c.count || 0; y.places++; } else y.calls += c.count || 0;
  }
  const years = Object.keys(by).filter(y => by[y].pv > 0 || by[y].calls > 0).sort();   // only years with something to count
  if (!years.length) return null;
  return <div className="yrSummary">{years.map(y => <div key={y}><b>{y}</b>
    <span>{by[y].pv} physical verification{by[y].pv === 1 ? "" : "s"}</span><span>{by[y].calls} tele call{by[y].calls === 1 ? "" : "s"}</span></div>)}</div>;
}
/* Delete my account (everyone except the office). Type DELETE to confirm. */
export function DeleteAccount({ role }) {
  const [open, setOpen] = useState(false); const [typed, setTyped] = useState(""); const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  if (role === "MODERATOR") return null;
  async function go() {
    setBusy(true); setErr("");
    try { await api("/api/me/delete", { method: "POST", body: JSON.stringify({ confirm: typed.trim() }) }); localStorage.removeItem("maatram_token"); window.location.href = role === "STUDENT" ? "/login" : "/admin"; }
    catch (e) { setErr(e.message); setBusy(false); }
  }
  return <div className="dangerZone">
    <h3 className="subhead">Delete account</h3>
    {!open ? <><p className="muted">Your name, phone and sign-in are removed for good. {role === "STUDENT" ? "Any seat you hold goes to the next student." : "Your students will no longer see you as their contact."}</p>
      <button type="button" className="btn danger" onClick={() => setOpen(true)}>Delete my account</button></>
    : <><p>This cannot be undone. Type <b>DELETE</b> to confirm.</p>
      <input value={typed} onChange={e => setTyped(e.target.value)} autoFocus aria-label="Type DELETE to confirm"/>
      {err && <p className="formError">{err}</p>}
      <div className="reasonBtns"><button type="button" className="btn" onClick={() => { setOpen(false); setTyped(""); }}>Cancel</button>
        <button type="button" className="btn danger" disabled={busy || typed.trim() !== "DELETE"} onClick={go}>{busy ? "Deleting..." : "Delete for good"}</button></div></>}
  </div>;
}
export function Badge({ tone = "neutral", children }) { return <span className={`badge ${tone}`}>{children}</span>; }
