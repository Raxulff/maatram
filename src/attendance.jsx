import React, { useCallback, useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { api, post, askConfirm, clock, dayOf, monOf, longDay, safeUrl, shownEmail, snack, ExcelButton, Skeleton, useBackToClose, useWhileVisible } from "./shared.jsx";
import { CountUp } from "./parts.jsx";
import { QrImage } from "./qr.jsx";
import { Scanner, signal, useAwake } from "./scanner.jsx";

/* Attendance for the zone in-charge. Show one QR, or scan a student's QR, or tap Present. One mark is enough. */

/* ---------- no internet at the venue: taps and scans wait on this phone and are sent by themselves later ---------- */
const WAIT = "maatram_waiting";
const waiting = () => { try { return JSON.parse(localStorage.getItem(WAIT)) || []; } catch { return []; } };
const keep = l => { l.length ? localStorage.setItem(WAIT, JSON.stringify(l)) : localStorage.removeItem(WAIT); window.dispatchEvent(new Event("maatram-waiting")); };
const noNet = e => !e.status || e.status >= 502;
const sendLater = x => keep([...waiting().filter(w => !(w.eventId === x.eventId && w.studentId === x.studentId)), x]);
const send = x => post(`/api/staff/events/${x.eventId}/attendance/${x.token ? "scan" : "manual"}`, x.token ? { token: x.token, scannedAt: x.late ? x.at : undefined } : { studentId: x.studentId, status: x.status, at: x.at }, { quiet: true });
let sending = false;
async function sendWaiting(by) {
  if (sending) return;
  sending = true;
  try {
    for (const x of waiting().filter(w => w.by === by)) {
      try { await send({ ...x, late: true }); } catch (e) { if (noNet(e) || e.status === 401) break; snack(`${x.name || "A student"}: ${e.message}`); }
      keep(waiting().filter(w => !(w.eventId === x.eventId && w.studentId === x.studentId && w.at === x.at)));
    }
  } finally { sending = false; }
}
function useWaiting(eventId) {
  const [l, setL] = useState(() => waiting());
  useEffect(() => { const f = () => setL(waiting()); window.addEventListener("maatram-waiting", f); return () => window.removeEventListener("maatram-waiting", f); }, []);
  return l.filter(x => x.eventId === eventId);
}
/* The lists stay for as long as this tab is open, so the page comes back even without internet. */
const memo = k => { try { return JSON.parse(sessionStorage.getItem("att_" + k)); } catch { return null; } };
const remember = (k, v) => { try { sessionStorage.setItem("att_" + k, JSON.stringify(v)); } catch {} };

/** Not present, but says they were there: comes first, one tap settles it. */
const claims = r => r.saidThere && r.status !== "PRESENT" ? 1 : 0;
const nameOf = r => r.name || shownEmail(r.email) || "Student";
const opensAt = e => new Date(new Date(e.startAt).getTime() - 36e5);
const canOpen = e => e.status === "ONGOING" || (e.status === "ALLOCATED" && new Date(e.startAt) - Date.now() < 12 * 36e5);
const isToday = e => new Date(e.startAt).toDateString() === new Date().toDateString();

/* ---------- the big QR ---------- */
/** For a projector. [is it on, switch it]; the switch is missing where the browser cannot do it (iPhone). */
export function useFullScreen() {
  const [on, setOn] = useState(!!document.fullscreenElement);
  useEffect(() => { const f = () => setOn(!!document.fullscreenElement); document.addEventListener("fullscreenchange", f); return () => document.removeEventListener("fullscreenchange", f); }, []);
  const can = document.fullscreenEnabled && window.matchMedia("(min-width: 900px)").matches;
  return [on, can ? () => (document.fullscreenElement ? document.exitFullscreen() : document.documentElement.requestFullscreen()).catch(() => {}) : null];
}
/** foot: buttons under the names, who: whose turn it is (the practice run uses both). pace: how often the names are read again. */
export function ShowQr({ ev, onClose, onAdd, foot, who, pace = 3000 }) {
  const [live, setLive] = useState(null), [codes, setCodes] = useState(null), [off, setOff] = useState(false), [, beat] = useState(0);
  const ref = useRef(null), seen = useRef(null), [isFull, toggleFull] = useFullScreen();
  useAwake(); useBackToClose(onClose);
  const now = () => Date.now() + (ref.current?.skew || 0);
  useWhileVisible(async () => {
    const c = ref.current, left = c ? c.first + c.list.length - Math.floor(now() / c.step) : 0;
    try {
      const l = await api(`/api/staff/events/${ev.id}/attendance/live${left < 45 ? "?codes=true" : ""}`, { quiet: true });
      if (l.codes) { ref.current = { ...l.codes, skew: l.now - Date.now() }; setCodes(ref.current); }
      const ids = l.latest.map(x => x.studentId);
      if (seen.current && ids.some(i => !seen.current.has(i))) signal(true);
      seen.current = new Set([...(seen.current || []), ...ids]); setLive(l); setOff(false);
    } catch { setOff(true); }
  }, pace);
  useEffect(() => { const t = setInterval(() => beat(n => n + 1), 1000); return () => clearInterval(t); }, []);
  const i = codes ? Math.floor(now() / codes.step) - codes.first : -1, code = codes && i < codes.list.length ? codes.list[Math.max(0, i)] : null;
  const digits = codes && codes.digits[Math.floor(now() / codes.digitsStep) - codes.digitsFirst];
  const asks = live?.asks || [];
  async function answer(a, yes) {
    setLive(l => ({ ...l, asks: l.asks.filter(x => x.studentId !== a.studentId), present: l.present + (yes ? 1 : 0) }));
    try { if (yes) { await post(`/api/staff/events/${ev.id}/attendance/manual`, { studentId: a.studentId, status: "PRESENT" }, { quiet: true }); onAdd?.(); } else await api(`/api/staff/events/${ev.id}/attendance/asks/${a.studentId}`, { method: "DELETE", quiet: true }); }
    catch (e) { snack(e.message); }
  }
  return createPortal(<div className="nu full showQr" role="dialog" aria-modal="true" aria-label={`Attendance QR for ${ev.title}`}>
    <header><div>{who}<small>{ev.title}</small><b>{live ? <><span key={live.present} className="pop">{live.present}</span> of {live.seats} present</> : "Getting the QR…"}</b></div>
      <div className="sqTools">{toggleFull && <button type="button" className="b light fullBtn" onClick={toggleFull}>{isFull ? "Smaller" : "Full screen"}</button>}<button type="button" className="x" onClick={onClose} aria-label="Close">&#10005;</button></div></header>
    <div className="sqMain">
      {codes && !code ? <p className="sqOff">No internet for a while, so the QR has stopped. Close this and tap Present in the list. It is sent later by itself.</p>
        : <QrImage quiet={2} text={code && `${window.location.origin}/c/${code}`} label="Students scan this QR"/>}
      <p className="sqSay"><b>Point your phone's camera here</b>{digits && <span>No camera? Type <strong>{digits}</strong> in the app.</span>}</p>
    </div>
    <div className="sqSide" aria-live="polite">
      {live && <div className="sqCount"><b><CountUp value={live.present}/></b><span>{live.present === 1 ? "student is here" : "students are here"}</span><i aria-hidden="true" style={{ "--p": live.seats ? Math.min(1, live.present / live.seats) : 0 }}/><small>{live.seats} have a seat</small></div>}
      {asks.length > 0 && <div className="asks"><small>Came without a seat</small>{asks.map(a => <div className="ask" key={a.studentId}><div><b>{a.name}</b><span>{a.college}</span></div>
        {onAdd && <><button type="button" className="b gold" onClick={() => answer(a, true)}>Add</button><button type="button" className="b light" onClick={() => answer(a, false)}>No</button></>}</div>)}</div>}
      {live?.latest.length > 0 && <ul className="came">{live.latest.map(x => <li key={x.studentId}><i aria-hidden="true">&#10003;</i>{x.name}</li>)}</ul>}
      {off && codes && <p className="sqNote">No internet. The QR still changes by itself; names appear when you are connected again.</p>}
      {foot && <div className="sqFoot">{foot}</div>}
    </div>
  </div>, document.body);
}

/* ---------- scanning the QR on students' phones ---------- */
function ScanStudents({ ev, me, rows, onClose, onMarked }) {
  const [last, setLast] = useState(null), [busy, setBusy] = useState(false), n = (rows || []).filter(r => r.status === "PRESENT").length;
  useBackToClose(onClose);
  async function code(token) {
    const at = Date.now(), say = (ok, text) => { signal(ok); setLast({ ok, text, at }); };
    setBusy(true);
    try {
      const r = await send({ eventId: ev.id, token, at });
      say(true, r.result === "ALREADY" ? `${r.name} is already present` : r.name); onMarked(r.studentId);
    } catch (e) {
      if (!noNet(e)) say(false, e.message);
      else {                                                                  // no internet: check what we can, keep the scan, send it later
        const p = /^me-([a-z0-9]+)-([a-z0-9]+)-([a-z0-9]+)-[a-z2-7]{8}$/.exec(token), who = p && (rows || []).find(r => r.studentId === parseInt(p[2], 36));
        if (!p || parseInt(p[1], 36) !== ev.id || Math.abs(at - parseInt(p[3], 36) * 30000) > 180000) say(false, "This QR is not from this volunteering, or it is an old picture.");
        else if (!who || !who.selected) say(false, "This student has no seat here.");
        else { sendLater({ eventId: ev.id, studentId: who.studentId, name: nameOf(who), status: "PRESENT", token, at, by: me.id }); say(true, nameOf(who)); onMarked(who.studentId); }
      }
    } finally { setBusy(false); }
  }
  return createPortal(<div className="nu full scanAll" role="dialog" aria-modal="true" aria-label="Scan students">
    <header><div><small>Scan the QR on each student's phone</small><b><span key={n} className="pop">{n}</span> present</b></div><button type="button" className="b light" onClick={onClose}>Done</button></header>
    <Scanner busy={busy} hint={last ? null : "They open Check in, then My QR"} onCode={code}>
      {last && <p className={`scanGot ${last.ok ? "ok" : "no"}`} key={last.at} role="status">{last.ok && <i aria-hidden="true">&#10003;</i>}{last.text}</p>}
    </Scanner>
  </div>, document.body);
}

/* ---------- somebody who is not on the list: the same search finds them ---------- */
function NotListed({ ev, q, onAdded }) {
  const [found, setFound] = useState(null), [busy, setBusy] = useState(null);
  useEffect(() => {
    let live = true; const t = setTimeout(() => api(`/api/staff/events/${ev.id}/attendance/find?q=${encodeURIComponent(q)}`, { quiet: true }).then(r => live && setFound(r)).catch(() => live && setFound([])), 250);
    return () => { live = false; clearTimeout(t); };
  }, [q, ev.id]);
  async function add(s) {
    setBusy(s.studentId);
    try { await post(`/api/staff/events/${ev.id}/attendance/manual`, { studentId: s.studentId, status: "PRESENT" }); signal(true); snack(`${s.name} is present`); onAdded(); }
    catch (e) { snack(e.message); } finally { setBusy(null); }
  }
  if (!found?.length) return null;
  return <div className="notListed"><h3>Not on the list</h3><ul className="people">{found.map(s => <li key={s.studentId}><div className="who"><b>{s.name}</b><small>{s.college}{s.phoneEnd && ` · number ends in ${s.phoneEnd}`}</small></div>
    <button type="button" className="b dark" disabled={busy === s.studentId} onClick={() => add(s)}>Present</button></li>)}</ul></div>;
}

/* ---------- one volunteering ---------- */
const FILTERS = [["all", "All"], ["none", "To mark"], ["PRESENT", "Present"], ["ABSENT", "Absent"]];
function OneEvent({ ev, me, onBack, reload }) {
  const [rows, setRows] = useState(() => memo("rows" + ev.id)), [asks, setAsks] = useState([]), [err, setErr] = useState("");
  const [screen, setScreen] = useState(null), find = useRef(null), [filter, setFilter] = useState("all"), [q, setQ] = useState(""), [busy, setBusy] = useState(false);
  const wait = useWaiting(ev.id), mark0 = useRef(null), on = ev.status === "ONGOING", done = ev.status === "COMPLETED";
  const load = useCallback(async () => { const r = await api(`/api/staff/events/${ev.id}/attendance`, { quiet: true }); setRows(r); remember("rows" + ev.id, r); setErr(""); }, [ev.id]);
  const refresh = () => { mark0.current = null; load().catch(() => {}); };
  useWhileVisible(async () => {
    await sendWaiting(me.id);
    try {
      const l = await api(`/api/staff/events/${ev.id}/attendance/live`, { quiet: true }), m = `${l.present} ${l.latest[0]?.studentId} ${l.latest[0]?.at}`;
      setAsks(l.asks); if (m !== mark0.current) { await load(); mark0.current = m; }
      if (l.status !== ev.status) reload();
    } catch (e) { setErr(e.message); }
  }, on ? 6000 : 45000, screen !== "show");
  const late = Object.fromEntries(wait.map(w => [w.studentId, w]));
  const all = (rows || []).map(r => late[r.studentId] ? { ...r, status: late[r.studentId].status, late: true } : r);
  const n = f => all.filter(r => f === "all" || (f === "none" ? !r.status : r.status === f)).length, left = n("none"), here = n("PRESENT");
  const word = q.trim().toLowerCase();
  const list = all.filter(r => (word || filter === "all" || (filter === "none" ? !r.status : r.status === filter)) && (!word || `${nameOf(r)} ${r.college || ""} ${r.phone || ""}`.toLowerCase().includes(word)))
    .sort((a, b) => claims(b) - claims(a));

  async function open(next) {
    if (ev.status === "ALLOCATED") { setBusy(true); try { await post(`/api/staff/events/${ev.id}/attendance/open`); await reload(); } catch (e) { snack(e.message); setBusy(false); return; } setBusy(false); }
    setScreen(next);
  }
  async function mark(r, status) {
    const next = r.status === status ? null : status, x = { eventId: ev.id, studentId: r.studentId, name: nameOf(r), status: next, at: Date.now(), by: me.id };     // the same tap again takes the mark away
    setRows(l => l.map(y => y.studentId === r.studentId ? { ...y, status: next, self: false, farKm: null } : y));
    if (r.late) keep(waiting().filter(w => !(w.eventId === ev.id && w.studentId === r.studentId)));
    try { await send(x); mark0.current = null; if (!next && !r.selected) load(); } catch (e) { if (noNet(e)) sendLater(x); else { snack(e.message); load(); } }
  }
  async function rest(status) {
    setBusy(true);
    try {
      const r = await post(`/api/staff/events/${ev.id}/attendance/rest`, { status }); refresh(); setFilter("all");
      snack(`${r.marked} marked ${status === "PRESENT" ? "present" : "absent"}`, async () => { for (const id of r.studentIds) await send({ eventId: ev.id, studentId: id, status: null, at: Date.now() }).catch(() => {}); refresh(); });
    } catch (e) { snack(e.message); } finally { setBusy(false); }
  }
  async function finish() {
    if (!(await askConfirm(left ? `${left} student${left === 1 ? " is" : "s are"} not marked and will be absent. You can still correct it afterwards.` : "Everybody is marked. The report is made now.", { title: "Finish this volunteering?", confirmText: "Finish" }))) return;
    setBusy(true);
    try { await post(`/api/staff/events/${ev.id}/complete`); await reload(); refresh(); setFilter("all"); window.scrollTo(0, 0); } catch (e) { snack(e.message); } finally { setBusy(false); }
  }
  async function answer(a, yes) {
    setAsks(l => l.filter(x => x.studentId !== a.studentId));
    try { if (yes) { await post(`/api/staff/events/${ev.id}/attendance/manual`, { studentId: a.studentId, status: "PRESENT" }, { quiet: true }); refresh(); } else await api(`/api/staff/events/${ev.id}/attendance/asks/${a.studentId}`, { method: "DELETE", quiet: true }); }
    catch (e) { snack(e.message); }
  }
  const map = safeUrl(ev.locationLink);
  return <div className="nu att">
    <button type="button" className="back" onClick={onBack}>&larr; All volunteering</button>
    <section className={`card attTop ${on ? "on" : ""}`}>
      <div className="attWhat"><small>{on ? "Happening now" : done ? "Finished" : isToday(ev) ? "Today" : longDay(ev.startAt)}</small><h1>{ev.title}</h1>
        <p>{clock(ev.startAt)} to {clock(ev.endAt)} · {ev.venue}{map && <> · <a href={map} target="_blank" rel="noopener noreferrer">Map</a></>}</p></div>
      {(on || done) && <div className="ring" style={{ "--p": all.length ? here / all.length : 0 }} role="img" aria-label={`${here} of ${all.length} present`}>
        <svg viewBox="0 0 80 80" aria-hidden="true"><circle cx="40" cy="40" r="34"/><circle cx="40" cy="40" r="34" className="fill" pathLength="1"/></svg><b>{here}</b><span>of {all.length}</span></div>}
      {!done && (canOpen(ev) ? <div className="attDo"><button type="button" className="b gold big" disabled={busy} onClick={() => open("show")}>Show the QR</button>
          <button type="button" className="b light big" disabled={busy} onClick={() => open("scan")}>Scan a student's QR</button></div>
        : <p className="attWait">Attendance opens by itself on {longDay(ev.startAt)} at {clock(opensAt(ev))}. Below is everybody who has a seat.</p>)}
    </section>
    {done && <section className="card attReport"><h2>The report is ready</h2><p>Who came, who did not, and the count for every college.</p>
      <div><ExcelButton className="btn primary" path={`/api/office/events/${ev.id}/report.xlsx`} name={`maatram-${ev.id}-report.xlsx`} label="Download the report"/><ExcelButton className="btn" path={`/api/office/events/${ev.id}/roster.xlsx`} name={`maatram-${ev.id}-seats.xlsx`} label="Seat list"/></div></section>}
    {wait.length > 0 && <p className="note">{wait.length} mark{wait.length === 1 ? " is" : "s are"} saved on this phone and sent by {wait.length === 1 ? "itself" : "themselves"} when the internet is back.</p>}
    {asks.length > 0 && <section className="card asks"><h2>Came without a seat</h2>{asks.map(a => <div className="ask" key={a.studentId}><div><b>{a.name}</b><span>{a.college}</span></div>
      <button type="button" className="b dark" onClick={() => answer(a, true)}>Add</button><button type="button" className="b ghost" onClick={() => answer(a, false)}>No</button></div>)}</section>}
    <section className="card">
      <div className="attBar">
        {on || done ? <div className="tally" role="tablist">{FILTERS.map(([k, t]) => <button type="button" role="tab" key={k} aria-selected={filter === k && !word} onClick={() => { setFilter(k); setQ(""); }}><b>{n(k)}</b>{t}</button>)}</div> : <h2>{all.length} student{all.length === 1 ? "" : "s"}</h2>}
        {(on || done || all.length > 6) && <input ref={find} className="in" type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Find a name or number" aria-label="Find a name or number"/>}
      </div>
      {rows === null ? (err ? <p className="bad">{err}</p> : <Skeleton/>) : list.length === 0 ? <p className="dim">{word ? "Nobody on the list has this name or number." : all.length ? "Nobody here." : "No student has a seat yet."}</p>
        : <ul className="people">{list.map(r => <li key={r.studentId} className={`is-${(r.status || "none").toLowerCase()}`}>
          <div className="who"><b>{nameOf(r)}</b><small>{r.college}</small>
            {(!r.selected || r.late || r.farKm || (r.status !== "PRESENT" && (r.saidThere || r.phone)) || (done && r.selected && r.status === "PRESENT")) && <span className="tags">
              {!r.selected && <em>No seat</em>}{r.late && <em className="wait">Waiting for internet</em>}{r.farKm && <em className="warn">Scanned {r.farKm} km from the venue</em>}
              {r.saidThere && r.status !== "PRESENT" && <em className="warn">Says they were there</em>}{done && r.selected && r.status === "PRESENT" && <em className={r.details?.filled ? "ok" : ""}>{r.details?.filled ? "Details filled" : "Details not filled"}</em>}
              {r.phone && r.status !== "PRESENT" && <a href={`tel:${r.phone}`}>Call {r.phone}</a>}</span>}</div>
          {(on || done) && <div className="pa" role="group" aria-label={`Mark ${nameOf(r)}`}><button type="button" className="p" aria-pressed={r.status === "PRESENT"} onClick={() => mark(r, "PRESENT")}>Present</button><button type="button" className="a" aria-pressed={r.status === "ABSENT"} onClick={() => mark(r, "ABSENT")}>Absent</button></div>}
        </li>)}</ul>}
      {(on || done) && word.length >= 3 && <NotListed ev={ev} q={word} onAdded={() => { setQ(""); refresh(); }}/>}
      {(on || done) && left > 1 && filter === "none" && !word && <div className="restRow"><span>All {left} at once:</span><button type="button" className="b ghost" disabled={busy} onClick={() => rest("PRESENT")}>Present</button><button type="button" className="b ghost" disabled={busy} onClick={() => rest("ABSENT")}>Absent</button></div>}
      {(on || done) && <div className="attEnd"><button type="button" className="b ghost" onClick={() => find.current.focus()}>Add a student</button>
        {on && <button type="button" className="b dark" disabled={busy || Date.now() < new Date(ev.startAt)} onClick={finish}>Finish</button>}
        {on && <small>Or leave it: it finishes by itself 3 hours after the end.</small>}</div>}
    </section>
    {screen === "show" && <ShowQr ev={ev} onAdd={refresh} onClose={() => { setScreen(null); refresh(); }}/>}
    {screen === "scan" && <ScanStudents ev={ev} me={me} rows={all} onMarked={id => { setRows(l => l.map(y => y.studentId === id ? { ...y, status: "PRESENT" } : y)); mark0.current = null; }} onClose={() => setScreen(null)}/>}
  </div>;
}

/* ---------- all volunteering of the zone: what runs now is first and opens by itself ---------- */
export default function Attendance({ me, sub, go }) {
  const [list, setList] = useState(() => memo("events")), [err, setErr] = useState(""), jumped = useRef(!!sub);
  const load = useCallback(() => api("/api/staff/events", { quiet: true }).then(x => { const l = x.map(r => r.event).filter(e => ["ALLOCATED", "ONGOING", "COMPLETED"].includes(e.status)); setList(l); remember("events", l); setErr(""); }).catch(e => setErr(e.message)), []);
  useWhileVisible(load, 60000);
  const by = f => (a, b) => f * (new Date(a.startAt) - new Date(b.startAt)), of = s => (list || []).filter(e => e.status === s);
  const now = of("ONGOING").sort(by(1)), soon = of("ALLOCATED").sort(by(1)), done = of("COMPLETED").sort(by(-1));
  useEffect(() => { if (list && !jumped.current) { jumped.current = true; if (now.length === 1) go("attendance", String(now[0].id), true); } }, [list]);
  const ev = sub && (list || []).find(e => String(e.id) === String(sub));
  if (ev) return <OneEvent key={ev.id} ev={ev} me={me} reload={load} onBack={() => go("attendance")}/>;
  const group = (title, l) => l.length > 0 && <section><h2>{title}</h2><ul className="evRows">{l.map(e => <li key={e.id}><button type="button" onClick={() => go("attendance", String(e.id))}>
    <span className="date"><b>{dayOf(e.startAt)}</b>{monOf(e.startAt)}</span><span className="what"><b>{e.title}</b><small>{isToday(e) ? "Today, " : ""}{clock(e.startAt)} to {clock(e.endAt)} · {e.venue}</small></span><i aria-hidden="true">&rsaquo;</i></button></li>)}</ul></section>;
  return <div className="nu att"><header className="ph"><h1>Attendance</h1><p>Show one QR at the venue. Students scan it and are present.</p></header>
    {list === null ? (err ? <p className="note bad">{err}</p> : <Skeleton/>) : list.length === 0 ? <section className="card empty"><h2>Nothing to mark yet</h2><p>A volunteering of {me.zone || "your zone"} appears here once its seats are given.</p></section>
      : <>{group("Happening now", now)}{group("Coming up", soon)}{group("Finished in the last 2 weeks", done)}</>}
  </div>;
}
