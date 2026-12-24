import React, { useEffect, useState } from "react";
import { api, Failed, longDay, post, signOut, Skeleton } from "./shared.jsx";
import { CountUp } from "./parts.jsx";
import { LangSwitch } from "./shell.jsx";
import { go } from "./router.jsx";
import logo from "./assets/maatram-logo.webp";
import "./show.css";

/* Pages everybody can open without signing in: is this certificate real, what did the students do together, and joining a practice run. */
const Frame = ({ children, wide }) => <div className="nu openPage"><LangSwitch className="atTop"/><header><a href="/" aria-label="Maatram, sign in"><img src={logo} width="130" height="59" alt="Maatram Foundation"/></a></header><main className={wide ? "wide" : ""}>{children}</main></div>;
const hoursText = h => `${h} ${h === 1 ? "hour" : "hours"}`;

/** /v/<number>: the QR on a certificate leads here. */
export function CheckCertificate({ number }) {
  const [c, setC] = useState(null), [failed, setFailed] = useState(false);
  const load = () => { setFailed(false); api(`/api/catalog/certificate/${encodeURIComponent(number)}`).then(setC).catch(() => setFailed(true)); };
  useEffect(load, [number]);
  if (failed) return <Frame><Failed onRetry={load}/></Frame>;
  if (!c) return <Frame><section className="card"><Skeleton rows={3}/></section></Frame>;
  if (!c.real) return <Frame><section className="card checked no"><h1>We do not know this certificate</h1><p>There is no attendance behind this number, or it was corrected afterwards. Look at the number again, or ask the Maatram office.</p></section></Frame>;
  return <Frame><section className={`card checked ${c.sample ? "try" : "yes"}`}>
    <span className="checkMark" aria-hidden="true">{c.sample ? "!" : "\u2713"}</span><h1>{c.sample ? "Only a sample certificate" : "This certificate is real"}</h1>
    {c.sample && <p>It was made to show how certificates work. It proves nothing.</p>}
    <dl><div><dt>Name</dt><dd>{c.name}</dd></div>{c.college && <div><dt>College</dt><dd>{c.college}</dd></div>}<div><dt>Volunteering</dt><dd>{c.title}</dd></div><div><dt>Day</dt><dd>{longDay(c.startAt)}</dd></div><div><dt>Time given</dt><dd>{hoursText(c.hours)}</dd></div><div><dt>Number</dt><dd>{c.number.slice(0, 5)}-{c.number.slice(5)}</dd></div></dl>
    {!c.sample && <p className="dim">Maatram checked at the venue that this student was present.</p>}</section></Frame>;
}

/** A palm that grows once when the page opens. */
export const Palm = () => <svg className="palm" viewBox="0 0 200 220" aria-hidden="true"><ellipse cx="96" cy="206" rx="58" ry="7" className="palmGround"/><path d="M92 206C86 160 92 116 112 78" className="palmTrunk"/>
  <g transform="translate(112 78)">{[-168, -140, -112, -84, -56, -28, 0].map((a, i) => <g key={a} transform={`rotate(${a + 6})`}><path d="M0 0C22-16 52-18 78 2C52-4 24 0 0 0Z" className="palmLeaf" style={{ "--i": i }}/></g>)}<circle r="7" className="palmNut"/><circle cx="-9" cy="6" r="5.5" className="palmNut"/></g></svg>;

/** /impact: what the students did together. Real and sample numbers never mix. */
export function Impact() {
  const [d, setD] = useState(null), [failed, setFailed] = useState(false), [samples, setSamples] = useState(false);
  const load = () => { setFailed(false); api("/api/catalog/impact").then(setD).catch(() => setFailed(true)); };
  useEffect(load, []);
  if (!d) return <Frame wide>{failed ? <Failed onRetry={load}/> : <section className="card"><Skeleton rows={5}/></section>}</Frame>;
  const s = samples ? d.sample : d.real, all = [["hours", "hours given"], ["students", s.students === 1 ? "student" : "students"], ["colleges", s.colleges === 1 ? "college" : "colleges"], ["seeds", "seeds and trees planted"], ["homes", "homes visited"], ["calls", "calls made"], ["schools", "school visits"], ["volunteering", "volunteering held"]].filter(([k]) => s[k] > 0), big = all.slice(0, 4), small = all.slice(4);
  const nothing = !s.hours && !s.students;
  return <Frame wide>
    {samples && <p className="sampleBar" role="status"><b>Sample data.</b> Made by the app for presentations. These are not real people.</p>}
    <header className="impactTop"><div><h1>What Maatram students did together</h1><p>Only what was checked: who was present at the venue, and work an anchor or zone in-charge accepted.</p>
      {d.sample.students > 0 && <div className="seg" role="radiogroup" aria-label="Which numbers">{[[false, "Real"], [true, "Sample"]].map(([k, t]) => <button type="button" role="radio" key={t} aria-checked={samples === k} onClick={() => setSamples(k)}>{t}</button>)}</div>}</div><Palm/></header>
    {nothing ? <section className="card empty"><h2>The first numbers come soon</h2><p>They appear by themselves when the first volunteering is finished.</p></section> : <>
      <ul className="impactBig">{big.map(([k, t]) => <li key={k}><b><CountUp value={s[k]}/></b><span>{t}</span></li>)}</ul>
      {small.length > 0 && <ul className="impactSmall">{small.map(([k, t]) => <li key={k}><b>{s[k]}</b> {t}</li>)}</ul>}
      {s.latest.length > 0 && <section className="card"><h2>Finished lately</h2><ul className="impactList">{s.latest.map((e, i) => <li key={i}><div><b>{e.title}</b><small>{longDay(e.startAt)}</small></div><span><b>{e.came}</b> came, {hoursText(e.hours)}</span></li>)}</ul></section>}</>}
  </Frame>;
}

/* ---------- /p/<code>: joining a practice run with your own phone ---------- */
export function JoinPractice({ code }) {
  const [what, setWhat] = useState(null), [name, setName] = useState(""), [note, setNote] = useState(""), [err, setErr] = useState(""), [busy, setBusy] = useState(true), [over, setOver] = useState("");
  const open = id => { sessionStorage.removeItem("maatram_show_mine"); go(`/#/events/${id}`, { replace: true }); };
  async function start() {
    if (code === "over") return;
    setBusy(true); setOver("");
    try {
      const w = await api(`/api/auth/practice/${encodeURIComponent(code)}`);
      if (localStorage.getItem("maatram_token")) {
        try { const r = await post("/api/student/practice", { code }, { stay: true }); open(r.id); return; }        // a student joins as themselves
        catch (e) { setNote(e.status === 409 ? e.message : e.status === 403 && !/demo/i.test(e.message) ? "You are signed in as an official on this phone. Join as a guest: your own sign-in comes back when you leave." : ""); }
      }
      setWhat(w);
    } catch (e) { setOver(e.status === 410 ? e.message : "This could not be loaded. Look at your internet and try again."); } finally { setBusy(false); }
  }
  useEffect(() => { start(); }, [code]);
  async function join(e) {
    e.preventDefault(); if (!name.trim()) { setErr("Write your first name."); return; }
    setBusy(true); setErr("");
    try {
      const r = await post("/api/auth/practice", { code, name: name.trim() }), token = localStorage.getItem("maatram_token");
      const before = localStorage.getItem("maatram_before") || JSON.stringify(token ? { token, portal: localStorage.getItem("maatram_portal") } : {});
      signOut(); localStorage.setItem("maatram_before", before); localStorage.setItem("maatram_token", r.token); localStorage.setItem(`maatram_celebrated_${r.user.id}`, "1"); open(what.id);
    } catch (x) { setErr(x.message); setBusy(false); }
  }
  if (code === "over") return <Frame><section className="card checked"><h1>Thank you for taking part!</h1><p>The practice run is over, and your name is deleted. Do you study at a Maatram college? Then volunteer for real.</p><div className="do"><a className="b gold big" href="/login?mode=register">Register</a><a className="b light big" href="/login">Sign in</a></div></section></Frame>;
  if (over) return <Frame><section className="card checked no"><h1>You cannot join</h1><p>{over}</p><div className="do"><button type="button" className="b dark" onClick={start}>Try again</button></div></section></Frame>;
  if (!what) return <Frame><section className="card"><Skeleton rows={3}/></section></Frame>;
  return <Frame><form className="card joinCard" onSubmit={join} noValidate><h1>Be a student for five minutes</h1><p>Say yes, get a seat, scan the QR. This is a practice run: nothing is real, and your name is deleted afterwards.</p>
    {note && <p className="note">{note}</p>}
    <label className="lab">Your first name<input className="in" value={name} onChange={e => setName(e.target.value)} maxLength={30} autoComplete="given-name" autoFocus/></label>
    {err && <p className="bad" role="alert">{err}</p>}<button className="b gold big" disabled={busy}>{busy ? "Joining…" : "Join"}</button></form></Frame>;
}
