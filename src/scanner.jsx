import React, { useEffect, useRef, useState } from "react";

/* The camera, for students and officials. Phones with a built-in QR reader use it; the others read in a worker, so nothing stutters. */
async function builtInReader() {
  try {
    if (!("BarcodeDetector" in window) || !(await window.BarcodeDetector.getSupportedFormats()).includes("qr_code")) return null;
    const d = new window.BarcodeDetector({ formats: ["qr_code"] });
    return { read: async v => (await d.detect(v))[0]?.rawValue || null, stop() {} };
  } catch { return null; }
}
function workerReader() {
  const w = new Worker(new URL("./qr-worker.js", import.meta.url), { type: "module" }), c = document.createElement("canvas"), ctx = c.getContext("2d", { willReadFrequently: true });
  let turn = 0;
  return {
    stop() { w.terminate(); },
    read: v => new Promise((done, fail) => {
      const vw = v.videoWidth, vh = v.videoHeight, side = Math.min(vw, vh), whole = ++turn % 3 === 0;      // mostly the middle, now and then everything
      const W = whole ? Math.min(640, vw) : Math.min(480, side), H = whole ? Math.round(W * vh / vw) : W;
      c.width = W; c.height = H;
      if (whole) ctx.drawImage(v, 0, 0, W, H); else ctx.drawImage(v, (vw - side) / 2, (vh - side) / 2, side, side, 0, 0, W, H);
      const px = ctx.getImageData(0, 0, W, H).data;
      w.onmessage = e => done(e.data); w.onerror = () => fail(new Error("reader"));
      w.postMessage({ data: px.buffer, w: W, h: H }, [px.buffer]);
    })
  };
}

let audio = null;
/** A short sound and a buzz, so nobody has to look at the phone. */
export function signal(ok) {
  try { navigator.vibrate?.(ok ? 90 : [60, 60, 60]); } catch {}
  try {
    audio = audio || new (window.AudioContext || window.webkitAudioContext)(); audio.resume?.();
    const t = audio.currentTime, o = audio.createOscillator(), g = audio.createGain();
    o.frequency.setValueAtTime(ok ? 880 : 220, t); if (ok) o.frequency.setValueAtTime(1320, t + .08);
    g.gain.setValueAtTime(.0001, t); g.gain.exponentialRampToValueAtTime(.18, t + .015); g.gain.exponentialRampToValueAtTime(.0001, t + (ok ? .22 : .3));
    o.connect(g).connect(audio.destination); o.start(t); o.stop(t + .32);
  } catch {}
}

/** Keeps the screen on while a QR is shown or scanned. */
export function useAwake(on = true) {
  useEffect(() => {
    if (!on || !navigator.wakeLock) return;
    let lock, gone = false;
    const get = () => { if (document.visibilityState === "visible") navigator.wakeLock.request("screen").then(l => { if (gone) l.release(); else lock = l; }).catch(() => {}); };
    get(); document.addEventListener("visibilitychange", get);
    return () => { gone = true; document.removeEventListener("visibilitychange", get); lock?.release?.().catch?.(() => {}); };
  }, [on]);
}

const NO_CAMERA = {
  denied: ["The camera is blocked", "Tap the lock next to the web address, allow the camera, and come back."],
  none: ["No camera here", "This device has no camera we can use."],
  error: ["The camera did not start", "Another app may be using it. Close that app and try again."],
};
/** onCode(text) is called once per code; the same code is ignored while it stays in view. */
export function Scanner({ onCode, busy = false, hint, children }) {
  const video = useRef(null), handler = useRef(onCode), waiting = useRef(busy);
  const [state, setState] = useState("starting"), [light, setLight] = useState(null), [round, setRound] = useState(0);
  handler.current = onCode; waiting.current = busy;
  useAwake(state === "ready");
  useEffect(() => {
    let stream, reader, timer, stopped = false, last = "", lastAt = 0, faults = 0;
    const track = () => stream?.getVideoTracks()[0];
    async function look() {
      if (stopped) return;
      const v = video.current;
      if (v && v.readyState >= 2 && !waiting.current && document.visibilityState === "visible") {
        try {
          const text = await reader.read(v); faults = 0;
          if (text && !stopped && !(text === last && Date.now() - lastAt < 4000)) { last = text; lastAt = Date.now(); handler.current(text); }
          else if (text) lastAt = Date.now();
        } catch { if (++faults > 2) { reader.stop(); reader = workerReader(); faults = -20; } }       // the built-in reader does not work on this phone
      }
      timer = setTimeout(look, 110);
    }
    async function start() {
      if (!navigator.mediaDevices?.getUserMedia) { setState("none"); return; }
      setState("starting");
      try {
        stream = await navigator.mediaDevices.getUserMedia({ audio: false, video: { facingMode: { ideal: "environment" }, width: { ideal: 1280 }, height: { ideal: 720 } } });
        if (stopped) { stream.getTracks().forEach(t => t.stop()); return; }
        const v = video.current; v.srcObject = stream; await v.play();
        const can = track().getCapabilities?.() || {};
        if (can.focusMode?.includes("continuous")) track().applyConstraints({ advanced: [{ focusMode: "continuous" }] }).catch(() => {});
        if (can.torch) setLight(false);
        reader = reader || await builtInReader() || workerReader();
        if (stopped) { reader.stop(); return; }
        setState("ready"); look();
      } catch (e) { if (!stopped) setState(["NotAllowedError", "SecurityError"].includes(e?.name) ? "denied" : ["NotFoundError", "OverconstrainedError"].includes(e?.name) ? "none" : "error"); }
    }
    const back = () => { if (document.visibilityState === "visible" && track()?.readyState === "ended") setRound(r => r + 1); };      // some phones stop the camera when you switch apps
    start(); document.addEventListener("visibilitychange", back);
    video.current.lightTo = on => track()?.applyConstraints({ advanced: [{ torch: on }] }).then(() => setLight(on)).catch(() => setLight(null));
    return () => { stopped = true; clearTimeout(timer); document.removeEventListener("visibilitychange", back); reader?.stop(); stream?.getTracks().forEach(t => t.stop()); };
  }, [round]);
  const problem = NO_CAMERA[state];
  return <div className={`scanner is-${state}`}>
    <video ref={video} playsInline muted aria-hidden="true"/>
    {!problem && <div className="scanWindow" aria-hidden="true"><i/><i/><i/><i/>{state === "ready" && <b/>}</div>}
    {state === "starting" && <p className="scanSay">Opening the camera…</p>}
    {state === "ready" && hint && <p className="scanSay">{hint}</p>}
    {problem && <div className="scanStop" role="alert"><b>{problem[0]}</b><p>{problem[1]}</p>{state !== "none" && <button type="button" className="b ghost" onClick={() => setRound(r => r + 1)}>Try again</button>}</div>}
    {light !== null && state === "ready" && <button type="button" className={`scanLight ${light ? "on" : ""}`} aria-pressed={light} onClick={() => video.current.lightTo(!light)}>{light ? "Light off" : "Light on"}</button>}
    {children}
  </div>;
}
