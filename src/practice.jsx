import React, { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { api, askConfirm, ExcelButton, Failed, post, showTick, Skeleton, snack, useWhileVisible } from "./shared.jsx";
import { Count, CountUp, DateTile, Ico, points, seats as seatsOf, whyThem } from "./parts.jsx";
import { ShowQr, useFullScreen } from "./attendance.jsx";
import { QrImage } from "./qr.jsx";
import { AllCertificates, Paper } from "./certificate.jsx";
import { TurnHero } from "./turn.jsx";
import Thousand from "./thousand.jsx";
import { AskPanel } from "./ask.jsx";
import "./show.css";

/* The practice run on the big screen: the whole way of a volunteering as a story, one screen and one gold button at a time. On top it always says
   whose turn it is: the office, the zone in-charge, the anchor, the students, or the planner by itself. Sample students do what students do,
   everybody in the room can join with a phone, and all of it runs through the same rules as a real volunteering (see PracticeService). */
const ROLES = { office: ["office", "Maatram office"], zone: ["pin", "Zone in-charge"], anchor: ["shield", "Anchor"], students: ["people", "Students"], auto: ["bolt", "By itself"] };
export const Role = ({ k }) => <p className={`role r-${k}`}><Ico n={ROLES[k][0]}/>{ROLES[k][1]}</p>;
const SCENES = [["plan", "Plan"], ["send", "Send"], ["check", "Check"], ["yes", "Say yes"], ["seats", "Seats"], ["coming", "Coming?"], ["venue", "Attendance"], ["papers", "Certificate"], ["count", "Count"], ["next", "Next turn"]];
const pause = ms => new Promise(r => setTimeout(r, ms)), plain = t => t.replace(/^Practice: /, ""), first = n => n.split(" ")[0];
const ORDER = "The order is always the same: the lowest count goes first. With the same count, whoever missed a seat or was there last time stands behind the others, then the zones, colleges and years take turns, then more points, then A to Z.";
/** What the AI may read about the run: the names on the screen with their numbers. Samples and guests only, never real students. */
const asText = (s, step) => [`Practice run on the screen: ${plain(s.title)}, volunteering number ${s.round} of this run. ${seatsOf(s.capacity)}, ${s.rows.filter(r => !r.gaveBack && r.status).length} students said yes. The story is at the step "${step}".`,
  ...[...s.rows].sort((a, b) => (a.place ?? 99) - (b.place ?? 99)).map(r => `${r.place ?? "-"}. ${r.name}${r.phone ? " (a guest in this room)" : `, ${r.college}`}: ${r.gaveBack ? "gave the seat back in time" : r.mark === "PRESENT" ? "was there" : r.mark === "ABSENT" ? "had a seat and did not come" : r.status === "SELECTED" ? "has a seat" : r.why ? "waits" : "said yes, the seats are not given yet"}${r.why?.count != null ? `; a count of ${r.why.count} and ${r.why.points ?? 0} points when the seats were given; what decided: ${whyThem(r.why, r.status === "SELECTED")}` : ""}${r.count != null ? `; a count of ${r.count} now` : ""}`)].join("\n");
/** Where the story is. Most of it the server knows; what is only looked at (coming, count) is remembered here. */
function sceneOf(s, look) {
  if (s.round > 1) return "next";
  switch (s.status) {
    case "DRAFT": return "send";
    case "PUBLISHED": return s.newcomer && !s.newcomer.checked && !s.rows.length ? "check" : "yes";
    case "ALLOCATED": return look === "coming" || s.rows.some(r => r.gaveBack || (r.sure && !r.phone)) ? "coming" : "seats";
    case "ONGOING": return "venue";
    default: return look === "count" ? "count" : "papers";
  }
}

const IDEAS = [["Palm seed plantation", "Adyar river bank, Chennai"], ["Tele verification", "Maatram office, Chennai"], ["Awareness camp", "Government school, Tambaram"]];
/** One volunteering as everybody will see it. */
const Card = ({ title, venue, seats, startAt, note }) => <div className="prTicket"><DateTile iso={startAt}/><div><b>{title || "No name yet"}</b><span><Ico n="pin"/>{venue || "No place yet"}</span><span><Ico n="seat"/>{seatsOf(seats)}</span></div>{note && <em>{note}</em>}</div>;
/** The seats, filling one after the other. */
function Seats({ s, rows, ticks }) {
  const list = [...rows.filter(r => r.status === "SELECTED")].sort((a, b) => (a.place ?? 99) - (b.place ?? 99));
  return <ol className={`seatGrid ${s.capacity > 12 ? "many" : ""}`} aria-label={`${list.length} of ${seatsOf(s.capacity)} are taken`}>{Array.from({ length: Math.max(s.capacity, list.length) }, (_, i) => { const r = list[i];
    return <li key={r ? r.id : `free${i}`} className={r ? `full ${r.phone ? "here" : ""} ${ticks && r.sure ? "sure" : ""}` : ""} style={{ "--i": i }}><Ico n="seat"/><b>{r ? first(r.name) : ""}</b>{ticks && r && <i aria-hidden="true">{r.sure ? "\u2713" : "?"}</i>}</li>; })}</ol>;
}
const Bar = ({ n, of }) => <div className="prBar" aria-hidden="true"><i style={{ "--p": of ? Math.min(1, n / of) : 0 }}/></div>;
/** A phone with something on it. */
const Phone = ({ name, tone = "", children }) => <figure className={`prPhone ${tone}`}><div>{children}</div><figcaption>{name}</figcaption></figure>;

export default function Practice({ go }) {
  const [s, setS] = useState(undefined), [failed, setFailed] = useState(false), [busy, setBusy] = useState(false), [playing, setPlaying] = useState(null), [look, setLook] = useState(null), [plan, setPlan] = useState(null), [big, setBig] = useState(false), [paper, setPaper] = useState(null), [asking, setAsking] = useState(false);
  const here = useRef(true), now = useRef(null), playingRef = useRef(null), [isFull, toggleFull] = useFullScreen(); playingRef.current = playing;
  useEffect(() => { here.current = true; return () => { here.current = false; now.current = null; }; }, []);
  const url = s?.id && `/api/office/practice/${s.id}`, leave = () => { if (isFull) toggleFull(); go("events"); };
  const load = async () => { try { const r = await api(s?.id ? url : "/api/office/practice", { quiet: true }); if (here.current && !now.current) { setS(r.id ? r : null); setFailed(false); } } catch (e) { if (e.status === 404) setS(null); else if (!s) setFailed(true); } };
  useWhileVisible(load, 2500, s !== null && !playing);
  const scene = s && sceneOf(s, look);
  useEffect(() => { if (scene !== "papers" || paper?.of === s.id) return; api(`/api/office/events/${s.id}/certificates`, { quiet: true }).then(l => here.current && setPaper({ of: s.id, list: l })).catch(() => {}); }, [scene, s?.id]);

  const blank = { title: IDEAS[0][0], venue: IDEAS[0][1], seats: 8 };
  async function create() { setBusy(true); try { setLook(null); setS(await post("/api/office/practice", plan)); setPlan(null); } catch (e) { snack(e.message); } finally { setBusy(false); } }
  /** One step, or a step that goes on by itself until every sample student has done it. */
  async function run(step, n = 1, wait = 0) {
    if (now.current) return; now.current = step; setPlaying(step);
    try { for (;;) { const r = await post(`${url}/${step}?n=${n}`, undefined, { quiet: true }); if (!here.current) return; setS(r); if (!wait || !r.more || now.current !== step) break; await pause(wait); } }
    catch (e) { snack(e.message); } finally { now.current = null; if (here.current) setPlaying(null); }
  }
  async function next(step) { if (now.current) { now.current = null; await pause(60); while (playingRef.current) await pause(60); } await run(step); }
  async function clear(then) { setBusy(true); try { await api(url, { method: "DELETE" }); setS(null); setLook(null); setPaper(null); then?.(); } catch (e) { snack(e.message); } finally { setBusy(false); } }
  const again = async () => { if (await askConfirm("Everything of this run is deleted, and a new one starts.", { title: "Start again?", confirmText: "Start again" })) { now.current = null; clear(() => setPlan(blank)); } };

  if (big) return <Thousand onClose={() => setBig(false)} foot={s && <button type="button" className="b light big" disabled={busy} onClick={() => clear(leave)}>Delete it and close</button>}/>;
  if (s === undefined) return <div className="nu">{failed ? <Failed onRetry={load}/> : <Skeleton rows={4}/>}</div>;
  if (s === null && !plan) return <div className="nu practiceStart">
    <button type="button" className="back" onClick={() => go("events")}>&larr; All volunteering</button>
    <section className="card act next"><h1>Show how it works</h1><p>One volunteering from the first idea to the certificate, in five minutes. Everybody in the room can join with a phone.</p>
      <ol className="psSteps">{[["office", "plans it"], ["zone", "sends it to the students"], ["anchor", "checks somebody new"], ["students", "say yes, come, and get a certificate"], ["auto", "fills the seats, so everybody gets a turn"]].map(([k, t]) => <li key={k} className={`s-${k}`}><Ico n={ROLES[k][0]}/><small>{ROLES[k][1]}</small><b>{t}</b></li>)}</ol>
      <div className="do"><button type="button" className="b gold big" onClick={() => setPlan(blank)}>Start the story</button><button type="button" className="b light big" onClick={() => setBig(true)}>1,000 students, 50 seats</button><button type="button" className="b light big" onClick={() => setAsking(true)}><Ico n="spark"/>Ask the AI</button></div></section>{asking && createPortal(<AskPanel onClose={() => setAsking(false)}/>, document.body)}
    <p className="dim">The students are samples and the rules are the real ones. No real student hears about it and nothing counts. You delete it with one tap, or it goes by itself after 8 hours.</p></div>;

  const at = s ? SCENES.findIndex(x => x[0] === scene) : 0;
  const steps = <ol className="prSteps" aria-label="Steps">{SCENES.map(([k, t], i) => <li key={k} className={i < at ? "done" : i === at ? "now" : ""} aria-current={i === at ? "step" : undefined}><i>{i < at ? "\u2713" : i + 1}</i><span>{t}</span></li>)}</ol>;
  const frame = (title, main, side, foot, tools, more) => createPortal(<div className={`nu full practice in-${scene || "plan"}`} role="dialog" aria-modal="true" aria-label="Practice run">
    <header><div><small>Practice run, nothing here counts</small><b>{title}</b></div>{steps}
      <div className="sqTools">{tools}{toggleFull && <button type="button" className="b light fullBtn" onClick={toggleFull}>{isFull ? "Smaller" : "Full screen"}</button>}<button type="button" className="x" onClick={s ? leave : () => setPlan(null)} aria-label="Close">&#10005;</button></div></header>
    <div className="prBody"><section className="prMain" key={`${scene}${s?.round || 0}`}>{main}</section>{side}</div>
    <footer>{foot}</footer>{more}</div>, document.body);

  if (s === null) {                                                                        // the office writes it down
    const set = (k, v) => setPlan(p => ({ ...p, [k]: v })), day = new Date(); day.setDate(day.getDate() + 2); day.setHours(9, 0, 0, 0);
    return frame("A new volunteering", <><Role k="office"/><h1>The office plans a volunteering</h1>
      <div className="prForm"><div className="chips">{IDEAS.map(([t, v]) => <button type="button" key={t} aria-pressed={plan.title === t} onClick={() => setPlan(p => ({ ...p, title: t, venue: v }))}>{t}</button>)}</div>
        <label className="lab">Name<input className="in" value={plan.title} maxLength={80} onChange={e => set("title", e.target.value)}/></label><label className="lab">Where<input className="in" value={plan.venue} maxLength={120} onChange={e => set("venue", e.target.value)}/></label>
        <div className="prSeats"><span>Seats</span><button type="button" className="b light" aria-label="One seat less" disabled={plan.seats <= 2} onClick={() => set("seats", plan.seats - 1)}>&minus;</button><b>{plan.seats}</b><button type="button" className="b light" aria-label="One seat more" disabled={plan.seats >= 14} onClick={() => set("seats", plan.seats + 1)}>+</button></div></div></>,
      <section className="prSide"><p className="prCap">This is what it will look like</p><Card {...plan} startAt={day} note="Nobody has seen it yet"/></section>,
      <button type="button" className="b gold big" disabled={busy || !plan.title.trim() || !plan.venue.trim()} onClick={create}>{busy ? "One moment…" : "Create it"}</button>);
  }

  const rows = s.rows, yes = rows.filter(r => !r.gaveBack && r.status), seated = rows.filter(r => r.status === "SELECTED"), sure = seated.filter(r => r.sure).length, came = rows.filter(r => r.mark === "PRESENT"), away = rows.filter(r => r.mark === "ABSENT"), phones = rows.filter(r => r.phone).length, back = rows.find(r => r.gaveBack);
  const ev = { id: s.id, title: s.title }, card = <Card title={plain(s.title)} venue={s.venue} seats={s.capacity} startAt={s.startAt}/>, new1 = s.newcomer, waited = rows.filter(r => r.status && r.status !== "SELECTED" && !r.gaveBack);
  if (scene === "venue") return <ShowQr ev={{ id: s.id, title: plain(s.title) }} who={<Role k="zone"/>} onAdd={load} onClose={leave} pace={2000} foot={<>
    {s.more && <button type="button" className="b gold big" disabled={!!playing} onClick={() => run("arrive", 1, 900)}>{playing === "arrive" ? "They are scanning…" : "Let the students scan"}</button>}
    <button type="button" className={`b big ${s.more ? "light" : "gold"}`} disabled={playing === "finish"} onClick={() => next("finish")}>Finish the volunteering</button></>}/>;

  /** The students in their order, each with what decided. */
  const tag = r => scene === "yes" ? null : r.gaveBack ? ["no", "Can't come"] : scene === "papers" ? (r.mark === "PRESENT" ? ["yes", "Present"] : r.mark === "ABSENT" ? ["no", "Absent"] : null) : r.status === "SELECTED" ? (scene === "coming" ? (r.sure ? ["yes", "Coming"] : ["ask", "Asked"]) : ["yes", "Seat"]) : r.before > 0 ? ["off", "Was there"] : r.status === "WAITLISTED" ? ["ask", "Waiting"] : ["off", "Next time"];
  const list = scene === "yes" ? [...rows].sort((a, b) => String(b.at).localeCompare(String(a.at))) : scene === "papers" ? rows.filter(r => r.status === "SELECTED" || r.mark).sort((a, b) => (a.mark === "ABSENT") - (b.mark === "ABSENT")) : [...rows].sort((a, b) => (b.status === "SELECTED") - (a.status === "SELECTED") || (a.place ?? 99) - (b.place ?? 99));
  const line = ["seats", "coming", "next"].includes(scene), names = <section className="prList" aria-live="polite">{!list.length ? <p className="dim">The names appear here.</p> : <ol key={scene === "yes" ? "yes" : `${scene}${s.round}`}>{list.map((r, i) => { const t = tag(r);
    return <li key={r.id} className={`${t ? `t-${t[0]}` : ""} ${r.phone ? "phone" : ""}`} style={{ "--i": line && scene !== "coming" ? i : 0 }}>{line && <i>{r.place ?? "+"}</i>}<div><b>{r.name}{r.phone && <em>in this room</em>}{scene === "yes" && r.name === new1?.name && <em className="new">just checked</em>}</b><small>{line && r.gaveBack ? "Gave the seat back in time, that costs nothing" : line && r.why ? whyThem(r.why, r.status === "SELECTED") : r.college}</small></div>{line && scene !== "coming" && r.why?.count != null && <Count n={r.why.count}/>}{t && <span className="prTag">{t[1]}</span>}</li>; })}</ol>}</section>;
  // questions about the names on the screen; the planner's own reason is the answer when the AI is not there
  const why = (r, q) => r && ({ q, name: first(r.name), say: `**${r.name}:** ${whyThem(r.why, r.status === "SELECTED")}.\n${ORDER}` }), given = rows.filter(r => r.why?.by && !r.gaveBack), rests = given.find(r => r.status !== "SELECTED" && r.why.by === "COUNT"), waits = given.find(r => r.status !== "SELECTED" && r.why.by !== "COUNT"), goes = [...given].reverse().find(r => r.status === "SELECTED");
  const own = !line ? [] : [rests && why(rests, `Why does ${first(rests.name)} not go again?`), waits && why(waits, `Why does ${first(waits.name)} have to wait?`), goes && why(goes, `Why does ${first(goes.name)} have a seat?`)].filter(Boolean).slice(0, 2);
  const tools = <><button type="button" className="b light fullBtn askBtn" onClick={() => setAsking(true)}><Ico n="spark"/>Ask the AI</button><button type="button" className="b light fullBtn" disabled={busy} onClick={again}>Start again</button></>;
  const show = (main, side, foot) => frame(plain(s.title), main, side, foot, tools, asking && <AskPanel own={own} people={given.map(r => why(r, ""))} list={() => asText(s, SCENES[at][1])} onClose={() => setAsking(false)}/>);
  const everybody = s.had >= rows.length;

  switch (scene) {
    case "send": return show(<><Role k="zone"/><h1>The zone in-charge gets it, and sends it to the students</h1><p className="prSay">One tap. Everybody who can come hears about it on the phone.</p>{card}</>,
      <section className="prSide"><p className="prCap">The phones of the students</p><Phones/></section>,
      <button type="button" className="b gold big" disabled={!!playing} onClick={() => run("send")}>Send it to the students</button>);
    case "check": return show(<><Role k="anchor"/><h1>Somebody new wants to come too</h1><p className="prSay">The anchor of the college checks every new student once. Then they can say yes to everything.</p></>,
      <section className="prSide"><Phones on/><div className="prNew"><span aria-hidden="true">{new1.name.split(" ").map(x => x[0]).join("")}</span><div><b>{new1.name}</b><small>{new1.college}</small><small>{new1.degree}, {new1.batch}</small></div></div></section>,
      <button type="button" className="b gold big" disabled={!!playing} onClick={async () => { await run("verify"); showTick(`${first(new1.name)} is verified`); }}>Yes, this is our student</button>);
    case "yes": return show(<><Role k="students"/><div className="prNum"><b><CountUp value={yes.length}/></b><span>said yes for {seatsOf(s.capacity)}</span></div><Bar n={yes.length} of={s.capacity}/>
        <div className="prJoin"><QrImage quiet={2} text={`${window.location.origin}/p/${s.join}`} label="Join the practice run"/><div><h2>Join with your phone</h2><p>Point the camera at it and say yes. Nothing to install.</p>{phones > 0 && <p className="good"><b>{phones}</b> {phones === 1 ? "phone has" : "phones have"} joined</p>}</div></div></>, names,
      <>{s.more && <button type="button" className={`b big ${yes.length < s.capacity ? "gold" : "light"}`} disabled={!!playing} onClick={() => run("yes", 1, 420)}>{playing === "yes" ? "They are answering…" : "Let the students answer"}</button>}
        <button type="button" className={`b big ${yes.length < s.capacity ? "light" : "gold"}`} disabled={!yes.length || playing === "seats"} onClick={() => next("seats")}>Fill the seats</button></>);
    case "seats": return show(<><Role k="auto"/><h1>{seatsOf(s.capacity)}, {yes.length} students. Who goes?</h1><Seats s={s} rows={rows}/>
        <ol className="prRule"><li><b>The lowest count first.</b> It says how often somebody was there.</li><li><b>The same count?</b> Whoever missed a seat, or was there last time, goes behind.</li><li><b>Still the same?</b> The colleges take turns, then the years, then more points, then A to Z.</li></ol></>, names,
      <button type="button" className="b gold big" onClick={() => { setLook("coming"); run("coming", 1, 900); }}>Ask them: are you coming?</button>);
    case "coming": return show(<><Role k="students"/><h1>{sure} of {s.capacity} are coming</h1><Seats s={s} rows={rows} ticks/><p className="prSay">{back ? <><b>{back.name}</b> can't come. The next student has the seat at once.</> : "Everybody with a seat is asked: are you coming?"}</p></>, names,
      <>{s.more && !playing && <button type="button" className="b light big" onClick={() => run("coming", 1, 900)}>Ask the others</button>}<button type="button" className="b gold big" disabled={playing === "day"} onClick={() => next("day")}>Start the volunteering</button></>);
    case "papers": return show(<><Role k="students"/><h1>{came.length} came. Each one gets a certificate from Maatram.</h1>{paper?.of === s.id && paper.list[0] ? <div className="certPaper big"><Paper c={paper.list[0]}/></div> : <Skeleton rows={4}/>}
        <div className="do"><AllCertificates ev={ev}/><ExcelButton className="b light" path={`/api/office/events/${s.id}/report.xlsx`} name="maatram-practice-report.xlsx" label="The report (Excel)"/></div></>, names,
      <button type="button" className="b gold big" onClick={() => setLook("count")}>What do they get for it?</button>);
    case "count": { const was = came.find(r => r.count > 0) || seated[0], wait = waited.find(r => !r.count) || waited[0];
      return show(<><Role k="students"/><h1>Points, and a higher count</h1><ul className="prWays">
          <li className="up"><span>+1</span><div><b>{came.length} were there</b><p>Their count goes up, and each one gets {points(s.worth)}: 5 for coming, {s.worth - 5} for the work.</p></div></li>
          <li className="zero"><span>0</span><div><b>{waited.length} got no seat</b><p>Their count stays the lowest, so they go first the next time.</p></div></li>
          {away.length > 0 && <li className="bad"><span>0</span><div><b>{away.map(r => first(r.name)).join(", ")} did not come</b><p>With the same count the others go first, until {away.length === 1 ? "this student comes" : "they come"}.</p></div></li>}</ul>
          <p className="prSay"><b>So everybody goes once before anybody goes twice.</b> Points show what somebody did. They never beat a lower count.</p></>,
        <section className="prSide phones2">{was && <Phone name={`${first(was.name)} was there`} tone="up"><TurnHero small a={{ count: was.count ?? 1 }}/></Phone>}{wait && <Phone name={`${first(wait.name)} got no seat`}><TurnHero small a={{ count: wait.count ?? 0 }}/></Phone>}</section>,
        <button type="button" className="b gold big" disabled={!!playing} onClick={() => run("again")}>The next volunteering</button>); }
    default: return show(<><Role k="auto"/><h1>The next one: {plain(s.title)}. Who goes now?</h1><Seats s={s} rows={rows}/><div className="prNum small"><b><CountUp value={s.had}/></b><span>of {rows.length} have had a turn</span></div><Bar n={s.had} of={rows.length}/>
        <p className="prSay">{everybody ? <><b>After {s.round} volunteering everybody had a turn.</b> Nobody was forgotten.</> : "Whoever was there has a higher count now. So it is somebody else's turn."}</p></>, names,
      everybody ? <button type="button" className="b gold big" onClick={() => setBig(true)}>And with 1,000 students?</button> : <button type="button" className="b gold big" disabled={!!playing} onClick={() => run("again")}>And the next one</button>);
  }
}

/** Phones that ring when the message is out. */
const Phones = ({ on }) => <div className={`phones ${on ? "on" : ""}`} aria-hidden="true">{Array.from({ length: 18 }, (_, i) => <i key={i} style={{ "--i": i }}><Ico n="phone"/></i>)}<b>{on ? "18 students got the message" : "Nobody knows about it yet"}</b></div>;
