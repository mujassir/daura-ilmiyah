// Small helpers for building the page. Text always goes in as text, never as HTML.

const ICONS = {
  trophy: "M7 4h10v5a5 5 0 0 1-10 0zM7 5.500H3.500c0 3 1.500 5 4 5M17 5.500h3.500c0 3-1.500 5-4 5M12 14v4M8 20.500h8",
  calendar: "M5 5h14a1 1 0 0 1 1 1v13a1 1 0 0 1-1 1H5a1 1 0 0 1-1-1V6a1 1 0 0 1 1-1zM4 10h16M8 3v4M16 3v4",
  players: "M9 11a3.500 3.500 0 1 0 0-7 3.500 3.500 0 0 0 0 7zM2.500 20c0-3.500 2.900-6 6.500-6s6.500 2.500 6.500 6M16 4.500a3.500 3.500 0 0 1 0 6.500M18 14.500c2.200.8 3.500 2.900 3.500 5.500",
  question: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM9.500 9.500a2.500 2.500 0 1 1 3.600 2.200c-.8.4-1.100.9-1.100 1.800M12 16.800v.1",
  list: "M9 6h11M9 12h11M9 18h11M4.500 6v.1M4.500 12v.1M4.500 18v.1",
  bars: "M4 20h16M7 16v-5M12 16V5M17 16V9",
  key: "M8 15a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 11h9M18 11v3.500M15 11v2.500",
  clock: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7v5l3.500 2",
  edit: "M4 20l1-4L16.500 4.500a2.100 2.100 0 0 1 3 3L8 19zM14.500 6.500l3 3", again: "M4 12a8 8 0 1 0 2.600-5.900L4 8.500M4 4v4.500h4.500",
  live: "M12 13.500a1.500 1.500 0 1 0 0-3 1.500 1.500 0 0 0 0 3zM8.500 15.500a5 5 0 0 1 0-7M15.500 8.500a5 5 0 0 1 0 7M5.600 18.400a9 9 0 0 1 0-12.800M18.400 5.600a9 9 0 0 1 0 12.800",
  back: "M14.500 6l-6 6 6 6", plus: "M12 5v14M5 12h14", check: "M5 12.500l4.500 4.500L19 7.500", alert: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM12 7.500v5.500M12 16.300v.1",
  bolt: "M13 3L5 14h6l-1 7 8-11h-6z", star: "M12 3.500l2.600 5.300 5.900.9-4.300 4.100 1 5.800-5.200-2.700-5.200 2.700 1-5.800-4.300-4.100 5.900-.9z",
  logout: "M10 4H5v16h5M14 8l4 4-4 4M18 12H9", menu: "M4 6h16M4 12h16M4 18h16", close: "M6 6l12 12M18 6L6 18",
  sun: "M12 16a4 4 0 1 0 0-8 4 4 0 0 0 0 8zM12 2.500v2M12 19.500v2M2.500 12h2M19.500 12h2M5.300 5.300l1.400 1.400M17.300 17.300l1.400 1.400M5.300 18.700l1.400-1.400M17.300 6.700l1.400-1.400",
  done: "M12 21a9 9 0 1 0 0-18 9 9 0 0 0 0 18zM8 12.300l2.800 2.800L16 9.500", undo: "M9 14L4 9l5-5M4 9h10.500a5.500 5.500 0 0 1 0 11H11",
  eye: "M2.500 12S6 5.500 12 5.500 21.500 12 21.500 12 18 18.500 12 18.500 2.500 12 2.500 12zM12 15a3 3 0 1 0 0-6 3 3 0 0 0 0 6z",
  paper: "M6 3h8l4 4v14H6zM14 3v4h4M12 10.500v6M9.500 14.200l2.500 2.500 2.500-2.500",
  trash: "M4.500 7h15M9.500 7V4.500h5V7M6.500 7l.8 12.500h9.400L17.500 7M10 10.500v5.500M14 10.500v5.500",
  dots: "M5 12.900a.9.9 0 1 0 0-1.800.9.9 0 0 0 0 1.800zM12 12.900a.9.9 0 1 0 0-1.800.9.9 0 0 0 0 1.800zM19 12.900a.9.9 0 1 0 0-1.800.9.9 0 0 0 0 1.800z",
  moon: "M20 14.500A8.500 8.500 0 0 1 9.500 4a8.500 8.500 0 1 0 10.500 10.500z",
};

export function icon(name, size = 18) {
  const svg = document.createElementNS("http://www.w3.org/2000/svg", "svg"), path = document.createElementNS("http://www.w3.org/2000/svg", "path");
  for (const [key, value] of Object.entries({ class: "icon", width: size, height: size, viewBox: "0 0 24 24", "aria-hidden": "true" })) svg.setAttribute(key, value);
  path.setAttribute("d", ICONS[name]);
  svg.append(path);
  return svg;
}

/** Makes an element: h("button.btn.primary", { onclick }, "Save"). */
export function h(what, props = {}, ...children) {
  const [tag, ...classes] = what.split("."), element = document.createElement(tag);
  if (classes.length) element.className = classes.join(" ");
  for (const [key, value] of Object.entries(props)) {
    if (value === undefined || value === null || value === false) continue;
    if (key.startsWith("on")) element.addEventListener(key.slice(2), value);
    else if (["value", "checked", "disabled", "hidden", "selected"].includes(key)) element[key] = value;
    else element.setAttribute(key, value === true ? "" : value);
  }
  element.append(...children.flat(3).filter((child) => child !== null && child !== undefined && child !== false));
  return element;
}

export class Problem extends Error {
  constructor(status, code, message) {
    super(message);
    this.status = status;
    this.code = code;
  }
}

export async function call(method, path, body) {
  let response;
  try {
    response = await fetch(`/admin/api/${path}`, { method, headers: method === "GET" ? {} : { "content-type": "application/json" }, body: method === "GET" ? undefined : JSON.stringify(body ?? {}) });
  } catch {
    throw new Problem(0, "offline", "There is no connection. Try again.");
  }
  const text = await response.text();
  let value = null;
  try { value = text ? JSON.parse(text) : null; } catch { /* not from our service */ }
  if (!response.ok) throw new Problem(response.status, value?.error?.code ?? "", value?.error?.message ?? "Something went wrong. Try again.");
  if (method !== "GET" && value !== undefined) forget();
  return value;
}

// What the server said last, so that a screen opened before shows at once. Only in memory: it is gone with the tab.
const kept = new Map(), waiting = new Map();
let used = new Set(), age = 0;

/** After any change, everything is asked for again. Answers still on their way are from before it, and are not kept. */
export function forget() {
  age++;
  kept.clear();
  waiting.clear();
  window.dispatchEvent(new Event("data-changed"));
}
export const keep = (path, value) => kept.set(path, { value: structuredClone(value), at: Date.now() });
export const has = (path) => kept.has(path);

/** Asks the server. Two askers at the same time share one answer. */
export function fresh(path) {
  const now = age;
  if (!waiting.has(path)) {
    const asked = call("GET", path).then((value) => { if (now === age) keep(path, value); return value; }).finally(() => { if (waiting.get(path) === asked) waiting.delete(path); });
    waiting.set(path, asked);
  }
  return waiting.get(path).then((value) => structuredClone(value));
}

/** What is kept, or else what the server says. */
export async function get(path) {
  const have = kept.get(path);
  if (!have) return fresh(path);
  used.add(path);
  const value = structuredClone(have.value);
  if (value.serverTime) value.serverTime += Date.now() - have.at;
  return value;
}

/** The kept answers that were shown since the last time this was called. */
export function shown() {
  const paths = [...used];
  used = new Set();
  return paths;
}

const plain = (value) => JSON.stringify(value, (key, one) => (key === "serverTime" ? undefined : one));
/** Asks for these again, and says whether anything is different now. */
export async function changed(paths) {
  const before = paths.map((path) => plain(kept.get(path)?.value));
  return (await Promise.all(paths.map(fresh))).some((value, index) => plain(value) !== before[index]);
}

let hide;
export function toast(message, kind = "good") {
  const box = document.getElementById("toast");
  box.replaceChildren(icon(kind === "bad" ? "alert" : "check"), h("span", {}, message));
  box.classList.toggle("bad", kind === "bad");
  box.classList.add("on");
  clearTimeout(hide);
  hide = setTimeout(() => box.classList.remove("on"), kind === "bad" ? 7000 : 4000);
}

/** Runs work behind a button: it cannot be pressed twice, and a problem is said out loud. */
export const busy = (work, failed = (error) => toast(error.message, "bad")) => async (event) => {
  event.preventDefault?.();
  const button = event.submitter ?? event.currentTarget;
  if (button.disabled) return;
  button.disabled = true;
  try { await work(event); } catch (error) {
    if (!(error instanceof Problem)) console.error(error);
    if (error.status === 401 && error.code === "unauthorized") window.dispatchEvent(new Event("signed-out"));
    failed(error);
  } finally { button.disabled = false; }
};

/** A button or a link shown as an icon. Its name is a tooltip for the mouse and the keyboard, and is written out on a phone, which has neither. `of` says of what, for screen readers. */
export const iconButton = (symbol, name, of, { href, target, onclick, kind = "" }) => h(`${href ? "a" : "button"}.btn.symbol${kind}`, { href, target, rel: target && "noopener", onclick, type: href ? null : "button", "aria-label": `${name}: ${of}` }, icon(symbol), h("span.tip", { "aria-hidden": "true" }, name));

/** A window over the page. `foot` gets a function that closes it. */
export function dialog(title, body, foot, { wide = false } = {}) {
  const box = h(`dialog${wide ? ".wide" : ""}`, { "aria-labelledby": "dialog-title" });
  const close = () => box.close();
  box.append(h("div.top", {}, h("h2", { id: "dialog-title" }, title), h("button.icon-btn.quiet", { type: "button", "aria-label": "Close", onclick: close }, icon("close"))), h("div.body", {}, body), h("div.foot", {}, foot(close)));
  box.addEventListener("close", () => box.remove());
  document.body.append(box);
  box.showModal();
  return box;
}

export const confirm = (title, text, label, work, { danger = true } = {}) => dialog(title, h("p", {}, text), (close) => [
  h("button.btn", { type: "button", onclick: close }, "Go back"),
  h(`button.btn.${danger ? "danger.fill" : "primary"}`, { type: "button", onclick: busy(async () => { await work(); close(); }) }, label),
]);

// Forms that say whether they hold something that is not saved.
const forms = new Set();
/** `unsaved` is asked before this screen is left. Without it, all are forgotten: another screen is opened. */
export const guard = (unsaved) => (unsaved ? forms.add(unsaved) : forms.clear());
const unsaved = () => [...forms].some((one) => one());
window.addEventListener("beforeunload", (event) => { if (unsaved()) event.preventDefault(); });
document.addEventListener("click", (event) => {
  const link = event.target.closest?.('a[href^="#"]:not(.skip)');
  if (!link || event.button || event.metaKey || event.ctrlKey || event.shiftKey || !unsaved()) return;
  event.preventDefault();
  confirm("Leave without saving?", "What you changed on this page is not saved yet.", "Leave without saving", async () => { guard(); location.hash = link.getAttribute("href"); });
}, true);

/** A box that says there is nothing to show. */
export const empty = (words, symbol = "list", ...more) => h("div.card.empty", {}, h("span.round", {}, icon(symbol, 22)), h("p", {}, words), more);

/** Explanations that need not be read every time. */
export const help = (title, ...words) => h("details.help", {}, h("summary", {}, icon("question", 16), title), words.filter(Boolean).map((one) => h("p", {}, one)));

/** A labelled field. The control is made by the caller. */
export const field = (label, control, note, kind = "") => h(`label.field${kind}`, {}, label, control, note && h("small", {}, note));

const PAGE = 20;
// The page each table is on, by its name, so that a table drawn again after a change stays where it was.
const pageOf = new Map();
/** The next time these tables are drawn they start at the first page: this one, or all when a screen is opened. */
export const firstPage = (name) => (name ? pageOf.delete(name) : pageOf.clear());

/**
 * columns: [label, class]; every row is a list of cells. At most 20 rows show at a time.
 * `older`, when the server has more than these rows, gets the next ones: it adds them to `rows` and says whether there are still more.
 * `drawn` is told which rows are on the page, from and to, each time it is drawn.
 */
export function table(name, columns, rows, { older, drawn } = {}) {
  const body = h("tbody"), said = h("span", { role: "status" }), last = () => Math.max(0, Math.ceil(rows.length / PAGE) - 1);
  const wrap = h("div.table-wrap.stack", {}, h("table.data", { "aria-label": name },
    h("thead", {}, h("tr", {}, columns.map(([label, kind]) => h("th", { scope: "col", class: kind }, label)))), body));
  let page = Math.min(pageOf.get(name) ?? 0, last());
  const draw = () => {
    pageOf.set(name, page);
    const from = page * PAGE, here = rows.slice(from, from + PAGE);
    body.replaceChildren(...here.map((row) => h("tr", {}, row.map((value, index) => {
      const [label, kind] = columns[index];
      return h("td", { class: kind, "data-label": label }, value ?? "");
    }))));
    said.textContent = `${from + 1}–${from + here.length} of ${rows.length.toLocaleString("en")}${older ? "+" : ""}`;
    pager.hidden = rows.length <= PAGE && !older;
    // Not `disabled`: that would take the keyboard's place on the page away at the first and the last one.
    back.setAttribute("aria-disabled", String(page === 0));
    next.setAttribute("aria-disabled", String(page === last() && !older));
    drawn?.(from, from + here.length);
  };
  const go = (step) => async () => {
    if (step > 0 && page === last() && older && !(await older())) older = null;
    const to = Math.min(Math.max(page + step, 0), last());
    if (to !== page) {
      page = to;
      if (wrap.getBoundingClientRect().top < 0) wrap.scrollIntoView();
    }
    draw();
  };
  const back = h("button.btn", { type: "button", onclick: busy(go(-1)) }, "Previous"), next = h("button.btn", { type: "button", onclick: busy(go(1)) }, "Next");
  const pager = h("div.pager", { role: "group", "aria-label": `Pages of ${name}` }, said, back, next);
  draw();
  return h("div", {}, wrap, pager);
}

export const segments = (name, options, chosen, choose) => h("div.seg", { role: "group", "aria-label": name },
  options.map(([value, label]) => h(`button${value === chosen ? ".on" : ""}`, { type: "button", "aria-pressed": String(value === chosen), onclick: () => choose(value) }, label)));

/**
 * How many people, as 10 (2 + 8): in color how many of them are in the prize pool and how many are not. If all are in the same part
 * there is only the total, in its color. `alone` leaves the total out, for where it stands beside it. The parts are not known (null) for old quizzes.
 */
export function parted(total, prize, alone = false) {
  const words = total.toLocaleString("en");
  if (!total || prize === null) return alone ? "nobody yet" : words;
  const part = (kind, value, said) => h(`span.part.${kind}`, { title: `${value} ${said} the prize pool` }, value.toLocaleString("en"), h("span.sr-only", {}, ` ${said} the prize pool`));
  const parts = [prize > 0 && part("in", prize, "in"), prize < total && part("out", total - prize, "not in")].filter(Boolean);
  if (parts.length === 1) return alone ? h(`span.part.${prize ? "in" : "out"}`, {}, prize ? "all in the prize pool" : "none in the prize pool") : parts[0];
  return alone ? h("span.parted", {}, parts[0], " + ", parts[1]) : h("span.parted", {}, `${words} (`, parts[0], " + ", parts[1], ")");
}

/** Gives the browser a file to download. */
export function save(file, name) {
  const link = h("a", { href: URL.createObjectURL(file), download: name });
  link.click();
  setTimeout(() => URL.revokeObjectURL(link.href), 60_000);
}

export const chip = (text, kind) => h(`span.chip${kind ? `.${kind}` : ""}`, {}, text);

// Times

const time = (at, zone) => new Intl.DateTimeFormat("en-US", { timeZone: zone, hour: "numeric", minute: "2-digit" }).format(at).replace(/\s/g, "\u00a0");
const date = (at, zone, options = { weekday: "long", day: "numeric", month: "long" }) => new Intl.DateTimeFormat("en-GB", { timeZone: zone, ...options }).format(at);
export const roundTime = (at, zone, year = false) => `${date(at, zone, year ? { weekday: "short", day: "numeric", month: "short", year: "numeric" } : undefined)}, ${time(at, zone)}`;
export const roundDate = date;
export const city = (zone) => zone.split("/").at(-1).replaceAll("_", " ");
export const ownZone = Intl.DateTimeFormat().resolvedOptions().timeZone;

/** "Today, 4:12 PM", on this computer's clock. */
export function when(at) {
  const day = (value) => new Date(value).toDateString(), now = Date.now();
  const name = day(at) === day(now) ? "Today" : day(at) === day(now - 86_400_000) ? "Yesterday" : now - at < 6 * 86_400_000 ? date(at, undefined, { weekday: "long" })
    : date(at, undefined, { day: "numeric", month: "short", ...(new Date(at).getFullYear() !== new Date(now).getFullYear() && { year: "numeric" }) });
  return `${name}, ${time(at)}`;
}

export function until(at, now) {
  const minutes = Math.max(0, Math.ceil((at - now) / 60_000));
  const say = (n, unit) => `${n} ${unit}${n === 1 ? "" : "s"}`;
  return minutes >= 2880 ? say(Math.floor(minutes / 1440), "day") : minutes >= 120 ? say(Math.floor(minutes / 60), "hour") : say(minutes, "minute");
}

export const ordinal = (n) => `${n}${n % 100 > 10 && n % 100 < 14 ? "th" : ["th", "st", "nd", "rd"][n % 10] ?? "th"}`;
