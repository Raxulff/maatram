import React, { useEffect, useLayoutEffect, useRef, useState } from "react";
import { api, API } from "./shared.jsx";
import { Ico } from "./parts.jsx";
import { LangSwitch } from "./shell.jsx";
import { word } from "./words/words.js";
import PREPARED from "./main/resources/ask/answers.json";
import logo from "./assets/maatram-logo.webp";
import "./show.css";
import "./ask.css";

/* Judges and guests ask how the planner works, and the AI answers (Claude, see AskService on the server). It knows the rules, no real student,
   and it decides nothing. When it can't answer (no key, no credit, the server is asleep) the prepared answers of the team are shown, and the
   page says which of the two it is. Both know the same: answers.json is also part of what the AI reads. */
const byId = id => PREPARED.find(p => p.id === id), START = ["what", "seats", "credits", "home", "code", "solves"], pause = ms => new Promise(r => setTimeout(r, ms));

const SMALL = new Set("a an the is are was were be been to of in on for and or if it its this that what how why who whom when where which does do did can could would should will i you we they he she there with from by at as so not no your our their my me have has had get gets work works planner maatram tell about explain please".split(" "));
const words = s => (s.toLowerCase().match(/[a-z0-9]+/g) || []).filter(w => !SMALL.has(w)).map(w => w.length > 4 ? w.replace(/(ies|ing|ed|es|s)$/, "") : w);
/** The prepared answer that fits a question best, or nothing. */
export function closest(q) {
  const ask = new Set(words(q)); let best = null, most = 0;
  for (const p of PREPARED) {
    const keys = new Set(words(p.words)), own = new Set(words(p.q)), inside = new Set(words(p.a)); let n = 0;
    for (const w of ask) n += keys.has(w) ? 3 : own.has(w) ? 2 : inside.has(w) ? .5 : 0;
    if (n > most) { most = n; best = p; }
  }
  return most >= 2 ? best : null;
}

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
const FROM = { ai: "Answered by AI (Claude). It can make mistakes.", team: "A prepared answer from the team, not from the AI", rule: "Written by the planner itself, not by the AI" };

/** own: questions about what is on the screen, [{q, say}]; say is the answer without the AI. list: the names on the screen, as text. */
export function Chat({ start = START, own = [], list, onTalk, children }) {
  const [ai, setAi] = useState(null), [turns, setTurns] = useState([]), [text, setText] = useState(""), [all, setAll] = useState(false), here = useRef(true), stop = useRef(null), box = useRef(null), last = useRef(null), form = useRef(null), count = useRef(0);
  /** Is the AI there? Waits for a sleeping server, but not longer than asked for. */
  const look = within => api("/api/ask", { quiet: true, within }).then(r => { if (here.current) setAi(r.ai); return r.ai; }, () => { if (here.current) setAi(false); return false; });
  useEffect(() => { here.current = true; look().then(on => { if (!on) setTimeout(() => here.current && look(8000), 4000); }); return () => { here.current = false; stop.current?.abort(); }; }, []);       // right after its start the server still looks for the AI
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
    setText(""); setAll(false); setTurns(l => [...l, { id, q, a: "", state: "thinks" }]);
    const fit = known || PREPARED.find(p => p.q === q) || closest(q), next = fit?.next || start.slice(0, 3); let on = ai;
    // a question with a prepared answer never waits for a sleeping server
    if (on !== true) on = fit ? await Promise.race([look(6000), pause(2500).then(() => false)]) : await look(80000);
    if (on) {
      stop.current = new AbortController(); let some = false;
      try {
        const end = await askAI({ q: word(q), before, list: list?.() }, t => { some = true; put(x => ({ a: x.a + t, by: "ai", state: "write" })); }, stop.current.signal);
        if (some) { put(() => ({ state: "done", cut: end === "cut", next })); return; }
      } catch (e) { if (some) { put(() => ({ state: "done", cut: true, next })); return; } if (e.status === 503) setAi(false); }
    }
    put(() => fit ? { a: fit.a || fit.say, by: fit.say ? "rule" : "team", state: "done", next } : { a: "Only the AI can answer that, and it is not there right now. These questions I can answer:", state: "done", next: PREPARED.map(p => p.id) });
  }
  const chip = (q, known) => <button type="button" key={q} disabled={busy} onClick={() => ask(q, known)}>{q}</button>, had = new Set(turns.map(t => t.q)), shown = all ? PREPARED : start.map(byId);
  return <div className="askChat">
    <div className="askTalk" aria-live="polite">
      {!turns.length && <div className="askStart">{children}
        <div className="chips">{own.map(o => chip(o.q, o))}{shown.map(p => chip(p.q, p))}{!all && <button type="button" className="more" onClick={() => setAll(true)}>More questions</button>}</div></div>}
      {turns.map((t, i) => <section key={t.id} ref={i === turns.length - 1 ? last : undefined} className="askTurn">
        <p className="askQ">{t.q}</p>
        <div className={`askA ${t.state}`}><span className="askMark" aria-hidden="true"><Ico n="spark"/></span><div>
          {t.state === "thinks" ? <p className="askDots" role="status"><i/><i/><i/><span>{ai === null ? "The server is waking up. This can take a minute." : "Thinking"}</span></p> : <Said s={t.a}/>}
          {t.cut && <p className="dim">The answer stopped here. Please ask again.</p>}
          {t.state === "done" && t.by && <small>{FROM[t.by]}</small>}</div></div>
        {t.state === "done" && i === turns.length - 1 && <div className="chips askNext">{[...own.filter(o => !had.has(o.q)).map(o => chip(o.q, o)), ...(t.next || []).map(byId).filter(p => p && !had.has(p.q)).map(p => chip(p.q, p))].slice(0, t.by ? 3 : 18)}</div>}</section>)}
    </div>
    <form ref={form} className="askForm" onSubmit={e => { e.preventDefault(); ask(text); }}>
      <div className="askBox"><textarea ref={box} rows={1} maxLength={500} enterKeyHint="send" aria-label="Your question" placeholder="Ask your own question" value={text} onChange={e => setText(e.target.value)} onKeyDown={e => { if (e.key === "Enter" && !e.shiftKey && !e.nativeEvent.isComposing) { e.preventDefault(); ask(text); } }}/>
        <button className="askSend" disabled={busy || !text.trim()} aria-label="Ask"><Ico n="up"/></button></div>
      <p className="askNote">{ai === false ? "The AI is not switched on right now. You get the prepared answers of the team." : "The AI knows how the planner works, and no real student. Please write no personal data."}</p>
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
