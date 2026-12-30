// The admin page: signing in, the frame around the pages, and which page is open.

import { busy, call, changed, field, firstPage, forget, fresh, guard, h, has, icon, shown, toast } from "./ui.js";
import { autoApprove, history, players, questions, quizzes, results, round, users } from "./pages.js";

// The first is the start page. One without a symbol is not in the menu: a quiz, its players, its results and the auto-approve list are opened from Quizzes.
const PAGES = [
  ["quizzes", "Quizzes", "list", quizzes], ["round", "Quiz", null, round], ["players", "Players", null, players], ["auto-approve", "Auto-approve", null, autoApprove], ["questions", "Questions", "question", questions],
  ["results", "Results", null, results], ["users", "Users", "key", users], ["history", "History", "clock", history],
];
/** Editors manage everything except users. */
const pages = () => PAGES.filter(([id]) => id !== "users" || me.role !== "editor");
/** What each page asks the server for. */
const NEEDS = { round: ["quizzes/new", "questions"], quizzes: ["quizzes"], players: ["players", "quizzes"], "auto-approve": ["auto-approve"], questions: ["questions"], results: ["results", "quizzes"], users: ["users"], history: ["history"] };
const app = document.getElementById("app");
let me = null, title = "Daura Live Quiz", showing = 0;

const mark = (size) => h(`span.mark${size === "sm" ? ".sm" : ""}`, { "aria-hidden": "true" }, icon("trophy", size === "sm" ? 15 : 20));

// MARK: Signing in

function signIn(email = "") {
  me = null;
  guard();
  forget();
  document.title = `Sign in · ${title} admin`;
  const problem = h("p.error", { role: "alert", hidden: true });
  const failed = (error) => { problem.textContent = error.message; problem.hidden = false; };
  const ask = async (address) => { await call("POST", "code", { email: address }); problem.hidden = true; };
  const frame = (content) => app.replaceChildren(h("main.login", {}, h("div.wrap", {}, h("div.name", {}, mark(), `${title} admin`), content)));

  const enterEmail = () => {
    const input = h("input", { type: "email", name: "email", value: email, autocomplete: "email", required: true });
    problem.hidden = true;
    frame(h("form.card.box", { onsubmit: busy(async () => { email = input.value.trim(); await ask(email); enterCode(); }, failed) },
      h("h1", {}, "Sign in"), h("p.muted", {}, "Enter the email you were invited with. We will send you a code."), field("Email", input), problem, h("button.btn.primary", {}, "Send code")));
    input.focus();
  };
  const enterCode = () => {
    const input = h("input", { type: "text", name: "code", inputmode: "numeric", autocomplete: "one-time-code", maxlength: "7", required: true });
    frame(h("form.card.box", { onsubmit: busy(async () => { await call("POST", "signin", { email, code: input.value }); await open(); }, failed) },
      h("h1", {}, "Enter your code"), h("p.muted", {}, `If ${email} is a user here, a 6-digit code is on its way. It works for 10 minutes.`), field("Code", input), problem,
      h("button.btn.primary", {}, "Sign in"),
      h("button.btn", { type: "button", onclick: busy(async () => { await ask(email); input.value = ""; input.focus(); toast("A new code is on its way."); }, failed) }, "Send a new code"),
      h("button.btn.ghost", { type: "button", onclick: enterEmail }, "Use another email")));
    input.focus();
  };
  enterEmail();
}

// MARK: The frame

const themeNow = () => document.documentElement.getAttribute("data-theme") ?? (matchMedia("(prefers-color-scheme: dark)").matches ? "dark" : "light");

function themeButton() {
  const button = h("button.icon-btn.quiet.theme", { type: "button" });
  const draw = () => {
    const other = themeNow() === "dark" ? "light" : "dark";
    button.replaceChildren(icon(other === "light" ? "sun" : "moon"));
    button.setAttribute("aria-label", `Switch to ${other} theme`);
    button.title = `${other === "light" ? "Light" : "Dark"} theme`;
  };
  button.addEventListener("click", () => {
    const next = themeNow() === "dark" ? "light" : "dark";
    document.documentElement.setAttribute("data-theme", next);
    try { localStorage.setItem("quiz.theme", next); } catch { /* storage unavailable */ }
    draw();
  });
  draw();
  return button;
}

function frame() {
  const layout = h("div.layout"), main = h("main", { id: "main", tabindex: "-1" });
  const menuButton = h("button.icon-btn.menu", { type: "button", "aria-label": "Menu", "aria-expanded": "false", onclick: () => menu(!layout.classList.contains("open")) }, icon("menu"));
  const menu = (on) => { layout.classList.toggle("open", on); menuButton.setAttribute("aria-expanded", String(on)); };
  const initials = me.name.split(/\s+/).map((part) => part[0]).slice(0, 2).join("").toUpperCase();
  layout.append(
    h("nav.side", { "aria-label": "Menu" },
      h("div.brand-row", {}, h("a.brand", { href: "#quizzes" }, mark(), h("span.word", {}, title, h("small", {}, "Admin"))), themeButton(), h("button.icon-btn.close", { type: "button", "aria-label": "Close menu", onclick: () => menu(false) }, icon("close"))),
      h("div.nav-scroll", {}, pages().filter(([, , symbol]) => symbol).map(([id, label, symbol]) => h("a", { href: `#${id}`, "data-page": id, onclick: () => menu(false) }, icon(symbol), h("span.lbl", {}, label)))),
      h("div.me", {}, h("div.profile", {}, h("span.avatar", { "aria-hidden": "true" }, initials), h("span.who", {}, h("strong", {}, me.name), h("small", { title: me.email }, me.email))),
        h("button.icon-btn.quiet", { type: "button", "aria-label": "Sign out", title: "Sign out", onclick: busy(async () => { await call("POST", "signout"); signIn(); }) }, icon("logout")))),
    h("div.scrim", { "aria-hidden": "true", onclick: () => menu(false) }),
    h("div.main-col", {}, h("header.ctx", {}, menuButton, h("span.mtitle", { "aria-hidden": "true" }, mark("sm"), title)), main),
  );
  layout.addEventListener("keydown", (event) => { if (event.key === "Escape") menu(false); });
  app.replaceChildren(h("a.skip", { href: "#main", onclick: (event) => { event.preventDefault(); main.focus(); } }, "Skip to content"), layout);
  return main;
}

let main;
async function show() {
  if (!me) return;
  const [id, argument, tab] = location.hash.slice(1).split("/"), page = pages().find(([name]) => name === id && (id !== "round" || argument)) ?? PAGES[0], turn = ++showing;
  document.title = `${page[1]} · ${title} admin`;
  for (const link of app.querySelectorAll("[data-page]")) {
    const here = link.dataset.page === ({ round: "quizzes", players: "quizzes", results: "quizzes", "auto-approve": "quizzes" }[page[0]] ?? page[0]);
    link.classList.toggle("active", here);
    if (here) link.setAttribute("aria-current", "page"); else link.removeAttribute("aria-current");
  }
  // A page draws itself into its own box, so a slow one cannot draw over the next. With kept answers it is ready
  // before the browser paints, so "Loading" is only seen the first time.
  guard();
  const box = h("div", {}, h("div.loading", { role: "status" }, h("span.sr-only", {}, "Loading"), h("i.title"), h("i"), h("i.tall")));
  main.replaceChildren(box);
  shown();
  firstPage();
  document.getElementById("toast").classList.remove("on");
  window.scrollTo(0, 0);
  try {
    await page[3](box, argument, () => turn === showing, tab);
    refresh(page, argument, box, turn, tab);
    prepare();
  } catch (error) {
    if (error.status === 401) return signIn(me?.email);
    if (!error.status && error.code !== "offline") console.error(error);
    box.replaceChildren(h("div.notice.bad", { role: "alert" }, error.message), h("button.btn", { type: "button", onclick: show }, "Try again"));
  }
}

/** Looks for news behind a screen shown from kept answers, and draws it again, unless somebody is already working in it. */
async function refresh(page, argument, box, turn, tab) {
  const paths = shown();
  if (!paths.length) return;
  let touched = false;
  for (const kind of ["pointerdown", "keydown", "input"]) box.addEventListener(kind, () => { touched = true; }, { once: true });
  try {
    if (!(await changed(paths))) return;
    const current = () => turn === showing, next = h("div");
    if (!current() || touched) return;
    await page[3](next, argument, current, tab);
    shown();
    if (current() && !touched && !document.querySelector("dialog")) box.replaceWith(next);
  } catch (error) {
    if (turn !== showing) return;
    if (error.status === 401) signIn(me?.email); else toast(error.message, "bad");
  }
}

/** Asks ahead for the other screens, so that they open at once. */
let soon;
function prepare() {
  clearTimeout(soon);
  soon = setTimeout(() => {
    if (!me) return;
    for (const path of new Set(pages().flatMap(([id]) => NEEDS[id]))) if (!has(path)) fresh(path).catch(() => { /* the screen itself will say so */ });
  }, 300);
}
window.addEventListener("data-changed", () => { if (me) prepare(); });

async function open() {
  try {
    // The first screen's answers are asked for together with who this is.
    for (const path of NEEDS[location.hash.slice(1).split("/")[0]] ?? NEEDS.quizzes) fresh(path).catch(() => {});
    me = await call("GET", "me");
  } catch (error) {
    if (error.status !== 401) toast(error.message, "bad");
    return signIn();
  }
  title = me.title;
  main = frame();
  await show();
}

window.addEventListener("hashchange", show);
window.addEventListener("signed-out", () => signIn(me?.email));
open();
