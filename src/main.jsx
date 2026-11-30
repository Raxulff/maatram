import React, { useEffect, useRef, useState } from "react";
import { createRoot } from "react-dom/client";
import { BrowserRouter, Routes, Route, Navigate, useNavigate } from "react-router-dom";
import QRCode from "qrcode";
import "@fontsource-variable/plus-jakarta-sans";
import "@fontsource-variable/fraunces";
import logo from "./assets/maatram-logo.png";
import "./styles.css";

const API = import.meta.env.VITE_API_URL || "";
async function api(path, options = {}) {
  const token = localStorage.getItem("maatram_token");
  let response;
  try {
    response = await fetch(API + path, {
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
      if (!window.location.pathname.startsWith("/login") && !window.location.pathname.startsWith("/admin")) window.location.href = "/login";
    }
    throw error;
  }
  return data;
}

function GoogleButton({ onToken, onError }) {
  const ref = React.useRef(null);
  const [clientId, setClientId] = useState(import.meta.env.VITE_GOOGLE_CLIENT_ID || null);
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
  if (clientId === null) return null;
  if (!clientId) return <div className="gmailBox">
    <button type="button" className="gmailButton" disabled>Choose Gmail</button>
    <small>Google sign-in is not configured yet (set GOOGLE_CLIENT_ID on the API).</small>
  </div>;
  return <div className="gmailBox"><div ref={ref}/></div>;
}

function AuthPage({ portal }) {
  const navigate = useNavigate();
  const isAdmin = portal === "ADMIN";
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
function ProfileForm({ onCreated }) {
  const [form, setForm] = useState({ name: "", degree: "", branch: "", college: "", batchStart: "", batchEnd: "", phone: "" });
  const [colleges, setColleges] = useState([]);
  useEffect(() => { api("/api/colleges").then(setColleges).catch(() => {}); }, []);
  const [notice, setNotice] = useState(""); const [saving, setSaving] = useState(false);
  const change = e => setForm({ ...form, [e.target.name]: e.target.value });
  async function submit(e) {
    e.preventDefault(); setNotice("");
    for (const k of ["name", "degree", "branch", "college"]) if (!form[k].trim()) { setNotice("Please fill in every field."); return; }
    if (!/^\+?[0-9]{10,13}$/.test(form.phone.replace(/[\s-]/g, ""))) { setNotice("Enter a valid 10-digit phone number."); return; }
    const bs = Number(form.batchStart), be = Number(form.batchEnd);
    if (!Number.isInteger(bs) || !Number.isInteger(be) || bs < 1990 || be <= bs || be - bs > 8) { setNotice("Enter your batch years, for example 2024 to 2028."); return; }
    setSaving(true);
    try {
      await api("/api/student/profile", { method: "POST", body: JSON.stringify({
        name: form.name.trim(), degree: form.degree.trim(), branch: form.branch.trim(), college: form.college.trim(),
        batchStart: bs, batchEnd: be, phone: form.phone.replace(/[\s-]/g, "") }) });
      onCreated();
    } catch (err) { setNotice(err.message); } finally { setSaving(false); }
  }
  return <form className="onboardForm" onSubmit={submit} noValidate>
    <div className="onboardGrid">
      <div className="field"><label htmlFor="ob-name">Enter your name</label><input id="ob-name" name="name" value={form.name} onChange={change} autoComplete="name"/></div>
      <div className="field"><label htmlFor="ob-degree">Enter Degree</label><input id="ob-degree" name="degree" value={form.degree} onChange={change} placeholder="e.g. BE, B.Sc"/></div>
      <div className="field"><label htmlFor="ob-branch">Branch</label><input id="ob-branch" name="branch" value={form.branch} onChange={change} placeholder="e.g. CSE"/></div>
      <div className="field"><label htmlFor="ob-college">College</label>
        {colleges.length > 0
          ? <select id="ob-college" name="college" value={form.college} onChange={change}><option value="">Select your college</option>
              {form.college && !colleges.some(c => c.name === form.college) && <option value={form.college}>{form.college}</option>}
              {colleges.map(c => <option key={c.id} value={c.name}>{c.name}</option>)}</select>
          : <input id="ob-college" name="college" value={form.college} onChange={change}/>}</div>
      <div className="field"><label htmlFor="ob-phone">Phone number</label><input id="ob-phone" name="phone" type="tel" inputMode="tel" placeholder="10-digit mobile number" value={form.phone} onChange={change}/></div>
      <div className="field"><label htmlFor="ob-bs">Batch (from - to)</label>
        <div className="batchRow"><input id="ob-bs" name="batchStart" type="number" inputMode="numeric" placeholder="2024" value={form.batchStart} onChange={change}/><span>to</span><input id="ob-be" name="batchEnd" type="number" inputMode="numeric" placeholder="2028" aria-label="Batch end year" value={form.batchEnd} onChange={change}/></div></div>
    </div>
    {notice && <p className="formError">{notice}</p>}
    <button className="primaryButton" disabled={saving}>{saving ? "Saving..." : "Submit"}</button>
    <p className="onboardHint">This form is shown once and cannot be changed later, so check your details. Your college anchor will verify them before events open for you.</p>
  </form>;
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
    {img ? <><img src={img} alt="Attendance QR code" width="220" height="220"/><small>Show this to the SPOC. It refreshes every 20 seconds.</small></> : <small>{msg || "Loading..."}</small>}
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
function PageHead({ kicker, title, sub, children }) {
  return <header className="pageHead">
    <div className="phText"><p className="phKicker">{kicker}</p><h2>{title}</h2>{sub && <p className="phSub">{sub}</p>}</div>
    {children && <div className="phSide">{children}</div>}
  </header>;
}
function Kpi({ label, value, hint, tone = "", onClick }) {
  const Tag = onClick ? "button" : "div";
  return <Tag type={onClick ? "button" : undefined} className={`kpi ${tone} ${onClick ? "click" : ""}`} onClick={onClick}>
    <strong>{value ?? 0}</strong><span>{label}</span>{hint && <small>{hint}</small>}{onClick && <i className="kpiGo" aria-hidden="true">&rarr;</i>}
  </Tag>;
}
function Skeleton({ rows = 3 }) {
  return <div className="skel" aria-busy="true" aria-label="Loading">{Array.from({ length: rows }).map((_, i) => <div key={i} className="skelRow"><span/><span/><span/></div>)}</div>;
}
const pct = (a, b) => b ? Math.round(a * 100 / b) : 0;

/* ---------- anchor / zone in-charge home ---------- */
function OfficeHome({ me, goTo }) {
  const [h, setH] = useState(null);
  useEffect(() => { api("/api/office/home").then(setH).catch(() => setH({ contacts: [], colleges: [] })); }, []);
  const isAnchor = me.role === "ANCHOR";
  if (!h) return <section className="panel"><Skeleton rows={4}/></section>;
  return <>
    <PageHead kicker={isAnchor ? "Anchor" : "Zone in-charge"} title={isAnchor ? me.college : h.zone || me.zone}
      sub={isAnchor ? `${h.zone || "No zone yet"} · you verify the students of this college` : `${(h.colleges || []).length} colleges · you accept the contributions of this zone`}>
      <span className="roleSeal">{isAnchor ? "Anchor" : "Zone in-charge"}</span>
    </PageHead>
    <div className="kpiRow">
      {isAnchor
        ? <Kpi tone="gold" label="Students to verify" value={h.pendingProfiles} hint="Open your queue" onClick={() => goTo("verification")}/>
        : <Kpi tone="gold" label="Contributions to review" value={h.pendingContributions} hint="Open your queue" onClick={() => goTo("verification")}/>}
      <Kpi label="Students" value={h.students}/>
      <Kpi label="Verified" value={h.verified} hint={`${pct(h.verified, h.students)}% of students`}/>
      <Kpi label="Shared availability" value={h.availabilitySet} hint={`${pct(h.availabilitySet, h.verified)}% of verified students`}/>
      {isAnchor ? <Kpi label="Contributions waiting" value={h.pendingContributions} hint="Your zone in-charge accepts these"/>
        : <Kpi label="Students waiting for anchors" value={h.pendingProfiles}/>}
      <Kpi label="Active events here" value={h.activeEvents}/>
    </div>
    <div className="homeGrid">
      <section className="panel">
        <h3 className="secTitle">Your job, in three steps</h3>
        <ol className="steps">
          {isAnchor ? <>
            <li><b>Verify new students</b><span>Check each student of your college and press Verify, or Reject with a reason.</span></li>
            <li><b>Follow their volunteering</b><span>You can see the contributions they submit. Your zone in-charge accepts them.</span></li>
            <li><b>Find any student</b><span>Search your college in Students to see their details and contact them.</span></li>
          </> : <>
            <li><b>Review contributions</b><span>Accept real volunteering from your zone, or reject it with a reason the student will see.</span></li>
            <li><b>Keep details right</b><span>Correct a student's details or add a welfare note from Students.</span></li>
            <li><b>Stay in touch</b><span>The anchors below verify the students of each college in your zone.</span></li>
          </>}
        </ol>
        <div className="stepBtns">
          <button className="btn primary" onClick={() => goTo("verification")}>{isAnchor ? "Verify students" : "Review contributions"}</button>
          <button className="btn" onClick={() => goTo("students")}>Search students</button>
        </div>
      </section>
      <section className="panel">
        <h3 className="secTitle">{isAnchor ? "Your zone in-charge" : "Anchors in your zone"}</h3>
        {(h.contacts || []).length === 0 ? <p className="muted">No one assigned yet. Ask the Maatram office.</p> :
          <ul className="contactList">{h.contacts.map(c => <li key={c.email}>
            <span className="cAvatar">{(c.name || c.college || c.zone || "?").split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
            <div><strong>{c.name || (c.role === "ANCHOR" ? c.college : c.zone)}</strong><a href={`mailto:${c.email}`}>{c.email}</a></div></li>)}</ul>}
        {!isAnchor && (h.colleges || []).length > 0 && <>
          <h3 className="secTitle sm">Colleges in {h.zone}</h3>
          <div className="chipWrap">{h.colleges.map(c => <span className="softChip" key={c}>{c}</span>)}</div></>}
      </section>
    </div>
  </>;
}

/* ---------- verification queue (anchor: profiles; zone in-charge: contributions) ---------- */
function ReviewQueue({ me }) {
  const isZone = me.role === "ZONE_INCHARGE"; const showProfiles = !isZone;
  const [profiles, setProfiles] = useState(null); const [contributions, setContributions] = useState(null); const [notice, setNotice] = useState("");
  const [q, setQ] = useState(""); const [college, setCollege] = useState(""); const [busyId, setBusyId] = useState(null);
  async function load() {
    if (showProfiles) { try { setProfiles(await api("/api/moderator/profiles/pending")); } catch { setProfiles([]); } }
    try { setContributions(await api("/api/office/contributions/pending")); } catch { setContributions([]); }
  }
  useEffect(() => { load(); }, []);
  async function decide(kind, item, action) {
    let reason = "";
    if (action === "reject") { reason = await askText(kind === "profile" ? `Why are you rejecting ${item.name}? They will see this reason.` : `Why are you rejecting "${item.title}"? The student will see this reason.`, { title: "Reject", placeholder: "Reason (required)", confirmText: "Reject", danger: true }); if (!reason) return; }
    setBusyId(kind + item.id);
    try {
      await api(kind === "profile" ? `/api/moderator/profiles/${item.id}/${action}` : `/api/office/contributions/${item.id}/${action}`, { method: "POST", body: JSON.stringify({ reason }) });
      setNotice(action === "verify" ? `${kind === "profile" ? item.name : item.studentName || "Contribution"}: ${kind === "profile" ? "verified" : "accepted"}.` : "Rejected. The student can see the reason.");
      kind === "profile" ? setProfiles(profiles.filter(p => p.id !== item.id)) : setContributions(contributions.filter(c => c.id !== item.id));
    } catch (err) { setNotice(err.message); } finally { setBusyId(null); }
  }
  const match = (...vals) => !q.trim() || vals.join(" ").toLowerCase().includes(q.trim().toLowerCase());
  const pList = (profiles || []).filter(p => match(p.name, p.branch, p.degree));
  const cColleges = [...new Set((contributions || []).map(c => c.college).filter(Boolean))].sort();
  const cList = (contributions || []).filter(c => (!college || c.college === college) && match(c.studentName, c.title, c.college));
  return <>
    <PageHead kicker="Verification" title={isZone ? "Contributions to review" : "Students to verify"}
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
        <div className="cardList">{pList.map(p => <article className="qCard" key={p.id}>
          <span className="cAvatar lg">{p.name.split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
          <div className="qMain"><strong>{p.name}</strong>
            <span>{[p.degree, p.branch].filter(v => v && v !== "Not provided").join(" · ") || (p.user?.email?.endsWith("@students.maatram.invalid") ? "From the Maatram student list · not signed in yet" : "Details not given")}{p.batchStart ? ` · Batch ${p.batchStart}-${p.batchEnd}` : ""}</span>
            {p.phone && <a className="tel" href={`tel:${p.phone}`}>&#9742; {p.phone}</a>}</div>
          <div className="qActions"><button className="btn primary sm" disabled={busyId === "profile" + p.id} onClick={() => decide("profile", p, "verify")}>Verify</button>
            <button className="btn sm danger" disabled={busyId === "profile" + p.id} onClick={() => decide("profile", p, "reject")}>Reject</button></div>
        </article>)}</div>}
    </section>}

    <section className="panel">
      <h3 className="secTitle">{isZone ? "Contributions" : "Contributions from your college"} <span className="countPill">{cList.length}</span>
        {!isZone && <small className="muted"> · your zone in-charge accepts these</small>}</h3>
      {contributions === null ? <Skeleton/> : cList.length === 0 ? <div className="allDone"><span>&#10003;</span><b>All caught up</b><p>No contribution is waiting.</p></div> :
        <div className="cardList">{cList.map(c => <article className="qCard" key={c.id}>
          <span className={`cIcon c-${(c.category || "OTHER").toLowerCase()}`}><svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[c.category] || CAT_ICONS.OTHER}/></svg></span>
          <div className="qMain"><strong>{c.title}</strong>
            <span><b>{c.studentName || "Student"}</b> · {c.college}{c.batch ? ` · ${c.batch}` : ""}</span>
            <span className="muted">{contribMeta(c)}</span>
            {safeUrl(c.proofUrl) ? <a className="proof" href={c.proofUrl} target="_blank" rel="noopener noreferrer">{c.category === "PHYSICAL_VERIFICATION" ? "View photos" : "View proof"}</a> : <span className="noProof">{c.category === "TELE_VERIFICATION" ? "No proof needed" : "No proof attached"}</span>}</div>
          {isZone ? <div className="qActions"><button className="btn primary sm" disabled={busyId === "contribution" + c.id} onClick={() => decide("contribution", c, "verify")}>Accept</button>
            <button className="btn sm danger" disabled={busyId === "contribution" + c.id} onClick={() => decide("contribution", c, "reject")}>Reject</button></div>
            : <div className="qActions"><Badge tone="amber">Zone in-charge reviews</Badge></div>}
        </article>)}</div>}
    </section>
  </>;
}

/* ---------- students ---------- */
function StudentDirectory({ me }) {
  const [rows, setRows] = useState([]); const [q, setQ] = useState(""); const [open, setOpen] = useState(null); const [loading, setLoading] = useState(false);
  const [form, setForm] = useState({}); const [notice, setNotice] = useState("");
  const canEdit = me.role === "MODERATOR" || me.role === "ZONE_INCHARGE";
  async function load() {
    if (!q.trim()) { setRows([]); return; }
    setLoading(true);
    try { setRows(await api(`/api/office/students?search=${encodeURIComponent(q.trim())}`)); } catch (e) { setNotice(e.message); } finally { setLoading(false); }
  }
  useEffect(() => { const t = setTimeout(load, 250); return () => clearTimeout(t); }, [q]);
  function edit(r) { setOpen(open === r.id ? null : r.id); setForm({ name: r.name, college: r.college, branch: r.branch, degree: r.degree, reason: "", note: r.welfareNote || "" }); setNotice(""); }
  async function saveDetails(id) {
    try { await api(`/api/office/students/${id}`, { method: "PUT", body: JSON.stringify({ name: form.name, college: form.college, branch: form.branch, degree: form.degree, reason: form.reason }) }); setNotice("Details saved."); setForm({ ...form, reason: "" }); load(); }
    catch (e) { setNotice(e.message); }
  }
  async function saveNote(id) {
    try { await api(`/api/office/students/${id}/welfare`, { method: "PUT", body: JSON.stringify({ note: form.note }) }); setNotice("Welfare note saved."); load(); }
    catch (e) { setNotice(e.message); }
  }
  const tone = { VERIFIED: "green", PENDING: "amber", REJECTED: "red" };
  const scope = me.role === "ANCHOR" ? me.college : me.role === "ZONE_INCHARGE" ? me.zone : "All colleges";
  return <>
    <PageHead kicker="Students" title="Find a student" sub={`${scope} · search by name, college, branch or degree`}/>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <section className="panel">
      <div className="bigSearch"><span aria-hidden="true">&#8981;</span><input autoFocus placeholder="Start typing a name, college, branch or degree..." value={q} onChange={e => setQ(e.target.value)}/>{q && <button type="button" className="toastClose" aria-label="Clear" onClick={() => setQ("")}>&#10005;</button>}</div>
      {!q.trim() ? <div className="allDone soft"><span>&#8981;</span><b>Search to see students</b><p>Student details stay hidden until you search, to keep them private.</p></div>
        : loading && rows.length === 0 ? <Skeleton/> : rows.length === 0 ? <p className="muted center">No students match "{q}".</p> :
        <>
          <p className="muted resultCount">{rows.length} student{rows.length === 1 ? "" : "s"}</p>
          <ul className="rows">{rows.map(r => <li className="row column" key={r.id}>
            <div className="rowLine">
              <span className="cAvatar">{r.name.split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
              <div className="rowMain grow"><strong>{r.name}</strong>
                <span className="muted">{[r.college, r.degree, r.branch].filter(v => v && v !== "Not provided").join(" · ")}{r.batch ? ` · Batch ${r.batch}` : ""}</span>
                {(shownEmail(r.email) || r.phone) && <span className="muted">{[shownEmail(r.email), r.phone].filter(Boolean).join(" · ")}</span>}</div>
              <div className="rowStats"><Badge tone={tone[r.status] || "neutral"}>{r.status}</Badge><span className="muted">{r.verifiedContributions} accepted</span>
                {canEdit && <button className="btn ghost sm" onClick={() => edit(r)}>{open === r.id ? "Close" : "Manage"}</button>}</div>
            </div>
            {r.welfareNote && open !== r.id && <p className="note">Welfare: {r.welfareNote}</p>}
            {open === r.id && <div className="manage">
              <div className="formGrid">
                <label>Name<input value={form.name} onChange={e => setForm({ ...form, name: e.target.value })}/></label>
                <label>College<input value={form.college} onChange={e => setForm({ ...form, college: e.target.value })}/></label>
                <label>Branch<input value={form.branch} onChange={e => setForm({ ...form, branch: e.target.value })}/></label>
                <label>Degree<input value={form.degree} onChange={e => setForm({ ...form, degree: e.target.value })}/></label>
                <label>Reason for the change<input value={form.reason} onChange={e => setForm({ ...form, reason: e.target.value })} placeholder="Required"/></label>
              </div>
              <button className="btn primary sm" onClick={() => saveDetails(r.id)}>Save details</button>
              <label className="wide">Welfare note <small className="muted">(only officials can see this)</small><textarea rows="3" value={form.note} onChange={e => setForm({ ...form, note: e.target.value })} placeholder="Support needed, concerns, follow-ups..."/></label>
              <button className="btn sm" onClick={() => saveNote(r.id)}>Save welfare note</button>
            </div>}
          </li>)}</ul>
        </>}
    </section>
  </>;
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
      <div className="phBtns"><button className="btn sm" onClick={() => dl("students.csv")}>Students CSV</button><button className="btn sm" onClick={() => dl("events.csv")}>Events CSV</button><button className="btn sm" onClick={() => dl("colleges.csv")}>Colleges CSV</button></div>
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

/* ---------- availability planner ---------- */
const AV_DAYS = ["Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun"];
const AV_SLOTS = [["Morning", "before 12"], ["Afternoon", "12 - 5 pm"], ["Evening", "after 5 pm"]];
const AV_START_HOUR = [9, 14, 17];
const BUSY_REASONS = ["Semester exams", "Internal tests", "Practicals", "Travel", "Family function", "Other"];
const localDate = (d = new Date()) => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 10);
const localInput = d => new Date(d.getTime() - d.getTimezoneOffset() * 60000).toISOString().slice(0, 16);
const niceDay = s => new Date(s + "T00:00:00").toLocaleDateString([], { weekday: "short", day: "numeric", month: "short" });
const FIT_NOTE = {
  FREE: ["ok", () => "✓ This fits the times you said you are free."],
  BUSY: ["bad", r => `You marked yourself busy then${r ? ` (${r})` : ""}. You can still accept if your plans changed.`],
  NOT_FREE: ["warn", () => "This is outside the times you are usually free. Accept only if you can really come."],
  UNKNOWN: ["info", () => "Tip: set your availability, so events get planned when you can come."],
};

function StudentAvailability() {
  const [saved, setSaved] = useState(null); const [weekly, setWeekly] = useState("0".repeat(21)); const [busy, setBusy] = useState([]);
  const [add, setAdd] = useState({ from: "", to: "", reason: "Semester exams" }); const [msg, setMsg] = useState(null);
  const [saving, setSaving] = useState(false); const [dirty, setDirty] = useState(false);
  useEffect(() => { api("/api/student/availability").then(d => { setSaved(d); setWeekly(d.weekly); setBusy(d.busy); }).catch(e => setMsg({ ok: false, text: e.message })); }, []);
  const change = w => { setWeekly(w); setDirty(true); setMsg(null); };
  const toggle = i => change(weekly.slice(0, i) + (weekly[i] === "1" ? "0" : "1") + weekly.slice(i + 1));
  const fill = fn => change([...weekly].map((c, i) => fn(Math.floor(i / 3), i % 3) ? "1" : c).join(""));
  const freeCount = [...weekly].filter(c => c === "1").length;
  const today = localDate();
  function addBusy() {
    if (!add.from || !add.to) { setMsg({ ok: false, text: "Choose the first and the last busy day." }); return; }
    if (add.to < add.from) { setMsg({ ok: false, text: "The last day cannot be before the first day." }); return; }
    if (add.to < today) { setMsg({ ok: false, text: "That period is already over." }); return; }
    setBusy([...busy, { ...add }].sort((a, b) => a.from.localeCompare(b.from))); setAdd({ from: "", to: "", reason: add.reason }); setDirty(true); setMsg(null);
  }
  async function save() {
    setSaving(true); setMsg(null);
    try { const r = await api("/api/student/availability", { method: "PUT", body: JSON.stringify({ weekly, busy }) }); setSaved(r); setBusy(r.busy); setDirty(false); setMsg({ ok: true, text: "Saved. Maatram will plan events around your free times." }); }
    catch (e) { setMsg({ ok: false, text: e.message }); } finally { setSaving(false); }
  }
  if (!saved) return msg ? <Notice text={msg.text} onClose={() => setMsg(null)}/> : <Skeleton/>;
  return <section className="evPage">
    <header className="evHero">
      <div><p className="evKicker">Availability planner</p><h2>When are you free?</h2>
        <p>Tell Maatram when you can volunteer. Events get planned for times most students can come, and nobody counts on you during your exams.</p></div>
      <div className="evCount"><strong>{freeCount}</strong><span>free slots a week</span></div>
    </header>
    <section className="panel avPanel">
      <div className="avTitle"><i>1</i><div><h3>Your usual week</h3><span>Tap the times you are usually free.</span></div></div>
      <div className="avPresets">
        <button type="button" className="softBtn" onClick={() => fill(d => d >= 5)}>+ Weekends</button>
        <button type="button" className="softBtn" onClick={() => fill((d, s) => d < 5 && s === 2)}>+ Weekday evenings</button>
        <button type="button" className="softBtn" onClick={() => fill(() => true)}>Free any time</button>
        <button type="button" className="softBtn ghost" onClick={() => change("0".repeat(21))}>Clear</button>
      </div>
      <div className="avGrid" role="grid" aria-label="Weekly free times">
        <span className="avCorner"/>
        {AV_DAYS.map((d, i) => <span key={d} className={`avDay ${i >= 5 ? "wk" : ""}`}>{d}</span>)}
        {AV_SLOTS.map(([name, hint], s) => <React.Fragment key={name}>
          <span className="avSlot"><b>{name}</b><small>{hint}</small></span>
          {AV_DAYS.map((d, day) => { const i = day * 3 + s, on = weekly[i] === "1";
            return <button type="button" key={d} className={`avCell ${on ? "on" : ""}`} aria-pressed={on} aria-label={`${d} ${name}: ${on ? "free" : "not free"}`} onClick={() => toggle(i)}>{on ? "✓" : ""}</button>; })}
        </React.Fragment>)}
      </div>
    </section>
    <section className="panel avPanel">
      <div className="avTitle"><i>2</i><div><h3>Busy dates</h3><span>Exams, practicals, travel: dates when you cannot come at all.</span></div></div>
      {busy.length === 0 ? <p className="muted avNone">No busy dates. Add your exam weeks so nobody counts on you then.</p> :
        <ul className="busyList">{busy.map((b, i) => <li key={i}>
          <span className="busyIcon" aria-hidden="true">&#128197;</span>
          <div><b>{b.reason}</b><span>{niceDay(b.from)}{b.to !== b.from ? ` – ${niceDay(b.to)}` : ""}</span></div>
          <button type="button" className="busyX" aria-label={`Remove ${b.reason}`} onClick={() => { setBusy(busy.filter((_, j) => j !== i)); setDirty(true); }}>&#10005;</button>
        </li>)}</ul>}
      <div className="busyAdd">
        <label>From<input type="date" min={today} value={add.from} onChange={e => setAdd({ ...add, from: e.target.value, to: add.to && add.to >= e.target.value ? add.to : e.target.value })}/></label>
        <label>To<input type="date" min={add.from || today} value={add.to} onChange={e => setAdd({ ...add, to: e.target.value })}/></label>
        <label>Why<select value={add.reason} onChange={e => setAdd({ ...add, reason: e.target.value })}>{BUSY_REASONS.map(r => <option key={r}>{r}</option>)}</select></label>
        <button type="button" className="btn primary" onClick={addBusy}>Add</button>
      </div>
    </section>
    {msg && <p className={`joinMsg ${msg.ok ? "ok" : "bad"}`} role="status">{msg.text}</p>}
    <div className="avSave">
      <span>{dirty ? "You have unsaved changes." : saved.updatedAt ? `Last saved ${new Date(saved.updatedAt).toLocaleDateString([], { day: "numeric", month: "short" })}.` : "Not saved yet."}</span>
      <button type="button" className="joinBtn" disabled={saving || !dirty} onClick={save}>{saving ? "Saving..." : "Save availability"}</button>
    </div>
  </section>;
}

function AvailabilityNudge({ onSet }) {
  const [set, setSet] = useState(true);
  useEffect(() => { api("/api/student/availability").then(d => setSet(d.set)).catch(() => {}); }, []);
  if (set) return null;
  return <div className="avNudge"><span aria-hidden="true">&#128197;</span><div><b>Tell us when you are free</b><p>Events get planned around exams and free days when students share their availability.</p></div>
    <button type="button" className="evGo" onClick={onSet}>Set my availability</button></div>;
}

function FitNote({ ev }) {
  const f = FIT_NOTE[ev.availability]; if (!f) return null;
  return <p className={`fitNote ${f[0]}`}>{f[1](ev.busyReason)}</p>;
}

function PlannerPanel({ zones, startAt, endAt, capacity, onPick }) {
  const z = zones.join(", ");
  const [heat, setHeat] = useState(null); const [check, setCheck] = useState(null);
  useEffect(() => { setHeat(null); api(`/api/office/availability/heatmap?days=21&zones=${encodeURIComponent(z)}`).then(setHeat).catch(() => setHeat({ error: true })); }, [z]);
  useEffect(() => {
    if (!startAt) { setCheck(null); return; }
    const t = setTimeout(() => {
      const q = `start=${encodeURIComponent(new Date(startAt).toISOString())}${endAt ? `&end=${encodeURIComponent(new Date(endAt).toISOString())}` : ""}&zones=${encodeURIComponent(z)}`;
      api(`/api/office/availability/check?${q}`).then(setCheck).catch(() => setCheck(null));
    }, 300);
    return () => clearTimeout(t);
  }, [startAt, endAt, z]);
  function pick(date, s) {
    const start = new Date(`${date}T${String(AV_START_HOUR[s]).padStart(2, "0")}:00`);
    onPick(localInput(start), localInput(new Date(start.getTime() + 3 * 3600e3)));
  }
  const chosenDay = startAt ? startAt.slice(0, 10) : null, chosenSlot = startAt ? (h => h < 12 ? 0 : h < 17 ? 1 : 2)(Number(startAt.slice(11, 13))) : -1;
  const best = heat && heat.days ? heat.days.flatMap(d => d.free.map((f, s) => ({ date: d.date, s, f }))).sort((a, b) => b.f - a.f).slice(0, 3) : [];
  const seats = Number(capacity) || 0;
  const seg = (n, cls) => check && check.total ? <i className={cls} style={{ width: `${(n / check.total) * 100}%` }}/> : null;
  return <div className="planner">
    <div className="plHead"><div><p className="plKicker">Availability planner</p><h4>Find the best time</h4>
      <span>{!heat ? "Loading students' free times..." : heat.error ? "Could not load availability." : `${heat.withAvailability} of ${heat.total} verified students in ${zones.length ? z : "all zones"} have shared when they are free. Tap a slot to use it.`}</span></div></div>
    {check && <div className="plCheck">
      <div className="plCheckTop"><b>At the time you chose</b>
        {seats > 0 && <span className={`plVerdict ${check.free >= seats ? "ok" : check.free >= seats / 2 ? "warn" : "bad"}`}>{check.free >= seats ? `Enough free students for ${seats} seats` : `Only ${check.free} free for ${seats} seats`}</span>}</div>
      <div className="plBar" aria-hidden="true">{seg(check.free, "f")}{seg(check.notFree, "n")}{seg(check.busy, "b")}{seg(check.unknown, "u")}</div>
      <div className="plLegend"><span><i className="f"/>{check.free} free</span><span><i className="n"/>{check.notFree} usually not free</span>
        <span><i className="b"/>{check.busy} busy{Object.keys(check.busyReasons || {}).length ? ` (${Object.entries(check.busyReasons).map(([k, v]) => `${v} ${k.toLowerCase()}`).join(", ")})` : ""}</span><span><i className="u"/>{check.unknown} not shared</span></div>
    </div>}
    {heat && heat.days && <>
      {best.length > 0 && best[0].f > 0 && <div className="plBest"><span>Best times:</span>{best.map(b => <button type="button" key={b.date + b.s} className="plChip" onClick={() => pick(b.date, b.s)}>
        {niceDay(b.date)} · {AV_SLOTS[b.s][0]} · <b>{b.f} free</b></button>)}</div>}
      <div className="plScroll"><div className="plGrid" style={{ gridTemplateColumns: `86px repeat(${heat.days.length}, minmax(34px, 1fr))` }}>
        <span/>
        {heat.days.map(d => { const dt = new Date(d.date + "T00:00:00"), wk = dt.getDay() === 0 || dt.getDay() === 6;
          return <span key={d.date} className={`plDay ${wk ? "wk" : ""}`} title={d.busy ? `${d.busy} students busy (exams, travel...)` : ""}><small>{dt.toLocaleDateString([], { weekday: "narrow" })}</small>{dt.getDate()}{d.busy / Math.max(1, heat.withAvailability) >= 0.08 && <em className={d.busy / Math.max(1, heat.withAvailability) >= 0.2 ? "hot" : ""}/>}</span>; })}
        {AV_SLOTS.map(([name], s) => <React.Fragment key={name}>
          <span className="plSlot">{name}</span>
          {heat.days.map(d => { const f = d.free[s], lvl = heat.best ? f / heat.best : 0, on = chosenDay === d.date && chosenSlot === s;
            return <button type="button" key={d.date} className={`plCell ${on ? "on" : ""}`} style={{ "--a": (0.08 + 0.92 * lvl).toFixed(2) }}
              title={`${niceDay(d.date)}, ${name}: ${f} free${d.busy ? `, ${d.busy} busy` : ""}`} aria-label={`${niceDay(d.date)} ${name}: ${f} free`} onClick={() => pick(d.date, s)}>{f}</button>; })}
        </React.Fragment>)}
      </div></div>
      <p className="plFoot"><i className="dot"/> red dot = many students busy that day (exams, travel)</p>
    </>}
  </div>;
}

const dueText = d => new Date(d).toLocaleString([], { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" });
const eagerName = k => (EAGER.find(x => x[0] === k) || ["", "Medium"])[1];

function evState(ev) {
  if (ev.status === "PUBLISHED") return ev.myResponse === "ACCEPTED" ? ["accepted", `You accepted · ${eagerName(ev.myEagerness)}`] : ev.myResponse === "DECLINED" ? ["declined", "You declined"] : ["open", "Open"];
  if (ev.status === "COMPLETED") return ["st-completed", "Completed"];
  if (ev.status === "ONGOING" && ev.myStatus === "SELECTED") return ["selected", "Happening now"];
  const m = { SELECTED: "Selected", WAITLISTED: "Waitlisted", NOT_SELECTED: "Not selected", WITHDRAWN: "You declined" };
  return [(ev.myStatus || "info").toLowerCase(), m[ev.myStatus] || STATUS_TEXT[ev.status] || ev.status];
}

function StudentEvents({ spocFor = [], onSetAvailability }) {
  const [events, setEvents] = useState(null); const [notice, setNotice] = useState(""); const [openId, setOpenId] = useState(null);
  async function load() { try { setEvents(await api("/api/student/events")); } catch (err) { setNotice(err.message); setEvents([]); } }
  useEffect(() => { load(); }, []);
  async function respond(id, response, eagerness) {
    try {
      const v = await api(`/api/student/events/${id}/respond`, { method: "POST", body: JSON.stringify({ response, eagerness }) });
      setEvents(list => list.map(e => e.id === id ? { ...e, ...v } : e));
      return { ok: true, v };
    } catch (err) { load(); return { ok: false, msg: err.message }; }
  }
  const current = events && events.find(e => e.id === openId);
  const openCount = events ? events.filter(e => e.status === "PUBLISHED" && !e.myResponse).length : 0;
  return <section className="evPage">
    <header className="evHero">
      <div><p className="evKicker">Opportunities</p><h2>Events for you</h2>
        <p>Tap an event to read everything about it, choose how eager you are, and accept.</p></div>
      <div className="evCount"><strong>{openCount}</strong><span>waiting for you</span></div>
    </header>
    <Notice text={notice} onClose={() => setNotice("")}/>
    {onSetAvailability && <AvailabilityNudge onSet={onSetAvailability}/>}
    {events === null ? <Skeleton/> : events.length === 0 ? <div className="evEmpty"><div className="evEmptyArt" aria-hidden="true">&#127775;</div><strong>No open events right now</strong><p>When the office publishes an event it will show up here, and you will get a notification.</p></div> :
      <div className="evGrid">{events.map(ev => {
        const [cls, label] = evState(ev);
        return <article className={`evCard evTap s-${cls}`} key={ev.id} role="button" tabIndex={0} aria-label={`Open ${ev.title}`}
          onClick={() => setOpenId(ev.id)} onKeyDown={e => { if (e.key === "Enter" || e.key === " ") { e.preventDefault(); setOpenId(ev.id); } }}>
          <div className="evTop">
            <div className="evDate"><b>{dayOf(ev.startAt)}</b><span>{monOf(ev.startAt)}</span></div>
            <div className="evHead"><h3>{ev.title}</h3>
              <div className="evChips"><span className="evChip">&#128205; {ev.venue}</span>{ev.zone && <span className="evChip">{ev.zone}</span>}
                {spocFor.includes(ev.title) && ev.myStatus === "SELECTED" && <span className="evChip spoc">&#9733; SPOC</span>}</div></div>
            <span className={`evPill ${cls}`}>{label}</span>
          </div>
          {ev.description && <p className="evDesc clamp">{ev.description}</p>}
          <div className="evFoot">
            {ev.status === "PUBLISHED" ? <span className="evLeft">Apply by {dueText(ev.applyDeadline)} · <b>{timeLeft(ev.applyDeadline)}</b></span> : <span className="evLeft">{longDay(ev.startAt)}</span>}
            <span className="evGo">{ev.status === "PUBLISHED" && !ev.myResponse ? "View & accept" : "View details"} &rarr;</span>
          </div>
        </article>; })}
      </div>}
    {current && <EventSheet key={current.id} ev={current} spoc={spocFor.includes(current.title) && current.myStatus === "SELECTED"} onClose={() => setOpenId(null)} respond={respond}/>}
  </section>;
}

function EventSheet({ ev, spoc, onClose, respond }) {
  const [pick, setPick] = useState(ev.myResponse === "ACCEPTED" ? ev.myEagerness : null);
  const [msg, setMsg] = useState(null); const [busy, setBusy] = useState(false);
  const ref = useRef(null);
  useEffect(() => {
    const prev = document.body.style.overflow; document.body.style.overflow = "hidden";
    const onKey = e => { if (e.key === "Escape") onClose(); };
    window.addEventListener("keydown", onKey); if (ref.current) ref.current.focus();
    return () => { document.body.style.overflow = prev; window.removeEventListener("keydown", onKey); };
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
  return <div className="sheetBack" onMouseDown={e => { if (e.target === e.currentTarget) onClose(); }}>
    <div className="sheet" role="dialog" aria-modal="true" aria-labelledby="sheetTitle" tabIndex={-1} ref={ref}>
      <header className="sheetHead">
        <button type="button" className="sheetX" onClick={onClose} aria-label="Close">&#10005;</button>
        <div className="sheetDate"><b>{dayOf(ev.startAt)}</b><span>{monOf(ev.startAt)}</span></div>
        <div className="sheetTitle">
          <span className={`evPill ${cls}`}>{label}</span>
          <h2 id="sheetTitle">{ev.title}</h2>
          <p>{longDay(ev.startAt)} · {clock(ev.startAt)} - {clock(ev.endAt)}</p>
        </div>
      </header>
      <div className="sheetBody">
        <div className="factGrid">
          <div className="fact"><span>Venue</span><b>{ev.venue}</b>{safeUrl(ev.locationLink) && <a href={ev.locationLink} target="_blank" rel="noopener noreferrer">Open in maps &rarr;</a>}</div>
          <div className="fact"><span>Time</span><b>{clock(ev.startAt)} - {clock(ev.endAt)}</b><small>{longDay(ev.startAt)}</small></div>
          {ev.zone && <div className="fact"><span>Zone</span><b>{ev.zone}</b></div>}
          {open && <div className="fact gold"><span>Apply by</span><b>{dueText(ev.applyDeadline)}</b><small>{timeLeft(ev.applyDeadline)}</small></div>}
        </div>
        <h3 className="sheetH">About this event</h3>
        <p className="sheetDesc">{ev.description || "The office has not added a description yet."}</p>
        {spoc && <p className="spocLine">&#9733; You are the SPOC for your college at this event.</p>}
        {ev.myStatus === "SELECTED" && !open && <SelectedDetails id={ev.id}/>}
        {ev.myStatus === "SELECTED" && ev.status === "ONGOING" && <QrCheckIn id={ev.id}/>}
        {open && <FitNote ev={ev}/>}
        {open && <div className="joinBox">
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
  </div>;
}

const emptyEvent={title:"",description:"",venue:"",locationLink:"",startAt:"",endAt:"",applyDeadline:"",capacity:10,buffer:2,whatsappLink:""};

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
    let reason = "Marked by the office";
    if (ev.status === "COMPLETED") { reason = await askText(`Why change ${who(r)} to ${status.toLowerCase()}?`, { title: "Correct attendance", placeholder: "Reason (required)", confirmText: "Save" }); if (!reason) return; }
    if (await call("attendance/manual", { email: r.email, status, reason })) say(`${who(r)} marked ${status.toLowerCase()}.`);
  }
  async function scanCode(c) { const r = c && c.trim() && await call("attendance/scan", { token: c.trim() }); if (r) { say(`Checked in: ${r.studentEmail}`); setCode(""); } }
  async function camera() {
    if (!("BarcodeDetector" in window)) { say("Camera scanning is not supported in this browser. Paste the code instead."); return; }
    try {
      const stream = await navigator.mediaDevices.getUserMedia({ video: { facingMode: "environment" } });
      const video = document.createElement("video"); video.srcObject = stream; await video.play();
      const det = new window.BarcodeDetector({ formats: ["qr_code"] }); say("Point the camera at the student's QR code...");
      for (let i = 0; i < 100; i++) { const found = await det.detect(video); if (found.length) { stream.getTracks().forEach(t => t.stop()); return scanCode(found[0].rawValue); } await new Promise(r => setTimeout(r, 300)); }
      stream.getTracks().forEach(t => t.stop()); say("No QR code found.");
    } catch (e) { say("Camera unavailable: " + e.message); }
  }
  async function complete() {
    if (!(await askConfirm("Complete this event? Selected students with no attendance become absent, and everyone present gets an accepted contribution.", { title: "Complete event", confirmText: "Complete" }))) return;
    const r = await call("complete"); if (r) say(`Event completed: ${r.markedAbsent} marked absent, ${r.contributionsCreated} contributions added.`);
  }
  const count = st => (rows || []).filter(r => r.status === st).length;
  return <div className="evPanel">
    <div className="panelTop"><strong>Attendance</strong><button type="button" className="panelClose" onClick={onClose}>Close &#10005;</button></div>
    {ev.status === "ALLOCATED" ? <>
      <p className="muted">Open attendance when the event starts. Selected students then see a QR code on their event card to check in.</p>
      <div><button className="evBtn gold" type="button" disabled={busy} onClick={() => call("attendance/open")}>Open attendance</button></div>
    </> : <>
      <div className="attSum"><span><b>{count("PRESENT") + count("LATE")}</b> present</span><span><b>{count("ABSENT")}</b> absent</span><span><b>{(rows || []).filter(r => !r.status).length}</b> not marked</span></div>
      {rows && rows.length === 0 && <small>No selected students yet.</small>}
      {rows && rows.length > 0 && <ul>{rows.map(r => <li key={r.email}>
        <span><b>{who(r)}</b>{!r.selected ? <small> · walk-in</small> : null}{r.reason && r.reason !== "Marked by the office" ? <><br/><small>{r.reason}</small></> : null}</span>
        <span className="appRight"><span className={`evPill att-${(r.status || "none").toLowerCase()}`}>{r.status ? r.status.charAt(0) + r.status.slice(1).toLowerCase() : "Not marked"}</span>
          {r.status !== "PRESENT" && <button type="button" className="miniBtn ok" disabled={busy} onClick={() => mark(r, "PRESENT")}>Present</button>}
          {r.status !== "ABSENT" && <button type="button" className="miniBtn" disabled={busy} onClick={() => mark(r, "ABSENT")}>Absent</button>}</span></li>)}</ul>}
      {ev.status === "ONGOING" && <>
        <div className="inlineForm"><strong>Check in with a student's QR code</strong>
          <button type="button" className="evBtn" onClick={camera}>Scan with camera</button>
          <input placeholder="or paste the code" value={code} onChange={e => setCode(e.target.value)} onKeyDown={e => { if (e.key === "Enter") { e.preventDefault(); scanCode(code); } }}/>
          <button type="button" className="evBtn dark" disabled={busy} onClick={() => scanCode(code)}>Check in</button></div>
        <div className="inlineForm"><strong>Walk-in (not selected but came)</strong>
          <input placeholder="student email" value={walkIn.email} onChange={e => setWalkIn({ ...walkIn, email: e.target.value })}/>
          <input placeholder="reason (required)" value={walkIn.reason} onChange={e => setWalkIn({ ...walkIn, reason: e.target.value })}/>
          <button type="button" className="evBtn dark" disabled={busy} onClick={async () => { if (!walkIn.email.trim() || !walkIn.reason.trim()) { say("Enter the email and a reason."); return; } if (await call("attendance/manual", { email: walkIn.email.trim(), status: "PRESENT", reason: walkIn.reason.trim() })) { say("Walk-in marked present."); setWalkIn({ email: "", reason: "" }); } }}>Mark present</button></div>
        <div><button type="button" className="evBtn gold" disabled={busy} onClick={complete}>Complete event</button></div>
      </>}
    </>}
  </div>;
}

const toLocalInput = iso => { const d = new Date(iso); d.setMinutes(d.getMinutes() - d.getTimezoneOffset()); return d.toISOString().slice(0, 16); };
const SEATS_LOCKED = ["APPLICATIONS_CLOSED", "ALLOCATED"];

function OfficeEvents() {
  const [events,setEvents]=useState([]); const [form,setForm]=useState(emptyEvent); const [editingId,setEditingId]=useState(null);
  const [notice,setNotice]=useState(""); const [zoneList,setZoneList]=useState([]); const [pickedZones,setPickedZones]=useState([]);
  const [busy,setBusy]=useState(false); const [apps,setApps]=useState(null); const [instr,setInstr]=useState(null); const [announce,setAnnounce]=useState(null); const [att,setAtt]=useState(null);
  const [newInstr,setNewInstr]=useState({type:"NOTE",text:""}); const [manual,setManual]=useState({email:"",reason:""});
  const [showForm,setShowForm]=useState(false); const [query,setQuery]=useState(""); const [statusFilter,setStatusFilter]=useState("ALL");
  async function load() { try { setEvents(await api("/api/office/events")); } catch(err){ setNotice(err.message); } }
  useEffect(()=>{load();},[]);
  useEffect(()=>{ api("/api/colleges").then(c=>setZoneList([...new Set(c.map(x=>x.zone))].sort())).catch(()=>{}); },[]);
  const set=(k)=>(e)=>setForm({...form,[k]:e.target.value});
  const closePanels=()=>{ setApps(null); setInstr(null); setAnnounce(null); setAtt(null); };

  function openNew() { setEditingId(null); setForm(emptyEvent); setPickedZones([]); setShowForm(true); }
  function startEdit(ev) {
    setEditingId(ev.id);
    setForm({ title:ev.title, description:ev.description||"", venue:ev.venue, locationLink:ev.locationLink||"", startAt:toLocalInput(ev.startAt), endAt:toLocalInput(ev.endAt),
      applyDeadline:toLocalInput(ev.applyDeadline), capacity:ev.capacity, buffer:ev.buffer, whatsappLink:ev.whatsappLink||"" });
    setPickedZones((ev.zone||"").split(",").map(z=>z.trim()).filter(Boolean));
    setShowForm(true); window.scrollTo({top:0,behavior:"smooth"});
  }
  function closeForm() { setShowForm(false); setEditingId(null); setForm(emptyEvent); setPickedZones([]); }

  async function save(e) {
    e.preventDefault(); setNotice("");
    if(pickedZones.length===0) { setNotice("Choose at least one zone for this event."); return; }
    try {
      const body=JSON.stringify({...form,zone:pickedZones.join(", "),locationLink:form.locationLink.trim()||null,
        startAt:new Date(form.startAt).toISOString(),endAt:new Date(form.endAt).toISOString(),
        applyDeadline:new Date(form.applyDeadline).toISOString(),
        capacity:Number(form.capacity),buffer:Number(form.buffer),whatsappLink:form.whatsappLink||null});
      await api(editingId?`/api/office/events/${editingId}`:"/api/office/events",{method:editingId?"PUT":"POST",body});
      closeForm(); setNotice(editingId?"Event updated.":"Event created as a draft. Publish it when you are ready."); load();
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
  const shown=events.filter(ev=>(statusFilter==="ALL"||ev.status===statusFilter)&&(!q||`${ev.title} ${ev.venue} ${ev.zone||""}`.toLowerCase().includes(q)));
  const seatsLocked=editingId && SEATS_LOCKED.includes(events.find(e=>e.id===editingId)?.status);

  return <section className="evPage">
    <header className="evHero office">
      <div><p className="evKicker">Control room</p><h2>Events</h2><p>Create an event, open applications, run the fair allocation and track attendance, all from here.</p></div>
      <button className="evNew" type="button" onClick={() => showForm ? closeForm() : openNew()}>{showForm ? "Close" : "+ New event"}</button>
    </header>
    <Notice text={notice} onClose={()=>setNotice("")}/>

    {showForm && <form className="evForm" onSubmit={save}>
      <div className="formTop"><h3>{editingId?"Edit event":"Create an event"}</h3><button type="button" className="panelClose" onClick={closeForm}>Close &#10005;</button></div>
      <div className="evFormGrid">
        <div className="field full"><label>Title</label><input value={form.title} onChange={set("title")} placeholder="e.g. Palm seed plantation drive" required/></div>
        <div className="field full"><label>Description</label><textarea value={form.description} onChange={set("description")} placeholder="What will volunteers do?"/></div>
        <div className="field"><label>Venue</label><input value={form.venue} onChange={set("venue")} required/></div>
        <div className="field"><label>Venue location link <small>(optional)</small></label><input type="url" value={form.locationLink} onChange={set("locationLink")} placeholder="https://maps.google.com/..."/></div>
        <div className="field full"><label>Zones</label>
          <div className="zonePick" role="group" aria-label="Zones">
            <button type="button" className={`zoneChip ${zoneList.length>0&&pickedZones.length===zoneList.length?"on":""}`} onClick={()=>setPickedZones(pickedZones.length===zoneList.length?[]:[...zoneList])}>All zones</button>
            {zoneList.map(z=><button type="button" key={z} className={`zoneChip ${pickedZones.includes(z)?"on":""}`} aria-pressed={pickedZones.includes(z)}
              onClick={()=>setPickedZones(pickedZones.includes(z)?pickedZones.filter(x=>x!==z):[...pickedZones,z])}>{z}</button>)}
            {zoneList.length===0 && <small className="muted">No zones yet. Add colleges with zones first.</small>}
          </div></div>
        <div className="field full"><PlannerPanel zones={pickedZones} startAt={form.startAt} endAt={form.endAt} capacity={form.capacity}
          onPick={(startAt, endAt) => setForm(f => { const dl = new Date(new Date(startAt).getTime() - 2 * 864e5); const keep = seatsLocked || (f.applyDeadline && f.applyDeadline < startAt);
            return { ...f, startAt, endAt, applyDeadline: keep ? f.applyDeadline : localInput(dl > new Date() ? dl : new Date(Date.now() + 3600e3)) }; })}/></div>
        <div className="field"><label>Starts</label><input type="datetime-local" value={form.startAt} onChange={set("startAt")} required/></div>
        <div className="field"><label>Ends</label><input type="datetime-local" value={form.endAt} onChange={set("endAt")} required/></div>
        <div className="field"><label>Apply deadline</label><input type="datetime-local" value={form.applyDeadline} onChange={set("applyDeadline")} disabled={seatsLocked} required/></div>
        <div className="field"><label>Capacity</label><input type="number" min="1" value={form.capacity} onChange={set("capacity")} disabled={seatsLocked} required/></div>
        <div className="field"><label>Waitlist buffer</label><input type="number" min="0" value={form.buffer} onChange={set("buffer")} disabled={seatsLocked}/></div>
        <div className="field"><label>WhatsApp link</label><input type="url" value={form.whatsappLink} onChange={set("whatsappLink")} placeholder="https://chat.whatsapp.com/..."/></div>
      </div>
      {seatsLocked && <p className="muted">Seats and the apply deadline are fixed once applications have closed.</p>}
      <div className="evFormActions"><button type="button" className="btn" onClick={closeForm}>Cancel</button><button className="primaryButton">{editingId?"Save changes":"Create draft"}</button></div>
    </form>}

    {events.length>0 && <div className="evFilter">
      <input className="search" placeholder="Search events by title, venue or zone" value={query} onChange={e=>setQuery(e.target.value)}/>
      <select value={statusFilter} onChange={e=>setStatusFilter(e.target.value)} aria-label="Filter by status">
        <option value="ALL">All events</option>{Object.entries(STATUS_TEXT).map(([k,v])=><option key={k} value={k}>{v}</option>)}</select>
      {(query||statusFilter!=="ALL") && <button type="button" className="panelClose" onClick={()=>{setQuery("");setStatusFilter("ALL");}}>Clear &#10005;</button>}
    </div>}

    {events.length === 0 && !showForm ? <div className="evEmpty"><div className="evEmptyArt" aria-hidden="true">&#128197;</div><strong>No events yet</strong><p>Press "+ New event" to create your first one.</p></div> :
    shown.length===0 && events.length>0 ? <div className="evEmpty"><strong>No events match</strong><p>Try a different search or status.</p></div> :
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
      <div className="evBtns">
        {ev.status==="DRAFT" && <button className="evBtn gold" disabled={busy} onClick={()=>act(ev.id,"publish")}>Publish</button>}
        {ev.status==="PUBLISHED" && <button className="evBtn gold" disabled={busy} onClick={()=>act(ev.id,"close-applications")}>Close applications</button>}
        {["PUBLISHED","APPLICATIONS_CLOSED","ALLOCATED"].includes(ev.status) &&
          <button className="evBtn dark" disabled={busy} onClick={()=>act(ev.id,"run-allocation")}>{busy?"Working...":ev.status==="ALLOCATED"?"Re-run allocation":"Run allocation"}</button>}
        <button className={`evBtn ${apps?.id===ev.id?"on":""}`} onClick={()=>showApps(ev.id,true)}>Applications</button>
        <button className={`evBtn ${instr?.id===ev.id?"on":""}`} onClick={()=>showInstr(ev.id,true)}>Instructions</button>
        {["ALLOCATED","ONGOING","COMPLETED"].includes(ev.status) && <button className={`evBtn ${att===ev.id?"on":""}`} onClick={()=>{ const open=att===ev.id; closePanels(); if(!open) setAtt(ev.id); }}>Attendance</button>}
        {ev.status!=="DRAFT" && <button className={`evBtn ${announce?.id===ev.id?"on":""}`} onClick={()=>toggleAnnounce(ev.id)}>Announce</button>}
      </div>
      <div className="evBtns minor">
        {!["ONGOING","COMPLETED"].includes(ev.status) && <button className="evBtn ghost" onClick={()=>startEdit(ev)}>Edit</button>}
        <button className="evBtn ghost" onClick={()=>duplicate(ev.id)}>Duplicate</button>
        {!["ONGOING","COMPLETED"].includes(ev.status) && <button className="evBtn ghost danger" onClick={()=>remove(ev)}>Delete</button>}
      </div>
      {att===ev.id && <AttendancePanel ev={ev} onChanged={load} onClose={()=>setAtt(null)} say={setNotice}/>}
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
            <span><b>{a.name||shownEmail(a.email)||"Student"}</b>{a.college?` · ${a.college}`:""}<br/><small>{a.response==="ACCEPTED"?"Accepted":"Declined"}{a.eagerness?<> · <span className={`eagerTag e-${a.eagerness.toLowerCase()}`}>{(EAGER.find(x=>x[0]===a.eagerness)||["",a.eagerness])[1]} eagerness</span></>:""}{a.source==="MANUAL"?" · added manually":""}</small></span>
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
const contribMeta = c => [(CATEGORIES.find(x => x[0] === c.category) || [0, "Other"])[1], c.year ? String(c.year) : c.date, c.place,
  c.count ? `${c.count} ${c.category === "TELE_VERIFICATION" ? (c.count === 1 ? "call" : "calls") : (c.count === 1 ? "verification" : "verifications")}` : null,
  c.period, c.description].filter(Boolean).join(" · ");

function YearSummary({ list }) {
  const by = {};
  for (const c of list) {
    if (!c.year || !YEARLY.includes(c.category) || c.status === "REJECTED") continue;
    const y = by[c.year] || (by[c.year] = { pv: 0, places: 0, calls: 0 });
    if (c.category === "PHYSICAL_VERIFICATION") { y.pv += c.count || 0; y.places++; } else y.calls += c.count || 0;
  }
  const years = Object.keys(by).sort();
  if (!years.length) return null;
  return <div className="yrSummary">{years.map(y => <div key={y}><b>{y}</b>
    <span>{by[y].pv} physical{by[y].places ? ` · ${by[y].places} place${by[y].places === 1 ? "" : "s"}` : ""}</span><span>{by[y].calls} tele calls</span></div>)}</div>;
}

/* ---------- contribution wizard: one kind of work per step, save each, check, submit ---------- */
const URL_HINT = "https://drive.google.com/...";
const WIZ = [
  { k: "PHYSICAL_VERIFICATION", title: "Physical verification", q: "Did you visit families to verify them? Add each place.", item: "Place", add: "+ Add another place",
    fields: [["year", "Year"], ["place", "Place", "e.g. Tambaram"], ["count", "How many physical verifications", "e.g. 5", "number"], ["proofUrl", "Photos link (Google Drive, optional)", URL_HINT, "url"]], need: ["year", "place", "count"] },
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
    case "PHYSICAL_VERIFICATION": return [c.year, c.place, plural(Number(c.count), "verification", "verifications"), c.proofUrl && "photos linked"];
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
  const top = useRef(null);
  useEffect(() => { api("/api/student/contributions/years").then(setYears).catch(e => setErr(e.message)); }, []);
  useEffect(() => { if (top.current) top.current.scrollIntoView({ behavior: "smooth", block: "start" }); }, [step]);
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
    try { await api("/api/student/contributions/batch", { method: "POST", body: JSON.stringify({ entries }) }); localStorage.removeItem(draftKey); onSubmitted(); }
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
      {[...WIZ.map(w => w.title), "Check & submit"].map((t, i) => { const n = i < WIZ.length ? (cards[WIZ[i].k] || []).length : 0;
        return <li key={t} className={i === step ? "now" : i < step ? "done" : ""}>
          <button type="button" onClick={() => go(i)} aria-current={i === step ? "step" : undefined}><i>{i < step ? "✓" : i + 1}</i><span>{t}</span>{n > 0 && <em>{n}</em>}</button></li>; })}
    </ol>
    {s ? <section className="wizCard" key={s.k}>
      <div className="wizHead"><span className={`cIcon c-${s.k.toLowerCase()}`}><svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={CAT_ICONS[s.k]}/></svg></span>
        <div><p className="wizKicker">Step {step + 1} of {WIZ.length + 1}</p><h3>{s.title}</h3><span>{s.q}</span></div></div>
      {list.length === 0 && <div className="wizEmpty">Nothing added yet. Add one below, or skip this step if you did not do it.</div>}
      {list.map((c, i) => <div className="placeCard" key={i}>
        <div className="placeTop"><b>{s.item} {i + 1}</b><button type="button" className="busyX" aria-label={`Remove ${s.item} ${i + 1}`} onClick={() => setCards({ ...cards, [s.k]: list.filter((_, j) => j !== i) })}>&#10005;</button></div>
        {s.pair ? <><div className="pairRow">{s.fields.slice(0, 2).map(fd => field(c, i, fd))}</div>{s.fields.slice(2).map(fd => field(c, i, fd))}</> : s.fields.map(fd => field(c, i, fd))}
      </div>)}
      <button type="button" className="addPlace" onClick={() => setCards({ ...cards, [s.k]: [...list, blank(s)] })}>{s.add}</button>
      {err && <p className="formError">{err}</p>}
      <div className="wizFoot">
        <button type="button" className="btn" disabled={step === 0} onClick={() => go(step - 1)}>&larr; Back</button>
        <span className="wizSaved">{savedAt ? `✓ Saved at ${savedAt.toLocaleTimeString([], { hour: "numeric", minute: "2-digit" })}` : ""}</span>
        <button type="button" className="btn" onClick={saveStep}>Save</button>
        <button type="button" className="joinBtn sm" onClick={() => go(step + 1)}>{list.some(c => !isEmpty(s, c)) ? "Save & next →" : "Skip →"}</button>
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

function SubmittedView({ profile, contributions, onAddMore }) {
  const n = st => contributions.filter(c => c.status === st).length;
  return <div className="subWrap">
    <div className="subCard">
      <div className="subTick" aria-hidden="true"><svg viewBox="0 0 52 52"><circle cx="26" cy="26" r="24"/><path d="M15 27l7 7 15-16"/></svg></div>
      <p className="wizKicker">Contribution</p>
      <h2>Submitted</h2>
      <p>{profile.status === "VERIFIED" ? "You are a verified volunteer. Each contribution is counted once your zone in-charge accepts it."
        : `Your anchor at ${profile.college} will check your details. Events unlock as soon as you are approved.`}</p>
      <div className="subStats"><span><b>{n("PENDING")}</b>In review</span><span><b>{n("VERIFIED")}</b>Accepted</span><span><b>{n("REJECTED")}</b>Need changes</span></div>
      <YearSummary list={contributions}/>
      <button type="button" className="btn" onClick={onAddMore}>+ Add more contributions</button>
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
  return <div className={`celeb ${phase}`} role="dialog" aria-modal="true" aria-label="Congratulations">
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
    {phase === "gold" && <div className="confetti" aria-hidden="true">{Array.from({ length: 70 }).map((_, i) =>
      <i key={i} style={{ "--x": `${Math.random() * 100}vw`, "--d": `${Math.random() * 0.9}s`, "--t": `${2.2 + Math.random() * 1.8}s`, "--r": `${Math.random() * 720 - 360}deg`, "--w": `${6 + Math.random() * 8}px` }}/>)}</div>}
    <div ref={host} className="dustHost"/>
    <button type="button" className="celebSkip" onClick={finish}>Skip &rarr;</button>
  </div>;
}

function StudentDashboard({me}) {
  const [profile,setProfile]=useState(null); const [contributions,setContributions]=useState([]);
  const [stats,setStats]=useState({submittedCount:0,verifiedCount:0,currentContributionUnlocked:false});
  const [addingMore,setAddingMore]=useState(false); const [celebrate,setCelebrate]=useState(false);
  const [notice,setNotice]=useState("");
  const [tab,setTab]=useState("profile"); const [contacts,setContacts]=useState(null);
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
  async function deleteContribution(id) {
    if(!(await askConfirm("Delete this pending contribution?",{title:"Delete contribution",confirmText:"Delete",danger:true}))) return;
    try { await api(`/api/student/contributions/${id}`,{method:"DELETE"}); setNotice("Contribution deleted"); load(); }
    catch(err){ setNotice(err.message); }
  }
  if (loadState==="loading") return <section className="panel" style={{margin:24}}><p className="muted">Loading your profile...</p></section>;
  if (loadState==="error") return <section className="panel" style={{margin:24}}><p className="formError">Could not reach the server. Your details are safe.</p><button className="btn primary" onClick={()=>{setLoadState("loading");load();}}>Try again</button></section>;
  if (!profile) return <ProfileForm onCreated={load}/>;
  const NAV=[["profile","profile","Profile"],["contribution","contribution","Contribution"],["events","events","Events"],["availability","availability","Availability"],["settings","settings","Settings"]];
  return <div className="plannerLayout">
    {celebrate && <Celebration name={(profile.name||"").split(" ")[0]} onDone={()=>{ localStorage.setItem(celebKey,"1"); setCelebrate(false); setTab("events"); window.scrollTo({top:0}); }}/>}
    <SideNav items={NAV} tab={tab} setTab={setTab} label="Student navigation"/>
    <div className="dashboardShell plannerContent">
    {tab==="settings" && <section className="panel settingsPanel">
      <p className="eyebrow">Settings</p><h2>Your details</h2>
      <AccountSettings profile={profile} me={me} onChanged={load}/>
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
            {contacts && contacts.verifiedBy && <div><span>Verified by</span><strong>{contacts.verifiedBy}</strong></div>}
          </div>
        </section>

        {contacts && (contacts.zone || contacts.anchor || contacts.zoneIncharge) && <section className="pcSection">
          <h3>Your Maatram team</h3>
          <div className="pcGrid">
            {contacts.zone && <div><span>Zone</span><strong>{contacts.zone}</strong></div>}
            {contacts.anchor && <div><span>Anchor</span><strong>{contacts.anchor}</strong></div>}
            {contacts.zoneIncharge && <div><span>Zone in-charge</span><strong>{contacts.zoneIncharge}</strong></div>}
          </div>
        </section>}

        <section className="pcSection">
          <h3>Contribution</h3>
          {(() => {
            const counts = stats.categoryCounts || {};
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
                    <strong className="cNum">{n}</strong>
                    <span className="cLabel">{label}</span>
                    <div className="cBar" aria-hidden="true"><i style={{ width: pct + "%" }}/></div>
                  </div>; })}
              </div>
            </>;
          })()}
        </section>
      </div>
    </section>}
    {tab==="contribution" && <div className="ctab">
      <header className="ctHead">
        <div><p className="ctKicker">Contribution</p><h2>Share what you have done</h2>
          <p>Go step by step: physical verification, tele-verification, palm seeds, school visits and anything else. Save each step, check everything, then submit once.</p></div>
        <div className="ctSteps" aria-hidden="true"><span><i>1</i>Add</span><b/><span><i>2</i>Review</span><b/><span><i>3</i>Counted</span></div>
      </header>
      {notice && <Notice text={notice} onClose={()=>setNotice("")}/>}
      {(addingMore || contributions.filter(c=>c.kind!=="CURRENT").length===0)
        ? <ContributionWizard draftKey={`maatram_contrib_draft_${me?.id||me?.email||""}`} onSubmitted={()=>{setAddingMore(false); load(); window.scrollTo({top:0,behavior:"smooth"});}} onCancel={contributions.length?()=>setAddingMore(false):null}/>
        : <>
          <SubmittedView profile={profile} contributions={contributions} onAddMore={()=>setAddingMore(true)}/>
          <aside className="ctList subList">
            <h3>Your submissions</h3>
            <ol className="ctTimeline">{contributions.map(c=>{const st=c.status==="VERIFIED"?"accepted":c.status.toLowerCase();
              return <li key={c.id} className={`ctItem ${st}`}>
                <span className="ctDot" aria-hidden="true"/>
                <div className="ctBody">
                  <div className="ctTop"><strong>{c.title}</strong><span className={`ctStatus ${st}`}>{c.status==="VERIFIED"?"Accepted":c.status==="PENDING"?"In review":"Rejected"}</span></div>
                  <span className="ctMeta">{contribMeta(c)}</span>
                  {safeUrl(c.proofUrl) && <a className="proof" href={c.proofUrl} target="_blank" rel="noopener noreferrer">{c.category === "OTHER" ? "Link" : "Photos"}</a>}
                  {c.rejectReason && <span className="formError">Reason: {c.rejectReason}</span>}
                  {c.status==="PENDING" && <button type="button" className="ctDelete" onClick={()=>deleteContribution(c.id)}>Remove</button>}
                </div></li>;})}</ol>
          </aside>
        </>}
    </div>}
    {tab==="availability" && <StudentAvailability/>}
    {tab==="events" && (profile.status==="VERIFIED" ? <StudentEvents spocFor={stats.spocFor||[]} onSetAvailability={()=>setTab("availability")}/> :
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
      setForm({ ...blank, role: form.role }); setEmailTouched(false);
    } catch (err) { setNotice(err.message); }
  }
  return <>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <PageHead kicker="Officials" title="Add a team member" sub="Anchors verify students of one college, zone in-charges accept contributions of one zone, moderators have full access."/>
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

function OfficeDashboard({ me }) {
  const NAVS = {
    MODERATOR: [["profile", "profile", "Profile"], ["students", "students", "Students"], ["staff", "staff", "Officials"], ["events", "events", "Events"], ["reports", "reports", "Reports"], ["settings", "settings", "Settings"]],
    ANCHOR: [["profile", "profile", "Home"], ["verification", "verify", "Verification"], ["students", "students", "Students"], ["settings", "settings", "Settings"]],
    ZONE_INCHARGE: [["profile", "profile", "Home"], ["verification", "verify", "Verification"], ["students", "students", "Students"], ["settings", "settings", "Settings"]],
  };
  const items = NAVS[me.role] || [["profile", "profile", "Profile"], ["settings", "settings", "Settings"]];
  const [tab, setTab] = useState("profile");
  return <div className="plannerLayout">
    <SideNav items={items} tab={tab} setTab={setTab} label="Official navigation"/>
    <div className="plannerContent stackGap">
      {tab === "profile" && (me.role === "MODERATOR" ? <ModeratorProfile goTo={setTab}/> : <OfficeHome me={me} goTo={setTab}/>)}
      {tab === "verification" && (me.role === "ANCHOR" || me.role === "ZONE_INCHARGE") && <ReviewQueue me={me}/>}
      {tab === "students" && <StudentDirectory me={me}/>}
      {tab === "staff" && me.role === "MODERATOR" && <StaffAdmin/>}
      {tab === "reports" && me.role === "MODERATOR" && <Reports/>}
      {tab === "events" && me.role === "MODERATOR" && <OfficeEvents/>}
      {tab === "settings" && <section className="panel"><p className="eyebrow">Settings</p><h2>Account</h2>
        <div className="kv"><div><span>Email</span><strong>{me.email}</strong></div><div><span>Role</span><strong>{ROLE_LABEL[me.role] || me.role}</strong></div></div>
        {me.role === "MODERATOR" && <><h3 className="subhead">Edit profile</h3><EditOfficialProfile/></>}
        <h3 className="subhead">Change password</h3><ChangePassword/>
        <button className="btn" type="button" onClick={() => { localStorage.removeItem("maatram_token"); window.location.href = "/admin"; }}>Log out</button></section>}
    </div>
  </div>;
}

function Dashboard() {
  const navigate=useNavigate(); const [me,setMe]=useState(null); const [error,setError]=useState("");
  useEffect(()=>{
    api("/api/me").then(setMe).catch(err=>{
      setError(err.message);
      if(err.status===401 || err.status===403 || !localStorage.getItem("maatram_token")) {
        localStorage.removeItem("maatram_token");
        navigate("/login");
      }
    });
  },[]);
  function logout(){localStorage.removeItem("maatram_token");navigate("/login");}
  if(error && !me)return <main className="auth"><div className="card"><p>{error}</p><button onClick={logout}>Back to login</button></div></main>;
  if(!me)return <main className="auth"><p>Loading...</p></main>;
  const office=["MODERATOR","ANCHOR","ZONE_INCHARGE","SITE_INCHARGE"].includes(me.role);
  return <main>
    {!office && <header className="plannerHeader studentBar"><h1 title="Home" onClick={()=>window.location.assign("/")}><img src={logo} alt="Maatram Foundation"/><span>Student planner</span></h1><div className="headerRight"><Bell/><button className="plannerLogout" onClick={logout}>Logout</button></div></header>}
    {office && <header className="plannerHeader studentBar"><h1 role="link" tabIndex={0} title="Home" onClick={()=>window.location.assign("/")} onKeyDown={e=>e.key==="Enter"&&window.location.assign("/")}><img src={logo} alt="Maatram Foundation"/><span>Maatram Official</span></h1><div className="headerRight"><Bell/><button className="plannerLogout" onClick={logout}>Logout</button></div></header>}
    {office?<OfficeDashboard me={me}/>:<StudentDashboard me={me}/>}
  </main>;
}

function App() {
  return <BrowserRouter><DialogHost/><Routes>
    <Route path="/login" element={<AuthPage portal="STUDENT"/>}/>
    <Route path="/admin" element={<AuthPage portal="ADMIN"/>}/>
    <Route path="/" element={<Dashboard/>}/>
    <Route path="*" element={<Navigate to="/login" replace/>}/>
  </Routes></BrowserRouter>;
}

createRoot(document.getElementById("root")).render(<App/>);
