import React, { useEffect, useLayoutEffect, useRef, useState } from "react";
import { api, fmt, useBackToClose, useMedia, useWhileVisible } from "./shared.jsx";
import { choose, wanted } from "./words/words.js";
import logo from "./assets/maatram-logo.webp";

/* The frame around every page: the menu stays on the left (on a phone at the bottom), the bar stays on top, only the content scrolls. */

/** Each tab has its own address (#/events, #/events/12), so links, Back and refresh all work. Going back to a list returns to the same spot. */
export function useHashTab(defaultTab, allowed) {
  const read = () => { const h = decodeURIComponent(window.location.hash.replace(/^#\/?/, "")), [t, ...rest] = h.split("/");
    return { tab: allowed.includes(t) ? t : defaultTab, sub: rest.join("/") || null }; };
  const [st, setSt] = useState(read), spots = useRef({}), here = useRef(window.location.hash), y = useRef(null);
  useEffect(() => {
    window.history.scrollRestoration = "manual";
    const on = () => {
      const was = here.current, now = window.location.hash;
      if (was === now) return;
      spots.current[was] = window.scrollY; here.current = now;
      y.current = was.startsWith(now + "/") ? spots.current[now] || 0 : 0; setSt(read());
    };
    window.addEventListener("hashchange", on); return () => window.removeEventListener("hashchange", on);
  }, []);
  useLayoutEffect(() => { if (y.current != null) { window.scrollTo(0, y.current); y.current = null; } }, [st]);
  const go = (tab, sub, replace) => {
    const h = "#/" + tab + (sub ? "/" + sub : "");
    if (window.location.hash === h) return;
    // another page takes the place of this one: it starts at its top
    if (replace) { window.history.replaceState(window.history.state, "", h); here.current = h; y.current = 0; setSt(read()); } else window.location.hash = h;
  };
  return [st.tab, st.sub, go];
}

const ICONS = {
  home: "M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-4.5v-6h-5v6H5a1 1 0 0 1-1-1v-8Z",
  profile: "M12 12a4 4 0 1 0 0-8 4 4 0 0 0 0 8Zm-7 8a7 7 0 0 1 14 0",
  verify: "M9 12.5l2.2 2.2L15.5 10M12 3l7 3v5c0 4.5-3 8.2-7 10-4-1.8-7-5.5-7-10V6l7-3Z",
  students: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7Zm-6.5 9a6.5 6.5 0 0 1 13 0M16 4.3a3.5 3.5 0 0 1 0 6.4M17.5 14.2A6.5 6.5 0 0 1 21.5 20",
  staff: "M12 3l2.4 4.9 5.4.8-3.9 3.8.9 5.4L12 15.3 7.2 17.9l.9-5.4L4.2 8.7l5.4-.8L12 3Z",
  events: "M12 21v-9.5M12 12c0-4.4-3-6.8-8-6.8 0 4.6 3 6.8 8 6.8Zm0 3c0-3.4 2.6-5.6 7.5-5.6 0 3.6-2.6 5.6-7.5 5.6Z",
  reports: "M4 20V10m6 10V4m6 16v-7m4 7H2",
  turn: "M9 11a3.5 3.5 0 1 0 0-7 3.5 3.5 0 0 0 0 7ZM2.7 20a6.3 6.3 0 0 1 12.6 0M17.5 8.5 21 12l-3.5 3.5",
  contribution: "M12 21s-7-4.4-9-9a5 5 0 0 1 9-3 5 5 0 0 1 9 3c-2 4.6-9 9-9 9Z",
  availability: "M8 3v3M16 3v3M4 9h16M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1Zm4 9.5 2 2 4-4",
  attendance: "M4 4h6v6H4zM14 4h6v6h-6zM4 14h6v6H4zM14 14h2.4v2.4H14zM17.6 17.6H20V20h-2.4zM14 20h.6M20 14h-.6",
  messages: "M5 5h14a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-7l-5 4v-4H5a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2Zm3 4.5h8M8 13h5",
  settings: "M4 7h9m5 0h2M4 17h2m5 0h9M15.5 9.5a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Zm-7 10a2.5 2.5 0 1 0 0-5 2.5 2.5 0 0 0 0 5Z",
  more: "M5 12h.01M12 12h.01M19 12h.01",
  out: "M14 4h4a2 2 0 0 1 2 2v12a2 2 0 0 1-2 2h-4M10 8l-4 4 4 4M6 12h9",
};
const Icon = ({ name }) => <svg viewBox="0 0 24 24" width="24" height="24" fill="none" stroke="currentColor" strokeWidth={name === "more" ? 3 : 1.7} strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d={ICONS[name]}/></svg>;

const ago = iso => {
  const min = Math.round((Date.now() - new Date(iso)) / 60000);
  return min < 1 ? "now" : min < 60 ? `${min} min ago` : min < 1440 ? `${Math.round(min / 60)} h ago` : min < 10080 ? `${Math.round(min / 1440)} d ago` : fmt(iso).split(",")[0];
};
function Bell({ onOpen }) {
  const [open, setOpen] = useState(false), [data, setData] = useState({ unread: 0, items: null }), [failed, setFailed] = useState(false), box = useRef(null);
  const load = async () => { try { setData(await api("/api/notifications", { quiet: true })); setFailed(false); } catch { setFailed(true); } };
  useWhileVisible(load, 60000);
  useEffect(() => {
    if (!open) return;
    const away = e => { if (!box.current?.contains(e.target)) setOpen(false); }, esc = e => { if (e.key === "Escape") setOpen(false); };
    document.addEventListener("pointerdown", away); document.addEventListener("keydown", esc);
    return () => { document.removeEventListener("pointerdown", away); document.removeEventListener("keydown", esc); };
  }, [open]);
  const tell = path => api(path, { method: "POST", quiet: true }).then(load).catch(() => {});
  function pick(n) {
    if (!n.readAt) { setData(d => ({ unread: Math.max(0, d.unread - 1), items: d.items.map(x => x.id === n.id ? { ...x, readAt: "now" } : x) })); tell(`/api/notifications/${n.id}/read`); }
    if (n.eventId || /^AUTO_(ENDS|OFF)$/.test(n.type || "")) { setOpen(false); onOpen?.(n); }
  }
  return <div className="bell" ref={box}>
    <button type="button" className="bellBtn" aria-label={`Notifications, ${data.unread} unread`} aria-expanded={open} onClick={() => { setOpen(!open); if (!open) load(); }}>
      <svg viewBox="0 0 24 24" width="22" height="22" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M6 9a6 6 0 1 1 12 0c0 5 2 6 2 6H4s2-1 2-6Zm4 9a2 2 0 0 0 4 0"/></svg>
      {data.unread > 0 && <i>{data.unread > 9 ? "9+" : data.unread}</i>}</button>
    {open && <div className="bellBox" role="dialog" aria-label="Notifications">
      <header><b>Notifications</b>{data.unread > 0 && <button type="button" onClick={() => tell("/api/notifications/read-all")}>Mark all read</button>}</header>
      {!data.items ? <p>{failed ? <>Your messages could not be loaded. <button type="button" className="again" onClick={load}>Try again</button></> : "One moment…"}</p> : data.items.length === 0 ? <p>You are all caught up.</p> : <ul>{data.items.map(n => <li key={n.id}><button type="button" className={n.readAt ? "" : "new"} onClick={() => pick(n)}><span>{n.message}</span><small>{ago(n.createdAt)}</small></button></li>)}</ul>}
    </div>}
  </div>;
}

function More({ items, tab, go, onLogout, onClose }) {
  useBackToClose(onClose);
  return <div className="nu moreBack" onClick={onClose}><div className="moreBox" role="dialog" aria-modal="true" aria-label="More" onClick={e => e.stopPropagation()}>
    {items.map(([k, icon, text]) => <button type="button" key={k} aria-current={tab === k ? "page" : undefined} onClick={() => { onClose(); setTimeout(() => go(k), 90); }}><Icon name={icon}/>{text}</button>)}
    <button type="button" className="out" onClick={onLogout}><Icon name="out"/>Log out</button>
  </div></div>;
}

/** items: [key, icon, text]. top: what stands above everything (the demo line). wait: nothing is known yet, only the frame. */
/** One tap changes the language. The button is written in the other language, so everybody finds it. */
export function LangSwitch({ className = "" }) {
  const ta = wanted() === "ta";
  return <button type="button" className={`langBtn ${className}`} translate="no" lang={ta ? "en" : "ta"} aria-label={ta ? "Change to English" : "தமிழுக்கு மாற்று"} onClick={() => choose(ta ? "en" : "ta")}>{ta ? "English" : "தமிழ்"}</button>;
}

export function Shell({ items = [], wait = false, tab, go, title, person, detail, onLogout, onNotice, story, top, lang, children }) {
  const phone = useMedia("(max-width: 767px)"), [more, setMore] = useState(false), menu = wait || items.length > 0;
  const few = items.length <= 5 ? items : items.slice(0, 4), rest = items.slice(few.length);
  const item = ([k, icon, text]) => <button type="button" key={k} aria-current={tab === k ? "page" : undefined} title={text} onClick={() => go(k)}><span><Icon name={icon}/></span>{text}</button>;
  const brand = <button type="button" className="brand" onClick={() => items.length && go(items[0][0])} aria-label="Maatram, first page"><img src={logo} width="118" height="54" alt="Maatram Foundation"/><small>{title}</small></button>;
  const hello = new Date().getHours() < 12 ? "Good morning" : new Date().getHours() < 17 ? "Good afternoon" : "Good evening";
  return <div className={`shell ${menu ? "" : "bare"}`}>
    {!phone && menu && <aside className="nu side">{brand}
      <nav aria-label="Menu">{items.map(item)}</nav>
      {!wait && <div className="sideEnd">{person && <p><b>{person}</b><small>{detail}</small></p>}<button type="button" className="out" title="Log out" onClick={onLogout}><Icon name="out"/><span>Log out</span></button></div>}</aside>}
    <div className="shellPage">
      <div className="shellTop">{top}
        <header className="nu bar">{phone || !menu ? brand : <p className="hello">{!wait && hello}{person && <>, <b>{person.split(" ")[0]}</b></>}</p>}
          <div className="barMid">{!phone && story}</div>
          <div className="barEnd">{lang && <LangSwitch/>}{!wait && (menu || !onLogout) && <Bell onOpen={onNotice}/>}{!menu && onLogout && <button type="button" className="b light" onClick={onLogout}>Log out</button>}</div></header></div>
      <main className="plannerContent">{children}</main>
    </div>
    {phone && menu && <nav className="nu dock" aria-label="Menu">{few.map(item)}
      {rest.length > 0 && <button type="button" aria-current={rest.some(r => r[0] === tab) ? "page" : undefined} aria-expanded={more} onClick={() => setMore(true)}><span><Icon name="more"/></span>More</button>}</nav>}
    {more && <More items={rest} tab={tab} go={go} onLogout={onLogout} onClose={() => setMore(false)}/>}
  </div>;
}
