/* Tamil and English. The pages are written in English; in Tamil every text goes through one word list (ta.js) on its way to the screen
   (see jsx-runtime.js). Names, places and whatever people wrote themselves are not in the list, so they stay as they are.
   In the list # stands for a number and {} for anything else; #2 or {2} means "the second one" where Tamil needs another order. */
const S = { exact: null, patterns: [], known: new Map(), missing: new Set() };
export const on = () => S.exact !== null;
/** For dates and times. */
export const loc = () => S.exact ? "ta-IN" : "en-IN";

const esc = s => s.replace(/[.*+?^${}()|[\]\\]/g, "\\$&"), NUM = /\u2212?\d+(?:[.,:]\d+)*/g;
function read(list) {
  S.exact = new Map(); S.patterns = []; S.known = new Map();
  for (const line of list.split("\n")) {
    const i = line.indexOf(" => "); if (i < 1) continue;
    const en = line.slice(0, i).trim(), ta = line.slice(i + 4).trim();
    if (en.includes("{}")) S.patterns.push([new RegExp("^" + esc(en).replace(/\\\{\\\}/g, "(.+?)").replace(/#/g, "(\\u2212?\\d+(?:[.,:]\\d+)*)") + "$", "s"), ta, [...en.matchAll(/\{\}|#/g)].map(m => m[0])]); else S.exact.set(en, ta);
  }
}
/** Puts what was found back into the Tamil sentence, in the order the sentence wants. */
function fill(ta, words, numbers) {
  let w = 0, n = 0;
  return ta.replace(/\{(\d?)\}|#(\d?)/g, (m, a, b) => m[0] === "{" ? words[a ? a - 1 : w++] ?? "" : numbers[b ? b - 1 : n++] ?? "");
}
/* ---------- days and times, the way people say them ---------- */
const DAY = ["ஞாயிறு", "திங்கள்", "செவ்வாய்", "புதன்", "வியாழன்", "வெள்ளி", "சனி"], MONTH = ["ஜன.", "பிப்.", "மார்ச்", "ஏப்.", "மே", "ஜூன்", "ஜூலை", "ஆக.", "செப்.", "அக்.", "நவ.", "டிச."];
const EN_DAY = ["Sun", "Mon", "Tue", "Wed", "Thu", "Fri", "Sat"], EN_MONTH = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];
const hour = (h, m) => `${h < 4 ? "இரவு" : h < 12 ? "காலை" : h < 16 ? "மதியம்" : h < 19 ? "மாலை" : "இரவு"} ${h % 12 || 12}:${m}`;
/** parts: any of "day" (Saturday), "date" (26 December), "year", "time". */
export function when(d, ...parts) {
  const out = []; if (parts.includes("day")) out.push(DAY[d.getDay()]);
  if (parts.includes("date")) out.push(`${d.getDate()} ${MONTH[d.getMonth()]}${parts.includes("year") ? ` ${d.getFullYear()}` : ""}`);
  if (parts.includes("time")) out.push(hour(d.getHours(), String(d.getMinutes()).padStart(2, "0")));
  return out.join(", ");
}
export const shortDay = d => ["ஞாயி", "திங்", "செவ்", "புத", "வியா", "வெள்", "சனி"][d.getDay()], shortMonth = d => MONTH[d.getMonth()];
/** The server writes "Sat 27 Dec, 9:00 AM" into its messages. */
const dates = s => s.replace(/\b(Mon|Tue|Wed|Thu|Fri|Sat|Sun) (\d{1,2}) (Jan|Feb|Mar|Apr|May|Jun|Jul|Aug|Sep|Oct|Nov|Dec)\b/g, (m, d, n, mo) => `${DAY[EN_DAY.indexOf(d)]} ${n} ${MONTH[EN_MONTH.indexOf(mo)]}`)
  .replace(/\b(\d{1,2}):(\d\d) (AM|PM)\b/g, (m, h, min, ap) => hour(h % 12 + (ap === "PM" ? 12 : 0), min)).replace(/, (\d+) km from you\b/g, ", $1 கி.மீ. தொலைவு").replace(/, close to you\b/g, ", உங்கள் அருகில்");
/** One text without spaces around it; null when the list does not have it. */
function look(s) {
  const nums = s.match(NUM) || [], hit = S.exact.get(s) ?? S.exact.get(s.replace(NUM, "#"));
  if (hit !== undefined) return fill(hit, [], nums);
  const span = /^(.*\d:\d\d) to (.*\d:\d\d)$/s.exec(s) || /^(\d{1,2} [^ ]+) to (\d{1,2} [^ ]+)$/.exec(s); if (span) return `${span[1]} முதல் ${span[2]} வரை`;
  for (const [re, ta, kinds] of S.patterns) {
    const m = re.exec(s); if (!m) continue;
    const words = [], numbers = []; kinds.forEach((k, i) => k === "#" ? numbers.push(m[i + 1]) : words.push(dates(word(m[i + 1]))));
    return fill(ta, words, numbers);
  }
  return null;
}
/** Any text in the chosen language. */
export function word(s) {
  if (!S.exact || typeof s !== "string" || !/[A-Za-z]{2}/.test(s)) return s;
  const had = S.known.get(s); if (had !== undefined) return had;
  const core = s.trim().replace(/\s+/g, " "); let hit = look(core);
  if (hit === null && core.includes(" · ")) hit = core.split(" · ").map(word).join(" · ");             // several short facts in one line
  if (hit === null && import.meta.env.DEV) S.missing.add(core);
  const out = hit === null ? s : (/^\s/.test(s) ? " " : "") + hit + (/\s$/.test(s) ? " " : "");
  if (S.known.size > 4000) S.known.clear(); S.known.set(s, out); return out;
}
/* What stands between the texts (a bold number, a link) keeps its place in the sentence: it travels as one private sign. */
const MARK = 0xe000, EDGE = /^([\ue000-\ue0ff\s]*)(.*?)([\ue000-\ue0ff\s]*)$/s, plain = c => typeof c === "string" || typeof c === "number";
function children(list) {
  if (!list.some(c => typeof c === "string" && /[A-Za-z]{2}/.test(c))) return list;
  const s = list.map((c, i) => plain(c) ? String(c) : c === null || c === undefined || typeof c === "boolean" ? "" : String.fromCharCode(MARK + i)).join(""), core = s.trim().replace(/\s+/g, " ");
  const key = "\u0001" + s; let out = S.known.get(key);
  if (out === undefined) { let hit = look(core); if (hit === null) { const [, a, mid, z] = EDGE.exec(core); if ((a || z) && mid) { hit = look(mid); if (hit !== null) hit = a + hit + z; } }        // an icon before the text, a small print after it
    out = hit === null ? null : (/^\s/.test(s) ? " " : "") + hit + (/\s$/.test(s) ? " " : ""); S.known.set(key, out); if (hit === null && import.meta.env.DEV && list.filter(plain).join("").trim()) S.missing.add("[] " + core.replace(/[\ue000-\ue0ff]/g, "{}")); }
  if (out === null) return list.map(c => typeof c === "string" ? word(c) : c);
  return out.split(/([\ue000-\ue0ff])/).filter(Boolean).map(x => x.length === 1 && x.charCodeAt(0) >= MARK && x.charCodeAt(0) <= MARK + 255 ? list[x.charCodeAt(0) - MARK] : x);
}
const SPOKEN = ["placeholder", "aria-label", "title", "alt"];
/** The properties of one element on their way to the screen. */
export function props(p) {
  if (!p || p.translate === "no") return p;
  let out = p; const set = (k, v) => { if (out === p) out = { ...p }; out[k] = v; };
  for (const k of SPOKEN) if (typeof p[k] === "string") { const v = word(p[k]); if (v !== p[k]) set(k, v); }
  const c = p.children;
  if (typeof c === "string") { const v = word(c); if (v !== c) set("children", v); } else if (Array.isArray(c)) { const v = children(c); if (v !== c) set("children", v); }
  return out;
}

/* ---------- which language ---------- */
export const wanted = () => localStorage.getItem("maatram_lang") || (/^ta\b/i.test(navigator.language || "") ? "ta" : "en");
/** The pages for officials are in English only. */
const official = () => window.location.pathname.startsWith("/admin") || (window.location.pathname === "/" && !!localStorage.getItem("maatram_token") && sessionStorage.getItem("maatram_office") === "1");
/** Loads the word list when it is needed. true = the language is another one now, so everything has to be drawn again. */
export async function useWanted() {
  const ta = wanted() === "ta" && !official();
  if (ta === on()) return false;
  if (ta) { try { read((await import("./ta.js")).default); } catch { return false; } } else { S.exact = null; S.known.clear(); }
  globalThis.maatramProps = ta ? props : null;                                // jsx-runtime.js asks for this at every element
  document.documentElement.lang = ta ? "ta" : "en"; return true;
}
let redraw = () => {};
/** Whoever draws the pages hears when the language has changed. */
export const onChange = f => { redraw = f; };
export async function choose(l) { localStorage.setItem("maatram_lang", l); if (await useWanted()) redraw(); }
export const refresh = async () => { if (await useWanted()) redraw(); };
export const missed = () => [...S.missing];
