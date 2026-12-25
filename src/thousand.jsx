import React, { useEffect, useRef, useState } from "react";
import { createPortal } from "react-dom";
import { api, Failed, Skeleton } from "./shared.jsx";
import { CountUp } from "./parts.jsx";
import { useFullScreen } from "./attendance.jsx";
import "./show.css";

/* 1,000 students always say yes, there are 50 seats: who goes, one volunteering after the other? Every dot is a student, every box a college, every
   row in it a year. Left only the points count, right everybody gets a turn. The order comes from the real rule on the server (see TurnShow). */
const ROW = 10, ROWS = 4, WIDE = 5;
function Dots({ list, round, kind }) {
  const cv = useRef(null), [size, setSize] = useState(0);
  useEffect(() => { const el = cv.current.parentNode, f = () => setSize(Math.floor(Math.min(el.clientWidth, el.clientHeight * 1.75))); f(); const o = new ResizeObserver(f); o.observe(el); return () => o.disconnect(); }, []);
  useEffect(() => {
    if (!size) return; const el = cv.current, dpr = Math.min(2, window.devicePixelRatio || 1), W = size, H = size / 1.75, g = el.getContext("2d"); el.width = W * dpr; el.height = H * dpr; el.style.width = `${W}px`; el.style.height = `${H}px`;
    const gap = W * .022, bw = (W - gap * (WIDE - 1)) / WIDE, bh = (H - gap * 4) / 5, step = Math.min((bw - gap * .7) / ROW, (bh - gap * .7) / ROWS), r = step * .36, px = (bw - step * ROW) / 2, py = (bh - step * ROWS) / 2;
    const now = new Set(round ? list[round - 1] : []), had = new Set(list.slice(0, Math.max(0, round - 1)).flat()); let raf; const t0 = performance.now();
    const paint = t => {
      const k = Math.min(1, (t - t0) / 380), pop = k < .6 ? .5 + 1.35 * (k / .6) : 1.85 - .55 * ((k - .6) / .4);
      g.setTransform(dpr, 0, 0, dpr, 0, 0); g.clearRect(0, 0, W, H);
      for (let c = 0; c < 25; c++) {
        const x0 = c % WIDE * (bw + gap), y0 = Math.floor(c / WIDE) * (bh + gap); g.fillStyle = "rgba(255,255,255,.075)"; g.beginPath(); g.roundRect(x0, y0, bw, bh, gap * .6); g.fill();
        for (let i = 0; i < ROW * ROWS; i++) { const id = c * ROW * ROWS + i, on = now.has(id); g.fillStyle = on ? "#ffc425" : had.has(id) ? "#3fbf78" : "rgba(255,255,255,.24)"; g.beginPath(); g.arc(x0 + px + (i % ROW + .5) * step, y0 + py + (Math.floor(i / ROW) + .5) * step, r * (on ? pop : 1), 0, 7); g.fill(); }
      }
      if (k < 1 && round) raf = requestAnimationFrame(paint);
    };
    raf = requestAnimationFrame(paint); return () => cancelAnimationFrame(raf);
  }, [list, round, size]);
  return <div className={`dots d-${kind}`}><canvas ref={cv} role="img" aria-label="Every dot is a student"/></div>;
}

export default function Thousand({ onClose, foot }) {
  const [d, setD] = useState(null), [failed, setFailed] = useState(false), [round, setRound] = useState(0), [run, setRun] = useState(false), [isFull, toggleFull] = useFullScreen();
  const load = () => { setFailed(false); api("/api/office/practice/thousand?seats=50").then(setD).catch(() => setFailed(true)); }; useEffect(load, []);
  const end = d?.turns.length || 0, over = d && round >= end;
  useEffect(() => { if (!run || !d) return; if (round >= end) { setRun(false); return; } const t = setTimeout(() => setRound(r => r + 1), round ? 850 : 250); return () => clearTimeout(t); }, [run, round, d]);
  const had = l => new Set(l.slice(0, round).flat()).size, start = () => { if (over) setRound(0); setRun(true); };
  const side = (title, text, list, kind) => <section className={`th-${kind}`}><h2>{title}</h2><Dots list={list} round={round} kind={kind}/><p><b><CountUp value={had(list)} comma/></b><span>of 1,000 had a turn</span></p><small>{text}</small></section>;
  return createPortal(<div className="nu full thousand" role="dialog" aria-modal="true" aria-label="1,000 students, 50 seats">
    <header><div><h1>1,000 students say yes. There are 50 seats.</h1><p>Every dot is a student, every box is a college.</p></div>
      <div className="thRound"><small>Volunteering</small><b>{round}</b></div>
      <div className="sqTools">{toggleFull && <button type="button" className="b ghost fullBtn" onClick={toggleFull}>{isFull ? "Smaller" : "Full screen"}</button>}<button type="button" className="x" onClick={onClose} aria-label="Close">&#10005;</button></div></header>
    {failed ? <Failed onRetry={load}/> : !d ? <Skeleton rows={6}/> : <div className="thBody">
      {side("If only the points counted", over ? "Always the same 50. The other 950 never go." : "The students with the most points go every time.", d.points, "bad")}
      {side("Our planner: everybody gets a turn", over ? `After ${end} volunteering everybody was there once, and nobody twice.` : "Who went lets the others go first. Every college sends two each time.", d.turns, "good")}</div>}
    <footer><span className="thKey"><i className="k1"/>goes now<i className="k2"/>had a turn<i className="k3"/>still waits</span>{foot}<button type="button" className="b gold big" disabled={!d || run} onClick={start}>{run ? "One after the other…" : over ? "Once more" : "Start"}</button></footer>
  </div>, document.body);
}
