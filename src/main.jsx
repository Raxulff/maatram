import React, { Suspense, lazy, useEffect, useState } from "react";
import { createRoot } from "react-dom/client";
import "@fontsource-variable/plus-jakarta-sans";
import "@fontsource-variable/fraunces";
import { fresh, last, leaveGuest, api, loginPath, signOut, isDemoEmail, DialogHost, TickHost, SnackHost, Skeleton } from "./shared.jsx";
import { LangSwitch, Shell } from "./shell.jsx";
import { missed, on, onChange, refresh, useWanted } from "./words/words.js";
import { CheckInPage, Arrived, finishHold, savedHold } from "./checkin.jsx";
import { go, usePath } from "./router.jsx";
import { isGuest } from "./guest.js";
import logo from "./assets/maatram-logo.webp";
import "./styles.css";
import "./next.css";

const studentPages = () => import("./student.jsx"), officePages = () => import("./office.jsx"), StudentDashboard = lazy(studentPages), OfficeDashboard = lazy(officePages);
const openPages = () => import("./open.jsx"), CheckCertificate = lazy(() => openPages().then(m => ({ default: m.CheckCertificate }))), Impact = lazy(() => openPages().then(m => ({ default: m.Impact }))), JoinPractice = lazy(() => openPages().then(m => ({ default: m.JoinPractice }))), Ask = lazy(() => import("./ask.jsx").then(m => ({ default: m.AskPage })));
if (localStorage.getItem("maatram_token")) (localStorage.getItem("maatram_portal") === "ADMIN" ? officePages : studentPages)().catch(() => {});        // while the server is asked who this is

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
  const isAdmin = portal === "ADMIN";
  // already signed in: straight to the planner (a sign-in that no longer works is cleared there)
  useEffect(() => { if (localStorage.getItem("maatram_token") && !window.location.search.includes("mode=register")) go("/", { replace: true }); }, []);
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
  const [scanned] = useState(() => isAdmin ? null : savedHold());

  function switchMode(m) { setMode(m); setError(""); setInfo(""); setSent(false); setCode(""); setPassword(""); setConfirm(""); setDevOtp(""); }
  function finish(result) { localStorage.setItem("maatram_token", result.token); go("/", { replace: true }); }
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
      {!isAdmin && <LangSwitch className="atTop"/>}
      <div className="authLogo"><img src={logo} alt="Maatram Foundation"/><h1>{title}</h1></div>
      {scanned && <p className="nu heldScan" role="status"><b>Your scan is saved</b>{scanned.title}. Sign in and you are marked present.</p>}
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
      <a className="impactLink" href="/ask" onClick={e => { e.preventDefault(); go("/ask"); }}>Judge or guest? Ask the AI how it works &rarr;</a>
      <a className="impactLink" href="/impact" onClick={e => { e.preventDefault(); go("/impact"); }}>What our students did together &rarr;</a>
    </section>
  </main>;
}
function Dashboard() {
  const [me, setMe] = useState(() => savedHold() ? null : last("/api/me")); const [error, setError] = useState(""); const [arrived, setArrived] = useState(null);
  function logout() { if (localStorage.getItem("maatram_before")) { window.location.href = leaveGuest(); return; } signOut(); go(loginPath(), { replace: true }); }
  async function load() {
    if (!localStorage.getItem("maatram_token")) { logout(); return; }          // not signed in: no need to ask the server
    setError("");
    try {
      const m = await fresh("/api/me", { quiet: !!me });
      if (!isDemoEmail(m.email) && !isGuest(m.email)) localStorage.setItem("maatram_portal", m.role === "STUDENT" ? "STUDENT" : "ADMIN");
      sessionStorage.setItem("maatram_office", m.role === "STUDENT" ? "" : "1");
      if (m.role === "STUDENT" && savedHold()) setArrived(await finishHold());
      setMe(m); refresh();
    } catch (err) {
      if (err.status === 401 || err.status === 403) logout();                  // the server says this sign-in is no longer good
      else setError(err.message);                                              // the server is slow or away: keep the sign-in
    }
  }
  useEffect(() => { load(); }, []);
  if (error && !me) return <main className="auth"><div className="card"><p>{error}</p><p className="muted">You are still signed in.</p><button onClick={load}>Try again</button> <button className="linkBtn" onClick={logout}>Log out</button></div></main>;
  const wait = <Shell wait title="Maatram"><section className="panel"><Skeleton rows={4}/></section></Shell>;
  if (!me) return wait;
  if (arrived) return <Arrived r={arrived} onDone={() => { if (arrived.eventId && arrived.result !== "NO") window.location.hash = `#/events/${arrived.eventId}`; setArrived(null); }} done="Open my planner"/>;
  const demo = isGuest(me.email) ? <div className="demoBanner"><span><b>Practice run</b><i> · you are a guest</i>, nothing here counts</span><button type="button" onClick={logout}>Leave</button></div> : isDemoEmail(me.email) && <div className="demoBanner"><span><b>Demo mode</b><i> · look around freely</i>, nothing is saved</span><button type="button" onClick={logout}>Leave demo</button></div>;
  const Page = me.role === "STUDENT" ? StudentDashboard : OfficeDashboard;
  return <Suspense fallback={wait}><Page me={me} onLogout={logout} top={demo}/></Suspense>;
}
/* One broken screen must never leave an empty page. */
class Safe extends React.Component {
  state = { error: null };
  static getDerivedStateFromError(error) { return { error }; }
  render() {
    return !this.state.error ? this.props.children : <main className="auth"><div className="card"><h2>Something went wrong on this page</h2><p className="muted">Nothing is lost. Open the page again.</p>
      <button type="button" className="btn primary" onClick={() => window.location.reload()}>Open again</button></div></main>;
  }
}
function App() {
  const path = usePath(), scan = /^\/c\/([^/]+)$/.exec(path), proof = /^\/v\/([^/]+)$/.exec(path), join = /^\/p\/([^/]+)$/.exec(path), known = !!(scan || proof || join) || ["/", "/login", "/admin", "/impact", "/ask"].includes(path);
  useEffect(() => { if (!known) go("/login", { replace: true }); }, [known]);
  useEffect(() => { refresh(); }, [path]);                                   // the officials' pages are in English
  return <Safe><DialogHost/><TickHost/><SnackHost/>
    {scan ? <CheckInPage code={scan[1]}/> : path === "/login" ? <AuthPage key="student" portal="STUDENT"/> : path === "/admin" ? <AuthPage key="admin" portal="ADMIN"/> : path === "/" ? <Dashboard/> : <Suspense fallback={null}>{proof ? <CheckCertificate number={proof[1]}/> : join ? <JoinPractice code={join[1]}/> : path === "/impact" ? <Impact/> : path === "/ask" ? <Ask/> : null}</Suspense>}</Safe>;
}
/* After an update an open page may ask for a file that is gone: load the new page once. */
window.addEventListener("vite:preloadError", e => {
  const at = Number(sessionStorage.getItem("maatram_fresh")) || 0; if (Date.now() - at < 60000 || navigator.onLine === false) return;
  sessionStorage.setItem("maatram_fresh", Date.now()); e.preventDefault(); window.location.reload();
});
/* Keeps the files of the site on the phone, so it opens at once and also without internet. */
if (import.meta.env.PROD && "serviceWorker" in navigator) window.addEventListener("load", () => setTimeout(async () => {
  try {
    await navigator.serviceWorker.register("/sw.js");
    (await navigator.serviceWorker.ready).active.postMessage({ keep: performance.getEntriesByType("resource").map(r => r.name).filter(n => n.startsWith(window.location.origin + "/assets/")) });
  } catch {}
}, 2500));

const root = createRoot(document.getElementById("root")), draw = () => root.render(<App key={on() ? "ta" : "en"}/>);
onChange(draw); useWanted().finally(draw);
if (import.meta.env.DEV) window.maatramMissing = missed;                     // which texts the Tamil list does not have yet
