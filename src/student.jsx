import React, { Suspense, lazy, useEffect, useRef, useState } from "react";
import { loc } from "./words/words.js";
import { createPortal } from "react-dom";
import { api, dueText, Failed, fresh, last, localDate, Notice, safeUrl, showTick, Skeleton, snack, starPath, useMedia } from "./shared.jsx";
import { LangSwitch, Shell, useHashTab } from "./shell.jsx";
import { TodayCards, useToday } from "./checkin.jsx";
import { CATEGORIES, CAT_ICONS, contribMeta, CountUp, DeleteAccount, YearSummary } from "./parts.jsx";
import { StudentEvents, WaitingForVerification } from "./volunteering.jsx";
import { isGuest } from "./guest.js";

const Planner = lazy(() => import("./planner.jsx")), Turn = lazy(() => import("./turn.jsx"));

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
/** start: a profile the anchor sent back. Everything is filled in, so the student only corrects what is wrong. */
function ProfileForm({ onCreated, start, onCancel }) {
  const thisYear = new Date().getFullYear();
  const [step, setStep] = useState(0);
  const [form, setForm] = useState(() => start ? { name: start.name || "", phone: start.phone || "", college: start.college || "", degree: start.degree || "", branch: start.branch || "", batchStart: start.batchStart || null,
    lateral: !!start.batchStart && start.batchEnd - start.batchStart < (COURSES_FALLBACK.find(c => c.degree === start.degree)?.years ?? 0) } : { name: "", phone: "", college: "", degree: "", branch: "", batchStart: null, lateral: false });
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
      await api("/api/student/profile", { method: start ? "PUT" : "POST", body: JSON.stringify({
        name: form.name.trim(), degree: form.degree, branch: form.branch, college: form.college,
        batchStart: form.batchStart, batchEnd: endYear, lateral: form.lateral, phone: form.phone.replace(/[\s-]/g, "") }) });
      showTick("Profile sent to your anchor");
      onCreated();
    } catch (err) { setNotice(err.message); } finally { setSaving(false); }
  }
  return <div className="onboardForm obWizard">
    {start ? <div className="obHead"><h2>Correct your profile</h2><p className="muted">{start.rejectReason ? <>Your anchor wrote: <b>{start.rejectReason}</b></> : "Correct what is wrong. The rest can stay as it is."}</p></div>
      : <div className="obHead"><p className="eyebrow">Welcome to Maatram</p><h2>Set up your profile</h2><p className="muted">Four quick steps. Your college anchor checks it once, then the volunteering opens for you.</p></div>}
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
      {step > 0 ? <button type="button" className="btn" onClick={() => { setNotice(""); setStep(step - 1); }}>&larr; Back</button> : onCancel && <button type="button" className="btn" onClick={onCancel}>Cancel</button>}
      {step < 3 ? <button type="button" className="primaryButton" onClick={next}>Next &rarr;</button>
        : <button type="button" className="primaryButton" disabled={saving || !form.batchStart} onClick={submit}>{saving ? "Sending..." : "Send to my anchor"}</button>}
    </div>
    <p className="onboardHint">{start ? "Your anchor checks it again, and we tell you at once." : "These details are set once. Your college anchor checks them before the volunteering opens for you."}</p>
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
    <p className="muted">Name, college, branch, degree and batch are set once at sign-up and cannot be changed. Phone and email can be changed once a week{locked ? ` (next edit: ${next.toLocaleDateString(loc())})` : ""}.</p>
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
  const first = useRef(true);
  useEffect(() => { if (first.current) first.current = false; else top.current?.scrollIntoView({ block: "start" }); }, [step]);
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
        <span className="wizSaved">{savedAt ? "\u2713 Kept on this phone" : ""}</span>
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
        : `Your anchor at ${profile.college} will check your details. The volunteering opens for you as soon as you are approved.`}</p>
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
  g.fillText("You are now a verified Maatram volunteer.", w / 2, 206); g.fillText("All volunteering is open for you now.", w / 2, 228);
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
      cv.style.opacity = "0";
    }));
  });
  setTimeout(done, N * 38 + 1700);
}
function Celebration({ name, onDone }) {
  const [phase, setPhase] = useState("submitted"), phone = useMedia("(max-width: 899px)"); const card = useRef(null), host = useRef(null), finished = useRef(false);
  const finish = () => { if (!finished.current) { finished.current = true; onDone(); } };
  useEffect(() => {
    const t1 = setTimeout(() => setPhase("gold"), 1300);
    const t2 = setTimeout(async () => {
      if (!card.current) return;
      try { await document.fonts.ready; } catch {}
      const rect = card.current.getBoundingClientRect();
      setPhase("dust");
      if (phone) setTimeout(finish, 500); else dustify(drawCelebration(rect.width, rect.height, name), rect, host.current, finish);      // 36 moving layers are too much for a small phone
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
        <p>You are now a verified Maatram volunteer.<br/>All volunteering is open for you now.</p>
      </>}
    </div>}
    {phase === "gold" && <div className="celebRays" aria-hidden="true"/>}
    {phase === "gold" && <div className="confetti" aria-hidden="true">{Array.from({ length: phone ? 45 : 110 }).map((_, i) =>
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
const POPUP_TYPES = /ANNOUNCE|CONFIRM|DAY_BEFORE|SELECTED|WAITLIST|RELEASED|PROMOTED|OPEN_SEAT|CONTRIBUTION|AUTO_ENDS|AUTO_OFF/, WEEK_OVER = /^AUTO_(ENDS|OFF)$/;
const ANN_ART = {
  ann: <svg viewBox="0 0 48 48" width="42" height="42"><rect x="7" y="18" width="8" height="12" rx="2" className="aiFill"/><path d="M15 18L33 9V39L15 30Z" className="aiFill"/><path d="M13 30L16 39H20L18 30Z" className="aiFill"/><path d="M37 19Q40.5 24 37 29" className="aiWave"/><path d="M40.5 15Q47 24 40.5 33" className="aiWave w2"/></svg>,
  cal: <svg viewBox="0 0 48 48" width="42" height="42"><rect x="8" y="11" width="32" height="29" rx="5" className="aiFill"/><rect x="8" y="11" width="32" height="8" rx="4" className="aiTop"/><rect x="15" y="7" width="3.4" height="8" rx="1.7" className="aiFill"/><rect x="29.6" y="7" width="3.4" height="8" rx="1.7" className="aiFill"/><path d="M17 28.5L22 33.5L31.5 23.5" className="aiCheck"/></svg>,
  seat: <svg viewBox="0 0 48 48" width="42" height="42"><path d="M7 15H41V21A3.4 3.4 0 0 0 41 27.8V34H7V27.8A3.4 3.4 0 0 0 7 21Z" className="aiFill"/><path d="M30 16V33" className="aiDash"/><path d={starPath(19, 24.5, 5.5)} className="aiStar"/></svg>,
};
function AnnouncementPopup({ onOpenEvent }) {
  const [items, setItems] = useState([]); const [i, setI] = useState(0);
  useEffect(() => { api("/api/notifications").then(r => setItems((r.items || []).filter(n => !n.readAt && POPUP_TYPES.test(n.type || "") && Date.now() - new Date(n.createdAt) < 7 * 864e5).slice(0, 5))).catch(() => {}); }, []);
  if (!items.length || i >= items.length) return null;
  const n = items[i];
  const done = () => { api(`/api/notifications/${n.id}/read`, { method: "POST" }).catch(() => {}); setI(i + 1); };
  const isAnn = /ANNOUNCE/.test(n.type), week = WEEK_OVER.test(n.type || "");
  const oneMore = async () => { try { await (await import("./planner.jsx")).sayYesForMe({ week: true }); done(); } catch (e) { snack(e.message); } };
  const [head, ...rest] = String(n.message).split(": ");
  return createPortal(<div className="annBack" role="dialog" aria-modal="true" aria-label="Announcement">
    <div className="annCard" key={n.id}>
      <div className="annIcon" aria-hidden="true"><span>{isAnn ? ANN_ART.ann : n.type === "DAY_BEFORE" || week ? ANN_ART.cal : ANN_ART.seat}</span><i/><i/><i/></div>
      <p className="annKicker">{isAnn ? "Announcement" : n.type === "DAY_BEFORE" || week ? "Reminder" : "About your seat"}{items.length > 1 ? ` · ${i + 1} of ${items.length}` : ""}</p>
      {isAnn && rest.length ? <><h3>{head}</h3><p className="annMsg">{rest.join(": ")}</p></> : <p className="annMsg big">{n.message}</p>}
      <small className="muted">{dueText(n.createdAt)}</small>
      <PhoneAlerts compact/>
      <div className="annBtns">{week ? <button type="button" className="btn" onClick={done}>No, thank you</button> : n.eventId && <button type="button" className="btn" onClick={() => { done(); onOpenEvent(n.eventId); }}>Open it</button>}
        {week ? <button type="button" className="joinBtn" onClick={oneMore}>One more week</button> : <button type="button" className="joinBtn" onClick={done}>{i + 1 < items.length ? "Got it · next" : "Got it"}</button>}</div>
    </div>
  </div>, document.body);
}
export default function StudentDashboard({ me, onLogout, top }) {
  const guest = isGuest(me.email);
  const [today, loadToday, calm] = useToday(me, me.profileStatus === "VERIFIED"), wide = useMedia("(min-width: 900px)");
  const before = useRef(last("/api/student/dashboard")).current;                 // what we knew last time: the page is there at once
  const [profile,setProfile]=useState(before?.profile || null); const [mine,setContributions]=useState(null), contributions = mine || [];
  const [stats,setStats]=useState(before || {submittedCount:0,verifiedCount:0,currentContributionUnlocked:false});
  const [celebrate,setCelebrate]=useState(false);
  const [notice,setNotice]=useState("");
  const [tab, sub, goTab] = useHashTab("profile", ["profile","contribution","events","turn","availability","settings"]); const setTab = t => goTab(t);
  const [contacts,setContacts]=useState(null);
  const [loadState,setLoadState]=useState(before ? "ready" : "loading");
  async function load() {
    try { const dashboard=await fresh("/api/student/dashboard", { quiet: !!before }); setProfile(dashboard.profile); setStats(dashboard); setLoadState("ready"); }
    catch(err) {
      if (err.status===404) { setProfile(null); setLoadState("none"); }      // the server says: no profile yet -> show the form
      else if (err.status===401) onLogout();
      else setLoadState("error");                                            // network / server problem: never show the sign-up form
    }
  }
  const [lost, setLost] = useState(false), [correct, setCorrect] = useState(false);
  const more = () => { api("/api/student/contributions").then(l => { setContributions(l); setLost(false); }).catch(() => setLost(true)); api("/api/student/contacts").then(setContacts).catch(() => {}); };
  const reload = () => { load(); more(); };
  useEffect(reload, []);
  useEffect(() => { const t = setTimeout(() => { import("./planner.jsx").catch(() => {}); import("./turn.jsx").catch(() => {}); }, 2000); return () => clearTimeout(t); }, []);        // so the calendar opens at once
  const celebKey = `maatram_celebrated_${me?.id||me?.email||""}`;
  useEffect(()=>{ if (!guest && profile && profile.status==="VERIFIED" && !localStorage.getItem(celebKey)) setCelebrate(true); },[profile]);
  const verified = (profile?.status || me.profileStatus)==="VERIFIED";
  const NAV=[["profile","profile","Profile"],["contribution","contribution","Contribution"],["events","events","Volunteering"],["turn","turn","My turn"],["availability","availability","Availability"],["settings","settings","Settings"]]
    .filter(([k])=>k!==(verified ? "contribution" : "turn"));   // once verified, contributions come from the volunteering itself, and the count begins
  const frame = { top, lang: true, onLogout, title: "Student planner", person: profile?.name || me.name, detail: profile?.college || me.college };
  if (loadState==="none") return <Shell {...frame}><ProfileForm onCreated={reload}/></Shell>;
  if (guest) return <Shell {...frame} title="Practice run" detail="" onLogout={null}>
    <TodayCards key="today" today={today} load={loadToday} onOpen={id => goTab("events", String(id))}/>
    <StudentEvents openId={tab === "events" ? sub : null} onOpen={id => goTab("events", String(id))} onBack={() => goTab("events")} onLost={() => goTab("events", null, true)} onMoved={loadToday}/></Shell>;
  if (profile?.status === "REJECTED" && correct) return <Shell {...frame}><ProfileForm start={profile} onCancel={() => setCorrect(false)} onCreated={() => { setCorrect(false); reload(); window.scrollTo(0, 0); }}/></Shell>;
  if (!profile) return <Shell {...frame} items={NAV} tab={tab} go={goTab}><TodayCards key="today" today={today} load={loadToday} onOpen={id => goTab("events", String(id))}/>{loadState==="error"
    ? <section className="panel"><p className="formError">Could not reach the server. Your details are safe.</p><button className="btn primary" onClick={()=>{setLoadState("loading");reload();}}>Try again</button></section> : <section className="panel"><Skeleton rows={4}/></section>}</Shell>;
  return <Shell {...frame} items={NAV} tab={tab} go={goTab} story={<GrowStory key={tab}/>} onNotice={n => n.eventId ? goTab("events", String(n.eventId)) : goTab("availability")}>
    {!celebrate && calm && profile.status==="VERIFIED" && <AnnouncementPopup onOpenEvent={id => goTab("events", String(id))}/>}
    {celebrate && <Celebration name={(profile.name||"").split(" ")[0]} onDone={()=>{ localStorage.setItem(celebKey,"1"); setCelebrate(false); setTab("events"); }}/>}
    {profile.status === "REJECTED" && <section className="nu card sentBack" role="status"><div><h2>Your anchor sent your profile back</h2><p>{profile.rejectReason || "Something in it is not right yet."}</p></div><button type="button" className="b dark" onClick={() => { setCorrect(true); window.scrollTo(0, 0); }}>Correct it</button></section>}
    {!celebrate && <TodayCards key="today" today={today} load={loadToday} onOpen={id => goTab("events", String(id))}/>}
    {tab==="settings" && <section className="panel settingsPanel">
      <p className="eyebrow">Settings</p><div className="langRow"><h2>Language</h2><LangSwitch/></div><h2>Your details</h2>
      <AccountSettings profile={profile} me={me} onChanged={reload}/>
      <div className="endRow"><button className="btn" type="button" onClick={onLogout}>Log out</button></div>
      <DeleteAccount role="STUDENT"/>
    </section>}
    {tab==="profile" && <section className="profileCard fancy">
      <header className="pcBanner">
        <div className="pcAvatar">{profile.name.split(" ").map(n=>n[0]).slice(0,2).join("").toUpperCase()}</div>
        <div className="pcWho">
          <h1>{profile.name}</h1>
          <p>{profile.college}</p>
          <div className="pcTags"><span className={`status ${profile.status.toLowerCase()}`}>{profile.status}</span>
            {profile.batchStart && profile.batchEnd && <span className="pcTag">Batch {profile.batchStart}-{profile.batchEnd}</span>}
            {stats.isSpoc && <span className="pcTag spoc">SPOC: {(stats.spocFor||[])[0]}{(stats.spocFor||[]).length>1?` +${stats.spocFor.length-1}`:""}</span>}</div>
        </div>
        {wide && <><div className="pcFloat" aria-hidden="true">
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
        </div></>}
      </header>

      <div className="pcBody">
        <section className="pcSection">
          <h3>About</h3>
          <div className="pcGrid">
            <div><span>Degree</span><strong>{profile.degree}</strong></div>
            <div><span>Branch</span><strong>{profile.branch}</strong></div>
            <div><span>Email</span><strong>{me.email}</strong></div>
            {profile.phone && <div><span>Phone</span><strong>{profile.phone}</strong></div>}
            {contacts && contacts.memberSince && <div><span>Member since</span><strong>{new Date(contacts.memberSince).toLocaleDateString(loc(),{day:"numeric",month:"short",year:"numeric"})}</strong></div>}
            {contacts && contacts.verifiedOn && <div><span>Verified on</span><strong>{new Date(contacts.verifiedOn).toLocaleDateString(loc(),{day:"numeric",month:"short",year:"numeric"})}</strong></div>}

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
                    <ol className="cMiles">{MILESTONES.map(m => <li key={m} className={total >= m ? "done" : ""} aria-label={`${m}${total >= m ? ", reached" : ""}`}><i>{total >= m ? "\u2713" : m}</i></li>)}</ol>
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
      {mine===null ? (lost ? <Failed onRetry={reload}/> : <Skeleton rows={3}/>) : contributions.filter(c=>c.kind==="PREVIOUS").length===0
        ? <ContributionWizard draftKey={`maatram_contrib_draft_${me?.id||me?.email||""}`} onSubmitted={()=>{ reload(); window.scrollTo(0,0); }}/>
        : <>
          <SubmittedView profile={profile} contributions={contributions}/>
          <MySubmissions list={contributions.filter(c=>c.kind==="PREVIOUS")} onChanged={reload}/>
        </>}
    </div>}
    {tab==="profile" && <OutsideVolunteering locked={profile.status!=="VERIFIED"} list={contributions.filter(c=>c.kind==="OUTSIDE")} onAdded={reload}/>}
    {tab==="availability" && <Suspense fallback={<Skeleton rows={4}/>}><Planner onOpen={id => goTab("events", String(id))}/></Suspense>}
    {tab==="turn" && (profile.status==="VERIFIED" ? <Suspense fallback={<Skeleton rows={4}/>}><Turn onVolunteering={()=>setTab("events")}/></Suspense> : <WaitingForVerification status={profile.status} onProfile={()=>setTab("profile")}/>)}
    {tab==="events" && (profile.status==="VERIFIED" ? <StudentEvents spocFor={stats.spocFor||[]} onSetAvailability={()=>setTab("availability")} onTurn={()=>setTab("turn")} openId={sub} onOpen={id=>goTab("events", String(id))} onBack={()=>goTab("events")} onLost={()=>goTab("events", null, true)} onMoved={loadToday}/> :
      <WaitingForVerification status={profile.status} onProfile={()=>setTab("profile")}/>)}
  </Shell>;
}
