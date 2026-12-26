import React, { Suspense, lazy, useEffect, useState } from "react";
import { loc } from "./words/words.js";
import { createPortal } from "react-dom";
import { api, askConfirm, Failed, fresh, last, askText, downloadFile, ExcelButton, fmt, longDay, niceDay, Notice, pct, safeUrl, saveFile, showTick, shownEmail, Skeleton, useBackToClose } from "./shared.jsx";
import { Shell, useHashTab } from "./shell.jsx";
import { Badge, CAT_ICONS, contribMeta, Count, DateTile, Ico, CountUp, DeleteAccount, EAGER, eagerName, Kpi, PageHead, STATUS_TEXT, TickMark, YearSummary } from "./parts.jsx";
import OfficeVolunteering from "./office-events.jsx";
import { Passbook } from "./turn.jsx";

/* Everything for officials: anchors, zone in-charges and the Maatram office. Loaded only when an official signs in. */
const Attendance = lazy(() => import("./attendance.jsx")), Practice = lazy(() => import("./practice.jsx"));

/* ---------- anchor / zone in-charge home ---------- */
/* What each role does, and what the website does for them. */
const ROLE_FLOW = {
  ANCHOR: [["you", "Verify new students", "Open the profile, tick the checklist, verify. About a minute each."],
    ["auto", "Students keep themselves ready", "The website reminds students every week to tick their free days."],
    ["auto", "Everybody gets a turn", "Whoever went last time lets the others go first. Under Students you see how long each one has waited."],
    ["auto", "Files come to you", "Download your college's students and their volunteering as Excel whenever you want."]],
  ZONE_INCHARGE: [["you", "Plan a volunteering", "Pick a template and the best day. Publish."],
    ["auto", "Students join and confirm", "Everybody gets a turn: whoever went last time lets the others go first. A seat nobody confirms goes to the next one."],
    ["you", "Show one QR at the venue", "Attendance opens by itself an hour before. Students scan your QR and are present."],
    ["auto", "Report arrives", "It finishes by itself and the Excel report is ready for you."]],
};
function RoleFlow({ role, goTo }) {
  const steps = ROLE_FLOW[role]; if (!steps) return null;
  return <section className="panel flowPanel"><div className="panelTop"><h3 className="secTitle">How it works for you</h3>{role === "ZONE_INCHARGE" && <button type="button" className="btn" onClick={() => goTo("practice")}>See it with sample students</button>}</div>
    <ol className="flowSteps">{steps.map(([who, t, d], i) => <li key={t} className={who} style={{ animationDelay: `${i * 120}ms` }}>
      <span className="flowNum">{who === "auto" ? "⚡" : i + 1}</span><b>{t}</b><p>{d}</p><em>{who === "auto" ? "Automatic" : "You"}</em></li>)}</ol></section>;
}
function OfficeHome({ me, goTo }) {
  const [h, setH] = useState(() => last("/api/office/home")); const [msg, setMsg] = useState(""); const [busy, setBusy] = useState(false);
  const [failed, setFailed] = useState(false), load = () => fresh("/api/office/home", { quiet: !!h }).then(x => { setH(x); setFailed(false); }).catch(() => setFailed(true));
  useEffect(() => { load(); }, []);
  const isAnchor = me.role === "ANCHOR";
  if (!h) return failed ? <Failed onRetry={load}/> : <section className="panel"><Skeleton rows={4}/></section>;
  const todo = isAnchor ? h.pendingProfiles || 0 : h.pendingContributions || 0;
  const evs = h.upcomingEvents || [];
  async function remind() {
    setBusy(true); setMsg("");
    try { const r = await api("/api/office/remind-availability", { method: "POST" }); if (r.sent) showTick(`Reminder sent to ${r.sent}`); setMsg(r.sent ? `Reminder sent to ${r.sent} student${r.sent === 1 ? "" : "s"}.` : "Everyone is ready."); }
    catch (e) { setMsg(e.message); } finally { setBusy(false); }
  }
  return <>
    <PageHead art="shield" kicker={isAnchor ? "Anchor" : "Zone in-charge"} title={isAnchor ? me.college : h.zone || me.zone}
      sub={isAnchor ? `${h.zone || "No zone yet"} · you only verify new students. The rest is automatic.` : `${(h.colleges || []).length} colleges · plan volunteering and show the QR at the venue. The rest is automatic.`}/>
    <section className={`todoHero ${todo ? "" : "done"}`}>
      {todo ? <><div className="todoNum"><CountUp value={todo}/></div>
        <div className="grow"><b>{isAnchor ? `student${todo === 1 ? "" : "s"} waiting for you` : `volunteering claim${todo === 1 ? "" : "s"} to check`}</b><p>{isAnchor ? "One at a time: open, tick, verify. The next one opens by itself." : "Outside-Maatram work your students claimed."}</p></div>
        <button type="button" className="joinBtn" onClick={() => goTo("verification")}>Start &rarr;</button></>
      : <><div className="todoNum ok">&#10003;</div><div className="grow"><b>Nothing to do right now</b><p>{isAnchor ? "No student is waiting. You get a notification when someone signs up." : "No claims are waiting."}</p></div>
        {!isAnchor && <button type="button" className="joinBtn" onClick={() => goTo("events", "new")}>+ New volunteering</button>}</>}
    </section>
    <div className="kpiRow three">
      <Kpi label="Verified students" value={h.verified} hint={`of ${h.students} students`}/>
      <Kpi label="Ready to volunteer" value={h.availabilitySet} hint={`${pct(h.availabilitySet, h.verified)}% shared free days`}/>
      <Kpi label="Coming up" value={evs.length} hint="volunteering"/>
    </div>
    {h.samples > 0 && <p className="sampleNote"><b>{h.samples} of these {h.students} students are samples</b> the app made for presentations. {h.students - h.samples} are real.</p>}
    <RoleFlow role={me.role} goTo={goTo}/>
    <div className="homeGrid">
      <section className="panel">
        <h3 className="secTitle">Coming up</h3>
        {evs.length === 0 ? <p className="muted">No volunteering coming up for your {isAnchor ? "college" : "zone"}.</p> :
          <ul className="nu vtList homeUp">{evs.slice(0, 5).map(e => { const line = <><DateTile iso={e.startAt}/><span className="vtMain"><span className="vtTop"><b>{e.title}</b></span>
              <span className="vtFacts"><span><Ico n="pin"/>{e.venue}</span></span><span className="vtSum">{e.selected > 0 ? `${e.selected} going${e.waitlisted > 0 ? `, ${e.waitlisted} waiting` : ""}` : STATUS_TEXT[e.status] || e.status}</span></span></>;
            return <li key={e.id}>{isAnchor ? <div className="vt">{line}</div> : <button type="button" className="vt" onClick={() => goTo("events", String(e.id))}>{line}<i className="go" aria-hidden="true">&rsaquo;</i></button>}</li>; })}</ul>}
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
            <div><strong>{c.name || (c.role === "ANCHOR" ? c.college : c.zone)}</strong>{c.phone ? <a href={`tel:${c.phone}`}>{c.phone}</a> : <a href={`mailto:${c.email}`}>{c.email}</a>}</div></li>)}</ul>}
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
  const [failed, setFailed] = useState(false);
  async function load() {
    try {
      if (showProfiles) setProfiles(await api("/api/moderator/profiles/pending"));
      setContributions(await api("/api/office/contributions/pending")); setFailed(false);
    } catch { setFailed(true); }                    // "All caught up" is only said when the server said so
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
      <div className="phCount"><b>{(isZone ? contributions : profiles)?.length ?? "–"}</b><span>waiting</span></div>
    </PageHead>
    <Notice text={notice} onClose={() => setNotice("")}/>
    {failed && <Failed onRetry={load}/>}
    <div className="toolbar">
      <input className="search" placeholder={isZone ? "Search student, college or title" : "Search name, branch or degree"} value={q} onChange={e => setQ(e.target.value)}/>
      {isZone && cColleges.length > 1 && <select className="sel" value={college} onChange={e => setCollege(e.target.value)} aria-label="Filter by college">
        <option value="">All colleges ({cColleges.length})</option>{cColleges.map(c => <option key={c} value={c}>{c}</option>)}</select>}
    </div>

    {showProfiles && <section className="panel">
      <h3 className="secTitle">Student profiles <span className="countPill">{pList.length}</span></h3>
      {profiles === null ? !failed && <Skeleton/> : pList.length === 0 ? <div className="allDone"><span>&#10003;</span><b>All caught up</b><p>No student is waiting for verification.</p></div> :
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
        <small className="muted">{isZone ? "outside-Maatram claims from your zone" : "the one-time entries your students made before verification"}</small></h3>
      {contributions === null ? !failed && <Skeleton/> : cList.length === 0 ? <div className="allDone"><span>&#10003;</span><b>All caught up</b><p>No contribution is waiting.</p></div> :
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
  const [rows, setRows] = useState(() => last("/api/office/students")); const [q, setQ] = useState(""); const [st, setSt] = useState("ALL");
  const [openId, setOpenId] = useState(null); const [notice, setNotice] = useState(""); const [limit, setLimit] = useState(60); const [waited, setWaited] = useState(false);
  const [failed, setFailed] = useState(false);
  async function load() { try { setRows(await fresh("/api/office/students", { quiet: !!rows })); setFailed(false); } catch { setFailed(true); } }
  useEffect(() => { load(); }, []);
  useEffect(() => { setLimit(60); }, [q, st]);
  const tone = { VERIFIED: "green", PENDING: "amber", REJECTED: "red" };
  const scope = me.role === "ANCHOR" ? me.college : me.role === "ZONE_INCHARGE" ? me.zone : "All colleges";
  const words = q.trim().toLowerCase().split(/\s+/).filter(Boolean);
  const all = rows || [];
  const list = all.filter(r => (st === "ALL" || r.status === st) &&
    words.every(w => `${r.name} ${shownEmail(r.email)} ${r.college} ${r.branch} ${r.degree} ${r.batch || ""} ${r.phone || ""}`.toLowerCase().includes(w)))
    .sort((a, b) => (waited ? (a.count ?? 1e6) - (b.count ?? 1e6) || (a.missed ?? 0) - (b.missed ?? 0) : 0) || a.name.localeCompare(b.name));
  const count = k => all.filter(r => k === "ALL" || r.status === k).length;
  return <>
    <PageHead art="people" kicker="Students" title="Your students" sub={`${scope} · ${rows ? `${all.length} student${all.length === 1 ? "" : "s"}${all.some(r => r.sample) ? `, ${all.filter(r => r.sample).length} of them samples` : ""} · ` : ""}tap a student to see their profile and contributions`}/>
    <Notice text={notice} onClose={() => setNotice("")}/>
    <section className="panel">
      <div className="bigSearch"><span aria-hidden="true">&#8981;</span><input placeholder="Search by name, college, branch, degree or batch..." value={q} onChange={e => setQ(e.target.value)}/>{q && <button type="button" className="toastClose" aria-label="Clear" onClick={() => setQ("")}>&#10005;</button>}</div>
      <div className="segTabs dirTabs" role="tablist">{[["ALL", "All"], ["VERIFIED", "Verified"], ["PENDING", "Waiting"], ["REJECTED", "Rejected"]].map(([k, label]) =>
        <button type="button" role="tab" aria-selected={st === k} key={k} className={st === k ? "on" : ""} onClick={() => setSt(k)}>{label}<b>{count(k)}</b></button>)}</div>
      {rows === null ? (failed ? <Failed onRetry={load}/> : <Skeleton rows={6}/>) : list.length === 0 ? <p className="muted center">{q ? `No students match "${q}".` : "No students here yet."}</p> :
        <>
          <div className="nu dirSort"><p className="muted resultCount">{list.length} student{list.length === 1 ? "" : "s"}{q || st !== "ALL" ? " found" : ""}</p>{all.some(r => r.count != null) && <div className="seg" role="radiogroup" aria-label="Order">{[[false, "A to Z"], [true, "Lowest count"]].map(([k, t]) => <button type="button" role="radio" key={t} aria-checked={waited === k} onClick={() => setWaited(k)}>{t}</button>)}</div>}</div>
          <ul className="rows dirList">{list.slice(0, limit).map(r => <li key={r.id}>
            <button type="button" className="dirRow" onClick={() => setOpenId(r.id)}>
              <span className="cAvatar">{r.name.split(" ").map(x => x[0]).slice(0, 2).join("").toUpperCase()}</span>
              <span className="rowMain grow"><strong>{r.name}{r.sample && <em className="sampleTag">Sample</em>}</strong>
                <span className="muted">{[r.college, r.degree, r.branch].filter(v => v && v !== "Not provided").join(" · ")}{r.batch ? ` · Batch ${r.batch}` : ""}</span></span>
              <span className="rowStats">{r.count != null && <Count n={r.count}/>}<Badge tone={tone[r.status] || "neutral"}>{r.status === "PENDING" ? "WAITING" : r.status}</Badge><span className="muted">{r.verifiedContributions} accepted</span><span className="dirGo" aria-hidden="true">&rsaquo;</span></span>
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
            {d.verifiedAt && <div className="fact"><span>Verified</span><b>{new Date(d.verifiedAt).toLocaleDateString(loc(), { day: "numeric", month: "short", year: "numeric" })}</b></div>}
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

          {d.account && <><h3 className="sheetH">Turn and points <small className="muted">the same count {d.name.split(" ")[0]} sees</small></h3>
            <div className="nu"><ul className="tnFacts"><li><b>{d.account.count}</b><span>{d.account.count === 1 ? "time there" : "times there"}{d.account.next ? `, with the seat at ${d.account.next}` : ""}</span></li><li><b>{d.account.points}</b><span>points{d.account.pointsHere > 0 ? `, ${d.account.pointsHere} of them for coming` : ""}</span></li>{d.account.noShows > 0 && <li className="bad"><b>{d.account.noShows}</b><span>{d.account.noShows === 1 ? "seat" : "seats"} missed</span></li>}</ul>{d.account.lines.length > 0 && <Passbook them lines={d.account.lines} most={5}/>}</div></>}

          <h3 className="sheetH">Volunteering <span className="countPill">{d.events.length}</span></h3>
          {d.events.length === 0 ? <p className="muted">Has not said yes to any volunteering yet.</p> :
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
const downloadCsv = name => downloadFile(`/api/office/reports/${name}`, name.startsWith("events/") ? `maatram-volunteering-${name.split("/")[1]}` : `maatram-${name === "events.csv" ? "volunteering.csv" : name}`);
const GROUPS = [["SELECTED", "Selected"], ["WAITLISTED", "Waiting list"], ["APPLIED", "Applied"], ["NOT_SELECTED", "Not selected"], ["DECLINED", "Declined"], ["REMOVED", "Removed"]];
function EventReport({ id, onClose, say }) {
  const [d, setD] = useState(null); const [g, setG] = useState("SELECTED");
  useEffect(() => { setD(null); api(`/api/office/reports/events/${id}`).then(x => { setD(x); const first = GROUPS.find(([k]) => x.rows.some(r => r.group === k)); setG(first ? first[0] : "SELECTED"); }).catch(e => say(e.message)); }, [id]);
  if (!d) return <div className="evReport"><Skeleton rows={5}/></div>;
  const rows = d.rows.filter(r => r.group === g);
  return <div className="evReport">
    <div className="panelTop"><div><strong className="erTitle">{d.title}</strong><span className="muted"> · {STATUS_TEXT[d.status] || d.status} · {d.capacity} seats + {d.buffer} waiting</span></div>
      <div className="erBtns"><button className="btn sm" onClick={() => downloadCsv(`events/${id}.csv`).catch(e => say(e.message))}>Download list</button><button className="panelClose" onClick={onClose}>Close &#10005;</button></div></div>
    <div className="segTabs" role="tablist">{GROUPS.map(([k, label]) => { const n = d.rows.filter(r => r.group === k).length; return n === 0 && k !== "SELECTED" && k !== "WAITLISTED" ? null :
      <button type="button" role="tab" aria-selected={g === k} key={k} className={g === k ? "on" : ""} onClick={() => setG(k)}>{label}<b>{n}</b></button>; })}</div>
    {rows.length === 0 ? <p className="muted center">{g === "WAITLISTED" ? "No one is on the waiting list." : "No students in this list."}</p> :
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
  const [failed, setFailed] = useState(false);
  const load = () => { setFailed(false); const no = () => setFailed(true);
    api("/api/office/reports/students-summary").then(setSum).catch(no); api("/api/office/reports/events").then(setEvents).catch(no); api("/api/office/reports/colleges").then(setColleges).catch(no); };
  useEffect(load, []);
  const dl = name => downloadCsv(name).catch(e => setMsg(e.message));
  const Bar = ({ v, t }) => <span className="miniBar" title={`${pct(v, t)}%`}><i style={{ width: `${pct(v, t)}%` }}/></span>;
  const breakdown = (title, obj) => <section className="panel">
    <h3 className="secTitle">{title}</h3>
    {!obj ? <Skeleton/> : <div className="tableWrap"><table className="table"><thead><tr><th>{title.includes("batch") ? "Batch" : "Zone"}</th><th>Students</th><th>Verified</th><th>Waiting</th><th style={{ width: "28%" }}>Verified share</th></tr></thead>
      <tbody>{Object.entries(obj).map(([k, v]) => <tr key={k}><td><b>{k}</b></td><td>{v.students}</td><td>{v.verified}</td><td>{v.pending}</td><td><Bar v={v.verified} t={v.students}/> <small className="muted">{pct(v.verified, v.students)}%</small></td></tr>)}</tbody></table></div>}
  </section>;
  return <>
    <PageHead kicker="Reports" title="How Maatram is doing" sub="Students, volunteering and colleges at a glance. Every list can be downloaded for Excel.">
      <div className="phBtns"><ExcelButton className="btn sm" path="/api/office/export/students.xlsx" name="maatram-students.xlsx" label="Students (Excel)"/><ExcelButton className="btn sm" path="/api/office/reports/events.xlsx" name="maatram-volunteering.xlsx" label="Volunteering (Excel)"/><button className="btn sm" onClick={() => dl("students.csv")}>Students CSV</button><button className="btn sm" onClick={() => dl("events.csv")}>Volunteering CSV</button><button className="btn sm" onClick={() => dl("colleges.csv")}>Colleges CSV</button></div>
    </PageHead>
    <Notice text={msg} onClose={() => setMsg("")}/>
    {failed && <Failed onRetry={load}/>}
    {sum?.samples > 0 && <p className="sampleNote"><b>Real or sample?</b> {sum.signedUp} students signed up themselves, {sum.listed} names come from your participant list, and {sum.samples} are samples the app made for presentations. The numbers below count all of them.</p>}
    <div className="kpiRow">
      <Kpi tone="gold" label="Students" value={sum?.total} hint={sum?.samples ? `${sum.samples} are samples` : "All batches"}/>
      <Kpi label="Verified" value={sum?.verified} hint={sum ? `${pct(sum.verified, sum.total)}% of students` : ""}/>
      <Kpi label="Waiting for anchors" value={sum?.pending}/>
      <Kpi label="Volunteering" value={events?.length} hint={events ? `${events.filter(e => e.status === "COMPLETED").length} finished` : ""}/>
    </div>
    <div className="homeGrid">{breakdown("Students by batch", sum?.byBatch)}{breakdown("Students by zone", sum?.byZone)}</div>
    <section className="panel">
      <h3 className="secTitle">Volunteering <small className="muted">open one to see who had a seat, the waiting list and attendance</small></h3>
      {!events ? <Skeleton/> : events.length === 0 ? <p className="muted">No volunteering yet.</p> :
        <div className="tableWrap"><table className="table clickable"><thead><tr><th>Volunteering</th><th>Status</th><th>Seats</th><th>Accepted</th><th>Selected</th><th>Waiting</th><th>Present</th><th>Attendance</th></tr></thead>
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
/* New passwords are made on this computer and are easy to read out: bakelo-4821-tirona */
const SYLLABLES = [..."bdfghjklmnprstvz"].flatMap(c => [..."aeiou"].map(v => c + v));
const newPassword = () => { const r = crypto.getRandomValues(new Uint32Array(7)), s = i => SYLLABLES[r[i] % SYLLABLES.length]; return `${s(0)}${s(1)}${s(2)}-${String(r[3] % 10000).padStart(4, "0")}-${s(4)}${s(5)}${s(6)}`; };
function NewPasswords({ list, me }) {
  const [n, setN] = useState(null), [msg, setMsg] = useState(""), others = list.filter(o => o.active && o.id !== me.id);
  if (!others.length) return null;
  async function all() {
    if (!(await askConfirm(`${others.length} officials get a new password and are signed out. The old passwords stop working at once. You get a file with the new ones: hand them out, then delete the file.`, { title: "New passwords for everybody?", confirmText: "Make new passwords", danger: true }))) return;
    const rows = []; let bad = ""; setMsg("");
    for (const o of others) {
      setN(rows.length); const password = newPassword();
      try { await api(`/api/office/staff/${o.id}/password`, { method: "POST", body: JSON.stringify({ password }) }); rows.push([ROLE_LABEL[o.role] || o.role, o.college || o.zone || "", o.name || "", o.email, password]); }
      catch (e) { bad = e.message; break; }
    }
    const cell = v => `"${String(v).replace(/"/g, '""')}"`;
    if (rows.length) saveFile(new Blob(["\uFEFF" + [["Role", "College or zone", "Name", "Sign-in email", "New password"], ...rows].map(r => r.map(cell).join(",")).join("\r\n")], { type: "text/csv" }), "maatram-new-passwords.csv");
    setN(null); setMsg(bad ? `Stopped after ${rows.length} of ${others.length}: ${bad} The file has the ones that are done. Press the button again for the rest.` : `${rows.length} new passwords are in the file you just got. Now change your own under Settings.`);
  }
  return <section className="panel"><h3 className="secTitle">New passwords</h3><p className="muted">If somebody saw the password list, give every official a new password in one go. You get a file to hand out.</p>
    <button type="button" className="btn" disabled={n !== null} onClick={all}>{n !== null ? `${n} of ${others.length} done…` : `New passwords for all ${others.length}`}</button>{msg && <p className="joinMsg ok" role="status">{msg}</p>}</section>;
}
const ROLE_LABEL = { MODERATOR: "Moderator", ANCHOR: "Anchor", ZONE_INCHARGE: "Zone in-charge", SITE_INCHARGE: "Site in-charge" };
function StaffAdmin({ me }) {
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
    {list && <NewPasswords list={list} me={me}/>}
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
  const since = p.memberSince ? new Date(p.memberSince).toLocaleDateString(loc(), { month: "long", year: "numeric" }) : "";
  const job = [p.jobTitle, p.company].filter(Boolean).join(" at ");
  const tiles = [["Volunteering organised", p.eventsOrganised], [g.samples ? `Students, ${g.samples} are samples` : "Students", g.students], ["Waiting for verification", g.waiting], ["Colleges", g.colleges]];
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
          <button type="button" className="quick" onClick={() => goTo("events", "new")}><b>+</b><span>Plan a volunteering</span></button>
          <button type="button" className="quick" onClick={() => goTo("staff")}><b>+</b><span>Add an official</span></button>
          <button type="button" className="quick" onClick={() => goTo("students")}><b>&#8981;</b><span>Find a student</span></button>
          <button type="button" className="quick" onClick={() => goTo("reports")}><b>&#9638;</b><span>View reports</span></button>
          <button type="button" className="quick" onClick={() => goTo("practice")}><b>&#9654;</b><span>Show how it works</span></button>
          <a className="quick" href="/impact"><b>&#9829;</b><span>Impact page</span></a>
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
  const [failed, setFailed] = useState(false), load = () => api("/api/office/messages").then(l => { setSent(l); setFailed(false); }).catch(() => setFailed(true));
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
      {sent === null ? (failed ? <Failed onRetry={load}/> : <Skeleton/>) : sent.length === 0 ? <p className="muted">No messages yet.</p> :
        <ul className="msgList">{sent.map(m => <li key={m.id}><p>{m.text}</p><small className="muted">{new Date(m.sentAt).toLocaleString(loc(), { day: "numeric", month: "short", hour: "numeric", minute: "2-digit" })} · {m.audience} · {m.recipients} students</small></li>)}</ul>}
    </section>
  </>;
}
export default function OfficeDashboard({ me, onLogout, top }) {
  const home = me.role === "MODERATOR" ? ["profile", "profile", "Profile"] : ["profile", "home", "Home"], [events, attendance, verification, students, staff, reports, messages, settings] =
    [["events", "events", "Volunteering"], ["attendance", "attendance", "Attendance"], ["verification", "verify", "Verification"], ["students", "students", "Students"], ["staff", "staff", "Officials"], ["reports", "reports", "Reports"], ["messages", "messages", "Messages"], ["settings", "settings", "Settings"]];
  const NAVS = { MODERATOR: [home, events, attendance, students, staff, reports, messages, settings], ANCHOR: [home, verification, students, messages, settings], ZONE_INCHARGE: [home, events, attendance, verification, students, messages, settings] };
  const items = NAVS[me.role] || [home, settings];
  const [tab, sub, goTab] = useHashTab("profile", ["profile", "students", "staff", "events", "reports", "settings", "verification", "attendance", "messages", "practice"]);
  const role = ROLE_LABEL[me.role] || me.role;
  return <Shell top={top} onLogout={onLogout} title="Maatram official" person={me.name || role} detail={[me.name && role, me.zone || me.college].filter(Boolean).join(" · ")} items={items} tab={tab} go={goTab}
    onNotice={n => items.includes(events) ? goTab(/REPORT|ATTENDANCE/.test(n.type || "") ? "attendance" : "events", String(n.eventId)) : goTab("profile")}>
      {tab === "profile" && (me.role === "MODERATOR" ? <ModeratorProfile goTo={goTab}/> : <OfficeHome me={me} goTo={goTab}/>)}
      {tab === "verification" && (me.role === "ANCHOR" || me.role === "ZONE_INCHARGE") && <ReviewQueue me={me}/>}
      {tab === "students" && <StudentDirectory me={me}/>}
      {tab === "attendance" && items.includes(attendance) && <Suspense fallback={<Skeleton/>}><Attendance me={me} sub={sub} go={goTab}/></Suspense>}
      {tab === "practice" && items.includes(events) && <Suspense fallback={<Skeleton/>}><Practice go={goTab}/></Suspense>}
      {tab === "messages" && <OfficeMessages me={me}/>}
      {tab === "staff" && me.role === "MODERATOR" && <StaffAdmin me={me}/>}
      {tab === "reports" && me.role === "MODERATOR" && <Reports/>}
      {tab === "events" && (me.role === "MODERATOR" || me.role === "ZONE_INCHARGE") && <OfficeVolunteering me={me} sub={sub} go={goTab}/>}
      {tab === "settings" && <section className="panel"><p className="eyebrow">Settings</p><h2>Account</h2>
        <div className="kv"><div><span>Email</span><strong>{me.email}</strong></div><div><span>Role</span><strong>{ROLE_LABEL[me.role] || me.role}</strong></div></div>
        {me.role === "MODERATOR" && <><h3 className="subhead">Edit profile</h3><EditOfficialProfile/></>}
        {me.role !== "MODERATOR" && <MyContact/>}
        <h3 className="subhead">Change password</h3><ChangePassword/>
        <div className="endRow"><button className="btn" type="button" onClick={onLogout}>Log out</button></div>
        <DeleteAccount role={me.role}/></section>}
  </Shell>;
}
