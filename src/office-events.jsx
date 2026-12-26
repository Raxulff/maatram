import React, { Suspense, lazy, useEffect, useRef, useState } from "react";
import { api, Failed, fresh, last, post, askConfirm, askText, clock, dueText, ExcelButton, localInput, longDay, Notice, safeUrl, showTick, shownEmail, Skeleton, snack, useWhileVisible } from "./shared.jsx";
import { Count, DateTile, eagerName, Ico, inTime, notHeld, often, Pill, seats, STATUS_TEXT, whyThem } from "./parts.jsx";
import { coordsFromLink } from "./places.js";

/* Volunteering for the office and the zone in-charges: a short list, and one page for each. The page says first what to do next. */
const AllCertificates = lazy(() => import("./certificate.jsx").then(m => ({ default: m.AllCertificates })));
const PlannerPanel = lazy(() => import("./planner.jsx").then(m => ({ default: m.PlannerPanel })));
const TONE = { DRAFT: "grey", PUBLISHED: "gold", APPLICATIONS_CLOSED: "amber", ALLOCATED: "green", ONGOING: "live", COMPLETED: "grey" };
const over = ev => ev.status === "COMPLETED", running = ev => ev.status === "ONGOING" || over(ev), given = ev => ev.status === "ALLOCATED" || running(ev);
const students = n => `${n} ${n === 1 ? "student" : "students"}`;
const Where = ({ ev }) => notHeld(ev) ? <Pill tone="grey">Not held</Pill> : <Pill tone={TONE[ev.status]}>{STATUS_TEXT[ev.status]}</Pill>;
/** The one number that matters now. */
function sum(ev) {
  if (notHeld(ev)) return ev.yes ? `${ev.yes} said yes, but no seats were given` : "Nobody had said yes";
  if (ev.status === "DRAFT") return "Not published yet";
  if (ev.status === "PUBLISHED") return `${ev.yes} yes for ${seats(ev.capacity)}, closes ${inTime(ev.applyDeadline)}`;
  if (ev.status === "APPLICATIONS_CLOSED") return `${ev.yes} yes for ${seats(ev.capacity)}`;
  if (ev.status === "ALLOCATED") return ev.openSeats > 0 ? `${ev.openSeats} of ${seats(ev.capacity)} free` : `${ev.confirmed} of ${ev.seated} confirmed`;
  return `${ev.present} of ${ev.seated} ${over(ev) ? "came" : "present"}`;
}

export default function OfficeVolunteering({ me, sub, go }) {
  const [events, setEvents] = useState(() => last("/api/office/events")), [free, setFree] = useState(() => last("/api/office/events/free") || {}), [notice, setNotice] = useState("");       // free: how many more students could come, per volunteering
  const [q, setQ] = useState(""), [past, setPast] = useState(false), [id, page] = (sub || "").split("/");
  const [failed, setFailed] = useState(false), counted = useRef(0);
  async function refresh() {
    if (Date.now() - counted.current > 3e5) { counted.current = Date.now(); fresh("/api/office/events/free", { quiet: true }).then(setFree).catch(() => {}); }        // counting who is free is more work for the server
    try { const l = await fresh("/api/office/events", { quiet: !!events }); setEvents(l); setFailed(false); return l; } catch { setFailed(true); }
  }
  const load = () => { counted.current = 0; return refresh(); };
  useWhileVisible(refresh, 60000);
  const ev = events?.find(e => String(e.id) === id), lost = events && sub && sub !== "new" && !ev;
  useEffect(() => { if (lost) { setNotice("That volunteering was deleted or belongs to another zone."); go("events", null, true); } }, [lost]);
  if (sub === "new") return <EventForm key="new" me={me} onBack={() => go("events")} onSaved={async (e, text) => { await load(); go("events", String(e.id), true); snack(text); }}/>;
  if (ev && page === "edit" && !running(ev)) return <EventForm key={ev.id} me={me} ev={ev} onBack={() => go("events", id)} onSaved={async (e, text) => { await load(); go("events", id, true); snack(text); }}/>;
  if (ev) return <One key={ev.id} ev={ev} more={free[ev.id]} reload={load} go={go}/>;

  const word = q.trim().toLowerCase(), all = events || [], old = e => over(e) || notHeld(e), done = all.filter(old).length, at = e => new Date(e.startAt).getTime() || 0;
  const shown = all.filter(e => old(e) === past && (!word || `${e.title} ${e.privateVisit ? "home visit" : e.venue} ${e.zone || ""} ${STATUS_TEXT[e.status]}`.toLowerCase().includes(word))).sort((a, b) => past ? at(b) - at(a) : at(a) - at(b));
  return <div className="nu ofList">
    <header className="ph"><div><h1>Volunteering</h1><p>Plan it and publish it. Seats, reminders and the report follow by themselves.</p></div><div className="do"><button type="button" className="b light big" onClick={() => go("practice")}>Show how it works</button><button type="button" className="b gold big" onClick={() => go("events", "new")}>+ New volunteering</button></div></header>
    <Notice text={notice} onClose={() => setNotice("")}/>
    {failed && events && <p className="note" role="status">This is what we knew last time. It updates by itself when the internet is back.</p>}
    {events === null ? (failed ? <Failed onRetry={load}/> : <Skeleton rows={5}/>) : <>
      <div className="listBar"><div className="seg" role="tablist"><button type="button" role="tab" aria-selected={!past} onClick={() => setPast(false)}>Upcoming <b>{all.length - done}</b></button><button type="button" role="tab" aria-selected={past} onClick={() => setPast(true)}>History <b>{done}</b></button></div>
        {all.length > 6 && <input className="in" type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Find by name, place or zone" aria-label="Find by name, place or zone"/>}</div>
      {!shown.length ? <section className="card empty"><h2>{word ? "Nothing matches" : past ? "Nothing finished yet" : "Nothing planned yet"}</h2><p>{word ? "Try a shorter word." : past ? "Finished volunteering shows up here with who came." : "Press “New volunteering” to plan the next one."}</p></section>
        : <ul className="vtList">{shown.map(e => <li key={e.id}><button type="button" className={`vt o-${TONE[e.status]}`} onClick={() => go("events", String(e.id))}><DateTile iso={e.startAt}/>
          <span className="vtMain"><span className="vtTop"><b>{e.title}</b><Where ev={e}/></span>
            <span className="vtFacts"><span><Ico n="clock"/>{clock(e.startAt)}</span><span><Ico n={e.privateVisit ? "lock" : "pin"}/>{e.privateVisit ? "Home visit, private address" : e.venue}</span>{e.zone && <span><Ico n="people"/>{e.zone}</span>}</span>
            <span className="vtSum">{sum(e)}{free[e.id]?.free > 0 && free[e.id].yes < e.capacity && <em>{free[e.id].free} more are free that day</em>}</span></span><i className="go" aria-hidden="true">&rsaquo;</i></button></li>)}</ul>}</>}
  </div>;
}

/* ---------- one volunteering ---------- */
function One({ ev, more, reload, go }) {
  const [tab, setTab] = useState(over(ev) ? "came" : "students"), [busy, setBusy] = useState(false), [round, setRound] = useState(0);
  const url = `/api/office/events/${ev.id}`, map = safeUrl(ev.locationLink), attend = () => go("attendance", String(ev.id));
  async function run(fn) { if (busy) return; setBusy(true); try { await fn(); await reload(); setRound(r => r + 1); } catch (e) { snack(e.message); } finally { setBusy(false); } }
  async function reopen() {
    const until = reopenUntil(ev);
    if (!(await askConfirm(`Students can say yes until ${dueText(until)}. Everybody who can come is told, and every answer so far stays.`, { title: `Open ${ev.title} again?`, confirmText: "Open it again" }))) return;
    run(async () => { await post(url + "/reopen", { until }); showTick("Open again"); });
  }
  const publish = () => run(async () => { await post(url + "/publish"); showTick("Published"); });
  async function giveSeats() {
    const text = ev.privateVisit ? `${students(ev.yes)} said yes. Whoever lives nearest is asked first and has an hour to answer.` : ev.status === "PUBLISHED" ? `${ev.yes} said yes for ${seats(ev.capacity)}. After this nobody else can say yes. Or leave it: the seats are given by themselves after ${dueText(ev.applyDeadline)}.`
      : ev.status === "ALLOCATED" ? "Confirmed seats stay. The other seats are given again in the order you chose." : `${ev.yes} said yes for ${seats(ev.capacity)}.`;
    if (ev.status !== "APPLICATIONS_CLOSED" && !(await askConfirm(text, { title: ev.privateVisit ? "Ask the nearest now?" : ev.status === "ALLOCATED" ? "Give the seats again?" : "Give the seats now?", confirmText: ev.privateVisit ? "Ask" : "Give the seats" }))) return;
    run(async () => { const r = await post(url + "/run-allocation"); snack(!r.firstRun && !r.changed ? "Nothing changed: the seats were already right." : `${students(r.selected + r.manualSelected)} ${r.selected + r.manualSelected === 1 ? "has" : "have"} a seat, ${r.waitlisted} waiting.`); });
  }
  async function remove() {
    if (!(await askConfirm(ev.status === "DRAFT" ? "The draft is deleted for good." : "Everyone who said yes is told that it is cancelled. This cannot be undone.", { title: `Delete ${ev.title}?`, confirmText: "Delete", danger: true }))) return;
    try { await api(url, { method: "DELETE" }); await reload(); go("events", null, true); snack("Deleted."); } catch (e) { snack(e.message); }
  }
  const copy = () => run(async () => { const e = await post(url + "/duplicate"); await reload(); go("events", `${e.id}/edit`); snack("This is a copy. Choose a new day and save it."); });
  const late = ev.status === "DRAFT" && new Date(ev.applyDeadline) <= new Date(), soon = ev.status === "ALLOCATED" && new Date(ev.startAt) - Date.now() < 12 * 36e5;
  const tabs = [...(over(ev) ? [["came", "Who came"]] : []), ["students", "Students"], ...(ev.privateVisit ? [["homes", "Homes"]] : []), ["notes", "Instructions"], ...(ev.status === "DRAFT" ? [] : [["message", "Message"]])];
  return <div className="nu vol one of">
    <div className="backBar"><button type="button" className="back" onClick={() => go("events")}>&larr; All volunteering</button></div>
    <header className="oneTop"><DateTile iso={ev.startAt}/><div><Where ev={ev}/><h1>{ev.title}</h1><p>{longDay(ev.startAt)}, {clock(ev.startAt)} to {clock(ev.endAt)}</p></div></header>

    <div className="oneAct">
      <section className={`card act next ${ev.status === "ONGOING" ? "live" : ""}`}>
        {notHeld(ev) ? <><h2>It did not take place</h2><p>The day is over and no seats were given. Copy it to plan it again on a new day.</p><div className="do"><button type="button" className="b gold big" disabled={busy} onClick={copy}>Copy it</button></div></>
          : ev.status === "DRAFT" ? <><h2>{late ? "This day is too close or over" : "Not published yet"}</h2><p>{late ? "The closing time has passed. Choose a new day, then publish it." : "When you publish it, the students who can come hear about it."}</p>
            <div className="do">{late ? <button type="button" className="b gold big" onClick={() => go("events", `${ev.id}/edit`)}>Choose a new day</button> : <button type="button" className="b gold big" disabled={busy} onClick={publish}>Publish</button>}</div></>
          : ev.status === "PUBLISHED" && ev.privateVisit ? <><h2>{ev.yes ? `${students(ev.yes)} can go` : "Students are being asked"}</h2><p>They can say yes until <b>{dueText(ev.applyDeadline)}</b>. Then whoever lives nearest is asked, by itself.</p><MoreStudents ev={ev} f={more} onAsked={reload}/>
            <div className="do"><button type="button" className={`b big ${ev.yes ? "gold" : "light"}`} disabled={busy || !ev.yes} onClick={giveSeats}>Ask the nearest now</button></div></>
          : ev.status === "PUBLISHED" ? <><h2>{ev.yes} yes for {seats(ev.capacity)}</h2><p>Students can say yes until <b>{dueText(ev.applyDeadline)}</b>. Then the seats are given by themselves.</p><MoreStudents ev={ev} f={more} onAsked={reload}/>
            <div className="do"><button type="button" className="b light" disabled={busy} onClick={giveSeats}>Give the seats now</button></div></>
          : ev.status === "APPLICATIONS_CLOSED" ? <><h2>{ev.yes ? `${ev.yes} yes for ${seats(ev.capacity)}` : "Closed, and nobody said yes"}</h2><p>{!ev.yes ? `Open it again, so students can answer. Or give the seats now: then ${seats(ev.capacity)} are free, and the first to say yes gets one.` : new Date(ev.applyDeadline) > new Date() ? `Applications are closed. The seats are given by themselves after ${dueText(ev.applyDeadline)}, or now.` : "Applications are closed. Give the seats, or open it again so more students can say yes."}</p>
            <div className="do"><button type="button" className={`b big ${ev.yes ? "gold" : "light"}`} disabled={busy} onClick={giveSeats}>Give the seats</button><button type="button" className={`b big ${ev.yes ? "light" : "gold first"}`} disabled={busy} onClick={reopen}>Open it again</button></div></>
          : ev.status === "ALLOCATED" && ev.privateVisit ? <><h2>{ev.capacity > 1 ? `${ev.confirmed} of ${ev.capacity} homes have somebody who goes` : ev.confirmed ? "Somebody is going" : ev.seated ? "Asked, waiting for the answer" : "Nobody goes yet"}</h2>
            <p>{ev.confirmed >= ev.capacity ? "Only the student who goes sees the address, until the visit is over." : "No answer within an hour? Then the next one is asked, by itself."}</p>{ev.openSeats > 0 && <MoreStudents ev={ev} f={more} onAsked={reload}/>}{soon && <div className="do"><button type="button" className="b gold big" onClick={attend}>Attendance</button></div>}</>
          : ev.status === "ALLOCATED" ? <><h2>{ev.openSeats > 0 ? `${seats(ev.openSeats)} still free` : `${students(ev.seated)} ${ev.seated === 1 ? "has" : "have"} a seat`}</h2>
            <p>{ev.confirmed} confirmed{ev.awaitingConfirm > 0 ? `, ${ev.awaitingConfirm} still to confirm` : ""}{ev.waiting > 0 ? `, ${ev.waiting} waiting` : ""}. A seat nobody confirms goes to the next student by itself.</p><MoreStudents ev={ev} f={more} onAsked={reload}/>
            <div className="do">{soon && <button type="button" className="b gold big" onClick={attend}>Attendance</button>}<button type="button" className="b light" disabled={busy} onClick={giveSeats}>Give the seats again</button></div></>
          : ev.status === "ONGOING" ? <><h2>{ev.present} of {ev.seated} present</h2><p>Show one QR at the venue. It finishes by itself 3 hours after the end.</p><div className="do"><button type="button" className="b gold big" onClick={attend}>Open attendance</button></div></>
          : <><h2>{ev.present} of {ev.seated} came</h2><p>The report has everybody who came, who did not, and the count for every college.</p><div className="do"><ExcelButton className="b gold big" path={url + "/report.xlsx"} name={`maatram-${ev.id}-report.xlsx`} label="Download the report"/>{ev.present > 0 && <Suspense fallback={null}><AllCertificates ev={ev}/></Suspense>}
              {Date.now() - new Date(ev.endAt) < 13 * 864e5 && <button type="button" className="b light" onClick={attend}>Correct attendance</button>}</div></>}
      </section>
      {ev.privateVisit && ev.status === "ALLOCATED" && <Visit ev={ev} onChanged={reload}/>}
      {!running(ev) && !notHeld(ev) && !ev.privateVisit && <SeatOrder ev={ev} onSaved={reload}/>}
      <section className="card"><ul className="facts">
        {ev.privateVisit ? <Address ev={ev} map={map}/> : <li><Ico n="pin"/><div><b>{ev.venue}</b>{map && <a href={map} target="_blank" rel="noopener noreferrer">Open the map</a>}</div></li>}
        <li><Ico n="people"/><div><b>{ev.zone || "All zones"}</b><small>{seats(ev.capacity)}, and {ev.buffer} on the waiting list</small></div></li>
        {safeUrl(ev.whatsappLink) && <li><Ico n="chat"/><div><a href={ev.whatsappLink} target="_blank" rel="noopener noreferrer">Group for students with a seat</a></div></li>}</ul>
        {ev.description && <p className="about">{ev.description}</p>}
        <div className="do">{!running(ev) && <button type="button" className="b light" onClick={() => go("events", `${ev.id}/edit`)}>Edit</button>}<button type="button" className="b light" disabled={busy} onClick={copy}>Copy</button>
          {given(ev) && <ExcelButton className="b light" path={url + "/roster.xlsx"} name={`maatram-${ev.id}-seats.xlsx`} label="Seat list"/>}
          {!running(ev) && <button type="button" className="b light del" onClick={remove}>Delete</button>}</div></section>
    </div>

    <div className="oneInfo"><section className="card">
      <div className="seg wide" role="tablist">{tabs.map(([k, t]) => <button type="button" role="tab" key={k} aria-selected={tab === k} onClick={() => setTab(k)}>{t}</button>)}</div>
      {tab === "students" ? <Applicants key={round} ev={ev} onChanged={reload}/> : tab === "came" ? <WhoCame ev={ev}/> : tab === "homes" ? <Homes ev={ev}/> : tab === "notes" ? <Notes ev={ev}/> : <Message ev={ev}/>}
    </section></div>
  </div>;
}

/** The address of a home stays covered until somebody taps: this page is often shown on a big screen. */
function Address({ ev, map }) {
  const [show, setShow] = useState(false);
  return <li><Ico n="lock"/><div><b>{show ? ev.venue : "Home visit, private address"}</b><small>Only the student who goes sees it, after “I'm coming”, and only until the visit is over.</small>
    {show ? map && <a href={map} target="_blank" rel="noopener noreferrer">Open the map</a> : <button type="button" className="again" onClick={() => setShow(true)}>Show the address</button>}</div></li>;
}

/** Who goes to the family: who was asked, who is going, who comes next. It moves on by itself; the in-charge can call somebody, or not wait. */
function Visit({ ev, onChanged }) {
  const [rows, setRows] = useState(null), [busy, setBusy] = useState(false), url = `/api/office/events/${ev.id}`;
  const load = () => api(url + "/applications", { quiet: true }).then(setRows).catch(() => {});
  useWhileVisible(load, 15000); useEffect(() => { load(); }, [ev.seated, ev.confirmed, ev.waiting]);
  if (!rows) return <section className="card"><Skeleton rows={3}/></section>;
  const line = rows.filter(a => a.rank != null || a.status === "SELECTED").sort((a, b) => (a.rank ?? 1e6) - (b.rank ?? 1e6)), waiting = line.filter(a => a.status === "SELECTED" && !a.confirmed);
  const state = a => a.status === "SELECTED" ? a.confirmed ? ["yes", "Is going"] : ["ask", `Asked, answers by ${clock(a.confirmBy)}`] : a.releasedAt ? ["no", "No answer"] : ["WITHDRAWN", "REMOVED"].includes(a.status) ? ["no", "Can't go"] : ["next", "Comes next"];
  async function passOn() { setBusy(true); try { await post(url + "/pass-on"); await load(); await onChanged(); snack("The next one is asked now."); } catch (e) { snack(e.message); } finally { setBusy(false); } }
  return <section className="card"><h2>Who goes?</h2><p className="dim">Whoever lives nearest is asked first and has one hour. No answer? The next one is asked, by itself.</p>
    {!line.length ? <p>Nobody has said yes yet. Everybody who is free and near is asked, and the first yes goes.</p> : <ol className="chain">{line.slice(0, 8).map(a => { const [k, t] = state(a); return <li key={a.id} className={`ch-${k}`}><i aria-hidden="true">{k === "yes" ? "\u2713" : k === "no" ? "\u2715" : ""}</i><div><b>{a.name || "Student"}</b><small>{t}</small></div>{a.phone && k !== "next" && <a className="b light" href={`tel:${a.phone}`}>Call</a>}</li>; })}</ol>}
    {waiting.length > 0 && <div className="do"><button type="button" className="b dark" disabled={busy} onClick={passOn}>Don't wait, ask the next one</button></div>}</section>;
}

/** Who gets seats first: a turn for everyone, or the most experienced students. The in-charge chooses. */
function SeatOrder({ ev, onSaved }) {
  const mode = ev.priority === "MORE_POINTS" ? "MORE_POINTS" : "EQUAL", [busy, setBusy] = useState(null);
  async function pick(m) {
    if (m === mode || busy) return; setBusy(m);
    try { await post(`/api/office/events/${ev.id}/priority`, { mode: m }); await onSaved(); snack(ev.status === "ALLOCATED" ? "Saved. Press “Give the seats again” to use the new order." : "Saved."); } catch (e) { snack(e.message); } finally { setBusy(null); }
  }
  return <section className="card"><h2>Who gets seats first?</h2><div className="order" role="radiogroup" aria-label="Who gets seats first">
    {[["EQUAL", "Equal chance", "Everybody goes once before anybody goes twice."], ["MORE_POINTS", "More points first", "The most experienced students go first."]].map(([k, t, d]) => <button type="button" role="radio" key={k} aria-checked={(busy || mode) === k} onClick={() => pick(k)}><i aria-hidden="true"/><span><b>{t}</b><small>{d}</small></span></button>)}</div></section>;
}

/** How many more students are free that day, and one tap to ask them. */
function MoreStudents({ ev, f, onAsked }) {
  const [busy, setBusy] = useState(false);
  if (!f) return null;
  const rest = f.free - f.asked;
  async function ask() {
    setBusy(true);
    try { const r = await post(`/api/office/events/${ev.id}/ask-free`); snack(r.asked ? `${students(r.asked)} ${r.asked === 1 ? "was" : "were"} asked. Their answers show up here.` : "Everyone who is free that day was asked already."); await onAsked(); } catch (e) { snack(e.message); } finally { setBusy(false); }
  }
  return <div className="moreFree"><p>{!f.free ? "Nobody else told us they are free that day." : <><b>{f.free} more</b> {f.free === 1 ? "is" : "are"} free that day{f.asked ? rest ? `, ${f.asked} asked already` : ", all asked" : ""}.</>}</p>
    {rest > 0 && <button type="button" className="b dark" disabled={busy} onClick={ask}>{busy ? "Asking…" : rest === f.free ? "Ask them" : `Ask the other ${rest}`}</button>}</div>;
}

/* ---------- the students ---------- */
const LISTS = [["SELECTED", "Seat"], ["APPLIED", "Said yes"], ["WAITLISTED", "Waiting"], ["NOT_SELECTED", "No seat"], ["NO", "Said no"]];
function Applicants({ ev, onChanged }) {
  const [rows, setRows] = useState(null), [list, setList] = useState(null), [openId, setOpenId] = useState(null), [q, setQ] = useState(""), [err, setErr] = useState("");
  const url = `/api/office/events/${ev.id}`, load = () => api(url + "/applications", { quiet: true }).then(r => { setRows(r); setErr(""); }).catch(e => setErr(e.message));
  useEffect(() => { load(); }, [ev.yes, ev.seated, ev.waiting, ev.confirmed]);
  if (!rows) return err ? <p className="bad">{err}</p> : <Skeleton rows={5}/>;
  const kind = a => ["SELECTED", "APPLIED", "WAITLISTED", "NOT_SELECTED"].includes(a.status) ? a.status : "NO", n = k => rows.filter(a => kind(a) === k).length;
  const lists = LISTS.filter(([k]) => n(k) > 0), now = lists.some(([k]) => k === list) ? list : lists[0]?.[0], word = q.trim().toLowerCase(), can = ["APPLICATIONS_CLOSED", "ALLOCATED", "ONGOING"].includes(ev.status), seatsOut = ["ALLOCATED", "ONGOING"].includes(ev.status);
  const nameOf = a => a.name || shownEmail(a.email) || "Student", shown = rows.filter(a => word ? `${nameOf(a)} ${a.college || ""}`.toLowerCase().includes(word) : kind(a) === now).sort((a, b) => (a.rank ?? 1e6) - (b.rank ?? 1e6) || (a.count ?? 0) - (b.count ?? 0) || nameOf(a).localeCompare(nameOf(b)));
  const after = async text => { snack(text); await load(); onChanged(); };
  async function takeOut(a) {
    const reason = await askText("Why? It is saved in the history.", { title: `Take ${nameOf(a)} out?`, placeholder: "Reason", confirmText: "Take out", danger: true }); if (!reason) return;
    try { await post(`/api/office/applications/${a.id}/remove`, { reason }); after(`${nameOf(a)} is out${a.status === "SELECTED" ? ". The seat goes to the next student" : ""}.`); } catch (e) { snack(e.message); }
  }
  async function spoc(a) { try { const r = await post(`${url}/spoc/${a.id}`); after(r.spoc ? `${nameOf(a)} is the SPOC of their college here.` : `${nameOf(a)} is not a SPOC any more.`); } catch (e) { snack(e.message); } }
  async function allSpocs() { try { const r = await post(url + "/spocs/auto"); after(r.added ? `${r.added} SPOC${r.added === 1 ? "" : "s"} chosen, one for each college.` : "Every college has a SPOC already."); } catch (e) { snack(e.message); } }
  const missing = seatsOut && [...new Set(rows.filter(a => a.status === "SELECTED").map(a => a.college))].some(c => !rows.some(a => a.college === c && a.spoc));
  return <div className="apps">
    {!rows.length ? <p className="dim">{ev.status === "DRAFT" ? "Publish it first. Then you see here who says yes." : "Nobody has answered yet."}</p> : <>
      <div className="appBar"><div className="tally" role="tablist">{lists.map(([k, t]) => <button type="button" role="tab" key={k} aria-selected={now === k && !word} onClick={() => { setList(k); setQ(""); }}><b>{n(k)}</b>{t}</button>)}</div>
        {rows.length > 10 && <input className="in" type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Find a name or college" aria-label="Find a name or college"/>}</div>
      {missing && !ev.privateVisit && <div className="hint"><span>A SPOC helps at the venue. One student for each college.</span><button type="button" className="b light" onClick={allSpocs}>Choose SPOCs</button></div>}
      {!shown.length ? <p className="dim">Nobody here.</p> : <ul className="people">{shown.map(a => { const open = openId === a.id;
        return <li key={a.id} className={open ? "open" : ""}><button type="button" className="who" aria-expanded={open} onClick={() => setOpenId(open ? null : a.id)}><b>{nameOf(a)}</b><small>{a.college}</small>
            <span className="tags">{word && <em>{LISTS.find(l => l[0] === kind(a))[1]}</em>}{a.spoc && <em className="gold">SPOC</em>}{a.status === "SELECTED" && ev.status === "ALLOCATED" && <em className={a.confirmed ? "ok" : "warn"}>{a.confirmed ? "Confirmed" : "Not confirmed yet"}</em>}{a.missed > 0 && ["APPLIED", "WAITLISTED", "NOT_SELECTED"].includes(a.status) && <em className="warn">Missed a seat</em>}{a.rest && (ev.privateVisit || ev.priority === "MORE_POINTS") && ["APPLIED", "WAITLISTED", "NOT_SELECTED"].includes(a.status) && <em>Was there last time</em>}{a.status === "REMOVED" && <em>Taken out</em>}{a.source === "MANUAL" && a.status !== "REMOVED" && <em>Added by hand</em>}{a.lateDrop && <em className="warn">Gave the seat back late</em>}</span></button>
          {a.count != null && ev.priority !== "MORE_POINTS" && !ev.privateVisit && kind(a) !== "NO" && <Count n={a.count}/>}
          {a.why && a.response === "ACCEPTED" && ["SELECTED", "WAITLISTED", "NOT_SELECTED"].includes(a.status) && <p className="whyLine">{whyThem(a.why, a.status === "SELECTED")}</p>}
          {open && <div className="moreOf"><p className="dim">{[a.eagerness && `Wants it: ${eagerName(a.eagerness).toLowerCase()}`, a.count != null && [a.went ? `was there ${often(a.went)}` : "was not there yet", a.next && `has a seat at ${a.next}`, a.noShows > 0 && `did not come ${often(a.noShows)}`, a.points > 0 && `${a.points} points`].filter(Boolean).join(", ")].filter(Boolean).join(", ") || "Said no."}</p>
            <div className="do">{a.status === "SELECTED" && seatsOut && <button type="button" className="b light" onClick={() => spoc(a)}>{a.spoc ? "No SPOC any more" : "Make SPOC"}</button>}{can && !["REMOVED", "WITHDRAWN"].includes(a.status) && <button type="button" className="b light del" onClick={() => takeOut(a)}>Take out</button>}</div></div>}
        </li>; })}</ul>}</>}
    {can && <AddStudent ev={ev} onAdded={name => after(`${name} has a seat.`)}/>}
  </div>;
}

function AddStudent({ ev, onAdded }) {
  const [q, setQ] = useState(""), [found, setFound] = useState(null), [busy, setBusy] = useState(false), word = q.trim();
  useEffect(() => {
    if (word.length < 3) { setFound(null); return; }
    let live = true; const t = setTimeout(() => api(`/api/staff/events/${ev.id}/attendance/find?q=${encodeURIComponent(word)}`, { quiet: true }).then(r => live && setFound(r)).catch(() => live && setFound([])), 250);
    return () => { live = false; clearTimeout(t); };
  }, [word]);
  async function add(s) {
    const reason = await askText("Why? It is saved in the history.", { title: `Give ${s.name} a seat?`, placeholder: "Reason", confirmText: "Give the seat" }); if (!reason) return;
    setBusy(true); try { await post(`/api/office/events/${ev.id}/manual-add`, { studentId: s.studentId, reason }); setQ(""); onAdded(s.name); } catch (e) { snack(e.message); } finally { setBusy(false); }
  }
  return <div className="addOne"><h3>Add a student</h3><input className="in" type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Name or mobile number" aria-label="Name or mobile number of the student"/>
    {found && (found.length ? <ul className="people">{found.map(s => <li key={s.studentId}><div className="who"><b>{s.name}</b><small>{s.college}{s.phoneEnd && `, number ends in ${s.phoneEnd}`}</small></div><button type="button" className="b dark" disabled={busy} onClick={() => add(s)}>Add</button></li>)}</ul> : <p className="dim">No verified student has this name or number, or they are on the list already.</p>)}</div>;
}

/* ---------- what students with a seat should know ---------- */
function Notes({ ev }) {
  const url = `/api/office/events/${ev.id}/instructions`, [rows, setRows] = useState(null), [text, setText] = useState(""), [busy, setBusy] = useState(false), load = () => api(url).then(setRows).catch(e => { snack(e.message); setRows([]); });
  useEffect(() => { load(); }, []);
  const video = /^https?:\/\/\S+$/i.test(text.trim());
  async function add(e) { e.preventDefault(); if (!text.trim()) return; setBusy(true); try { await post(url, { type: video ? "VIDEO" : "NOTE", urlOrText: text.trim() }); setText(""); await load(); snack("Added. Students with a seat see it."); } catch (x) { snack(x.message); } finally { setBusy(false); } }
  async function del(i) { if (!(await askConfirm("Students with a seat no longer see it.", { title: "Delete this instruction?", confirmText: "Delete", danger: true }))) return; try { await api(`${url}/${i.id}`, { method: "DELETE" }); load(); } catch (x) { snack(x.message); } }
  return <div className="notesBox"><p className="dim">What to bring, where to meet. Only students with a seat see it.</p>
    {rows === null ? <Skeleton rows={2}/> : rows.length > 0 && <ul className="notes">{rows.map(i => <li key={i.id}><span>{i.type === "VIDEO" && safeUrl(i.urlOrText) ? <a href={i.urlOrText} target="_blank" rel="noopener noreferrer">Video: {i.urlOrText}</a> : i.urlOrText}</span>{!over(ev) && <button type="button" onClick={() => del(i)} aria-label="Delete this instruction">&#10005;</button>}</li>)}</ul>}
    {over(ev) ? !rows?.length && <p className="dim">There were no instructions.</p> : <form onSubmit={add}><textarea className="in" rows={2} value={text} onChange={e => setText(e.target.value)} maxLength={2000} placeholder="Write a note or paste a video link" aria-label="New instruction"/><button className="b dark" disabled={busy || !text.trim()}>{video ? "Add the video" : "Add"}</button></form>}</div>;
}

function Message({ ev }) {
  const [to, setTo] = useState(given(ev) ? "SELECTED" : "ALL"), [text, setText] = useState(""), [busy, setBusy] = useState(false);
  async function send(e) { e.preventDefault(); if (!text.trim()) return; setBusy(true); try { const r = await post(`/api/office/events/${ev.id}/announce`, { audience: to, message: text.trim() }); if (r.sent) setText(""); snack(r.sent ? `Sent to ${students(r.sent)}.` : "Nobody is in this group yet, so nothing was sent."); } catch (x) { snack(x.message); } finally { setBusy(false); } }
  return <form className="notesBox" onSubmit={send}><p className="dim">It pops up in the app, and on the phone if alerts are on.</p>
    <div className="seg" role="radiogroup" aria-label="Who gets it">{[["SELECTED", "With a seat"], ["WAITLISTED", "Waiting"], ["ALL", "Everyone who said yes"]].map(([k, t]) => <button type="button" role="radio" key={k} aria-checked={to === k} onClick={() => setTo(k)}>{t}</button>)}</div>
    <textarea className="in" rows={3} value={text} onChange={e => setText(e.target.value)} maxLength={500} placeholder="For example: we meet at gate 2, bring water" aria-label="Message"/><button className="b dark" disabled={busy || !text.trim()}>{busy ? "Sending…" : "Send"}</button></form>;
}

function Homes({ ev }) {
  const [rows, setRows] = useState(null);
  useEffect(() => { api(`/api/office/events/${ev.id}/homes`).then(setRows).catch(e => { snack(e.message); setRows([]); }); }, []);
  return rows === null ? <Skeleton/> : !rows.length ? <p className="dim">This is a single home visit. Its address is above.</p>
    : <ul className="people">{rows.map(h => <li key={h.id}><div className="who"><b>{h.family}</b><small>{h.address}</small></div><span className="dim">{h.studentName || shownEmail(h.studentEmail) || (given(ev) ? "Nobody yet" : "")}</span></li>)}</ul>;
}

/** After it is over: who had a seat, who came, and what each one wrote. */
function WhoCame({ ev }) {
  const [rows, setRows] = useState(null), [q, setQ] = useState(""), [err, setErr] = useState("");
  useEffect(() => { api(`/api/staff/events/${ev.id}/attendance`).then(setRows).catch(e => setErr(e.message)); }, []);
  if (!rows) return err ? <p className="bad">{err}</p> : <Skeleton rows={5}/>;
  const seated = rows.filter(r => r.selected), filled = seated.filter(r => r.details?.filled).length, word = q.trim().toLowerCase(), shown = rows.filter(r => !word || `${r.name} ${r.college || ""} ${r.details?.text || ""}`.toLowerCase().includes(word));
  return <div className="apps"><p className="dim">{seated.length} had a seat, {rows.filter(r => r.status === "PRESENT").length} came, {filled} wrote what they did.</p>
    {rows.length > 8 && <input className="in" type="search" value={q} onChange={e => setQ(e.target.value)} placeholder="Find a name or what they did" aria-label="Find a name or what they did"/>}
    {!shown.length ? <p className="dim">Nobody here.</p> : <ul className="people">{shown.map(r => <li key={r.studentId}><div className="who"><b>{r.name || shownEmail(r.email) || "Student"}</b><small>{r.college}</small>
      {r.details?.filled ? <p className="did">{r.details.text}{r.details.count != null && ` (${r.details.count})`}{safeUrl(r.details.link) && <> <a href={r.details.link} target="_blank" rel="noopener noreferrer">Photos</a></>}</p> : r.selected && r.status === "PRESENT" && <p className="did none">Details not filled in</p>}</div>
      <span className="tags"><em className={r.status === "PRESENT" ? "ok" : r.status === "ABSENT" ? "warn" : ""}>{r.status === "PRESENT" ? "Present" : r.status === "ABSENT" ? "Absent" : "Not marked"}</em></span></li>)}</ul>}</div>;
}

/* ---------- planning ---------- */
const TEMPLATES = [
  { key: "pv", title: "Physical verification", description: "Visit the homes of scholarship applicants with a Maatram mentor and check their details. Bring your college ID and a phone with a camera.", durationHours: 5, capacity: 12, buffer: 4 },
  { key: "tele", title: "Tele verification", description: "Call applicants from the Maatram office and confirm their details using the given script. Bring your phone charger.", durationHours: 4, capacity: 15, buffer: 5 },
  { key: "palm", title: "Palm seed plantation", description: "Plant palm seeds along the lake bund with the local team. Wear comfortable clothes and bring a water bottle and a cap.", durationHours: 4, capacity: 30, buffer: 9 },
  { key: "awareness", title: "Awareness camp", description: "Run an awareness camp with posters and short talks in the village. Training is given at the start.", durationHours: 4, capacity: 20, buffer: 6 },
];
/* "Kumar | 12 Gandhi St, Avadi | https://maps..." one family per line; tabs from a pasted Excel sheet work too. */
const readHomes = text => String(text || "").split(/\r?\n/).map(l => l.trim()).filter(Boolean).map(l => {
  const parts = (l.includes("|") ? l.split("|") : l.split("\t")).map(x => x.trim()).filter(Boolean), mapLink = parts.find(x => /^https?:\/\//i.test(x)) || "", rest = parts.filter(x => x !== mapLink);
  return { family: rest[0] || "", address: rest.slice(1).join(", "), mapLink };
});
const local = iso => iso ? localInput(new Date(iso)) : "";
/** Two days before the start; closer to it when there is less time. A home visit has to move fast: two hours from now. */
const closing = (start, visit) => visit ? localInput(new Date(Math.min(Date.now() + 2 * 36e5, Date.now() + Math.max(0, new Date(start) - Date.now()) / 2))) : usual(start);
const usual = start => { const s = +new Date(start), now = Date.now(); return localInput(new Date(s - 48 * 36e5 > now ? s - 48 * 36e5 : s - 6 * 36e5 > now ? s - 6 * 36e5 : now + Math.max(0, s - now) / 2)); };

/** The closing time when it is opened again: the old one if it is far enough away, else 48, 24 or 6 hours before the start (the same rule as the server). */
const reopenUntil = ev => { const s = +new Date(ev.startAt), now = Date.now(), h = 36e5;
  return new Date([+new Date(ev.applyDeadline), s - 48 * h, s - 24 * h, s - 6 * h].find(t => t > now + 3 * h && t <= s) ?? now + (s - now) / 2).toISOString(); };

function EventForm({ me, ev, onBack, onSaved }) {
  const lead = me.role === "ZONE_INCHARGE", locked = !!ev && ["APPLICATIONS_CLOSED", "ALLOCATED"].includes(ev.status), form = useRef(null);
  const [f, setF] = useState(() => ev ? { title: ev.title, description: ev.description || "", venue: ev.venue, link: ev.locationLink || "", startAt: local(ev.startAt), endAt: local(ev.endAt), deadline: local(ev.applyDeadline), capacity: ev.capacity, buffer: ev.buffer, group: ev.whatsappLink || "", lat: ev.venueLat ?? "", lng: ev.venueLng ?? "", visit: !!ev.privateVisit }
    : { title: "", description: "", venue: "", link: "", startAt: "", endAt: "", deadline: "", capacity: 10, buffer: 3, group: "", lat: "", lng: "", visit: false });
  const [zones, setZones] = useState(() => ev ? (ev.zone || "").split(",").map(z => z.trim()).filter(Boolean) : lead && me.zone ? [me.zone] : []), [allZones, setAllZones] = useState([]), [templates, setTemplates] = useState(TEMPLATES);
  const homesWas = useRef(""), [homesText, setHomesText] = useState(""), [hours, setHours] = useState(3), [ownEnd, setOwnEnd] = useState(!!ev), [ownDeadline, setOwnDeadline] = useState(!!ev), [err, setErr] = useState(""), [busy, setBusy] = useState("");
  useEffect(() => {
    api("/api/office/event-templates", { quiet: true }).then(t => { if (Array.isArray(t) && t.length) setTemplates(t); }).catch(() => {});
    if (ev?.privateVisit) api(`/api/office/events/${ev.id}/homes`, { quiet: true }).then(l => { const t = l.map(h => [h.family, h.address, h.mapLink].filter(Boolean).join(" | ")).join("\n"); homesWas.current = t; setHomesText(t); }).catch(() => {});
    api("/api/colleges", { quiet: true }).then(c => setAllZones([...new Set(c.map(x => x.zone).filter(Boolean))].sort((a, b) => a.localeCompare(b, undefined, { numeric: true })))).catch(() => {});
  }, []);
  const set = k => e => setF(x => ({ ...x, [k]: e.target.value })), homes = f.visit ? readHomes(homesText) : [];
  const when = (startAt, endAt) => setF(x => ({ ...x, startAt, endAt: endAt || (ownEnd && x.endAt > startAt ? x.endAt : startAt ? localInput(new Date(+new Date(startAt) + hours * 36e5)) : ""), deadline: locked || (ownDeadline && x.deadline && x.deadline < startAt) ? x.deadline : startAt ? closing(startAt, x.visit) : "" }));
  function use(t) {
    const visit = /physical|^pv$/i.test(t.key || t.title); setHours(t.durationHours || 3);
    setF(x => ({ ...x, title: t.title, description: t.description, capacity: visit ? 1 : t.capacity, buffer: visit ? 5 : t.buffer, visit, endAt: x.startAt ? localInput(new Date(+new Date(x.startAt) + (t.durationHours || 3) * 36e5)) : "", deadline: x.startAt && !ownDeadline ? closing(x.startAt, visit) : x.deadline }));
  }
  const setVisit = on => setF(x => ({ ...x, visit: on, capacity: on ? 1 : x.capacity === 1 ? 10 : x.capacity, buffer: on ? 5 : x.buffer, deadline: x.startAt && !ownDeadline && !locked ? closing(x.startAt, on) : x.deadline }));
  const zone = z => { if (lead && z === me.zone) return; setZones(zones.includes(z) ? zones.filter(x => x !== z) : [...zones, z]); };
  function wrong() {
    if (!f.title.trim()) return ["f-title", "Give it a name."];
    if (homes.some(h => !h.family || !h.address)) return ["f-homes", "Each home needs a family name and an address: Family | Address | map link"];
    if (!f.venue.trim() && !homes.length) return ["f-venue", f.visit ? "Write the address of the home." : "Write where it is."];
    if (!f.link.trim() && !homes.some(h => h.mapLink)) return ["f-link", "Paste the Google Maps link, so students know where to go."];
    if (!zones.length) return ["f-zones", "Choose at least one zone."];
    if (!f.startAt) return ["f-start", "Choose a day and a time."];
    if (!(f.endAt > f.startAt)) return ["f-end", "The end must be after the start."];
    if (f.deadline > f.startAt) return ["f-deadline", "The closing time must be before the start."];
    if (!(Number(f.capacity) >= 1)) return ["f-seats", "How many students are needed?"];
  }
  async function save(publish) {
    const bad = wrong(); if (bad) { setErr(bad[1]); const el = document.getElementById(bad[0]); el?.closest("details")?.setAttribute("open", ""); el?.scrollIntoView({ block: "center" }); el?.focus?.({ preventScroll: true }); return; }
    setErr(""); setBusy(publish ? "publish" : "save"); const iso = v => new Date(v).toISOString();
    try {
      const body = { title: f.title.trim(), description: f.description, venue: f.venue.trim() || `Home visits (${homes.length} homes)`, zone: zones.join(", "), locationLink: f.link.trim() || homes.find(h => h.mapLink).mapLink, startAt: iso(f.startAt), endAt: iso(f.endAt), applyDeadline: iso(f.deadline || closing(f.startAt, f.visit)),
        capacity: f.visit ? Math.max(1, homes.length) : Number(f.capacity), buffer: Number(f.buffer) || 0, whatsappLink: f.group.trim() || null, privateVisit: f.visit, venueLat: f.lat === "" ? null : Number(f.lat), venueLng: f.lng === "" ? null : Number(f.lng) };
      const e = await api(ev ? `/api/office/events/${ev.id}` : "/api/office/events", { method: ev ? "PUT" : "POST", body: JSON.stringify(body) });
      if (homes.length && homesText !== homesWas.current) await api(`/api/office/events/${e.id}/homes`, { method: "PUT", body: JSON.stringify({ homes }) });
      if (publish) { try { await post(`/api/office/events/${e.id}/publish`); } catch (x) { await onSaved(e, `Saved as a draft. It could not be published: ${x.message}`); return; } showTick("Published"); }
      await onSaved(e, publish ? "Published. The students who can come were told." : ev ? "Saved." : "Saved as a draft. Publish it when you are ready.");
    } catch (x) { setErr(x.message); setBusy(""); }
  }
  const field = (id, label, input, hint) => <label className="lab" htmlFor={id}>{label}{input}{hint && <small>{hint}</small>}</label>;
  return <form className="nu evForm2" ref={form} onSubmit={e => { e.preventDefault(); save(!ev); }} noValidate>
    <div className="backBar"><button type="button" className="back" onClick={onBack}>&larr; {ev ? ev.title : "All volunteering"}</button></div>
    <header className="ph"><div><h1>{ev ? "Edit volunteering" : "New volunteering"}</h1>{!ev && <p>Take a template, choose the best day, add the place. The rest is filled in for you.</p>}</div></header>
    <section className="card"><h2>What is it?</h2>
      {!ev && <div className="tpl">{templates.map(t => <button type="button" key={t.key} aria-pressed={f.title === t.title} onClick={() => use(t)}><b>{t.title}</b><small>{/physical|^pv$/i.test(t.key || t.title) ? "one student for each home" : seats(t.capacity)}, {t.durationHours} hours</small></button>)}
        <button type="button" aria-pressed={!!f.title && !templates.some(t => t.title === f.title)} onClick={() => { setF(x => ({ ...x, title: "", description: "", visit: false, capacity: x.capacity === 1 ? 10 : x.capacity })); document.getElementById("f-title").focus(); }}><b>Something else</b><small>name it yourself</small></button></div>}
      {field("f-title", "Name", <input id="f-title" className="in" value={f.title} onChange={set("title")} disabled={!!ev && lead} maxLength={200}/>, ev && lead ? "Only the Maatram office can change the name." : null)}
      {field("f-text", "What will students do?", <textarea id="f-text" className="in" rows={3} value={f.description} onChange={set("description")} maxLength={4000}/>)}
      <label className="tickRow"><input type="checkbox" checked={f.visit} onChange={e => setVisit(e.target.checked)}/><span><b>Home visit</b><small>One student for each home. The address shows only to the student who goes there.</small></span></label>
      {f.visit && field("f-homes", <>Homes to visit <small>one family in a line: Family | Address | map link. Rows from Excel work too.</small></>, <textarea id="f-homes" className="in" rows={4} value={homesText} disabled={locked} onChange={e => setHomesText(e.target.value)} placeholder={"Kumar | 12 Gandhi Street, Avadi | https://maps.google.com/..."}/>, locked ? "Fixed, because applications are closed." : homes.length ? `${homes.length} ${homes.length === 1 ? "home" : "homes"}, one student each. Everybody gets the nearest home that is still free.` : "Leave it empty for one home and write its address below.")}
    </section>
    <section className="card"><h2>Where?</h2>
      {field("f-venue", f.visit && !homes.length ? "Address of the home, only the student who goes sees it" : f.visit ? "Area (optional)" : "Place", <input id="f-venue" className="in" value={f.venue} onChange={set("venue")} maxLength={250}/>)}
      {field("f-link", "Google Maps link", <input id="f-link" className="in" type="url" value={f.link} onChange={e => { const v = e.target.value, c = coordsFromLink(v); setF(x => ({ ...x, link: v, lat: c ? c[0] : "", lng: c ? c[1] : "" })); }} placeholder="https://maps.google.com/..."/>,
        f.link.trim() ? f.lat !== "" ? <span className="good">Location found. Students see how far it is.</span> : "Works. To show students the distance, copy the long link from the address bar on a computer (it has @12.9,80.2 in it)." : null)}
      <div className="lab" id="f-zones" tabIndex={-1}><span>For which zones?</span><div className="chips">{allZones.length > 1 && <button type="button" aria-pressed={zones.length === allZones.length} onClick={() => setZones(zones.length === allZones.length ? (lead ? [me.zone] : []) : [...allZones])}>All zones</button>}
        {[...new Set([...allZones, ...zones])].map(z => <button type="button" key={z} aria-pressed={zones.includes(z)} onClick={() => zone(z)}>{z}</button>)}</div>{lead && <small>{me.zone} is always included.</small>}</div>
    </section>
    <section className="card whenCard"><Suspense fallback={<Skeleton/>}><PlannerPanel id={ev?.id} zones={zones} startAt={f.startAt} endAt={f.endAt} capacity={f.capacity} lat={f.lat} lng={f.lng} onPick={(s, e) => when(s, e)}/></Suspense>
      <div className="two">{field("f-start", "Starts", <input id="f-start" className="in" type="datetime-local" value={f.startAt} onChange={e => when(e.target.value)}/>)}{field("f-end", "Ends", <input id="f-end" className="in" type="datetime-local" value={f.endAt} onChange={e => { setOwnEnd(true); set("endAt")(e); }}/>)}</div></section>
    <section className="card"><h2>How many students?</h2>
      {f.visit ? <p className="dim">One student for each home{homes.length ? `: ${seats(homes.length)}` : ""}.</p> : field("f-seats", "Seats", <input id="f-seats" className="in short" type="number" inputMode="numeric" min="1" value={f.capacity} onChange={set("capacity")} disabled={locked}/>, locked ? "Fixed, because applications are closed." : null)}
      <details><summary>More settings</summary><div className="two">
        {field("f-deadline", "Students can say yes until", <input id="f-deadline" className="in" type="datetime-local" value={f.deadline} disabled={locked} onChange={e => { setOwnDeadline(true); set("deadline")(e); }}/>, f.visit ? "Then the nearest student is asked, and has one hour to answer." : "Then the seats are given by themselves.")}
        {field("f-buffer", "Waiting list", <input id="f-buffer" className="in" type="number" inputMode="numeric" min="0" value={f.buffer} onChange={set("buffer")} disabled={locked}/>, "They get a seat when somebody can't come.")}</div>
        {field("f-group", "Group link (optional)", <input id="f-group" className="in" type="url" value={f.group} onChange={set("group")} placeholder="https://chat.whatsapp.com/..."/>, "Only students with a seat see it.")}</details></section>
    {err && <p className="bad formBad" role="alert">{err}</p>}
    <div className="formEnd">{ev ? <><button type="button" className="b light big" onClick={onBack}>Cancel</button><button className="b gold big" disabled={!!busy}>{busy ? "Saving…" : "Save"}</button></>
      : <><button type="button" className="b light big" disabled={!!busy} onClick={() => save(false)}>{busy === "save" ? "Saving…" : "Save as a draft"}</button><button className="b gold big" disabled={!!busy}>{busy === "publish" ? "Publishing…" : "Publish"}</button></>}</div>
  </form>;
}
