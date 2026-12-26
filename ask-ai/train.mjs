// Teaches the small AI of the page /ask. It learns from questions.txt and is then asked the questions of test.txt, which it has never seen.
//   node ask-ai/train.mjs          learns, tests and writes src/ask-model.json
//   node ask-ai/train.mjs try "how do you pick 50 people?"      asks the finished one
import { readFileSync, writeFileSync } from "node:fs"; import { SIZE, look, weigh, words, brain } from "../src/ask-brain.js";
const here = f => new URL(f, import.meta.url), FILE = here("../src/ask-model.json"), SURE = .2;                     // the page answers from here on; below it asks back
const read = f => { let id; const l = []; for (const s of readFileSync(here(f), "utf8").split("\n").map(x => x.trim())) if (!s || s.startsWith("#")) continue; else if (s.startsWith("[")) id = s.slice(1, -1); else l.push([id, s]); return l; };
const verdict = r => r[0].id === "other" || r[0].p < SURE || r.strange && r[0].p < .8 ? "?" : r[0].id;
if (process.argv[2] === "try") { const r = brain(JSON.parse(readFileSync(FILE)))(process.argv.slice(3).join(" ")); console.log(verdict(r), r.slice(0, 4).map(x => `${x.id} ${(x.p * 100).toFixed(0)}%`).join(", ")); process.exit(0); }

let seed = 20261226; const rnd = () => (seed = seed * 16807 % 2147483647) / 2147483647, pick = l => l[Math.floor(rnd() * l.length)], gauss = () => Math.sqrt(-2 * Math.log(rnd())) * Math.cos(6.283185 * rnd());
const E = process.env, train = read("questions.txt"), names = [...new Set(train.map(x => x[0]))], N = names.length, H = +E.H || 64, DROP = +E.DROP || .3, KEEP = +E.KEEP || .02, SMOOTH = +E.SMOOTH || .07, RATE = +E.RATE || .0042;
// HOLD=1: every fifth lesson is kept back as a test, to compare settings without touching test.txt
const test = E.HOLD ? train.filter((_, i) => i % 5 === 2) : read("test.txt"); if (E.HOLD) for (let i = train.length - 1; i >= 0; i--) if (i % 5 === 2) train.splice(i, 1);
// the prepared questions themselves belong to the lessons too
for (const p of JSON.parse(readFileSync(here("../src/main/resources/ask/answers.json")))) if (names.includes(p.id)) train.push([p.id, p.q]);
const FRONT = ["please", "can you tell me", "sir", "bro", "hey", "i want to know", "tell me", "ok", "and", "so", "hi", "one question", "konjam"], BACK = ["please", "sir", "bro", "exactly", "in short", "here", "thanks", "sollunga", "nga", "madam"];
/** The same question the way another person types it: a word missing, a letter wrong, a please in front. */
function vary(s) {
  let w = s.split(" "); if (w.length > 3 && rnd() < .5) w = w.filter(() => rnd() > .12);
  w = w.map(x => { if (x.length < 5 || rnd() > .1) return x; const i = 1 + Math.floor(rnd() * (x.length - 2)), k = rnd(); return k < .34 ? x.slice(0, i) + x.slice(i + 1) : k < .67 ? x.slice(0, i) + x[i + 1] + x[i] + x.slice(i + 2) : x.slice(0, i) + x[i] + x.slice(i); });
  if (rnd() < .22) w.unshift(pick(FRONT)); if (rnd() < .18) w.push(pick(BACK)); return w.join(" ");
}
const count = new Float64Array(SIZE); for (const [, s] of train) for (const i of look(s).keys()) count[i]++;
const rare = Float32Array.from(count, c => Math.log((train.length + 1) / (c + 1)) + 1), rareTop = Math.max(...rare);
const A = Float64Array.from({ length: SIZE * H }, () => gauss() * .12), b = new Float64Array(H), C = Float64Array.from({ length: H * N }, () => gauss() * .12), d = new Float64Array(N);
const slow = [A, b, C, d].map(x => [new Float64Array(x.length), new Float64Array(x.length)]); let t = 0;
const step = (k, i, g, rate, keep) => { const p = [A, b, C, d][k], [m, v] = slow[k]; m[i] = .9 * m[i] + .1 * g; v[i] = .999 * v[i] + .001 * g * g; p[i] -= rate * (m[i] / (1 - .9 ** Math.min(t, 400)) / (Math.sqrt(v[i] / (1 - .999 ** Math.min(t, 8000))) + 1e-8) + keep * p[i]); };
const many = {}; for (const [id] of train) many[id] = (many[id] || 0) + 1; const mean = train.length / N, ROUNDS = +E.ROUNDS || 60, started = Date.now();
for (let round = 0; round < ROUNDS; round++) {
  const order = train.map((_, i) => i); for (let i = order.length - 1; i > 0; i--) { const j = Math.floor(rnd() * (i + 1)); [order[i], order[j]] = [order[j], order[i]]; }
  const rate = RATE * (1 - round / ROUNDS) + .0002;
  for (const i of order) {
    t++; const [id, s] = train[i], want = names.indexOf(id), x = weigh(look(rnd() < .72 ? vary(s) : s), rare), h = Float64Array.from(b); for (const [j, v] of x) for (let k = 0; k < H; k++) h[k] += A[j * H + k] * v;
    const on = Array.from({ length: H }, () => rnd() > DROP ? 1 / (1 - DROP) : 0), y = h.map((v, k) => Math.tanh(v) * on[k]), o = Float64Array.from(d); for (let k = 0; k < H; k++) if (y[k]) for (let n = 0; n < N; n++) o[n] += C[k * N + n] * y[k];
    const top = Math.max(...o); let sum = 0; for (let n = 0; n < N; n++) sum += o[n] = Math.exp(o[n] - top); const w = Math.min(1.7, Math.sqrt(mean / many[id])), e = o.map((v, n) => (v / sum - (n === want ? 1 - SMOOTH : SMOOTH / (N - 1))) * w), back = new Float64Array(H);
    for (let k = 0; k < H; k++) if (on[k]) { let g = 0; for (let n = 0; n < N; n++) { g += C[k * N + n] * e[n]; } back[k] = g * on[k] * (1 - Math.tanh(h[k]) ** 2); }
    for (let k = 0; k < H; k++) if (y[k]) for (let n = 0; n < N; n++) step(2, k * N + n, e[n] * y[k], rate, KEEP); for (let n = 0; n < N; n++) step(3, n, e[n], rate, 0);
    for (const [j, v] of x) for (let k = 0; k < H; k++) step(0, j * H + k, back[k] * v, rate, KEEP); for (let k = 0; k < H; k++) step(1, k, back[k], rate, 0);
  }
}
/** Small whole numbers: the file is an eighth of the size and answers the same. */
const small = (M, rows, cols, byCol) => { const s = Array.from({ length: cols }, (_, k) => { let m = 1e-9; for (let i = 0; i < rows; i++) m = Math.max(m, Math.abs(M[i * cols + k])); return m / 127; }); return [Buffer.from(Int8Array.from(M, (v, i) => Math.round(v / s[i % cols])).buffer).toString("base64"), s.map(v => +v.toPrecision(5))]; };
const [a, as] = small(A, SIZE, H), [c, cs] = small(C, H, N), model = { names, words: [...new Set(train.filter(([id]) => id !== "other").flatMap(([, s]) => words(s)))].join(" "), hidden: H, rareTop: +rareTop.toFixed(5), rare: Buffer.from(Int8Array.from(rare, v => Math.round(v / rareTop * 255) - 128).buffer).toString("base64"), a, as, b: [...b].map(v => +v.toFixed(4)), c, cs, d: [...d].map(v => +v.toFixed(4)) };
const ask = brain(model), right = l => l.filter(([id, s]) => { const r = ask(s); return id === "other" ? verdict(r) === "?" : verdict(r) === id; }).length, near = test.filter(([id, s]) => ask(s).slice(0, 3).some(x => x.id === id)).length;
if (E.HOLD) { const top = test.filter(([id, s]) => ask(s)[0].id === id).length; console.log(`H ${H} drop ${DROP} keep ${KEEP} smooth ${SMOOTH} rounds ${ROUNDS} rate ${RATE}: first ${(top / test.length * 100).toFixed(1)}%, best three ${(near / test.length * 100).toFixed(1)}%`); process.exit(0); }
console.log(`learned ${train.length} questions for ${N} answers in ${Math.round((Date.now() - started) / 1000)} s`); const good = right(test), back = test.filter(([id, s]) => id !== "other" && verdict(ask(s)) === "?").length;
console.log(`${test.length} questions it has never seen: ${good} answered right, ${back} asked back, ${test.length - good - back} answered wrong. The right answer is among its best three ${near} times.`);
for (const [id, s] of test) { const r = ask(s), v = verdict(r); if (id === "other" ? v !== "?" : v !== id) console.log(`  ${id}: "${s}" -> ${v}  (${r.slice(0, 3).map(x => `${x.id} ${(x.p * 100).toFixed(0)}`).join(", ")})`); }
if (process.argv[2] !== "look") { writeFileSync(FILE, JSON.stringify(model)); console.log("written", Math.round(JSON.stringify(model).length / 1024), "KB"); }
