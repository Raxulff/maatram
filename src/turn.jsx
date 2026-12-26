import React, { useState } from "react";
import { Failed, fresh, last, Skeleton, useWhileVisible } from "./shared.jsx";
import { CAT_ICONS, CountUp, DateTile, often, points } from "./parts.jsx";
import "./turn.css";

/* My turn: how often I was at a volunteering, what that means for my next seat, my points, and everything that counts.
   The lowest count goes first, so everybody goes once before anybody goes twice (see TurnService on the server). */
const KEPT = "/api/student/turn";

/** One plain sentence about where a student stands. a: {count, next, missed, missedAt}. */
function standing(a) {
  return a.next ? ["You have a seat", <>At <b>{a.next}</b>. It is in your count already, so other seats go to the others first.</>]
    : a.missed ? ["Please come the next time", <>You had a seat at <b>{a.missedAt}</b> and did not come. So with the same count the others go first, until you come again.</>]
    : a.count ? ["Thank you for coming!", `When everybody has been there ${often(a.count)}, it is your turn again. If a seat stays free, you can go sooner.`]
    : ["Your turn comes first", "You have not been to a volunteering yet. Everybody goes once before anybody goes twice."];
}
/** The count on its dark card, and where it stands in the line of all counts. */
export function TurnHero({ a, small }) {
  const [title, text] = standing(a), n = a.count ?? 0, from = Math.max(0, n - 3);
  return <section className={`tnHero ${small ? "small" : ""}`}>
    <div className="tnNum"><b><CountUp value={n}/></b><small>{n === 1 ? "time there" : "times there"}</small></div>
    <div className="tnSay"><h1>{title}</h1><p>{text}</p>
      <ol className="tnLine" aria-hidden="true">{Array.from({ length: 5 }, (_, i) => from + i).map((k, i) => <li key={k} className={k === n ? "me" : k < n ? "before" : ""} style={{ "--i": i }}><b>{k}</b>{k === 0 && <small>first</small>}{k === n && n > 0 && <small>you</small>}</li>)}</ol></div>
  </section>;
}

const LINE = { CAME: ["You were there", "Was there", "up", "+1"], SOON: ["You have a seat", "Has a seat", "soon", "+1"], MISSED: ["You had a seat and did not come", "Had a seat and did not come", "bad", "0"] };
/** Every volunteering that counts, the newest first: the student and the officials see the same list. */
export function Passbook({ lines, most = 8, them }) {
  const [all, setAll] = useState(false), shown = all ? lines : lines.slice(0, most);
  return <><ul className="passbook">{shown.map(l => { const [me, other, tone, change] = LINE[l.what] || ["", "", "", ""]; return <li key={l.eventId} className={`pb-${tone}`}><DateTile iso={l.startAt}/><div><b>{l.title}</b><small><span>{them ? other : me}</span>{l.points > 0 && <span className="pbPoints">{l.what === "SOON" ? "then " : ""}{points(l.points)}</span>}</small></div><span className="pbChange">{change}</span></li>; })}</ul>
    {lines.length > shown.length && <button type="button" className="b light" onClick={() => setAll(true)}>Show all {lines.length}</button>}</>;
}

const WORK = { TELE_VERIFICATION: "Phone calls", PALM_SEED: "Palm seeds", SCHOOL_VISIT: "School visit", PHYSICAL_VERIFICATION: "Home visit", OTHER: "Other work" };
export default function Turn({ onVolunteering }) {
  const [b, setB] = useState(() => last(KEPT)), [failed, setFailed] = useState(false);
  const load = async () => { try { setB(await fresh(KEPT, { quiet: !!b })); setFailed(false); } catch { setFailed(true); } };
  useWhileVisible(load, 120000);
  if (!b) return <div className="nu">{failed ? <Failed onRetry={load}/> : <Skeleton rows={4}/>}</div>;
  return <div className="nu tn">
    <TurnHero a={b}/>
    <section className="card"><h2>Who gets a seat first?</h2>
      <ol className="tnWays">
        <li><span>+1</span><b>You come to a volunteering</b><small>Your count goes up by 1, and you get points.</small></li>
        <li><span>0 1 2</span><b>The lowest count goes first</b><small>So everybody goes once before anybody goes twice.</small></li>
        <li><span>?</span><b>Are seats still free?</b><small>Then those who were there already can go again.</small></li>
      </ol>
      <details><summary>Two students with the same count?</summary><p>Whoever had a seat and did not come goes behind the others. Whoever was there last time lets the others go first. Then the colleges take turns, and in each college the years. After that more points go first, then A to Z.</p></details>
      {onVolunteering && <div className="do"><button type="button" className="b gold big" onClick={onVolunteering}>See the volunteering</button></div>}
    </section>
    <section className="card tnPoints"><div className="tnPointsTop"><h2>Your points</h2><b><CountUp value={b.points}/></b></div>
      <p className="dim">Every time you come you get {b.coming} points, and more for the work. Together:</p>
      <ul className="tnWorth">{Object.entries(b.worth).map(([k, n]) => <li key={k}><svg viewBox="0 0 24 24" aria-hidden="true"><path d={CAT_ICONS[k]}/></svg><span>{WORK[k]}</span><b>{n}</b></li>)}</ul>
      <p className="dim">Points show what you did. Where experience is needed, more points go first.</p>
    </section>
    <section className="card"><h2>What counts</h2>
      {b.lines.length ? <Passbook lines={b.lines}/> : <p className="dim">Nothing here yet. It starts with the first volunteering you come to.</p>}
    </section>
  </div>;
}
