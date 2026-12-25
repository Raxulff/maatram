import React, { useState } from "react";
import { Failed, fresh, last, Skeleton, useWhileVisible } from "./shared.jsx";
import { CountUp, Passbook, standing, WAIT } from "./parts.jsx";
import "./credits.css";

/* My credits: one number, what it means now, how credits come and go, and every line of the account.
   Credits are waiting time. A yes without a seat brings 10, a seat uses them all, and nobody needs any to say yes. */
const KEPT = "/api/student/credits";

/** The number on its dark card. A coin for every time the student waited. */
export function CreditHero({ a, small }) {
  const [title, text] = standing(a), coins = Math.round(a.credits / WAIT);
  return <section className={`crHero ${a.rest ? "rests" : ""} ${small ? "small" : ""}`}>
    <div className="crNum"><b><CountUp value={a.credits}/></b><small>credits</small></div>
    <div className="crSay"><h1>{title}</h1><p>{text}</p>
      <div className="crCoins" aria-hidden="true">{Array.from({ length: Math.max(5, Math.min(coins, 10)) }, (_, i) => <i key={i} className={i < coins ? "on" : ""} style={{ "--i": i }}>{i < coins ? `+${WAIT}` : ""}</i>)}{coins > 10 && <em>+{coins - 10}</em>}</div></div>
  </section>;
}

export default function Credits({ onVolunteering }) {
  const [b, setB] = useState(() => last(KEPT)), [failed, setFailed] = useState(false);
  const load = async () => { try { setB(await fresh(KEPT, { quiet: !!b })); setFailed(false); } catch { setFailed(true); } };
  useWhileVisible(load, 120000);
  if (!b) return <div className="nu">{failed ? <Failed onRetry={load}/> : <Skeleton rows={4}/>}</div>;
  return <div className="nu cr">
    <CreditHero a={b}/>
    <section className="card"><h2>How credits come and go</h2>
      <ol className="crWays">
        <li className="up"><span>+{WAIT}</span><b>You said yes, but got no seat</b><small>Waiting is never for nothing.</small></li>
        <li className="zero"><span>0</span><b>You got a seat</b><small>It uses all your credits, and the next one is for others first.</small></li>
        <li className="up"><span>+{WAIT}</span><b>You say yes again</b><small>So they grow back, until it is your turn again.</small></li>
      </ol>
      <p className="dim">You never need credits to say yes. They only decide who goes first.</p>
      <details><summary>Two students with the same credits?</summary><p>Then the colleges take turns, and in each college the years. After that, more volunteering points go first, then A to Z.</p></details>
      {onVolunteering && <div className="do"><button type="button" className="b gold big" onClick={onVolunteering}>See the volunteering</button></div>}
    </section>
    <section className="card"><h2>Your account</h2>
      {b.lines.length ? <Passbook lines={b.lines}/> : <p className="dim">Nothing here yet. It starts with your first yes.</p>}
    </section>
  </div>;
}
