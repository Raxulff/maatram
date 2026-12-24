/* Every element of every page is made here. In English nothing happens; in Tamil its texts are looked up on the way (see words.js). */
import { Fragment, jsx as one, jsxs as many } from "react/jsx-runtime";
const go = (type, p) => { const f = globalThis.maatramProps; return f && (typeof type === "string" || type === Fragment) ? f(p) : p; };
export { Fragment };
export const jsx = (type, p, key) => one(type, go(type, p), key);
export const jsxs = (type, p, key) => many(type, go(type, p), key);
