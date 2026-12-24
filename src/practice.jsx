import React, { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { api, askConfirm, ExcelButton, Failed, post, Skeleton, snack, useWhileVisible } from "./shared.jsx";
import { CountUp, creditTone, Ico, whyThem } from "./parts.jsx";
import { ShowQr, useFullScreen } from "./attendance.jsx";
import { QrImage } from "./qr.jsx";
import { AllCertificates } from "./certificate.jsx";
import "./show.css";

/* The practice run on the big screen: one button leads through a whole volunteering. Sample students do what students do, everybody in the
   room can join with a phone, and all of it runs through the same rules as a real volunteering (see PracticeService on the server). */
const STEPS = ["Say yes", "Seats", "Who comes", "At the venue", "Report"], pause = ms => new Promise(r => setTimeout(r, ms));
const stageOf = (s, asking) => ({ PUBLISHED: 0, ALLOCATED: asking || s.rows.some(r => r.gaveBack || (r.sure && !r.phone)) ? 2 : 1, ONGOING: 3, COMPLETED: 4 })[s.status] ?? 0;

export default function Practice({ go }) {
  const [s, setS] = useState(undefined), [failed, setFailed] = useState(false), [busy, setBusy] = useState(false), [playing, setPlaying] = useState(null), [asking, setAsking] = useState(false);
  const here = useRef(true), now = useRef(null), [isFull, toggleFull] = useFullScreen();
  useEffect(() => { here.current = true; return () => { here.current = false; now.current = null; }; }, []);
  const url = s?.id && `/api/office/practice/${s.id}`, leave = () => { if (isFull) toggleFull(); go("events"); };
  const load = async () => { try { const r = await api(s?.id ? url : "/api/office/practice", { quiet: true }); if (here.current && !now.current) { setS(r.id ? r : null); setFailed(false); } } catch (e) { if (e.status === 404) setS(null); else if (!s) setFailed(true); } };
  useWhileVisible(load, 2500, s !== null && !playing);
  async function begin() { setBusy(true); try { setAsking(false); setS(await post("/api/office/practice")); } catch (e) { snack(e.message); } finally { setBusy(false); } }
  /** One step, or a step that goes on by itself until every sample student has done it. */
  async function run(step, n = 1, wait = 0) {
    if (now.current) return; now.current = step; setPlaying(step);
    try { for (;;) { const r = await post(`${url}/${step}?n=${n}`, undefined, { quiet: true }); if (!here.current) return; setS(r); if (!wait || !r.more || now.current !== step) break; await pause(wait); } }
    catch (e) { snack(e.message); } finally { now.current = null; if (here.current) setPlaying(null); }
  }
  async function next(step) { if (now.current) { now.current = null; await pause(60); while (playingRef.current) await pause(60); } run(step); }
  const playingRef = useRef(null); playingRef.current = playing;
  async function clear(then) { setBusy(true); try { await api(url, { method: "DELETE" }); setS(null); setAsking(false); then?.(); } catch (e) { snack(e.message); } finally { setBusy(false); } }

  const again = async () => { if (await askConfirm("Everything of this run is deleted, and a new one starts.", { title: "Start again?", confirmText: "Start again" })) { now.current = null; clear(begin); } };

  if (s === undefined) return <div className="nu">{failed ? <Failed onRetry={load}/> : <Skeleton rows={4}/>}</div>;
  if (s === null) return <div className="nu practiceStart">
    <button type="button" className="back" onClick={() => go("events")}>&larr; All volunteering</button>
    <section className="card act next"><h1>Show how it works</h1><p>A whole volunteering in five minutes, with sample students. Everybody in the room can join with a phone. The rules are the real ones.</p>
      <ol className="psSteps">{[["people", "Students say yes"], ["star", "The seats are given, each with a reason"], ["clock", "One can't come, the next moves up"], ["pin", "They scan one QR at the venue"], ["medal", "Report and certificates"]].map(([i, t], k) => <li key={t}><span>{k + 1}</span><Ico n={i}/><b>{t}</b></li>)}</ol>
      <div className="do"><button type="button" className="b gold big" disabled={busy} onClick={begin}>{busy ? "Getting ready…" : "Start"}</button></div></section>
    <p className="dim">No real student hears about it and nothing counts. You delete it with one tap, or it goes by itself after 8 hours.</p></div>;

  const stage = stageOf(s, asking), rows = s.rows, yes = rows.filter(r => !r.gaveBack && r.status), seated = rows.filter(r => r.status === "SELECTED"), sure = seated.filter(r => r.sure).length, came = rows.filter(r => r.mark === "PRESENT").length, away = rows.filter(r => r.mark === "ABSENT");
  const ev = { id: s.id, title: s.title }, joinUrl = `${window.location.origin}/p/${s.join}`, phones = rows.filter(r => r.phone).length;
  if (stage === 3) return <ShowQr ev={ev} onAdd={load} onClose={leave} pace={2000} foot={<>
    {s.more && <button type="button" className="b dark big" disabled={!!playing} onClick={() => run("arrive", 1, 900)}>{playing === "arrive" ? "They are arriving…" : "Let the students arrive"}</button>}
    <button type="button" className={`b big ${s.more ? "light" : "gold"}`} disabled={playing === "finish"} onClick={() => next("finish")}>Finish</button></>}/>;


  const main = stage === 0 ? <><div className="prJoin"><QrImage quiet={2} text={joinUrl} label="Join the practice run"/><div><h2>Join with your phone</h2><p>Point the camera at it and say yes. Nothing to install.</p>{phones > 0 && <p className="good"><b>{phones}</b> {phones === 1 ? "phone has" : "phones have"} joined</p>}</div></div>
      <div className="prNum"><b><CountUp value={yes.length}/></b><span>said yes for {s.capacity} seats</span></div></>
    : stage === 1 ? <><h1>{s.capacity} seats, {yes.length} students. Who gets one?</h1><ol className="prRule"><li><b>Most credits first.</b> Waiting earns credits, a seat costs 100.</li><li><b>Same credits?</b> More volunteering points first.</li><li><b>Still the same?</b> A draw.</li></ol><p className="dim">Volunteering makes credits grow up to twice as fast.</p></>
    : stage === 2 ? <><div className="prNum"><b><CountUp value={sure}/></b><span>of {s.capacity} are coming</span></div><p className="prSay">{rows.some(r => r.gaveBack) ? <><b>{rows.find(r => r.gaveBack).name}</b> can't come. The next student has the seat at once.</> : "Everybody with a seat is asked: are you coming?"}</p></>
    : <><div className="prNum"><b><CountUp value={came}/></b><span>of {seated.length} came</span></div><p className="prSay">{away.length ? <>{away.map(r => r.name).join(", ")} did not come. The next time others go first.</> : "Everybody came."}</p>
      <div className="do"><ExcelButton className="b light" path={`/api/office/events/${s.id}/report.xlsx`} name="maatram-practice-report.xlsx" label="The report (Excel)"/><AllCertificates ev={ev}/></div></>;
  const button = stage === 0 ? <>{s.more && <button type="button" className={`b big ${yes.length < s.capacity ? "gold" : "light"}`} disabled={!!playing} onClick={() => run("yes", 1, 450)}>{playing === "yes" ? "They are answering…" : "Let the students answer"}</button>}
      <button type="button" className={`b big ${yes.length < s.capacity ? "light" : "gold"}`} disabled={!yes.length || playing === "seats"} onClick={() => next("seats")}>Give the seats</button></>
    : stage === 1 ? <button type="button" className="b gold big" onClick={() => { setAsking(true); run("coming", 1, 900); }}>Ask who is coming</button>
    : stage === 2 ? <>{s.more && !playing && <button type="button" className="b light big" onClick={() => run("coming", 1, 900)}>Ask the others</button>}<button type="button" className="b gold big" disabled={playing === "day"} onClick={() => next("day")}>The day has come</button></>
    : <><button type="button" className="b light big" disabled={busy} onClick={() => clear(begin)}>Once more</button><button type="button" className="b gold big" disabled={busy} onClick={() => clear(leave)}>Delete it and close</button></>;
  const list = stage === 0 ? [...rows].sort((a, b) => String(b.at).localeCompare(String(a.at))) : stage === 4 ? [...rows].filter(r => r.status === "SELECTED" || r.mark).sort((a, b) => (a.mark === "ABSENT") - (b.mark === "ABSENT")) : [...rows].sort((a, b) => (b.status === "SELECTED") - (a.status === "SELECTED") || (a.place ?? 99) - (b.place ?? 99));
  const tag = r => stage === 0 ? null : r.gaveBack ? ["no", "Can't come"] : stage === 4 ? (r.mark === "PRESENT" ? ["yes", "Present"] : r.mark === "ABSENT" ? ["no", "Absent"] : null) : r.status === "SELECTED" ? (stage === 2 ? (r.sure ? ["yes", "Coming"] : ["ask", "Asked"]) : ["yes", "Seat"]) : r.status === "WAITLISTED" ? ["ask", "Waiting"] : ["off", "Next time"];
  const top = stage < 4 && <button type="button" className="b light fullBtn" disabled={busy} onClick={again}>Start again</button>;
  return createPortal(<div className={`nu full practice stage${stage}`} role="dialog" aria-modal="true" aria-label="Practice run">
    <header><div><small>Practice run, nothing here counts</small><b>{s.title.replace(/^Practice: /, "")}</b></div>
      <ol className="prSteps" aria-label="Steps">{STEPS.map((t, i) => <li key={t} className={i < stage ? "done" : i === stage ? "now" : ""} aria-current={i === stage ? "step" : undefined}><i>{i < stage ? "\u2713" : i + 1}</i><span>{t}</span></li>)}</ol>
      <div className="sqTools">{top}{toggleFull && <button type="button" className="b light fullBtn" onClick={toggleFull}>{isFull ? "Smaller" : "Full screen"}</button>}<button type="button" className="x" onClick={leave} aria-label="Close">&#10005;</button></div></header>
    <div className="prBody"><section className="prMain" key={stage}>{main}</section>
      <section className="prList" aria-live="polite">{!list.length ? <p className="dim">The names appear here.</p> : <ol key={stage > 0 ? stage : "yes"}>{list.map((r, i) => { const t = tag(r);
        return <li key={r.id} className={`${t ? `t-${t[0]}` : ""} ${r.phone ? "phone" : ""}`} style={{ "--i": stage === 1 ? i : 0 }}>{stage > 0 && stage < 4 && <i>{r.place ?? "+"}</i>}<div><b>{r.name}{r.phone && <em>in this room</em>}</b><small>{stage > 0 && stage < 4 && r.why ? whyThem(r.why, r.status === "SELECTED") : r.college}</small></div>{stage === 1 && r.why?.credits != null && <span className={`credit ${creditTone(r.why.credits)}`} title="Credits">{r.why.credits < 0 ? `\u2212${-r.why.credits}` : r.why.credits}</span>}{t && <span className="prTag">{t[1]}</span>}</li>; })}</ol>}</section></div>
    <footer>{button}</footer>
  </div>, document.body);
}
