import React, { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { api, post, clock, safeUrl, showTick, useBackToClose, useWhileVisible } from "./shared.jsx";
import { QrImage, ownCode, warmQr } from "./qr.jsx";
import { go } from "./router.jsx";
import { Scanner, signal, useAwake } from "./scanner.jsx";

/* Attendance for students. The in-charge shows one QR; the student scans it with the phone's own camera or in here.
   No camera: type the 4 digits. No internet: show your own QR. */

const HOLD = "maatram_hold", MINE = "maatram_show_mine";
/** The QR was scanned before signing in; the server keeps the place for 20 minutes. */
export function savedHold() { try { const h = JSON.parse(localStorage.getItem(HOLD)); return h && h.until > Date.now() ? h : null; } catch { return null; } }
/** Only when the phone already shares its place with this site. It never asks, and never keeps anybody waiting. */
async function whereNow() {
  try {
    const p = await navigator.permissions?.query({ name: "geolocation" });
    if (p?.state !== "granted") return {};
    const r = v => Math.round(v * 1000) / 1000;
    return await new Promise(done => navigator.geolocation.getCurrentPosition(x => done({ lat: r(x.coords.latitude), lng: r(x.coords.longitude) }), () => done({}), { maximumAge: 600000, timeout: 1500 }));
  } catch { return {}; }
}
const checkIn = async (what, options) => post("/api/student/check-in", { ...what, ...(await whereNow()) }, { within: 15000, quiet: true, ...options });
/** Signed in now: finishes the check-in that was scanned before signing in. */
export async function finishHold() {
  const h = savedHold();
  if (!h) { localStorage.removeItem(HOLD); return null; }
  try { const r = await checkIn({ hold: h.hold }, { within: 60000 }); localStorage.removeItem(HOLD); return r; }
  catch (e) { if (!e.status) return null; localStorage.removeItem(HOLD); return { result: "NO", title: h.title, message: e.message }; }
}

/** Today's volunteering. Kept on the phone too, so the student's own QR opens without internet. */
export function useToday(me, on = true) {
  const key = `maatram_today_${me.id}`;
  const [today, setToday] = useState(() => { try { const t = JSON.parse(localStorage.getItem(key)); return t && Date.now() - t.savedAt < 20 * 36e5 ? t : null; } catch { return null; } });
  const [asked, setAsked] = useState(false);                    // the server has answered (or cannot be reached): the day is known now
  const load = useCallback(async () => {
    try {
      const r = await api("/api/student/today", { quiet: true }), t = { items: r.items, skew: r.now - Date.now(), savedAt: Date.now() };
      localStorage.setItem(key, JSON.stringify(t)); setToday(t); return t;
    } catch { return null; } finally { setAsked(true); }
  }, [key]);
  const open = !!today?.items.some(i => i.status === "ONGOING" && i.mark !== "PRESENT");
  useWhileVisible(load, open ? 45000 : 300000, on);
  const soon = !!today?.items.some(i => ["ONGOING", "ALLOCATED"].includes(i.status) && i.mark !== "PRESENT");
  useEffect(() => { if (soon) warmQr(); }, [soon]);                          // so the QR is on the phone before the internet is needed
  // marked by the in-charge while the student was looking at something else
  const seen = useRef(null);
  useEffect(() => {
    if (!today) return;
    const now = Object.fromEntries(today.items.map(i => [i.id, i.mark]));
    if (seen.current && today.items.some(i => i.mark === "PRESENT" && i.id in seen.current && seen.current[i.id] !== "PRESENT")) showTick("You're present");
    seen.current = now;
  }, [today]);
  return [today, load, asked && !open];                          // nothing may stand in the way while a check-in is open
}

const Tick = () => <svg className="bigTick" viewBox="0 0 96 96" aria-hidden="true"><circle cx="48" cy="48" r="42"/><path d="M29 49.5l13 13 25-28"/></svg>;
const QrIcon = () => <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" strokeWidth="1.9" strokeLinejoin="round" aria-hidden="true"><path d="M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.5v2.5H14zM17.5 17.5H20V20h-2.5zM14 20h1M20 14h-1"/></svg>;

/** The end of every check-in: present, asked, or a clear reason. */
export function Arrived({ r, onDone, done = "Done", load, other }) {
  const [now, setNow] = useState(r);
  useWhileVisible(async () => {                                              // waiting for the in-charge to add me
    const t = load ? await load() : await api("/api/student/today", { quiet: true }).catch(() => null);
    const i = t?.items.find(x => x.id === r.eventId);
    if (i?.mark === "PRESENT") { signal(true); setNow({ ...r, result: "PRESENT", at: i.at }); }
  }, 6000, now.result === "ASKED");
  const ok = now.result === "PRESENT" || now.result === "ALREADY";
  return <div className={`nu full arrived ${ok ? "ok" : now.result === "ASKED" ? "asked" : "no"}`} role="status">
    {ok ? <><Tick/><h1>You're present</h1><p><b>{now.title}</b>{now.at && <><br/>{clock(now.at)}</>}</p></>
      : now.result === "ASKED" ? <><span className="askDots" aria-hidden="true"><i/><i/><i/></span><h1>Your in-charge can add you now</h1><p>You have no seat at <b>{now.title}</b> yet. Your name is on their phone: one tap and you are present. This page changes by itself.</p></>
      : <><h1>Not marked yet</h1><p>{now.title && <><b>{now.title}</b><br/></>}{now.message}</p></>}
    <button type="button" className={`b big ${ok ? "gold" : "light"}`} onClick={onDone}>{done}</button>{other}
  </div>;
}

/** Four boxes, one number: sends itself after the fourth digit. */
function Digits({ busy, onFull }) {
  const [v, setV] = useState(""); const input = useRef(null);
  useEffect(() => { input.current?.focus(); }, []);
  useEffect(() => { if (!busy && v.length === 4) { setV(""); input.current?.focus(); } }, [busy]);
  return <label className="digits"><span className="srOnly">The 4 digits under the QR</span>
    <input ref={input} value={v} inputMode="numeric" autoComplete="off" pattern="[0-9]*" maxLength={4} readOnly={busy}
      onChange={e => { const n = e.target.value.replace(/\D/g, "").slice(0, 4); setV(n); if (n.length === 4) onFull(n); }}/>
    <span className="digitRow" aria-hidden="true">{[0, 1, 2, 3].map(i => <b key={i} className={i === v.length ? "next" : v[i] ? "full" : ""}>{v[i] || ""}</b>)}</span></label>;
}

function MyQr({ item, skew }) {
  const [code, setCode] = useState(null); const qr = item.qr;
  useAwake();
  useEffect(() => {
    if (!qr) return;
    let live = true, t;
    const make = async () => { const now = Date.now() + skew, c = await ownCode(qr, now); if (!live) return; setCode(c); t = setTimeout(make, qr.step - now % qr.step + 50); };
    make(); return () => { live = false; clearTimeout(t); };
  }, [qr?.key, skew]);
  return qr ? <QrImage text={code} label="My attendance QR"/> : <p>Your QR is not ready. Ask your in-charge to tap Present next to your name.</p>;
}

const WAYS = [["scan", "Scan"], ["digits", "4 digits"], ["mine", "My QR"]];
export function CheckInSheet({ item, skew, load, first, onClose }) {
  const phone = useRef(window.matchMedia("(pointer: coarse)").matches).current;
  const [way, setWay] = useState(first || (phone ? "scan" : "digits")); const [busy, setBusy] = useState(false), [err, setErr] = useState(""), [done, setDone] = useState(null);
  useBackToClose(onClose);
  async function send(what) {
    if (busy) return;
    setBusy(true); setErr("");
    try { const r = await checkIn(what); signal(true); setDone(r); load(); }
    catch (e) {
      signal(false);
      if (e.status) setErr(e.message); else { setWay("mine"); setErr("The internet is weak here. Show this QR to your in-charge: it works without internet."); }
    } finally { setBusy(false); }
  }
  useWhileVisible(async () => {                                              // the in-charge scanned my QR
    const i = (await load())?.items.find(x => x.id === item.id);
    if (i?.mark === "PRESENT") { signal(true); setDone({ result: "PRESENT", eventId: i.id, title: i.title, at: i.at }); }
  }, 8000, way === "mine" && !done);
  if (done) return createPortal(<Arrived r={done} load={load} onDone={onClose}/>, document.body);
  return createPortal(<div className={`nu full checkIn way-${way}`} role="dialog" aria-modal="true" aria-label={`Check in: ${item.title}`}>
    <header><div><small>Check in</small><b>{item.title}</b></div><button type="button" className="x" onClick={onClose} aria-label="Close">&#10005;</button></header>
    <div className="ways" role="tablist">{WAYS.map(([k, t]) => <button type="button" role="tab" key={k} aria-selected={way === k} onClick={() => { setWay(k); setErr(""); }}>{t}</button>)}</div>
    <div className="wayBody">
      {way === "scan" && <Scanner busy={busy} hint="Point at the QR your in-charge shows" onCode={t => send({ code: t })}/>}
      {way === "digits" && <div className="wayCard"><h2>Type the 4 digits</h2><p>They are under the QR on your in-charge's phone.</p><Digits busy={busy} onFull={n => send({ digits: n, eventId: item.id })}/></div>}
      {way === "mine" && <div className="wayCard"><h2>Show this to your in-charge</h2><MyQr item={item} skew={skew}/><p>One scan and this page says you are present.</p></div>}
      {busy && <p className="wayNote">Checking you in…</p>}
      {err && !busy && <p className="wayNote" role="alert">{err}</p>}
    </div>
  </div>, document.body);
}

/** What the day looks like for one volunteering. */
function stage(i) {
  if (i.mark === "PRESENT") return i.status === "COMPLETED" && (i.detailsFilled || !i.hasSeat) ? null : "present";
  if (i.status === "ONGOING") return "open";
  if (i.status === "ALLOCATED") return "later";
  return i.hasSeat ? "missed" : null;
}
/** On top of every page on the day itself: the one thing to do now. */
export function TodayCards({ today, load, onOpen }) {
  const [openId, setOpenId] = useState(null), [busy, setBusy] = useState(false), [told, setTold] = useState([]), [first, setFirst] = useState(null);
  const items = (today?.items || []).filter(stage), open = items.find(i => i.id === openId);
  useEffect(() => {                                                          // sent here by a scan that had no internet: straight to the own QR
    const now = items.find(i => stage(i) === "open");
    if (now && sessionStorage.getItem(MINE)) { sessionStorage.removeItem(MINE); setFirst("mine"); setOpenId(now.id); }
  }, [today]);
  async function wasThere(i) {
    setBusy(true);
    try { await post(`/api/student/events/${i.id}/said-there`); setTold(t => [...t, i.id]); load(); }
    catch (e) { showTick(e.message); } finally { setBusy(false); }
  }
  if (!items.length) return null;
  return <div className="nu todayList">{items.slice(0, 3).map(i => {
    const s = stage(i), map = safeUrl(i.locationLink), said = i.saidThere || told.includes(i.id);
    return <section key={i.id} className={`todayCard is-${s}`} aria-label={`Today: ${i.title}`}>
      <div className="tcText">
        <small>{s === "present" ? "You're present" : s === "missed" ? (i.mark === "ABSENT" ? "Marked absent" : "Not marked") : s === "open" ? "Happening now" : `Today at ${clock(i.startAt)}`}</small>
        <h2>{i.title}</h2>
        <p>{s === "later" ? i.home ? "The address is in the app, only for you." : <>Check-in opens at {clock(i.opensAt)}. At the venue you scan one QR, that is all.</>
          : s === "open" ? i.home ? said ? "Your in-charge has been told. Thank you!" : "When you have been with the family, tap once." : <>At the venue? One scan and you are present.</>
          : s === "present" ? <>{i.at && <>Marked at {clock(i.at)}. </>}{i.detailsFilled ? "Your details are filled in. Thank you!" : i.status === "COMPLETED" ? "Tell us what you did. It takes a minute." : "At the end, write what you did."}</>
          : said ? <>Your in-charge has been told and can correct it.</> : <>Were you there? Tell your in-charge with one tap.</>}</p>
      </div>
      <div className="tcDo">
        {s === "open" && i.home && !said && <button type="button" className="b gold big" disabled={busy} onClick={() => wasThere(i)}>The visit is done</button>}
        {s === "open" && !i.home && <button type="button" className="b gold big" onClick={() => { setFirst(null); setOpenId(i.id); }}><QrIcon/>Check in</button>}
        {s === "present" && i.status === "COMPLETED" && <button type="button" className="b gold" onClick={() => onOpen(i.id)}>See my certificate</button>}
        {s === "present" && i.hasSeat && !i.detailsFilled && <button type="button" className="b dark" onClick={() => onOpen(i.id)}>Fill in the details</button>}
        {s === "missed" && !said && <button type="button" className="b dark" disabled={busy} onClick={() => wasThere(i)}>I was there</button>}
        {s === "later" && i.confirm && <button type="button" className="b gold" onClick={() => onOpen(i.id)}>Confirm your seat</button>}
        {(s === "later" || s === "open") && map && <a className="b ghost" href={map} target="_blank" rel="noopener noreferrer">Open the map</a>}
      </div>
    </section>; })}
    {open && today && <CheckInSheet item={open} skew={today.skew} load={load} first={first} onClose={() => setOpenId(null)}/>}
  </div>;
}

/** The page a scanned QR opens: /c/<code>. Signed in: present at once. Not signed in: the scan is kept, sign in, present. */
export function CheckInPage({ code }) {
  const [r, setR] = useState(null);
  async function run() {
    setR(null);
    if (localStorage.getItem("maatram_token")) {
      try { const x = await checkIn({ code }, { stay: true }); signal(true); setR(x); return; }
      catch (e) {
        if (e.status === 403) { setR({ result: "NO", official: !/demo/i.test(e.message), message: /demo/i.test(e.message) ? e.message : "This QR is for students. You are signed in as an official." }); return; }
        if (e.status !== 401) { setR({ result: "NO", again: !e.status, mine: !e.status, message: e.status ? e.message : "No internet here. Show your own QR to your in-charge, it works without internet." }); return; }
        localStorage.removeItem("maatram_token");
      }
    }
    try { localStorage.setItem(HOLD, JSON.stringify(await post("/api/check-in/hold", { code }))); go("/login", { replace: true }); }
    catch (e) { setR({ result: "NO", again: !e.status, message: e.status ? e.message : "No internet here. Try again in a moment, or ask your in-charge to tap Present next to your name." }); }
  }
  useEffect(() => { run(); }, [code]);
  if (!r) return <div className="nu full arrived busy" role="status"><span className="askDots" aria-hidden="true"><i/><i/><i/></span><h1>Checking you in…</h1></div>;
  return <Arrived key={r.result} r={r} other={r.mine && <button type="button" className="b dark" onClick={() => { sessionStorage.setItem(MINE, "1"); go("/", { replace: true }); }}>Show my QR</button>}
    done={r.again ? "Try again" : r.official ? "Open attendance" : "Open my planner"} onDone={() => r.again ? run() : go(r.official ? "/#/attendance" : r.eventId && r.result !== "NO" ? `/#/events/${r.eventId}` : "/", { replace: true })}/>;
}
