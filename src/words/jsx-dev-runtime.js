/* The same as jsx-runtime.js, while developing. */
import { Fragment, jsxDEV as dev } from "react/jsx-dev-runtime";
export { Fragment };
export const jsxDEV = (type, p, key, ...rest) => { const f = globalThis.maatramProps; return dev(type, f && (typeof type === "string" || type === Fragment) ? f(p) : p, key, ...rest); };
