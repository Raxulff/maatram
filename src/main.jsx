import React, { useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { createPortal } from "react-dom";
import { BrowserRouter, Routes, Route, Navigate, useNavigate } from "react-router-dom";
import QRCode from "qrcode";
import jsQR from "jsqr";
import "@fontsource-variable/plus-jakarta-sans";
import "@fontsource-variable/fraunces";
import logo from "./assets/maatram-logo.png";
import "./styles.css";

const API = import.meta.env.VITE_API_URL || "";
// the free server sleeps when nobody uses it: start waking it the moment the page opens
fetch(API + "/api/auth/config").catch(() => {});
let pending = 0, slowTimer = null;
function busyStart() { pending++; if (!slowTimer) slowTimer = setTimeout(() => document.body.classList.add("serverWaking"), 3500); }
function busyEnd() { pending = Math.max(0, pending - 1); if (!pending) { clearTimeout(slowTimer); slowTimer = null; document.body.classList.remove("serverWaking"); } }
async function api(path, options = {}) {
  busyStart();
  try { return await apiCall(path, options); } finally { busyEnd(); }
}
/* The free server may be asleep: keep asking until it is awake (up to 3 minutes) instead of failing. Only for requests that are safe to repeat. */
const SAFE_POSTS = ["/api/auth/login", "/api/auth/google", "/api/auth/demo"];
async function fetchAwake(path, options) {
  const safe = !options.method || options.method === "GET" || SAFE_POSTS.includes(path);
  const until = Date.now() + 180000;
  for (let wait = 2000; ; wait = Math.min(wait * 1.5, 8000)) {
    const again = () => safe && Date.now() < until && navigator.onLine !== false;
    try {
      const r = await fetch(API + path, options);
      if (![502, 503, 504].includes(r.status) || !again()) return r;
    } catch (e) { if (!again()) throw e; }
    await new Promise(done => setTimeout(done, wait));
  }
}
/* Officials go back to the officials' sign-in page, students to theirs. */
const loginPath = () => localStorage.getItem("maatram_portal") === "ADMIN" ? "/admin" : "/login";
async function apiCall(path, options = {}) {
  const token = localStorage.getItem("maatram_token");
  let response;
  try {
    response = await fetchAwake(path, {
      ...options,
      headers: { "Content-Type": "application/json", ...(token ? { Authorization: `Bearer ${token}` } : {}), ...options.headers }
    });
  } catch {
    const error = new Error("Cannot reach the server. Check your connection and try again.");
    error.status = 0; throw error;
  }
  const text = await response.text();
  let data = null;
  try { data = text ? JSON.parse(text) : null; } catch { data = null; }      // e.g. an HTML error page from a proxy
  if (!response.ok) {
    const fallback = response.status >= 500 ? "The server had a problem. Please try again in a moment." : "Request failed";
    const error = new Error(data?.detail || data?.message || fallback);
    error.status = response.status;
    // an expired or invalid login: go back to sign-in instead of leaving a half-working page
    if (response.status === 401 && token && !path.startsWith("/api/auth/") && !path.startsWith("/api/me/password")) {
      localStorage.removeItem("maatram_token");
      if (!window.location.pathname.startsWith("/login") && !window.location.pathname.startsWith("/admin")) window.location.href = loginPath();
    }
    throw error;
  }
  return data;
}

/* The site's own Google sign-in id. It is public (Google shows it to every visitor); having it here means the button never waits for the server. */
const GOOGLE_ID = import.meta.env.VITE_GOOGLE_CLIENT_ID || (import.meta.env.PROD ? "849729526651-8q6aquk3b6o1v8ujs9g7igssjfh48mse.apps.googleusercontent.com" : null);
function GoogleButton({ onToken, onError }) {
  const ref = React.useRef(null);
  const [clientId, setClientId] = useState(GOOGLE_ID);
  useEffect(() => {
    if (clientId !== null && clientId !== "") return;
    api("/api/auth/config").then(c => setClientId(c.googleClientId || "")).catch(() => setClientId(""));
  }, []);
  useEffect(() => {
    if (!clientId) return;
    function init() {
      if (!window.google || !ref.current) return;
      window.google.accounts.id.initialize({ client_id: clientId, callback: r => onToken(r.credential) });
      window.google.accounts.id.renderButton(ref.current, { theme: "outline", size: "large", text: "continue_with", width: 280 });
    }
    if (window.google?.accounts?.id) { init(); return; }
    const tag = document.createElement("script");
    tag.src = "https://accounts.google.com/gsi/client"; tag.async = true; tag.defer = true;
    tag.onload = init; tag.onerror = () => onError("Could not load Google sign-in.");
    document.head.appendChild(tag);
  }, [clientId]);
  if (clientId === null) return <div className="gmailBox"><small>Getting Google sign-in ready...</small></div>;
  if (!clientId) return <div className="gmailBox"><small>Google sign-in is not available right now. Please use your email and password.</small></div>;
  return <div className="gmailBox"><div ref={ref}/></div>;
}

/* Try the demo: look around as any role. The server refuses every change, so nothing is saved. */
const DEMO_DOMAIN = "@demo-tour.maatram.invalid";
const isDemoEmail = e => !!e && e.endsWith(DEMO_DOMAIN);
function DemoPicker() {
  const [open, setOpen] = useState(false); const [busy, setBusy] = useState(""); const [err, setErr] = useState("");
  async function go(role) {
    setBusy(role); setErr("");
    try { const r = await api("/api/auth/demo", { method: "POST", body: JSON.stringify({ role }) }); localStorage.setItem("maatram_token", r.token); window.location.href = "/"; }
    catch (e) { setErr(e.message); setBusy(""); }
  }
  const ROLES = [["STUDENT", "Student", "tick free days, join volunteering"], ["ANCHOR", "Anchor", "verify new students"], ["ZONE_INCHARGE", "Zone in-charge", "post volunteering, take attendance"], ["MODERATOR", "Moderator", "the Maatram office view"]];
  return <div className="demoBox">
    {!open ? <button type="button" className="demoBtn" onClick={() => setOpen(true)}><span className="demoDot"/>Try the demo</button> : <>
      <b>Look around as</b><span className="muted">Nothing you do in the demo is saved.</span>
      <div className="demoRoles">{ROLES.map(([k, t, d], i) => <button type="button" key={k} disabled={!!busy} style={{ animationDelay: `${i * 60}ms` }} onClick={() => go(k)}>
        <strong>{busy === k ? "Opening..." : t}</strong><small>{d}</small></button>)}</div>
      {err && <p className="formError">{err}</p>}
      <button type="button" className="linkBtn" onClick={() => setOpen(false)}>Cancel</button></>}
  </div>;
}

function AuthPage({ portal }) {
  const navigate = useNavigate();
  const isAdmin = portal === "ADMIN";
  // already signed in: straight to the planner (a sign-in that no longer works is cleared there)
  useEffect(() => { if (localStorage.getItem("maatram_token") && !window.location.search.includes("mode=register")) navigate("/", { replace: true }); }, []);
  const initialMode = !isAdmin && new URLSearchParams(window.location.search).get("mode") === "register" ? "register" : "login";
  const [mode, setMode] = useState(initialMode);          // login | register | forgot
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirm, setConfirm] = useState("");
  const [code, setCode] = useState("");
  const [sent, setSent] = useState(false);
  const [devOtp, setDevOtp] = useState("");
  const [error, setError] = useState("");
  const [info, setInfo] = useState("");
  const [loading, setLoading] = useState(false);

  function switchMode(m) { setMode(m); setError(""); setInfo(""); setSent(false); setCode(""); setPassword(""); setConfirm(""); setDevOtp(""); }
  function finish(result) { localStorage.setItem("maatram_token", result.token); navigate("/"); }
  async function run(fn) {
    setError(""); setInfo(""); setLoading(true);
    try { await fn(); } catch (err) { setError(err.message || "Something went wrong."); } finally { setLoading(false); }
  }
  const validEmail = /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(email.trim());

  const doLogin = e => { e.preventDefault(); run(async () => {
    if (!validEmail || !password) throw new Error("Enter your email and password.");
    finish(await api("/api/auth/login", { method: "POST", body: JSON.stringify({ email: email.trim(), password, portal }) }));
  }); };
  const checkPasswords = () => {
    if (!validEmail) throw new Error("Enter a valid email address.");
    if (password.length < 8) throw new Error("Password must be at least 8 characters.");
    if (password !== confirm) throw new Error("Passwords do not match.");
  };
  const resendCode = () => run(async () => {
    const r = await api("/api/auth/otp/request", { method: "POST", body: JSON.stringify({ email: email.trim() }) });
    setDevOtp(r?.devOtp || ""); setInfo("A new code was sent to your email.");
  });
  const submitCode = e => { e.preventDefault(); run(async () => {
    checkPasswords();
    if (!sent) {   // step 1: details are valid -> email the code
      const r = await api("/api/auth/otp/request", { method: "POST", body: JSON.stringify({ email: email.trim() }) });
      setSent(true); setDevOtp(r?.devOtp || "");
      setInfo(r?.emailed ? "We emailed a 6-digit code to " + email.trim() + ". Enter it below." : "Enter the 6-digit code to continue.");
      return;
    }
    const body = JSON.stringify({ email: email.trim(), code: code.trim(), password });
    if (mode === "register") finish(await api("/api/auth/register", { method: "POST", body }));
    else {
      await api("/api/auth/password/reset", { method: "POST", body });
      switchMode("login"); setInfo("Password updated. Sign in with your new password.");
    }
  }); };
  const googleSignIn = idToken => run(async () => finish(await api("/api/auth/google", { method: "POST", body: JSON.stringify({ idToken }) })));

  const title = isAdmin ? "Administration" : "Student planner";
  return <main className="authPage">
    <section className="authFrame">
      <div className="authLogo"><img src={logo} alt="Maatram Foundation"/><h1>{title}</h1></div>
      <div className="authCard">
        {mode === "login" && <form onSubmit={doLogin} noValidate>
          <label htmlFor="email">Enter a mail</label>
          <input id="email" type="email" value={email} onChange={e => setEmail(e.target.value)} autoComplete="email" placeholder="you@example.com"/>
          <label htmlFor="password">Enter password</label>
          <input id="password" type="password" value={password} onChange={e => setPassword(e.target.value)} autoComplete="current-password"/>
          <div className="authRow"><a href="#forgot" onClick={e => { e.preventDefault(); switchMode("forgot"); }}>Forgot password</a></div>
          {error && <p className="authError" role="alert">{error}</p>}
          {info && <p className="authInfo">{info}</p>}
          <button className="authPrimary" type="submit" disabled={loading}>{loading ? "Signing in..." : "Login"}</button>
        </form>}

        {mode !== "login" && <form onSubmit={submitCode} noValidate>
          <h2 className="authSub">{mode === "register" ? "Student registration" : "Reset password"}</h2>
          <label htmlFor="email2">Enter a mail</label>
          <input id="email2" type="email" value={email} disabled={sent} onChange={e => setEmail(e.target.value)} autoComplete="email" placeholder="you@example.com"/>
          <label htmlFor="np">{mode === "register" ? "Enter password" : "New password"}</label>
          <input id="np" type="password" value={password} disabled={sent} onChange={e => setPassword(e.target.value)} autoComplete="new-password" placeholder="At least 8 characters"/>
          <label htmlFor="cp">Re-enter password</label>
          <input id="cp" type="password" value={confirm} disabled={sent} onChange={e => setConfirm(e.target.value)} autoComplete="new-password"/>
          {sent && <>
            <label htmlFor="code">6-digit code sent to your email</label>
            <input id="code" value={code} onChange={e => setCode(e.target.value)} inputMode="numeric" autoComplete="one-time-code" autoFocus/>
            {devOtp && <p className="authInfo">Dev mode code: <strong>{devOtp}</strong></p>}
            <div className="authRow"><a href="#resend" onClick={e => { e.preventDefault(); resendCode(); }}>Resend code</a></div>
          </>}
          {error && <p className="authError" role="alert">{error}</p>}
          {info && <p className="authInfo">{info}</p>}
          <button className="authPrimary" type="submit" disabled={loading}>
            {loading ? "Please wait..." : sent ? (mode === "register" ? "Verify and create account" : "Verify and update password") : (mode === "register" ? "Register" : "Send code")}
          </button>
          <div className="authRow"><a href="#back" onClick={e => { e.preventDefault(); switchMode("login"); }}>Back to sign in</a></div>
        </form>}

        {!isAdmin && (mode === "login" || (mode === "register" && !sent)) && <>
          <div className="authDivider"><span>or</span></div>
          <GoogleButton onToken={googleSignIn} onError={setError}/>
        </>}
      </div>
      <div className="authLinks">
        {isAdmin
          ? <a href="/login">Student sign-in</a>
          : <><a href="/login?mode=register" onClick={e => { e.preventDefault(); switchMode("register"); }}>New student? Register</a>
              <a href="/admin">Officials sign in</a></>}
      </div>
      <DemoPicker/>
    </section>
  </main>;
}

const CAT_ICONS = {
  PHYSICAL_VERIFICATION: "M12 21s-7-5.2-7-11a7 7 0 0 1 14 0c0 5.8-7 11-7 11Zm0-8.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Z",
  TELE_VERIFICATION: "M5 4h4l2 5-2.5 1.5a11 11 0 0 0 5 5L15 13l5 2v4a2 2 0 0 1-2 2A16 16 0 0 1 3 6a2 2 0 0 1 2-2Z",
  PALM_SEED: "M12 21v-9m0 0c0-4 3-7 8-7 0 5-3 8-8 7Zm0 3c0-3-2-5-6-5 0 4 2 6 6 5Z",
  SCHOOL_VISIT: "M3 9l9-5 9 5-9 5-9-5Zm4 3v4c0 1.5 2.5 3 5 3s5-1.5 5-3v-4",
  OTHER: "M12 3l2.6 5.6 6.1.7-4.5 4.2 1.2 6L12 16.5 6.6 19.5l1.2-6L3.3 9.3l6.1-.7L12 3Z",
};
const CATEGORIES = [["PHYSICAL_VERIFICATION", "Physical verification"], ["TELE_VERIFICATION", "Tele verification"], ["PALM_SEED", "Palm seed plantation"], ["SCHOOL_VISIT", "School visit"], ["SPOC", "SPOC"], ["OTHER", "Other volunteering"]];
/* Courses offered in Tamil Nadu colleges, with how many years each takes (the server sends the same list). */
const COURSES_FALLBACK = [
  { degree: "B.E.", years: 4, branches: ["Computer Science and Engineering", "Electronics and Communication Engineering", "Electrical and Electronics Engineering", "Mechanical Engineering", "Civil Engineering", "Artificial Intelligence and Data Science", "Computer Science and Business Systems", "Biomedical Engineering", "Automobile Engineering", "Aeronautical Engineering", "Instrumentation and Control Engineering", "Mechatronics Engineering", "Robotics and Automation"] },
  { degree: "B.Tech", years: 4, branches: ["Information Technology", "Artificial Intelligence and Data Science", "Artificial Intelligence and Machine Learning", "Biotechnology", "Chemical Engineering", "Computer Science and Business Systems", "Food Technology", "Textile Technology", "Cyber Security"] },
  { degree: "B.Sc", years: 3, branches: ["Computer Science", "Mathematics", "Physics", "Chemistry", "Biotechnology", "Microbiology", "Biochemistry", "Visual Communication", "Nutrition and Dietetics", "Psychology", "Information Technology", "Data Science", "Electronics", "Statistics", "Zoology", "Botany", "Nursing"] },
  { degree: "B.Com", years: 3, branches: ["General", "Computer Applications", "Corporate Secretaryship", "Accounting and Finance", "Bank Management", "Professional Accounting", "Information Systems Management"] },
  { degree: "BCA", years: 3, branches: ["Computer Applications", "Data Science", "Cloud Computing"] },
  { degree: "BBA", years: 3, branches: ["General", "Business Analytics", "Logistics", "Hospital Administration"] },
  { degree: "B.A.", years: 3, branches: ["English", "Tamil", "Economics", "History", "Political Science", "Sociology", "Journalism", "Defence Studies"] },
  { degree: "B.Arch", years: 5, branches: ["Architecture"] },
  { degree: "B.Pharm", years: 4, branches: ["Pharmacy"] },
  { degree: "B.Ed", years: 2, branches: ["Education"] },
  { degree: "Diploma", years: 3, branches: ["Computer Engineering", "Electronics and Communication", "Electrical and Electronics", "Mechanical", "Civil", "Automobile"] },
  { degree: "M.E.", years: 2, branches: ["Computer Science and Engineering", "VLSI Design", "Power Electronics", "Structural Engineering", "Embedded Systems", "Communication Systems"] },
  { degree: "M.Tech", years: 2, branches: ["Information Technology", "Data Science", "Biotechnology"] },
  { degree: "M.Sc", years: 2, branches: ["Computer Science", "Mathematics", "Physics", "Chemistry", "Data Science", "Biotechnology", "Microbiology"] },
  { degree: "M.Com", years: 2, branches: ["General", "Computer Applications"] },
  { degree: "M.A.", years: 2, branches: ["English", "Tamil", "Economics", "Social Work"] },
  { degree: "MBA", years: 2, branches: ["General", "Finance", "Marketing", "Human Resources", "Business Analytics"] },
  { degree: "MCA", years: 2, branches: ["Computer Applications"] },
];

/** A scrollable list you can search: tap a row to pick it. */
function PickList({ items, value, onPick, placeholder, render = x => x, keyOf = x => x, group }) {
  const [q, setQ] = useState("");
  const listRef = useRef(null);
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const shown = items.filter(it => { const t = (keyOf(it) + " " + (group ? group(it) : "")).toLowerCase(); return words.every(w => t.includes(w)); });
  useEffect(() => { const el = listRef.current && listRef.current.querySelector(".pick.on"); if (el) el.scrollIntoView({ block: "nearest" }); }, []);
  let lastGroup = null;
  return <div className="pickBox">
    <div className="pickSearch"><span aria-hidden="true">&#128269;</span><input value={q} onChange={e => setQ(e.target.value)} placeholder={placeholder}/>{q && <button type="button" onClick={() => setQ("")} aria-label="Clear">&#10005;</button>}</div>
    <div className="pickList" ref={listRef} role="listbox">
      {shown.length === 0 && <p className="pickEmpty">Nothing matches "{q}". Try a shorter word.</p>}
      {shown.map((it, i) => {
        const g = group ? group(it) : null; const head = g && g !== lastGroup; lastGroup = g;
        return <React.Fragment key={keyOf(it)}>
          {head && <div className="pickGroup">{g}</div>}
          <button type="button" role="option" aria-selected={value === keyOf(it)} className={`pick ${value === keyOf(it) ? "on" : ""}`} style={{ animationDelay: `${Math.min(i, 12) * 25}ms` }} onClick={() => onPick(it)}>
            <span>{render(it)}</span>{value === keyOf(it) && <i aria-hidden="true">&#10003;</i>}</button>
        </React.Fragment>;
      })}
    </div>
  </div>;
}

function ProfileForm({ onCreated }) {
  const thisYear = new Date().getFullYear();
  const [step, setStep] = useState(0);
  const [form, setForm] = useState({ name: "", phone: "", college: "", degree: "", branch: "", batchStart: null, lateral: false });
  const [colleges, setColleges] = useState([]);
  const [courses, setCourses] = useState(COURSES_FALLBACK);
  const [notice, setNotice] = useState(""); const [saving, setSaving] = useState(false);
  useEffect(() => {
    api("/api/colleges").then(setColleges).catch(() => {});
    api("/api/catalog/courses").then(c => { if (Array.isArray(c) && c.length) setCourses(c); }).catch(() => {});
  }, []);
  const set = (k, v) => setForm(f => ({ ...f, [k]: v }));
  const course = courses.find(c => c.degree === form.degree);
  const years = course ? course.years : 4;
  const endYear = form.batchStart ? form.batchStart + years - (form.lateral ? 1 : 0) : null;
  const sortedColleges = [...colleges].sort((a, b) => (a.zone || "").localeCompare(b.zone || "", undefined, { numeric: true }) || a.name.localeCompare(b.name));
  const STEPS = ["You", "College", "Course", "Joined"];
  function next() {
    setNotice("");
    if (step === 0) {
      if (form.name.trim().length < 2) return setNotice("Enter your full name.");
      if (!/^\+?[0-9]{10,13}$/.test(form.phone.replace(/[\s-]/g, ""))) return setNotice("Enter a valid 10-digit phone number.");
    }
    if (step === 1 && !form.college) return setNotice("Pick your college from the list.");
    if (step === 2 && (!form.degree || !form.branch)) return setNotice("Pick your degree and then your branch.");
    setStep(step + 1);
  }
  async function submit() {
    if (!form.batchStart) { setNotice("Tap the year you joined college."); return; }
    setSaving(true); setNotice("");
    try {
      await api("/api/student/profile", { method: "POST", body: JSON.stringify({
        name: form.name.trim(), degree: form.degree, branch: form.branch, college: form.college,
        batchStart: form.batchStart, batchEnd: endYear, lateral: form.lateral, phone: form.phone.replace(/[\s-]/g, "") }) });
      showTick("Profile sent to your anchor");
      onCreated();
    } catch (err) { setNotice(err.message); } finally { setSaving(false); }
  }
  return <div className="onboardForm obWizard">
    <div className="obHead"><p className="eyebrow">Welcome to Maatram</p><h2>Set up your profile</h2><p className="muted">Four quick steps. Your college anchor checks it once, then events open for you.</p></div>
    <ol className="obSteps">{STEPS.map((s, i) => <li key={s} className={i < step ? "done" : i === step ? "on" : ""}><b>{i < step ? "✓" : i + 1}</b><span>{s}</span></li>)}</ol>
    <div className="obBody" key={step}>
      {step === 0 && <div className="onboardGrid">
        <div className="field full"><label htmlFor="ob-name">Your full name</label><input id="ob-name" value={form.name} onChange={e => set("name", e.target.value)} autoComplete="name" autoFocus/></div>
        <div className="field full"><label htmlFor="ob-phone">Phone number</label><input id="ob-phone" type="tel" inputMode="tel" placeholder="10-digit mobile number" value={form.phone} onChange={e => set("phone", e.target.value)}/></div>
      </div>}
      {step === 1 && <PickList items={sortedColleges.length ? sortedColleges : []} value={form.college} keyOf={c => c.name} render={c => c.name} group={c => c.zone || "Other"}
        placeholder="Search your college, e.g. Vels or Karpagam" onPick={c => { set("college", c.name); setTimeout(() => setStep(2), 220); }}/>}
      {step === 2 && <div className="courseStep">
        <div className="degreeRow" role="listbox" aria-label="Degree">{courses.map((c, i) => <button type="button" key={c.degree} style={{ animationDelay: `${i * 30}ms` }} className={`degChip ${form.degree === c.degree ? "on" : ""}`}
          onClick={() => setForm(f => ({ ...f, degree: c.degree, branch: c.branches.length === 1 ? c.branches[0] : (f.degree === c.degree ? f.branch : "") }))}><b>{c.degree}</b><small>{c.years} years</small></button>)}</div>
        {course ? <PickList key={course.degree} items={course.branches} value={form.branch} placeholder={`Search ${course.degree} branches`} onPick={b => { set("branch", b); setTimeout(() => setStep(3), 220); }}/>
          : <p className="pickEmpty">Tap your degree above, then pick your branch.</p>}
      </div>}
      {step === 3 && <div className="yearStep">
        <p className="yearSummary"><b>{form.degree} {form.branch}</b><span>{form.college}</span></p>
        <h3>Which year did you join?</h3>
        <div className="yearRow">{Array.from({ length: 7 }, (_, i) => thisYear + 1 - i).reverse().map(y => <button type="button" key={y} className={`yearChip ${form.batchStart === y ? "on" : ""}`} onClick={() => set("batchStart", y)}>{y}</button>)}</div>
        <label className="lateral"><input type="checkbox" checked={form.lateral} onChange={e => set("lateral", e.target.checked)}/> I joined directly in the 2nd year (lateral entry)</label>
        {endYear && <div className="batchCard" key={endYear}><span>Your batch</span><strong>{form.batchStart} &ndash; {endYear}</strong><small>{years}-year course{form.lateral ? ", from the 2nd year" : ""} · we worked out the end year for you</small></div>}
      </div>}
    </div>
    {notice && <p className="formError">{notice}</p>}
    <div className="obNav">
      {step > 0 && <button type="button" className="btn" onClick={() => { setNotice(""); setStep(step - 1); }}>&larr; Back</button>}
      {step < 3 ? <button type="button" className="primaryButton" onClick={next}>Next &rarr;</button>
        : <button type="button" className="primaryButton" disabled={saving || !form.batchStart} onClick={submit}>{saving ? "Sending..." : "Send to my anchor"}</button>}
    </div>
    <p className="onboardHint">These details are set once. Your college anchor checks them before events open for you.</p>
  </div>;
}

const shownEmail = e => (e && !/\.invalid$/i.test(e)) ? e : "";
/* In-page dialogs instead of the browser's pop-ups. askConfirm -> true/false, askText -> text or null. */
let dialogSink = null;
const askConfirm = (message, opts = {}) => new Promise(res => dialogSink ? dialogSink({ kind: "confirm", message, ...opts, res }) : res(true));
const askText = (message, opts = {}) => new Promise(res => dialogSink ? dialogSink({ kind: "text", message, ...opts, res }) : res(null));

function DialogHost() {
  const [d, setD] = useState(null); const [val, setVal] = useState("");
  useEffect(() => { dialogSink = x => { setVal(""); setD(x); }; return () => { dialogSink = null; }; }, []);
  useEffect(() => {
    if (!d) return;
    const esc = e => { if (e.key === "Escape") { const r = d.res; setD(null); r(d.kind === "text" ? null : false); } };
    document.addEventListener("keydown", esc); return () => document.removeEventListener("keydown", esc);
  }, [d]);
  if (!d) return null;
  const done = v => { const r = d.res; setD(null); r(v); };
  const cancel = () => done(d.kind === "text" ? null : false);
  const ok = e => { e.preventDefault(); if (d.kind === "text") { if (!val.trim()) return; done(val.trim()); } else done(true); };
  return <div className="dlgBack" onMouseDown={e => { if (e.target === e.currentTarget) cancel(); }}>
    <form className="dlg" role="dialog" aria-modal="true" aria-label={d.title || "Confirm"} onSubmit={ok}>
      <button type="button" className="dlgClose" aria-label="Close" onClick={cancel}>&#10005;</button>
      <h3>{d.title || (d.kind === "text" ? "Please enter" : "Please confirm")}</h3>
      <p>{d.message}</p>
      {d.kind === "text" && <input autoFocus placeholder={d.placeholder || ""} value={val} onChange={e => setVal(e.target.value)} maxLength={500}/>}
      <div className="dlgActions">
        <button type="button" className="btn" onClick={cancel}>Close</button>
        <button className={`btn primary ${d.danger ? "dangerSolid" : ""}`} type="submit" autoFocus={d.kind !== "text"}>{d.confirmText || "OK"}</button>
      </div>
    </form>
  </div>;
}

function Notice({ text, onClose }) {
  if (!text) return null;
  return <p className="toast" role="status"><span>{text}</span><button type="button" className="toastClose" aria-label="Close message" onClick={onClose}>&#10005;</button></p>;
}

const fmt = (iso) => iso ? new Date(iso).toLocaleString() : "";

const safeUrl = (u) => /^https?:\/\//i.test(u || "") ? u : null;

function SelectedDetails({ id }) {
  const [d, setD] = useState(null);
  useEffect(() => { api(`/api/student/events/${id}/details`).then(setD).catch(() => setD(null)); }, [id]);
  if (!d) return null;
  return <div className="eventDetails">
    {safeUrl(d.whatsappLink) && <p><a href={d.whatsappLink} target="_blank" rel="noopener noreferrer">Join the WhatsApp group</a></p>}
    {d.instructions.length > 0 && <><strong>Instructions</strong><ul>
      {d.instructions.map(i => <li key={i.id}>{i.type === "VIDEO"
        ? (safeUrl(i.urlOrText) ? <a href={i.urlOrText} target="_blank" rel="noopener noreferrer">Watch video</a> : "Video")
        : i.urlOrText}</li>)}
    </ul></>}
  </div>;
}

function AccountSettings({ profile, me, onChanged }) {
  const [phone, setPhone] = useState(profile.phone || "");
  const [newEmail, setNewEmail] = useState(""); const [code, setCode] = useState(""); const [codeSent, setCodeSent] = useState(false);
  const [msg, setMsg] = useState(""); const [ok, setOk] = useState(false);
  const next = profile.lastEditedAt ? new Date(new Date(profile.lastEditedAt).getTime() + 7 * 864e5) : null;
  const locked = next && next > new Date();
  const say = (m, good = false) => { setMsg(m); setOk(good); };
  async function savePhone(e) {
    e.preventDefault(); say("");
    try {
      await api("/api/student/profile", { method: "PUT", body: JSON.stringify({ name: profile.name, degree: profile.degree, branch: profile.branch, college: profile.college, phone: phone.replace(/[\s-]/g, "") }) });
      say("Phone number saved.", true); onChanged();
    } catch (err) { say(err.message); }
  }
  async function sendCode() {
    say("");
    try { await api("/api/auth/otp/request", { method: "POST", body: JSON.stringify({ email: newEmail.trim() }) }); setCodeSent(true); say("We emailed a code to " + newEmail.trim() + ".", true); }
    catch (err) { say(err.message); }
  }
  async function saveEmail(e) {
    e.preventDefault(); say("");
    try {
      const r = await api("/api/student/email", { method: "POST", body: JSON.stringify({ newEmail: newEmail.trim(), code: code.trim() }) });
      localStorage.setItem("maatram_token", r.token); say("Email changed to " + r.email + ".", true); setCodeSent(false); setNewEmail(""); setCode(""); setTimeout(() => window.location.reload(), 800);
    } catch (err) { say(err.message); }
  }
  const locked_ = (label, value) => <label>{label}<input value={value || ""} disabled/></label>;
  return <>
    <p className="muted">Name, college, branch, degree and batch are set once at sign-up and cannot be changed. Phone and email can be changed once a week{locked ? ` (next edit: ${next.toLocaleDateString()})` : ""}.</p>
    <div className="formGrid">
      {locked_("Name", profile.name)}{locked_("College", profile.college)}{locked_("Branch", profile.branch)}{locked_("Degree", profile.degree)}
      {locked_("Batch", profile.batchStart && profile.batchEnd ? `${profile.batchStart}-${profile.batchEnd}` : "")}
    </div>
    <h3 className="subhead">Phone number</h3>
    <form onSubmit={savePhone} className="formGrid">
      <label>Phone<input type="tel" value={phone} onChange={e => setPhone(e.target.value)} disabled={locked}/></label>
      <div><button className="btn primary" disabled={locked}>Save phone</button></div>
    </form>
    <h3 className="subhead">Email</h3>
    <p className="muted">Current: {me.email}</p>
    <form onSubmit={e => { if (!codeSent) { e.preventDefault(); sendCode(); } else saveEmail(e); }} className="formGrid">
      <label>New email<input type="email" value={newEmail} onChange={e => setNewEmail(e.target.value)} disabled={locked || codeSent}/></label>
      {codeSent && <label>Code from your new email<input value={code} onChange={e => setCode(e.target.value)} inputMode="numeric"/></label>}
      <div>{!codeSent ? <button type="button" className="btn primary" disabled={locked || !newEmail.trim()} onClick={sendCode}>Send code</button>
        : <button className="btn primary">Confirm new email</button>}</div>
    </form>
    {msg && <p className={ok ? "formSuccess" : "formError"}>{msg}</p>}
  </>;
}

function WaitingForVerification({ status }) {
  return <section className="lockedEvents" aria-label="Events locked">
    <div className="lockedPreview" aria-hidden="true">
      {[0, 1, 2].map(n => <div className="ghostCard" key={n}><span className="ghostLine w60"/><span className="ghostLine w90"/><span className="ghostLine w40"/><span className="ghostBtn"/></div>)}
    </div>
    <div className="lockedOverlay">
      <div className="lockCircle" aria-hidden="true"><svg viewBox="0 0 24 24" width="30" height="30" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round"><rect x="5" y="11" width="14" height="9" rx="2"/><path d="M8 11V8a4 4 0 0 1 8 0v3"/></svg></div>
      <h2>{status === "REJECTED" ? "Profile not verified" : "Wait for verification"}</h2>
    </div>
  </section>;
}

function QrCheckIn({ id }) {
  const [img, setImg] = useState(""); const [msg, setMsg] = useState("");
  useEffect(() => {
    let stop = false, timer;
    async function refresh() {
      try {
        const r = await api(`/api/student/events/${id}/qr`);
        const url = await QRCode.toDataURL(r.token, { width: 220, margin: 1 });
        if (!stop) { setImg(url); setMsg(""); }
      } catch (e) { if (!stop) { setImg(""); setMsg(e.message); } }
      if (!stop) timer = setTimeout(refresh, 20000);
    }
    refresh();
    return () => { stop = true; clearTimeout(timer); };
  }, [id]);
  return <div className="qrBox"><strong>Attendance check-in</strong>
    {img ? <><img src={img} alt="Attendance QR code" width="220" height="220"/><small>Show this to your zone in-charge. One scan marks you present. It refreshes every 20 seconds.</small></> : <small>{msg || "Loading..."}</small>}
  </div>;
}

function Bell() {
  const [open, setOpen] = useState(false); const [data, setData] = useState({ unread: 0, items: [] });
  async function load() { try { setData(await api("/api/notifications")); } catch {} }
  useEffect(() => { load(); const t = setInterval(load, 30000); return () => clearInterval(t); }, []);
  useEffect(() => {
    if (!open) return;
    const away = e => { if (!e.target.closest || !e.target.closest(".bellWrap")) setOpen(false); };
    const esc = e => { if (e.key === "Escape") setOpen(false); };
    document.addEventListener("mousedown", away); document.addEventListener("keydown", esc);
    return () => { document.removeEventListener("mousedown", away); document.removeEventListener("keydown", esc); };
  }, [open]);
  async function readOne(n) { if (n.readAt) return; try { await api(`/api/notifications/${n.id}/read`, { method: "POST" }); load(); } catch {} }
  async function readAll() { try { await api("/api/notifications/read-all", { method: "POST" }); load(); } catch {} }
  return <div className="bellWrap">
    <button type="button" className="bellButton" aria-label={`Notifications, ${data.unread} unread`} aria-expanded={open} onClick={() => { setOpen(!open); if (!open) load(); }}>
      <svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M6 9a6 6 0 1 1 12 0c0 5 2 6 2 6H4s2-1 2-6Zm4 9a2 2 0 0 0 4 0"/></svg>
      {data.unread > 0 && <span className="bellBadge">{data.unread > 9 ? "9+" : data.unread}</span>}
    </button>
    {open && <div className="bellPanel" role="dialog" aria-label="Notifications">
      <div className="bellHead"><strong>Notifications</strong>{data.unread > 0 && <button type="button" className="linkButton" onClick={readAll}>Mark all read</button>}</div>
      {data.items.length === 0 ? <p className="muted bellEmpty">You are all caught up.</p> : <ul className="bellList">
        {data.items.map(n => <li key={n.id} className={n.readAt ? "" : "unread"} onClick={() => readOne(n)}><span>{n.message}</span><small>{fmt(n.createdAt)}</small></li>)}
      </ul>}
    </div>}
  </div>;
}

const dayOf = iso => iso ? new Date(iso).getDate() : "";
const monOf = iso => iso ? new Date(iso).toLocaleString(undefined, { month: "short" }).toUpperCase() : "";
const clock = iso => iso ? new Date(iso).toLocaleTimeString(undefined, { hour: "numeric", minute: "2-digit" }) : "";
const longDay = iso => iso ? new Date(iso).toLocaleDateString(undefined, { weekday: "short", day: "numeric", month: "short", year: "numeric" }) : "";
function timeLeft(iso) {
  const ms = new Date(iso) - new Date();
  if (ms <= 0) return "Closed";
  const d = Math.floor(ms / 864e5), h = Math.floor(ms % 864e5 / 36e5);
  return d > 0 ? `${d}d ${h}h left` : `${h}h left`;
}
const EAGER = [["LOW", "Low", "I can come if needed"], ["MEDIUM", "Medium", "I'd like to join"], ["HIGH", "High", "I really want to be there"]];
const STATUS_TEXT = { DRAFT: "Draft", PUBLISHED: "Open for applications", APPLICATIONS_CLOSED: "Applications closed", ALLOCATED: "Seats allocated", ONGOING: "Happening now", COMPLETED: "Completed" };

/* ---------- shared building blocks ---------- */
/** Each tab has its own address (#/events, #/events/12), so links, Back and refresh all work. */
function useHashTab(defaultTab, allowed) {
  const read = () => { const h = decodeURIComponent(window.location.hash.replace(/^#\/?/, "")); const [t, ...rest] = h.split("/");
    return { tab: allowed.includes(t) ? t : defaultTab, sub: rest.join("/") || null }; };
  const [st, setSt] = useState(read);
  useEffect(() => { const on = () => { setSt(read()); window.scrollTo({ top: 0, behavior: "smooth" }); }; window.addEventListener("hashchange", on); return () => window.removeEventListener("hashchange", on); }, []);
  const go = (tab, sub) => { const h = "#/" + tab + (sub ? "/" + sub : ""); if (window.location.hash !== h) window.location.hash = h; else setSt(read()); };
  return [st.tab, st.sub, go];
}

let tickSink = null;
/** A big animated tick after something was done (accepted, submitted, verified...). */
const showTick = text => tickSink && tickSink(text);
function TickHost() {
  const [t, setT] = useState(null);
  useEffect(() => { tickSink = text => setT({ text, k: Date.now() }); return () => { tickSink = null; }; }, []);
  useEffect(() => { if (!t) return; const h = setTimeout(() => setT(null), 1500); return () => clearTimeout(h); }, [t]);
  if (!t) return null;
  return createPortal(<div className="tickHost" key={t.k} role="status" aria-live="polite">
    <div className="tickCard"><svg viewBox="0 0 80 80" className="tickSvgBig" aria-hidden="true"><circle cx="40" cy="40" r="34"/><path d="M24 41l11 11 22-24"/></svg>
      {Array.from({ length: 10 }).map((_, i) => <i key={i} className="tickRay" style={{ "--a": `${i * 36}deg` }}/>)}
      <b>{t.text}</b></div></div>, document.body);
}

const HERO_ART = {
  ticket: <g className="artInner"><rect x="14" y="22" width="92" height="50" rx="10" fill="#ffd45a"/><path d="M14 47a7 7 0 0 0 0-0" /><circle cx="14" cy="47" r="8" fill="#1c150a"/><circle cx="106" cy="47" r="8" fill="#1c150a"/>
    <path d="M70 26v42" stroke="#1c150a" strokeWidth="2" strokeDasharray="4 4"/><path d="M26 38h34M26 48h26M26 58h20" stroke="#1c150a" strokeWidth="4" strokeLinecap="round"/><path d="M80 40l4 8 9 1-7 6 2 9-8-5-8 5 2-9-7-6 9-1z" fill="#1c150a"/></g>,
  shield: <g className="artInner"><path d="M60 10l38 14v24c0 22-16 36-38 44-22-8-38-22-38-44V24z" fill="#ffd45a"/><path d="M60 18l30 11v19c0 17-12 29-30 36z" fill="#f0a800"/>
    <path d="M43 50l12 12 24-26" stroke="#1c150a" strokeWidth="7" fill="none" strokeLinecap="round" strokeLinejoin="round"/></g>,
  qr: <g className="artInner"><rect x="22" y="12" width="76" height="76" rx="12" fill="#fff7dc"/>
    {[[30, 20], [70, 20], [30, 60]].map(([x, y]) => <g key={x + "" + y}><rect x={x} y={y} width="20" height="20" rx="4" fill="#1c150a"/><rect x={x + 6} y={y + 6} width="8" height="8" fill="#ffd45a"/></g>)}
    {[[60, 40], [70, 50], [80, 62], [62, 72], [76, 76], [52, 60]].map(([x, y]) => <rect key={x + "" + y} x={x} y={y} width="7" height="7" fill="#1c150a"/>)}<rect className="qrScan" x="22" y="14" width="76" height="4" rx="2" fill="#f0a800"/></g>,
  people: <g className="artInner"><circle cx="40" cy="38" r="13" fill="#ffd45a"/><path d="M18 80c2-16 12-24 22-24s20 8 22 24z" fill="#ffd45a"/><circle cx="80" cy="34" r="15" fill="#f0a800"/><path d="M56 80c2-18 13-27 24-27s22 9 24 27z" fill="#f0a800"/></g>,
};
function HeroArt({ kind }) {
  return <div className={`heroArt ha-${kind}`} aria-hidden="true">
    <span className="capGlow"/>
    <svg viewBox="0 0 120 96" width="120" height="96">{HERO_ART[kind]}</svg>
    {Array.from({ length: 7 }).map((_, i) => <i key={i} className={`gc g${i}`}/>)}
    {Array.from({ length: 5 }).map((_, i) => <b key={i} className={`spark k${i}`}/>)}
  </div>;
}

function PageHead({ kicker, title, sub, children, art }) {
  return <header className={`pageHead ${art ? "hasArt" : ""}`}>
    {art && <HeroArt kind={art}/>}
    <div className="phText"><p className="phKicker">{kicker}</p><h2>{title}</h2>{sub && <p className="phSub">{sub}</p>}</div>
    {children && <div className="phSide">{children}</div>}
  </header>;
}
function CountUp({ value, duration = 1100 }) {
  const [shown, setShown] = useState(0); const from = useRef(0);
  useEffect(() => {
    const target = Number(value) || 0, start = from.current, t0 = performance.now(); let raf;
    const step = t => { const k = Math.min(1, (t - t0) / duration), e = 1 - Math.pow(1 - k, 4);
      const v = Math.round(start + (target - start) * e); setShown(v); if (k < 1) raf = requestAnimationFrame(step); else from.current = target; };
    raf = requestAnimationFrame(step); return () => cancelAnimationFrame(raf);
  }, [value]);
  return <>{shown}</>;
}
function Kpi({ label, value, hint, tone = "", onClick }) {
  const Tag = onClick ? "button" : "div";
  return <Tag type={onClick ? "button" : undefined} className={`kpi ${tone} ${onClick ? "click" : ""}`} onClick={onClick}>
    <strong>{typeof value === "number" ? <CountUp value={value}/> : (value ?? 0)}</strong><span>{label}</span>{hint && <small>{hint}</small>}{onClick && <i className="kpiGo" aria-hidden="true">&rarr;</i>}
  </Tag>;
}
function Skeleton({ rows = 3 }) {
  return <div className="skel" aria-busy="true" aria-label="Loading">{Array.from({ length: rows }).map((_, i) => <div key={i} className="skelRow"><span/><span/><span/></div>)}</div>;
}
const pct = (a, b) => b ? Math.round(a * 100 / b) : 0;

/* ---------- anchor / zone in-charge home ---------- */
/* Download an Excel file from the server (needs the sign-in, so it is fetched, then saved). */
async function downloadFile(path, name) {
  busyStart();
  try {
    const token = localStorage.getItem("maatram_token");
    const r = await fetch(API + path, { headers: token ? { Authorization: `Bearer ${token}` } : {} });
    if (!r.ok) { let m = "Could not make the file. Please try again."; try { m = (await r.json()).message || m; } catch { /* not json */ } throw new Error(m); }
    const blob = await r.blob(); const a = document.createElement("a");
    a.href = URL.createObjectURL(blob); a.download = name; document.body.appendChild(a); a.click(); a.remove(); setTimeout(() => URL.revokeObjectURL(a.href), 3000);
    showTick("Excel file downloaded");
  } finally { busyEnd(); }
}
function ExcelButton({ path, name, label, className = "btn" }) {
  const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  return <span className="xlWrap"><button type="button" className={`${className} xlBtn`} disabled={busy} onClick={async () => { setBusy(true); setErr(""); try { await downloadFile(path, name); } catch (e) { setErr(e.message); } finally { setBusy(false); } }}>
    <span className="xlIcon" aria-hidden="true">X</span>{busy ? "Preparing..." : label}</button>{err && <small className="formError">{err}</small>}</span>;
}

/* What each role does, and what the website does for them. */
const ROLE_FLOW = {
  ANCHOR: [["you", "Verify new students", "Open the profile, tick the checklist, verify. About a minute each."],
    ["auto", "Students keep themselves ready", "The website reminds students every week to tick their free days."],
    ["auto", "Seats are filled fairly", "Students who did less volunteering get seats first. Dropouts are replaced automatically."],
    ["auto", "Files come to you", "Download your college's students and their events as Excel whenever you want."]],
  ZONE_INCHARGE: [["you", "Create an event", "Pick a template and the best day. Publish."],
    ["auto", "Students join and confirm", "Students in range get it, seats go fairly, unconfirmed seats pass to the next student."],
    ["you", "Scan at the venue", "Attendance opens by itself an hour before. Scan each student's QR once: they are present."],
    ["auto", "Report arrives", "The event closes by itself and the Excel report is ready for you."]],
};
function RoleFlow({ role }) {
  const steps = ROLE_FLOW[role]; if (!steps) return null;
  return <section className="panel flowPanel"><h3 className="secTitle">How it works for you</h3>
    <ol className="flowSteps">{steps.map(([who, t, d], i) => <li key={t} className={who} style={{ animationDelay: `${i * 120}ms` }}>
      <span className="flowNum">{who === "auto" ? "⚡" : i + 1}</span><b>{t}</b><p>{d}</p><em>{who === "auto" ? "Automatic" : "You"}</em></li>)}</ol></section>;
}

function OfficeHome({ me, goTo }) {
  const [h, setH] = useState(null); const [msg, setMsg] = useState(""); const [busy, setBusy] = useState(false);
  useEffect(() => { api("/api/office/home").then(setH).catch(() => setH({ contacts: [], colleges: [] })); }, []);
  const isAnchor = me.role === "ANCHOR";
  if (!h) return <section className="panel"><Skeleton rows={4}/></section>;
  const todo = isAnchor ? h.pendingProfiles || 0 : h.pendingContributions || 0;
  const evs = h.upcomingEvents || [];
  async function remind() {
    setBusy(true); setMsg("");
    try { const r = await api("/api/office/remind-availability", { method: "POST" }); if (r.sent) showTick(`Reminder sent to ${r.sent}`); setMsg(r.sent ? `Reminder sent to ${r.sent} student${r.sent === 1 ? "" : "s"}.` : "Everyone is ready."); }
    catch (e) { setMsg(e.message); } finally { setBusy(false); }
  }
  return <>
    <PageHead art="shield" kicker={isAnchor ? "Anchor" : "Zone in-charge"} title={isAnchor ? me.college : h.zone || me.zone}
      sub={isAnchor ? `${h.zone || "No zone yet"} · you only verify new students. The rest is automatic.` : `${(h.colleges || []).length} colleges · create events and scan at the venue. The rest is automatic.`}>
      <span className="roleSeal">{isAnchor ? "Anchor" : "Zone in-charge"}</span>
    </PageHead>
    <section className={`todoHero ${todo ? "" : "done"}`}>
      {todo ? <><div className="todoNum"><CountUp value={todo}/></div>
        <div className="grow"><b>{isAnchor ? `student${todo === 1 ? "" : "s"} waiting for you` : `volunteering claim${todo === 1 ? "" : "s"} to check`}</b><p>{isAnchor ? "One at a time: open, tick, verify. The next one opens by itself." : "Outside-Maatram work your students claimed."}</p></div>
        <button type="button" className="joinBtn" onClick={() => goTo("verification")}>Start &rarr;</button></>
      : <><div className="todoNum ok">&#10003;</div><div className="grow"><b>Nothing to do right now</b><p>{isAnchor ? "No student is waiting. You get a notification when someone signs up." : "No claims are waiting."}</p></div>
        {!isAnchor && <button type="button" className="joinBtn" onClick={() => goTo("events")}>+ New volunteering</button>}</>}
    </section>
    <div className="kpiRow three">
      <Kpi label="Verified students" value={h.verified} hint={`of ${h.students} students`}/>
      <Kpi label="Ready for events" value={h.availabilitySet} hint={`${pct(h.availabilitySet, h.verified)}% shared free days`}/>
      <Kpi label="Coming volunteering" value={evs.length}/>
    </div>
    <RoleFlow role={me.role}/>
    <div className="homeGrid">
      <section className="panel">
        <h3 className="secTitle">Coming volunteering</h3>
        {evs.length === 0 ? <p className="muted">No events coming up for your {isAnchor ? "college" : "zone"}.</p> :
          <ul className="homeEvents">{evs.slice(0, 5).map((e, i) => <li key={e.id} style={{ animationDelay: `${i * 80}ms` }}>
            <div className="evDate sm"><b>{dayOf(e.startAt)}</b><span>{monOf(e.startAt)}</span></div>
            <div className="grow"><b>{e.title}</b><span className="muted">{STATUS_TEXT[e.status] || e.status} · {e.venue}</span></div>
            <div className="heNums"><span><b>{e.selected}</b>going</span>{e.waitlisted > 0 && <span><b>{e.waitlisted}</b>waiting</span>}</div>
          </li>)}</ul>}
        {h.notReady > 0 && <p className="softNote">&#9889; {h.notReady} verified student{h.notReady === 1 ? " has" : "s have"} not shared free days yet. The website reminds them every week. <button type="button" className="linkBtn inline" disabled={busy} onClick={remind}>Remind now</button></p>}
        {msg && <p className="joinMsg ok" role="status">{msg}</p>}
      </section>
      <section className="panel">
        <h3 className="secTitle">Files</h3>
        <p className="muted">Everything you used to keep in spreadsheets, ready as Excel.</p>
        <div className="xlList"><ExcelButton path="/api/office/export/students.xlsx" name={`maatram-students-${String(isAnchor ? me.college : me.zone || "zone").replace(/\W+/g, "-").toLowerCase()}.xlsx`} label={isAnchor ? "My college's students" : "Students of my zone"}/>
          <ExcelButton path="/api/office/export/volunteering.xlsx" name={`maatram-volunteering-${String(isAnchor ? me.college : me.zone || "zone").replace(/\W+/g, "-").toLowerCase()}.xlsx`} label={isAnchor ? "All volunteering of my college" : "All volunteering of my zone"}/></div>
        <h3 className="secTitle sm">{isAnchor ? "Your zone in-charge" : "Anchors in your zone"}</h3>
        {(h.contacts || []).length === 0 ? <p className="muted">No one assigned yet. Ask the Maatram office.</p> :
          <ul className="contactList">{h.contacts.map(c => <li key={c.email}>
            <span className="cAvatar">{(c.name || c.college || c.zone || "?").split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
            <div><strong>{c.name || (c.role === "ANCHOR" ? c.college : c.zone)}</strong><a href={`mailto:${c.email}`}>{c.email}</a></div></li>)}</ul>}
      </section>
    </div>
  </>;
}

/* ---------- verification queue (anchor: profiles; zone in-charge: contributions) ---------- */
function ReviewQueue({ me }) {
  const isZone = me.role === "ZONE_INCHARGE"; const showProfiles = !isZone;
  const [profiles, setProfiles] = useState(null); const [contributions, setContributions] = useState(null); const [notice, setNotice] = useState("");
  const [q, setQ] = useState(""); const [college, setCollege] = useState(""); const [busyId, setBusyId] = useState(null);
  const [reviewId, setReviewId] = useState(null); const [viewId, setViewId] = useState(null);
  async function load() {
    if (showProfiles) { try { setProfiles(await api("/api/moderator/profiles/pending")); } catch { setProfiles([]); } }
    try { setContributions(await api("/api/office/contributions/pending")); } catch { setContributions([]); }
  }
  useEffect(() => { load(); }, []);
  const [rejectId, setRejectId] = useState(null); const [showAll, setShowAll] = useState(false); const [showWork, setShowWork] = useState(false);
  async function decide(kind, item, action, given) {
    let reason = given || "";
    if (action === "reject" && !reason) { setRejectId(kind + item.id); return; }
    setRejectId(null); setBusyId(kind + item.id);
    try {
      await api(kind === "profile" ? `/api/moderator/profiles/${item.id}/${action}` : `/api/office/contributions/${item.id}/${action}`, { method: "POST", body: JSON.stringify({ reason }) });
      setNotice(action === "verify" ? `${kind === "profile" ? item.name : item.studentName || "Contribution"}: ${kind === "profile" ? "verified" : "accepted"}.` : "Rejected. The student can see the reason.");
      kind === "profile" ? setProfiles(profiles.filter(p => p.id !== item.id)) : setContributions(contributions.filter(c => c.id !== item.id));
      showTick(action === "verify" ? "Accepted" : "Returned to the student");
    } catch (err) { setNotice(err.message); } finally { setBusyId(null); }
  }
  const match = (...vals) => !q.trim() || vals.join(" ").toLowerCase().includes(q.trim().toLowerCase());
  const pList = (profiles || []).filter(p => match(p.name, p.branch, p.degree));
  const cColleges = [...new Set((contributions || []).map(c => c.college).filter(Boolean))].sort();
  const cList = (contributions || []).filter(c => (!college || c.college === college) && match(c.studentName, c.title, c.college));
  return <>
    <PageHead art="shield" kicker="Verification" title={isZone ? "Contributions to review" : "Students to verify"}
      sub={isZone ? `${me.zone} · accept real volunteering, reject with a reason` : `${me.college} · only students of your college appear here`}>
      <div className="phCount"><b>{isZone ? (contributions || []).length : (profiles || []).length}</b><span>waiting</span></div>
    </PageHead>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <div className="toolbar">
      <input className="search" placeholder={isZone ? "Search student, college or title" : "Search name, branch or degree"} value={q} onChange={e => setQ(e.target.value)}/>
      {isZone && cColleges.length > 1 && <select className="sel" value={college} onChange={e => setCollege(e.target.value)} aria-label="Filter by college">
        <option value="">All colleges ({cColleges.length})</option>{cColleges.map(c => <option key={c} value={c}>{c}</option>)}</select>}
    </div>

    {showProfiles && <section className="panel">
      <h3 className="secTitle">Student profiles <span className="countPill">{pList.length}</span></h3>
      {profiles === null ? <Skeleton/> : pList.length === 0 ? <div className="allDone"><span>&#10003;</span><b>All caught up</b><p>No student is waiting for verification.</p></div> :
        <>{!q.trim() && !showAll && <div className="focusIntro"><b>One student at a time.</b> Open the profile, tick the checklist, decide. The next student opens by itself.</div>}
        <div className="cardList">{(q.trim() || showAll ? pList : pList.slice(0, 1)).map(p => <article className={`qCard qClick ${!q.trim() && !showAll ? "focusCard" : ""}`} key={p.id} role="button" tabIndex={0} onClick={() => setReviewId(p.id)} onKeyDown={e => { if (e.key === "Enter") setReviewId(p.id); }}>
          <span className="cAvatar lg">{p.name.split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
          <div className="qMain"><strong>{p.name}</strong>
            <span>{[p.degree, p.branch].filter(v => v && v !== "Not provided").join(" · ") || (p.user?.email?.endsWith("@students.maatram.invalid") ? "From the Maatram student list · not signed in yet" : "Details not given")}{p.batchStart ? ` · Batch ${p.batchStart}-${p.batchEnd}` : ""}</span>
            {(() => { const cs = (contributions || []).filter(c => c.profileId === p.id); const photos = cs.filter(c => c.proofUrl).length;
              return <span className="qSub">{cs.length ? `${cs.length} previous contribution${cs.length === 1 ? "" : "s"}${photos ? ` · ${photos} with photos` : ""}` : "No previous contributions entered"}</span>; })()}
            {p.phone && <a className="tel" href={`tel:${p.phone}`} onClick={e => e.stopPropagation()}>&#9742; {p.phone}</a>}</div>
          <div className="qActions"><button type="button" className="btn primary sm" onClick={e => { e.stopPropagation(); setReviewId(p.id); }}>Review profile &rarr;</button></div>
        </article>)}</div>
        {pList.length > 1 && !q.trim() && <button type="button" className="linkBtn moreBtn" onClick={() => setShowAll(!showAll)}>{showAll ? "Show one at a time" : `${pList.length - 1} more waiting · show the list`}</button>}</>}
    </section>}

    {!isZone && !showWork ? <button type="button" className="linkBtn moreBtn" onClick={() => setShowWork(true)}>Previous contributions are checked inside each profile. Show them as a separate list ({cList.length})</button> :

    <section className="panel">
      <h3 className="secTitle">{isZone ? "Volunteering to check" : "Previous contributions to check"} <span className="countPill">{cList.length}</span>
        <small className="muted"> · {isZone ? "outside-Maatram claims from your zone" : "the one-time entries your students made before verification"}</small></h3>
      {contributions === null ? <Skeleton/> : cList.length === 0 ? <div className="allDone"><span>&#10003;</span><b>All caught up</b><p>No contribution is waiting.</p></div> :
        <div className="cardList">{cList.map(c => <article className="qCard" key={c.id}>
          <span className={`cIcon c-${(c.category || "OTHER").toLowerCase()}`}><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[c.category] || CAT_ICONS.OTHER}/></svg></span>
          <div className="qMain"><strong>{c.title}</strong>
            <span><b>{c.studentName || "Student"}</b> · {c.college}{c.batch ? ` · ${c.batch}` : ""}{c.profileId && <> · <button type="button" className="linkBtn inline" onClick={() => setViewId(c.profileId)}>View student</button></>}</span>
            <span className="muted">{contribMeta(c)}</span>
            {safeUrl(c.proofUrl) ? <a className="proof" href={c.proofUrl} target="_blank" rel="noopener noreferrer">{c.category === "PHYSICAL_VERIFICATION" ? "View photos" : "View proof"}</a> : <span className="noProof">{c.category === "TELE_VERIFICATION" ? "No proof needed" : "No proof attached"}</span>}</div>
          <div className="qActions"><button className="btn primary sm" disabled={busyId === "contribution" + c.id} onClick={() => decide("contribution", c, "verify")}>Accept</button>
            <button className="btn sm danger" disabled={busyId === "contribution" + c.id} onClick={() => decide("contribution", c, "reject")}>Reject</button></div>
          {rejectId === "contribution" + c.id && <div className="qReason"><ReasonPicker presets={REASONS_WORK} onCancel={() => setRejectId(null)} onSend={r => decide("contribution", c, "reject", r)}/></div>}
        </article>)}</div>}
    </section>}
    {reviewId && <StudentProfileSheet key={reviewId} id={reviewId} me={me} review onClose={() => setReviewId(null)} onChanged={load}
      onDecided={(action, name) => {
        const rest = pList.filter(x => x.id !== reviewId); const next = rest[0];
        setNotice(`${name} ${action === "verify" ? "is verified" : "was rejected"}.${next ? ` Opening the next student: ${next.name} (${rest.length} left).` : " That was the last one. All caught up!"}`);
        setProfiles(ps => (ps || []).filter(x => x.id !== reviewId)); load(); setReviewId(next ? next.id : null);
      }}/>}
    {viewId && <StudentProfileSheet id={viewId} me={me} onClose={() => setViewId(null)} onChanged={load}/>}
  </>;
}

/* ---------- students ---------- */
function StudentDirectory({ me }) {
  const [rows, setRows] = useState(null); const [q, setQ] = useState(""); const [st, setSt] = useState("ALL");
  const [openId, setOpenId] = useState(null); const [notice, setNotice] = useState(""); const [limit, setLimit] = useState(60);
  async function load() { try { setRows(await api("/api/office/students")); } catch (e) { setNotice(e.message); setRows([]); } }
  useEffect(() => { load(); }, []);
  useEffect(() => { setLimit(60); }, [q, st]);
  const tone = { VERIFIED: "green", PENDING: "amber", REJECTED: "red" };
  const scope = me.role === "ANCHOR" ? me.college : me.role === "ZONE_INCHARGE" ? me.zone : "All colleges";
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const all = rows || [];
  const list = all.filter(r => (st === "ALL" || r.status === st) &&
    words.every(w => `${r.name} ${shownEmail(r.email)} ${r.college} ${r.branch} ${r.degree} ${r.batch || ""} ${r.phone || ""}`.toLowerCase().includes(w)))
    .sort((a, b) => a.name.localeCompare(b.name));
  const count = k => all.filter(r => k === "ALL" || r.status === k).length;
  return <>
    <PageHead art="people" kicker="Students" title="Your students" sub={`${scope} · ${all.length} student${all.length === 1 ? "" : "s"} · tap a student to see their profile and contributions`}/>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <section className="panel">
      <div className="bigSearch"><span aria-hidden="true">&#8981;</span><input placeholder="Search by name, college, branch, degree or batch..." value={q} onChange={e => setQ(e.target.value)}/>{q && <button type="button" className="toastClose" aria-label="Clear" onClick={() => setQ("")}>&#10005;</button>}</div>
      <div className="segTabs dirTabs" role="tablist">{[["ALL", "All"], ["VERIFIED", "Verified"], ["PENDING", "Waiting"], ["REJECTED", "Rejected"]].map(([k, label]) =>
        <button type="button" role="tab" aria-selected={st === k} key={k} className={st === k ? "on" : ""} onClick={() => setSt(k)}>{label}<b>{count(k)}</b></button>)}</div>
      {rows === null ? <Skeleton rows={6}/> : list.length === 0 ? <p className="muted center">{q ? `No students match "${q}".` : "No students here yet."}</p> :
        <>
          <p className="muted resultCount">{list.length} student{list.length === 1 ? "" : "s"}{q || st !== "ALL" ? " found" : ""}</p>
          <ul className="rows dirList">{list.slice(0, limit).map(r => <li key={r.id}>
            <button type="button" className="dirRow" onClick={() => setOpenId(r.id)}>
              <span className="cAvatar">{r.name.split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
              <span className="rowMain grow"><strong>{r.name}</strong>
                <span className="muted">{[r.college, r.degree, r.branch].filter(v => v && v !== "Not provided").join(" · ")}{r.batch ? ` · Batch ${r.batch}` : ""}</span></span>
              <span className="rowStats"><Badge tone={tone[r.status] || "neutral"}>{r.status === "PENDING" ? "WAITING" : r.status}</Badge><span className="muted">{r.verifiedContributions} accepted</span><span className="dirGo" aria-hidden="true">&rsaquo;</span></span>
            </button>
          </li>)}</ul>
          {list.length > limit && <button type="button" className="addPlace" onClick={() => setLimit(limit + 120)}>Show more ({list.length - limit} more)</button>}
        </>}
    </section>
    {openId && <StudentProfileSheet id={openId} me={me} onClose={() => setOpenId(null)} onChanged={load}/>}
  </>;
}

const STATUS_PILL = { VERIFIED: ["accepted", "Accepted"], PENDING: ["pending", "In review"], REJECTED: ["rejected", "Rejected"] };
const REASONS_PROFILE = ["Not a student of our college", "Name does not match college records", "Wrong degree, branch or batch", "Phone number is wrong", "Duplicate account"];
const REASONS_WORK = ["Photos or link do not open", "Count looks too high", "Wrong year", "Not done with Maatram", "Duplicate entry"];
/* Reject right here, without a pop-up: tap a reason (or type one) and send. */
function ReasonPicker({ presets, onSend, onCancel, busy }) {
  const [r, setR] = useState("");
  return <div className="reasonBox">
    <b>Why? The student sees this and can fix it.</b>
    <div className="reasonChips">{presets.map((p, i) => <button type="button" key={p} style={{ animationDelay: `${i * 40}ms` }} className={`reasonChip ${r === p ? "on" : ""}`} onClick={() => setR(p)}>{p}</button>)}</div>
    <input value={presets.includes(r) ? "" : r} onChange={e => setR(e.target.value)} placeholder="Or type your own reason"/>
    <div className="reasonBtns"><button type="button" className="btn sm" onClick={onCancel}>Cancel</button>
      <button type="button" className="btn sm danger" disabled={busy || !r.trim()} onClick={() => onSend(r.trim())}>Send back</button></div>
  </div>;
}

/* The phone's Back button closes an open sheet instead of leaving the page. */
let sheetDepth = 0;
function useBackToClose(onClose) {
  const ref = useRef(onClose); ref.current = onClose;
  useEffect(() => {
    sheetDepth++;
    if (!(window.history.state && window.history.state.maatramSheet)) window.history.pushState({ ...(window.history.state || {}), maatramSheet: true }, "");
    const onPop = () => { if (!(window.history.state && window.history.state.maatramSheet)) ref.current(); };
    window.addEventListener("popstate", onPop);
    return () => { window.removeEventListener("popstate", onPop); sheetDepth--;
      setTimeout(() => { if (sheetDepth === 0 && window.history.state && window.history.state.maatramSheet) window.history.back(); }, 60); };
  }, []);
}

function StudentProfileSheet({ id, me, onClose, onChanged, review = false, onDecided }) {
  useBackToClose(onClose);
  const [d, setD] = useState(null); const [err, setErr] = useState(""); const [edit, setEdit] = useState(false);
  const [form, setForm] = useState({}); const [msg, setMsg] = useState("");
  const canEdit = me.role === "MODERATOR" || me.role === "ZONE_INCHARGE";
  const load = () => api(`/api/office/students/${id}`).then(x => { setD(x); setForm({ name: x.name, college: x.college, branch: x.branch, degree: x.degree, reason: "", note: x.welfareNote || "", email: x.email || "", phone: x.phone || "", bs: (x.batch || "").split("-")[0] || "", be: (x.batch || "").split("-")[1] || "" }); }).catch(e => setErr(e.message));
  useEffect(() => {
    load(); const prev = document.body.style.overflow; document.body.style.overflow = "hidden";
    const onKey = e => { if (e.key === "Escape") onClose(); }; window.addEventListener("keydown", onKey);
    return () => { document.body.style.overflow = prev; window.removeEventListener("keydown", onKey); };
  }, [id]);
  async function saveDetails() {
    const office = me.role === "MODERATOR";
    const extra = office ? { email: form.email, phone: form.phone, batchStart: form.bs ? Number(form.bs) : null, batchEnd: form.be ? Number(form.be) : null } : {};
    try { await api(`/api/office/students/${id}`, { method: "PUT", body: JSON.stringify({ name: form.name, college: form.college, branch: form.branch, degree: form.degree, reason: form.reason, ...extra }) }); setMsg("Details saved."); showTick("Saved"); load(); onChanged(); }
    catch (e) { setMsg(e.message); }
  }
  async function saveNote() {
    try { await api(`/api/office/students/${id}/welfare`, { method: "PUT", body: JSON.stringify({ note: form.note }) }); setMsg("Welfare note saved."); load(); }
    catch (e) { setMsg(e.message); }
  }
  const [checks, setChecks] = useState({}); const [deciding, setDeciding] = useState(false);
  const reviewing = review && d && d.status === "PENDING";
  const checklist = !d ? [] : [
    ["details", "Name, college and batch are correct"],
    ["college", `${d.name.split(" ")[0]} really studies at ${d.college}`],
    ...(d.contributions.some(c => c.status === "PENDING" && c.kind === "PREVIOUS") ? [["work", "Their previous contributions look genuine (the ones you did not reject will be accepted)"]] : []),
  ];
  const allChecked = checklist.every(([k]) => checks[k]);
  const canDecideC = c => c.status === "PENDING" && (me.role === "MODERATOR" || (me.role === "ANCHOR" ? c.kind === "PREVIOUS" : me.role === "ZONE_INCHARGE" && c.kind !== "PREVIOUS"));
  const [rejectC, setRejectC] = useState(null); const [rejectP, setRejectP] = useState(false);
  async function decideC(c, action, given) {
    let reason = given || "";
    if (action === "reject" && !reason) { setRejectC(c.id); return; }
    setRejectC(null);
    try { await api(`/api/office/contributions/${c.id}/${action}`, { method: "POST", body: JSON.stringify({ reason }) }); load(); onChanged && onChanged(); }
    catch (e) { setMsg(e.message); }
  }
  async function decide(action, given) {
    let reason = given || "";
    if (action === "reject" && !reason) { setRejectP(true); return; }
    setDeciding(true);
    try { await api(`/api/moderator/profiles/${id}/${action}${action === "verify" ? "?acceptContributions=true" : ""}`, { method: "POST", body: JSON.stringify({ reason }) }); showTick(action === "verify" ? `${d.name.split(" ")[0]} verified` : "Returned with your reason"); onDecided ? onDecided(action, d.name) : onClose(); }
    catch (e) { setMsg(e.message); } finally { setDeciding(false); }
  }
  const years = d ? [...new Set(d.contributions.map(c => c.year || (c.date ? Number(String(c.date).slice(0, 4)) : 0)))].sort((a, b) => b - a) : [];
  const accepted = d ? d.contributions.filter(c => c.status === "VERIFIED").length : 0;
  return createPortal(<div className="sheetBack" onMouseDown={e => { if (e.target === e.currentTarget) onClose(); }}>
    <div className="sheet" role="dialog" aria-modal="true" aria-label="Student profile">
      {!d ? <div className="sheetBody">{err ? <p className="formError">{err}</p> : <Skeleton rows={6}/>}<button type="button" className="btn" onClick={onClose}>Close</button></div> : <>
        <header className="sheetHead">
          <button type="button" className="sheetX" onClick={onClose} aria-label="Close">&#10005;</button>
          <div className="sheetDate profAvatar"><b>{d.name.split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</b></div>
          <div className="sheetTitle">
            <span className={`evPill ${d.status === "VERIFIED" ? "accepted" : d.status === "PENDING" ? "open" : "declined"}`}>{d.status === "VERIFIED" ? "Verified volunteer" : d.status === "PENDING" ? "Waiting for verification" : "Rejected"}</span>
            <h2>{d.name}</h2>
            <p>{d.college}{d.zone ? ` · ${d.zone}` : ""}{d.batch ? ` · Batch ${d.batch}` : ""}</p>
          </div>
        </header>
        <div className="sheetBody">
          <div className="xlList profXl"><ExcelButton className="btn sm" path={`/api/office/students/${id}/volunteering.xlsx`} name={`maatram-${String(d.name).replace(/\W+/g, "-").toLowerCase()}-volunteering.xlsx`} label="Download volunteering details"/></div>
          {reviewing && <p className="reviewHint">&#128269; Check {d.name.split(" ")[0]}'s details, contributions and photos below. The checklist and your decision are at the bottom.</p>}
          <div className="factGrid">
            <div className="fact"><span>Course</span><b>{[d.degree, d.branch].filter(v => v && v !== "Not provided").join(" · ") || "Not given"}</b></div>
            <div className="fact"><span>Contact</span><b>{d.phone || "No phone"}</b><small>{shownEmail(d.email) || "No email"}</small></div>
            <div className="fact"><span>Travel range</span><b>{d.travelKm ? `Up to ${d.travelKm} km` : "Not set"}</b>{d.homeArea && <small>From {d.homeArea}</small>}</div>
            <div className="fact"><span>Free days (next 30)</span><b>{d.freeDays.length}</b><small>{d.freeDays.slice(0, 4).map(x => niceDay(x)).join(", ")}{d.freeDays.length > 4 ? "..." : ""}</small></div>
            {d.verifiedAt && <div className="fact"><span>Verified</span><b>{new Date(d.verifiedAt).toLocaleDateString([], { day: "numeric", month: "short", year: "numeric" })}</b></div>}
          </div>

          <h3 className="sheetH">Contributions <span className="countPill">{d.contributions.length}</span> <small className="muted">{accepted} accepted</small></h3>
          {d.contributions.length === 0 ? <p className="muted">No contributions yet.</p> : <>
            <YearSummary list={d.contributions}/>
            {years.map(y => <div className="profYear" key={y}>
              <div className="profYearHead">{y || "No year"}</div>
              <ul className="profList">{d.contributions.filter(c => (c.year || (c.date ? Number(String(c.date).slice(0, 4)) : 0)) === y).map(c => { const [cls, text] = STATUS_PILL[c.status] || ["", c.status];
                return <li key={c.id}>
                  <span className={`cIcon c-${(c.category || "OTHER").toLowerCase()}`}><svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[c.category] || CAT_ICONS.OTHER}/></svg></span>
                  <div className="grow"><b>{c.title}</b><span className="muted">{contribMeta({ ...c, year: null, date: null })}</span>
                    {c.rejectReason && <span className="formError">Reason: {c.rejectReason}</span>}</div>
                  <div className="profRight"><span className={`ctStatus ${cls}`}>{text}</span>
                    {safeUrl(c.proofUrl) && <a className="proof" href={c.proofUrl} target="_blank" rel="noopener noreferrer">{c.category === "OTHER" ? "Link" : "Photos"}</a>}
                    {canDecideC(c) && rejectC !== c.id && <span className="miniDecide"><button type="button" className="miniBtn ok" onClick={() => decideC(c, "verify")}>Accept</button><button type="button" className="miniBtn" onClick={() => decideC(c, "reject")}>Reject</button></span>}</div>
                  {rejectC === c.id && <ReasonPicker presets={REASONS_WORK} onCancel={() => setRejectC(null)} onSend={r => decideC(c, "reject", r)}/>}
                </li>; })}</ul>
            </div>)}
          </>}

          <h3 className="sheetH">Events <span className="countPill">{d.events.length}</span></h3>
          {d.events.length === 0 ? <p className="muted">Has not applied to any event yet.</p> :
            <ul className="profList">{d.events.map((e, i) => <li key={i}><div className="grow"><b>{e.title}</b><span className="muted">{longDay(e.startAt)}{e.eagerness ? ` · ${eagerName(e.eagerness)} eagerness` : ""}</span></div>
              <span className={`evPill ${String(e.status).toLowerCase()}`}>{(e.status || "").replace("_", " ").toLowerCase()}</span></li>)}</ul>}

          {(canEdit || d.welfareNote) && <h3 className="sheetH">Welfare note <small className="muted">(only officials see this)</small></h3>}
          {canEdit ? <><textarea className="profNote" rows="3" value={form.note} onChange={e => setForm({ ...form, note: e.target.value })} placeholder="Support needed, concerns, follow-ups..."/>
            <div className="joinActions"><button type="button" className="btn" onClick={saveNote}>Save welfare note</button>
              <button type="button" className="btn ghost" onClick={() => setEdit(!edit)}>{edit ? "Close editing" : "Correct details"}</button></div></>
            : d.welfareNote && <p className="note">{d.welfareNote}</p>}
          {canEdit && edit && <div className="manage">
            <div className="formGrid">
              <label>Name<input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })}/></label>
              <label>College<input value={form.college} onChange={e => setForm({ ...form, college: e.target.value })}/></label>
              <label>Branch<input value={form.branch} onChange={e => setForm({ ...form, branch: e.target.value })}/></label>
              <label>Degree<input value={form.degree} onChange={e => setForm({ ...form, degree: e.target.value })}/></label>
              {me.role === "MODERATOR" && <>
                <label>Login email<input value={form.email} onChange={e => setForm({ ...form, email: e.target.value })}/></label>
                <label>Phone<input value={form.phone} onChange={e => setForm({ ...form, phone: e.target.value })}/></label>
                <label>Batch from<input type="number" value={form.bs} onChange={e => setForm({ ...form, bs: e.target.value })}/></label>
                <label>Batch to<input type="number" value={form.be} onChange={e => setForm({ ...form, be: e.target.value })}/></label></>}
              <label>Reason for the change<input value={form.reason} onChange={e => setForm({ ...form, reason: e.target.value })} placeholder={me.role === "MODERATOR" ? "Optional" : "Required"}/></label>
            </div>
            <div className="reasonBtns" style={{ justifyContent: "flex-start" }}>
              <button type="button" className="btn primary sm" onClick={saveDetails}>Save details</button>
              {me.role === "MODERATOR" && <button type="button" className="btn sm danger" onClick={async () => {
                const t = await askText(`Delete ${d.name}'s account? Their name, phone and sign-in are removed for good. Type DELETE to confirm.`, { title: "Delete account", placeholder: "DELETE", confirmText: "Delete", danger: true });
                if (t !== "DELETE") { if (t) setMsg("Type DELETE in capitals to delete."); return; }
                try { await api(`/api/office/students/${id}/delete`, { method: "POST", body: JSON.stringify({ confirm: "DELETE" }) }); showTick("Account deleted"); onChanged && onChanged(); onClose(); } catch (e) { setMsg(e.message); }
              }}>Delete account</button>}
            </div>
          </div>}
          {msg && <p className="joinMsg ok" role="status">{msg}</p>}
          {reviewing && <div className="reviewBox">
            <h3 className="sheetH">Before you decide</h3>
            <ul className="checkList">{checklist.map(([k, text]) => <li key={k}>
              <label className={checks[k] ? "on" : ""}><input type="checkbox" checked={!!checks[k]} onChange={e => setChecks({ ...checks, [k]: e.target.checked })}/>
                <span className="ckBox" aria-hidden="true">{checks[k] && <TickMark/>}</span>{text}</label></li>)}</ul>
            {rejectP && <ReasonPicker presets={REASONS_PROFILE} busy={deciding} onCancel={() => setRejectP(false)} onSend={r => decide("reject", r)}/>}
            <div className="reviewActions">
              <button type="button" className="declineBtn" disabled={deciding || rejectP} onClick={() => decide("reject")}>Reject with a reason</button>
              <button type="button" className="joinBtn" disabled={deciding || !allChecked} onClick={() => decide("verify")}>{deciding ? "Saving..." : allChecked ? `\u2713 Verify ${d.name.split(" ")[0]}` : `Tick all ${checklist.length} to verify`}</button>
            </div>
          </div>}
        </div>
      </>}
    </div>
  </div>, document.body);
}

/* ---------- reports ---------- */
async function downloadCsv(name) {
  const token = localStorage.getItem("maatram_token");
  const res = await fetch(`${API}/api/office/reports/${name}`, { headers: { Authorization: `Bearer ${token}` } });
  if (!res.ok) throw new Error("Could not download the report.");
  const url = URL.createObjectURL(await res.blob());
  const a = document.createElement("a"); a.href = url; a.download = name.startsWith("events/") ? `maatram-event-${name.split("/")[1]}` : `maatram-${name}`; document.body.appendChild(a); a.click(); a.remove(); URL.revokeObjectURL(url);
}

const GROUPS = [["SELECTED", "Selected"], ["WAITLISTED", "Buffer (waitlist)"], ["APPLIED", "Applied"], ["NOT_SELECTED", "Not selected"], ["DECLINED", "Declined"], ["REMOVED", "Removed"]];
function EventReport({ id, onClose, say }) {
  const [d, setD] = useState(null); const [g, setG] = useState("SELECTED");
  useEffect(() => { setD(null); api(`/api/office/reports/events/${id}`).then(x => { setD(x); const first = GROUPS.find(([k]) => x.rows.some(r => r.group === k)); setG(first ? first[0] : "SELECTED"); }).catch(e => say(e.message)); }, [id]);
  if (!d) return <div className="evReport"><Skeleton rows={5}/></div>;
  const rows = d.rows.filter(r => r.group === g);
  return <div className="evReport">
    <div className="panelTop"><div><strong className="erTitle">{d.title}</strong><span className="muted"> · {STATUS_TEXT[d.status] || d.status} · {d.capacity} seats + {d.buffer} buffer</span></div>
      <div className="erBtns"><button className="btn sm" onClick={() => downloadCsv(`events/${id}.csv`).catch(e => say(e.message))}>Download list</button><button className="panelClose" onClick={onClose}>Close &#10005;</button></div></div>
    <div className="segTabs" role="tablist">{GROUPS.map(([k, label]) => { const n = d.rows.filter(r => r.group === k).length; return n === 0 && k !== "SELECTED" && k !== "WAITLISTED" ? null :
      <button type="button" role="tab" aria-selected={g === k} key={k} className={g === k ? "on" : ""} onClick={() => setG(k)}>{label}<b>{n}</b></button>; })}</div>
    {rows.length === 0 ? <p className="muted center">{g === "WAITLISTED" ? "No one is on the buffer list." : "No students in this list."}</p> :
      <div className="tableWrap"><table className="table"><thead><tr><th>{g === "WAITLISTED" ? "Queue" : "Rank"}</th><th>Student</th><th>College</th><th>Zone</th><th>Eagerness</th><th>Attendance</th></tr></thead>
        <tbody>{rows.map((r, i) => <tr key={i}><td>{g === "WAITLISTED" ? `#${i + 1}` : r.rank ?? "-"}</td>
          <td><b>{r.name}</b>{r.spoc && <span className="spocMini">SPOC</span>}{r.source === "MANUAL" && <small className="muted"> · added manually</small>}</td>
          <td>{r.college}</td><td>{r.zone}</td><td>{r.eagerness ? <span className={`eagerTag e-${r.eagerness.toLowerCase()}`}>{(EAGER.find(x => x[0] === r.eagerness) || ["", r.eagerness])[1]}</span> : "-"}</td>
          <td>{r.attendance ? <span className={`evPill att-${r.attendance.toLowerCase()}`}>{r.attendance.charAt(0) + r.attendance.slice(1).toLowerCase()}</span> : "-"}</td></tr>)}</tbody></table></div>}
  </div>;
}

function Reports() {
  const [sum, setSum] = useState(null); const [events, setEvents] = useState(null); const [colleges, setColleges] = useState(null);
  const [msg, setMsg] = useState(""); const [openEv, setOpenEv] = useState(null); const [cq, setCq] = useState("");
  useEffect(() => {
    api("/api/office/reports/students-summary").then(setSum).catch(e => setMsg(e.message));
    api("/api/office/reports/events").then(setEvents).catch(() => setEvents([]));
    api("/api/office/reports/colleges").then(setColleges).catch(() => setColleges([]));
  }, []);
  const dl = name => downloadCsv(name).catch(e => setMsg(e.message));
  const Bar = ({ v, t }) => <span className="miniBar" title={`${pct(v, t)}%`}><i style={{ width: `${pct(v, t)}%` }}/></span>;
  const breakdown = (title, obj) => <section className="panel">
    <h3 className="secTitle">{title}</h3>
    {!obj ? <Skeleton/> : <div className="tableWrap"><table className="table"><thead><tr><th>{title.includes("batch") ? "Batch" : "Zone"}</th><th>Students</th><th>Verified</th><th>Waiting</th><th style={{ width: "28%" }}>Verified share</th></tr></thead>
      <tbody>{Object.entries(obj).map(([k, v]) => <tr key={k}><td><b>{k}</b></td><td>{v.students}</td><td>{v.verified}</td><td>{v.pending}</td><td><Bar v={v.verified} t={v.students}/> <small className="muted">{pct(v.verified, v.students)}%</small></td></tr>)}</tbody></table></div>}
  </section>;
  return <>
    <PageHead kicker="Reports" title="How Maatram is doing" sub="Students, events and colleges at a glance. Every list can be downloaded for Excel.">
      <div className="phBtns"><ExcelButton className="btn sm" path="/api/office/export/students.xlsx" name="maatram-students.xlsx" label="Students (Excel)"/><ExcelButton className="btn sm" path="/api/office/reports/events.xlsx" name="maatram-events.xlsx" label="Events (Excel)"/><button className="btn sm" onClick={() => dl("students.csv")}>Students CSV</button><button className="btn sm" onClick={() => dl("events.csv")}>Events CSV</button><button className="btn sm" onClick={() => dl("colleges.csv")}>Colleges CSV</button></div>
    </PageHead>
    <Notice text={msg} onClose={() => setMsg("")}/>
    <div className="kpiRow">
      <Kpi tone="gold" label="Students" value={sum?.total} hint="All batches"/>
      <Kpi label="Verified" value={sum?.verified} hint={sum ? `${pct(sum.verified, sum.total)}% of students` : ""}/>
      <Kpi label="Waiting for anchors" value={sum?.pending}/>
      <Kpi label="Events" value={events?.length} hint={events ? `${events.filter(e => e.status === "COMPLETED").length} completed` : ""}/>
    </div>
    <div className="homeGrid">{breakdown("Students by batch", sum?.byBatch)}{breakdown("Students by zone", sum?.byZone)}</div>
    <section className="panel">
      <h3 className="secTitle">Events <small className="muted">· click an event to see who was selected, the buffer list and attendance</small></h3>
      {!events ? <Skeleton/> : events.length === 0 ? <p className="muted">No events yet.</p> :
        <div className="tableWrap"><table className="table clickable"><thead><tr><th>Event</th><th>Status</th><th>Seats</th><th>Accepted</th><th>Selected</th><th>Buffer</th><th>Present</th><th>Attendance</th></tr></thead>
          <tbody>{events.map(r => <React.Fragment key={r.id}>
            <tr className={openEv === r.id ? "sel" : ""} onClick={() => setOpenEv(openEv === r.id ? null : r.id)} tabIndex={0} onKeyDown={e => { if (e.key === "Enter") setOpenEv(openEv === r.id ? null : r.id); }}>
              <td><b>{r.title}</b><br/><span className="muted">{fmt(r.startAt)}</span></td><td><span className={`evPill st-${r.status.toLowerCase()}`}>{STATUS_TEXT[r.status] || r.status}</span></td>
              <td>{r.capacity}+{r.buffer}</td><td>{r.accepted}</td><td>{r.selected}</td><td>{r.waitlisted}</td><td>{r.present}</td>
              <td>{r.attendanceRate == null ? "-" : <><Bar v={r.attendanceRate} t={100}/> <small className="muted">{r.attendanceRate}%</small></>}</td></tr>
            {openEv === r.id && <tr className="detailRow"><td colSpan={8}><EventReport id={r.id} onClose={() => setOpenEv(null)} say={setMsg}/></td></tr>}
          </React.Fragment>)}</tbody></table></div>}
    </section>
    <section className="panel">
      <div className="panelTop"><h3 className="secTitle">Colleges</h3><input className="search sm" placeholder="Filter colleges" value={cq} onChange={e => setCq(e.target.value)}/></div>
      {!colleges ? <Skeleton/> : <div className="tableWrap"><table className="table"><thead><tr><th>College</th><th>Students</th><th>Verified</th><th style={{ width: "28%" }}>Verified share</th></tr></thead>
        <tbody>{colleges.filter(c => !cq.trim() || c.college.toLowerCase().includes(cq.trim().toLowerCase())).map(c => <tr key={c.college}><td>{c.college}</td><td>{c.students}</td><td>{c.verified}</td><td><Bar v={c.verified} t={c.students}/> <small className="muted">{pct(c.verified, c.students)}%</small></td></tr>)}</tbody></table></div>}
    </section>
  </>;
}

/* ---------- travel range: where you live and how far you can go ---------- */
const PLACES = [
  ["Adyar, Chennai", 13.0067, 80.2570], ["Ambattur, Chennai", 13.1143, 80.1548], ["Anna Nagar, Chennai", 13.0850, 80.2101], ["Avadi, Chennai", 13.1067, 80.0970],
  ["Chromepet, Chennai", 12.9516, 80.1462], ["Guindy, Chennai", 13.0067, 80.2206], ["Kelambakkam, Chennai", 12.7867, 80.2195], ["Kolathur, Chennai", 13.1240, 80.2120],
  ["Kundrathur, Chennai", 12.9970, 80.0970], ["Madhavaram, Chennai", 13.1488, 80.2306], ["Medavakkam, Chennai", 12.9200, 80.1920], ["Mylapore, Chennai", 13.0368, 80.2676],
  ["Pallavaram, Chennai", 12.9675, 80.1491], ["Perambur, Chennai", 13.1210, 80.2330], ["Poonamallee, Chennai", 13.0473, 80.0945], ["Porur, Chennai", 13.0382, 80.1565],
  ["Red Hills, Chennai", 13.1950, 80.1840], ["Sholinganallur, Chennai", 12.9010, 80.2279], ["T. Nagar, Chennai", 13.0418, 80.2341], ["Tambaram, Chennai", 12.9249, 80.1000],
  ["Thiruvanmiyur, Chennai", 12.9830, 80.2594], ["Tiruvottiyur, Chennai", 13.1600, 80.3000], ["Vadapalani, Chennai", 13.0500, 80.2121], ["Velachery, Chennai", 12.9815, 80.2180],
  ["Villivakkam, Chennai", 13.1080, 80.2050], ["Washermanpet, Chennai", 13.1149, 80.2870], ["Chengalpattu", 12.6921, 79.9765], ["Guduvanchery", 12.8456, 80.0606],
  ["Gummidipoondi", 13.4070, 80.1090], ["Kanchipuram", 12.8342, 79.7036], ["Padappai", 12.8800, 80.0200], ["Ponneri", 13.3380, 80.1950],
  ["Sriperumbudur", 12.9675, 79.9419], ["Thiruvallur", 13.1231, 79.9120], ["Arakkonam", 13.0840, 79.6710], ["Ranipet", 12.9320, 79.3330],
  ["Vellore", 12.9165, 79.1325], ["Tiruvannamalai", 12.2253, 79.0747], ["Villupuram", 11.9401, 79.4861], ["Puducherry", 11.9416, 79.8083],
  ["Cuddalore", 11.7480, 79.7714], ["Krishnagiri", 12.5266, 78.2141], ["Hosur", 12.7409, 77.8253], ["Dharmapuri", 12.1211, 78.1582],
  ["Salem", 11.6643, 78.1460], ["Namakkal", 11.2189, 78.1677], ["Rasipuram", 11.4600, 78.1800], ["Tiruchengode", 11.3820, 77.8950],
  ["Erode", 11.3410, 77.7172], ["Perundurai", 11.2750, 77.5870], ["Gobichettipalayam", 11.4550, 77.4420], ["Tiruppur", 11.1085, 77.3411],
  ["Coimbatore (Gandhipuram)", 11.0168, 76.9558], ["Saravanampatti, Coimbatore", 11.0790, 76.9990], ["Kovaipudur, Coimbatore", 10.9380, 76.9320], ["Ukkadam, Coimbatore", 10.9900, 76.9600],
  ["Pollachi", 10.6589, 77.0085], ["Mettupalayam", 11.2990, 76.9350], ["Ooty", 11.4102, 76.6950], ["Karur", 10.9601, 78.0766],
  ["Trichy (Tiruchirappalli)", 10.7905, 78.7047], ["Samayapuram, Trichy", 10.9230, 78.7380], ["Musiri", 10.9530, 78.4440], ["Perambalur", 11.2320, 78.8800],
  ["Thanjavur", 10.7870, 79.1378], ["Kumbakonam", 10.9617, 79.3881], ["Nagapattinam", 10.7672, 79.8449], ["Pudukkottai", 10.3833, 78.8001],
  ["Dindigul", 10.3673, 77.9803], ["Madurai", 9.9252, 78.1198], ["Sivakasi", 9.4533, 77.8024], ["Tirunelveli", 8.7139, 77.7567],
  ["Thoothukudi", 8.7642, 78.1348], ["Nagercoil", 8.1833, 77.4119],
];
const RANGES = [5, 10, 15, 20, 30, 50, 100, 0];          // 0 = no limit
const placeBy = name => PLACES.find(p => p[0] === name);
function coordsFromLink(link) {
  if (!link) return null;
  let s = link; try { s = decodeURIComponent(link); } catch {}
  const m = s.match(/(?:@|[?&](?:q|ll|query|destination)=)(-?\d{1,2}\.\d+),\s*(-?\d{1,3}\.\d+)/);
  return m ? [Number(m[1]), Number(m[2])] : null;
}
const kmText = km => km == null ? "" : km < 10 ? `${km.toFixed(1)} km` : `${Math.round(km)} km`;

function TravelRange({ data, onSaved }) {
  const [area, setArea] = useState(data.homeArea && !placeBy(data.homeArea) ? "" : (data.homeArea || ""));
  const [pos, setPos] = useState(data.homeLat != null ? { lat: data.homeLat, lng: data.homeLng, label: data.homeArea } : null);
  const [km, setKm] = useState(data.travelKm ?? 20);
  const [msg, setMsg] = useState(null); const [busy, setBusy] = useState(false); const [locating, setLocating] = useState(false); const [savedAt, setSavedAt] = useState(0);
  const pickArea = name => { setArea(name); const p = placeBy(name); if (p) setPos({ lat: p[1], lng: p[2], label: p[0] }); setMsg(null); };
  const [link, setLink] = useState("");
  function locate(then) {
    if (!navigator.geolocation) { setMsg({ ok: false, text: "This browser cannot share your location. Pick your area or paste a map link instead." }); return; }
    setLocating(true); setMsg(null);
    navigator.geolocation.getCurrentPosition(
      p => { setLocating(false); then(p.coords.latitude, p.coords.longitude); },
      () => { setLocating(false); setMsg({ ok: false, text: "Location was not shared. Pick your area or paste a map link instead." }); },
      { enableHighAccuracy: false, timeout: 10000, maximumAge: 600000 });
  }
  const useMyLocation = () => locate((lat, lng) => { setArea(""); setPos({ lat, lng, label: "My home" }); });
  function fromLink(v) {
    setLink(v); const c = coordsFromLink(v);
    if (c) { setArea(""); setPos({ lat: c[0], lng: c[1], label: "Place from map link" }); setMsg(null); }
    else if (v.trim()) setMsg({ ok: false, text: "No position found in that link. Open the place in Google Maps and copy the link from the address bar." });
  }
  function hereNow() {
    locate(async (lat, lng) => {
      try { const r = await api("/api/student/travel", { method: "PUT", body: JSON.stringify({ lat, lng, km, spot: "now" }) }); onSaved(r);
        setSavedAt(Date.now()); showTick("Location shared for 3 days"); }
      catch (e) { setMsg({ ok: false, text: e.message }); }
    });
  }
  async function save() {
    setBusy(true); setMsg(null);
    try { const r = await api("/api/student/travel", { method: "PUT", body: JSON.stringify(pos ? { area: pos.label, lat: pos.lat, lng: pos.lng, km } : { km }) }); onSaved(r); setSavedAt(Date.now());
      if (r.autoJoinedNow) showTick(`Joined ${r.autoJoinedNow} event${r.autoJoinedNow === 1 ? "" : "s"} for you`); }
    catch (e) { setMsg({ ok: false, text: e.message }); } finally { setBusy(false); }
  }
  const changed = data.travelKm == null || km !== data.travelKm || (pos && (pos.lat !== data.homeLat || pos.lng !== data.homeLng));
  const first = useRef(true);
  useEffect(() => {                                   // saves by itself a moment after any change
    if (first.current) { first.current = false; return; }
    if (!changed) return; const t = setTimeout(save, 450); return () => clearTimeout(t);
  }, [km, pos]);
  return <section className="panel avPanel travelPanel">
    <div className="avTitle"><i>1</i><div><h3>Travel range</h3><span>How far you can go for an event, from your home, your college or wherever you are. Saved by itself as you choose.</span></div>
      <span className={`autoSaved ${busy ? "busy" : savedAt ? "done" : ""}`} key={savedAt}>{busy ? "Saving..." : savedAt ? "\u2713 Saved" : ""}</span></div>
    <div className="trRow">
      <label className="trField">Where is your home?
        <select value={area} onChange={e => pickArea(e.target.value)}>
          <option value="">{pos && !area ? `\u{1F4CD} ${pos.label}` : "Choose your home area (optional)"}</option>
          {PLACES.map(([n]) => <option key={n} value={n}>{n}</option>)}
        </select></label>
      <button type="button" className="softBtn locBtn" disabled={locating} onClick={useMyLocation}>{locating ? "Finding you..." : "\u{1F3E0} I am at home now"}</button>
    </div>
    <label className="trField">Or paste a Google Maps link of your place <small className="muted">(works for anywhere)</small>
      <input className="trLink" type="url" value={link} onChange={e => fromLink(e.target.value)} placeholder="https://www.google.com/maps/place/...@12.98,80.21"/></label>
    <div className="trField">How far can you travel?
      <div className="rangeChips" role="radiogroup" aria-label="Travel range">
        {RANGES.map(r => <button type="button" role="radio" aria-checked={km === r} key={r} className={`${km === r ? "on" : ""} ${r === 0 ? "nolimit" : ""}`} onClick={() => setKm(r)}>{r === 0 ? <><b>&infin;</b><small>No limit</small></> : <><b>{r}</b><small>km</small></>}</button>)}
      </div></div>
    {pos && <p className="trSummary"><span className="trPin" aria-hidden="true"><svg viewBox="0 0 24 24" width="16" height="16"><path d="M12 22C9 17.5 5.5 14.5 5.5 9.8A6.5 6.5 0 1 1 18.5 9.8C18.5 14.5 15 17.5 12 22Z" fill="#16a35e"/><circle cx="12" cy="9.8" r="2.5" fill="#fff"/></svg></span> {km === 0 ? <><b>No limit</b>: any distance from</> : <>Up to <b>{km} km</b> from</>} the nearest of: <b>{pos.label}</b>, <b>your college</b>{data.nowUntil ? <>, <b>where you are now</b> (until {new Date(data.nowUntil).toLocaleDateString([], { day: "numeric", month: "short" })})</> : null}.</p>}
    <div className="awayRow"><div><b>Away from home?</b><span>At a hostel, on a trip or at a relative's place: share where you are now and nearby events count too, for 3 days.</span></div>
      <button type="button" className="softBtn" disabled={locating || data.travelKm == null} title={data.travelKm != null ? "" : "Save your travel range first"} onClick={hereNow}>{"\u{1F4CD} I am here now"}</button></div>
    {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}

  </section>;
}

/* ---------- availability planner: tick your free days in the next 30 days ---------- */
const AV_DOW = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const localDate = (d = new Date()) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
const localInput = d => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
const niceDay = s => new Date(s + "T00:00:00").toLocaleDateString([], { weekday: "short", day: "numeric", month: "short" });
const dayList = (from, n) => Array.from({ length: n }, (_, i) => { const d = new Date(from + "T00:00:00"); d.setDate(d.getDate() + i); return localDate(d); });
const dowIndex = s => (new Date(s + "T00:00:00").getDay() + 6) % 7;          // Monday = 0
const FIT_NOTE = {
  FREE: ["ok", "✓ You ticked this day as free."],
  NOT_FREE: ["warn", "You did not tick this day as free. Accept only if you can really come."],
  UNKNOWN: ["info", "Tip: tick your free days in Availability, so events get planned when you can come."],
};
const TickMark = () => <svg className="tickSvg" viewBox="0 0 24 24" aria-hidden="true"><path d="M5 12.5l4.2 4.2L19 7"/></svg>;

/* A four-point sparkle, centred on x,y. */
const starPath = (x, y, r) => `M${x} ${y - r}L${x + r * .28} ${y - r * .28}L${x + r} ${y}L${x + r * .28} ${y + r * .28}L${x} ${y + r}L${x - r * .28} ${y + r * .28}L${x - r} ${y}L${x - r * .28} ${y - r * .28}Z`;

/* Top of the student planner: a student reads, the books become steps, they climb to the top and graduate. We are proud of them. */
function GrowStory() {
  const book = (x, y, w, cover, spine, k) => <g className={`gsBk ${k}`}>
    <rect x={x} y={y} width={w} height="8" rx="1.6" fill={cover}/>
    <rect x={x + 4.6} y={y + 1.4} width={w - 6} height="5.2" rx="1" fill="url(#gsPages)"/>
    <path d={`M${x + 4.6} ${y + 3.1}H${x + w - 1.4}M${x + 4.6} ${y + 4.9}H${x + w - 1.4}`} className="gsLines"/>
    <rect x={x} y={y} width="3.4" height="8" rx="1.2" fill={spine}/>
    <rect x={x + 3.4} y={y} width={w - 3.4} height="1.2" rx=".6" className="gsBookShine"/>
  </g>;
  const dust = (x, y, k) => <g className={`gsDust ${k}`}><ellipse cx={x - 5} cy={y} rx="2.6" ry="1.2"/><ellipse cx={x + 5} cy={y} rx="2.6" ry="1.2"/><ellipse cx={x} cy={y - 1.5} rx="1.6" ry=".9"/></g>;
  return <div className="growStory" aria-hidden="true">
    <span className="gsHalo"/>
    <svg className="gsArt" viewBox="0 0 124 72" width="124" height="72">
      <defs>
        <linearGradient id="gsShirt" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#ffd45a"/><stop offset="1" stopColor="#e89a00"/></linearGradient>
        <radialGradient id="gsSkin" cx=".4" cy=".35" r=".75"><stop offset="0" stopColor="#f9d6ad"/><stop offset="1" stopColor="#e3a46f"/></radialGradient>
        <linearGradient id="gsPages" x1="0" y1="0" x2="0" y2="1"><stop offset="0" stopColor="#fffdf6"/><stop offset="1" stopColor="#eee2c4"/></linearGradient>
        <radialGradient id="gsBookGlow"><stop offset="0" stopColor="#fff3c4" stopOpacity=".95"/><stop offset="1" stopColor="#fff3c4" stopOpacity="0"/></radialGradient>
        <radialGradient id="gsTopGlow"><stop offset="0" stopColor="#ffd45a" stopOpacity=".7"/><stop offset="1" stopColor="#ffd45a" stopOpacity="0"/></radialGradient>
        <radialGradient id="gsSun"><stop offset="0" stopColor="#ffe9a3"/><stop offset=".55" stopColor="#ffd45a" stopOpacity=".85"/><stop offset="1" stopColor="#ffd45a" stopOpacity="0"/></radialGradient>
      </defs>
      {/* sky: a sun that rises as the student grows, two drifting clouds */}
      <circle cx="98" cy="40" r="16" fill="url(#gsSun)" className="gsSunG"/>
      <g className="gsCloud c1"><circle cx="14" cy="16" r="3.4"/><circle cx="18.5" cy="14.2" r="4.4"/><circle cx="23" cy="16.4" r="3.2"/><rect x="11" y="16" width="15" height="3.4" rx="1.7"/></g>
      <g className="gsCloud c2"><circle cx="50" cy="8" r="2.4"/><circle cx="53.4" cy="6.8" r="3.2"/><circle cx="56.6" cy="8.4" r="2.3"/><rect x="48" y="8" width="11" height="2.6" rx="1.3"/></g>
      <ellipse cx="84" cy="24" rx="28" ry="21" fill="url(#gsTopGlow)" className="gsWin"/>
      <circle cx="84" cy="20" r="10" className="gsRing r1"/><circle cx="84" cy="20" r="10" className="gsRing r2"/>
      <g className="gsRays">{Array.from({ length: 10 }).map((_, k) => <line key={k} x1="84" y1="3.5" x2="84" y2="-1" transform={`rotate(${k * 36} 84 18)`}/>)}</g>
      <ellipse cx="60" cy="70.4" rx="44" ry="1.8" className="gsShadow"/>
      {book(20, 62, 80, "#1d6b38", "#0f4d27", "b1")}
      {book(46, 54, 54, "#e09a00", "#b27a00", "b2")}
      {book(70, 46, 30, "#2a2214", "#120d06", "b3")}
      {dust(58, 54.4, "d1")}{dust(84, 46.4, "d2")}
      {/* 1. reading, sitting on the first book */}
      <g className="gsSit">
        <ellipse cx="37.5" cy="51" rx="11" ry="7.5" fill="url(#gsBookGlow)" className="gsReadGlow"/>
        <path d="M27.4 60.4H36.6Q38.6 60.4 38.6 62.6V69" className="gsPants"/>
        <ellipse cx="39.8" cy="69.6" rx="2.3" ry="1" fill="#1c150a"/>
        <path d="M25.4 61.2L26.4 49.6Q30 46.8 33.6 49.6L34.6 61.2Z" fill="url(#gsShirt)"/>
        <path d="M28.7 47.9L30 49.9L31.3 47.9" className="gsCollar"/>
        <rect x="28.9" y="44.4" width="2.2" height="3.2" rx="1" fill="#d99764"/>
        <g className="gsSitHead">
          <circle cx="30" cy="40.6" r="5" fill="url(#gsSkin)"/>
          <path d="M25 40.4Q24.8 34.8 30 35Q35.4 34.8 35.1 40.5Q33.6 37.4 30.6 37.8Q27.2 37.2 25 40.4Z" fill="#1c150a"/>
          <path d="M27.4 42.1Q28.1 42.8 28.8 42.1M31.2 42.1Q31.9 42.8 32.6 42.1" className="gsFace"/>
        </g>
        <path d="M37.5 53.8L31.8 51.2V55.3L37.5 57.8L43.2 55.3V51.2Z" fill="#1d6b38"/>
        <path d="M37.5 53L32.6 50.7V54.5L37.5 56.8Z" fill="url(#gsPages)" className="gsPage"/>
        <path d="M37.5 53L42.4 50.7V54.5L37.5 56.8Z" fill="url(#gsPages)" className="gsPage"/>
        <path d="M37.5 53L42.4 50.7V54.5L37.5 56.8Z" fill="#fffdf6" className="gsPage gsFlip"/>
        <path d="M27.4 50.2Q29.6 54.2 33.2 53.8" className="gsSleeve"/>
        <path d="M32.8 50.2Q37.2 53.2 41.6 53.5" className="gsSleeve"/>
        <circle cx="33.4" cy="53.9" r="1.1" fill="url(#gsSkin)"/><circle cx="41.8" cy="53.5" r="1.1" fill="url(#gsSkin)"/>
        <path d={starPath(35.5, 47.5, 1.8)} className="gsIdea i1"/><path d={starPath(39.5, 46.5, 1.5)} className="gsIdea i2"/><path d={starPath(37.5, 45, 1.3)} className="gsIdea i3"/>
      </g>
      {/* 2. standing up and climbing the books, 3. graduating at the top */}
      <g className="gsStand">
        <ellipse cx="34" cy="62.4" rx="5.4" ry="1.1" className="gsFeetShadow"/>
        <g className="gsLegL"><rect x="31.1" y="52" width="2.4" height="9.8" rx="1.2" fill="#2a2214"/><ellipse cx="32.1" cy="61.9" rx="2" ry=".95" fill="#1c150a"/></g>
        <g className="gsLegR"><rect x="34.5" y="52" width="2.4" height="9.8" rx="1.2" fill="#2a2214"/><ellipse cx="35.9" cy="61.9" rx="2" ry=".95" fill="#1c150a"/></g>
        <g className="gsTorso">
          <path d="M29.6 53L30.4 43.2Q34 40.8 37.6 43.2L38.4 53Z" fill="url(#gsShirt)"/>
          <path d="M32.7 42.2L34 44.1L35.3 42.2" className="gsCollar"/>
          <g className="gsMedal"><path d="M32.9 44.4L34 47.2L35.1 44.4" className="gsRibbonV"/><circle cx="34" cy="48.2" r="1.7" fill="#ffd45a"/><circle cx="34" cy="48.2" r=".8" fill="#f0a800"/></g>
        </g>
        <rect x="33" y="38.6" width="2" height="2.9" rx="1" fill="#d99764"/>
        <g className="gsArmsDown">
          <path d="M30.4 44.2Q28.6 48.2 29.6 51.6" className="gsSleeve"/><path d="M37.6 44.2Q39.4 48.2 38.4 51.6" className="gsSleeve"/>
          <circle cx="29.6" cy="52" r="1.1" fill="url(#gsSkin)"/><circle cx="38.4" cy="52" r="1.1" fill="url(#gsSkin)"/>
          <rect x="38.6" y="48.4" width="3.2" height="4.8" rx=".5" fill="#1d6b38"/>
        </g>
        <g className="gsArmsUp">
          <path d="M30.4 43.8Q27.4 39.4 26.4 34.2" className="gsSleeve"/><path d="M37.6 43.8Q40.6 39.4 41.6 34.2" className="gsSleeve"/>
          <circle cx="26.3" cy="33.6" r="1.2" fill="url(#gsSkin)"/><circle cx="41.7" cy="33.6" r="1.2" fill="url(#gsSkin)"/>
          <rect x="40.2" y="30.4" width="7.6" height="2.4" rx="1.2" fill="#fffaf0" className="gsPage"/><path d="M44 30.4V32.8" className="gsRibbon"/>
        </g>
        <circle cx="34" cy="34.6" r="5" fill="url(#gsSkin)"/>
        <path d="M29 34.2Q28.8 28.6 34 28.8Q39.4 28.6 39.1 34.3Q37.6 31.2 34.6 31.6Q31.2 31 29 34.2Z" fill="#1c150a"/>
        <g className="gsEyes"><circle cx="32.3" cy="35.1" r=".55" fill="#1c150a"/><circle cx="35.7" cy="35.1" r=".55" fill="#1c150a"/></g>
        <path d="M32.6 37Q34 38.1 35.4 37" className="gsFace"/>
        <circle cx="31.5" cy="36.6" r=".9" className="gsCheek"/><circle cx="36.5" cy="36.6" r=".9" className="gsCheek"/>
        <g className="gsCapG">
          <path d="M30.8 30.4V32.3Q34 33.8 37.2 32.3V30.4L34 31.9Z" fill="#2a2214"/>
          <path d="M27.4 29.3L34 26.4L40.6 29.3L34 32.2Z" fill="#1c150a"/>
          <path d="M28.8 29.2L34 26.9L39.2 29.2" className="gsCapEdge"/>
          <g className="gsTasselG"><path d="M34 29.3Q37.6 29.6 39.6 30.6V33.4" className="gsCord"/><rect x="38.9" y="33.2" width="1.4" height="2.6" rx=".5" fill="#ffd45a"/></g>
          <circle cx="34" cy="29.3" r=".7" fill="#ffd45a"/>
        </g>
      </g>
      {[[66, 10, 2.4], [103, 7, 2], [107, 29, 1.8], [61, 31, 1.6], [84, 2, 2.2]].map(([x, y, r], i) => <path key={i} d={starPath(x, y, r)} className={`gsT t${i + 1}`}/>)}
    </svg>
    {Array.from({ length: 9 }).map((_, i) => <i key={i} className={`gsConf q${i}`}/>)}
    <div className="gsCaption"><span className="cap1">Studying hard</span><span className="cap2">Climbing, book by book</span><span className="cap3">Proud of you! You are becoming a leader</span></div>
  </div>;
}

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

function StudentAvailability() {
  const [saved, setSaved] = useState(null); const [picked, setPicked] = useState(() => new Set());
  const [msg, setMsg] = useState(null); const [saving, setSaving] = useState(false); const [dirty, setDirty] = useState(false);
  const [repeat, setRepeat] = useState(() => new Set());
  useEffect(() => { api("/api/student/availability").then(d => { setSaved(d); setPicked(new Set(d.dates)); setRepeat(new Set(d.repeat || [])); }).catch(e => setMsg({ ok: false, text: e.message })); }, []);
  const [justSaved, setJustSaved] = useState(0); const saveRef = useRef(null);
  useEffect(() => { if (!dirty) return; const t = setTimeout(() => saveRef.current && saveRef.current(), 650); return () => clearTimeout(t); }, [picked, repeat, dirty]);
  if (!saved) return msg ? <Notice text={msg.text} onClose={() => setMsg(null)}/> : <Skeleton/>;
  const days = dayList(saved.from, saved.days);
  const change = next => { setPicked(next); setDirty(true); setMsg(null); };
  const WEEK = ["MONDAY", "TUESDAY", "WEDNESDAY", "THURSDAY", "FRIDAY", "SATURDAY", "SUNDAY"];
  const repeats = d => repeat.has(WEEK[dowIndex(d)]);
  const isFree = d => picked.has(d) || repeats(d);
  const toggle = d => { if (repeats(d)) { setMsg({ ok: false, text: `Every ${WEEK[dowIndex(d)].charAt(0) + WEEK[dowIndex(d)].slice(1).toLowerCase()} is on repeat. Turn it off above to change single days.` }); return; } const n = new Set(picked); n.has(d) ? n.delete(d) : n.add(d); change(n); };
  const toggleRepeat = w => { const n = new Set(repeat); n.has(w) ? n.delete(w) : n.add(w); setRepeat(n); setDirty(true); setMsg(null); };
  const freeCount = days.filter(isFree).length;
  const addWhere = fn => change(new Set([...picked, ...days.filter(fn)]));
  async function save() {
    setSaving(true); setMsg(null);
    try { const r = await api("/api/student/availability", { method: "PUT", body: JSON.stringify({ dates: [...picked].sort(), repeat: [...repeat] }) }); setSaved(s0 => ({ ...s0, ...r })); setDirty(false); setJustSaved(Date.now());
      if (r.autoJoinedNow) showTick(`Joined ${r.autoJoinedNow} event${r.autoJoinedNow === 1 ? "" : "s"} for you`); }
    catch (e) { setMsg({ ok: false, text: e.message }); } finally { setSaving(false); }
  }
  saveRef.current = save;
  const lead = dowIndex(days[0]);
  return <section className="evPage">
    <header className="evHero">
      <div><p className="evKicker">Availability planner</p><h2>When and where can you volunteer?</h2>
        <p>Set how far you can travel and tick the days you are free in the next 30 days. Events get planned for the days and places most students can reach.</p></div>
      <AvScene free={freeCount}/>
    </header>
    <TravelRange data={saved} onSaved={r => setSaved(r)}/>
    <section className="panel avPanel">
      <div className="avTitle"><i>2</i><div><h3>Free days</h3><span>Tick the days you can volunteer. Every tap is saved by itself.</span></div>
        <span className={`autoSaved ${saving || dirty ? "busy" : justSaved ? "done" : ""}`} key={justSaved}>{saving || dirty ? "Saving..." : justSaved ? "\u2713 Saved" : ""}</span></div>
      <div className="repeatBox"><b>&#8635; Repeat every week</b><span>Set it once and you never have to come back. Pick the days you are usually free.</span>
        <div className="repeatDays">{WEEK.map((w, i) => <button type="button" key={w} aria-pressed={repeat.has(w)} className={`repeatDay ${repeat.has(w) ? "on" : ""} ${i >= 5 ? "wk" : ""}`} onClick={() => toggleRepeat(w)}>{AV_DOW[i]}</button>)}</div></div>
      <div className="avQuick">
        <span className="muted">Or tick single days:</span>
        <button type="button" className="softBtn" onClick={() => addWhere(d => dowIndex(d) >= 5)}>+ All weekends</button>
        <button type="button" className="softBtn" onClick={() => addWhere(d => dowIndex(d) < 5)}>+ All weekdays</button>
        <button type="button" className="softBtn" onClick={() => addWhere(() => true)}>Every day</button>
        <button type="button" className="softBtn ghost" onClick={() => change(new Set())}>Clear</button>
      </div>
      {(() => { const next = days.find(isFree); const today = localDate();
        return <div className="avSummary">
          <div className="avsNum"><b key={freeCount} className="bump">{freeCount}</b><span>free day{freeCount === 1 ? "" : "s"}<br/>in the next 30</span></div>
          <div className="avsMid"><div className="avsBar" aria-hidden="true"><i style={{ transform: `scaleX(${Math.min(1, freeCount / 30)})` }}/></div>
            <span>{!next ? "Tick a day (or a repeat day) so you can be picked." : next === today ? <>You are free <b>today</b>. Volunteering near you can pick you.</> : <>Next free day: <b>{niceDay(next)}</b></>}</span></div>
          {repeat.size > 0 && <div className="avsRep">&#8635; Every {WEEK.filter(w => repeat.has(w)).map(w => w.charAt(0) + w.slice(1, 3).toLowerCase()).join(", ")}</div>}
        </div>; })()}
      <div className="calGrid" role="group" aria-label="Your free days">
        {AV_DOW.map((d, i) => <span key={d} className={`calDow ${i >= 5 ? "wk" : ""}`}>{d}</span>)}
        {Array.from({ length: lead }).map((_, i) => <span key={"b" + i} className="calBlank"/>)}
        {days.map((d, i) => { const on = isFree(d), rep = repeats(d), isToday = d === localDate(), dt = new Date(d + "T00:00:00"), first = i === 0 || dt.getDate() === 1;
          return <button type="button" key={d} className={`dayCell ${on ? "on" : ""} ${rep ? "rep" : ""} ${isToday ? "today" : ""} ${dowIndex(d) >= 5 ? "wk" : ""}`} style={{ "--i": i }} aria-pressed={on}
            aria-label={`${niceDay(d)}: ${on ? "free" : "not free"}`} onClick={() => toggle(d)}>
            <span className="dcTop">{i === 0 ? "Today" : first ? dt.toLocaleDateString([], { month: "short" }) : dt.toLocaleDateString([], { weekday: "short" })}</span>
            <b>{dt.getDate()}</b>
            <span className="dcTick">{on && (rep ? <i className="repMark">&#8635;</i> : <TickMark/>)}</span>
          </button>; })}
      </div>
    </section>
    <AutoJoinPanel data={saved} onSaved={r => setSaved(s0 => ({ ...s0, ...r }))}/>
    {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
  </section>;
}

function AutoJoinPanel({ data, onSaved }) {
  const [eag, setEag] = useState(data.autoEagerness || "MEDIUM"); const [msg, setMsg] = useState(null); const [busy, setBusy] = useState(false);
  const on = !!data.autoJoin, ready = data.travelKm != null;
  async function save(next, e = eag) {
    setBusy(true); setMsg(null);
    try { const r = await api("/api/student/auto", { method: "PUT", body: JSON.stringify({ on: next, eagerness: e }) }); onSaved(r);
      showTick(!next ? "Automatic joining off" : r.autoJoinedNow ? `Joined ${r.autoJoinedNow} event${r.autoJoinedNow === 1 ? "" : "s"} for you` : "Automatic joining on");
      setMsg({ ok: true, text: !next ? "You choose every event yourself." : "New events on your free days within your range will join you automatically." }); }
    catch (err) { setMsg({ ok: false, text: err.message }); } finally { setBusy(false); }
  }
  return <section className="panel avPanel autoPanel">
    <div className="avTitle"><i>3</i><div><h3>Join automatically</h3><span>When an event is on a day you ticked and within your travel range, you are joined for it automatically. You get a notification and can still decline.</span></div></div>
    <div className="autoRow">
      <button type="button" role="switch" aria-checked={on} className={`switch ${on ? "on" : ""}`} disabled={busy || !ready} onClick={() => save(!on)}><span/></button>
      <div><b>{on ? "Automatic joining is on" : "Automatic joining is off"}</b><span>{ready ? (on ? "Sit back: matching events join you." : "Switch on to stop checking every event yourself.") : "Save your travel range first."}</span></div>
    </div>
    <div className="trField">Eagerness to use when you are joined automatically
      <div className="eagerRow" role="radiogroup" aria-label="Eagerness for automatic joining">
        {EAGER.map(([k, name], i) => <button type="button" role="radio" key={k} aria-checked={eag === k} className={`eagerBtn e-${k.toLowerCase()} ${eag === k ? "on" : ""}`} disabled={busy}
          onClick={() => { setEag(k); if (on) save(true, k); }}><span className="eagerBars" aria-hidden="true">{[0, 1, 2].map(n => <i key={n} className={n <= i ? "lit" : ""}/>)}</span>{name}</button>)}
      </div></div>
    {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
  </section>;
}

function AvailabilityNudge({ onSet }) {
  const [d, setD] = useState(null);
  useEffect(() => { api("/api/student/availability").then(setD).catch(() => {}); }, []);
  const hasRange = d && d.travelKm != null;
  if (!d || (d.set && hasRange)) return null;
  const title = !hasRange ? "Set your travel range" : "Tick the days you are free";
  const text = !hasRange ? "Tell us how far you can travel, so you only join events you can reach." : "Events get planned on the days most students can come.";
  return <div className="avNudge"><span aria-hidden="true">{hasRange ? "\u{1F4C5}" : "\u{1F4CD}"}</span><div><b>{title}</b><p>{text}</p></div>
    <button type="button" className="evGo" onClick={onSet}>Set my availability</button></div>;
}

function FitNote({ ev }) {
  const f = FIT_NOTE[ev.availability]; if (!f) return null;
  return <p className={`fitNote ${f[0]}`}>{f[1]}</p>;
}

function PlannerPanel({ zones, startAt, endAt, capacity, lat, lng, onPick }) {
  const z = zones.join(", ");
  const geo = lat !== "" && lat != null && lng !== "" && lng != null ? `&lat=${lat}&lng=${lng}` : "";
  const [heat, setHeat] = useState(null); const [check, setCheck] = useState(null);
  useEffect(() => { setHeat(null); api(`/api/office/availability/heatmap?zones=${encodeURIComponent(z)}${geo}`).then(setHeat).catch(() => setHeat({ error: true })); }, [z, geo]);
  useEffect(() => {
    if (!startAt) { setCheck(null); return; }
    const t = setTimeout(() => {
      const q = `start=${encodeURIComponent(new Date(startAt).toISOString())}${endAt ? `&end=${encodeURIComponent(new Date(endAt).toISOString())}` : ""}&zones=${encodeURIComponent(z)}${geo}`;
      api(`/api/office/availability/check?${q}`).then(setCheck).catch(() => setCheck(null));
    }, 300);
    return () => clearTimeout(t);
  }, [startAt, endAt, z, geo]);
  function pick(date) {
    const time = startAt ? startAt.slice(11, 16) : "09:00";
    const len = startAt && endAt ? Math.max(3600e3, new Date(endAt) - new Date(startAt)) : 3 * 3600e3;
    const start = new Date(`${date}T${time}`);
    onPick(localInput(start), localInput(new Date(start.getTime() + len)));
  }
  const chosen = startAt ? startAt.slice(0, 10) : null;
  const best = heat && heat.days ? [...heat.days].sort((a, b) => b.free - a.free || a.date.localeCompare(b.date)).slice(0, 3) : [];
  const seats = Number(capacity) || 0;
  const seg = (n, cls) => check && check.total ? <i className={cls} style={{ width: `${(n / check.total) * 100}%` }}/> : null;
  return <div className="planner">
    <div className="plHead"><p className="plKicker">Availability planner</p><h4>Find the best day</h4>
      <span>{!heat ? "Loading students' free days..." : heat.error ? "Could not load availability." : `${heat.withAvailability} of ${heat.total} verified students in ${zones.length ? z : "all zones"} have ticked their free days.${geo ? " Counting only students who can reach this venue." : " Paste the venue map link to count only students who can reach it."} Tap a day to use it.`}</span></div>
    {check && <div className="plCheck">
      <div className="plCheckTop"><b>On the day you chose</b>
        {seats > 0 && <span className={`plVerdict ${check.free >= seats ? "ok" : check.free >= seats / 2 ? "warn" : "bad"}`}>{check.free >= seats ? `Enough free students for ${seats} seats` : `Only ${check.free} free for ${seats} seats`}</span>}</div>
      <div className="plBar" aria-hidden="true">{seg(check.free, "f")}{seg(check.tooFar || 0, "b")}{seg(check.notFree, "n")}{seg(check.unknown, "u")}</div>
      <div className="plLegend"><span><i className="f"/>{check.free} free{geo ? " and close enough" : ""}</span>{geo && <span><i className="b"/>{check.tooFar} free but too far</span>}<span><i className="n"/>{check.notFree} did not tick this day</span><span><i className="u"/>{check.unknown} have not shared yet</span></div>
    </div>}
    {heat && heat.days && <>
      {best.length > 0 && best[0].free > 0 && <div className="plBest"><span>Best days:</span>{best.map(b => <button type="button" key={b.date} className="plChip" onClick={() => pick(b.date)}>
        {niceDay(b.date)} · <b>{b.free} free</b></button>)}</div>}
      <div className="calGrid plan">
        {AV_DOW.map((d, i) => <span key={d} className={`calDow ${i >= 5 ? "wk" : ""}`}>{d}</span>)}
        {Array.from({ length: dowIndex(heat.days[0].date) }).map((_, i) => <span key={"b" + i} className="calBlank"/>)}
        {heat.days.map((d, i) => { const dt = new Date(d.date + "T00:00:00"), lvl = heat.best ? d.free / heat.best : 0;
          return <button type="button" key={d.date} className={`planCell ${chosen === d.date ? "on" : ""}`} style={{ "--a": (0.06 + 0.94 * lvl).toFixed(2) }}
            title={`${niceDay(d.date)}: ${d.free} free`} aria-label={`${niceDay(d.date)}: ${d.free} students free`} onClick={() => pick(d.date)}>
            <span>{i === 0 ? "Today" : dt.getDate() === 1 || i === 0 ? dt.toLocaleDateString([], { month: "short" }) : ""}</span><b>{dt.getDate()}</b><em>{d.free}</em></button>; })}
      </div>
      <p className="plFoot">Darker green = more students free that day.</p>
    </>}
  </div>;
}

const dueText = d => new Date(d).toLocaleString([], { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });
const eagerName = k => (EAGER.find(x => x[0] === k) || ["", "Medium"])[1];

const isFar = ev => ev.withinRange === false || (ev.distanceKm != null && ev.travelKm > 0 && ev.distanceKm > ev.travelKm);
const hiddenPlace = ev => ev.privateVisit && !ev.locationLink && ev.distanceKm == null && /after you are assigned/i.test(ev.venue || "");   // a range of 0 means no limit
function evState(ev) {
  if (ev.status === "PUBLISHED" && isFar(ev) && ev.myResponse !== "ACCEPTED") return ["far", "Too far for you"];
  if (ev.status === "PUBLISHED") return ev.myResponse === "ACCEPTED" ? ["accepted", `You accepted · ${eagerName(ev.myEagerness)}`] : ev.myResponse === "DECLINED" ? ["declined", "You declined"] : ["open", "Open"];
  if (ev.status === "COMPLETED") return ["st-completed", "Completed"];
  if (ev.status === "ONGOING" && ev.myStatus === "SELECTED") return ["selected", "Happening now"];
  if (ev.myStatus === "SELECTED" && ev.confirmBy && !ev.confirmed) return ["confirm", "Confirm your seat!"];
  if (ev.myStatus === "SELECTED" && ev.confirmed) return ["selected", "Seat confirmed"];
  const m = { SELECTED: "Selected", WAITLISTED: "Waitlisted", NOT_SELECTED: "Not selected", WITHDRAWN: "You declined" };
  return [(ev.myStatus || "info").toLowerCase(), m[ev.myStatus] || STATUS_TEXT[ev.status] || ev.status];
}

function StudentEvents({ spocFor = [], onSetAvailability, openId = null, onOpen, onBack }) {
  const [events, setEvents] = useState(null); const [notice, setNotice] = useState("");
  async function load() { try { setEvents(await api("/api/student/events")); } catch (err) { setNotice(err.message); setEvents([]); } }
  useEffect(() => { load(); }, []);
  async function respond(id, response, eagerness) {
    try {
      const v = await api(`/api/student/events/${id}/respond`, { method: "POST", body: JSON.stringify({ response, eagerness }) });
      setEvents(list => list.map(e => e.id === id ? { ...e, ...v } : e));
      return { ok: true, v };
    } catch (err) { load(); return { ok: false, msg: err.message }; }
  }
  async function confirmSeat(id) {
    try { const v = await api(`/api/student/events/${id}/confirm`, { method: "POST" }); setEvents(list => list.map(e => e.id === id ? { ...e, ...v, confirmed: true } : e)); return { ok: true }; }
    catch (err) { load(); return { ok: false, msg: err.message }; }
  }
  const all = events || [];
  const going = all.filter(e => e.status !== "COMPLETED" && ((e.status === "PUBLISHED" && e.myResponse === "ACCEPTED") || ["SELECTED", "WAITLISTED"].includes(e.myStatus)));
  const open = all.filter(e => e.status === "PUBLISHED" && e.myResponse !== "ACCEPTED" && !isFar(e));
  const far = all.filter(e => e.status === "PUBLISHED" && e.myResponse !== "ACCEPTED" && isFar(e)).sort((a, b) => a.distanceKm - b.distanceKm);
  const past = all.filter(e => !going.includes(e) && !open.includes(e) && !far.includes(e));
  const current = events && openId && events.find(e => String(e.id) === String(openId));
  const card = (ev, i) => <EventTicket key={ev.id} i={i} ev={ev} spoc={spocFor.includes(ev.title) && ev.myStatus === "SELECTED"} onOpen={() => onOpen(ev.id)}/>;
  const section = (title, list, hint) => list.length > 0 && <section className="tktSection">
    <h3 className="tktHead">{title} <span className="countPill">{list.length}</span>{hint && <small className="muted">{hint}</small>}</h3>
    <div className="tktList">{list.map(card)}</div></section>;
  if (current) return <EventSheet key={current.id} ev={current} spoc={spocFor.includes(current.title) && current.myStatus === "SELECTED"} onClose={onBack} respond={respond} confirmSeat={confirmSeat} onSetAvailability={onSetAvailability}/>;
  return <section className="evPage">
    <header className="evHero hasArt">
      <HeroArt kind="ticket"/>
      <div><p className="evKicker">Opportunities</p><h2>Volunteering for you</h2>
        <p>Open an event to see the details, who is going and your place in the queue.</p></div>
      <div className="evCount"><strong><CountUp value={open.length}/></strong><span>open near you</span></div>
    </header>
    <Notice text={notice} onClose={() => setNotice("")}/>
    {onSetAvailability && <AvailabilityNudge onSet={onSetAvailability}/>}
    {events === null ? <Skeleton/> : all.length === 0 ? <div className="evEmpty"><div className="evEmptyArt" aria-hidden="true">&#127775;</div><strong>No volunteering right now</strong><p>When the office publishes an event it shows up here, and you get a notification.</p></div> : <>
      {section("You are going", going)}
      {section("Open near you", open, open.length ? "" : undefined)}
      {open.length === 0 && going.length === 0 && <div className="evEmpty small"><strong>Nothing open near you right now</strong><p>{far.length ? "The open events are beyond your travel range." : "New events appear here as soon as they are published."}</p></div>}
      {section("Too far for you", far, "beyond your travel range")}
      {section("Earlier", past)}
    </>}
  </section>;
}

function EventTicket({ ev, spoc, onOpen, i = 0 }) {
  const [cls, label] = evState(ev); const d = new Date(ev.startAt);
  const seatsPct = ev.capacity ? Math.min(100, Math.round((ev.joined / ev.capacity) * 100)) : 0;
  return <article className={`tkt s-${cls} ${isFar(ev) ? "isFar" : ""}`} style={{ "--i": Math.min(i, 8) }} role="button" tabIndex={0} aria-label={`Open ${ev.title}`}
    onClick={onOpen} onKeyDown={e => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); onOpen(); } }}>
    <div className="tktStub"><span>{d.toLocaleDateString([], { weekday: "short" })}</span><b>{d.getDate()}</b><span>{d.toLocaleDateString([], { month: "short" })}</span></div>
    <div className="tktBody">
      <div className="tktTop"><h3>{ev.title}</h3><span className={`evPill ${cls}`}>{label}</span></div>
      <ul className="tktFacts">
        <li><i aria-hidden="true">&#128339;</i>{clock(ev.startAt)} - {clock(ev.endAt)}</li>
        {hiddenPlace(ev) ? <li className="lockLi"><i aria-hidden="true">&#128274;</i>Home visit · address after you are assigned{ev.withinRange === true ? " · within your range" : ""}</li> : <li><i aria-hidden="true">&#128205;</i>{ev.venue}</li>}
        {ev.privateVisit && !hiddenPlace(ev) && <li className="auto"><i aria-hidden="true">&#127968;</i>Your home visit</li>}
        {ev.distanceKm != null && <li className={isFar(ev) ? "far" : "near"}><i aria-hidden="true">&#128663;</i>{kmText(ev.distanceKm)} from {ev.distanceFrom === "where you are now" ? "you" : `your ${ev.distanceFrom || "home"}`}</li>}
        {ev.autoJoined && ev.myResponse === "ACCEPTED" && <li className="auto"><i aria-hidden="true">&#9889;</i>Joined automatically</li>}
        {spoc && <li className="auto"><i aria-hidden="true">&#9733;</i>You are the SPOC</li>}
      </ul>
      {ev.status === "PUBLISHED" && <div className="tktSeats">
        <div className="seatBar" aria-hidden="true"><i style={{ width: `${seatsPct}%` }}/></div>
        <span><b>{ev.joined}</b> joined · {ev.capacity} seats</span>
        <span className="tktDue">&#9203; {timeLeft(ev.applyDeadline)}</span>
      </div>}
    </div>
    <span className="tktGo" aria-hidden="true">&rsaquo;</span>
  </article>;
}

function WhoIsGoing({ ev }) {
  const [rows, setRows] = useState(null); const [all, setAll] = useState(false);
  useEffect(() => { api(`/api/student/events/${ev.id}/board`).then(setRows).catch(() => setRows([])); }, [ev.id, ev.myResponse, ev.myEagerness]);
  if (!rows) return <Skeleton rows={3}/>;
  if (!rows.length) return <p className="muted">Nobody has joined yet. Be the first!</p>;
  const done = ["ALLOCATED", "ONGOING", "COMPLETED"].includes(ev.status);
  const groups = [["SEAT", `\u{1F3AB} Seats`, ev.capacity], ["WAITING", "⏳ Waiting list"], ["OUT", "Not this time"]];
  const meRow = rows.find(r => r.me);
  const fair = ev.priority !== "MORE_POINTS";
  const shown = all ? rows : rows.filter((r, i) => i < 25 || r.me);
  return <div className="board">
    {meRow && <p className={`boardMe o-${meRow.outcome.toLowerCase()}`}>{meRow.outcome === "SEAT" ? `You are #${meRow.position}: ${done ? "you have a seat" : "you would get a seat right now"}.` : meRow.outcome === "WAITING" ? `You are #${meRow.position}: ${done ? "on the waiting list" : "you would be on the waiting list right now"}.` : `You are #${meRow.position}: ${done ? "not this time" : "outside the seats and waiting list right now"}.`}</p>}
    {fair && !done && meRow && meRow.credits != null && <MyShare r={meRow}/>}
    <p className="muted boardNote">{done ? "Final result of the allocation." : fair ? "Everyone earns credits towards a seat each time they say yes, and volunteering points make them grow faster. Most credits go first, then more points. The order can still change until applications close." : "Live order. For this volunteering, students with more volunteering points go first. Ties go to the more eager student."}</p>
    {groups.map(([k, title, cap]) => { const list = shown.filter(r => r.outcome === k); if (!list.length) return null;
      return <div className="boardGroup" key={k}><div className={`boardHead b-${k.toLowerCase()}`}>{title}{cap ? ` · ${Math.min(cap, rows.filter(r => r.outcome === "SEAT").length)}/${cap}` : ""}</div>
        <ol className="boardList">{list.map((r, ri) => <li key={r.position} className={r.me ? "me" : ""} style={{ "--i": Math.min(ri, 12) }}>
          <span className={`medal m${r.position <= 3 ? r.position : 0}`}>{r.position}</span>
          <div className="grow"><b>{r.name}{r.me ? " (you)" : ""}</b><small>{r.college}</small></div>
          {fair ? (r.credits != null && <span className={`credit ${creditTone(r.credits)}`} title="Seat credits">{creditText(r.credits)}</span>) : <><span className="pts" title="Volunteering points">&#11088; {r.points}</span>
          <span className="eagerBars mini" title={`Eagerness ${r.eagerness}/3`} aria-label={`Eagerness ${r.eagerness} of 3`}>{[1, 2, 3].map(n => <i key={n} className={n <= r.eagerness ? "lit" : ""}/>)}</span></>}
        </li>)}</ol></div>; })}
    {!all && rows.length > shown.length && <button type="button" className="addPlace" onClick={() => setAll(true)}>Show all {rows.length}</button>}
  </div>;
}

const creditText = c => c > 0 ? `+${c}` : c < 0 ? `\u2212${Math.abs(c)}` : "0";
const creditTone = c => c > 0 ? "up" : c < 0 ? "down" : "level";
/* The student's own fair-share account: what they should have had, what they got, and what that means now. */
function MyShare({ r }) {
  const c = r.credits, top = Math.max(r.fairShare, r.seatsHad, 1);
  const line = !r.asked ? "You start level with everyone else. Each time you say yes you earn a part of a seat: 10 seats for 40 students earns 0.25."
    : c > 0 ? "You have had less than your fair share, so you go ahead of students who had more."
    : c < 0 ? "You have used more than your fair share, so others go first for now. Every time you say yes, your credits grow again."
    : "You have had exactly your fair share.";
  const bar = (label, v, cls) => <div className="shareBar"><span>{label}</span><i><em className={cls} style={{ width: `${v / top * 100}%` }}/></i><b>{v}</b></div>;
  return <div className={`myShare ${creditTone(c)}`}>
    <div className="shareNum"><b>{creditText(c)}</b><small>credits</small></div>
    <div className="grow"><b>Your fair share</b><p>{line}</p>
      {r.asked > 0 && <>{bar("Fair share", r.fairShare, "due")}{bar("Seats you got", r.seatsHad, "got")}</>}
      <p className="sharePts">{r.points > 0 ? <>&#11088; Your {r.points} points make your credits grow <b>{r.speed} times</b> as fast.</> : <>&#11088; Volunteer to earn points: they make your credits grow up to 2 times as fast.</>}</p>
      {r.noShows > 0 && <p className="shareMiss">You took a seat and did not come {r.noShows === 1 ? "once" : `${r.noShows} times`} in the last 6 months. That used {r.noShows} extra credit{r.noShows === 1 ? "" : "s"}.</p>}
    </div></div>;
}

/* "I'm coming" / "Can't come": a seat that is not confirmed in time goes to the next student automatically. */
function SeatConfirm({ ev, confirmSeat, giveUp }) {
  const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  if (ev.confirmed || !ev.confirmBy) return <div className="seatCard ok"><span className="seatIcon">&#10003;</span><div><b>Your seat is confirmed</b><p>We will remind you the day before. If your plans change, tap Can't come so the next student can go.</p></div>
    <button type="button" className="declineBtn" disabled={busy} onClick={async () => { if (await askConfirm("The next student on the waitlist gets your seat straight away.", { title: "Can't come?", confirmText: "Give my seat", danger: true })) { setBusy(true); await giveUp(); setBusy(false); } }}>Can't come</button></div>;
  return <div className="seatCard ask"><span className="seatIcon pulse">&#9203;</span>
    <div><b>You got a seat! Confirm by {dueText(ev.confirmBy)}</b><p>{timeLeft(ev.confirmBy)}. If you don't confirm, the seat goes to the next student automatically.</p>{err && <p className="joinMsg bad">{err}</p>}</div>
    <div className="seatBtns"><button type="button" className="joinBtn" disabled={busy} onClick={async () => { setBusy(true); const r = await confirmSeat(ev.id); setBusy(false); if (r.ok) showTick("Seat confirmed!"); else setErr(r.msg); }}>I'm coming</button>
      <button type="button" className="declineBtn" disabled={busy} onClick={async () => { if (await askConfirm("The next student on the waitlist gets your seat.", { title: "Can't come?", confirmText: "Give my seat", danger: true })) { setBusy(true); await giveUp(); setBusy(false); } }}>Can't come</button></div></div>;
}

/* Instead of a WhatsApp group: put the event in your calendar, or send it to a friend or parent. */
function EventShare({ ev }) {
  const stamp = iso => new Date(iso).toISOString().replace(/[-:]/g, "").replace(/\.\d{3}/, "");
  function calendar() {
    const esc = t => String(t || "").replace(/[,;\\]/g, m => "\\" + m).replace(/\r?\n/g, "\\n");
    const ics = ["BEGIN:VCALENDAR", "VERSION:2.0", "PRODID:-//Maatram//Planner//EN", "BEGIN:VEVENT", `UID:maatram-${ev.id}@maatram`, `DTSTAMP:${stamp(new Date().toISOString())}`,
      `DTSTART:${stamp(ev.startAt)}`, `DTEND:${stamp(ev.endAt)}`, `SUMMARY:${esc("Maatram: " + ev.title)}`, `LOCATION:${esc(ev.venue)}`, `DESCRIPTION:${esc(ev.description)}`,
      "BEGIN:VALARM", "TRIGGER:-PT12H", "ACTION:DISPLAY", "DESCRIPTION:Maatram event tomorrow", "END:VALARM", "END:VEVENT", "END:VCALENDAR"].join("\r\n");
    const a = document.createElement("a"); a.href = URL.createObjectURL(new Blob([ics], { type: "text/calendar" })); a.download = `maatram-${ev.id}.ics`; a.click(); setTimeout(() => URL.revokeObjectURL(a.href), 2000);
    showTick("Added to your calendar");
  }
  const text = `I'm volunteering with Maatram: ${ev.title}, ${longDay(ev.startAt)} ${clock(ev.startAt)} at ${ev.venue}.`;
  return <div className="shareRow"><button type="button" className="evBtn" onClick={calendar}>&#128197; Add to calendar</button>
    <a className="evBtn" href={`https://wa.me/?text=${encodeURIComponent(text)}`} target="_blank" rel="noopener noreferrer">Share on WhatsApp</a></div>;
}

function EventSheet({ ev, spoc, onClose, respond, confirmSeat, onSetAvailability }) {
  const [pick, setPick] = useState(ev.myResponse === "ACCEPTED" ? ev.myEagerness : null);
  const [msg, setMsg] = useState(null); const [busy, setBusy] = useState(false);
  const ref = useRef(null);
  useEffect(() => {
    window.scrollTo({ top: 0, behavior: "smooth" });
    const onKey = e => { if (e.key === "Escape" || (e.key === "Backspace" && !/INPUT|TEXTAREA|SELECT/.test(document.activeElement?.tagName || ""))) onClose(); };
    let sx = null, sy = null;
    const ts = e => { sx = e.touches[0].clientX; sy = e.touches[0].clientY; };
    const te = e => { if (sx == null) return; const dx = e.changedTouches[0].clientX - sx, dy = Math.abs(e.changedTouches[0].clientY - sy); if (sx < 60 && dx > 90 && dy < 60) onClose(); sx = null; };
    window.addEventListener("keydown", onKey); window.addEventListener("touchstart", ts, { passive: true }); window.addEventListener("touchend", te, { passive: true });
    return () => { window.removeEventListener("keydown", onKey); window.removeEventListener("touchstart", ts); window.removeEventListener("touchend", te); };
  }, []);
  const open = ev.status === "PUBLISHED";
  const accepted = ev.myResponse === "ACCEPTED", declined = ev.myResponse === "DECLINED";
  const answered = !!ev.myResponse, left = ev.editsLeft ?? 2, locked = answered && left <= 0;
  const [cls, label] = evState(ev);
  const changing = accepted && pick && pick !== ev.myEagerness;
  async function go(response, eagerness, okText) {
    setBusy(true); setMsg(null);
    const r = await respond(ev.id, response, eagerness);
    setBusy(false); setMsg(r.ok ? { ok: true, text: okText } : { ok: false, text: r.msg });
    if (r.ok) showTick(okText.split(". ")[0].replace(/!$/, "!"));
  }
  async function accept() {
    if (!pick) { setMsg({ ok: false, text: "First choose how eager you are." }); return; }
    if (answered && left === 1 && !(await askConfirm("This is your last change. After it you can only decline this event.", { title: "Use your last change?", confirmText: "Yes, save" }))) return;
    go("ACCEPTED", pick, accepted ? `Saved. Your eagerness is now ${eagerName(pick)}.` : `You're in! Eagerness: ${eagerName(pick)}. Seats are given fairly, so watch your notifications.`);
  }
  async function decline() {
    const final = answered && left <= 1;
    if (accepted && !(await askConfirm(final ? "You will not be able to accept this event again." : "You can accept again later while you still have a change left.", { title: "Decline this event?", confirmText: "Decline", danger: true }))) return;
    go("DECLINED", undefined, "You declined this event.");
  }
  const editNote = !answered ? "After you accept, you can change your answer 2 times. After that you can only decline."
    : locked ? (declined ? "You declined this event. Your answer is final." : "You have used both changes. You can still decline.")
    : `You can change your answer ${left} more time${left === 1 ? "" : "s"}. After that you can only decline.`;
  return <section className="eventPage">
    <div className="evTopBar"><button type="button" className="backLink" onClick={onClose}>&larr; All volunteering</button>
      <span className="evTopTitle">{ev.title}</span>
      <button type="button" className="evClose" onClick={onClose} aria-label="Close event" title="Close (Esc)">&#10005;</button></div>
    <div className="sheet pageSheet" aria-labelledby="sheetTitle" tabIndex={-1} ref={ref}>
      <header className="sheetHead">
        <div className="sheetDate"><b>{dayOf(ev.startAt)}</b><span>{monOf(ev.startAt)}</span></div>
        <div className="sheetTitle">
          <span className={`evPill ${cls}`}>{label}</span>
          <h2 id="sheetTitle">{ev.title}</h2>
          <p>{longDay(ev.startAt)} · {clock(ev.startAt)} - {clock(ev.endAt)}</p>
        </div>
      </header>
      <div className="sheetBody">
        {ev.myStatus === "SELECTED" && ev.status !== "COMPLETED" && <SeatConfirm ev={ev} confirmSeat={confirmSeat} giveUp={() => respond(ev.id, "DECLINED")}/>}
        <div className="factGrid">
          {hiddenPlace(ev) ? <div className="fact lockFact"><span>&#128274; Address</span><b>Shared after you are assigned</b><small>This is a home visit for one student. To keep the family's privacy, the address shows only to the student who gets it.{ev.withinRange === true ? " It is within your travel range." : ev.withinRange === false ? " It is beyond your travel range." : ""}</small></div>
          : <div className="fact"><span>{ev.privateVisit ? "Home address" : "Venue"}</span><b>{ev.venue}</b>{safeUrl(ev.locationLink) && <a href={ev.locationLink} target="_blank" rel="noopener noreferrer">Open in maps &rarr;</a>}</div>}
          {ev.distanceKm != null && <div className={`fact ${isFar(ev) ? "farFact" : ""}`}><span>Distance</span><b>About {kmText(ev.distanceKm)}</b><small>from {ev.distanceFrom === "where you are now" ? "where you are now" : `your ${ev.distanceFrom || "home"}`} · your range {ev.travelKm} km</small></div>}
          <div className="fact"><span>Time</span><b>{clock(ev.startAt)} - {clock(ev.endAt)}</b><small>{longDay(ev.startAt)}</small></div>
          {ev.zone && <div className="fact"><span>Zone</span><b>{ev.zone}</b></div>}
          {open && <div className="fact gold"><span>Apply by</span><b>{dueText(ev.applyDeadline)}</b><small>{timeLeft(ev.applyDeadline)}</small></div>}
        </div>
        <h3 className="sheetH">About this event</h3>
        <p className="sheetDesc">{ev.description || "The office has not added a description yet."}</p>
        {ev.autoJoined && ev.myResponse === "ACCEPTED" && <p className="fitNote info">&#9889; You were joined automatically because this is on a free day within your travel range. Decline below if you cannot go.</p>}
        <h3 className="sheetH">Who is going <span className="countPill">{ev.joined || 0}</span></h3>
        <WhoIsGoing ev={ev}/>
        {spoc && <p className="spocLine">&#9733; You are the SPOC for your college at this event.</p>}
        {ev.myStatus === "SELECTED" && !open && <><SelectedDetails id={ev.id}/><VolunteeringDetails ev={ev}/><EventShare ev={ev}/></>}
        {ev.myStatus === "SELECTED" && ev.status === "ONGOING" && <QrCheckIn id={ev.id}/>}
        {open && !(isFar(ev) && !accepted) && <FitNote ev={ev}/>}
        {open && isFar(ev) && !accepted && <div className="farBox">
          <span className="farIcon" aria-hidden="true">&#128663;</span>
          <div><b>Too far for you</b><p>This event is about {kmText(ev.distanceKm)} even from your nearest place ({ev.distanceFrom === "where you are now" ? "where you are now" : `your ${ev.distanceFrom || "home"}`}). Your travel range is {ev.travelKm} km, so you cannot accept it. If you will be near it, share where you are now in Availability.</p></div>
          <div className="joinActions">
            {onSetAvailability && <button type="button" className="btn" onClick={onSetAvailability}>Change travel range</button>}
            {!answered && <button type="button" className="declineBtn" disabled={busy} onClick={decline}>Not this time</button>}
          </div>
          {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
        </div>}
        {open && !(isFar(ev) && !accepted) && <div className="joinBox">
          <div className="joinStep"><i>1</i><div><b>How eager are you?</b><span>Students who really want to come get a small priority, while seats stay fair for everyone.</span></div></div>
          <div className="eagerRow big" role="radiogroup" aria-label="How eager are you">
            {EAGER.map(([k, name, hint], i) => <button type="button" role="radio" key={k} aria-checked={pick === k} disabled={busy || locked}
              className={`eagerBtn e-${k.toLowerCase()} ${pick === k ? "on" : ""}`} onClick={() => { setPick(k); setMsg(null); }}>
              <span className="eagerBars" aria-hidden="true">{[0, 1, 2].map(n => <i key={n} className={n <= i ? "lit" : ""}/>)}</span>
              <strong>{name}</strong><small>{hint}</small></button>)}
          </div>
          <div className="joinStep"><i>2</i><div><b>{accepted ? "You're in" : "Accept the event"}</b><span>{editNote}</span></div></div>
          <div className="joinActions">
            {declined && locked ? <span className="inBadge out">Declined · final</span>
              : accepted && !changing ? <span className="inBadge">&#10003; Accepted · {eagerName(ev.myEagerness)}</span>
              : <button type="button" className="joinBtn" disabled={busy || !pick || locked} onClick={accept}>{busy ? "Saving..." : accepted ? `Save change (${left} left)` : declined ? "Accept again" : "Accept & join"}</button>}
            {(accepted || !answered) && <button type="button" className="declineBtn" disabled={busy} onClick={decline}>{accepted ? "Decline" : "Not this time"}</button>}
          </div>
          {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
        </div>}
        {ev.status === "ALLOCATED" && (ev.myStatus === "SELECTED" || ev.myStatus === "WAITLISTED") &&
          <div className="joinActions"><button type="button" className="declineBtn" disabled={busy} onClick={async () => { if (await askConfirm("Someone on the waitlist will get your place.", { title: "Give up my place?", confirmText: "Give up", danger: true })) go("DECLINED", undefined, "You gave up your place."); }}>Give up my place</button></div>}
        {msg && !open && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
      </div>
    </div>
  </section>;
}

const emptyEvent={title:"",description:"",venue:"",locationLink:"",startAt:"",endAt:"",applyDeadline:"",capacity:10,buffer:2,whatsappLink:"",venueLat:"",venueLng:"",venueArea:"",privateVisit:false};

function ZoneAttendance({ me }) {
  const [list, setList] = useState(null); const [openId, setOpenId] = useState(null); const [notice, setNotice] = useState("");
  const load = () => api("/api/staff/events").then(x => setList(x.map(r => r.event).filter(e => ["ALLOCATED", "ONGOING", "COMPLETED"].includes(e.status)).sort((a, b) => new Date(a.startAt) - new Date(b.startAt)))).catch(e => { setNotice(e.message); setList([]); });
  useEffect(() => { load(); }, []);
  const ev = list && list.find(e => e.id === openId);
  return <>
    <PageHead art="qr" kicker="Attendance" title="Events in your zone" sub={`${me.zone} · scan each student's QR at entry and at exit. Only students with both get the event counted.`}/>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <section className="panel">
      {list === null ? <Skeleton/> : list.length === 0 ? <div className="allDone soft"><span>&#128197;</span><b>No events to run right now</b><p>Events of your zone appear here once seats are allocated.</p></div> :
        <div className="cardList">{list.map(e => <article className={`qCard qClick ${openId === e.id ? "on" : ""}`} key={e.id} role="button" tabIndex={0} onClick={() => setOpenId(openId === e.id ? null : e.id)}>
          <div className="evDate"><b>{dayOf(e.startAt)}</b><span>{monOf(e.startAt)}</span></div>
          <div className="qMain"><strong>{e.title}</strong><span>{e.venue} · {clock(e.startAt)} - {clock(e.endAt)}</span></div>
          <div className="qActions"><span className={`evPill ${e.status === "ONGOING" ? "selected" : e.status === "COMPLETED" ? "st-completed" : "info"}`}>{STATUS_TEXT[e.status] || e.status}</span></div>
        </article>)}</div>}
      {ev && <AttendancePanel ev={ev} onChanged={load} onClose={() => setOpenId(null)} say={setNotice}/>}
    </section>
  </>;
}

/* Full-screen camera scanner for the zone in-charge: point at a student's QR, they are marked present, scan the next one. */
function QrScanner({ onCode, onClose }) {
  const videoRef = useRef(null); const canvasRef = useRef(null);
  const [state, setState] = useState("starting"); const [last, setLast] = useState(null); const busyRef = useRef(false);
  useEffect(() => {
    let stream, raf, stopped = false;
    (async () => {
      try {
        stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: { ideal: "environment" } }, audio: false });
        const v = videoRef.current; v.srcObject = stream; v.setAttribute("playsinline", "true"); v.muted = true; await v.play();
        setState("ready");
        const tick = async () => {
          if (stopped) return;
          const c = canvasRef.current;
          if (v.readyState >= 2 && c && !busyRef.current) {
            const w = Math.min(640, v.videoWidth), h = Math.round(w * v.videoHeight / v.videoWidth);
            c.width = w; c.height = h; const ctx = c.getContext("2d", { willReadFrequently: true });
            ctx.drawImage(v, 0, 0, w, h);
            const found = jsQR(ctx.getImageData(0, 0, w, h).data, w, h, { inversionAttempts: "dontInvert" });
            if (found && found.data) {
              busyRef.current = true;
              const r = await onCode(found.data);
              setLast(r); if (r && r.ok && navigator.vibrate) navigator.vibrate(120);
              setTimeout(() => { busyRef.current = false; }, 1800);         // a short pause before the next student
            }
          }
          raf = requestAnimationFrame(tick);
        };
        raf = requestAnimationFrame(tick);
      } catch (e) { setState(e && e.name === "NotAllowedError" ? "denied" : "error"); }
    })();
    return () => { stopped = true; cancelAnimationFrame(raf); if (stream) stream.getTracks().forEach(t => t.stop()); };
  }, []);
  return createPortal(<div className="scanBack" role="dialog" aria-modal="true" aria-label="Scan QR codes">
    <div className="scanTop"><b>Scan each student's QR</b><button type="button" className="joinBtn" onClick={onClose}>Done</button></div>
    <div className="scanView">
      <video ref={videoRef} playsInline muted/>
      <canvas ref={canvasRef} hidden/>
      <div className="scanFrame" aria-hidden="true"><i/><i/><i/><i/><span className="scanLine"/></div>
      {state === "starting" && <p className="scanMsg">Opening the camera...</p>}
      {state === "denied" && <p className="scanMsg">Camera permission was refused. Allow the camera for this site in the browser settings, then try again.</p>}
      {state === "error" && <p className="scanMsg">The camera could not start on this device. Use Present / Absent in the list instead.</p>}
    </div>
    {last && <div className={`scanResult ${last.ok ? "ok" : "bad"}`} key={last.at}>{last.ok ? "✓ " : ""}{last.text}</div>}
  </div>, document.body);
}

function AttendancePanel({ ev, onChanged, onClose, say }) {
  const [rows, setRows] = useState(null); const [code, setCode] = useState(""); const [walkIn, setWalkIn] = useState({ email: "", reason: "" }); const [busy, setBusy] = useState(false);
  const load = () => api(`/api/staff/events/${ev.id}/attendance`).then(setRows).catch(e => say(e.message));
  useEffect(() => { load(); }, [ev.id, ev.status]);
  async function call(path, body) {
    setBusy(true);
    try { const r = await api(`/api/staff/events/${ev.id}/${path}`, { method: "POST", body: body ? JSON.stringify(body) : undefined }); await onChanged(); await load(); return r; }
    catch (e) { say(e.message); return null; } finally { setBusy(false); }
  }
  const who = r => r.name || shownEmail(r.email) || "Student";
  async function mark(r, status) {
    if (await call("attendance/manual", { email: r.email, status })) showTick(`${who(r)}: ${status === "PRESENT" ? "present" : "absent"}`);
  }
  async function scanCode(c) { const r = c && c.trim() && await call("attendance/scan", { token: c.trim() }); if (r) { showTick(`${r.name || "Student"}: present`); say(`${r.name || r.studentEmail} is marked present.`); setCode(""); } return r; }
  const [scanning, setScanning] = useState(false);
  async function scanFromCamera(token) {
    try { const r = await api(`/api/staff/events/${ev.id}/attendance/scan`, { method: "POST", body: JSON.stringify({ token }) }); load(); onChanged(); return { ok: true, text: `${r.name || r.studentEmail}: present`, at: Date.now() }; }
    catch (e) { return { ok: false, text: e.message, at: Date.now() }; }
  }
  const hm = t => t ? new Date(t).toLocaleTimeString([], { hour: "numeric", minute: "2-digit" }) : "";
  async function complete() {
    if (!(await askConfirm("Complete this event? Selected students with no attendance become absent. Only students marked present get this event counted.", { title: "Complete event", confirmText: "Complete" }))) return;
    const r = await call("complete"); if (r) say(`Event completed: ${r.contributionsCreated} counted, ${r.markedAbsent} absent${r.noExit ? `, ${r.noExit} without an exit (mark their exit to count it)` : ""}.`);
  }
  const count = st => (rows || []).filter(r => r.status === st).length;
  return <div className="evPanel">
    <div className="panelTop"><strong>Attendance</strong><button type="button" className="panelClose" onClick={onClose}>Close &#10005;</button></div>
    {ev.status === "ALLOCATED" ? <>
      <p className="muted">Open attendance when the event starts. Selected students then see a QR code on their event card to check in.</p>
      <div><button className="evBtn gold" type="button" disabled={busy} onClick={() => call("attendance/open")}>Open attendance</button></div>
    </> : <>
      <div className="attSum"><span><b>{(rows || []).filter(r => r.status === "PRESENT" && r.checkOutAt).length}</b> in &amp; out</span><span><b>{(rows || []).filter(r => r.status === "PRESENT" && !r.checkOutAt).length}</b> inside now</span><span><b>{count("ABSENT")}</b> absent</span><span><b>{(rows || []).filter(r => !r.status).length}</b> not marked</span></div>
      {rows && rows.length === 0 && <small>No selected students yet.</small>}
      {rows && rows.length > 0 && <ul>{rows.map(r => <li key={r.email}>
        <span><b>{who(r)}</b>{!r.selected ? <small> · walk-in</small> : null}{r.details && <small className={`detTag ${r.details.filled ? "ok" : ""}`} title={r.details.text || ""}>{r.details.filled ? "\u2713 details filled" : "details not filled"}</small>}{r.reason && r.reason !== "Marked by the office" ? <><br/><small>{r.reason}</small></> : null}</span>
        <span className="appRight">{r.checkInAt && <small className="inOut">In {hm(r.checkInAt)}{r.checkOutAt ? ` · Out ${hm(r.checkOutAt)}` : " · not out yet"}</small>}
          <span className={`evPill att-${(r.status || "none").toLowerCase()}`}>{r.status === "PRESENT" ? (r.checkOutAt ? "In & out" : "Inside") : r.status ? r.status.charAt(0) + r.status.slice(1).toLowerCase() : "Not marked"}</span>
          <span className="paToggle"><button type="button" className={`paBtn p ${r.status === "PRESENT" && r.checkOutAt ? "on" : ""}`} disabled={busy} onClick={() => mark(r, "PRESENT")}>Present</button>
            <button type="button" className={`paBtn a ${r.status === "ABSENT" ? "on" : ""}`} disabled={busy} onClick={() => mark(r, "ABSENT")}>Absent</button></span></span></li>)}</ul>}
      {ev.status === "ONGOING" && <>
        <div className="inlineForm"><strong>Scan the student's QR at entry, and again when they leave</strong>
          <button type="button" className="evBtn gold" onClick={() => setScanning(true)}>&#128247; Scan QR with camera</button>{scanning && <QrScanner onCode={scanFromCamera} onClose={() => setScanning(false)}/>}
          <input placeholder="or paste the code" value={code} onChange={e => setCode(e.target.value)} onKeyDown={e => { if (e.key === "Enter") { e.preventDefault(); scanCode(code); } }}/>
          <button type="button" className="evBtn dark" disabled={busy} onClick={() => scanCode(code)}>Record</button></div>
        <div className="inlineForm"><strong>Walk-in (not selected but came)</strong>
          <input placeholder="student email" value={walkIn.email} onChange={e => setWalkIn({ ...walkIn, email: e.target.value })}/>
          <button type="button" className="evBtn dark" disabled={busy} onClick={async () => { if (!walkIn.email.trim()) { say("Enter the student's email."); return; } if (await call("attendance/manual", { email: walkIn.email.trim(), status: "PRESENT" })) { say("Walk-in marked present."); setWalkIn({ email: "", reason: "" }); } }}>Mark present</button></div>
        <div><button type="button" className="evBtn gold" disabled={busy} onClick={complete}>Complete event</button> <small className="muted">or leave it: it completes by itself 3 hours after the end.</small></div>
      </>}
      {ev.status === "COMPLETED" && <div className="reportReady"><b>&#127881; The report is ready</b><p>Who came, who was absent and the college-wise count.</p>
        <div className="shareRow"><ExcelButton className="evBtn gold" path={`/api/office/events/${ev.id}/report.xlsx`} name={`maatram-${ev.id}-report.xlsx`} label="Download report"/>
          <ExcelButton className="evBtn" path={`/api/office/events/${ev.id}/roster.xlsx`} name={`maatram-${ev.id}-seats.xlsx`} label="Seat list"/></div></div>}
    </>}
  </div>;
}

const toLocalInput = iso => { const d = new Date(iso); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16); };
const SEATS_LOCKED = ["APPLICATIONS_CLOSED", "ALLOCATED"];

const EVENT_TEMPLATES_FALLBACK = [
  { key: "pv", title: "Physical verification", description: "Visit the homes of scholarship applicants with a Maatram mentor and check their details. Bring your college ID and a phone with a camera.", durationHours: 5, capacity: 12, buffer: 4 },
  { key: "tele", title: "Tele verification", description: "Call applicants from the Maatram office and confirm their details using the given script. Bring your phone charger.", durationHours: 4, capacity: 15, buffer: 5 },
  { key: "palm", title: "Palm seed plantation", description: "Plant palm seeds along the lake bund with the local team. Wear comfortable clothes and bring a water bottle and a cap.", durationHours: 4, capacity: 30, buffer: 9 },
  { key: "awareness", title: "Awareness camp", description: "Run an awareness camp with posters and short talks in the village. Training is given at the start.", durationHours: 4, capacity: 20, buffer: 6 },
];

/* "Kumar | 12 Gandhi St, Avadi | https://maps..." one family per line; tabs from a pasted Excel sheet work too. */
const parseHomes = text => String(text || "").split(/\r?\n/).map(l => l.trim()).filter(Boolean).map(l => {
  const parts = (l.includes("|") ? l.split("|") : l.split("\t")).map(x => x.trim()).filter(Boolean);
  const link = parts.find(x => /^https?:\/\//i.test(x)) || "";
  const rest = parts.filter(x => x !== link);
  return { family: rest[0] || "", address: rest.slice(1).join(", "), mapLink: link };
});

function OfficeEvents({ me }) {
  const zoneLead = me && me.role === "ZONE_INCHARGE";
  const [templates, setTemplates] = useState(EVENT_TEMPLATES_FALLBACK); const [homesText, setHomesText] = useState(""); const [homesFor, setHomesFor] = useState(null); const [otherOpen, setOtherOpen] = useState(false);
  useEffect(() => { api("/api/office/event-templates").then(t => { if (Array.isArray(t) && t.length) setTemplates(t); }).catch(() => {}); }, []);
  const [events,setEvents]=useState([]); const [form,setForm]=useState(emptyEvent); const [editingId,setEditingId]=useState(null);
  const [notice,setNotice]=useState(""); const [zoneList,setZoneList]=useState([]); const [pickedZones,setPickedZones]=useState([]);
  const [busy,setBusy]=useState(false); const [apps,setApps]=useState(null); const [instr,setInstr]=useState(null); const [announce,setAnnounce]=useState(null); const [att,setAtt]=useState(null); const [hist, setHist] = useState(null);
  const [newInstr,setNewInstr]=useState({type:"NOTE",text:""}); const [manual,setManual]=useState({email:"",reason:""});
  const [showForm,setShowForm]=useState(false); const [query,setQuery]=useState(""); const [statusFilter,setStatusFilter]=useState("ALL"); const [evView,setEvView]=useState("upcoming");
  async function load() { try { setEvents(await api("/api/office/events")); } catch(err){ setNotice(err.message); } }
  useEffect(()=>{load();},[]);
  useEffect(()=>{ api("/api/colleges").then(c=>setZoneList([...new Set(c.map(x=>x.zone))].sort())).catch(()=>{}); },[]);
  const set=(k)=>(e)=>setForm({...form,[k]:e.target.value});
  const closePanels=()=>{ setApps(null); setInstr(null); setAnnounce(null); setAtt(null); setHist(null); };

  function openNew() { setEditingId(null); setForm(emptyEvent); setPickedZones(zoneLead && me.zone ? [me.zone] : []); setShowForm(true); }
  function applyTemplate(t) {
    setOtherOpen(false);
    const visit = /physical|^pv$/i.test(t.key || t.title);
    setForm(f => { const out = { ...f, title: t.title, description: t.description, capacity: visit ? 1 : t.capacity, buffer: visit ? 2 : t.buffer, privateVisit: visit };
      if (f.startAt) out.endAt = localInput(new Date(new Date(f.startAt).getTime() + (t.durationHours || 3) * 3600e3)); return out; });
    showTick(`${t.title} filled in`);
  }
  function startEdit(ev) {
    setEditingId(ev.id);
    setForm({ title:ev.title, description:ev.description||"", venue:ev.venue, locationLink:ev.locationLink||"", startAt:toLocalInput(ev.startAt), endAt:toLocalInput(ev.endAt),
      applyDeadline:toLocalInput(ev.applyDeadline), capacity:ev.capacity, buffer:ev.buffer, whatsappLink:ev.whatsappLink||"",
      venueLat:ev.venueLat??"", venueLng:ev.venueLng??"", venueArea:"", privateVisit:!!ev.privateVisit });
    setPickedZones((ev.zone||"").split(",").map(z=>z.trim()).filter(Boolean));
    setShowForm(true); window.scrollTo({top:0,behavior:"smooth"});
  }
  function closeForm() { setShowForm(false); setEditingId(null); setForm(emptyEvent); setPickedZones([]); }

  async function save(e) {
    e.preventDefault(); setNotice("");
    if(pickedZones.length===0) { setNotice("Choose at least one zone for this event."); return; }
    const homes = form.privateVisit ? parseHomes(homesText) : [];
    if (homes.some(h => !h.family || !h.address)) { setNotice("Each home needs a family name and an address: Family | Address | map link"); return; }
    const link0 = form.locationLink.trim() || (homes.find(h => h.mapLink) || {}).mapLink || "";
    if(!link0) { setNotice("Paste the venue's Google Maps link. It is required so students know where to go."); return; }
    try {
      const body=JSON.stringify({...form,venue:form.venue.trim()||(homes.length?`Home visits (${homes.length} homes)`:""),zone:pickedZones.join(", "),locationLink:link0,
        startAt:new Date(form.startAt).toISOString(),endAt:new Date(form.endAt).toISOString(),
        applyDeadline:new Date(form.applyDeadline).toISOString(),
        capacity:form.privateVisit?Math.max(1,homes.length):Number(form.capacity),buffer:Number(form.buffer),whatsappLink:form.whatsappLink||null,privateVisit:!!form.privateVisit,
        venueLat:form.venueLat===""?null:Number(form.venueLat),venueLng:form.venueLng===""?null:Number(form.venueLng)});
      const saved = await api(editingId?`/api/office/events/${editingId}`:"/api/office/events",{method:editingId?"PUT":"POST",body});
      if (homes.length) await api(`/api/office/events/${saved.id || editingId}/homes`, { method: "PUT", body: JSON.stringify({ homes }) });
      closeForm(); setHomesText(""); setNotice(homes.length ? `Saved with ${homes.length} homes, one seat each. Publish it when you are ready.` : editingId?"Event updated.":"Event created as a draft. Publish it when you are ready."); load();
    } catch(err){ setNotice(err.message); }
  }
  async function act(id,action) {
    if(busy) return;                                   // one action at a time: no double clicks
    setNotice(""); setBusy(true);
    try {
      const r=await api(`/api/office/events/${id}/${action}`,{method:"POST"});
      if(action==="run-allocation") {
        const total=r.selected+r.waitlisted+r.notSelected;
        setNotice(total===0 && !r.manualSelected ? "Nothing to allocate yet: no student has accepted this event."
          : !r.firstRun && r.changed===0 ? "No changes. The result is already up to date."
          : `Allocation finished: ${r.selected} selected, ${r.waitlisted} on the waitlist, ${r.notSelected} not selected${r.manualSelected?`, ${r.manualSelected} added manually`:""}.`);
      }
      else if(action==="publish") setNotice("Event published. Verified students were notified.");
      else if(action==="close-applications") setNotice("Applications closed.");
      await load();
      if(apps?.id===id) showApps(id);          // keep an open list in step with the new result
    } catch(err){ setNotice(err.message); }
    finally { setBusy(false); }
  }
  async function duplicate(id) {
    try { await api(`/api/office/events/${id}/duplicate`,{method:"POST"}); setNotice("A copy was created as a draft. Edit it and publish when ready."); load(); } catch(err){ setNotice(err.message); }
  }
  async function remove(ev) {
    const applied=ev.status!=="DRAFT";
    if(!(await askConfirm(applied?`Delete "${ev.title}"? Everyone who applied will be told it was cancelled. This cannot be undone.`:`Delete the draft "${ev.title}"? This cannot be undone.`,
      {title:"Delete event",confirmText:"Delete event",danger:true}))) return;
    try { await api(`/api/office/events/${ev.id}`,{method:"DELETE"}); closePanels(); setNotice("Event deleted."); load(); } catch(err){ setNotice(err.message); }
  }
  async function sendAnnouncement(id) {
    if(!announce.message.trim()) { setNotice("Write the message first."); return; }
    try {
      const r=await api(`/api/office/events/${id}/announce`,{method:"POST",body:JSON.stringify(announce)});
      setNotice(r.sent===0?"No one matches that audience yet, so nothing was sent.":`Sent to ${r.sent} student${r.sent===1?"":"s"}.`);
      setAnnounce(null);
    } catch(err){ setNotice(err.message); }
  }
  async function showApps(id,toggle) {
    if(toggle && apps?.id===id) { setApps(null); return; }
    try { setApps({id,rows:await api(`/api/office/events/${id}/applications`)}); setInstr(null); setAnnounce(null); setAtt(null); } catch(err){ setNotice(err.message); }
  }
  async function showInstr(id,toggle) {
    if(toggle && instr?.id===id) { setInstr(null); return; }
    try { setInstr({id,rows:await api(`/api/office/events/${id}/instructions`)}); setApps(null); setAnnounce(null); setAtt(null); } catch(err){ setNotice(err.message); }
  }
  function toggleAnnounce(id) { if(announce?.id===id) { setAnnounce(null); return; } setApps(null); setInstr(null); setAtt(null); setAnnounce({id,audience:"SELECTED",message:""}); }
  async function addInstr(id) {
    const text=newInstr.text.trim();
    if(!text) { setNotice("Write the note or paste the video link first."); return; }
    if(newInstr.type==="VIDEO" && !/^https?:\/\/\S+$/i.test(text)) { setNotice("A video instruction needs a link that starts with http:// or https://"); return; }
    try {
      await api(`/api/office/events/${id}/instructions`,{method:"POST",body:JSON.stringify({type:newInstr.type,urlOrText:text})});
      setNewInstr({...newInstr,text:""}); setNotice("Instruction added. Selected students will see it."); showInstr(id);
    } catch(err){ setNotice(err.message); }
  }
  async function delInstr(id,iid) {
    if(!(await askConfirm("Delete this instruction? Selected students will no longer see it.",{title:"Delete instruction",confirmText:"Delete",danger:true}))) return;
    try { await api(`/api/office/events/${id}/instructions/${iid}`,{method:"DELETE"}); showInstr(id); } catch(err){ setNotice(err.message); }
  }
  async function autoSpocs(id) {
    try { const r=await api(`/api/office/events/${id}/spocs/auto`,{method:"POST"}); setNotice(r.added===0?"Every college already has a SPOC for this event.":`${r.added} SPOC${r.added===1?"":"s"} chosen, one per college (${r.colleges} colleges).`); showApps(id); }
    catch(err){ setNotice(err.message); }
  }
  async function toggleSpoc(id,a) {
    try { const r=await api(`/api/office/events/${id}/spoc/${a.id}`,{method:"POST"}); setNotice(r.spoc?`${a.name} is now the SPOC for their college at this event.`:`${a.name} is no longer a SPOC.`); showApps(id); }
    catch(err){ setNotice(err.message); }
  }
  async function removeApp(eventId,appId) {
    const reason=await askText("Why is this student being removed? It is saved in the history.",{title:"Remove student",placeholder:"Reason (required)",confirmText:"Remove",danger:true}); if(!reason) return;
    try { await api(`/api/office/applications/${appId}/remove`,{method:"POST",body:JSON.stringify({reason})}); showApps(eventId); load(); }
    catch(err){ setNotice(err.message); }
  }
  async function manualAdd(eventId) {
    if(!manual.email.trim()) { setNotice("Enter the student's email."); return; }
    if(!manual.reason.trim()) { setNotice("A reason is required for every manual change."); return; }
    try {
      await api(`/api/office/events/${eventId}/manual-add`,{method:"POST",body:JSON.stringify({email:manual.email.trim(),reason:manual.reason.trim()})});
      setManual({email:"",reason:""}); setNotice("Student added."); showApps(eventId); load();
    } catch(err){ setNotice(err.message); }
  }

  const q=query.trim().toLowerCase();
  // first the volunteering that is still to come (or happening now); finished ones only under "Event history"
  const upcomingCount=events.filter(ev=>ev.status!=="COMPLETED").length, historyCount=events.length-upcomingCount;
  const inView=ev=>evView==="history" ? ev.status==="COMPLETED" : ev.status!=="COMPLETED";
  const when=ev=>new Date(ev.startAt).getTime()||0;
  const shown=events.filter(ev=>inView(ev)&&(evView==="history"||statusFilter==="ALL"||ev.status===statusFilter)&&(!q||`${ev.title} ${ev.venue} ${ev.zone||""}`.toLowerCase().includes(q)))
    .sort((a,b)=>evView==="history" ? when(b)-when(a) : when(a)-when(b));
  const seatsLocked=editingId && SEATS_LOCKED.includes(events.find(e=>e.id===editingId)?.status);

  return <section className="evPage">
    <header className="evHero office">
      <div><p className="evKicker">Control room</p><h2>Volunteering &amp; events</h2><p>Create a volunteering, open applications, run the fair allocation and track attendance, all from here.</p></div>
      <button className="evNew" type="button" onClick={() => showForm ? closeForm() : openNew()}>{showForm ? "Close" : "+ New volunteering"}</button>
    </header>
    <Notice text={notice} onClose={()=>setNotice("")}/>

    {showForm && <form className="evForm" onSubmit={save}>
      <div className="formTop"><h3>{editingId?"Edit volunteering":"Create a volunteering"}</h3><button type="button" className="panelClose" onClick={closeForm}>Close &#10005;</button></div>
      {!editingId && <div className="tplRow"><span>Start from a template</span><div>{templates.map((t, i) => <button type="button" key={t.key} className={`tplChip ${form.title === t.title ? "on" : ""}`} style={{ animationDelay: `${i * 50}ms` }} onClick={() => applyTemplate(t)}>
        <b>{t.title}</b><small>{t.capacity} seats · {t.durationHours} h</small></button>)}
        <button type="button" className={`tplChip ${otherOpen ? "on" : ""}`} onClick={() => { setOtherOpen(true); setForm(f => ({ ...f, title: "", description: "", privateVisit: false })); }}><b>Others</b><small>name it yourself</small></button></div>
        {otherOpen && <div className="otherName"><b>What is the volunteering called?</b><input autoFocus value={form.title} onChange={e => setForm(f => ({ ...f, title: e.target.value }))} aria-label="Volunteering name"/></div>}
        <p className="muted">Then pick the best day below (it shows how many students are free), and the venue. Everything else is filled in for you.</p></div>}
      <div className="evFormGrid">
        <div className="field full"><label>Title</label><input value={form.title} onChange={set("title")} placeholder="e.g. Palm seed plantation drive" required disabled={!!editingId && zoneLead} title={editingId && zoneLead ? "Only the Maatram office can rename a volunteering" : ""}/>{editingId && zoneLead && <small className="muted">Only the Maatram office can change the name.</small>}</div>
        <div className="field full"><label>Description</label><textarea value={form.description} onChange={set("description")} placeholder="What will volunteers do?"/></div>
        <div className="field full"><label className={`visitToggle ${form.privateVisit ? "on" : ""}`}><input type="checkbox" checked={!!form.privateVisit} onChange={e => setForm(f => ({ ...f, privateVisit: e.target.checked, capacity: e.target.checked ? 1 : (f.capacity === 1 ? 10 : f.capacity), buffer: e.target.checked ? 2 : f.buffer }))}/>
          <span><b>&#127968; Home visit (physical verification)</b><small>One student per home. Add one home or a whole list. Students see only the date and zone; each address shows only to the student who gets that home.</small></span></label></div>
        {form.privateVisit && <div className="field full homesField"><label>Homes to visit <small>(one family per line: Family name | Address | Google Maps link. You can paste rows from Excel.)</small></label>
          <textarea rows={6} value={homesText} onChange={e => setHomesText(e.target.value)} placeholder={"Kumar | 12 Gandhi Street, Avadi | https://maps.google.com/...\nDevi | 4 Lake Road, Ambattur | https://maps.google.com/..."}/>
          {(() => { const n = parseHomes(homesText).length; return n > 0 ? <small className="okNote">&#10003; {n} home{n === 1 ? "" : "s"} = {n} seat{n === 1 ? "" : "s"}. Each selected student gets the nearest free home and sees only that family's address.</small>
            : <small className="muted">Leave empty for a single home and write its address below.</small>; })()}</div>}
        <div className="field"><label>{form.privateVisit ? (parseHomes(homesText).length ? "Area name (optional)" : "Family's address (private)") : "Venue"}</label><input value={form.venue} onChange={set("venue")} placeholder={form.privateVisit ? "Door number, street, area" : ""} required={!(form.privateVisit && parseHomes(homesText).length)}/></div>
        <div className="field"><label>Venue Google Maps link <small>(required)</small></label><input type="url" required value={form.locationLink} onChange={e=>{ const v=e.target.value, c=coordsFromLink(v); setForm(f=>({...f,locationLink:v,venueLat:c?c[0]:"",venueLng:c?c[1]:""})); }} placeholder="https://maps.google.com/..."/>
          {form.locationLink.trim() && (form.venueLat!=="" ? <small className="okNote">&#10003; Location found. Students will see how far it is.</small>
            : <small className="muted">Open the place in Google Maps on a computer and copy the full link from the address bar (it has @12.9,80.2 in it), so students can see the distance.</small>)}</div>
        <div className="field full"><label>Zones invited {zoneLead && <small>(your zone is always included; add any other zone too)</small>}</label>
          <div className="zonePick" role="group" aria-label="Zones">
            <button type="button" className={`zoneChip ${zoneList.length>0&&pickedZones.length===zoneList.length?"on":""}`} onClick={()=>setPickedZones(pickedZones.length===zoneList.length?(zoneLead?[me.zone]:[]):[...zoneList])}>All zones</button>
            {zoneList.map(z=><button type="button" key={z} className={`zoneChip ${pickedZones.includes(z)?"on":""}`} aria-pressed={pickedZones.includes(z)}
              onClick={()=>{ if(zoneLead && z===me.zone) return; setPickedZones(pickedZones.includes(z)?pickedZones.filter(x=>x!==z):[...pickedZones,z]); }}>{z}{zoneLead && z===me.zone ? " ★" : ""}</button>)}
            {zoneList.length===0 && <small className="muted">No zones yet. Add colleges with zones first.</small>}
          </div></div>
        <div className="field full"><PlannerPanel zones={pickedZones} startAt={form.startAt} endAt={form.endAt} capacity={form.capacity} lat={form.venueLat} lng={form.venueLng}
          onPick={(startAt, endAt) => setForm(f => { const dl = new Date(new Date(startAt).getTime() - 2 * 864e5); const keep = seatsLocked || (f.applyDeadline && f.applyDeadline < startAt);
            return { ...f, startAt, endAt, applyDeadline: keep ? f.applyDeadline : localInput(dl > new Date() ? dl : new Date(Date.now() + 3600e3)) }; })}/></div>
        <div className="field"><label>Starts</label><input type="datetime-local" value={form.startAt} onChange={set("startAt")} required/></div>
        <div className="field"><label>Ends</label><input type="datetime-local" value={form.endAt} onChange={set("endAt")} required/></div>
        <div className="field"><label>Apply deadline</label><input type="datetime-local" value={form.applyDeadline} onChange={set("applyDeadline")} disabled={seatsLocked} required/></div>
        <div className="field"><label>Capacity</label><input type="number" min="1" value={form.privateVisit ? 1 : form.capacity} onChange={set("capacity")} disabled={seatsLocked || form.privateVisit} required/>{form.privateVisit && <small className="muted">A home visit is one student. The waitlist covers drop-outs.</small>}</div>
        <div className="field"><label>Waitlist buffer</label><input type="number" min="0" value={form.buffer} onChange={set("buffer")} disabled={seatsLocked}/></div>
        <div className="field"><label>Group link <small>(optional, the event page already works as the group)</small></label><input type="url" value={form.whatsappLink} onChange={set("whatsappLink")} placeholder="https://chat.whatsapp.com/..."/></div>
      </div>
      {seatsLocked && <p className="muted">Seats and the apply deadline are fixed once applications have closed.</p>}
      <div className="evFormActions"><button type="button" className="btn" onClick={closeForm}>Cancel</button><button className="primaryButton">{editingId?"Save changes":"Create draft"}</button></div>
    </form>}

    {events.length>0 && <div className="evViewTabs" role="tablist">
      <button type="button" role="tab" aria-selected={evView==="upcoming"} className={evView==="upcoming"?"on":""} onClick={()=>{setEvView("upcoming"); closePanels();}}>Upcoming <span className="countPill">{upcomingCount}</span></button>
      <button type="button" role="tab" aria-selected={evView==="history"} className={evView==="history"?"on":""} onClick={()=>{setEvView("history"); setStatusFilter("ALL"); closePanels();}}>&#128340; Event history <span className="countPill">{historyCount}</span></button>
    </div>}
    {events.length>0 && <div className="evFilter">
      <input className="search" placeholder={evView==="history"?"Search past events by title, venue or zone":"Search events by title, venue or zone"} value={query} onChange={e=>setQuery(e.target.value)}/>
      {evView==="upcoming" && <select value={statusFilter} onChange={e=>setStatusFilter(e.target.value)} aria-label="Filter by status">
        <option value="ALL">All upcoming</option>{Object.entries(STATUS_TEXT).filter(([k])=>k!=="COMPLETED").map(([k,v])=><option key={k} value={k}>{v}</option>)}</select>}
      {(query||statusFilter!=="ALL") && <button type="button" className="panelClose" onClick={()=>{setQuery("");setStatusFilter("ALL");}}>Clear &#10005;</button>}
    </div>}

    {events.length === 0 && !showForm ? <div className="evEmpty"><div className="evEmptyArt" aria-hidden="true">&#128197;</div><strong>No events yet</strong><p>Press "+ New event" to create your first one.</p></div> :
    shown.length===0 && events.length>0 ? <div className="evEmpty"><strong>{query||statusFilter!=="ALL" ? "No events match" : evView==="history" ? "No finished events yet" : "Nothing upcoming"}</strong><p>{query||statusFilter!=="ALL" ? "Try a different search or status." : evView==="history" ? "Completed volunteering shows up here." : "Press \"+ New volunteering\" to plan the next one. Finished events are under Event history."}</p></div> :
    <div className="evGrid office">{shown.map(ev => <article className={`evCard office s-${ev.status.toLowerCase()}`} key={ev.id}>
      <div className="evTop">
        <div className="evDate"><b>{dayOf(ev.startAt)}</b><span>{monOf(ev.startAt)}</span></div>
        <div className="evHead"><h3>{ev.title}</h3>
          <div className="evChips"><span className="evChip">&#128205; {ev.venue}</span>{ev.zone && <span className="evChip">{ev.zone}</span>}<span className="evChip">&#128339; {clock(ev.startAt)}</span>{safeUrl(ev.locationLink) && <a className="evChip map" href={ev.locationLink} target="_blank" rel="noopener noreferrer">View on map</a>}</div></div>
        <span className={`evPill st-${ev.status.toLowerCase()}`}>{STATUS_TEXT[ev.status] || ev.status}</span>
      </div>
      <div className="evMeters">
        <div><span>Seats</span><strong>{ev.capacity}<small> + {ev.buffer} waitlist</small></strong></div>
        <div><span>Apply by</span><strong>{fmt(ev.applyDeadline)}</strong></div>
      </div>
      {!["ONGOING","COMPLETED"].includes(ev.status) && <SeatPriority ev={ev} onSaved={load} say={setNotice}/>}
      <div className="evBtns">
        {ev.status==="DRAFT" && <button className="evBtn gold" disabled={busy} onClick={()=>act(ev.id,"publish")}>Publish</button>}
        {ev.status==="PUBLISHED" && <button className="evBtn gold" disabled={busy} onClick={()=>act(ev.id,"close-applications")}>Close applications</button>}
        {["PUBLISHED","APPLICATIONS_CLOSED","ALLOCATED"].includes(ev.status) &&
          <button className="evBtn dark" disabled={busy} onClick={()=>act(ev.id,"run-allocation")}>{busy?"Working...":ev.status==="ALLOCATED"?"Re-run allocation":"Run allocation"}</button>}
        <button className={`evBtn ${apps?.id===ev.id?"on":""}`} onClick={()=>showApps(ev.id,true)}>Applications</button>
        <button className={`evBtn ${instr?.id===ev.id?"on":""}`} onClick={()=>showInstr(ev.id,true)}>Instructions</button>
        {["ALLOCATED","ONGOING","COMPLETED"].includes(ev.status) && <button className={`evBtn ${att===ev.id?"on":""}`} onClick={()=>{ const open=att===ev.id; closePanels(); if(!open) setAtt(ev.id); }}>Attendance</button>}
        {ev.status!=="DRAFT" && <button className={`evBtn ${announce?.id===ev.id?"on":""}`} onClick={()=>toggleAnnounce(ev.id)}>Announce</button>}
        {ev.privateVisit && <button className={`evBtn ${homesFor?.id===ev.id?"on":""}`} onClick={async()=>{ if(homesFor?.id===ev.id){ setHomesFor(null); return; } try{ setHomesFor({id:ev.id,rows:await api(`/api/office/events/${ev.id}/homes`)}); }catch(err){ setNotice(err.message); } }}>Homes</button>}
        {["ALLOCATED","ONGOING","COMPLETED"].includes(ev.status) && <ExcelButton className="evBtn" path={`/api/office/events/${ev.id}/roster.xlsx`} name={`maatram-${ev.id}-seats.xlsx`} label="Seat list"/>}
        {ev.status==="COMPLETED" && <button className={`evBtn ${hist===ev.id?"on":""}`} onClick={()=>{ const open=hist===ev.id; closePanels(); if(!open) setHist(ev.id); }}>History</button>}
        {ev.status==="COMPLETED" && <ExcelButton className="evBtn gold" path={`/api/office/events/${ev.id}/report.xlsx`} name={`maatram-${ev.id}-report.xlsx`} label="Event report"/>}
      </div>
      <div className="evBtns minor">
        {!["ONGOING","COMPLETED"].includes(ev.status) && <button className="evBtn ghost" onClick={()=>startEdit(ev)}>Edit</button>}
        <button className="evBtn ghost" onClick={()=>duplicate(ev.id)}>Duplicate</button>
        {!["ONGOING","COMPLETED"].includes(ev.status) && <button className="evBtn ghost danger" onClick={()=>remove(ev)}>Delete</button>}
      </div>
      {att===ev.id && <AttendancePanel ev={ev} onChanged={load} onClose={()=>setAtt(null)} say={setNotice}/>}
      {hist===ev.id && <EventHistory ev={ev} onClose={()=>setHist(null)}/>}
      {homesFor?.id===ev.id && <div className="evPanel"><div className="panelTop"><strong>Homes ({homesFor.rows.length})</strong><button type="button" className="panelClose" onClick={()=>setHomesFor(null)}>Close &#10005;</button></div>
        {homesFor.rows.length===0 ? <small className="muted">No list of homes. This is a single home visit.</small> :
        <ul>{homesFor.rows.map(h=><li key={h.id}><span><b>{h.family}</b><br/><small>{h.address}</small></span>
          <span className="appRight">{h.studentName||h.studentEmail ? <span className="evPill selected">{h.studentName||h.studentEmail}</span> : <span className="evPill info">{["ALLOCATED","ONGOING","COMPLETED"].includes(ev.status)?"Not assigned yet":"Assigned after seats are given"}</span>}</span></li>)}</ul>}</div>}
      {announce?.id===ev.id && <div className="evPanel">
        <div className="panelTop"><strong>Send an announcement</strong><button type="button" className="panelClose" onClick={()=>setAnnounce(null)}>Close &#10005;</button></div>
        <div className="inlineForm">
          <select value={announce.audience} onChange={e=>setAnnounce({...announce,audience:e.target.value})}>
            <option value="SELECTED">Selected students</option><option value="WAITLISTED">Waitlisted students</option><option value="ALL">Everyone who applied</option></select>
          <input placeholder="Message (up to 500 characters)" maxLength={500} value={announce.message} onChange={e=>setAnnounce({...announce,message:e.target.value})}
            onKeyDown={e=>{ if(e.key==="Enter"){ e.preventDefault(); sendAnnouncement(ev.id); } }}/>
          <button className="evBtn dark" type="button" onClick={()=>sendAnnouncement(ev.id)}>Send</button></div>
        <small className="muted">Students get it in their notification bell.</small>
      </div>}
      {apps?.id===ev.id && <div className="evPanel">
        <div className="panelTop"><strong>Applications ({apps.rows.length})</strong>
          <div className="erBtns">{["ALLOCATED","ONGOING"].includes(ev.status) && apps.rows.some(a=>a.status==="SELECTED") && <button type="button" className="evBtn gold" onClick={()=>autoSpocs(ev.id)}>Pick SPOCs (1 per college)</button>}
          <button type="button" className="panelClose" onClick={()=>setApps(null)}>Close &#10005;</button></div></div>
        {apps.rows.length===0 ? <small>No applications yet.</small> :
          <ul>{apps.rows.map(a=><li key={a.id}>
            <span><b>{a.name||shownEmail(a.email)||"Student"}</b>{a.college?` · ${a.college}`:""}<br/><small>{a.response==="ACCEPTED"?"Accepted":"Declined"}{a.eagerness?<> · <span className={`eagerTag e-${a.eagerness.toLowerCase()}`}>{(EAGER.find(x=>x[0]===a.eagerness)||["",a.eagerness])[1]} eagerness</span></>:""}{a.source==="MANUAL"?" · added manually":""}{a.credits!=null && ev.priority!=="MORE_POINTS"?<> · <span className={`credit ${creditTone(a.credits)}`}>{creditText(a.credits)} credits</span> {a.asked?`(fair share ${a.fairShare}, got ${a.seatsHad})`:"(first time)"}{a.noShows?` · did not come: ${a.noShows}`:""}</>:""}</small></span>
            <span className="appRight">{a.spoc && <span className="spocMini">SPOC</span>}<span className={`evPill ap-${a.status.toLowerCase()}`}>{a.status.replace("_"," ")}</span>
              {a.status==="SELECTED" && ["ALLOCATED","ONGOING"].includes(ev.status) && <button className="miniBtn" onClick={()=>toggleSpoc(ev.id,a)}>{a.spoc?"Remove SPOC":"Make SPOC"}</button>}
              {a.status!=="REMOVED" && ["APPLICATIONS_CLOSED","ALLOCATED","ONGOING"].includes(ev.status) && <button className="danger" onClick={()=>removeApp(ev.id,a.id)}>Remove</button>}</span></li>)}</ul>}
        {["APPLICATIONS_CLOSED","ALLOCATED","ONGOING"].includes(ev.status) && <div className="inlineForm">
          <strong>Add a student manually</strong>
          <input placeholder="student email" value={manual.email} onChange={e=>setManual({...manual,email:e.target.value})}/>
          <input placeholder="reason (required)" value={manual.reason} onChange={e=>setManual({...manual,reason:e.target.value})}/>
          <button className="evBtn dark" type="button" onClick={()=>manualAdd(ev.id)}>Add student</button></div>}
      </div>}
      {instr?.id===ev.id && <div className="evPanel">
        <div className="panelTop"><strong>Instructions <small>(only selected students can see these)</small></strong><button type="button" className="panelClose" onClick={()=>setInstr(null)}>Close &#10005;</button></div>
        {instr.rows.length===0 ? <small>No instructions yet.</small> :
          <ul>{instr.rows.map(i=><li key={i.id}>
            <span><span className={`typeTag ${i.type.toLowerCase()}`}>{i.type==="VIDEO"?"Video":"Note"}</span>{" "}
              {i.type==="VIDEO" && safeUrl(i.urlOrText) ? <a href={i.urlOrText} target="_blank" rel="noopener noreferrer">{i.urlOrText}</a> : i.urlOrText}</span>
            <button className="danger" onClick={()=>delInstr(ev.id,i.id)}>Delete</button></li>)}</ul>}
        {ev.status!=="COMPLETED" ? <div className="inlineForm">
          <strong>Add an instruction</strong>
          <select value={newInstr.type} onChange={e=>setNewInstr({...newInstr,type:e.target.value})}><option value="NOTE">Note</option><option value="VIDEO">Video link</option></select>
          <input placeholder={newInstr.type==="VIDEO"?"https://youtube.com/...":"What should selected students know or bring?"} value={newInstr.text} onChange={e=>setNewInstr({...newInstr,text:e.target.value})}
            onKeyDown={e=>{ if(e.key==="Enter"){ e.preventDefault(); addInstr(ev.id); } }}/>
          <button className="evBtn dark" type="button" onClick={()=>addInstr(ev.id)}>Add</button></div> : <small>This event is completed, so instructions can no longer be changed.</small>}
      </div>}
    </article>)}</div>}
  </section>;
}

/* ---------- year-wise previous work (physical verification by place, tele-verification calls) ---------- */
const YEARLY = ["PHYSICAL_VERIFICATION", "TELE_VERIFICATION"];
const contribMeta = c => [c.kind === "OUTSIDE" ? "Outside Maatram" : (CATEGORIES.find(x => x[0] === c.category) || [0, "Other"])[1], c.year ? String(c.year) : c.date, c.place,
  c.count ? `${c.count} ${c.category === "TELE_VERIFICATION" ? (c.count === 1 ? "call" : "calls") : (c.count === 1 ? "verification" : "verifications")}` : null,
  c.period, c.description].filter(Boolean).join(" · ");

function YearSummary({ list }) {
  const by = {};
  for (const c of list) {
    if (!c.year || !YEARLY.includes(c.category) || c.status === "REJECTED") continue;
    const y = by[c.year] || (by[c.year] = { pv: 0, places: 0, calls: 0 });
    if (c.category === "PHYSICAL_VERIFICATION") { y.pv += c.count || 0; y.places++; } else y.calls += c.count || 0;
  }
  const years = Object.keys(by).filter(y => by[y].pv > 0 || by[y].calls > 0).sort();   // only years with something to count
  if (!years.length) return null;
  return <div className="yrSummary">{years.map(y => <div key={y}><b>{y}</b>
    <span>{by[y].pv} physical verification{by[y].pv === 1 ? "" : "s"}</span><span>{by[y].calls} tele call{by[y].calls === 1 ? "" : "s"}</span></div>)}</div>;
}

/* ---------- contribution wizard: one kind of work per step, save each, check, submit ---------- */
const URL_HINT = "https://drive.google.com/...";
const WIZ = [
  { k: "PHYSICAL_VERIFICATION", title: "Physical verification", q: "Did you visit families to verify them? One card for each year, with how many you did.", item: "Year", add: "+ Add another year",
    fields: [["year", "Year"], ["count", "How many physical verifications that year", "e.g. 25", "number"], ["proofUrl", "Photos link (Google Drive, optional)", URL_HINT, "url"]], need: ["year", "count"] },
  { k: "TELE_VERIFICATION", title: "Tele-verification", q: "Did you call applicants to verify them? No proof needed.", item: "Year", add: "+ Add another year",
    fields: [["year", "Year"], ["count", "How many calls", "e.g. 40", "number"], ["period", "When (optional)", "e.g. June to August"]], need: ["year", "count"] },
  { k: "PALM_SEED", title: "Palm seed plantation", q: "Did you plant palm seeds? Add each place.", item: "Place", add: "+ Add another place",
    fields: [["year", "Year"], ["place", "Place", "e.g. Adyar river bank"], ["count", "How many seeds (optional)", "e.g. 120", "number"], ["proofUrl", "Photos link (optional)", URL_HINT, "url"]], need: ["year", "place"] },
  { k: "SCHOOL_VISIT", title: "School visit", q: "Did you visit schools? Add each school.", item: "School", add: "+ Add school visit",
    fields: [["place", "School name", "e.g. Govt High School, Avadi"], ["year", "Year"], ["proofUrl", "Photos link (optional)", URL_HINT, "url"]], need: ["place", "year"], pair: true },
  { k: "OTHER", title: "Other volunteering", q: "Anything else you did with Maatram?", item: "Activity", add: "+ Add another activity",
    fields: [["title", "Title", "e.g. Blood donation camp"], ["description", "Description (optional)", "What you did, where, with whom", "textarea"], ["proofUrl", "Drive link (optional)", URL_HINT, "url"]], need: ["title"] },
];
const plural = (n, one, many) => `${n} ${n === 1 ? one : many}`;
function cardLine(k, c) {
  switch (k) {
    case "PHYSICAL_VERIFICATION": return [c.year, plural(Number(c.count), "verification", "verifications"), c.proofUrl && "photos linked"];
    case "TELE_VERIFICATION": return [c.year, plural(Number(c.count), "call", "calls"), c.period];
    case "PALM_SEED": return [c.year, c.place, c.count && plural(Number(c.count), "seed", "seeds"), c.proofUrl && "photos linked"];
    case "SCHOOL_VISIT": return [c.place, c.year, c.proofUrl && "photos linked"];
    default: return [c.title, c.description, c.proofUrl && "link added"];
  }
}

function ContributionWizard({ draftKey, onSubmitted, onCancel }) {
  const [years, setYears] = useState(null); const [step, setStep] = useState(0);
  const [cards, setCards] = useState(() => { try { return JSON.parse(localStorage.getItem(draftKey)) || {}; } catch { return {}; } });
  const [savedAt, setSavedAt] = useState(null); const [err, setErr] = useState(""); const [confirm, setConfirm] = useState(false); const [busy, setBusy] = useState(false);
  useEffect(() => { try { localStorage.setItem(draftKey, JSON.stringify(cards)); setSavedAt(new Date()); } catch {} }, [cards]);   // the draft saves itself
  const top = useRef(null);
  useEffect(() => { api("/api/student/contributions/years").then(setYears).catch(e => setErr(e.message)); }, []);
  useEffect(() => { if (top.current) top.current.scrollIntoView({ behavior: "smooth", block: "start" }); }, [step]);
  const opened = useRef(new Set());
  useEffect(() => {                                   // the first visit to a step shows its first card, ready to fill
    const st = WIZ[step];
    if (!st || !years || opened.current.has(st.k)) return;
    opened.current.add(st.k);
    setCards(c => (c[st.k] || []).length ? c : { ...c, [st.k]: [blank(st)] });
  }, [step, years]);
  const s = WIZ[step]; const list = s ? (cards[s.k] || []) : [];
  const blank = st => Object.fromEntries(st.fields.map(([f]) => [f, f === "year" && years ? String(years[years.length - 1]) : ""]));
  const isEmpty = (st, c) => st.fields.every(([f]) => f === "year" || !String(c[f] ?? "").trim());
  const setCard = (i, f, v) => setCards({ ...cards, [s.k]: list.map((c, j) => j === i ? { ...c, [f]: v } : c) });
  function check(st, arr) {
    for (let i = 0; i < arr.length; i++) {
      const c = arr[i], name = `${st.item} ${i + 1}`;
      for (const f of st.need) if (!String(c[f] ?? "").trim()) return `${name}: fill in "${st.fields.find(x => x[0] === f)[1].replace(/ \(.*\)/, "")}".`;
      if (String(c.count ?? "").trim() && !(Number(c.count) >= 1)) return `${name}: the number must be 1 or more.`;
      if (String(c.proofUrl ?? "").trim() && !/^https?:\/\//i.test(c.proofUrl.trim())) return `${name}: the link must start with https://`;
    }
    return "";
  }
  function saveStep() {
    if (!s) return true;
    const cleaned = list.filter(c => !isEmpty(s, c)), e = check(s, cleaned);
    if (e) { setErr(e); return false; }
    const next = { ...cards, [s.k]: cleaned };
    setCards(next); localStorage.setItem(draftKey, JSON.stringify(next)); setSavedAt(new Date()); setErr("");
    return true;
  }
  const go = n => { if (saveStep()) { setStep(n); setErr(""); } };
  const total = WIZ.reduce((n, st) => n + (cards[st.k] || []).length, 0);
  async function submit() {
    const entries = WIZ.flatMap(st => (cards[st.k] || []).map(c => ({
      category: st.k, year: c.year ? Number(c.year) : null, place: c.place?.trim() || null, count: String(c.count ?? "").trim() ? Number(c.count) : null,
      period: c.period?.trim() || null, title: c.title?.trim() || null, description: c.description?.trim() || null, proofUrl: c.proofUrl?.trim() || null })));
    setBusy(true); setErr("");
    try { await api("/api/student/contributions/batch", { method: "POST", body: JSON.stringify({ entries }) }); localStorage.removeItem(draftKey); showTick("Submitted to your anchor"); onSubmitted(); }
    catch (e) { setErr(e.message); } finally { setBusy(false); }
  }
  const yearLabel = y => `${y} · Year ${years.indexOf(Number(y)) + 1}`;
  function field(c, i, [f, label, ph, type]) {
    const id = `w-${s.k}-${i}-${f}`;
    const input = f === "year" ? <select id={id} value={c.year} onChange={e => setCard(i, "year", e.target.value)}>{years.map(y => <option key={y} value={y}>{yearLabel(y)}</option>)}</select>
      : type === "textarea" ? <textarea id={id} rows="3" value={c[f]} onChange={e => setCard(i, f, e.target.value)} placeholder={ph} maxLength={2000}/>
      : <input id={id} type={type || "text"} min={type === "number" ? 1 : undefined} inputMode={type === "number" ? "numeric" : undefined} value={c[f]} onChange={e => setCard(i, f, e.target.value)} placeholder={ph} maxLength={type === "url" ? 1000 : 200}/>;
    const [main, opt] = label.split(" (");
    return <label key={f} htmlFor={id}>{main}{opt && <small> ({opt}</small>}{input}</label>;
  }
  if (!years) return err ? <p className="formError">{err}</p> : <Skeleton rows={3}/>;
  return <div className="wiz" ref={top}>
    <ol className="wizSteps" aria-label="Steps">
      {[...WIZ.map(w => w.title), "Check & submit"].map((t, i) => { const n = i < WIZ.length ? (cards[WIZ[i].k] || []).filter(c => !isEmpty(WIZ[i], c)).length : 0;
        return <li key={t} className={i === step ? "now" : i < step ? "done" : ""}>
          <button type="button" onClick={() => go(i)} aria-current={i === step ? "step" : undefined}><i>{i < step ? "✓" : i + 1}</i><span>{t}</span>{n > 0 && <em>{n}</em>}</button></li>; })}
    </ol>
    {s ? <section className="wizCard" key={s.k}>
      <div className="wizHead"><span className={`cIcon c-${s.k.toLowerCase()}`}><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[s.k]}/></svg></span>
        <div><p className="wizKicker">Step {step + 1} of {WIZ.length + 1}</p><h3>{s.title}</h3><span>{s.q}</span></div></div>
      {list.length === 0 && <div className="wizEmpty">Nothing added. Add one below, or press Skip if you did not do this.</div>}
      {list.map((c, i) => <div className="placeCard" key={i}>
        <div className="placeTop"><b>{s.item} {i + 1}</b><button type="button" className="busyX" aria-label={`Remove ${s.item} ${i + 1}`} onClick={() => setCards({ ...cards, [s.k]: list.filter((_, j) => j !== i) })}>&#10005;</button></div>
        {s.pair ? <><div className="pairRow">{s.fields.slice(0, 2).map(fd => field(c, i, fd))}</div>{s.fields.slice(2).map(fd => field(c, i, fd))}</> : s.fields.map(fd => field(c, i, fd))}
      </div>)}
      <button type="button" className="addPlace" onClick={() => setCards({ ...cards, [s.k]: [...list, blank(s)] })}>{s.add}</button>
      {err && <p className="formError">{err}</p>}
      <div className="wizFoot">
        <button type="button" className="btn" disabled={step === 0} onClick={() => go(step - 1)}>&larr; Back</button>
        <span className="wizSaved">{savedAt ? "\u2713 Draft kept on this device" : ""}</span>
        <button type="button" className="joinBtn sm" onClick={() => go(step + 1)}>{list.some(c => !isEmpty(s, c)) ? "Next \u2192" : "Skip \u2192"}</button>
      </div>
    </section> : <section className="wizCard">
      <div className="wizHead"><span className="cIcon c-other">&#10003;</span><div><p className="wizKicker">Last step</p><h3>Check before you submit</h3><span>Your anchor and zone in-charge will see exactly this.</span></div></div>
      {total === 0 ? <div className="wizEmpty">You have not added anything yet. Go back and add what you did.</div> :
        WIZ.map((st, idx) => (cards[st.k] || []).length > 0 && <div className="revGroup" key={st.k}>
          <div className="revTop"><b>{st.title}</b><em>{(cards[st.k] || []).length}</em><button type="button" className="linkBtn" onClick={() => setStep(idx)}>Edit</button></div>
          <ul>{cards[st.k].map((c, i) => <li key={i}>{cardLine(st.k, c).filter(Boolean).join(" · ")}</li>)}</ul></div>)}
      {total > 0 && WIZ.some(st => !(cards[st.k] || []).length) && <p className="muted revSkip">Skipped: {WIZ.filter(st => !(cards[st.k] || []).length).map(st => st.title).join(", ")}</p>}
      {total > 0 && <label className="confirmRow"><input type="checkbox" checked={confirm} onChange={e => setConfirm(e.target.checked)}/> I confirm these details are true.</label>}
      {err && <p className="formError">{err}</p>}
      <div className="wizFoot">
        <button type="button" className="btn" onClick={() => setStep(WIZ.length - 1)}>&larr; Back</button>
        {onCancel ? <button type="button" className="btn" onClick={onCancel}>Cancel</button> : <span/>}
        <span/>
        <button type="button" className="joinBtn sm" disabled={!confirm || busy || total === 0} onClick={submit}>{busy ? "Submitting..." : `Submit ${plural(total, "contribution", "contributions")}`}</button>
      </div>
    </section>}
  </div>;
}

const SUB_GROUPS = [["REJECTED", "Returned to you", "Your anchor sent these back. Fix them and send them again."], ["PENDING", "Waiting for your anchor", ""], ["VERIFIED", "Accepted", ""]];
function MySubmissions({ list, onChanged }) {
  const [fixing, setFixing] = useState(null);
  return <section className="subsPanel">
    <h3 className="tktHead">Your submissions <span className="countPill">{list.length}</span></h3>
    {SUB_GROUPS.map(([st, title, hint]) => { const items = list.filter(c => c.status === st); if (!items.length) return null;
      return <div className={`subGroup g-${st.toLowerCase()}`} key={st}>
        <div className="subGroupHead"><b>{title}</b><span className="countPill">{items.length}</span>{hint && <small>{hint}</small>}</div>
        <ul className="subItems">{items.map(c => <li key={c.id} className={`subItem s-${st.toLowerCase()}`}>
          <span className={`cIcon c-${(c.category || "OTHER").toLowerCase()}`}><svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[c.category] || CAT_ICONS.OTHER}/></svg></span>
          <div className="grow"><b>{c.title}</b><span className="muted">{contribMeta({ ...c, description: null })}</span>
            {c.rejectReason && <span className="subReason">&#8617; {c.rejectReason}</span>}
            {fixing === c.id && <FixContribution c={c} onDone={() => { setFixing(null); onChanged(); }} onCancel={() => setFixing(null)}/>}</div>
          <div className="profRight"><span className={`ctStatus ${st === "VERIFIED" ? "accepted" : st.toLowerCase()}`}>{st === "VERIFIED" ? "\u2713 Accepted" : st === "PENDING" ? "In review" : "Returned"}</span>
            {safeUrl(c.proofUrl) && <a className="proof" href={c.proofUrl} target="_blank" rel="noopener noreferrer">{c.category === "OTHER" ? "Link" : "Photos"}</a>}
            {st === "REJECTED" && fixing !== c.id && <button type="button" className="btn primary sm" onClick={() => setFixing(c.id)}>Fix and send again</button>}</div>
        </li>)}</ul></div>; })}
  </section>;
}

function FixContribution({ c, onDone, onCancel }) {
  const st = WIZ.find(w => w.k === c.category) || WIZ[WIZ.length - 1];
  const [years, setYears] = useState(null); const [err, setErr] = useState(""); const [busy, setBusy] = useState(false);
  const [f, setF] = useState(() => Object.fromEntries(st.fields.map(([k]) => [k, c[k] == null ? "" : String(c[k])])));
  useEffect(() => { api("/api/student/contributions/years").then(setYears).catch(e => setErr(e.message)); }, []);
  async function send() {
    for (const k of st.need) if (!String(f[k] ?? "").trim()) { setErr(`Fill in "${st.fields.find(x => x[0] === k)[1].replace(/ \(.*\)/, "")}".`); return; }
    setBusy(true); setErr("");
    try { await api(`/api/student/contributions/${c.id}/resubmit`, { method: "PUT", body: JSON.stringify({ category: c.category, year: f.year ? Number(f.year) : null, place: f.place || null,
        count: String(f.count ?? "").trim() ? Number(f.count) : null, period: f.period || null, title: f.title || null, description: f.description || null, proofUrl: f.proofUrl || null }) }); showTick("Sent again"); onDone(); }
    catch (e) { setErr(e.message); } finally { setBusy(false); }
  }
  if (!years) return err ? <p className="formError">{err}</p> : null;
  return <div className="placeCard fixCard">
    {st.fields.map(([k, label, ph, type]) => { const [main, opt] = label.split(" (");
      return <label key={k}>{main}{opt && <small> ({opt}</small>}
        {k === "year" ? <select value={f.year} onChange={e => setF({ ...f, year: e.target.value })}>{years.map(y => <option key={y} value={y}>{y}</option>)}</select>
          : type === "textarea" ? <textarea rows="3" value={f[k]} onChange={e => setF({ ...f, [k]: e.target.value })} placeholder={ph}/>
          : <input type={type || "text"} min={type === "number" ? 1 : undefined} value={f[k]} onChange={e => setF({ ...f, [k]: e.target.value })} placeholder={ph}/>}</label>; })}
    {err && <p className="formError">{err}</p>}
    <div className="joinActions"><button type="button" className="btn" onClick={onCancel}>Cancel</button><button type="button" className="joinBtn sm" disabled={busy} onClick={send}>{busy ? "Sending..." : "Send again"}</button></div>
  </div>;
}

function SubmittedView({ profile, contributions }) {
  const n = st => contributions.filter(c => c.status === st).length;
  return <div className="subWrap">
    <div className="subCard">
      <div className="subTick burstHost" aria-hidden="true"><svg viewBox="0 0 52 52"><circle cx="26" cy="26" r="24"/><path d="M15 27l7 7 15-16"/></svg>
        {Array.from({ length: 12 }).map((_, i) => <i key={i} className="burst" style={{ "--a": `${i * 30}deg` }}/>)}</div>
      <p className="wizKicker">Contribution</p>
      <h2>Submitted</h2>
      <p>{profile.status === "VERIFIED" ? "You are a verified volunteer. Each contribution is counted once your zone in-charge accepts it."
        : `Your anchor at ${profile.college} will check your details. Events unlock as soon as you are approved.`}</p>
      <div className="subStats"><span><b><CountUp value={n("PENDING")}/></b>In review</span><span><b><CountUp value={n("VERIFIED")}/></b>Accepted</span><span><b><CountUp value={n("REJECTED")}/></b>Returned to you</span></div>
      <YearSummary list={contributions}/>
    </div>
  </div>;
}

/* ---------- approval celebration: gold card, confetti, then it turns to dust and events open ---------- */
function drawCelebration(w, h, name) {
  const cv = document.createElement("canvas"); cv.width = Math.round(w); cv.height = Math.round(h);
  const g = cv.getContext("2d"), r = 30;
  const grad = g.createLinearGradient(0, 0, w, h); grad.addColorStop(0, "#fff1b8"); grad.addColorStop(0.45, "#ffcf3d"); grad.addColorStop(1, "#e7a300");
  g.fillStyle = grad; g.beginPath(); g.moveTo(r, 0); g.arcTo(w, 0, w, h, r); g.arcTo(w, h, 0, h, r); g.arcTo(0, h, 0, 0, r); g.arcTo(0, 0, w, 0, r); g.closePath(); g.fill();
  g.textAlign = "center"; g.fillStyle = "#2a1d00";
  g.beginPath(); g.arc(w / 2, 64, 34, 0, Math.PI * 2); g.fillStyle = "#1c150a"; g.fill();
  g.fillStyle = "#ffd45a"; g.font = "700 34px system-ui, sans-serif"; g.fillText("★", w / 2, 76);
  g.fillStyle = "#5a4310"; g.font = "800 12px system-ui, sans-serif"; g.fillText("APPROVED BY YOUR ANCHOR", w / 2, 128);
  g.fillStyle = "#1c150a"; g.font = `600 ${w < 420 ? 26 : 34}px "Fraunces Variable", Georgia, serif`; g.fillText(`Congratulations${name ? `, ${name}` : ""}!`, w / 2, 172);
  g.fillStyle = "#3d2e08"; g.font = "500 15px system-ui, sans-serif";
  g.fillText("You are now a verified Maatram volunteer.", w / 2, 206); g.fillText("Events are unlocked.", w / 2, 228);
  return cv;
}
function dustify(source, rect, host, done) {
  const W = source.width, H = source.height, data = source.getContext("2d").getImageData(0, 0, W, H).data, N = 36;
  const layers = Array.from({ length: N }, () => new ImageData(W, H));
  for (let y = 0; y < H; y++) for (let x = 0; x < W; x++) {
    const i = (y * W + x) * 4; if (!data[i + 3]) continue;
    const l = Math.min(N - 1, Math.floor(N * (Math.random() + 2 * x / W) / 3)), d = layers[l].data;
    d[i] = data[i]; d[i + 1] = data[i + 1]; d[i + 2] = data[i + 2]; d[i + 3] = data[i + 3];
  }
  layers.forEach((img, i) => {
    const cv = document.createElement("canvas"); cv.width = W; cv.height = H; cv.getContext("2d").putImageData(img, 0, 0);
    Object.assign(cv.style, { position: "fixed", left: rect.left + "px", top: rect.top + "px", width: rect.width + "px", height: rect.height + "px", pointerEvents: "none" });
    host.appendChild(cv);
    requestAnimationFrame(() => requestAnimationFrame(() => {
      cv.style.setProperty("--dl", `${i * 38}ms`);                       // timing lives in CSS (.dustHost canvas)
      const a = (Math.random() - 0.5) * Math.PI / 2.2;
      cv.style.transform = `translate(${70 + 120 * Math.cos(a)}px, ${-60 + 120 * Math.sin(a)}px) rotate(${(Math.random() - 0.5) * 28}deg)`;
      cv.style.opacity = "0"; cv.style.filter = "blur(1.5px)";
    }));
  });
  setTimeout(done, N * 38 + 1700);
}
function Celebration({ name, onDone }) {
  const [phase, setPhase] = useState("submitted"); const card = useRef(null), host = useRef(null), finished = useRef(false);
  const finish = () => { if (!finished.current) { finished.current = true; onDone(); } };
  useEffect(() => {
    const t1 = setTimeout(() => setPhase("gold"), 1300);
    const t2 = setTimeout(async () => {
      if (!card.current) return;
      try { await document.fonts.ready; } catch {}
      const rect = card.current.getBoundingClientRect();
      const cv = drawCelebration(rect.width, rect.height, name);
      setPhase("dust"); dustify(cv, rect, host.current, finish);
    }, 5200);
    return () => { clearTimeout(t1); clearTimeout(t2); };
  }, []);
  return createPortal(<div className={`celeb ${phase}`} role="dialog" aria-modal="true" aria-label="Congratulations">
    {phase !== "dust" && <div ref={card} className={`celebCard ${phase}`}>
      {phase === "submitted" ? <>
        <div className="subTick" aria-hidden="true"><svg viewBox="0 0 52 52"><circle cx="26" cy="26" r="24"/><path d="M15 27l7 7 15-16"/></svg></div>
        <p className="wizKicker">Contribution</p><h2>Submitted</h2><p>Waiting for your anchor...</p>
      </> : <>
        <div className="celebMedal" aria-hidden="true">&#9733;</div>
        <p className="celebKicker">Approved by your anchor</p>
        <h2>Congratulations{name ? `, ${name}` : ""}!</h2>
        <p>You are now a verified Maatram volunteer.<br/>Events are unlocked.</p>
      </>}
    </div>}
    {phase === "gold" && <div className="celebRays" aria-hidden="true"/>}
    {phase === "gold" && <div className="confetti" aria-hidden="true">{Array.from({ length: 110 }).map((_, i) =>
      <i key={i} style={{ "--x": `${Math.random() * 100}vw`, "--d": `${Math.random() * 0.9}s`, "--t": `${2.2 + Math.random() * 1.8}s`, "--r": `${Math.random() * 720 - 360}deg`, "--w": `${6 + Math.random() * 8}px` }}/>)}</div>}
    <div ref={host} className="dustHost"/>
    <button type="button" className="celebSkip" onClick={finish}>Skip &rarr;</button>
  </div>, document.body);
}

function TeamPerson({ role, p }) {
  if (typeof p === "string") return <div><span>{role}</span><strong>{p}</strong></div>;
  const tel = p.phone ? p.phone.replace(/[^+\d]/g, "") : "";
  return <div className="teamPerson"><span>{role}</span><strong>{p.name || (role === "Anchor" ? "Your college anchor" : "Your zone in-charge")}</strong>
    {tel ? <a className="telLink" href={`tel:${tel}`}>&#128222; {p.phone}</a> : p.email ? <a className="mailLink" href={`mailto:${p.email}`}>&#9993; {p.email}</a> : <small className="muted">Contact not added yet</small>}</div>;
}

/* Claimed volunteering earns the points of its type (same as the table the anchor uses). */
const CLAIM_TYPES = [["PHYSICAL_VERIFICATION", "Physical verification", 10], ["TELE_VERIFICATION", "Tele-verification", 3],
  ["PALM_SEED", "Palm seed plantation", 10], ["SCHOOL_VISIT", "School visit", 10], ["OTHER", "Other volunteering", 15]];
function OutsideVolunteering({ list, onAdded, locked }) {
  const blank = { category: "", organisation: "", title: "", date: "", description: "", proofUrl: "" };
  const [open, setOpen] = useState(false); const [f, setF] = useState(blank); const [msg, setMsg] = useState(null); const [busy, setBusy] = useState(false);
  async function submit() {
    if (!f.category) { setMsg({ ok: false, text: "Choose the type of volunteering." }); return; }
    if (!f.title.trim() || !f.date) { setMsg({ ok: false, text: "Write what you did and the date." }); return; }
    if (f.proofUrl.trim() && !/^https?:\/\//i.test(f.proofUrl.trim())) { setMsg({ ok: false, text: "The proof link must start with https://" }); return; }
    setBusy(true); setMsg(null);
    try { await api("/api/student/contributions/outside", { method: "POST", body: JSON.stringify({ ...f, organisation: f.organisation.trim() || null, title: f.title.trim(), description: f.description.trim() || null, proofUrl: f.proofUrl.trim() || null }) });
      setF(blank); setOpen(false); setMsg({ ok: true, text: "Sent to your zone in-charge for checking." }); showTick("Claim sent"); onAdded(); }
    catch (e) { setMsg({ ok: false, text: e.message }); } finally { setBusy(false); }
  }
  const [cls, text] = [{ VERIFIED: "accepted", PENDING: "pending", REJECTED: "rejected" }, { VERIFIED: "Accepted", PENDING: "In review", REJECTED: "Returned" }];
  if (locked) return <section className="panel claimPanel isLocked">
    <div className="avTitle"><i>&#128274;</i><div><h3>Claim volunteering</h3><span>Opens after your anchor verifies your profile.</span></div></div>
    <div className="lockStage" aria-hidden="true">
      <svg viewBox="0 0 260 120" className="chainSvg">
        <g className="chainL">{[0, 1, 2, 3].map(i => <rect key={i} x={10 + i * 26} y={54} width="30" height="14" rx="7" className="link"/>)}</g>
        <g className="chainR">{[0, 1, 2, 3].map(i => <rect key={i} x={142 + i * 26} y={54} width="30" height="14" rx="7" className="link"/>)}</g>
        <g className="padlock"><path d="M112 52 v-14 a18 18 0 0 1 36 0 v14" className="shackle"/><rect x="104" y="50" width="52" height="42" rx="9" className="lockBody"/><circle cx="130" cy="68" r="5" className="keyHole"/><rect x="128" y="70" width="4" height="10" rx="2" className="keyHole"/></g>
      </svg>
    </div>
    <p className="lockNote">Once you are verified, you can claim any volunteering you did. It goes to your zone in-charge to check.</p>
  </section>;
  return <section className="panel claimPanel unlocked">
    <div className="avTitle"><i>&#128275;</i><div><h3>Claim volunteering</h3><span>Did some volunteering? Claim it here. Your zone in-charge checks it, then it counts.</span></div></div>
    {list.length > 0 && <ul className="profList">{list.map(c => <li key={c.id}><div className="grow"><b>{c.title}</b><span className="muted">{[c.place, c.date].filter(Boolean).join(" · ")}</span>
      {c.rejectReason && <span className="formError">Reason: {c.rejectReason}</span>}</div><span className={`ctStatus ${cls[c.status]}`}>{text[c.status]}</span></li>)}</ul>}
    {!open ? <button type="button" className="addPlace" onClick={() => { setOpen(true); setMsg(null); }}>+ Claim volunteering</button> : <div className="placeCard">
      <label>Type of volunteering<select value={f.category} onChange={e => setF({ ...f, category: e.target.value })}>
        <option value="">Choose...</option>{CLAIM_TYPES.map(([k, label, pts]) => <option key={k} value={k}>{label} ({pts} points)</option>)}</select></label>
      <label>What did you do?<input value={f.title} onChange={e => setF({ ...f, title: e.target.value })} maxLength={200}/></label>
      <label>Date<input type="date" max={localDate()} value={f.date} onChange={e => setF({ ...f, date: e.target.value })}/></label>
      <label>Who organised it <small>(optional)</small><input value={f.organisation} onChange={e => setF({ ...f, organisation: e.target.value })} maxLength={120}/></label>
      <label>Details <small>(optional)</small><textarea rows="3" value={f.description} onChange={e => setF({ ...f, description: e.target.value })} maxLength={2000}/></label>
      <label>Photos or certificate link <small>(recommended)</small><input type="url" value={f.proofUrl} onChange={e => setF({ ...f, proofUrl: e.target.value })} placeholder="https://drive.google.com/..."/></label>
      <div className="joinActions"><button type="button" className="btn" onClick={() => setOpen(false)}>Cancel</button><button type="button" className="joinBtn sm" disabled={busy} onClick={submit}>{busy ? "Sending..." : "Send to zone in-charge"}</button></div>
    </div>}
    {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
  </section>;
}

/* Delete my account (everyone except the office). Type DELETE to confirm. */
function DeleteAccount({ role }) {
  const [open, setOpen] = useState(false); const [typed, setTyped] = useState(""); const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  if (role === "MODERATOR") return null;
  async function go() {
    setBusy(true); setErr("");
    try { await api("/api/me/delete", { method: "POST", body: JSON.stringify({ confirm: typed.trim() }) }); localStorage.removeItem("maatram_token"); window.location.href = role === "STUDENT" ? "/login" : "/admin"; }
    catch (e) { setErr(e.message); setBusy(false); }
  }
  return <div className="dangerZone">
    <h3 className="subhead">Delete account</h3>
    {!open ? <><p className="muted">Your name, phone and sign-in are removed for good. {role === "STUDENT" ? "Any seat you hold goes to the next student." : "Your students will no longer see you as their contact."}</p>
      <button type="button" className="btn danger" onClick={() => setOpen(true)}>Delete my account</button></>
    : <><p>This cannot be undone. Type <b>DELETE</b> to confirm.</p>
      <input value={typed} onChange={e => setTyped(e.target.value)} autoFocus aria-label="Type DELETE to confirm"/>
      {err && <p className="formError">{err}</p>}
      <div className="reasonBtns"><button type="button" className="btn" onClick={() => { setOpen(false); setTyped(""); }}>Cancel</button>
        <button type="button" className="btn danger" disabled={busy || typed.trim() !== "DELETE"} onClick={go}>{busy ? "Deleting..." : "Delete for good"}</button></div></>}
  </div>;
}

/* Anchors and zone in-charges: the name and phone their students see. */
function MyContact() {
  const [f, setF] = useState(null); const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  useEffect(() => { api("/api/me/contact").then(setF).catch(() => setF({ name: "", phone: "" })); }, []);
  if (!f) return null;
  async function save() {
    setBusy(true); setErr("");
    try { setF(await api("/api/me/contact", { method: "PUT", body: JSON.stringify(f) })); showTick("Saved"); } catch (e) { setErr(e.message); } finally { setBusy(false); }
  }
  return <div className="myContact"><h3 className="subhead">What your students see</h3>
    <p className="muted">Your name and phone number show on your students' profile page, so they can call you.</p>
    <div className="formGrid"><label>Your name<input value={f.name} onChange={e => setF({ ...f, name: e.target.value })} maxLength={150}/></label>
      <label>Phone number<input type="tel" inputMode="tel" value={f.phone} onChange={e => setF({ ...f, phone: e.target.value })} placeholder="10-digit mobile number"/></label></div>
    {err && <p className="formError">{err}</p>}
    <button type="button" className="btn primary" disabled={busy} onClick={save}>{busy ? "Saving..." : "Save"}</button></div>;
}

/* ---------- phone alerts (Web Push): seat news, reminders and announcements reach the phone even when the app is closed ---------- */
function urlBase64ToUint8Array(base64) {
  const pad = "=".repeat((4 - base64.length % 4) % 4);
  const raw = atob((base64 + pad).replace(/-/g, "+").replace(/_/g, "/"));
  return Uint8Array.from(raw, c => c.charCodeAt(0));
}
const pushSupported = () => "serviceWorker" in navigator && "PushManager" in window && "Notification" in window;
const isIos = () => /iPad|iPhone|iPod/.test(navigator.userAgent) || (navigator.platform === "MacIntel" && navigator.maxTouchPoints > 1);
const isInstalled = () => (window.matchMedia && window.matchMedia("(display-mode: standalone)").matches) || navigator.standalone === true;
function PhoneAlerts({ compact = false }) {
  // checking | off | on | blocked | ios (must add to Home Screen first) | none (browser cannot)
  const [state, setState] = useState("checking"); const [busy, setBusy] = useState(false); const [err, setErr] = useState("");
  useEffect(() => { let live = true;
    (async () => {
      if (!pushSupported()) { if (live) setState(isIos() && !isInstalled() ? "ios" : "none"); return; }
      try {
        const reg = await navigator.serviceWorker.getRegistration("/"); const sub = reg && await reg.pushManager.getSubscription();
        if (!live) return;
        if (sub) { setState("on"); api("/api/push/subscribe", { method: "POST", body: JSON.stringify(sub.toJSON()) }).catch(() => {}); }  // keeps it linked to whoever is signed in
        else setState(Notification.permission === "denied" ? "blocked" : "off");
      } catch { if (live) setState("off"); }
    })();
    const sync = e => live && setState(e.detail);                     // the popup and the profile card stay in step
    window.addEventListener("maatram-push", sync);
    return () => { live = false; window.removeEventListener("maatram-push", sync); };
  }, []);
  const announce = st => { setState(st); window.dispatchEvent(new CustomEvent("maatram-push", { detail: st })); };
  async function turnOn() {
    setBusy(true); setErr("");
    try {
      const perm = await Notification.requestPermission();          // first, while the tap still counts (iPhone needs that)
      if (perm !== "granted") { setState(perm === "denied" ? "blocked" : "off"); return; }
      const reg = await navigator.serviceWorker.register("/sw.js"); await navigator.serviceWorker.ready;
      const { publicKey } = await api("/api/push/key"); const key = urlBase64ToUint8Array(publicKey);
      let sub = await reg.pushManager.getSubscription();
      if (sub && sub.options && sub.options.applicationServerKey) {    // made with an older server key: start again
        const cur = new Uint8Array(sub.options.applicationServerKey);
        if (cur.length !== key.length || cur.some((b, i) => b !== key[i])) { await sub.unsubscribe(); sub = null; }
      }
      if (!sub) sub = await reg.pushManager.subscribe({ userVisibleOnly: true, applicationServerKey: key });
      await api("/api/push/subscribe", { method: "POST", body: JSON.stringify(sub.toJSON()) });
      announce("on"); showTick("Phone alerts on");
    } catch (e) { setErr(e.message || "Could not turn on phone alerts. Please try again."); }
    finally { setBusy(false); }
  }
  async function turnOff() {
    setBusy(true); setErr("");
    try {
      const reg = await navigator.serviceWorker.getRegistration("/"); const sub = reg && await reg.pushManager.getSubscription();
      if (sub) { await api("/api/push/unsubscribe", { method: "POST", body: JSON.stringify({ endpoint: sub.endpoint }) }).catch(() => {}); await sub.unsubscribe(); }
      announce("off"); showTick("Phone alerts off");
    } catch (e) { setErr(e.message || "Could not turn off phone alerts."); }
    finally { setBusy(false); }
  }
  if (state === "checking" || state === "none") return null;
  if (compact && state !== "off" && state !== "ios") return null;       // the popup only nudges; the profile page shows every state
  return <section className={`panel pushCard${compact ? " compact" : ""}${state === "on" ? " on" : ""}`} aria-live="polite">
    <span className="pushBell" aria-hidden="true">{state === "on" ? "\u{1F514}" : "\u{1F4F2}"}</span>
    <div className="pushText">
      <strong>{state === "on" ? "Phone alerts are on" : "Get alerts on your phone"}</strong>
      <span className="muted">{state === "on" ? "Seat news, reminders and announcements come to this phone." :
        state === "ios" ? "On iPhone, first add this site to your Home Screen (Share \u2192 Add to Home Screen) and open Maatram from there: iOS only allows alerts for installed web apps." :
        state === "blocked" ? "Alerts are blocked for this site. Allow notifications in your browser's site settings, then come back." :
        "Know at once when you get a seat, need to confirm it, or there is news. Even when the app is closed."}</span>
      {err && <span className="formError">{err}</span>}
    </div>
    {state === "off" && <button type="button" className="joinBtn sm" disabled={busy} onClick={turnOn}>{busy ? "Turning on..." : "Turn on phone alerts"}</button>}
    {state === "on" && <button type="button" className="linkBtn" disabled={busy} onClick={turnOff}>Turn off</button>}
  </section>;
}

/* Announcements and seat messages pop up as soon as the student opens the app, so nobody misses them. */
const POPUP_TYPES = /ANNOUNCE|CONFIRM|DAY_BEFORE|SELECTED|WAITLIST|RELEASED|PROMOTED/;
const ANN_ART = {
  ann: <svg viewBox="0 0 48 48" width="42" height="42"><rect x="7" y="18" width="8" height="12" rx="2" className="aiFill"/><path d="M15 18L33 9V39L15 30Z" className="aiFill"/><path d="M13 30L16 39H20L18 30Z" className="aiFill"/><path d="M37 19Q40.5 24 37 29" className="aiWave"/><path d="M40.5 15Q47 24 40.5 33" className="aiWave w2"/></svg>,
  cal: <svg viewBox="0 0 48 48" width="42" height="42"><rect x="8" y="11" width="32" height="29" rx="5" className="aiFill"/><rect x="8" y="11" width="32" height="8" rx="4" className="aiTop"/><rect x="15" y="7" width="3.4" height="8" rx="1.7" className="aiFill"/><rect x="29.6" y="7" width="3.4" height="8" rx="1.7" className="aiFill"/><path d="M17 28.5L22 33.5L31.5 23.5" className="aiCheck"/></svg>,
  seat: <svg viewBox="0 0 48 48" width="42" height="42"><path d="M7 15H41V21A3.4 3.4 0 0 0 41 27.8V34H7V27.8A3.4 3.4 0 0 0 7 21Z" className="aiFill"/><path d="M30 16V33" className="aiDash"/><path d={starPath(19, 24.5, 5.5)} className="aiStar"/></svg>,
};
function AnnouncementPopup({ onOpenEvent }) {
  const [items, setItems] = useState([]); const [i, setI] = useState(0);
  useEffect(() => { api("/api/notifications").then(r => setItems((r.items || []).filter(n => !n.readAt && POPUP_TYPES.test(n.type || "")).slice(0, 5))).catch(() => {}); }, []);
  if (!items.length || i >= items.length) return null;
  const n = items[i];
  const done = () => { api(`/api/notifications/${n.id}/read`, { method: "POST" }).catch(() => {}); setI(i + 1); };
  const isAnn = /ANNOUNCE/.test(n.type);
  const [head, ...rest] = String(n.message).split(": ");
  return createPortal(<div className="annBack" role="dialog" aria-modal="true" aria-label="Announcement">
    <div className="annCard" key={n.id}>
      <div className="annIcon" aria-hidden="true"><span>{isAnn ? ANN_ART.ann : n.type === "DAY_BEFORE" ? ANN_ART.cal : ANN_ART.seat}</span><i/><i/><i/></div>
      <p className="annKicker">{isAnn ? "Announcement" : n.type === "DAY_BEFORE" ? "Reminder" : "About your seat"}{items.length > 1 ? ` · ${i + 1} of ${items.length}` : ""}</p>
      {isAnn && rest.length ? <><h3>{head}</h3><p className="annMsg">{rest.join(": ")}</p></> : <p className="annMsg big">{n.message}</p>}
      <small className="muted">{new Date(n.createdAt).toLocaleString([], { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" })}</small>
      <PhoneAlerts compact/>
      <div className="annBtns">{n.eventId && <button type="button" className="btn" onClick={() => { done(); onOpenEvent(n.eventId); }}>Open the event</button>}
        <button type="button" className="joinBtn" onClick={done}>{i + 1 < items.length ? "Got it · next" : "Got it"}</button></div>
    </div>
  </div>, document.body);
}

function StudentDashboard({me}) {
  const [profile,setProfile]=useState(null); const [contributions,setContributions]=useState([]);
  const [stats,setStats]=useState({submittedCount:0,verifiedCount:0,currentContributionUnlocked:false});
  const [celebrate,setCelebrate]=useState(false);
  const [notice,setNotice]=useState("");
  const [tab, sub, goTab] = useHashTab("profile", ["profile","contribution","events","availability","settings"]); const setTab = t => goTab(t);
  const [contacts,setContacts]=useState(null);
  const [loadState,setLoadState]=useState("loading");
  async function load() {
    try { const dashboard=await api("/api/student/dashboard"); setProfile(dashboard.profile); setStats(dashboard); setLoadState("ready"); }
    catch(err) {
      if (err.status===404) { setProfile(null); setLoadState("none"); }      // the server says: no profile yet -> show the form
      else if (err.status===401) { localStorage.removeItem("maatram_token"); window.location.href="/login"; }
      else setLoadState("error");                                            // network / server problem: never show the sign-up form
    }
    try { setContributions(await api("/api/student/contributions")); } catch {}
    try { setContacts(await api("/api/student/contacts")); } catch {}
  }
  useEffect(()=>{load();},[]);
  const celebKey = `maatram_celebrated_${me?.id||me?.email||""}`;
  useEffect(()=>{ if (profile && profile.status==="VERIFIED" && !localStorage.getItem(celebKey)) setCelebrate(true); },[profile]);
  if (loadState==="loading") return <section className="panel" style={{margin:24}}><p className="muted">Loading your profile...</p></section>;
  if (loadState==="error") return <section className="panel" style={{margin:24}}><p className="formError">Could not reach the server. Your details are safe.</p><button className="btn primary" onClick={()=>{setLoadState("loading");load();}}>Try again</button></section>;
  if (!profile) return <ProfileForm onCreated={load}/>;
  const NAV=[["profile","profile","Profile"],["contribution","contribution","Contribution"],["events","events","Volunteering"],["availability","availability","Availability"],["settings","settings","Settings"]]
    .filter(([k])=>!(k==="contribution" && profile.status==="VERIFIED"));   // once verified, contributions come from events
  return <div className="plannerLayout">
    {!celebrate && profile.status==="VERIFIED" && <AnnouncementPopup onOpenEvent={id => goTab("events", String(id))}/>}
    {celebrate && <Celebration name={(profile.name||"").split(" ")[0]} onDone={()=>{ localStorage.setItem(celebKey,"1"); setCelebrate(false); setTab("events"); window.scrollTo({top:0}); }}/>}
    <SideNav items={NAV} tab={tab} setTab={setTab} label="Student navigation"/>
    <div className="dashboardShell plannerContent">
    {tab==="settings" && <section className="panel settingsPanel">
      <p className="eyebrow">Settings</p><h2>Your details</h2>
      <AccountSettings profile={profile} me={me} onChanged={load}/>
      <DeleteAccount role="STUDENT"/>
      <button className="btn" type="button" onClick={()=>{localStorage.removeItem("maatram_token");window.location.href="/login";}}>Log out</button>
    </section>}
    {tab==="profile" && <section className="profileCard fancy">
      <header className="pcBanner">
        <div className="pcAvatar">{profile.name.split(" ").map(n=>n[0]).slice(0,2).join("").toUpperCase()}</div>
        <div className="pcWho">
          <h1>{profile.name}</h1>
          <p>{profile.college}</p>
          <div className="pcTags"><span className={`status ${profile.status.toLowerCase()}`}>{profile.status}</span>
            {profile.batchStart && profile.batchEnd && <span className="pcTag">Batch {profile.batchStart}-{profile.batchEnd}</span>}</div>
        </div>
        <div className="pcFloat" aria-hidden="true">
          <svg viewBox="0 0 206 120" className="coinArc">
            <defs>
              <radialGradient id="coinG" cx=".35" cy=".3" r=".8"><stop offset="0" stopColor="#fff6cf"/><stop offset=".45" stopColor="#ffd45a"/><stop offset="1" stopColor="#d48b00"/></radialGradient>
              <radialGradient id="coinGlow"><stop offset="0" stopColor="#ffd45a" stopOpacity=".5"/><stop offset="1" stopColor="#ffd45a" stopOpacity="0"/></radialGradient>
            </defs>
            <path d="M14 100C64 8 142 8 192 100" className="coinTrail"/>
            {[[26, 82, <path d="M0 6.4C-7 1.4-8-3.6-4.4-5.7C-2.4-6.8-.6-5.7 0-4C.6-5.7 2.4-6.8 4.4-5.7C8-3.6 7 1.4 0 6.4Z" className="coinIcon"/>],
              [80, 30, <g><path d="M0 7.5V-1.5" className="coinStem"/><path d="M0 1C-1.2-4.4-6-5.4-7.4-3.6C-6.4-.4-2.4 1 0 1Z" className="coinIcon"/><path d="M0-1.4C1-7 6-8.2 7.6-6.2C6.2-2.6 2.2-1.6 0-1.4Z" className="coinIcon"/></g>],
              [134, 28, <path d="M0-7.6L1.82-2.51L7.23-2.35L2.95.96L4.47 6.15L0 3.1L-4.47 6.15L-2.95.96L-7.23-2.35L-1.82-2.51Z" className="coinIcon"/>],
              [184, 80, <path d="M-5.6.4L-1.8 4.2L5.8-4.2" className="coinCheck"/>]].map(([x, y, icon], i) =>
              <g key={i} transform={`translate(${x} ${y})`}><g className={`coinBob b${i + 1}`}>
                <circle r="24" fill="url(#coinGlow)" className="coinGlow"/>
                <g className={`coinFlip f${i + 1}`}><circle r="17" fill="url(#coinG)"/><circle r="16.2" className="coinRim"/><circle r="12.8" className="coinRing"/>{icon}<path d="M-11-6Q-6-14 4-14" className="coinShine"/></g>
              </g></g>)}
          </svg>
        </div>
        <div className="gradCap" aria-hidden="true">
          <svg viewBox="0 0 120 90" width="120" height="90">
            <g className="capBody"><path d="M60 12 L112 32 L60 52 L8 32 Z" fill="#1c150a" stroke="#3a2d10" strokeWidth="1.5"/>
              <path d="M30 41 v18 c0 8 60 8 60 0 v-18 l-30 11 z" fill="#2a2214"/><path d="M30 44 c10 6 50 6 60 0" stroke="#e0a800" strokeWidth="3" fill="none"/></g>
            <g className="capTassel"><circle cx="60" cy="32" r="3" fill="#ffd45a"/><path d="M60 32 C 80 34 92 38 96 44 L96 64" stroke="#ffd45a" strokeWidth="2.5" fill="none" strokeLinecap="round"/><path d="M92 62 h8 l-1 12 h-6 z" fill="#ffd45a"/></g>
          </svg>
          <span className="capGlow"/>
          {Array.from({ length: 9 }).map((_, i) => <i key={i} className={`gc g${i}`}/>)}
          {Array.from({ length: 5 }).map((_, i) => <b key={i} className={`spark k${i}`}/>)}
        </div>
        {stats.isSpoc && <span className="spocBadge" title={`SPOC for ${(stats.spocFor||[]).join(", ")}`}>SPOC · {(stats.spocFor||[])[0]}{(stats.spocFor||[]).length>1?` +${stats.spocFor.length-1}`:""}</span>}
      </header>

      <div className="pcBody">
        <section className="pcSection">
          <h3>About</h3>
          <div className="pcGrid">
            <div><span>Degree</span><strong>{profile.degree}</strong></div>
            <div><span>Branch</span><strong>{profile.branch}</strong></div>
            <div><span>Email</span><strong>{me.email}</strong></div>
            {profile.phone && <div><span>Phone</span><strong>{profile.phone}</strong></div>}
            {contacts && contacts.memberSince && <div><span>Member since</span><strong>{new Date(contacts.memberSince).toLocaleDateString(undefined,{day:"numeric",month:"short",year:"numeric"})}</strong></div>}
            {contacts && contacts.verifiedOn && <div><span>Verified on</span><strong>{new Date(contacts.verifiedOn).toLocaleDateString(undefined,{day:"numeric",month:"short",year:"numeric"})}</strong></div>}

          </div>
        </section>

        <PhoneAlerts/>

        {contacts && (contacts.zone || contacts.anchor || contacts.zoneIncharge) && <section className="pcSection">
          <h3>Your Maatram team</h3>
          <div className="pcGrid">
            {contacts.zone && <div><span>Zone</span><strong>{contacts.zone}</strong></div>}
            {contacts.anchor && <TeamPerson role="Anchor" p={contacts.anchor}/>}
            {contacts.zoneIncharge && <TeamPerson role="Zone in-charge" p={contacts.zoneIncharge}/>}
          </div>
        </section>}

        <section className="pcSection">
          <h3>Contribution</h3>
          {(() => {
            const counts = stats.categoryCounts || {}; const work = stats.categoryWork || {};
            const shown = CATEGORIES.filter(([k]) => k !== "SPOC");
            const total = shown.reduce((a, [k]) => a + (counts[k] || 0), 0);
            return <>
              {(() => {
                const MILESTONES = [1, 5, 10, 25];
                const LEVELS = [[25, "Maatram Champion"], [10, "Changemaker"], [5, "Active volunteer"], [1, "Contributor"], [0, "Just getting started"]];
                const level = LEVELS.find(([min]) => total >= min)[1];
                const next = MILESTONES.find(m => total < m);
                const pct = next ? Math.min(100, Math.round(total * 100 / next)) : 100;
                const R = 54, C = 2 * Math.PI * R;
                return <div className="cHero">
                  <span className="cOrb o1" aria-hidden="true"/><span className="cOrb o2" aria-hidden="true"/>
                  <div className="cRing" role="img" aria-label={`${total} accepted contributions`}>
                    <svg viewBox="0 0 140 140" width="150" height="150">
                      <defs><linearGradient id="ringGrad" x1="0" y1="0" x2="1" y2="1"><stop offset="0%" stopColor="#ffd84d"/><stop offset="100%" stopColor="#ff9f1c"/></linearGradient></defs>
                      <circle cx="70" cy="70" r={R} className="ringTrack"/>
                      <circle cx="70" cy="70" r={R} className="ringFill" style={{ strokeDasharray: C, strokeDashoffset: C * (1 - pct / 100) }} transform="rotate(-90 70 70)"/>
                    </svg>
                    <div className="ringNum"><strong>{total}</strong><span>accepted</span></div>
                  </div>
                  <div className="cStory">
                    <span className="cLevel">{level}</span>
                    <h4>{total === 0 ? "Your journey starts here" : next ? `${next - total} more to reach the next milestone` : "You reached every milestone. Thank you!"}</h4>
                    <p>{total === 0 ? "Every contribution lights up this ring." : "Counted after your zone in-charge accepted them."}</p>
                    <ol className="cMiles">{MILESTONES.map(m => <li key={m} className={total >= m ? "done" : ""}><i>{total >= m ? "\u2713" : m}</i><span>{m}</span></li>)}</ol>
                  </div>
                </div>;
              })()}
              <div className="cGrid">
                {shown.map(([k, label]) => { const n = counts[k] || 0; const pct = total ? Math.round(n * 100 / total) : 0;
                  return <div className={`cCard c-${k.toLowerCase()} ${n ? "has" : ""}`} key={k}>
                    <div className="cIcon"><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[k]}/></svg></div>
                    <strong className="cNum"><CountUp value={work[k] || n}/></strong>
                    <span className="cLabel">{label}</span>
                    {n > 0 && <small className="cSub">{k === "PHYSICAL_VERIFICATION" || k === "TELE_VERIFICATION" ? "verifications done" : k === "PALM_SEED" ? "seeds / areas" : k === "SCHOOL_VISIT" ? "visits" : "done"} · {n} accepted</small>}
                    <div className="cBar" aria-hidden="true"><i style={{ width: pct + "%" }}/></div>
                  </div>; })}
              </div>
            </>;
          })()}
        </section>
      </div>
    </section>}
    {tab==="contribution" && profile.status!=="VERIFIED" && <div className="ctab">
      <header className="ctHead">
        <div><p className="ctKicker">Contribution</p><h2>Share what you have done</h2>
          <p>Go step by step: physical verification, tele-verification, palm seeds, school visits and anything else. Save each step, check everything, then submit once.</p></div>
        <div className="ctFlow" aria-hidden="true">
          <div className="cfTrack"><i className="cfTrail"/><i className="cfRunner"/></div>
          <span className="cfStep c1"><i>&#9998;</i>Fill each step</span>
          <span className="cfStep c2"><i>&#128737;</i>Anchor checks</span>
          <span className="cfStep c3"><i>&#9733;</i>Counted</span>
        </div>
      </header>
      {notice && <Notice text={notice} onClose={()=>setNotice("")}/>}
      {contributions.filter(c=>c.kind==="PREVIOUS").length===0
        ? <ContributionWizard draftKey={`maatram_contrib_draft_${me?.id||me?.email||""}`} onSubmitted={()=>{ load(); window.scrollTo({top:0,behavior:"smooth"}); }}/>
        : <>
          <SubmittedView profile={profile} contributions={contributions}/>
          <MySubmissions list={contributions.filter(c=>c.kind==="PREVIOUS")} onChanged={load}/>
        </>}
    </div>}
    {tab==="profile" && <OutsideVolunteering locked={profile.status!=="VERIFIED"} list={contributions.filter(c=>c.kind==="OUTSIDE")} onAdded={load}/>}
    {tab==="availability" && <StudentAvailability/>}
    {tab==="events" && (profile.status==="VERIFIED" ? <StudentEvents spocFor={stats.spocFor||[]} onSetAvailability={()=>setTab("availability")} openId={sub} onOpen={id=>goTab("events", String(id))} onBack={()=>goTab("events")}/> :
      <WaitingForVerification status={profile.status}/>)}
    
    </div>
  </div>;
}

const ICONS = {
  profile: "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8Zm-7 8a7 7 0 0 1 14 0",
  verify: "M9 12.5l2.2 2.2L15.5 10M12 3l7 3v5c0 4.5-3 8.2-7 10-4-1.8-7-5.5-7-10V6l7-3Z",
  students: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Zm-6.5 9a6.5 6.5 0 0 1 13 0M16 4.3a3.5 3.5 0 0 1 0 6.4M17.5 14.2A6.5 6.5 0 0 1 21.5 20",
  staff: "M12 3l2.4 4.9 5.4.8-3.9 3.8.9 5.4L12 15.3 7.2 17.9l.9-5.4L4.2 8.7l5.4-.8L12 3Z",
  events: "M4 7a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7Zm0 4h16M8 3v4m8-4v4",
  reports: "M4 20V10m6 10V4m6 16v-7m4 7H2",
  contribution: "M12 21s-7-4.4-9-9a5 5 0 0 1 9-3 5 5 0 0 1 9 3c-2 4.6-9 9-9 9Z",
  availability: "M8 3v3M16 3v3M4 9h16M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1Zm4 9.5 2 2 4-4",
  settings: "M12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6Zm7.4-2a1.6 1.6 0 0 0 .3 1.8l.1.1a2 2 0 1 1-2.8 2.8l-.1-.1a1.6 1.6 0 0 0-1.8-.3 1.6 1.6 0 0 0-1 1.5V19a2 2 0 1 1-4 0v-.1a1.6 1.6 0 0 0-1-1.5 1.6 1.6 0 0 0-1.8.3l-.1.1a2 2 0 1 1-2.8-2.8l.1-.1a1.6 1.6 0 0 0 .3-1.8 1.6 1.6 0 0 0-1.5-1H5a2 2 0 1 1 0-4h.1a1.6 1.6 0 0 0 1.5-1 1.6 1.6 0 0 0-.3-1.8l-.1-.1a2 2 0 1 1 2.8-2.8l.1.1a1.6 1.6 0 0 0 1.8.3h0a1.6 1.6 0 0 0 1-1.5V5a2 2 0 1 1 4 0v.1a1.6 1.6 0 0 0 1 1.5h0a1.6 1.6 0 0 0 1.8-.3l.1-.1a2 2 0 1 1 2.8 2.8l-.1.1a1.6 1.6 0 0 0-.3 1.8v0a1.6 1.6 0 0 0 1.5 1H19a2 2 0 1 1 0 4h-.1a1.6 1.6 0 0 0-1.5 1Z",
};
function Icon({ name }) {
  return <svg className="navSvg" viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" strokeWidth="1.7" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={ICONS[name]}/></svg>;
}
function SideNav({ items, tab, setTab, label }) {
  return <nav className="sideNav" aria-label={label}>
    {items.map(([k, icon, text]) => <button key={k} type="button" className={`sideNavItem ${tab === k ? "active" : ""}`} onClick={() => setTab(k)} aria-current={tab === k ? "page" : undefined}>
      <span className="sideNavIcon"><Icon name={icon}/></span><span>{text}</span></button>)}
  </nav>;
}

const ROLE_LABEL = { MODERATOR: "Moderator", ANCHOR: "Anchor", ZONE_INCHARGE: "Zone in-charge", SITE_INCHARGE: "Site in-charge" };

function Badge({ tone = "neutral", children }) { return <span className={`badge ${tone}`}>{children}</span>; }

function StaffAdmin() {
  const blank = { role: "ANCHOR", college: "", zone: "", email: "", password: "" };
  const [form, setForm] = useState(blank); const [emailTouched, setEmailTouched] = useState(false);
  const [notice, setNotice] = useState("");
  const [list, setList] = useState(null); const [q, setQ] = useState(""); const [editId, setEditId] = useState(null); const [ef, setEf] = useState({});
  const load = () => api("/api/office/staff").then(setList).catch(e => { setNotice(e.message); setList([]); });
  useEffect(() => { load(); }, []);
  const slug = v => v.toLowerCase().replace(/[^a-z0-9]+/g, "");
  function set(k, v) {
    const f = { ...form, [k]: v };
    if (!emailTouched) { const base = f.role === "ANCHOR" ? slug(f.college) : f.role === "ZONE_INCHARGE" ? slug(f.zone) : ""; f.email = base ? `${base}@maatram.org` : ""; }
    setForm(f);
  }
  async function create(e) {
    e.preventDefault(); setNotice("");
    try {
      await api("/api/office/staff", { method: "POST", body: JSON.stringify(form) });
      setNotice(`Created. Share these sign-in details: ${form.email} / the password you set.`);
      setForm({ ...blank, role: form.role }); setEmailTouched(false); load();
    } catch (err) { setNotice(err.message); }
  }
  async function save(o) {
    try { await api(`/api/office/staff/${o.id}`, { method: "PUT", body: JSON.stringify(ef) }); showTick("Saved"); setEditId(null); load(); }
    catch (err) { setNotice(err.message); }
  }
  async function remove(o) {
    const t = await askText(`Delete ${o.name || o.email}? Their sign-in stops working and their name and phone are removed. Type DELETE to confirm.`, { title: "Delete account", placeholder: "DELETE", confirmText: "Delete", danger: true });
    if (t !== "DELETE") { if (t) setNotice("Type DELETE in capitals to delete."); return; }
    try { await api(`/api/office/staff/${o.id}/delete`, { method: "POST", body: JSON.stringify({ confirm: "DELETE" }) }); showTick("Account deleted"); load(); }
    catch (err) { setNotice(err.message); }
  }
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const shown = (list || []).filter(o => words.every(w => [o.name, o.email, o.college, o.zone, ROLE_LABEL[o.role] || o.role].join(" ").toLowerCase().includes(w)));
  return <>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <PageHead kicker="Officials" title="Your team" sub="Add, correct or remove anchors, zone in-charges and moderators."/>
    <section className="panel"><h3 className="secTitle">All officials <span className="countPill">{(list || []).length}</span></h3>
      <input className="search" placeholder="Search name, email, college or zone" value={q} onChange={e => setQ(e.target.value)} style={{ marginBottom: 12 }}/>
      {list === null ? <Skeleton/> : <ul className="staffList">{shown.map(o => <li key={o.id}>
        {editId === o.id ? <div className="manage" style={{ width: "100%" }}>
          <div className="formGrid">
            <label>Login email<input value={ef.email} onChange={e => setEf({ ...ef, email: e.target.value })}/></label>
            <label>Name<input value={ef.name} onChange={e => setEf({ ...ef, name: e.target.value })}/></label>
            <label>Phone<input value={ef.phone} onChange={e => setEf({ ...ef, phone: e.target.value })}/></label>
            {o.role === "ANCHOR" && <label>College<input value={ef.college} onChange={e => setEf({ ...ef, college: e.target.value })}/></label>}
            {o.role === "ZONE_INCHARGE" && <label>Zone<input value={ef.zone} onChange={e => setEf({ ...ef, zone: e.target.value })}/></label>}
          </div>
          <div className="reasonBtns" style={{ justifyContent: "flex-start" }}><button type="button" className="btn primary sm" onClick={() => save(o)}>Save</button><button type="button" className="btn sm" onClick={() => setEditId(null)}>Cancel</button></div>
        </div> : <>
          <span className="grow"><b>{o.name || o.email}</b><br/><small className="muted">{ROLE_LABEL[o.role] || o.role} · {o.college || o.zone || "All colleges"} · {o.email}{o.phone ? ` · ${o.phone}` : ""}{o.active ? "" : " · disabled"}</small></span>
          <span className="qActions"><button type="button" className="btn sm" onClick={() => { setEditId(o.id); setEf({ email: o.email || "", name: o.name || "", phone: o.phone || "", college: o.college || "", zone: o.zone || "" }); }}>Edit</button>
            {o.role !== "MODERATOR" && <button type="button" className="btn sm danger" onClick={() => remove(o)}>Delete</button>}</span></>}
      </li>)}</ul>}
    </section>
    <section className="panel"><h3 className="secTitle">New official</h3>
      <p className="muted">They sign in on the same officials page. Each college has one anchor and each zone has one in-charge.</p>
      <form onSubmit={create} className="formGrid">
        <label>Role<select value={form.role} onChange={e => set("role", e.target.value)}><option value="ANCHOR">Anchor</option><option value="ZONE_INCHARGE">Zone in-charge</option><option value="MODERATOR">Moderator</option></select></label>
        {form.role === "ANCHOR" && <label>College<input value={form.college} onChange={e => set("college", e.target.value)} placeholder="e.g. Vels Engineering College"/></label>}
        {form.role === "ZONE_INCHARGE" && <label>Zone<input value={form.zone} onChange={e => set("zone", e.target.value)} placeholder="e.g. Zone 1"/></label>}
        <label>Login email<input value={form.email} onChange={e => { setEmailTouched(true); setForm({ ...form, email: e.target.value }); }} placeholder="Filled from the name; you can change it"/></label>
        <label>Password<input type="text" value={form.password} onChange={e => setForm({ ...form, password: e.target.value })} placeholder="At least 8 characters"/></label>
        <div><button className="btn primary" type="submit">Create account</button></div>
      </form>
    </section>
  </>;
}

function ChangePassword() {
  const [f, setF] = useState({ current: "", password: "", again: "" }); const [msg, setMsg] = useState(""); const [ok, setOk] = useState(false);
  async function submit(e) {
    e.preventDefault(); setMsg(""); setOk(false);
    if (f.password !== f.again) { setMsg("New passwords do not match."); return; }
    try { await api("/api/me/password", { method: "POST", body: JSON.stringify({ current: f.current, password: f.password }) }); setOk(true); setMsg("Password changed."); setF({ current: "", password: "", again: "" }); }
    catch (err) { setMsg(err.message); }
  }
  return <form onSubmit={submit} className="formGrid">
    <label>Current password<input type="password" value={f.current} onChange={e => setF({ ...f, current: e.target.value })} autoComplete="current-password"/></label>
    <label>New password<input type="password" value={f.password} onChange={e => setF({ ...f, password: e.target.value })} autoComplete="new-password"/></label>
    <label>Re-enter new password<input type="password" value={f.again} onChange={e => setF({ ...f, again: e.target.value })} autoComplete="new-password"/></label>
    <div><button className="btn primary" type="submit">Change password</button>{msg && <p className={ok ? "formSuccess" : "formError"}>{msg}</p>}</div>
  </form>;
}

function useOfficialProfile() {
  const [p, setP] = useState(null);
  const load = () => api("/api/me/official-profile").then(setP).catch(() => setP({ saved: false }));
  useEffect(() => { load(); }, []);
  return [p, setP, load];
}


function ModeratorProfile({ goTo }) {
  const [p] = useOfficialProfile();
  if (!p) return <section className="panel"><p className="muted">Loading...</p></section>;
  if (!p.saved) return <section className="panel emptyProfile">
    <div className="epArt" aria-hidden="true">&#128100;</div>
    <h2>Moderator</h2>
    <p className="muted">Your profile is empty. Add your name and details to make this page yours.</p>
    <button className="btn primary" onClick={() => goTo("settings")}>Add my details</button>
  </section>;
  const initials = p.name.split(" ").map(n => n[0]).slice(0, 2).join("").toUpperCase();
  const g = p.glance || {};
  const since = p.memberSince ? new Date(p.memberSince).toLocaleDateString(undefined, { month: "long", year: "numeric" }) : "";
  const job = [p.jobTitle, p.company].filter(Boolean).join(" at ");
  const tiles = [["Events organised", p.eventsOrganised], ["Students", g.students], ["Waiting for verification", g.waiting], ["Colleges", g.colleges]];
  return <section className="profileCard fancy modProfile">
    <header className="pcBanner">
      <div className="pcAvatar">{initials}</div>
      <div className="pcWho">
        <h1>{p.name}</h1>
        <p>{job || "Maatram Foundation"}</p>
        <div className="pcTags"><span className="pcTag gold">Moderator</span>{since && <span className="pcTag">Member since {since}</span>}</div>
      </div>
    </header>
    <div className="pcBody">
      <section className="pcSection"><h3>About</h3>
        <div className="pcGrid">
          <div><span>College studied</span><strong>{p.college}</strong></div>
          <div><span>Degree</span><strong>{p.degree}</strong></div>
          <div><span>Course</span><strong>{p.course}</strong></div>
          {job && <div><span>Current job</span><strong>{job}</strong></div>}
          <div><span>Email</span><strong>{p.email}</strong></div>
          <div><span>Role at Maatram</span><strong>Moderator · full access</strong></div>
        </div>
      </section>

      <section className="pcSection"><h3>Maatram at a glance</h3>
        <div className="glanceGrid">{tiles.map(([l, v]) => <div className="glanceTile" key={l}><strong>{v ?? 0}</strong><span>{l}</span></div>)}</div>
        {g.waiting > 0 && <p className="glanceNote">{g.waiting} student{g.waiting === 1 ? " is" : "s are"} waiting for their anchor to verify them.</p>}
      </section>

      <section className="pcSection"><h3>Quick actions</h3>
        <div className="quickRow">
          <button type="button" className="quick" onClick={() => goTo("events")}><b>+</b><span>Create an event</span></button>
          <button type="button" className="quick" onClick={() => goTo("staff")}><b>+</b><span>Add an official</span></button>
          <button type="button" className="quick" onClick={() => goTo("students")}><b>&#8981;</b><span>Find a student</span></button>
          <button type="button" className="quick" onClick={() => goTo("reports")}><b>&#9638;</b><span>View reports</span></button>
        </div>
      </section>

    </div>
  </section>;
}

function EditOfficialProfile() {
  const [p, setP] = useOfficialProfile();
  const [f, setF] = useState({ name: "", college: "", degree: "", course: "", jobTitle: "", company: "" });
  const [msg, setMsg] = useState(""); const [ok, setOk] = useState(false);
  useEffect(() => { if (p && p.saved) setF({ name: p.name, college: p.college, degree: p.degree, course: p.course, jobTitle: p.jobTitle || "", company: p.company || "" }); }, [p]);
  async function save(e) {
    e.preventDefault(); setMsg(""); setOk(false);
    try { setP(await api("/api/me/official-profile", { method: "PUT", body: JSON.stringify(f) })); setOk(true); setMsg("Profile saved. It now shows on your Profile page."); }
    catch (err) { setMsg(err.message); }
  }
  const field = (k, label, ph) => <label>{label}<input value={f[k]} onChange={e => setF({ ...f, [k]: e.target.value })} placeholder={ph}/></label>;
  return <form onSubmit={save} className="formGrid">
    {field("name", "Your name")}{field("college", "College you studied in")}{field("degree", "Degree", "e.g. B.E, B.Sc")}
    {field("course", "Course", "e.g. Computer Science")}{field("jobTitle", "Job role (optional)", "e.g. Full Stack Developer")}{field("company", "Company (optional)", "Where you work")}
    <div><button className="btn primary" type="submit">Save profile</button>
      {p && p.saved && <button type="button" className="btn" onClick={async () => { try { setP(await api("/api/me/official-profile", { method: "DELETE" })); setF({ name: "", college: "", degree: "", course: "", jobTitle: "", company: "" }); setOk(true); setMsg("Profile cleared."); } catch (err) { setMsg(err.message); } }}>Clear profile</button>}
      {msg && <p className={ok ? "formSuccess" : "formError"}>{msg}</p>}</div>
  </form>;
}

/* Anchors, zone in-charges and the office send a message; every student they look after gets a pop-up and a phone alert. */
function OfficeMessages({ me }) {
  const [text, setText] = useState(""); const [busy, setBusy] = useState(false); const [notice, setNotice] = useState(""); const [sent, setSent] = useState(null);
  const load = () => api("/api/office/messages").then(setSent).catch(() => setSent([]));
  useEffect(() => { load(); }, []);
  const who = me.role === "ANCHOR" ? `students of ${me.college}` : me.role === "ZONE_INCHARGE" ? `students of ${me.zone}` : "all students";
  async function send() {
    if (!text.trim()) { setNotice("Write a message first."); return; }
    if (!(await askConfirm(`Send this to all ${who}? They get a pop-up in the app and a phone alert if alerts are on.`, { title: "Send message", confirmText: "Send" }))) return;
    setBusy(true); setNotice("");
    try { const r = await api("/api/office/messages", { method: "POST", body: JSON.stringify({ text: text.trim() }) }); showTick(`Sent to ${r.sent} students`); setText(""); load(); }
    catch (e) { setNotice(e.message); } finally { setBusy(false); }
  }
  return <>
    <PageHead art="people" kicker="Messages" title="Message your students" sub={`Goes to ${who}: a pop-up when they open the app, and a phone notification.`}/>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <section className="panel msgCompose">
      <textarea rows={4} maxLength={800} value={text} onChange={e => setText(e.target.value)} placeholder="Example: Tomorrow's palm seed drive starts at 8 AM at the lake gate. Bring water and a cap." aria-label="Message"/>
      <div className="msgBar"><small className="muted">{text.length}/800</small><button type="button" className="joinBtn" disabled={busy || !text.trim()} onClick={send}>{busy ? "Sending..." : "Send to students"}</button></div>
    </section>
    <section className="panel"><h3 className="secTitle">Sent <span className="countPill">{(sent || []).length}</span></h3>
      {sent === null ? <Skeleton/> : sent.length === 0 ? <p className="muted">No messages yet.</p> :
        <ul className="msgList">{sent.map(m => <li key={m.id}><p>{m.text}</p><small className="muted">{new Date(m.sentAt).toLocaleString([], { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" })} · {m.audience} · {m.recipients} students</small></li>)}</ul>}
    </section>
  </>;
}

/* Students with a seat fill what they did, near the end of the volunteering. The form closes once it is completed. */
function VolunteeringDetails({ ev }) {
  const [r, setR] = useState(null); const [f, setF] = useState({ text: "", count: "", link: "" }); const [busy, setBusy] = useState(false); const [err, setErr] = useState(""); const [editing, setEditing] = useState(false);
  useEffect(() => { api(`/api/student/events/${ev.id}/report`).then(x => { setR(x); if (x.filled) setF({ text: x.text || "", count: x.count ?? "", link: x.link || "" }); }).catch(() => setR({ filled: false })); }, [ev.id]);
  if (!r) return null;
  const open = ev.status === "ALLOCATED" || ev.status === "ONGOING";
  if (!open) return <div className={`detailsCard ${r.filled ? "done" : "missing"}`}><b>{r.filled ? "✓ Volunteering details filled" : "Volunteering details: not filled"}</b>{r.filled && <p>{r.text}</p>}</div>;
  async function save() {
    if (!f.text.trim()) { setErr("Write what you did."); return; }
    if (f.link.trim() && !/^https:\/\//i.test(f.link.trim())) { setErr("The photos link must start with https://"); return; }
    setBusy(true); setErr("");
    try { const x = await api(`/api/student/events/${ev.id}/report`, { method: "POST", body: JSON.stringify({ text: f.text.trim(), count: f.count === "" ? null : Number(f.count), link: f.link.trim() || null }) }); setR(x); setEditing(false); showTick("Details saved"); }
    catch (e) { setErr(e.message); } finally { setBusy(false); }
  }
  if (r.filled && !editing) return <div className="detailsCard done"><b>&#10003; Volunteering details filled</b><p>{r.text}</p>{r.count != null && <small>Count: {r.count}</small>}
    <button type="button" className="linkBtn" onClick={() => setEditing(true)}>Change</button></div>;
  return <div className="detailsCard"><b>Volunteering details</b><p className="muted">Fill this at the end of the volunteering. You can change it until it is closed.</p>
    <label>What did you do?<textarea rows={3} value={f.text} onChange={e => setF({ ...f, text: e.target.value })} maxLength={2000}/></label>
    <div className="detailsRow"><label>How many? <small>(homes, calls, seeds...)</small><input type="number" min="0" value={f.count} onChange={e => setF({ ...f, count: e.target.value })}/></label>
      <label>Photos link <small>(optional)</small><input type="url" value={f.link} onChange={e => setF({ ...f, link: e.target.value })} placeholder="https://drive.google.com/..."/></label></div>
    {err && <p className="formError">{err}</p>}
    <button type="button" className="joinBtn" disabled={busy} onClick={save}>{busy ? "Saving..." : "Save details"}</button></div>;
}

/* The zone in-charge chooses who gets seats first: an equal chance for everyone, or the most experienced students. */
function SeatPriority({ ev, onSaved, say }) {
  const [busy, setBusy] = useState(false);
  const mode = ev.priority === "MORE_POINTS" ? "MORE_POINTS" : "EQUAL";
  async function pick(m) {
    if (m === mode || busy) return;
    setBusy(true);
    try {
      await api(`/api/office/events/${ev.id}/priority`, { method: "POST", body: JSON.stringify({ mode: m }) });
      showTick(m === "EQUAL" ? "Equal chance" : "More points first");
      if (ev.status === "ALLOCATED") say("Saved. Press Re-run allocation to give the seats again in the new order.");
      onSaved();
    } catch (e) { say(e.message); } finally { setBusy(false); }
  }
  return <div className="seatPrio" role="radiogroup" aria-label="Who gets seats first">
    <span className="seatPrioLabel">Who gets seats first</span>
    <button type="button" role="radio" aria-checked={mode === "EQUAL"} className={mode === "EQUAL" ? "on" : ""} disabled={busy} onClick={() => pick("EQUAL")}>
      <b>&#9878; Equal chance</b><small>a turn for everyone, volunteers earn it faster</small></button>
    <button type="button" role="radio" aria-checked={mode === "MORE_POINTS"} className={mode === "MORE_POINTS" ? "on" : ""} disabled={busy} onClick={() => pick("MORE_POINTS")}>
      <b>&#11088; More points first</b><small>experienced students first</small></button>
  </div>;
}

/* After a volunteering is completed: who had a seat, who came, and what each one wrote in their volunteering details. */
function EventHistory({ ev, onClose }) {
  const [rows, setRows] = useState(null); const [err, setErr] = useState(""); const [q, setQ] = useState("");
  useEffect(() => { api(`/api/staff/events/${ev.id}/attendance`).then(setRows).catch(e => setErr(e.message)); }, [ev.id]);
  const seated = (rows || []).filter(r => r.selected);
  const filled = seated.filter(r => r.details && r.details.filled).length;
  const present = (rows || []).filter(r => r.status === "PRESENT").length;
  const word = q.trim().toLowerCase();
  const shown = (rows || []).filter(r => !word || [r.name, r.email, r.details && r.details.text].join(" ").toLowerCase().includes(word));
  const state = r => r.status === "PRESENT" ? ["att-present", "Present"] : r.status === "ABSENT" ? ["att-absent", "Absent"] : ["att-none", "Not marked"];
  return <div className="evPanel histPanel">
    <div className="panelTop"><strong>History</strong><button type="button" className="panelClose" onClick={onClose}>Close &#10005;</button></div>
    {err ? <p className="formError">{err}</p> : rows === null ? <Skeleton/> : <>
      <div className="histStats"><span><b>{seated.length}</b> had a seat</span><span><b>{present}</b> present</span><span><b>{filled}</b> filled details</span><span><b>{seated.length - filled}</b> not filled</span></div>
      {rows.length > 4 && <input className="search" placeholder="Search name or what they did" value={q} onChange={e => setQ(e.target.value)}/>}
      {shown.length === 0 ? <p className="muted">Nobody here.</p> : <ul className="histList">{shown.map(r => {
        const [cls, label] = state(r); const d = r.details || {};
        return <li key={r.email}>
          <div className="histTop"><b>{r.name || r.email}</b>{!r.selected && <small className="muted"> · walk-in</small>}<span className={`evPill ${cls}`}>{label}</span></div>
          {r.selected && (d.filled
            ? <div className="histDetails"><p>{d.text}</p><small className="muted">{d.count != null ? `Count: ${d.count} · ` : ""}{d.at ? `Filled ${new Date(d.at).toLocaleString([], { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" })}` : ""}{safeUrl(d.link) ? <> · <a href={d.link} target="_blank" rel="noopener noreferrer">Photos</a></> : null}</small></div>
            : <p className="histMissing">Volunteering details: not filled</p>)}
        </li>; })}</ul>}
    </>}
  </div>;
}

function OfficeDashboard({ me }) {
  const NAVS = {
    MODERATOR: [["profile", "profile", "Profile"], ["students", "students", "Students"], ["staff", "staff", "Officials"], ["events", "events", "Volunteering"], ["reports", "reports", "Reports"], ["messages", "events", "Messages"], ["settings", "settings", "Settings"]],
    ANCHOR: [["profile", "profile", "Home"], ["verification", "verify", "Verification"], ["students", "students", "Students"], ["messages", "events", "Messages"], ["settings", "settings", "Settings"]],
    ZONE_INCHARGE: [["profile", "profile", "Home"], ["events", "events", "Volunteering"], ["attendance", "verify", "Attendance"], ["verification", "verify", "Verification"], ["students", "students", "Students"], ["messages", "events", "Messages"], ["settings", "settings", "Settings"]],
  };
  const items = NAVS[me.role] || [["profile", "profile", "Profile"], ["settings", "settings", "Settings"]];
  const [tab, , goTab] = useHashTab("profile", ["profile", "students", "staff", "events", "reports", "settings", "verification", "attendance", "messages"]);
  const setTab = t => goTab(t);
  return <div className="plannerLayout">
    <SideNav items={items} tab={tab} setTab={setTab} label="Official navigation"/>
    <div className="plannerContent stackGap">
      {tab === "profile" && (me.role === "MODERATOR" ? <ModeratorProfile goTo={setTab}/> : <OfficeHome me={me} goTo={setTab}/>)}
      {tab === "verification" && (me.role === "ANCHOR" || me.role === "ZONE_INCHARGE") && <ReviewQueue me={me}/>}
      {tab === "students" && <StudentDirectory me={me}/>}
      {tab === "attendance" && <ZoneAttendance me={me}/>}
      {tab === "messages" && <OfficeMessages me={me}/>}
      {tab === "staff" && me.role === "MODERATOR" && <StaffAdmin/>}
      {tab === "reports" && me.role === "MODERATOR" && <Reports/>}
      {tab === "events" && (me.role === "MODERATOR" || me.role === "ZONE_INCHARGE") && <OfficeEvents me={me}/>}
      {tab === "settings" && <section className="panel"><p className="eyebrow">Settings</p><h2>Account</h2>
        <div className="kv"><div><span>Email</span><strong>{me.email}</strong></div><div><span>Role</span><strong>{ROLE_LABEL[me.role] || me.role}</strong></div></div>
        {me.role === "MODERATOR" && <><h3 className="subhead">Edit profile</h3><EditOfficialProfile/></>}
        {me.role !== "MODERATOR" && <MyContact/>}
        <h3 className="subhead">Change password</h3><ChangePassword/>
        <DeleteAccount role={me.role}/>
        <button className="btn" type="button" onClick={() => { localStorage.removeItem("maatram_token"); window.location.href = "/admin"; }}>Log out</button></section>}
    </div>
  </div>;
}

function Dashboard() {
  const navigate=useNavigate(); const [me,setMe]=useState(null); const [error,setError]=useState("");
  function logout(){localStorage.removeItem("maatram_token");navigate(loginPath(),{replace:true});}
  function load(){
    if(!localStorage.getItem("maatram_token")){logout();return;}          // not signed in: no need to ask the server
    setError("");
    api("/api/me").then(m=>{
      if(!isDemoEmail(m.email)) localStorage.setItem("maatram_portal",m.role==="STUDENT"?"STUDENT":"ADMIN");
      setMe(m);
    }).catch(err=>{
      if(err.status===401 || err.status===403) logout();                  // the server says this sign-in is no longer good
      else setError(err.message);                                         // the server is slow or away: keep the sign-in
    });
  }
  useEffect(load,[]);
  if(error && !me)return <main className="auth"><div className="card"><p>{error}</p><p className="muted">You are still signed in.</p><button onClick={load}>Try again</button> <button className="linkBtn" onClick={logout}>Log out</button></div></main>;
  if(!me)return <main className="auth"><p>Loading...</p></main>;
  const office=["MODERATOR","ANCHOR","ZONE_INCHARGE","SITE_INCHARGE"].includes(me.role);
  return <main>
    {isDemoEmail(me.email) && <div className="demoBanner"><span><b>Demo mode</b> · look around freely, nothing is saved</span><button type="button" onClick={logout}>Leave demo</button></div>}
    {!office && <header className="plannerHeader studentBar"><h1 title="Home" onClick={()=>window.location.assign("/")}><img src={logo} alt="Maatram Foundation"/><span>Student planner</span></h1><GrowStory/><div className="headerRight"><Bell/><button className="plannerLogout" onClick={logout}>Logout</button></div></header>}
    {office && <header className="plannerHeader studentBar"><h1 role="link" tabIndex={0} title="Home" onClick={()=>window.location.assign("/")} onKeyDown={e=>e.key==="Enter"&&window.location.assign("/")}><img src={logo} alt="Maatram Foundation"/><span>Maatram Official</span></h1><div className="headerRight"><Bell/><button className="plannerLogout" onClick={logout}>Logout</button></div></header>}
    {office?<OfficeDashboard me={me}/>:<StudentDashboard me={me}/>}
  </main>;
}

function App() {
  return <BrowserRouter><DialogHost/><TickHost/><Routes>
    <Route path="/login" element={<AuthPage portal="STUDENT"/>}/>
    <Route path="/admin" element={<AuthPage portal="ADMIN"/>}/>
    <Route path="/" element={<Dashboard/>}/>
    <Route path="*" element={<Navigate to="/login" replace/>}/>
  </Routes></BrowserRouter>;
}

createRoot(document.getElementById("root")).render(<App/>);
