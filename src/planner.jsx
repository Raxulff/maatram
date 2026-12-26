import React, { useEffect, useRef, useState } from "react";
import { loc, on, shortDay, when } from "./words/words.js";
import { api, askConfirm, addDays, fresh, keep, last as seen, localDate, clock, dayOf, daysBetween, dowOf, localInput, monOf, niceDay, showTick, Skeleton, snack, starPath, useMedia } from "./shared.jsx";
import { PLACES, coordsFromLink, kmText } from "./places.js";
import "./planner.css";

/* The availability planner. Students say once when they are free and how far they can go; everything else follows from that. */
const WEEK = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
const SHORT = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"], LONG = ["Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"];
const RANGES = [5, 10, 15, 20, 30, 50, 100, 0];          // 0 = any distance
const weekday = d => WEEK[dowOf(d)];
const isFree = (p, d) => p.dates.has(d) || (p.repeat.has(weekday(d)) && !p.off.has(d));
const copy = p => ({ dates: new Set(p.dates), repeat: new Set(p.repeat), off: new Set(p.off) });
const readPlan = v => ({ dates: new Set(v.dates), repeat: new Set(v.repeat), off: new Set(v.off || []) });
const body = p => ({ dates: [...p.dates].sort(), repeat: [...p.repeat], off: [...p.off].sort() });
/** Changes one day of a plan. In a weekday that repeats, "not free" is an exception to it. */
function setDay(p, d, free) {
  const every = p.repeat.has(weekday(d));
  if (free) { p.off.delete(d); if (!every) p.dates.add(d); } else { p.dates.delete(d); if (every) p.off.add(d); }
}
function setWeekday(p, w, on) {
  for (const s of [p.dates, p.off]) for (const d of [...s]) if (weekday(d) === w) s.delete(d);
  if (on) p.repeat.add(w); else p.repeat.delete(w);
}

/** Saves by itself: one request at a time, always the newest state, again when the internet is back, and when the page is left. */
function useAutoSave(path, onSaved) {
  const [state, setState] = useState(""), done = useRef(onSaved), run = useRef(null);
  const r = useRef({ next: null, busy: false, timer: 0 }).current;
  done.current = onSaved;
  run.current = async () => {
    clearTimeout(r.timer);
    if (r.busy || !r.next) return;
    const sending = r.next; r.next = null; r.busy = true;
    try {
      const v = await api(path, { method: "PUT", body: JSON.stringify(sending), quiet: true });
      r.busy = false; done.current(v, !r.next);
      if (r.next) run.current(); else setState("done");
    } catch (e) {
      r.busy = false;
      if (e.status >= 400 && e.status < 500) { if (!r.next) setState(e.message); else run.current(); return; }
      r.next = r.next || sending; setState("wait"); r.timer = setTimeout(() => run.current(), 5000);
    }
  };
  useEffect(() => {
    const leave = () => { if (document.visibilityState === "hidden" && r.next) api(path, { method: "PUT", body: JSON.stringify(r.next), keepalive: true, quiet: true }).catch(() => {}); };
    const online = () => run.current();
    document.addEventListener("visibilitychange", leave); window.addEventListener("online", online);
    return () => { document.removeEventListener("visibilitychange", leave); window.removeEventListener("online", online); run.current(); };
  }, []);
  const save = v => { r.next = v; setState("busy"); clearTimeout(r.timer); r.timer = setTimeout(() => run.current(), 500); };
  return [state, save, () => !!r.next || r.busy];
}
const Saved = ({ state }) => <span className={`savedMark is-${/^(busy|done|wait|)$/.test(state) ? state || "none" : "bad"}`} role="status">
  {state === "busy" ? "Saving" : state === "done" ? <><Tick/>Saved</> : state === "wait" ? "No internet. We save it as soon as it is back." : state}</span>;

const Tick = () => <svg className="tk" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.2 4.2L19 7"/></svg>;
const Every = () => <svg className="tk ev" viewBox="0 0 24 24" aria-hidden="true"><path d="M19 8.5A7.6 7.6 0 1 0 19.6 13M19.6 4.4V8.8H15.2"/></svg>;
const Ticket = () => <svg className="tk ti" viewBox="0 0 24 24" aria-hidden="true"><path d="M3.5 7.5h17v3a1.7 1.7 0 0 0 0 3.2v3h-17v-3a1.7 1.7 0 0 0 0-3.2z"/></svg>;

const hasSeat = e => e.myStatus === "SELECTED" && e.status !== "COMPLETED";
const saidYes = e => hasSeat(e) || (e.myResponse === "ACCEPTED" && (["PUBLISHED", "APPLICATIONS_CLOSED"].includes(e.status) || e.myStatus === "WAITLISTED"));
const canSayYes = e => !e.myResponse && !e.clash && (e.status === "PUBLISHED" ? new Date(e.applyDeadline) > new Date() : e.openSeats > 0);
const evDays = e => daysBetween(e.startAt, e.endAt);
/** Is it close enough? Home visits only tell yes or no, because the distance would give the address away. */
const reaches = (e, km) => e.distanceKm != null ? !km || e.distanceKm <= km : e.withinRange !== false;

/* Availability header: tick your free days, a volunteering near you lights up, and you travel there. */
function AvScene({ free }) {
  const mon = new Date().toLocaleString("en", { month: "short" }).toUpperCase();
  const cells = [];
  for (let r = 0; r < 3; r++) for (let c = 0; c < 4; c++) cells.push([116 + c * 19, 47 + r * 18, r * 4 + c]);
  const ticks = { 1: "k1", 3: "k2", 6: "k3", 10: "k4" };
  return <div className="avScene" aria-hidden="true">
    <span className="avsHalo"/>
    <svg className="avSvg" viewBox="0 0 240 132" width="240" height="132">
      <defs>
        <linearGradient id="avGold" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#ffe27a"/><stop offset="1" stopColor="#f0a800"/></linearGradient>
        <linearGradient id="avPaper" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#fffdf8"/><stop offset="1" stopColor="#f0e5c9"/></linearGradient>
        <linearGradient id="avPinFill" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#3fd08a"/><stop offset="1" stopColor="#0f7a43"/></linearGradient>
        <linearGradient id="avGreen" x1="0" y1="0" x2="1" y2="1"><stop offset="0" stopColor="#22b26b"/><stop offset="1" stopColor="#0b5f35"/></linearGradient>
      </defs>
      <path d="M-8 121.4H128" className="avRoadLine"/>
      <ellipse cx="152" cy="118" rx="42" ry="4.2" className="avCalShadow"/>
      <g className="avCalG">
        <rect x="114" y="24" width="88" height="84" rx="10" fill="#d9c79c"/>
        <rect x="108" y="20" width="88" height="84" rx="10" fill="url(#avPaper)"/>
        <path d="M108 30a10 10 0 0 1 10-10h68a10 10 0 0 1 10 10v10h-88Z" fill="url(#avGold)"/>
        <text x="152" y="34.6" className="avMon">{mon}</text>
        <rect x="124" y="13" width="5" height="13" rx="2.5" fill="#2a2214"/><rect x="175" y="13" width="5" height="13" rx="2.5" fill="#2a2214"/>
        {cells.map(([x, y, i]) => i === 0
          ? <g key={i}><rect x={x} y={y} width="15" height="13" rx="3.5" fill="url(#avGreen)"/><circle cx={x + 7.5} cy={y + 6.5} r="1.8" className="avTodayDot"/></g>
          : <rect key={i} x={x} y={y} width="15" height="13" rx="3.5" className="avsDay"/>)}
        {cells.filter(([, , i]) => ticks[i]).map(([x, y, i]) => <g key={"t" + i} className={`avTick ${ticks[i]}`}>
          <rect x={x} y={y} width="15" height="13" rx="3.5" fill="url(#avGold)"/>
          <path d={`M${x + 4} ${y + 6.8}l2.6 2.6l4.6-5.2`} className="avCheck"/></g>)}
      </g>
      <ellipse cx="52" cy="119.5" rx="14" ry="4" className="avRipple r1"/><ellipse cx="52" cy="119.5" rx="14" ry="4" className="avRipple r2"/>
      <g className="avPinG">
        <ellipse cx="52" cy="119.6" rx="5" ry="1.3" className="avPinShadow"/>
        <path d="M52 118C48 112 43.5 108 43.5 102.5A8.5 8.5 0 1 1 60.5 102.5C60.5 108 56 112 52 118Z" fill="url(#avPinFill)"/>
        <circle cx="52" cy="102.5" r="3.4" fill="#fff"/>
      </g>
      <g className="avBus">
        <rect x="4" y="104" width="30" height="13.6" rx="3.6" fill="url(#avGold)"/>
        <rect x="6.6" y="106.6" width="6" height="4.6" rx="1" className="avGlass"/><rect x="14" y="106.6" width="6" height="4.6" rx="1" className="avGlass"/><rect x="21.4" y="106.6" width="6" height="4.6" rx="1" className="avGlass"/>
        <rect x="28.8" y="106.6" width="3.4" height="7" rx="1" className="avGlass"/>
        <rect x="4" y="112.6" width="24.6" height="1.4" fill="#b27a00"/>
        <circle cx="32.8" cy="115.2" r="1" fill="#fff6c9"/>
        <g className="avWheel"><circle cx="11" cy="118.2" r="2.9" fill="#1c150a"/><path d="M11 116.2V120.2M9 118.2H13" className="avSpoke"/></g>
        <g className="avWheel"><circle cx="27" cy="118.2" r="2.9" fill="#1c150a"/><path d="M27 116.2V120.2M25 118.2H29" className="avSpoke"/></g>
      </g>
      {[[40, 94, 2.4], [64, 96, 2], [52, 86, 2.2], [36, 106, 1.6]].map(([x, y, r], i) => <path key={i} d={starPath(x, y, r)} className={`avStar s${i + 1}`}/>)}
    </svg>
    {Array.from({ length: 7 }).map((_, i) => <i key={i} className={`gc g${i}`}/>)}
    {Array.from({ length: 5 }).map((_, i) => <b key={i} className={`spark k${i}`}/>)}
    <div className="avSeal"><strong key={free} className="bump">{free}</strong><span>free<br/>days</span></div>
  </div>;
}

export default function Planner({ onOpen }) {
  const before = useRef((v => v?.from === localDate() ? v : null)(seen("/api/student/availability"))).current, edits = useRef(0);          // yesterday's calendar would start on the wrong day
  const [data, setData] = useState(before), [plan, setPlan] = useState(() => before && readPlan(before)), [events, setEvents] = useState(() => seen("/api/student/events") || []), [fail, setFail] = useState("");
  const [away, setAway] = useState(null);                 // null, "first" or the first day away
  const wide = useMedia("(min-width: 1000px)"), loadedAt = useRef(0), rangeRef = useRef(null);
  const loadEvents = () => fresh("/api/student/events", { quiet: true }).then(setEvents).catch(() => {});
  /** What the server did by itself after a change. */
  const tell = v => {
    if (v.joined?.length) { showTick(v.joined.length === 1 ? `We said yes to ${v.joined[0]}` : `We said yes to ${v.joined.length} for you`); }
    if (v.takenBack?.length) snack(`You are not free then, so we took back our yes to ${v.takenBack.join(", ")}.`);
    if (v.joined?.length || v.takenBack?.length) loadEvents();
  };
  const [state, save, waiting] = useAutoSave("/api/student/availability", (v, newest) => { setData(d => keep("/api/student/availability", { ...d, ...v, joined: null, takenBack: null })); if (newest) setPlan(readPlan(v)); tell(v); });
  async function load() {
    const n = edits.current;
    try { const v = await fresh("/api/student/availability", { quiet: !!data }); setData(v); if (n === edits.current) setPlan(readPlan(v)); setFail(""); loadedAt.current = Date.now(); } catch (e) { setFail(e.message); }        // a day tapped meanwhile is newer
    loadEvents();
  }
  useEffect(() => {
    load();
    const back = () => { if (document.visibilityState === "visible" && Date.now() - loadedAt.current > 600000 && !waiting()) load(); };     // a page left open overnight shows the right days
    document.addEventListener("visibilitychange", back); return () => document.removeEventListener("visibilitychange", back);
  }, []);
  if (!plan) return fail ? <section className="nu card"><p className="bad">{fail}</p><button type="button" className="b light" onClick={load}>Try again</button></section> : <Skeleton/>;

  const today = data.from, days = Array.from({ length: data.days }, (_, i) => addDays(today, i)), last = days[days.length - 1];
  const free = days.filter(d => isFree(plan, d)), km = data.travelKm;
  function change(fn, say) {
    const was = plan, next = copy(plan); fn(next); edits.current++;
    setPlan(next); save(body(next));
    if (say) snack(say, () => { edits.current++; setPlan(was); save(body(was)); });
  }
  const seatOn = d => events.find(e => hasSeat(e) && evDays(e).includes(d));
  const openOn = d => events.some(e => canSayYes(e) && reaches(e, km) && evDays(e).includes(d));
  const yesOn = d => events.some(e => saidYes(e) && !hasSeat(e) && evDays(e).includes(d));

  function tapDay(d) {
    if (away) {
      if (away === "first") { setAway(d); return; }
      const [a, b] = [away, d].sort(), gone = days.filter(x => x >= a && x <= b && isFree(plan, x));
      setAway(null);
      if (!gone.length) { snack("You were not free on those days anyway."); return; }
      change(p => gone.forEach(x => setDay(p, x, false)), a === b ? `Away on ${niceDay(a)}.` : `Away from ${niceDay(a)} to ${niceDay(b)}.`);
      return;
    }
    const seat = seatOn(d);
    if (seat) { onOpen(seat.id); return; }
    change(p => setDay(p, d, !isFree(p, d)));
  }
  const tapWeekday = i => { const on = !plan.repeat.has(WEEK[i]); change(p => setWeekday(p, WEEK[i], on), on ? null : `${LONG[i]}s are not free any more.`); };
  const allOf = list => list.every(w => plan.repeat.has(w));
  const tapMany = (list, say) => { const on = !allOf(list); change(p => list.forEach(w => setWeekday(p, w, on)), on ? null : say); };
  const WEEKEND = ["SATURDAY", "SUNDAY"], any = free.length > 0 || plan.repeat.size > 0;

  async function answer(e, response) {
    try {
      const v = await api(`/api/student/events/${e.id}/respond`, { method: "POST", body: JSON.stringify({ response, eagerness: response === "ACCEPTED" ? "MEDIUM" : undefined }) });
      setEvents(list => list.map(x => x.id === e.id ? { ...x, ...v } : x));
      if (response === "ACCEPTED") { showTick(v.myStatus === "SELECTED" ? "You have the seat!" : "You said yes"); if (any) change(p => evDays(e).forEach(d => { if (d <= last) setDay(p, d, true); })); }
      else snack(`We told them you can't come to ${e.title}.`);
    } catch (err) { snack(err.message); loadEvents(); }
  }
  async function cannotCome(e) {
    if (hasSeat(e) && !(await askConfirm("The next student who is waiting gets your seat straight away.", { title: "Give your seat back?", confirmText: "Give it back", danger: true }))) return;
    answer(e, "DECLINED");
  }
  // a yes on a day that is not free: both cannot be true
  const doubt = any ? events.filter(e => saidYes(e) && e.status !== "ONGOING" && evDays(e).some(d => d >= today && d <= last && !isFree(plan, d))) : [];
  const near = events.filter(e => canSayYes(e) && reaches(e, km)).map(e => ({ e, free: evDays(e).every(d => isFree(plan, d)) })).sort((a, b) => b.free - a.free || a.e.startAt.localeCompare(b.e.startAt));
  const lead = dowOf(today);

  return <div className="nu planPage">
    <header className="planHero">
      <div><h1>When are you free?</h1><p>Tap your free days once. We find the volunteering that fits and tell you.</p>
        <p className="planSum"><b className="pop" key={free.length}>{free.length}</b><span><span>{free.length === 1 ? "free day" : "free days"} in the next {data.days}</span><br/>{free.length ? <>Next: <strong>{free[0] === today ? "today" : niceDay(free[0])}</strong></> : "Tap a day to start"}</span></p></div>
      {wide && <AvScene free={free.length}/>}
    </header>

    {doubt.map(e => <section className="card doubt" key={e.id}><p>You {hasSeat(e) ? "have a seat at" : "said yes to"} <b>{e.title}</b> on <b>{niceDay(evDays(e)[0])}</b>, but that is not one of your free days.</p>
      <div><button type="button" className="b dark" onClick={() => change(p => evDays(e).forEach(d => { if (d >= today && d <= last) setDay(p, d, true); }))}>I'll come</button><button type="button" className="b light" onClick={() => cannotCome(e)}>I can't come</button></div></section>)}

    {endsSoon(data) && <section className="card doubt"><p><b>Say yes for me</b> turns off {data.autoUntil > today ? "tomorrow night" : "tonight"}. Do you want one more week?</p>
      <div><button type="button" className="b gold" onClick={async () => { try { const v = await sayYesForMe({ week: true }); setData(d => ({ ...d, ...v })); tell(v); } catch (e) { snack(e.message); } }}>One more week</button></div></section>}

    <div className="planCols">
      <section className="card planCal" aria-label="Your free days">
        <div className="planTop"><h2>{dayOf(today + "T12:00:00")} {monOf(today + "T12:00:00")[0] + monOf(today + "T12:00:00").slice(1).toLowerCase()} to {dayOf(last + "T12:00:00")} {monOf(last + "T12:00:00")[0] + monOf(last + "T12:00:00").slice(1).toLowerCase()}</h2><Saved state={state}/></div>
        {away ? <div className="awayBar" role="status"><span>{away === "first" ? "Tap the first day you are away." : <>Away from <b>{niceDay(away)}</b>. Now tap the last day.</>}</span><button type="button" className="b light" onClick={() => setAway(null)}>Cancel</button></div>
          : <div className="planChips">
            <button type="button" aria-pressed={allOf(WEEKEND)} onClick={() => tapMany(WEEKEND, "Weekends are not free any more.")}>Every weekend</button>
            <button type="button" aria-pressed={allOf(WEEK)} onClick={() => tapMany(WEEK, "All days are cleared.")}>Every day</button>
            {any && <button type="button" onClick={() => setAway("first")}>Exams or away</button>}
            {any && <button type="button" onClick={() => change(p => { p.dates.clear(); p.repeat.clear(); p.off.clear(); }, "All days are cleared.")}>Clear</button>}
          </div>}
        <div className={`cal ${away ? "is-away" : ""}`} role="group" aria-label="Tap a day to change it">
          {SHORT.map((d, i) => <button type="button" key={d} className="wd" aria-pressed={plan.repeat.has(WEEK[i])} disabled={!!away} title={`Free every ${LONG[i]}`} aria-label={`Free every ${LONG[i]}`} onClick={() => tapWeekday(i)}>{d}<Every/></button>)}
          {Array.from({ length: lead }).map((_, i) => <span key={"b" + i}/>)}
          {days.map((d, i) => {
            const on = isFree(plan, d), every = on && plan.repeat.has(weekday(d)), seat = seatOn(d), dot = !seat && openOn(d), yes = !seat && yesOn(d), n = Number(d.slice(8));
            return <button type="button" key={d} className={`day ${on ? "on" : ""} ${every ? "every" : ""} ${seat ? "seat" : ""} ${i === 0 ? "now" : ""} ${away === d ? "from" : ""}`} aria-pressed={on} onClick={() => tapDay(d)}
              aria-label={`${niceDay(d)}: ${seat ? `your seat at ${seat.title}` : on ? every ? "free every week" : "free" : "not free"}${yes ? ", you said yes to volunteering" : dot ? ", there is volunteering" : ""}`}>
              <small>{i === 0 ? "Today" : n === 1 ? monOf(d + "T12:00:00") : ""}</small><b>{n}</b>
              <i>{seat ? <Ticket/> : on ? every ? <Every/> : <Tick/> : null}</i>{(dot || yes) && <em className={yes ? "yes" : ""}/>}</button>; })}
        </div>
        <ul className="calKey"><li><i className="k on"><Tick/></i>Free</li><li><i className="k on"><Every/></i>Every week (tap Mon, Tue ...)</li><li><i className="k dot"/>Volunteering that day</li><li><i className="k seat"><Ticket/></i>Your seat</li></ul>
      </section>

      <div className="planSide">
        <NearYou list={near} any={any} onOpen={onOpen} onYes={e => answer(e, "ACCEPTED")}/>
        <Reach data={data} events={events} boxRef={rangeRef} onSaved={v => { setData(d => ({ ...d, ...v })); tell(v); loadEvents(); }}/>
        <SayYes data={data} onSaved={v => { setData(d => ({ ...d, ...v })); tell(v); }} needRange={() => { rangeRef.current?.scrollIntoView({ block: "center" }); snack("First choose how far you can go."); }}/>
      </div>
    </div>
  </div>;
}

/** Open volunteering in reach, the ones on free days first. One tap says yes. */
function NearYou({ list, any, onOpen, onYes }) {
  const [all, setAll] = useState(false), [busy, setBusy] = useState(null);
  const shown = all ? list : list.slice(0, 4), fits = shown.filter(x => x.free), rest = shown.filter(x => !x.free);
  const rows = part => <ul className="nearList">{part.map(({ e, free }) => <li key={e.id}>
        <button type="button" className="nearGo" onClick={() => onOpen(e.id)} aria-label={`Open ${e.title}`}><span className="date"><small>{on() ? shortDay(new Date(e.startAt)) : new Date(e.startAt).toLocaleDateString(loc(), { weekday: "short" })}</small><b>{dayOf(e.startAt)}</b><small>{monOf(e.startAt)}</small></span>
          <span className="what"><b>{e.title}</b><small>{clock(e.startAt)}{e.distanceKm != null ? `, ${kmText(e.distanceKm)} away` : ""}{e.openSeats > 0 ? <> · <strong>{e.openSeats} seat{e.openSeats === 1 ? "" : "s"} left</strong></> : null}</small>
            {any && <em className={free ? "ok" : ""}>{free ? "You are free" : "Not a free day"}</em>}</span></button>
        <button type="button" className="b gold" disabled={busy === e.id} onClick={async () => { setBusy(e.id); await onYes(e); setBusy(null); }}>I can come</button></li>)}</ul>;
  return <section className="card"><h2>{fits.length ? "On your free days" : "Near you"}</h2>
    {!list.length ? <p className="dim nearNone">{any ? "Nothing new right now. We tell you as soon as something fits your free days." : "Nothing is open right now. Tap your free days, and we tell you as soon as something fits."}</p>
      : <>{fits.length > 0 && rows(fits)}{fits.length > 0 && rest.length > 0 && <h2 className="nearOther">On other days</h2>}{rest.length > 0 && rows(rest)}</>}
    {list.length > shown.length && <button type="button" className="more" onClick={() => setAll(true)}>Show {list.length - shown.length} more</button>}
  </section>;
}

/** How far the student can go, from the nearest of their places. */
function Reach({ data, events, boxRef, onSaved }) {
  const [edit, setEdit] = useState(false), [text, setText] = useState(""), [busy, setBusy] = useState(""), [say, setSay] = useState("");
  const km = data.travelKm, known = events.filter(e => canSayYes(e) && (e.distanceKm != null || e.withinRange != null)), inReach = known.filter(e => reaches(e, km)).length;
  async function send(what, value) {
    setBusy(what); setSay("");
    try { onSaved(await api("/api/student/travel", { method: "PUT", body: JSON.stringify({ km: km ?? 20, ...value }) })); return true; }
    catch (e) { setSay(e.message); return false; } finally { setBusy(""); }
  }
  const home = async (area, lat, lng) => { if (await send("home", { area, lat, lng })) { setEdit(false); setText(""); showTick("Home saved"); } };
  function locate(what, then) {
    if (!navigator.geolocation) { setSay("This browser cannot share where you are. Type your area instead."); return; }
    setBusy(what); setSay("");
    navigator.geolocation.getCurrentPosition(p => then(p.coords.latitude, p.coords.longitude), () => { setBusy(""); setSay("Your location is switched off for this website. Type your area instead."); }, { timeout: 10000, maximumAge: 600000 });
  }
  const link = /^https?:/i.test(text.trim()), at = link ? coordsFromLink(text) : null, q = text.trim().toLowerCase();
  const found = !link && q.length > 1 ? PLACES.filter(p => p[0].toLowerCase().includes(q)).slice(0, 5) : [];
  const until = data.nowUntil && (on() ? when(new Date(data.nowUntil), "date") : new Date(data.nowUntil).toLocaleDateString(loc(), { day: "numeric", month: "short" }));
  return <section className="card reach" ref={boxRef}>
    <h2>How far can you go?</h2>
    <div className="kms" role="radiogroup" aria-label="How far you can go">{RANGES.map(r => <button type="button" role="radio" key={r} aria-checked={km === r} disabled={!!busy} onClick={() => send("km", { km: r })}>{r ? <><b>{r}</b> km</> : <b>Any</b>}</button>)}</div>
    {km == null ? <p className="dim">Not chosen yet, so you hear about everything, however far.</p> : known.length > 0 && <p className="dim">{inReach} of {known.length} open now {known.length === 1 ? "is" : "are"} close enough.</p>}
    <p className="from">Counted from the nearest: {data.homeArea ? <><b>{data.homeArea === "My home" || data.homeArea === "My place" ? "home" : `home (${data.homeArea})`}</b>, </> : null}<b>your college</b>{until ? <>, <b>where you are now</b> (until {until})</> : null}.</p>
    <div className="placeDo"><button type="button" className="b light" onClick={() => { setEdit(!edit); setSay(""); }}>{data.homeArea ? "Change home" : "Add your home"}</button>
      {until ? <button type="button" className="b light" disabled={!!busy} onClick={() => send("back", { spot: "clear" })}>I'm back</button>
        : <button type="button" className="b light" disabled={!!busy} onClick={() => locate("now", async (lat, lng) => { if (await send("now", { lat, lng, spot: "now" })) showTick("Saved for 3 days"); })}>{busy === "now" ? "Finding you..." : "I'm somewhere else now"}</button>}</div>
    {edit && <div className="placeBox"><input className="in" autoFocus value={text} onChange={e => { setText(e.target.value); setSay(""); }} placeholder="Type your area or paste a map link" aria-label="Your area or a Google Maps link"/>
      {found.map(([n, lat, lng]) => <button type="button" key={n} disabled={!!busy} onClick={() => home(n, lat, lng)}>{n}</button>)}
      {at && <button type="button" disabled={!!busy} onClick={() => home("My home", at[0], at[1])}>Use the place in this link</button>}
      {link && !at && <p className="dim">This link does not say where it is. Type your area or use where you are now.</p>}
      {!link && q.length > 1 && !found.length && <p className="dim">We don't have that area. Try the next bigger town, or use where you are now.</p>}
      <button type="button" className="here" disabled={!!busy} onClick={() => locate("here", (lat, lng) => home("My home", lat, lng))}>{busy === "here" ? "Finding you..." : "I'm at home now: use this place"}</button></div>}
    {say && <p className="bad" role="status">{say}</p>}
  </section>;
}

/** Tells the server: the switch on or off, or one more week. Used by the card, by the reminder on top and by the pop-up. */
export async function sayYesForMe(body) {
  const v = await api("/api/student/auto", { method: "PUT", body: JSON.stringify(body) });
  if (!v.joined?.length) showTick(!v.autoJoin ? "You answer yourself" : body.week ? `On until ${niceDay(v.autoUntil)}` : "We say yes for you, for one week");
  return v;
}
/** Does it turn off today or tomorrow? */
const endsSoon = data => !!data.autoJoin && !!data.autoUntil && data.autoUntil <= addDays(data.from, 1);
/** The app says yes for the student, for one week at a time. They are told each time and can still say no. */
function SayYes({ data, onSaved, needRange }) {
  const [busy, setBusy] = useState(false), on = !!data.autoJoin;
  async function send(body) {
    if (body.on && data.travelKm == null) { needRange(); return; }
    setBusy(true);
    try { onSaved(await sayYesForMe(body)); } catch (e) { snack(e.message); } finally { setBusy(false); }
  }
  return <section className="card sayYes"><div><h2>Say yes for me</h2><p className="dim">When something is on a free day and close enough, we say yes for you and tell you. You can still say no.</p></div>
    <button type="button" role="switch" aria-checked={on} aria-label="Say yes for me" className="sw" disabled={busy} onClick={() => send({ on: !on })}><i/></button>
    {on && data.autoUntil && <div className="yesWeek"><p>On until <b>{niceDay(data.autoUntil)}</b>. Then it turns off by itself.</p>{data.autoMore && <button type="button" className={`b ${endsSoon(data) ? "gold" : "light"}`} disabled={busy} onClick={() => send({ week: true })}>One more week</button>}</div>}
    {!on && <p className="yesWeek dim">It stays on for one week.</p>}</section>;
}

/* For the office, while planning: on which day can the most students come? */
export function PlannerPanel({ id, zones, startAt, endAt, capacity, lat, lng, onPick }) {
  const z = zones.join(", "), geo = lat !== "" && lat != null && lng !== "" && lng != null ? `&lat=${lat}&lng=${lng}` : "", self = id ? `&event=${id}` : "";
  const [heat, setHeat] = useState(null), [check, setCheck] = useState(null);
  useEffect(() => { let on = true; setHeat(null); api(`/api/office/availability/heatmap?zones=${encodeURIComponent(z)}${geo}${self}`).then(v => on && setHeat(v)).catch(() => on && setHeat({ error: true })); return () => { on = false; }; }, [z, geo, self]);
  useEffect(() => {
    if (!startAt) { setCheck(null); return; }
    let on = true;
    const t = setTimeout(() => {
      const end = endAt && new Date(endAt) > new Date(startAt) ? `&end=${encodeURIComponent(new Date(endAt).toISOString())}` : "";
      api(`/api/office/availability/check?start=${encodeURIComponent(new Date(startAt).toISOString())}${end}&zones=${encodeURIComponent(z)}${geo}${self}`).then(v => on && setCheck(v)).catch(() => on && setCheck(null));
    }, 300);
    return () => { on = false; clearTimeout(t); };
  }, [startAt, endAt, z, geo, self]);
  function pick(date) {
    const start = new Date(`${date}T${startAt ? startAt.slice(11, 16) : "09:00"}`), len = startAt && endAt ? Math.max(3600e3, new Date(endAt) - new Date(startAt)) : 3 * 3600e3;
    onPick(localInput(start), localInput(new Date(start.getTime() + len)));
  }
  const chosen = startAt ? startAt.slice(0, 10) : null, seats = Number(capacity) || 0;
  // students need a few days to answer, and a day with something else planned splits them
  const best = heat?.days ? heat.days.slice(3).filter(d => d.free > 0).sort((a, b) => (a.others.length > 0) - (b.others.length > 0) || b.free - a.free || a.date.localeCompare(b.date)).slice(0, 3) : [];
  const on = heat?.days?.find(d => d.date === chosen);
  const parts = check ? [["f", check.free, "can come"], ["b", check.busy, "have another seat then"], ["t", check.tooFar, "live too far away"], ["n", check.notFree, "are not free"], ["u", check.unknown, "have not told us yet"]].filter(x => x[1] > 0) : [];
  return <div className="nu planOffice">
    <div className="planTop"><h2>Which day suits most students?</h2></div>
    <p className="dim">{!heat ? "Reading the free days..." : heat.error ? "The free days could not be read. You can still choose a day yourself." : <>{heat.withAvailability} of {heat.total} students in {z || "all zones"} told us their free days. The number is how many can come. Tap a day to use it.{geo ? "" : " Add the map link of the place to count only students who live close enough."}</>}</p>
    {best.length > 0 && <div className="bestDays"><span>Best</span>{best.map(d => <button type="button" key={d.date} aria-pressed={chosen === d.date} onClick={() => pick(d.date)}>{niceDay(d.date)} <b>{d.free}</b></button>)}<small>Enough time to answer{best.every(d => !d.others.length) ? ", and nothing else that day" : ""}</small></div>}
    {heat?.days && <div className="cal office">
      {SHORT.map(d => <span key={d} className="wd">{d}</span>)}
      {Array.from({ length: dowOf(heat.days[0].date) }).map((_, i) => <span key={"b" + i}/>)}
      {heat.days.map((d, i) => { const n = Number(d.date.slice(8)), lvl = heat.best ? d.free / heat.best : 0;
        return <button type="button" key={d.date} className={`day ${chosen === d.date ? "on" : ""} ${lvl > .55 ? "strong" : ""}`} style={{ "--a": (lvl ? .08 + .84 * lvl : 0).toFixed(2) }} title={d.others.length ? `Also that day: ${d.others.join(", ")}` : ""} aria-pressed={chosen === d.date}
          aria-label={`${niceDay(d.date)}: ${d.free} students can come${d.others.length ? `, also that day: ${d.others.join(", ")}` : ""}`} onClick={() => pick(d.date)}>
          <small>{i === 0 ? "Today" : n === 1 ? monOf(d.date + "T12:00:00") : ""}</small><b>{n}</b><i>{d.free}</i>{d.others.length > 0 && <em/>}</button>; })}
    </div>}
    {check && <div className="planCheck" role="status">
      <p><b>{niceDay(chosen)}, {clock(startAt)}: {check.free} {check.free === 1 ? "student" : "students"} can come</b>{seats > 0 && <span className={check.free >= seats ? "ok" : "low"}>{check.free >= seats ? `enough for ${seats} ${seats === 1 ? "seat" : "seats"}` : `fewer than the ${seats} seats`}</span>}</p>
      {check.total > 0 && <div className="planBar" aria-hidden="true">{parts.map(([k, n]) => <i key={k} className={k} style={{ flexGrow: n }}/>)}</div>}
      <ul>{parts.map(([k, n, t]) => <li key={k}><i className={k}/>{n} {t}</li>)}</ul>
      {on?.others.length > 0 && <p className="dim">Also that day: {on.others.join(", ")}.</p>}
    </div>}
  </div>;
}
