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
export function CountUp({ value, comma }) {
  const el = useRef(null), from = useRef(0);
  useEffect(() => {
    const target = Number(value) || 0, start = from.current, t0 = performance.now(); let raf;
    const step = t => { const k = Math.min(1, (t - t0) / 600), v = Math.round(start + (target - start) * (1 - Math.pow(1 - k, 3)));
      if (el.current) el.current.textContent = comma ? v.toLocaleString("en-IN") : v; if (k < 1) raf = requestAnimationFrame(step); else from.current = target; };
    raf = requestAnimationFrame(step); return () => cancelAnimationFrame(raf);
  }, [value]);
  return <bdi ref={el}>{comma ? (Number(value) || 0).toLocaleString("en-IN") : Number(value) || 0}</bdi>;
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
  seat: "M7 11V5.5A1.5 1.5 0 0 1 8.5 4h7A1.5 1.5 0 0 1 17 5.5V11M5 11.5A1.5 1.5 0 0 1 6.5 10 1.5 1.5 0 0 1 8 11.5V14h8v-2.5a1.5 1.5 0 0 1 3 0V17H5v-5.5ZM7 17v3M17 17v3",
  next: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM2.7 20a6.3 6.3 0 0 1 12.6 0M17.5 8.5 21 12l-3.5 3.5",
  office: "M4 20V8l8-4 8 4v12M4 20h16M9.5 20v-5h5v5M8.5 10.5h.01M12 10.5h.01M15.5 10.5h.01",
  shield: "M9 12.5l2.2 2.2L15.5 10M12 3l7 3v5c0 4.5-3 8.2-7 10-4-1.8-7-5.5-7-10V6l7-3Z",
  phone: "M8.5 3h7A1.5 1.5 0 0 1 17 4.5v15a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 19.5v-15A1.5 1.5 0 0 1 8.5 3ZM11 18h2",
  spark: "M11 3.5l1.9 5.2a2 2 0 0 0 1.200 1.200l5.200 1.900-5.200 1.900a2 2 0 0 0-1.200 1.200L11 20.100l-1.900-5.200a2 2 0 0 0-1.200-1.200L2.700 11.800l5.200-1.900a2 2 0 0 0 1.200-1.200L11 3.500ZM19 2.800v4.400M16.800 5h4.400",
  up: "M12 19V5.500M6 11.500l6-6 6 6",
  cap: "M3 9.5 12 5l9 4.5-9 4.5-9-4.5ZM7 11.8V16c0 1.4 2.4 2.7 5 2.7s5-1.3 5-2.7v-4.2M21 9.5V15",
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
/* ---------- the count: how often somebody was at a volunteering. The lowest goes first, so everybody goes once before anybody goes twice ---------- */
export const times = n => n === 1 ? "1 time" : `${n} times`;
/** The same inside a sentence. */
export const often = n => n === 1 ? "once" : `${n} times`;
export const points = n => n === 1 ? "1 point" : `${n} points`;
/** The count in a list. */
export const Count = ({ n }) => <span className={`times ${n ? "" : "none"}`} title="Was there">{times(n)}</span>;
const TURN = { ZONE: ["the zones take turns", "zone"], COLLEGE: ["the colleges take turns", "college"], YEAR: ["the years take turns", "year"] };
/** "Why did I get this seat?" Said to the student, with the numbers of the moment the seats were given (see SeatReason on the server): what decided, and what else to know. */
export function whyMe(w, seat) {
  const c = w.count, e = w.edge, same = c == null ? "You and others were level." : "You and others had the same count.", once = "Everybody goes once before anybody goes twice.";
  switch (w.by) {
    case "ROOM": return ["There was a seat for everybody who said yes."];
    case "FULL": return ["Everybody who had a seat is coming, so none was free."];
    case "LEFT": return ["You had a seat not long ago, but there was still room after all the others."];
    case "MOVED": return ["Somebody gave a seat back, and you were next in line."];
    case "FIRST": return ["A seat was free, and you were the first to say yes."];
    case "ADDED": return ["Your zone in-charge gave you this seat."];
    case "COUNT": return seat ? [c ? `You were there ${often(c)}. Those who are waiting were there more often.` : "You had not been to a volunteering yet, so it was your turn.", once] : [e ? `You were there ${often(c)}. The last seat went to somebody who was there ${often(e)}.` : `You were there ${often(c)} already. The last seat went to somebody who had not been yet.`, once];
    case "MISSED": return seat ? ["You and others had the same count, and they had missed a seat."] : ["You had a seat before and did not come. So with the same count the others went first.", "Come the next time, and it is forgotten."];
    case "REST": return seat ? ["You were not there the last time, so you went before those who were."] : ["You had a seat not long ago, so this time the others went first."];
    case "CREDITS": return seat ? ["You had waited longer than the others."] : ["The last seat went to somebody who had waited longer."];              // the rule until 26 December 2026
    case "ZONE": case "COLLEGE": case "YEAR": { const [t, one] = TURN[w.by]; return [seat ? `${same} Then ${t}, and it was the turn of your ${one}.` : `${same} Then ${t}, and this time it was the turn of another ${one}.`]; }
    case "POINTS": return [seat ? `${same} You have more points (${w.points}), so you went first.` : `${same} The last seat went to somebody with more points: ${e}, and you have ${w.points}.`];
    case "NAME": return [seat ? "You and others were exactly level, so it went from A to Z." : "You and others were exactly level, so it went from A to Z, and the seats ended before you."];
    case "NEAR": return seat ? ["You live nearest to this home."] : ["Somebody who lives nearer goes there."];
    case "DRAW": return seat ? ["You and others were exactly level, so a draw decided. It was you!"] : ["You and others were exactly level, so a draw decided. This time it was not you."];
    case "EXPERIENCE": return seat ? [`Here the most experienced students go first, and you have ${points(w.points)}.`] : [`Here the most experienced students go first. The last seat went to somebody with ${points(e)}, and you have ${w.points}.`];
    case "WISH": return seat ? ["You had the same points as others, and you wanted it more."] : ["You had the same points as others, and they wanted it more."];
    case "EARLIER": return seat ? ["You had the same points as others, and you said yes earlier."] : ["You had the same points as others, and they said yes earlier."];
    default: return null;
  }
}
/** The same for the office, short enough for a list. */
export function whyThem(w, seat) {
  const c = w.count, e = w.edge, same = c == null ? "Level so far" : "Same count";
  switch (w.by) {
    case "ROOM": return "Seats for everybody";
    case "FULL": return "All seats were confirmed already";
    case "LEFT": return "Was there last time, but a seat was still free";
    case "MOVED": return "Moved up from the waiting list";
    case "FIRST": return "First to take a free seat";
    case "ADDED": return "Added by hand";
    case "COUNT": return seat ? c ? `Was there ${often(c)}, those waiting more often` : "Has not been there yet, so goes first" : e ? `Was there ${often(c)}, the others only ${often(e)}` : `Was there ${often(c)}, the others have not been yet`;
    case "MISSED": return seat ? "Same count, and the others missed a seat" : "Same count, but missed a seat before";
    case "REST": return seat ? "Was not there last time" : "Was there last time, so the others go first";
    case "CREDITS": return seat ? "Had waited longer" : "Others had waited longer";
    case "ZONE": return seat ? `${same}, the turn of this zone` : `${same}, the turn of another zone`;
    case "COLLEGE": return seat ? `${same}, the turn of this college` : `${same}, the turn of another college`;
    case "YEAR": return seat ? `${same}, the turn of this year` : `${same}, the turn of another year`;
    case "POINTS": return seat ? `${same}, more points (${w.points})` : `${same}, fewer points (${w.points}, not ${e})`;
    case "NAME": return seat ? "Exactly level, from A to Z" : "Exactly level, later from A to Z";
    case "NEAR": return seat ? "Lives nearest" : "Somebody lives nearer";
    case "DRAW": return seat ? "Exactly level, won the draw" : "Exactly level, lost the draw";
    case "EXPERIENCE": return seat ? points(w.points) : `${points(w.points)}, the last seat went to ${e}`;
    case "WISH": return seat ? "Same points, wanted it more" : "Same points, others wanted it more";
    case "EARLIER": return seat ? "Same points, said yes earlier" : "Same points, others said yes earlier";
    default: return "";
  }
}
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
