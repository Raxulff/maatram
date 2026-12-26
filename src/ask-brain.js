/* Our own small AI for the page /ask: a neural network that learned about 600 questions (ask-ai/questions.txt, ask-ai/train.mjs) and says which
   answer of the team fits. It is this small file and one with its numbers, so it runs in the browser: free, without a key, without internet,
   and no question leaves the phone. It understands English, Tamil, and Tamil in English letters, also with typing mistakes. */
export const SIZE = 4096;
/** The words, written in one way: small letters, 1,000 as 1000, "eppadi" like "epadi". */
export const words = s => (s.toLowerCase().normalize("NFC").replace(/(\d)[,.](\d{3})\b/g, "$1$2").replace(/['\u2019`]/g, "").match(/[a-z0-9]+|[\u0B80-\u0BFF]+/g) || []).map(w => /^[a-z]/.test(w) ? w.replace(/([a-z])\1+/g, "$1").replace(/^ye(?=..{2})/, "e") : w);
/* Words that mean much the same. The network sees the word itself and its family, so it also understands words that were in no lesson. */
const FAMILY = [["pick", "/^(pick|cho[so]|select|alo[tc]|alow|decid|தேர்)/"], ["who", "/^(student|volunter|people|person|participant|candidate|member|everybody|everyone|somebody|someone|மாணவ|per$)/"], ["seat", "/^(seat|place|slot|spot|இட(ம்|த்த|ங்க))/"], ["site", "/^(website|site|web|ap$|aps$|aplication|planer|system|software|platform|portal|tol$|project|product|solution|செயலி|இணையதள|திட்ட)/"], ["make", "/^(build|built|made|make|develop|creat|programed|coded|panin|உருவாக்)/"], ["free", "/^(fre$|available|availab|holiday|vacant|ஓய்வ)/"], ["day", "/^(day|date|calendar|schedule|week|month|sunday|monday|tuesday|wednesday|thursday|friday|saturday|நாள|நாட்|ஞாயி|சனி|காலண்ட|naal|nal)/"], ["home", "/^(home|house|famil|adres|visit|veet|vedu|வீட்|வீடு|குடும்ப|முகவரி)/"], ["there", "/^(atend|present|checkin|scan|qr|வருகை|ஸ்கேன்)/"], ["net", "/^(internet|network|wifi|signal|ofline|online|conection|net$|இணையம|சிக்னல)/"], ["paper", "/^(certificat|report|excel|exel|pdf|prof|சான்றிதழ|அறிக்கை)/"], ["away", "/^(absent|cancel|drop|sick|ill$|late|reply|repl|respond|respons|answer|varala|mudiyala|வராவி|வர$|பதில)/"], ["tech", "/^(technolog|technic|tech|stack|framework|server|database|backend|frontend|architect|java|react|python|host|code|தொழில்நுட்ப)/"], ["robot", "/^(ai$|robot|bot$|chatbot|machine|artificial|inteligen|chatgpt|claude|gemini|human)/"], ["money", "/^(cost|price|pay|paid|money|expensive|cheap|budget|kasu|selavu|fe$|fes$|rupe|செலவ|இலவச|பணம)/"], ["tongue", "/^(tamil|english|hindi|telugu|languag|தமிழ|மொழி|ஆங்கில|மாற்ற)/"], ["news", "/^(alert|notif|mesag|sms|email|mail|remind|inform|அறிவிப்ப|நினைவூட்ட)/"], ["safe", "/^(safe|secur|privat|privacy|protect|personal|confident|பாதுகாப்|தகவல)/"], ["many", "/^(many|thousand|hundred|lakh|milion|big|large|scale|crowd|\\d{4,}|ஆயிர|neraya|எல்லா)/"], ["later", "/^(next|future|roadmap|mising|limit|weak|drawback|disadvant|improv|unfinished|அடுத்|குறை|எதிர்கால)/"], ["role", "/^(anchor|charge|incharge|ofice|moderator|role|job|responsib|user|ஆங்கர|பொறுப்பாள|மண்டல)/"], ["good", "/^(benefit|advantag|beter|diferen|solve|chaleng|problem|whatsap|spreadshet|inovat|பிரச்சி|நன்மை|வாட்ஸ்)/"], ["join", "/^(register|registr|join|signup|enrol|acount|verif|சேர|பதிவு)/"], ["see", "/^(try|test|demo|link|click|play|டெமோ|இணைப்பு|முயன்)/"], ["true", "/^(real|true|live|working|sample|fake|mock|prototype|ready|unmai|உண்மை|மாதிரி)/"], ["wait", "/^(wait|turn|position|queue|line$|reason|காத்திரு|முறை|yen$|ஏன்)/"], ["credit", "/^(credit|கிரெடிட)/"], ["point", "/^(point|score|experien|புள்ளி|அனுபவ)/"]].map(([n, r]) => [n, new RegExp(r.slice(1, -1))]);
function hash(s) { let h = 0x811c9dc5; for (let i = 0; i < s.length; i++) { h ^= s.charCodeAt(i); h = Math.imul(h, 0x01000193); } return (h >>> 0) % SIZE; }
/** What the network sees: words, pairs of words and pieces of words, each at its own place. */
export function look(s) {
  const w = words(s), out = new Map(), add = (k, v) => { const i = hash(k); out.set(i, (out.get(i) || 0) + v); };
  w.forEach((x, i) => { add("w" + x, 1.2); for (const [n, r] of FAMILY) if (r.test(x)) add("f" + n, 1); if (i) add("p" + w[i - 1] + " " + x, .8); if (x.length > 3) { const y = `<${x}>`; for (const n of [3, 4]) for (let j = 0; j + n <= y.length; j++) add("c" + y.slice(j, j + n), .45); } });
  return out;
}
/** The same with how rare each place is, and always of length 1. */
export function weigh(seen, rare) { let sum = 0; const x = []; for (const [i, v] of seen) { const y = v * rare[i]; x.push([i, y]); sum += y * y; } const n = Math.sqrt(sum) || 1; for (const p of x) p[1] /= n; return x; }

/* Words that say nothing about the subject. */
const SMALL = new Set(words("a an the is are was were be been am to of in on at for and or but if it its this that these those there here what how why who whom whose when where which does do did done can could would should will shall may must i you we they he she my your our their his her me us them have has had get got give gives with from by as so not no yes ok any some more most much very just only one two also than then now today please tell say know want need like go goes come make take use used work works thing na ah la nga ku enna epadi yaaru yaar bro sir எப்படி என்ன யார் ஏன் எப்போது இது அது ஒரு"));
/** Is this word, or one that is written nearly the same, in the lessons? */
function near(w, list, set) {
  if (set.has(w)) return true; if (w.length < 4) return false; const s = w.slice(0, Math.max(4, w.length - 3)); if (list.some(x => x.startsWith(s) || x.length > 4 && w.startsWith(x))) return true;
  return list.some(x => { if (Math.abs(x.length - w.length) > 1 || w.length < 5) return false; let i = 0; while (i < w.length && w[i] === x[i]) i++; const a = w.slice(i), b = x.slice(i); return a.slice(1) === b.slice(1) || a.slice(1) === b || a === b.slice(1) || (a[0] === b[1] && a[1] === b[0] && a.slice(2) === b.slice(2)); });
}

/** Makes the network from its file: {names, hidden, rare, a, b, c, d}, numbers as small whole numbers with one size for each row. */
export function brain(m) {
  const bytes = t => { const s = atob(t), o = new Int8Array(s.length); for (let i = 0; i < s.length; i++) o[i] = s.charCodeAt(i) << 24 >> 24; return o; };
  const A = bytes(m.a), C = bytes(m.c), R = bytes(m.rare), H = m.hidden, N = m.names.length, rare = new Float32Array(SIZE); for (let i = 0; i < SIZE; i++) rare[i] = (R[i] + 128) / 255 * m.rareTop;
  const list = m.words.split(" "), set = new Set(list);
  /** Every answer with how well it fits (together 1), best first. strange: most words of the question are in no lesson, so it is about something else. */
  return q => {
    const own = [...new Set(words(q))].filter(w => !SMALL.has(w) && !/^\d+$/.test(w)), odd = own.filter(w => !near(w, list, set)).length;
    const x = weigh(look(q), rare), h = Float32Array.from(m.b); for (const [i, v] of x) for (let k = 0; k < H; k++) h[k] += A[i * H + k] * m.as[k] * v;
    const o = Float64Array.from(m.d); for (let k = 0; k < H; k++) { const t = Math.tanh(h[k]); for (let n = 0; n < N; n++) o[n] += C[k * N + n] * m.cs[n] * t; }
    const top = Math.max(...o); let sum = 0; for (let n = 0; n < N; n++) sum += o[n] = Math.exp(o[n] - top);
    return Object.assign(m.names.map((id, n) => ({ id, p: o[n] / sum })).sort((a, b) => b.p - a.p), { strange: own.length > 0 && odd / own.length >= .5 });
  };
}
