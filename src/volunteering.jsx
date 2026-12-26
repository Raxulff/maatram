import React, { Suspense, lazy, useEffect, useRef, useState } from "react";
import { api, askConfirm, clock, Failed, fresh, keep, last, dueText, longDay, Notice, safeUrl, saveFile, showTick, Skeleton, snack, useMedia, useWhileVisible } from "./shared.jsx";
import { Count, DateTile, EAGER, HeroArt, Ico, inTime, notHeld, often, Pill, points, seats, whyMe } from "./parts.jsx";
import { kmText } from "./places.js";

/* Volunteering for students: the list, and one page for each volunteering. Every page says first what the student can do now. */
const ShowQr = lazy(() => import("./attendance.jsx").then(m => ({ default: m.ShowQr }))), MyCertificate = lazy(() => import("./certificate.jsx").then(m => ({ default: m.MyCertificate })));

const isFar = ev => ev.withinRange === false || (ev.distanceKm != null && ev.travelKm > 0 && ev.distanceKm > ev.travelKm);
/** A home visit whose address this student does not see (yet, or any more). */
const hiddenPlace = ev => ev.privateVisit && ev.address !== "SHOWN";
const HOME = { ASKED: ["Home visit, say yes to see the address", "You see the address when you say you are coming", "It is shown to one student only: the one who goes."], GONE: ["Home visit, done", "The visit is over", "To keep the family's privacy, the address is gone from your phone."], OVER: ["Home visit, done", "The address stayed private", "Only the student who went there saw it."], HIDDEN: ["Home visit, private address", "The address comes with the visit", "This is a home visit for one student. To keep the family's privacy, only the student who goes sees it."] };
const home = ev => HOME[ev.address === "HIDDEN" && ev.status === "COMPLETED" ? "OVER" : ev.address] || HOME.HIDDEN;
/** Seats were given, but some are free: the first student who says yes has one. */
const seatLeft = ev => ev.status === "ALLOCATED" && ev.openSeats > 0 && !["SELECTED", "REMOVED"].includes(ev.myStatus) && !isFar(ev);
const isOpen = ev => ev.status === "PUBLISHED" && new Date(ev.applyDeadline) > new Date();
const given = ev => ["ALLOCATED", "ONGOING", "COMPLETED"].includes(ev.status);
const mySeat = ev => ev.myStatus === "SELECTED" && ev.status !== "COMPLETED";
const mustConfirm = ev => mySeat(ev) && ev.status === "ALLOCATED" && ev.confirmBy && !ev.confirmed;
const fromWhere = ev => ev.distanceFrom === "where you are now" ? "you" : `your ${ev.distanceFrom || "home"}`;

function stateOf(ev) {
  if (ev.present) return ev.status === "COMPLETED" ? ["green", "You were there"] : ["live", "You're present"];
  if (ev.status === "COMPLETED") return ["grey", "Finished"];
  if (notHeld(ev)) return ["grey", "Not held"];
  if (mySeat(ev)) return ev.status === "ONGOING" ? ["live", "Happening now"] : mustConfirm(ev) ? ["amber", ev.privateVisit ? "Can you go?" : "Confirm your seat"] : ["green", ev.privateVisit ? "You are going" : "You have a seat"];
  if (seatLeft(ev)) return ["gold", `${seats(ev.openSeats)} left`];
  if (ev.status === "PUBLISHED") return ev.myResponse === "ACCEPTED" ? ["green", "You said yes"] : isFar(ev) ? ["red", "Too far for you"] : ev.myResponse === "DECLINED" ? ["grey", "You said no"] : isOpen(ev) ? ["gold", "Open"] : ["grey", "Closed"];
  if (ev.released) return ["grey", "The next one was asked"];
  if (ev.myResponse === "DECLINED") return ["grey", "You said no"];
  if (ev.status === "APPLICATIONS_CLOSED") return ["amber", "Seats are given soon"];
  return ev.myStatus === "WAITLISTED" && ev.status === "ALLOCATED" ? ["amber", "On the waiting list"] : ["grey", "No seat this time"];
}

/* ---------- the list ---------- */
const LIST = "/api/student/events";
export function StudentEvents({ spocFor = [], onSetAvailability, onTurn, openId = null, onOpen, onBack, onLost, onMoved }) {
  const [events, setEvents] = useState(() => last(LIST)), turn = useRef(0), [notice, setNotice] = useState(""), [older, setOlder] = useState(false), [failed, setFailed] = useState(false), wide = useMedia("(min-width: 900px)");
  async function load() {
    const t = turn.current;
    try { const l = await fresh(LIST, { quiet: !!events }); setFailed(false); if (t === turn.current) { if (events && l.some(e => { const was = events.find(x => x.id === e.id); return was && was.status !== e.status; })) onMoved?.(); setEvents(l); } else load(); } catch { setFailed(true); }        // an answer sent meanwhile is newer than this list
  }
  useWhileVisible(load, (p => !p ? 120000 : p.status === "COMPLETED" ? 10000 : 3000)((events || []).find(e => e.practice)));
  /** Sends an answer. true = it worked. */
  async function send(id, path, body) {
    try { const v = await api(`/api/student/events/${id}/${path}`, { method: "POST", body: body && JSON.stringify(body) }); turn.current++; setEvents(list => keep(LIST, list.map(e => e.id === id ? { ...e, ...v } : e))); return null; }
    catch (err) { load(); return err.message; }
  }
  const all = events || [], going = all.filter(e => !notHeld(e) && (mySeat(e) || (e.myResponse === "ACCEPTED" && (["PUBLISHED", "APPLICATIONS_CLOSED"].includes(e.status) || (e.status === "ALLOCATED" && e.myStatus === "WAITLISTED")))));
  const left = all.filter(e => seatLeft(e) && !going.includes(e)), now = all.filter(e => e.status === "PUBLISHED" && !notHeld(e) && !going.includes(e));
  const open = now.filter(e => !isFar(e)), far = now.filter(isFar).sort((a, b) => a.distanceKm - b.distanceKm);
  const past = all.filter(e => !going.includes(e) && !left.includes(e) && !now.includes(e)).reverse();
  const current = events && openId && events.find(e => String(e.id) === String(openId)), spoc = e => spocFor.includes(e.title) && e.myStatus === "SELECTED";
  // an old message can lead to something that is over or full by now
  useEffect(() => { if (events && openId && !current) { setNotice("That volunteering is not open any more. Here is what you can join now."); onLost(); } }, [events, openId, current]);
  if (current) return <One key={current.id} ev={current} spoc={spoc(current)} onBack={onBack} send={(path, body) => send(current.id, path, body)} onSetAvailability={onSetAvailability} onTurn={onTurn}/>;
  const free = open.filter(isOpen).length + left.length;
  const section = (title, list, hint) => list.length > 0 && <section><h2>{title}{hint && <small>{hint}</small>}</h2><ul className="vtList">{list.map(e => <Ticket key={e.id} ev={e} spoc={spoc(e)} onOpen={() => onOpen(e.id)}/>)}</ul></section>;
  return <div className="nu vol">
    <header className="volHero"><div><h1>Volunteering for you</h1><p>{events === null ? (failed ? "We could not load it yet." : "One moment…") : free ? <><b>{free}</b> {free === 1 ? "is" : "are"} open now. One tap says yes.</> : "We tell you as soon as something opens."}</p></div>{wide && <HeroArt kind="ticket"/>}</header>
    <Notice text={notice} onClose={() => setNotice("")}/>
    {onSetAvailability && <Nudge onSet={onSetAvailability}/>}
    {failed && events && <p className="note" role="status">This is what we knew last time. It updates by itself when the internet is back.</p>}
    {events === null ? (failed ? <Failed onRetry={load}/> : <Skeleton/>) : !all.length ? <section className="card empty"><h2>No volunteering right now</h2><p>As soon as something new opens, it shows up here and we tell you.</p></section> : <>
      {section("You are going", going)}
      {section("Seats left", left, "the first yes gets it")}
      {section("Open now", open)}
      {!open.length && !going.length && !left.length && <section className="card empty"><h2>Nothing open near you right now</h2><p>{far.length ? "What is open now is further than you said you can go." : "New volunteering appears here as soon as it opens."}</p></section>}
      {section("Too far for you", far, "further than you said you can go")}
      {section("Earlier", older ? past : past.slice(0, 3))}
      {past.length > 3 && !older && <button type="button" className="b light" onClick={() => setOlder(true)}>Show {past.length - 3} more</button>}
    </>}
  </div>;
}

function Ticket({ ev, spoc, onOpen }) {
  const [tone, label] = stateOf(ev);
  return <li><button type="button" className={`vt t-${tone}`} onClick={onOpen}><DateTile iso={ev.startAt}/>
    <span className="vtMain"><span className="vtTop"><b>{ev.title}</b><Pill tone={tone}>{label}</Pill></span>
      <span className="vtFacts">{ev.practice && <span className="own"><Ico n="info"/>Practice, nothing here counts</span>}<span><Ico n="clock"/>{clock(ev.startAt)} to {clock(ev.endAt)}</span>
        {hiddenPlace(ev) ? <span><Ico n="lock"/>{home(ev)[0]}</span> : <span><Ico n="pin"/>{ev.venue}</span>}
        {ev.distanceKm != null && <span className={isFar(ev) ? "far" : ""}><Ico n="way"/>{kmText(ev.distanceKm)} from {fromWhere(ev)}</span>}
        {ev.rest && isOpen(ev) && <span><Ico n="next"/>The others go first here</span>}
        {ev.autoJoined && ev.myResponse === "ACCEPTED" && ev.status !== "COMPLETED" && <span className="own"><Ico n="bolt"/>We said yes for you</span>}
        {spoc && <span className="own"><Ico n="star"/>You are the SPOC</span>}
        {ev.clash && ev.myResponse !== "ACCEPTED" && <span className="far"><Ico n="info"/>You have a seat at {ev.clash} then</span>}</span>
      {isOpen(ev) && <span className="vtSeats"><i style={{ "--p": Math.min(1, ev.joined / Math.max(1, ev.capacity)) }}/><span><b>{ev.joined}</b> yes for {seats(ev.capacity)}</span><span className="due">closes {inTime(ev.applyDeadline)}</span></span>}
    </span><i className="go" aria-hidden="true">&rsaquo;</i></button></li>;
}

function Nudge({ onSet }) {
  const [d, setD] = useState(null);
  useEffect(() => { fresh("/api/student/availability", { quiet: true }).then(setD).catch(() => {}); }, []);
  if (!d || (d.set && d.travelKm != null)) return null;
  return <section className="card nudge"><div><h2>{d.set ? "How far can you go?" : "When are you free?"}</h2><p className="dim">{d.set ? "Then you only hear about volunteering you can reach." : "Tap your free days once. We find the volunteering that fits and tell you."}</p></div>
    <button type="button" className="b dark" onClick={onSet}>{d.set ? "Choose" : "Tap my free days"}</button></section>;
}

/* ---------- one volunteering ---------- */
function One({ ev, spoc, onBack, send, onSetAvailability, onTurn }) {
  const [tone, label] = stateOf(ev), seat = ev.myStatus === "SELECTED", started = new Date(ev.startAt) <= new Date() || ["ONGOING", "COMPLETED"].includes(ev.status);
  useEffect(() => { const esc = e => { if (e.key === "Escape" && !document.querySelector("[role=dialog]")) onBack(); }; window.addEventListener("keydown", esc); return () => window.removeEventListener("keydown", esc); }, []);
  const map = safeUrl(ev.locationLink), was = useRef(ev.status);
  useEffect(() => { if (was.current !== ev.status) { was.current = ev.status; window.scrollTo({ top: 0, behavior: "smooth" }); } }, [ev.status]);        // something new to do: it is on top
  return <div className="nu vol one">
    <div className="backBar"><button type="button" className="back" onClick={onBack}>&larr; All volunteering</button></div>
    <header className="oneTop"><DateTile iso={ev.startAt}/><div><Pill tone={tone}>{label}</Pill><h1>{ev.title}</h1><p>{longDay(ev.startAt)}, {clock(ev.startAt)} to {clock(ev.endAt)}</p></div></header>
    <div className="oneAct"><Answer ev={ev} send={send} onSetAvailability={onSetAvailability} onTurn={onTurn}/>
      {spoc && <Spoc ev={ev}/>}
      {ev.present && ev.status === "COMPLETED" && <Suspense fallback={null}><MyCertificate ev={ev}/></Suspense>}
      <Why ev={ev} seat={seat}/>
      {seat && started && <Details ev={ev}/>}</div>
    <div className="oneInfo">
      <section className="card"><ul className="facts">
        {hiddenPlace(ev) ? <li><Ico n="lock"/><div><b>{home(ev)[1]}</b><small>{home(ev)[2]}</small>{ev.address === "HIDDEN" && ev.status !== "COMPLETED" && ev.withinRange != null && ev.travelKm ? <small>{ev.withinRange ? "It is within your travel range." : "It is beyond your travel range."}</small> : null}</div></li>
          : <li><Ico n="pin"/><div><b>{ev.venue}</b>{map && <a href={map} target="_blank" rel="noopener noreferrer">Open the map</a>}</div></li>}
        {ev.distanceKm != null && <li className={isFar(ev) ? "far" : ""}><Ico n="way"/><div><b>{ev.distanceKm < 1 ? <>Less than 1 km from {fromWhere(ev)}</> : <>About {kmText(ev.distanceKm)} from {fromWhere(ev)}</>}</b></div></li>}
        {isOpen(ev) && <li><Ico n="end"/><div><b>Say yes by {dueText(ev.applyDeadline)}</b><small>closes {inTime(ev.applyDeadline)}</small></div></li>}
        {ev.zone && <li><Ico n="people"/><div><b>{ev.zone}</b></div></li>}
      </ul></section>
      {ev.description && <section className="card"><h2>What you will do</h2><p className="about">{ev.description}</p></section>}
      {seat && given(ev) && <ForYou ev={ev}/>}
      {!notHeld(ev) && !ev.privateVisit && <Who ev={ev} onTurn={onTurn}/>}
    </div>
  </div>;
}

/** The one thing to answer now. */
function Answer({ ev, send, onSetAvailability, onTurn }) {
  const accepted = ev.myResponse === "ACCEPTED", declined = ev.myResponse === "DECLINED", answered = !!ev.myResponse, open = isOpen(ev);
  const [pick, setPick] = useState(accepted && ev.myEagerness ? ev.myEagerness : "MEDIUM"), [msg, setMsg] = useState(null), [busy, setBusy] = useState(false);
  const left = ev.editsLeft ?? 2, locked = answered && left <= 0, changing = accepted && pick !== ev.myEagerness;
  async function go(path, body, done) {
    setBusy(true); setMsg(null); const bad = await send(path, body); setBusy(false);
    if (bad) setMsg(bad); else done();
  }
  const yes = async () => {
    if (answered && left === 1 && !(await askConfirm("This is your last change. After it you can only say no.", { title: "Use your last change?", confirmText: "Yes, save" }))) return;
    go("respond", { response: "ACCEPTED", eagerness: pick }, () => showTick(accepted ? "Saved" : "You said yes!"));
  };
  const no = async (title, text, button = "I can't come") => {
    if (title && !(await askConfirm(text, { title, confirmText: button, danger: true }))) return;
    go("respond", { response: "DECLINED" }, () => snack(title ? "Thank you for telling us." : "All right, not this time."));
  };
  const giveBack = () => no("Give your seat back?", "The next student who is waiting gets it straight away.", "Give it back");
  const bad = msg && <p className="bad" role="status">{msg}</p>;
  const out = (text, act) => <button type="button" className="b light" disabled={busy} onClick={act}>{text}</button>;

  if (notHeld(ev)) return <section className="card act"><h2>It did not take place</h2><p>No seats were given. Your count stays as it was.</p></section>;
  if (mySeat(ev) && ev.privateVisit) return ev.status !== "ALLOCATED" ? null : mustConfirm(ev)
    ? <section className="card act must"><h2>A family needs a visit. Can you go?</h2><p>{ev.distanceKm != null && (ev.distanceKm < 1 ? <>It is less than 1 km from {fromWhere(ev)}. </> : <>It is about {kmText(ev.distanceKm)} from {fromWhere(ev)}. </>)}Tell us by <b>{dueText(ev.confirmBy)}</b>. After that the next student is asked.</p>
      <div className="do"><button type="button" className="b gold big" disabled={busy} onClick={() => go("confirm", null, () => showTick("Thank you! Here is the address."))}>I'm coming</button>{out("I can't come", giveBack)}</div>{bad}</section>
    : <section className="card act sure"><h2>You are going. Thank you!</h2><p>The address is below, only for you. It disappears when the visit is over.</p><div className="do">{out("I can't come", giveBack)}</div>{bad}</section>;
  if (mySeat(ev)) return ev.status !== "ALLOCATED" ? null : mustConfirm(ev)
    ? <section className="card act must"><h2>You got a seat!</h2><p>Tell us by <b>{dueText(ev.confirmBy)}</b> that you are coming. After that the seat goes to the next student.</p>
      <div className="do"><button type="button" className="b gold big" disabled={busy} onClick={() => go("confirm", null, () => showTick("Seat confirmed!"))}>I'm coming</button>{out("I can't come", giveBack)}</div>{bad}</section>
    : <section className="card act sure"><h2>Your seat is confirmed</h2><p>We remind you the day before. If your plans change, tell us here, so the next student can go.</p><div className="do">{out("I can't come", giveBack)}</div>{bad}</section>;

  if (ev.clash && (open || seatLeft(ev)) && !accepted) return <section className="card act stop"><h2>You are somewhere else then</h2><p>You have a seat at <b>{ev.clash}</b> at that time. Give that seat back first if you would rather come here.</p></section>;
  if (open && isFar(ev) && !accepted) return <section className="card act stop"><h2>Too far for you</h2><p>{ev.distanceKm != null ? `It is about ${kmText(ev.distanceKm)} from ${fromWhere(ev)}, and` : "It is further than you said you can go:"} your travel range is {ev.travelKm} km. If you can go further, or you will be near it that day, change your range.</p>
    {onSetAvailability && <div className="do">{out("Change my range", onSetAvailability)}</div>}</section>;

  if (open) return <section className="card act">
    {accepted && !changing ? <><h2 className="said">You said yes</h2><p>{ev.privateVisit ? "Whoever lives nearest is asked first" : "Seats are given"} after {dueText(ev.applyDeadline)}. We tell you at once.{ev.autoJoined ? " We said yes for you, because you are free that day." : ""}</p>
        {ev.rest && !ev.privateVisit && <p className="dim">The others go first here. If a seat stays free, it is yours.</p>}
        <div className="do">{out("I can't come", () => no("You can't come?", left <= 1 ? "This is your last change: you cannot say yes again afterwards." : "You can say yes again later."))}</div></>
      : declined && locked ? <><h2>You said no</h2><p>You have used both changes of your answer.</p></>
      : ev.rest && !accepted ? <><h2>{declined ? "You said no" : "This one is for others first"}</h2><p>{ev.restMissed ? <>You had a seat at <b>{ev.rest}</b> and did not come, so the others go first at two volunteering.</> : <>You have a seat at <b>{ev.rest}</b>, so here the others go first.</>} {ev.privateVisit ? "" : "If a seat stays free, it is yours."}</p>
        <div className="do"><button type="button" className="b dark big" disabled={busy || locked} onClick={yes}>{declined ? "I can come after all" : ev.privateVisit ? "I can come if nobody else can" : "I can come if a seat is free"}</button>{!answered && out("Not this time", () => no())}</div></>
      : <><h2>{accepted ? "Change your answer" : declined ? "You said no" : ev.privateVisit ? "Can you visit a family?" : "Can you come?"}</h2>{!accepted && <Fit ev={ev}/>}
        {!accepted && ev.privateVisit && <p>One student goes. Whoever lives nearest is asked first.</p>}
        {!accepted && ev.worth > 0 && <p className="deal"><Ico n="medal"/><span>When you come you get <b>{points(ev.worth)}</b>.</span></p>}
        {!accepted && !ev.privateVisit && ev.priority !== "MORE_POINTS" && ev.count != null && <p className="deal"><Ico n="next"/><span>{ev.next ? <>Your seat at <b>{ev.next}</b> counts already. The lowest count goes first.</> : ev.missed ? "You missed a seat before. So with the same count the others go first." : ev.count ? `You were there ${often(ev.count)}. The lowest count goes first.` : "You have not been to one yet, so you are among the first."}</span></p>}
        <div className="do"><button type="button" className="b gold big" disabled={busy || locked} onClick={yes}>{accepted ? "Save" : declined ? "I can come after all" : "I can come"}</button>{!answered && out("Not this time", () => no())}</div></>}
    {!(declined && locked) && !ev.privateVisit && <div className="want"><span>How much do you want to go?</span>
      <div role="radiogroup" aria-label="How much do you want to go">{EAGER.map(([k, name], i) => <button type="button" role="radio" key={k} aria-checked={pick === k} disabled={busy || locked} onClick={() => { setPick(k); setMsg(null); }}><i className={`l${i + 1}`} aria-hidden="true"><u/><u/><u/></i>{name}</button>)}</div>
      <small>{ev.priority === "MORE_POINTS" ? "Between students with the same points, the one who wants it more goes first." : "Your zone in-charge sees this. It does not change your turn."}{answered && !locked ? ` You can still change your answer ${left === 1 ? "once" : `${left} times`}.` : ""}</small></div>}
    {bad}</section>;

  if (seatLeft(ev)) return <section className="card act must"><h2>{seats(ev.openSeats)} {ev.openSeats === 1 ? "is" : "are"} free</h2><p>The first to say yes gets it.</p><Fit ev={ev}/>
    <div className="do"><button type="button" className="b gold big" disabled={busy} onClick={() => go("respond", { response: "ACCEPTED", eagerness: "MEDIUM" }, () => showTick("You have the seat!"))}>I'll take the seat</button></div>{bad}</section>;
  if (["PUBLISHED", "APPLICATIONS_CLOSED"].includes(ev.status)) return <section className="card act">{accepted
    ? <><h2 className="said">You said yes</h2><p>The seats are given soon, and we tell you at once.</p><div className="do">{out("I can't come", () => no("You can't come?", "You cannot say yes again, because applications are closed."))}</div></>
    : <><h2>Applications are closed</h2><p>{declined ? "You said no to this one." : "The next volunteering shows up in your list."}</p></>}{bad}</section>;
  if (ev.released && ev.status === "ALLOCATED") return <section className="card act"><h2>The next one was asked</h2><p>{ev.privateVisit ? "We did not hear from you in time, so another student goes to the family. You have not seen the address." : "We did not hear from you in time, so the seat went to the next student."} Next time, please tell us, also when you can't come.</p></section>;
  if (ev.status === "ALLOCATED" && ev.myStatus === "WAITLISTED") return <section className="card act"><h2>{ev.privateVisit ? "Somebody nearer was asked first" : "You are on the waiting list"}</h2><p>{ev.privateVisit ? "If they can't go, we ask the next one. We tell you at once." : "If somebody gives a seat back, it goes to the first on this list. We tell you at once."}</p>
    <div className="do">{out("I can't come any more", () => no("Leave the waiting list?", "The next student moves up.", "Leave the list"))}</div>{bad}</section>;
  if (["ALLOCATED", "ONGOING"].includes(ev.status) && accepted && !ev.clash) return ev.privateVisit ? <section className="card act"><h2>Somebody else goes</h2><p>Thank you for being ready. We ask you again when a family near you needs a visit.</p></section>
    : <section className="card act"><h2>No seat this time</h2><p>{ev.why?.count === 0 && !ev.why.missed && ev.priority !== "MORE_POINTS" ? "Thank you for saying yes. You have not been to one yet, so you stay among the first." : "Thank you for saying yes."}</p>{onTurn && <div className="do">{out("When is my turn?", onTurn)}</div>}</section>;
  return null;
}

const Fit = ({ ev }) => ev.availability === "FREE" ? <p className="fit ok">You are free that day.</p>
  : ev.availability === "NOT_FREE" ? <p className="fit">This is not one of your free days. If you say yes, we tick it for you.</p> : null;

/** Why I have a seat, or not: one plain sentence, and where I stood in the line. */
function Why({ ev, seat }) {
  const w = ev.why, text = w && whyMe(w, seat);
  if (!text || ev.myResponse !== "ACCEPTED" || !given(ev) || (ev.privateVisit && !seat)) return null;
  const line = w.place && w.yes > 1 && w.by !== "ROOM" && !ev.privateVisit;
  return <section className="card whyCard"><h2>{seat ? "Why did I get this seat?" : "Why not this time?"}</h2><p>{text[0]}</p>
    {line && <div className="line" role="img" aria-label={`Number ${w.place} of ${w.yes}, for ${seats(w.places)}`} style={{ "--in": Math.min(1, w.places / w.yes), "--me": (w.place - .5) / w.yes }}><i/><b><span>{w.place}</span></b></div>}
    {line && <p className="dim">You were number {w.place} of {w.yes} for {seats(w.places)}.</p>}
    {text[1] && <p className="dim">{text[1]}</p>}</section>;
}

/** A SPOC helps at the venue: the same QR the zone in-charge shows. */
function Spoc({ ev }) {
  const [show, setShow] = useState(false), on = ev.status === "ONGOING";
  return <section className="card spoc"><p><Ico n="star"/><span><b>You are the SPOC for your college here.</b>{on && " You can show the attendance QR to the others."}</span></p>
    {on && <button type="button" className="b dark" onClick={() => setShow(true)}>Show the QR</button>}
    {show && <Suspense fallback={null}><ShowQr ev={ev} onClose={() => setShow(false)}/></Suspense>}</section>;
}

/** For students with a seat: what to bring, the group, the calendar. */
function ForYou({ ev }) {
  const [d, setD] = useState(null), group = d && safeUrl(d.whatsappLink), over = ev.status === "COMPLETED";
  useEffect(() => { api(`/api/student/events/${ev.id}/details`, { quiet: true }).then(setD).catch(() => {}); }, [ev.id]);
  const stamp = iso => new Date(iso).toISOString().replace(/[-:]/g, "").replace(/\.\d{3}/, "");
  function calendar() {
    const esc = t => String(t || "").replace(/[,;\\]/g, m => "\\" + m).replace(/\r?\n/g, "\\n");
    const ics = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Maatram//Planner//EN", "BEGIN:VEVENT", `UID:maatram-${ev.id}@maatram`, `DTSTAMP:${stamp(new Date().toISOString())}`,
      `DTSTART:${stamp(ev.startAt)}`, `DTEND:${stamp(ev.endAt)}`, `SUMMARY:${esc("Maatram: " + ev.title)}`, `LOCATION:${esc(ev.venue)}`, `DESCRIPTION:${esc(ev.description)}`,
      "BEGIN:VALARM", "TRIGGER:-PT12H", "ACTION:DISPLAY", "DESCRIPTION:Maatram volunteering tomorrow", "END:VALARM", "END:VEVENT", "END:VCALENDAR"].join("\r\n");
    saveFile(new Blob([ics], { type: "text/calendar" }), `maatram-${ev.id}.ics`);
    snack("Open the file to add it to your calendar.");
  }
  const text = `I'm volunteering with Maatram: ${ev.title}, ${longDay(ev.startAt)} ${clock(ev.startAt)} at ${ev.venue}.`;
  if (over && !group && !d?.instructions.length) return null;
  return <section className="card"><h2>For you</h2>
    {d?.instructions.length > 0 && <ul className="notes">{d.instructions.map(i => <li key={i.id}>{i.type === "VIDEO" ? (safeUrl(i.urlOrText) ? <a href={i.urlOrText} target="_blank" rel="noopener noreferrer">Watch the video</a> : "Video") : i.urlOrText}</li>)}</ul>}
    <div className="do">{group && <a className="b light" href={group} target="_blank" rel="noopener noreferrer"><Ico n="chat"/>Join the group</a>}
      {!over && <><button type="button" className="b light" onClick={calendar}><Ico n="calendar"/>Add to calendar</button>
        <a className="b light" href={`https://wa.me/?text=${encodeURIComponent(text)}`} target="_blank" rel="noopener noreferrer"><Ico n="share"/>Tell a friend</a></>}</div></section>;
}

/** What the student did: from the start until two days after the end. */
function Details({ ev }) {
  const [r, setR] = useState(null), [f, setF] = useState({ text: "", count: "", link: "" }), [busy, setBusy] = useState(false), [err, setErr] = useState(""), [edit, setEdit] = useState(false);
  useEffect(() => { api(`/api/student/events/${ev.id}/report`, { quiet: true }).then(x => { setR(x); if (x.filled) setF({ text: x.text || "", count: x.count ?? "", link: x.link || "" }); }).catch(() => {}); }, [ev.id, ev.status]);
  if (!r || (r.absent && !r.filled)) return null;
  if (!r.open || (r.filled && !edit)) return <section className={`card act ${r.filled ? "sure" : ""}`}><h2>{r.filled ? "What you did" : "Details not filled in"}</h2><p className="about">{r.filled ? r.text : "The form closed two days after the volunteering."}</p>
    {r.filled && r.count != null && <p className="dim">Count: {r.count}</p>}{r.open && <div className="do"><button type="button" className="b light" onClick={() => setEdit(true)}>Change</button></div>}</section>;
  async function save(e) {
    e.preventDefault(); const link = f.link.trim();
    if (!f.text.trim()) { setErr("Write what you did."); return; }
    if (link && !/^https:\/\//i.test(link)) { setErr("The photos link must start with https://"); return; }
    setBusy(true); setErr("");
    try { setR({ ...await api(`/api/student/events/${ev.id}/report`, { method: "POST", body: JSON.stringify({ text: f.text.trim(), count: f.count === "" ? null : Number(f.count), link: link || null }) }), open: true }); setEdit(false); showTick("Details saved"); }
    catch (x) { setErr(x.message); } finally { setBusy(false); }
  }
  return <form className="card act" onSubmit={save} noValidate><h2>What did you do?</h2><p>Write it at the end. You can change it until two days after the volunteering.</p>
    <textarea className="in" rows={3} value={f.text} onChange={e => setF({ ...f, text: e.target.value })} maxLength={2000} aria-label="What did you do?" placeholder="For example: planted seeds along the lake with my team"/>
    <label className="lab">How many <small>homes, calls, seeds</small><input className="in" type="number" inputMode="numeric" min="0" value={f.count} onChange={e => setF({ ...f, count: e.target.value })}/></label>
    <label className="lab">Link to photos <small>if you have some</small><input className="in" type="url" value={f.link} onChange={e => setF({ ...f, link: e.target.value })} placeholder="https://drive.google.com/..."/></label>
    {err && <p className="bad" role="alert">{err}</p>}<div className="do"><button className="b gold" disabled={busy}>{busy ? "Saving…" : "Save"}</button></div></form>;
}

/* ---------- who is going ---------- */
function Who({ ev, onTurn }) {
  const [rows, setRows] = useState(null), [all, setAll] = useState(false), done = given(ev), fair = ev.priority !== "MORE_POINTS";
  useEffect(() => { api(`/api/student/events/${ev.id}/board`, { quiet: true }).then(setRows).catch(() => setRows([])); }, [ev.id, ev.myResponse, ev.myEagerness, ev.myStatus, ev.joined, ev.status]);
  const list = (rows || []).filter(r => !done || r.outcome !== "OUT" || r.me), me = list.find(r => r.me), going = list.filter(r => r.outcome === "SEAT"), shown = all ? list : list.filter((r, i) => i < 8 || r.me);
  const line = me && (me.outcome === "SEAT" ? (done ? null : <>You are number <b>{me.position}</b>. Right now you would get a seat.</>)
    : me.outcome === "WAITING" ? (done ? <>You are number <b>{me.position - going.length}</b> on the waiting list.</> : <>You are number <b>{me.position}</b>. Right now you would be on the waiting list.</>)
    : done ? null : <>You are number <b>{me.position}</b>. Right now the seats go to the students before you.</>);
  const group = (k, title) => { const l = shown.filter(r => r.outcome === k); return l.length > 0 && <div className={`whoGroup w-${k.toLowerCase()}`} key={k}>{title && <h3>{title}</h3>}<ol>{l.map(r => <li key={r.position} className={r.me ? "me" : ""}>
    <i>{r.position}</i><div><b>{r.name}{r.me ? " (you)" : ""}</b><small>{r.college}</small></div>
    {done ? null : fair ? r.count != null && <Count n={r.count}/> : r.points != null && <span className="pts" title="Volunteering points">{points(r.points)}</span>}</li>)}</ol></div>; };
  return <section className="card who"><h2>{done ? "Who has a seat" : "Who said yes"} <span className="n">{rows ? done ? going.length : list.length : ""}</span></h2>
    {!rows ? <Skeleton rows={3}/> : !list.length ? <p className="dim">{done ? "Nobody has a seat yet." : "Nobody yet. Be the first!"}</p> : <>
      {line && <p className={`whoMe w-${me.outcome.toLowerCase()}`}>{line}</p>}
      {!done && <p className="dim">{fair ? "The lowest count goes first, so everybody goes once before anybody goes twice. With the same count the colleges and the years take turns. It can change until applications close." : "Here students with more volunteering points go first. Ties go to the one who wants it more."}</p>}
      {fair && !done && onTurn && <button type="button" className="b light" onClick={onTurn}><Ico n="next"/>When is my turn?</button>}
      {group("SEAT", !done ? `Seats, ${Math.min(going.length, ev.capacity)} of ${ev.capacity}` : shown.some(r => r.outcome === "WAITING") ? "Seats" : null)}{group("WAITING", "Waiting list")}{!done && group("OUT", "After them")}
      {list.length > shown.length && <button type="button" className="b light" onClick={() => setAll(true)}>Show all {list.length}</button>}</>}
  </section>;
}

/** Before the anchor has checked the profile. */
export function WaitingForVerification({ status, onProfile }) {
  const no = status === "REJECTED";
  return <section className="nu card empty wait"><span className="lockSeal"><Ico n="lock"/></span><h2>{no ? "Your profile was sent back" : "Your anchor checks your profile"}</h2>
    <p>{no ? "Correct it above and send it again. Then all volunteering opens here." : "That happens once. Then all volunteering opens here, and we tell you at once."}</p>
    {onProfile && <button type="button" className="b light" onClick={onProfile}>See my profile</button>}</section>;
}
