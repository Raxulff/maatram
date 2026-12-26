import React, { useEffect, useLayoutEffect, useRef, useState } from "react";
import { api, API } from "./shared.jsx";
import { Ico } from "./parts.jsx";
import { LangSwitch } from "./shell.jsx";
import { on as inTamil, word } from "./words/words.js";
import { brain } from "./ask-brain.js";
import PREPARED from "./main/resources/ask/answers.json";
import logo from "./assets/maatram-logo.webp";
import "./show.css";
import "./ask.css";

/* Judges and guests ask how the planner works. Our own small AI answers: a neural network that we trained with more than 900 questions (ask-brain.js).
   It runs right here in the browser, free and without internet, and picks from the answers of the team (answers.json). If the server has a key for
   Claude (see AskService), Claude answers instead and can say more. Neither of them knows a real student or decides anything. */
const byId = id => PREPARED.find(p => p.id === id), LIST = PREPARED.filter(p => !p.hidden), START = ["what", "seats", "credits", "home", "code", "solves"], pause = ms => new Promise(r => setTimeout(r, ms));
let brainWait; const getBrain = () => brainWait ??= import("./ask-model.json").then(m => brain(m.default));
/** What our AI thinks: the answers that fit, best first. From SURE on it answers, below that it asks back. */
const SURE = .2, tamil = t => /[\u0B80-\u0BFF]/.test(t);

/** Reads the answer piece by piece. Gives back how it ended: "done", "cut" (stopped in the middle) or "no" (the AI does not answer this). */
async function askAI(body, onText, signal) {
  const r = await fetch(API + "/api/ask", { method: "POST", headers: { "Content-Type": "application/json" }, body: JSON.stringify(body), signal });
  if (!r.ok || !r.body) throw Object.assign(new Error("no answer"), { status: r.status });
  const read = r.body.getReader(), text = new TextDecoder(); let rest = "", end = "cut";
  for (;;) {
    const { value, done } = await read.read(); rest += text.decode(value || new Uint8Array(), { stream: !done });
    const lines = rest.split("\n"); rest = lines.pop();
    for (const l of lines) if (l.trim()) { const m = JSON.parse(l); if (m.t) onText(m.t); else if (m.done) end = "done"; else if (m.no) end = "no"; }
    if (done) return end;
  }
}

/** Plain text with **bold** words and simple lists. */
const Bold = ({ s }) => s.split("**").map((x, i) => i % 2 ? <b key={i}>{x}</b> : <React.Fragment key={i}>{x}</React.Fragment>);
function Said({ s }) {
  const out = []; for (const raw of s.split("\n")) {
    const l = raw.trim(), li = /^(?:-|\u2022|\d+[.)])\s+(.*)$/s.exec(l), kind = !li ? "p" : /^\d/.test(l) ? "ol" : "ul"; if (!l) continue;
    if (li && out.at(-1)?.kind === kind) out.at(-1).items.push(li[1]); else out.push({ kind, items: [li ? li[1] : l] });
  }
  return out.map((b, i) => b.kind === "p" ? <p key={i}><Bold s={b.items[0]}/></p> : b.kind === "ol" ? <ol key={i}>{b.items.map((x, j) => <li key={j}><Bold s={x}/></li>)}</ol> : <ul key={i}>{b.items.map((x, j) => <li key={j}><Bold s={x}/></li>)}</ul>);
}
const FROM = { ai: "Answered by AI (Claude). It can make mistakes.", own: "Found by our own small AI. The team wrote the answer.", team: "The team wrote this answer.", rule: "This reason was written down by the planner itself when it gave the seats." };

/** own: questions about what is on the screen, [{q, say, name}]; say is the planner's own reason. people: the same for everybody on the screen. list: the names, as text for Claude. */
export function Chat({ start = START, own = [], people = [], list, onTalk, children }) {
  const [ai, setAi] = useState(false), [turns, setTurns] = useState([]), [text, setText] = useState(""), [all, setAll] = useState(false), here = useRef(true), stop = useRef(null), box = useRef(null), last = useRef(null), form = useRef(null), count = useRef(0);
  // is Claude there? Nobody waits for it: until the server says so, our own AI answers
  useEffect(() => { here.current = true; getBrain().catch(() => {}); api("/api/ask", { quiet: true }).then(r => here.current && setAi(r.ai), () => {}); return () => { here.current = false; stop.current?.abort(); }; }, []);
  useEffect(() => { if (window.matchMedia("(pointer: fine)").matches) box.current?.focus({ preventScroll: true }); }, []);
  const busy = turns.length > 0 && turns.at(-1).state !== "done";
  useEffect(() => { onTalk?.(turns.length > 0); }, [turns.length]);
  // the page follows the answer while it grows, until the question stands at the top; from there everybody reads in their own time
  useLayoutEffect(() => {
    const t = last.current; if (!t) return;
    const side = t.closest(".askPanel .askTalk"), r = t.getBoundingClientRect(), over = r.bottom + 14 - form.current.getBoundingClientRect().top, room = r.top - 14 - (side ? side.getBoundingClientRect().top : 0);
    if (over > 0 && room > 0) (side || window).scrollBy({ top: Math.min(over, room), behavior: turns.at(-1).state === "write" ? "instant" : "smooth" });
  }, [turns]);

  async function ask(q, known) {
    q = q.trim(); if (!q || busy) return;
    const id = ++count.current, before = turns.filter(t => t.by === "ai" && !t.cut).slice(-4).map(t => ({ q: t.q, a: t.a })), put = f => { if (here.current) setTurns(l => l.map(t => t.id === id ? { ...t, ...f(t) } : t)); };
    setText(""); setAll(false); setTurns(l => [...l, { id, q, a: "", state: "thinks" }]); known ||= LIST.find(p => p.q === q);
    if (ai) {
      stop.current = new AbortController(); let some = false;
      try {
        const end = await askAI({ q: word(q), before, list: list?.() }, t => { some = true; put(x => ({ a: x.a + t, by: "ai", state: "write" })); }, stop.current.signal);
        if (some) { put(() => ({ state: "done", cut: end === "cut", next: known?.next || start.slice(0, 3) })); return; }
      } catch (e) { if (some) { put(() => ({ state: "done", cut: true, next: start.slice(0, 3) })); return; } if (e.status === 503) setAi(false); }
    }
    // our own AI: it needs a few thousandths of a second; the short pause is only so that everybody sees it answer
    const [think] = await Promise.all([getBrain().catch(() => null), pause(550)]), said = q.toLowerCase().split(/[^a-z\u0B80-\u0BFF]+/), who = known ? null : people.find(p => said.includes(p.name.toLowerCase()));
    const fits = known || who || !think ? [] : think(q), best = fits[0], sure = best && best.id !== "other" && best.p >= (fits.strange ? .8 : SURE), hit = known || who || (sure ? byId(best.id) : null), more = fits.map(f => byId(f.id)).filter(p => p && !p.hidden && p !== hit).slice(0, best && best.p < .5 ? 2 : 0).map(p => p.id);
    const a = !hit ? "I am not sure what you mean. I only know this planner. Did you mean one of these?" : hit.say || ((tamil(q) || inTamil()) && hit.ta) || hit.a, next = hit ? [...new Set([...more, ...(hit.next || start.slice(0, 3))])] : fits.map(f => byId(f.id)).filter(p => p && !p.hidden).slice(0, 4).map(p => p.id), by = hit ? hit.say ? "rule" : known ? "team" : "own" : null;
    const parts = a.match(/\S+\s*/g); for (let i = 3; i < parts.length; i += 3) { if (!here.current) return; const so = parts.slice(0, i).join(""); put(() => ({ a: so.split("**").length % 2 ? so : so.replace(/\*\*(?!.*\*\*)/s, ""), by, state: "write" })); await pause(38); }
    put(() => ({ a, by, state: "done", next: next.length ? next : start, unsure: hit && more.length > 0 }));
  }
  const chip = (q, known) => <button type="button" key={q} disabled={busy} onClick={() => ask(q, known)}>{q}</button>, had = new Set(turns.map(t => t.q)), shown = all ? LIST : start.map(byId);
  return <div className="askChat">
    <div className="askTalk" aria-live="polite">
      {!turns.length && <div className="askStart">{children}
        <div className="chips">{own.map(o => chip(o.q, o))}{shown.map(p => chip(p.q, p))}{!all && <button type="button" className="more" onClick={() => setAll(true)}>More questions</button>}</div></div>}
      {turns.map((t, i) => <section key={t.id} ref={i === turns.length - 1 ? last : undefined} className="askTurn">
        <p className="askQ">{t.q}</p>
        <div className={`askA ${t.state}`}><span className="askMark" aria-hidden="true"><Ico n="spark"/></span><div>
          {t.state === "thinks" ? <p className="askDots" role="status"><i/><i/><i/><span>Thinking</span></p> : <Said s={t.a}/>}
          {t.cut && <p className="dim">The answer stopped here. Please ask again.</p>}
          {t.state === "done" && t.by && <small>{FROM[t.by]}</small>}{t.state === "done" && t.unsure && i === turns.length - 1 && <p className="askOr">Did you mean something else?</p>}</div></div>
        {t.state === "done" && i === turns.length - 1 && <div className="chips askNext">{[...own.filter(o => !had.has(o.q)).map(o => chip(o.q, o)), ...(t.next || []).map(byId).filter(p => p && !had.has(p.q)).map(p => chip(p.q, p))].slice(0, 4)}</div>}</section>)}
    </div>
    <form ref={form} className="askForm" onSubmit={e => { e.preventDefault(); ask(text); }}>
      <div className="askBox"><textarea ref={box} rows={1} maxLength={500} enterKeyHint="send" aria-label="Your question" placeholder="Ask your own question" value={text} onChange={e => setText(e.target.value)} onKeyDown={e => { if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); ask(text); } }}/>
        <button className="askSend" disabled={busy || !text.trim()} aria-label="Ask"><Ico n="up"/></button></div>
      <p className="askNote">{ai ? "The AI knows how the planner works, and no real student. Please write no personal data." : "Our own small AI runs in your browser. What you ask is not sent anywhere."}</p>
    </form></div>;
}

/** /ask: open to everybody. */
export function AskPage() {
  const [round, setRound] = useState(0), [talk, setTalk] = useState(false);
  return <div className="nu openPage askPage"><header><a href="/" aria-label="Maatram, sign in"><img src={logo} width="130" height="59" alt="Maatram Foundation"/></a><div>{talk && <button type="button" className="b light" onClick={() => setRound(round + 1)}>Start again</button>}<LangSwitch/></div></header>
    <main><Chat key={round} onTalk={setTalk}><span className="askBig" aria-hidden="true"><Ico n="spark"/></span><h1>Ask how the planner works</h1><p>For judges and guests. In English or Tamil.</p></Chat></main></div>;
}

/** The same next to a practice run, so the AI can explain the names on the screen. */
export function AskPanel({ onClose, ...rest }) {
  useEffect(() => { const esc = e => { if (e.key === "Escape") { e.stopPropagation(); onClose(); } }; document.addEventListener("keydown", esc, true); return () => document.removeEventListener("keydown", esc, true); }, []);
  return <aside className="nu askPanel" role="dialog" aria-label="Ask the AI"><header><b><Ico n="spark"/>Ask the AI</b><button type="button" className="x" aria-label="Close" onClick={onClose}>&#10005;</button></header>
    <Chat start={["seats", "credits", "points"]} {...rest}><p className="askLead">Ask about what you see on the screen.</p></Chat></aside>;
}
