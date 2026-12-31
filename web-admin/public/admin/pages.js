import { readBank, writeBank } from "./bank.js";
import { CHAPTERS } from "./book.js";
import { watch } from "./live.js";
import { certificateList, editPerson } from "./certificates.js";
import { busy, call, chip, city, confirm, dialog, empty, field, firstPage, fresh, get, guard, h, help, icon, iconButton, keep, ordinal, ownZone, parted, roundDate, roundTime, save, segments, table, toast, until, when } from "./ui.js";
import { FileProblem, readXlsx } from "./xlsx.js";

const head = (title, text, ...buttons) => h("div.page-head", {}, h("div", {}, h("h1", {}, title), text && h("p", {}, text)), buttons);
/** The head of a page that is opened from Quizzes, with the way back. */
const under = (...about) => { const made = head(...about); made.firstChild.prepend(h("a.back", { href: "#quizzes" }, icon("back", 16), "Quizzes")); return made; };
const tile = (value, label) => h("div.stat", {}, h("strong", {}, value), h("span", {}, label));
const many = (n, one, more = `${one}s`) => `${n.toLocaleString("en")} ${n === 1 ? one : more}`;
const LANGUAGES = [["en", "English"], ["ur", "Urdu"], ["roman", "Roman Urdu"]];
const languageNames = (keys) => LANGUAGES.filter(([key]) => keys.includes(key)).map(([, name]) => name).join(", ");
/** Everyone who enrolled: with an email, and with a name only. */
const enrolledIn = (one) => (one.registered ?? 0) + (one.named ?? 0);
/** Said only when somebody enrolled with a name only: "7 by email, 3 with name only". */
const enrolledHow = (email, named) => (named ? `${email.toLocaleString("en")} by email, ${named.toLocaleString("en")} with name only` : "");
/** The languages as short tags: EN UR RO. */
const languageTags = (keys) => h("span.tags", { title: languageNames(keys) }, LANGUAGES.filter(([key]) => keys.includes(key)).map(([key, name]) => h("span", {}, h("span", { "aria-hidden": "true" }, key.slice(0, 2).toUpperCase()), h("span.sr-only", {}, `${name} `))));
/** Nothing in this cell of a table. On a phone the line is left out. */
const none = () => h("span.faint.none", {}, "–");
/** A text in the first language that has it. */
const said = (texts) => h("span", { dir: "auto" }, LANGUAGES.map(([key]) => texts[key]).find(Boolean) ?? "–");
/** A text in this language, or a note that it has none. */
const inLanguage = (texts, key) => (texts[key] ? h("div", key === "ur" ? { dir: "rtl", lang: "ur" } : { lang: key === "roman" ? "ur-Latn" : "en" }, texts[key]) : h("div", {}, h("span.faint", {}, `Not in ${languageNames([key])}: `), said(texts)));

/** The time on this computer too, when the quiz is held in another time zone. */
const alsoHere = (at, zone) => (roundTime(at, zone) === roundTime(at, ownZone) ? "" : ` That is ${roundTime(at, ownZone)} where you are.`);

/** A list that is searched and filtered without going back to the server. */
function browser({ of, label, placeholder, filters, extra, draw }) {
  const input = h("input", { type: "search", placeholder, oninput: () => search() }), tools = h("div.tools"), list = h("div");
  let chosen = filters[0][0];
  const update = () => list.replaceChildren(draw(input.value.trim().toLowerCase(), chosen));
  /** Looking for something else starts at the first page. */
  const search = () => { firstPage(of); update(); };
  const drawTools = () => tools.replaceChildren(field(label, input), ...(extra ? extra(search) : []), segments("Show", filters.map(([id, name]) => [id, typeof name === "function" ? name() : name]), chosen, (id) => { chosen = id; drawTools(); search(); }));
  const refresh = () => { drawTools(); update(); };
  refresh();
  return { element: h("div", {}, tools, list), refresh, tools: drawTools };
}

// MARK: One quiz

const NEAR = ["Asia/Karachi", "Asia/Riyadh", "Asia/Dubai", "Asia/Kolkata", "Asia/Dhaka", "Europe/London", "America/New_York", "UTC"];

export async function round(box, id, current, open) {
  let tab = open ?? null, turn = 0, soon;
  const [first, { questions: bank }] = await Promise.all([get(`quizzes/${id}`), get("questions")]);
  const draw = (data) => {
    if (!current()) return;
    const { plan, round: here, locked: blocked, serverTime } = data, zone = plan.zone;
    const input = (type, key, props = {}) => h("input", { type, name: key, value: plan[key] ?? "", disabled: blocked, ...props });
    const number = (key, min, max, more) => input("number", key, { min, max, required: true, inputmode: "numeric", ...more });
    const zones = [...new Set([zone, ...NEAR, ...(Intl.supportedValuesOf?.("timeZone") ?? [])])];
    // Counted again whenever a language is ticked: a question must be complete in all of them.
    const approved = data.approved.reduce((sum, one) => sum + one.n, 0);
    const usable = (keys) => data.approved.filter((one) => keys.every((key) => one.languages.includes(key))).reduce((sum, one) => sum + one.n, 0);
    const boxes = LANGUAGES.map(([key]) => h("input", { type: "checkbox", value: key, checked: plan.languages.includes(key), disabled: blocked, onchange: () => drawWay() }));
    const ticked = () => boxes.filter((one) => one.checked).map((one) => one.value);
    const counted = h("p", { role: "status" });
    // Drawn from the pool, or chosen by hand. What was chosen is remembered while looking at the other.
    let byHand = !!plan.picked, picked = plan.picked ?? [];
    const byId = new Map(bank.map((one) => [one.id, one])), fits = (one) => one?.state === "approved" && ticked().every((key) => one.languages.includes(key));
    const way = h("div.way"), chosen = h("div"), maxField = h("div.fields", {}, field("Max questions", number("maxQuestions", 5, 50, { oninput: () => count() }), "5 to 50 in each quiz"));
    const drawWay = () => {
      way.replaceChildren(blocked ? h("p", {}, h("strong", {}, byHand ? "Chosen by hand" : "Drawn from the pool")) : segments("Which questions", [["pool", "From the pool"], ["hand", "I choose them"]], byHand ? "hand" : "pool", (to) => { byHand = to === "hand"; drawWay(); }),
        ...(byHand && !blocked ? [h("button.btn", { type: "button", onclick: () => pickQuestions(bank.filter(fits), picked.filter((key) => fits(byId.get(key))), (after) => { picked = after; drawWay(); }) }, picked.length ? "Change the questions" : "Choose questions")] : []));
      maxField.hidden = byHand;
      // A hidden field cannot be corrected, so it must not stop the form.
      if (byHand && !form.elements.maxQuestions.checkValidity()) form.elements.maxQuestions.value = plan.maxQuestions;
      chosen.hidden = !byHand;
      sayUnsaved();
      const gone = picked.filter((key) => !fits(byId.get(key)));
      chosen.replaceChildren(
        ...(gone.length && !blocked ? [notice(["warn", [`${many(gone.length, "chosen question")} cannot be used: not approved, or not complete in every allowed language. `, h("button.btn", { type: "button", onclick: () => { picked = picked.filter((key) => !gone.includes(key)); drawWay(); } }, `Take ${gone.length === 1 ? "it" : "them"} out`)]])] : []),
        h("div.bar", {}, h("strong", {}, picked.length ? `${many(picked.length, "question")} chosen` : "No question chosen yet"),
          picked.length > 0 && segments("Read the list in", LANGUAGES, readIn, (key) => { read(key); drawWay(); })),
        ...(picked.length ? [table("Chosen questions", [["Question", "strong"], ["Correct answer"], ["Chapter"]], picked.map((key) => byId.get(key)).filter(Boolean).sort((a, b) => a.chapter - b.chapter).map((one) => [inLanguage(one.text, readIn), h("div.right-answer", {}, inLanguage(one.options[one.correct], readIn)), chapterName(one.chapter)]))] : []));
      count();
    };
    const count = () => {
      if (byHand) {
        counted.className = "count warn";
        counted.textContent = ticked().length ? "" : "Allow at least one language.";
        return;
      }
      const keys = ticked(), n = usable(keys), max = Number(form.elements.maxQuestions.value) || plan.maxQuestions, few = !keys.length || n < max;
      counted.className = few ? "count warn" : "count";
      counted.textContent = !keys.length ? "Allow at least one language."
        : `${n} of ${many(approved, "approved question")} can be used with ${keys.length > 1 ? "these languages" : "this language"}.${!n ? " Without any, a round is cancelled 5 minutes before its start." : few ? ` That is fewer than Max questions, so a round has only ${n}.` : ""}`;
    };
    const save = h("button.btn.primary", { disabled: blocked }, here ? "Save changes" : "Create quiz"), saveWords = h("p", { role: "status" });
    const typed = () => JSON.stringify([...new FormData(form)].concat([ticked(), byHand && [...picked].sort()]));
    let before = null;
    const unsaved = () => before !== null && typed() !== before;
    const sayUnsaved = () => {
      if (blocked || before === null) return;
      const some = unsaved();
      saveWords.classList.toggle("some", some);
      saveWords.textContent = some ? "You have changes that are not saved." : here ? "Everything is saved." : "Nothing is planned until you create it.";
      if (here) save.disabled = !some;
    };

    const notices = [];
    if (here?.state === "planned") {
      const minutes = Math.ceil(Math.max(300, plan.joinSeconds) / 60), add = [" ", h("a", { href: "#questions" }, "Go to Questions")];
      if (plan.picked) {
        if (here.questions < plan.picked.length) notices.push([here.questions ? "warn" : "bad", [`Only ${here.questions} of the ${plan.picked.length} chosen questions can be used now. ${here.questions ? `This quiz will ask ${here.questions}.` : `This quiz will be cancelled ${minutes} minutes before the start.`} Change them under Questions, or approve them again.`, add]]);
      } else if (!here.questions) notices.push(["bad", [approved ? "No approved question is complete in all of this quiz’s languages" : "No questions yet", `: this quiz will be cancelled ${minutes} minutes before the start.`, add]]);
      else if (here.questions < plan.maxQuestions) notices.push(["warn", [`Only ${many(here.questions, "question")} can be used now, so this quiz will ask ${here.questions}, not ${plan.maxQuestions}.`, add]]);
    }
    if (here?.state === "running") notices.push(["warn", "The quiz is running, so it can no longer be changed."]);
    if (here?.state === "starting" || (here?.state === "planned" && blocked)) notices.push(["warn", "The quiz is about to start, so it can no longer be changed. You can still cancel it."]);
    if (!data.on && (!here || here.state === "planned")) notices.push(["warn", "Players do not see this quiz while quizzes are turned off. Turn them on in the list of quizzes."]);
    if (!data.email) notices.push(["bad", "Sending emails is not set up, so nobody can enroll. The README says how to set it up."]);
    const unwritten = plan.languages.filter((key) => !data.rules.includes(key));
    if (data.rules.length && unwritten.length) notices.push(["warn", `The prize rules are not written in ${languageNames(unwritten)}.`]);

    const planning = !here || here.state === "planned" || here.state === "starting" || here.state === "running";
    const details = h("div", { role: "tabpanel", "aria-label": "Details" }), asked = h("div", { role: "tabpanel", "aria-label": "Questions" }), others = h("div", { role: "tabpanel" }), onAir = h("div.on-air", { role: "tabpanel", "aria-label": "Live" });
    const around = [];
    const form = h("form", {
      onsubmit: busy(async () => {
        const value = Object.fromEntries(new FormData(form));
        for (const key of ["maxQuestions", "answerSeconds", "joinSeconds", "points", "maxPlayers"]) value[key] = Number(value[key]);
        const after = await call(here ? "PUT" : "POST", here ? `quizzes/${here.id}` : "quizzes", { ...value, languages: ticked(), picked: byHand ? picked : null });
        guard();
        const said = `${here ? "Saved" : "The quiz is created"}: ${roundTime(after.round.startsAt, after.plan.zone)}.`;
        if (!here) return leave(said);
        keep(`quizzes/${here.id}`, after);
        draw(after);
        toast(said);
      }),
    },
    details, asked,
    !blocked && h("div.save", {}, saveWords, save));
    form.addEventListener("input", sayUnsaved);
    // What must be corrected may be on the other tab.
    form.addEventListener("invalid", ({ target }) => go(asked.contains(target) ? "questions" : "details"), true);
    details.append(h("section.card", {},
      h("h2", {}, "Quiz"),
      h("div.fields", {}, field("Quiz title", input("text", "title", { maxlength: "35", required: true }), "Shown on the card, in reminders and in the results. Up to 35 characters.", ".wide")),
      h("fieldset.languages", {}, h("legend", {}, "Allowed languages"), h("div", {}, LANGUAGES.map(([, name], index) => h("label", {}, boxes[index], name))), h("small", {}, "Players choose one of these. With only one, it is shown to them with nothing to choose.")),
      h("h3", {}, "Schedule"),
      h("div.fields", {},
        field("Date", input("date", "date", { required: true }), "The day this quiz is held"),
        field("Time", input("time", "time", { required: true }), "Avoid Jumu’ah and salah times"),
        field("Time zone", h("select", { name: "zone", disabled: blocked }, zones.map((name) => h("option", { value: name, selected: name === zone }, NEAR.includes(name) && name !== "UTC" ? city(name) : name.replaceAll("_", " ")))), "Players see their own time")),
      !blocked && h("p.hint", {}, "Changes lock 5 minutes before the start. With a start sooner than that, the quiz locks as you save. Phones update their reminders only when the app is next opened, so avoid changing the title or time on the last day.")),
    h("section.card", {},
      h("h2", {}, "Limits and points"),
      h("div.fields", {},
        field("Answer time, seconds", number("answerSeconds", 10, 60), "10 to 60 for each question. The next opens 2 seconds after."),
        field("Joining opens, seconds before", number("joinSeconds", 30, 600), "30 to 600. Enrolling closes then."),
        field("Points for a right answer", number("points", 1, 100), "1 to 100"),
        field("Max players", number("maxPlayers", 1, 2000), "1 to 2,000"))));
    asked.append(planning ? h("section.card", {}, h("h2", {}, "Questions"), way, maxField, counted, chosen,
      blocked && h("p.muted", {}, "Which questions were drawn is shown here when the quiz has ended.")) : h("div"));
    if (!planning) drawnFor(here.id).then((list) => asked.replaceChildren(...list), (error) => asked.replaceChildren(empty(error.status === 404 ? "No questions were drawn for this quiz." : error.message)));
    if (planning) drawWay();
    before = typed();
    if (!blocked) guard(() => form.isConnected && unsaved());
    sayUnsaved();

    // Live is there from when joining opens, and stays on this screen after the end.
    const joined = here?.joinsAt != null && serverTime >= here.joinsAt && here.state !== "planned", live = joined || (tab === "live" && ["finished", "cancelled"].includes(here?.state));
    tab ??= live ? "live" : "details";
    // Details and Questions are one form, so what is typed stays while looking at another tab.
    const tabs = [...(live ? [["live", "Live"]] : []), ["details", "Details"], ["questions", "Questions"], ...(here ? [["players", "Players"]] : []), ...(here?.state === "finished" ? [["results", "Results"]] : []), ...(here && here.state !== "cancelled" ? [["certificates", "Certificates"]] : [])];
    const bar = h("div.quiz-tabs", { role: "tablist", "aria-label": "Quiz" }), registered = tile(here && enrolledIn(here).toLocaleString("en"), "enrolled"), enrolled = tile(here?.enrolled.toLocaleString("en"), "players approved for the prize");
    const go = (to) => {
      tab = tabs.some(([key]) => key === to) ? to : "details";
      bar.replaceChildren(...tabs.map(([key, name]) => h(`button${key === tab ? ".on" : ""}`, { type: "button", role: "tab", "aria-selected": String(key === tab), onclick: () => { go(key); bar.querySelector(".on").focus(); } }, name)));
      form.hidden = tab !== "details" && tab !== "questions";
      details.hidden = tab !== "details";
      asked.hidden = tab !== "questions";
      const watching = tab === "live";
      others.hidden = !form.hidden || watching;
      onAir.hidden = !watching;
      for (const one of around) if (one) one.hidden = watching;
      // Before the start the live screen has this button itself.
      if (cancel) cancel.hidden = watching && here.state === "starting";
      if (here) window.history.replaceState(null, "", `#round/${here.id}${tab === "details" && !live ? "" : `/${tab}`}`);
      if (watching) return void follow();
      turn++;
      if (form.hidden && others.dataset.tab !== tab) {
        others.dataset.tab = tab;
        others.setAttribute("aria-label", tab === "players" ? "Players" : tab === "results" ? "Results" : "Certificates");
        const inside = h("div", {}, h("p.muted", {}, "Loading…"));
        others.replaceChildren(inside);
        const seen = (all, approved) => { registered.firstChild.textContent = all.toLocaleString("en"); enrolled.firstChild.textContent = approved.toLocaleString("en"); };
        (tab === "players" ? playerList(inside, here.id, current, seen) : tab === "results" ? resultList(inside, here.id, current, true) : certificateList(inside, here.id, current, browser)).catch((error) => inside.replaceChildren(h("div.notice.bad", { role: "alert" }, error.message)));
      }
    };
    const cancelButton = () => h("button.btn.danger", {
      type: "button",
      onclick: () => confirm("Cancel this quiz?", `The quiz of ${roundTime(here.startsAt, zone)} will not be held, and this cannot be undone. ${many(enrolledIn(here), "player")} enrolled for it.${here.state === "running" ? " It stops at once for everyone playing." : ""}`, "Cancel the quiz", async () => {
        await call("POST", `quizzes/${here.id}/cancel`);
        leave("The quiz is cancelled.");
      }),
    }, "Cancel this quiz");
    const cancel = ["planned", "starting", "running"].includes(here?.state) && cancelButton();
    /** Asks for the quiz again and draws it, on this tab or another. */
    const again = async (to) => {
      const after = await fresh(`quizzes/${id}`);
      if (!current() || !box.isConnected) return;
      tab = to;
      draw(after);
    };
    const follow = () => {
      const mine = ++turn;
      watch(onAir, here.id, {
        watching: () => current() && mine === turn, when: `${roundTime(here.startsAt, zone).split(", ").at(-1)} ${city(zone)}`, cancel: cancelButton, results: () => go("results"),
        languages: (show) => plan.languages.length > 1 && segments("Read the questions in", LANGUAGES.filter(([key]) => plan.languages.includes(key)), readIn, (key) => { read(key); show(); }), inLanguage, read: () => readIn,
        // The rest of the page changes with it: a quiz that started or ended has other tabs and buttons.
        moved: (_from, phase) => {
          const state = { waiting: "starting", joining: "starting", question: "running", pause: "running", saving: "running", done: "finished", cancelled: "cancelled" }[phase];
          if (state === here.state) return false;
          again("live").catch((error) => toast(error.message, "bad"));
          return true;
        },
      }).catch((error) => { if (current() && mine === turn) { if (error.status === 404) go(here.state === "finished" ? "results" : "details"); else onAir.replaceChildren(h("div.notice.bad", { role: "alert" }, error.message)); } });
    };
    around.push(...notices.map(notice));
    if (!here) go(tab);
    if (!here) return void box.replaceChildren(data.again
      ? under("Run a quiz again", `It starts with the settings of the quiz of ${roundTime(data.again.startsAt, zone)}. Change what you like and choose a new date. This is a new quiz: its questions are drawn from the pool unless you choose them, players enroll again, and the earlier quiz keeps its results.`)
      : under("New quiz", "It starts with the settings of the quiz you created last. Choose its date and time."), ...around, bar, form);
    const tiles = h("div.grid.tiles.four", {},
      here.state === "planned" || here.state === "starting" ? tile(until(here.startsAt, serverTime), "until the start") : null,
      registered, enrolled, !planning ? tile(String(here.questions), "questions") : plan.picked ? tile(String(here.questions), "chosen questions") : tile(`${here.questions} of ${approved}`, "approved questions to be drawn"));
    box.replaceChildren(
      under([`${here.title} `, chip(...QUIZ_STATES[here.state])], `${roundTime(here.startsAt, zone)}, ${city(zone)} time.${alsoHere(here.startsAt, zone)}`, !planning && h("a.btn", { href: `#round/new?from=${here.id}` }, "Run again"), cancel),
      ...around, tiles, bar, form, others, onAir);
    around.push(tiles);
    if (current()) document.title = document.title.replace(/^[^·]*/, `${here.title} `);
    go(tab);
    // An open page turns to Live by itself when joining opens, unless somebody is working with the players.
    clearTimeout(soon);
    // While quizzes are off it will not be held, and can still be changed: drawing it again would lose what is typed.
    const wait = joined || here.joinsAt == null || !(data.on || blocked) ? null : here.joinsAt - serverTime;
    if (wait !== null && wait < 86_400_000) soon = setTimeout(() => { if (current() && box.isConnected) again(tab === "players" ? tab : "live").catch((error) => toast(error.message, "bad")); }, wait > 0 ? wait + 300 : 5000);
  };
  draw(first);
}

/** A window to choose the questions of a quiz: only those it can use, that is approved and complete in all its languages. */
function pickQuestions(bank, before, done) {
  const picked = new Set(before), go = h("button.btn.primary", { type: "button" }), chapter = h("select", { "aria-label": "Chapter" }, h("option", { value: "" }, "All chapters"), CHAPTERS.map((_, index) => h("option", { value: String(index + 1) }, chapterName(index + 1))));
  const unasked = bank.filter((one) => !one.asked).length;
  const say = () => { go.textContent = `Use ${many(picked.size, "question")}`; go.disabled = picked.size < 5 || picked.size > 50; };
  firstPage("Questions to choose from");
  const list = browser({
    of: "Questions to choose from", label: "Find a question", placeholder: "Words of the question or an answer",
    filters: [["all", () => `All ${bank.length}`], ["new", () => `Never asked ${unasked}`], ["picked", () => `Chosen ${picked.size}`]],
    extra: (update) => {
      chapter.onchange = update;
      return [field("Chapter", chapter, null, ".narrow"), segments("Read the list in", LANGUAGES, readIn, (key) => { read(key); list.refresh(); })];
    },
    draw: (words, filter) => {
      const found = bank.filter((one) => (filter === "all" || (filter === "new" ? !one.asked : picked.has(one.id))) && (!chapter.value || one.chapter === Number(chapter.value)) && hasWords(one, words));
      if (!found.length) return empty(bank.length ? "No question matches." : "No approved question is complete in all of this quiz’s languages.");
      const boxes = new Map(found.map((one) => [one.id, h("input", { type: "checkbox", checked: picked.has(one.id), "aria-label": `Choose: ${said(one.text).textContent}`, onchange: ({ target }) => choose([one], target.checked) })]));
      const choose = (these, on) => {
        for (const one of these) { if (on) picked.add(one.id); else picked.delete(one.id); boxes.get(one.id).checked = on; }
        say();
        tell();
        list.tools();
      };
      const count = h("span", { role: "status" }), tell = () => { count.textContent = `${picked.size} chosen, of 5 to 50.`; };
      tell();
      return h("div", {},
        h("div.choose", {}, count, h("button.btn", { type: "button", onclick: () => choose(found, true) }, `Choose all ${found.length} shown`), h("button.btn", { type: "button", onclick: () => choose(found, false) }, "Choose none of these")),
        table("Questions to choose from", [["Choose", "pick"], ["Question", "strong"], ["Correct answer"], ["Chapter"]], found.map((one) => [boxes.get(one.id), inLanguage(one.text, readIn), h("div.right-answer", {}, inLanguage(one.options[one.correct], readIn)), chapterName(one.chapter)])));
    },
  });
  say();
  dialog("Choose the questions", [h("p", {}, "Approved questions that are complete in every allowed language. All the questions you choose are asked, each player in an order of their own."), list.element],
    (close) => [h("button.btn.ghost", { type: "button", onclick: close }, "Close"), (go.addEventListener("click", () => { close(); done([...picked]); }), go)], { wide: true });
}

const notice = ([kind, words]) => h(`div.notice.${kind}`, { role: "status" }, words);
/** Back to the list, which then says what was done. */
function leave(words) {
  window.addEventListener("hashchange", () => toast(words), { once: true });
  location.hash = "quizzes";
}

// MARK: Players

/** With a quiz it is a tab of that quiz's page. Without one: the next quiz, and the reported names. */
export const players = (box, id, current) => (id ? round(box, id, current, "players") : playerList(box, null, current));
export const results = (box, id, current) => (id ? round(box, id, current, "results") : resultList(box, null, current));

/** `inside` the page of a quiz, which has the heading, it is told how many are enrolled and approved. */
async function playerList(box, argument, current, inside) {
  const load = async () => {
    const [data, { on, zone }] = await Promise.all([get(`players${argument ? `?round=${encodeURIComponent(argument)}` : ""}`), get("quizzes")]);
    if (!current()) return;
    const { round: here, rounds, reports, last, lastKeptOut, named } = data, all = data.players, enrolled = () => all.filter((one) => one.enrolled).length;
    const reportList = reports.length > 0 && h("section.card", {},
      h("h2", {}, "Reported names"),
      table("Reported names", [["Name", "strong"], ["Reports", "num"], ["Last"], ["Action", "actions"]], reports.map((one) => [one.name, String(one.count), when(one.at), [
        h("button.btn", { type: "button", onclick: busy(async () => { await call("POST", `reports/${one.id}`, { action: "dismiss" }); await load(); }) }, "Name is fine"),
        h("button.btn.danger", { type: "button", onclick: () => confirm("Hide this name?", `“${one.name}” becomes “Player” in the results, and for this player from now on.`, "Hide the name", async () => { await call("POST", `reports/${one.id}`, { action: "hide" }); await load(); }) }, "Hide name")]])));
    const auto = h("a.btn", { href: "#auto-approve" }, "Auto-approve list");
    if (!here) return void box.replaceChildren(...[under("Players", "No quiz is planned, so nobody can enroll. Create one under Quizzes.", auto), reportList].filter(Boolean));

    const summary = h("p"), again = h("div");
    const names = new Map();
    for (const one of all) names.set(one.name.toLowerCase(), (names.get(one.name.toLowerCase()) ?? 0) + 1);
    const twins = [...names].filter(([, n]) => n > 1).map(([name]) => all.find((one) => one.name.toLowerCase() === name).name);

    const set = (one, value) => busy(async () => {
      await call("POST", "players/enroll", { roundId: here.id, playerId: one.id, enrolled: value });
      one.enrolled = value;
      refresh();
      toast(value ? `${one.name} is approved for the prize round.` : `${one.name} is out of the prize round.`);
    });
    const list = browser({
      of: "Enrolled players", label: "Find a player", placeholder: "Email or name",
      filters: [["all", () => `All ${all.length}`], ["yes", () => `Approved ${enrolled()}`], ["no", () => `Not approved ${all.length - enrolled()}`]],
      draw: (words, filter) => {
        const found = all.filter((one) => (filter === "all" || one.enrolled === (filter === "yes")) && (!words || `${one.email} ${one.name} ${one.quizName} ${one.arabicName ?? ""}`.toLowerCase().includes(words)));
        if (!found.length) return empty(all.length ? "No player matches." : here.open ? "Nobody has enrolled for this quiz yet." : "Nobody is on the list of this quiz.");
        return table("Enrolled players", [["Name", "strong"], ["Urdu/Arabic name"], ["Email"], ["Enrolled"], ["Phone"], ["Prize round"], ["Action", "actions"]], found.map((one) => [
          h("div", {}, one.name, one.quizName !== one.name && h("span.mail.flow", {}, `In the quiz: ${one.quizName}`)), one.arabicName ? h("bdi.arabic", { lang: "ar" }, one.arabicName) : "", one.email, when(one.registeredAt), one.platform === "ios" ? "iPhone" : "Android", one.enrolled ? chip("Approved", "good") : chip("Not approved", "warn"),
          h("div.wrap.tight", {}, here.open && [
            one.enrolled ? iconButton("undo", "Take out", `${one.name}, of the prize round`, { onclick: set(one, false) }) : iconButton("check", "Approve", `${one.name} for the prize round`, { onclick: set(one, true), kind: ".primary" }),
            iconButton("trash", "Remove", `${one.name} from this quiz`, { kind: ".danger", onclick: () => confirm(`Remove ${one.name}?`, `${one.email} is taken off the list for this round, and can enroll again until enrolling closes. The auto-approve list no longer approves them for this quiz.`, "Remove", async () => {
              await call("POST", "players/remove", { roundId: here.id, playerId: one.id });
              all.splice(all.indexOf(one), 1);
              refresh();
            }) })],
          iconButton("dots", "Edit", `details of ${one.name}`, { onclick: () => editPerson(one, async (names) => {
            const { people } = await call("POST", `certificates/${here.id}/name`, { keys: [`p:${one.id}`], ...names }), now = people.find((person) => person.key === `p:${one.id}`);
            one.name = now.name;
            one.arabicName = now.arabicName;
            refresh();
            toast("Saved.");
          }) })),
        ]));
      },
    });
    const refresh = () => {
      summary.replaceChildren(h("strong", {}, `${all.length + named.length} enrolled${named.length ? ` (${enrolledHow(all.length, named.length)})` : ""}, ${enrolled()} approved for the prize round. `), here.open ? "Everyone in the first list confirmed their email with a code. Approve the ones who may win 1st, 2nd or 3rd place, before the quiz starts." : "This quiz has started, ended or was cancelled, so the list can no longer change.");
      list.refresh();
      inside?.(all.length + named.length, enrolled());
    };
    refresh();
    const leftOut = (n) => (n ? ` ${n} left out because an admin took them out.` : "");
    again.append(h("button.btn", { type: "button", disabled: !last || !here.open, title: last ? null : `Nobody from the last prize round is waiting to be approved.${leftOut(lastKeptOut)}`, onclick: () => confirm("Approve the last quiz’s players?", `${many(last, "player")} from the last quiz’s prize round enrolled again. Each gets an email.${leftOut(lastKeptOut)}`, "Approve them", async () => {
      const { changed, keptOut } = await call("POST", "players/enroll-last", { roundId: here.id });
      await load();
      toast(`${many(changed, "player")} approved for the prize round.${leftOut(keptOut)}`);
    }, { danger: false }) }, "Approve the last quiz’s players"));
    box.replaceChildren(...[
      inside ? h("div.bar", {}, summary, auto, again) : under("Players", `For the quiz of ${roundTime(here.startsAt, zone)}, ${city(zone)} time.${on ? "" : " Players cannot enroll while quizzes are off."}`, auto, again),
      !inside && rounds.length > 1 && h("div.tools", {}, pickQuiz(rounds, here, zone)),
      !inside && reportList, !inside && summary, list.element,
      h("section.section", {}, h("div.section-head", {}, h("h2", {}, `Enrolled with name only (${named.length})`)),
        h("p.muted", {}, "They just play and cannot win a place, so there is nothing to approve. From older versions of the app they show only once they join."),
        named.length ? table("Enrolled with name only", [["Name", "strong"], ["Enrolled"], ["Phone"]], named.map((one) => [one.name, when(one.at), one.platform === "ios" ? "iPhone" : "Android"])) : empty("Nobody yet.")),
      h("p.after", {}, `${twins.length ? `More than one player is called ${twins.slice(0, 3).join(" or ")}: check the email before you approve. ` : ""}An approved player gets an email saying so.`),
    ].filter(Boolean));
  };
  await load();
}

/** Which quiz the list of players is about: one still to come, or a past one that people enrolled for. */
function pickQuiz(rounds, here, zone) {
  const pick = h("select", { onchange: () => { location.hash = `players/${pick.value}`; } }, [["Now and next", true], ["Past quizzes", false]].map(([label, ahead]) => {
    const these = rounds.filter((one) => ["planned", "starting", "running"].includes(one.state) === ahead);
    return these.length > 0 && h("optgroup", { label }, these.map((one) => h("option", { value: one.id, selected: one.id === here.id }, `${roundTime(one.startsAt, zone)} · ${one.title}${ahead ? "" : ` (${QUIZ_STATES[one.state][0].toLowerCase()})`}`)));
  }).filter(Boolean));
  return field("Enrolled for quiz", pick, "Past quizzes keep their list for 30 days");
}

// MARK: Auto-approve

export async function autoApprove(box, _argument, current) {
  let { people } = await get("auto-approve");
  if (!current()) return;
  const known = () => people.filter((one) => one.name !== null).length;
  const list = browser({
    of: "Auto-approve list", label: "Find someone", placeholder: "Email or name",
    filters: [["all", () => `All ${people.length}`], ["yes", () => `Enrolled before ${known()}`], ["no", () => `Not yet ${people.length - known()}`]],
    draw: (words, filter) => {
      const found = people.filter((one) => (filter === "all" || (one.name !== null) === (filter === "yes")) && (!words || `${one.email} ${one.name ?? ""}`.toLowerCase().includes(words)));
      if (!found.length) return empty(people.length ? "Nobody matches." : "Nobody is on the list yet.");
      return table("Auto-approve list", [["Email", "strong"], ["Name"], ["Added by"], ["Added"], ["Action", "actions"]], found.map((one) => [
        one.email, one.name ?? h("span.faint", {}, "Not yet"), one.admin ?? "–", when(one.addedAt),
        h("button.btn.danger", { type: "button", "aria-label": `Remove ${one.email}`, onclick: () => confirm("Take off the list?", `${one.email} is no longer approved automatically. A place they already have in a prize round stays: to take it away, use “Take out” under Players.`, "Take off the list", async () => {
          update(await call("POST", "auto-approve/remove", { email: one.email }));
          toast(`${one.email} is off the list.`);
        }) }, "Remove"),
      ]));
    },
  });
  const update = (after) => {
    people = after.people;
    keep("auto-approve", { people });
    list.refresh();
  };
  const emails = h("textarea", { rows: "3", name: "emails", required: true, autocomplete: "off", autocapitalize: "off", spellcheck: "false", placeholder: "one@example.com, two@example.com" });
  const problem = h("p.error", { role: "alert", hidden: true });
  const add = busy(async () => {
    problem.hidden = true;
    const after = await call("POST", "auto-approve", { emails: emails.value });
    emails.value = "";
    firstPage("Auto-approve list");
    update(after);
    toast([after.added ? `${many(after.added, "email")} added.` : "Nothing new to add.", after.already && `${after.already} already on the list.`, after.enrolled && `${many(after.enrolled, "player")} approved for the prize round now.`].filter(Boolean).join(" "));
  }, (error) => { problem.textContent = error.message; problem.hidden = false; });
  box.replaceChildren(
    under("Auto-approve", "Whoever is on this list and enrolls is approved for the prize round 1 minute later, in every quiz."),
    h("form.card", { onsubmit: add },
      h("h2", {}, "Add people"),
      h("div.fields", {}, field("Email addresses", emails, "One or many, with spaces, commas or new lines between them.", ".wide")), problem,
      h("p.muted.spaced", {}, "Someone already enrolled for a quiz that has not started is approved for the prize round straight away, and gets an email."),
      h("button.btn.primary", {}, "Add to the list")),
    list.element,
    h("p.after", {}, "Taking someone off this list does not take away a place they already have: use “Take out” under Players. Someone you take out or remove there is not approved automatically for that quiz again, only by your own “Approve”."),
    h("p.after", {}, "This list keeps emails of people who may never have enrolled: remove the ones no longer needed. The privacy policy must mention it."));
}

// MARK: Questions

const STATES = { approved: ["Approved", "good"], waiting: ["Needs approval", "warn"], off: ["Off", ""] };
const chapterName = (number) => `${number}. ${CHAPTERS[number - 1].name}`;

/** Whether these words, in small letters, are in a question, an answer or the name of the chapter. */
const hasWords = (one, words) => !words || [one.text, ...one.options].flatMap(Object.values).concat(chapterName(one.chapter)).join(" ").toLowerCase().includes(words);

// The language the list is read in. This browser remembers it.
const READ_IN = "questions-language";
let readIn = "en";
try { readIn = LANGUAGES.map(([key]) => key).find((key) => key === localStorage.getItem(READ_IN)) ?? "en"; } catch { /* storage unavailable */ }
const read = (key) => {
  readIn = key;
  try { localStorage.setItem(READ_IN, key); } catch { /* storage unavailable */ }
};

export async function questions(box, _argument, current) {
  let { questions: all } = await get("questions");
  if (!current()) return;
  const chosen = new Set(), canApprove = (one) => one.state === "waiting" && one.languages.length > 0, canDisapprove = (one) => one.state === "approved", canChoose = (one) => canApprove(one) || canDisapprove(one);
  const summary = h("p"), count = (state) => all.filter((one) => one.state === state).length;
  const chapter = h("select", {}, h("option", { value: "" }, "All chapters"), CHAPTERS.map((_, index) => h("option", { value: String(index + 1) }, chapterName(index + 1))));
  const put = (saved) => {
    const at = all.findIndex((one) => one.id === saved.id);
    if (at < 0) all.push(saved); else all[at] = saved;
    all.sort((a, b) => a.chapter - b.chapter);
    refresh();
  };
  const list = browser({
    of: "Question bank", label: "Find a question", placeholder: "Words of the question or an answer",
    filters: [["all", () => `All ${all.length}`], ["approved", () => `Approved ${count("approved")}`], ["waiting", () => `Needs approval ${count("waiting")}`]],
    extra: (update) => {
      chapter.onchange = update;
      return [field("Chapter", chapter, null, ".narrow"), segments("Read the list in", LANGUAGES, readIn, (key) => { read(key); list.refresh(); })];
    },
    draw: (words, filter) => {
      const found = all.filter((one) => (filter === "all" || one.state === filter) && (!chapter.value || one.chapter === Number(chapter.value))
        && hasWords(one, words));
      // Only what is in the list can be chosen, so that nothing out of sight is approved or disapproved.
      const open = found.filter(canChoose), ids = new Set(open.map((one) => one.id));
      for (const one of chosen) if (!ids.has(one)) chosen.delete(one);
      if (!found.length) return empty(all.length ? "No question matches." : "There are no questions yet. Add the first one.");

      let here = [];
      const boxes = new Map(open.map((one) => [one.id, h("input", { type: "checkbox", checked: chosen.has(one.id), "aria-label": `Choose: ${said(one.text).textContent}`, onchange: ({ target }) => choose([one], target.checked) })]));
      const page = h("input", { type: "checkbox", onchange: () => choose(here, page.checked) }), count_ = h("span", { role: "status" });
      const every = h("button.btn", { type: "button", onclick: () => choose(open, true) }, `Choose all ${open.length}`), none = h("button.btn", { type: "button", onclick: () => choose(open, false) }, "Choose none");
      const approve = h("button.btn.primary", { type: "button", onclick: () => settle(true) }), decline = h("button.btn.danger", { type: "button", onclick: () => settle(false) });
      const choose = (these, on) => {
        for (const one of these) { if (on) chosen.add(one.id); else chosen.delete(one.id); boxes.get(one.id).checked = on; }
        drawBar();
      };
      const bar = h("div.choose.bulk", {}, h("label", {}, page, "Choose this page"), count_, every, none, decline, approve);
      const drawBar = () => {
        const on = here.filter((one) => chosen.has(one.id)).length;
        page.disabled = !here.length;
        page.checked = here.length > 0 && on === here.length;
        page.indeterminate = on > 0 && on < here.length;
        count_.textContent = chosen.size ? `${chosen.size} chosen` : "";
        every.hidden = open.length <= here.length || chosen.size === open.length;
        none.hidden = !chosen.size;
        const ready = open.filter((one) => chosen.has(one.id) && canApprove(one)).length;
        approve.disabled = !ready;
        approve.textContent = ready ? `Approve ${ready}` : "Approve";
        const back = open.filter((one) => chosen.has(one.id) && canDisapprove(one)).length;
        decline.disabled = !back;
        approve.hidden = decline.hidden = !chosen.size;
        bar.classList.toggle("on", chosen.size > 0);
        decline.textContent = back ? `Disapprove ${back}` : "Disapprove";
      };
      const rows = table("Question bank", [...(open.length ? [["Choose", "pick"]] : []), ["Question", "strong"], ["Correct answer"], ["Languages"], ["State"], ["Action", "actions"]], found.map((one) => [
        ...(open.length ? [boxes.get(one.id) ?? ""] : []), inLanguage(one.text, readIn), h("div.right-answer", {}, inLanguage(one.options[one.correct], readIn)), one.languages.length ? languageTags(one.languages) : h("span.faint", {}, "None complete"),
        chip(...STATES[one.state]), h("button.btn", { type: "button", "aria-label": `Edit: ${said(one.text).textContent}`, onclick: () => edit(one, put) }, "Edit"),
      ]), { drawn: (from, to) => { here = found.slice(from, to).filter(canChoose); drawBar(); } });
      return open.length ? h("div", {}, bar, rows) : rows;
    },
  });
  const settle = (approve) => {
    const picked = all.filter((one) => chosen.has(one.id) && (approve ? canApprove(one) : canDisapprove(one)));
    const these = picked.map(({ id, updatedAt }) => ({ id, updatedAt })), it = these.length === 1 ? "It" : "They";
    const [title, text, label] = approve
      ? [`Approve ${many(these.length, "question")}?`, `${it} can be drawn for a quiz from then on. Approve only what you have read, with all four answers: Edit shows them.`, `Approve ${these.length}`]
      : [`Disapprove ${many(these.length, "question")}?`, `${it} will go back to “Needs approval”, and will not be drawn for a quiz until approved again.`, `Disapprove ${these.length}`];
    confirm(title, text, label, async () => {
      const after = await call("POST", `questions/${approve ? "approve" : "decline"}`, { questions: these }), left = these.length - after.done;
      all = after.questions;
      chosen.clear();
      refresh();
      toast(`${many(after.done, "question")} ${approve ? "approved" : "disapproved"}.${left ? ` ${many(left, "question")} had been changed meanwhile and ${left === 1 ? "was" : "were"} left as ${left === 1 ? "it is" : "they are"}: look again.` : ""}`);
    }, { danger: false });
  };
  const refresh = () => {
    summary.replaceChildren(h("strong", {}, `${many(all.length, "question")}, ${count("approved")} approved. `), "A round uses only approved questions that are complete in every allowed language.");
    list.refresh();
  };
  refresh();
  const replace = (now) => { all = now; chosen.clear(); refresh(); };
  box.replaceChildren(head("Questions", null,
    h("button.btn", { type: "button", onclick: () => fromExcel(all, replace) }, "Import from Excel"),
    h("button.btn", { type: "button", disabled: !all.length, onclick: busy(async () => { save(await writeBank(all), `quiz-questions-${new Date().toLocaleDateString("en-CA")}.xlsx`); toast(`${many(all.length, "question")} exported: the whole bank.`); }) }, "Export to Excel"),
    h("button.btn.primary", { type: "button", onclick: () => edit(null, put) }, icon("plus", 16), "Add a question")), summary, list.element,
    h("p.after", {}, "Turn a question off if the schools differ on it. It stays here but is never drawn."));
}

const KINDS = { problem: ["Problem", "bad"], change: ["Change", "warn"], new: ["New", "good"] };

/** Chooses an Excel file, shows what it would do, and does it only when told to. */
function fromExcel(bank, done) {
  const input = h("input", { type: "file", accept: ".xlsx,application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
  const preview = h("div", { role: "status" }), problem = h("p.error", { role: "alert", hidden: true }), failed = (error) => { problem.textContent = error.message; problem.hidden = false; };
  const go = h("button.btn.primary", { type: "button", hidden: true });
  let ready = [], turn = 0;
  const asSent = ({ number, id, before, question }) => ({ row: number, id, updatedAt: before?.updatedAt, ...question });

  const look = async (file) => {
    const mine = ++turn;
    ready = [];
    go.hidden = true;
    problem.hidden = true;
    preview.replaceChildren(h("p.muted", {}, "Reading the file…"));
    try {
      if (file.size > 10 * 1024 * 1024) throw new FileProblem("The file is larger than 10 MB.");
      const { rows, ignored } = readBank(await readXlsx(new Uint8Array(await file.arrayBuffer())), bank), sent = rows.filter(({ kind }) => kind === "new" || kind === "change");
      if (sent.length > 500) throw new FileProblem(`${sent.length.toLocaleString("en")} questions are new or changed. Import up to 500 at a time.`);
      const { problems } = sent.length ? await call("POST", "questions/import", { check: true, questions: sent.map(asSent) }) : { problems: [] };
      if (mine !== turn) return;
      for (const { row, message } of problems) Object.assign(rows.find((one) => one.number === row), { kind: "problem", message });
      draw(rows, ignored);
    } catch (error) {
      if (mine !== turn) return;
      preview.replaceChildren();
      if (error.status === 401) window.dispatchEvent(new Event("signed-out"));
      if (!error.status && !(error instanceof FileProblem)) console.error(error);
      failed(error);
    }
  };

  const draw = (rows, ignored) => {
    const of = (kind) => rows.filter((one) => one.kind === kind), same = of("same").length, bad = of("problem"), changes = of("change");
    ready = rows.filter(({ kind }) => kind === "new" || kind === "change");
    const again = changes.filter((one) => one.words && one.before.state === "approved").length, older = changes.filter((one) => one.older).length;
    const listed = [...bad, ...changes, ...of("new")];
    firstPage("Questions of the file");
    preview.replaceChildren(
      h("p.spaced", {}, h("strong", {}, rows.length ? `${of("new").length} new, ${changes.length} changed, ${bad.length} with a problem. ` : "There are no questions in this file. "), same ? `${many(same, "question")} ${same === 1 ? "is" : "are"} already in the bank as ${same === 1 ? "it is" : "they are"} here.` : ""),
      ...(bad.length ? [notice(["bad", `${many(bad.length, "row")} will be left out. Correct ${bad.length === 1 ? "it" : "them"} in Excel and choose the file again.`])] : []),
      ...(again ? [notice(["warn", `${many(again, "approved question")} will need approval again, because the words or the right answer change. Until then no quiz can use ${again === 1 ? "it" : "them"}.`])] : []),
      ...(older ? [notice(["warn", `${many(older, "question")} changed or approved here after this file was exported. The import puts the words of the file in their place.`])] : []),
      ...(ignored.length ? [notice(["warn", `Not used, because the heading is not known: ${ignored.join(", ")}.`])] : []),
      ...(listed.length ? [table("Questions of the file", [["Row"], ["Question", "strong"], ["Import"], ["Details"]], listed.map((one) => [
        String(one.number), one.question ? said(one.question.text) : one.before ? said(one.before.text) : "–", chip(...KINDS[one.kind]), one.kind === "problem" ? one.message : one.kind === "change" ? one.changes.join(", ") : chapterName(one.question.chapter),
      ]))] : []));
    go.hidden = !ready.length;
    go.textContent = `Import ${many(ready.length, "question")}`;
  };

  input.addEventListener("change", () => { if (input.files[0]) look(input.files[0]); });
  // The same file, corrected, can be chosen again.
  input.addEventListener("click", () => { input.value = ""; });
  dialog("Import questions from Excel", h("div", {},
    h("p", {}, "Use the file from “Export to Excel”, or an empty form. You see what will change before anything is imported. New questions need approval before a quiz can use them. No question is deleted."),
    field("Excel file (.xlsx)", input), problem, preview),
  (close) => {
    go.addEventListener("click", busy(async () => {
      const after = await call("POST", "questions/import", { questions: ready.map(asSent) });
      close();
      done(after.questions);
      toast(`${after.added} added, ${after.changed} changed.${after.added ? " New questions need approval." : ""}`);
    }, failed));
    return [h("button.btn.ghost", { type: "button", onclick: close }, "Close"), h("button.btn", { type: "button", onclick: busy(async () => save(await writeBank([]), "quiz-questions-empty.xlsx")) }, "Download an empty form"), go];
  }, { wide: true });
}

function edit(one, saved) {
  const question = one ?? { chapter: 1, lesson: null, text: {}, options: [{}, {}, {}, {}], correct: 0, state: "waiting" };
  let correct = question.correct, language = one ? readIn : "en";
  const lesson = h("select"), chapter = h("select", { onchange: () => lessons(null) }, CHAPTERS.map((_, index) => h("option", { value: String(index + 1), selected: question.chapter === index + 1 }, chapterName(index + 1))));
  const lessons = (chosen) => lesson.replaceChildren(h("option", { value: "" }, "No lesson"), ...CHAPTERS[Number(chapter.value) - 1].lessons.map(([id, name]) => h("option", { value: id, selected: id === chosen }, name)));
  lessons(question.lesson);

  const radios = [], inputs = {};
  const pick = (index) => { correct = index; for (const radio of radios) radio.checked = Number(radio.value) === correct; };
  const parts = LANGUAGES.map(([key, name]) => {
    const way = key === "ur" ? { dir: "rtl", lang: "ur" } : key === "roman" ? { lang: "ur-Latn" } : { lang: "en" };
    const text = h("textarea", { rows: "2", maxlength: "300", value: question.text[key] ?? "", ...way });
    const options = question.options.map((option, index) => {
      const radio = h("input", { type: "radio", name: `correct-${key}`, value: String(index), checked: index === correct, "aria-label": `Answer ${"ABCD"[index]} is right`, onchange: () => pick(index) });
      radios.push(radio);
      return [radio, h("input", { type: "text", maxlength: "160", value: option[key] ?? "", "aria-label": `Answer ${"ABCD"[index]}`, ...way })];
    });
    inputs[key] = { text, options: options.map(([, input]) => input) };
    return h("fieldset", { "data-language": key, hidden: key !== language }, h("div.fields", {}, field(`Question in ${name}`, text, null, ".wide")), h("h3.spaced", {}, "Answers: mark the right one"), options.map((pair) => h("div.answer", {}, pair)));
  });
  const tabs = h("div");
  const state = h("p.muted", { role: "status" });
  const drawState = () => {
    const missing = LANGUAGES.filter(([key]) => !inputs[key].text.value.trim() || inputs[key].options.some((input) => !input.value.trim())).map(([key]) => key);
    state.textContent = !missing.length ? "Complete in all three languages." : `Missing or not complete: ${languageNames(missing)}. ${missing.length === 3 ? "It can be approved when one language is complete." : "It is not used when a round allows one of these."}`;
  };
  const drawTabs = () => tabs.replaceChildren(segments("Language", LANGUAGES, language, (key) => {
    language = key;
    for (const part of parts) part.hidden = part.dataset.language !== key;
    drawTabs();
  }));
  drawTabs();
  drawState();
  for (const part of parts) part.addEventListener("input", drawState);
  const problem = h("p.error", { role: "alert", hidden: true }), failed = (error) => { problem.textContent = error.message; problem.hidden = false; problem.scrollIntoView({ block: "nearest" }); };

  const save = (close, approve) => busy(async () => {
    const read = (get) => Object.fromEntries(LANGUAGES.map(([key]) => [key, get(inputs[key]).value]));
    const after = await call(one ? "PUT" : "POST", one ? `questions/${one.id}` : "questions", {
      chapter: Number(chapter.value), lesson: lesson.value || null, correct, approve, text: read((part) => part.text), options: [0, 1, 2, 3].map((index) => read((part) => part.options[index])),
    });
    close();
    saved(after);
    toast(after.state === "approved" ? "Saved and approved." : after.state === "waiting" ? "Saved. It needs approval before it is used." : "Saved.");
  }, failed);
  const turn = (close, state) => busy(async () => { const after = await call("POST", `questions/${one.id}/state`, { state }); close(); saved(after); }, failed);

  dialog(one ? "Edit question" : "Add a question", h("div", {},
    h("div.fields", {}, field("Chapter", chapter), field("Lesson", lesson, "Linked from the review after the quiz")), h("p.spaced", {}, tabs), parts, state,
    one?.state === "approved" && h("p.muted.spaced", {}, "If you change or add any words, the question needs approval again."), problem),
  (close) => [
    h("button.btn.ghost", { type: "button", onclick: close }, "Close"),
    one && (one.state === "off" ? h("button.btn", { type: "button", onclick: turn(close, "waiting") }, "Turn on") : h("button.btn", { type: "button", onclick: turn(close, "off") }, "Turn off")),
    one?.state === "approved" && h("button.btn.danger", { type: "button", onclick: turn(close, "waiting") }, "Disapprove"),
    h("button.btn", { type: "button", onclick: save(close, false) }, "Save"),
    h("button.btn.primary", { type: "button", onclick: save(close, true) }, "Save and approve"),
  ].filter(Boolean), { wide: true });
}

// MARK: Results

const seconds = (ms) => `${(ms / 1000).toFixed(1)} s`;

async function resultList(box, argument, current, inside) {
  const [data, { zone }] = await Promise.all([get(`results${argument ? `?round=${encodeURIComponent(argument)}` : ""}`), get("quizzes")]);
  if (!current()) return;
  const { round: here, rounds, results: all } = data;
  if (!here) return void box.replaceChildren(under("Results", null), empty("No round has been played yet."));
  if (argument && here.id !== argument) return void box.replaceChildren(empty("Nobody played this quiz."));
  const winners = all.filter((one) => one.place === 1 && one.points > 0), average = Math.round(all.reduce((sum, one) => sum + one.right, 0) / Math.max(1, all.length));
  const list = browser({
    of: "Results", label: "Find a player", placeholder: "Email or name", filters: [["all", "Everyone"], ["yes", "Approved only"]],
    draw: (words, filter) => {
      const found = all.filter((one) => (filter === "all" || one.enrolled) && (!words || `${one.email ?? ""} ${one.name}`.toLowerCase().includes(words)));
      if (!found.length) return empty("No player matches.");
      return table("Results", [["Place", "strong"], ["Name"], ["Email"], ["Prize round"], ["Points", "num"], ["Right", "num"], ["Wrong", "num"], ["Missed", "num"], ["Average", "num"], ["Action", "actions"]], found.map((one) => [
        one.place ? ordinal(one.place) : "No place", one.name, one.email ?? h("span.faint", {}, one.registered ? "Deleted" : "None given"), one.enrolled ? chip("Approved", "good") : one.registered ? chip("Not approved", "warn") : chip("Just playing", ""),
        String(one.points), String(one.right), String(one.wrong), String(one.missed), one.right ? seconds(one.ms / one.right) : "–", one.kept ? h("button.btn", { type: "button", "aria-label": `Answers of ${one.name}`, onclick: busy(() => answers(here.id, one)) }, "Answers") : h("span.faint", {}, "Deleted"),
      ]));
    },
  });
  const csv = h("a.btn", { href: `/admin/api/results/${here.id}/csv`, download: "" }, "Download the list");
  const pick = h("select", { "aria-label": "Round", onchange: () => { location.hash = `results/${pick.value}`; } }, rounds.map((one) => h("option", { value: one.id, selected: one.id === here.id }, roundTime(one.startsAt, zone))));
  box.replaceChildren(
    inside ? h("div.bar", {}, h("p"), csv) : under(`Results of ${roundDate(here.startsAt, zone)}`, null, rounds.length > 1 ? pick : [], csv),
    h("div.grid.tiles.four", {}, tile(all.length.toLocaleString("en"), all.length === 1 ? "player" : "players"), tile(String(all.filter((one) => one.enrolled).length), "approved for the prize round"), tile(`${average} of ${here.questions}`, "right on average"),
      winners.length ? tile(winners.map((one) => one.name).join(", "), `${winners.length > 1 ? "share 1st place" : "winner"}, ${winners[0].points} points`) : tile("No winner", "nobody approved had points")),
    list.element,
    help("How places are decided", "Only players approved for the prize round with at least one point take a place, whatever points the others have. With equal points, the lower total time on right answers is placed higher.", "A missed question had no answer in time. Whoever joined late got only the questions that were left; the ones before are not counted as missed. Answers are deleted after 30 days."));
}

async function answers(roundId, one) {
  const { answers: list } = await call("GET", `results/${roundId}/${one.id}`);
  firstPage("Answers");
  dialog(`${one.name}’s answers`, list ? table("Answers", [["Question", "strong"], ["Answered"], ["Right answer"], ["Time", "num"]], list.map((row, index) => [
    h("span", { dir: "auto" }, `${index + 1}. ${row.question}`), row.before ? chip("Not asked", "") : row.choice === null ? chip("Missed", "") : h("span", { class: row.right ? "good" : "bad" }, `${row.right ? "✓" : "✗"} ${row.choice}`), row.correct, row.ms === null ? "–" : seconds(row.ms),
  ])) : h("p", {}, "The answers were deleted after 30 days."), (close) => h("button.btn", { type: "button", onclick: close }, "Close"), { wide: true });
}

// MARK: Users

const ROLES = { system_admin: "System admin", admin: "Admin", editor: "Editor" };
const roleSelect = (roles, chosen, props) => h("select", props, roles.map((role) => h("option", { value: role, selected: role === chosen }, ROLES[role])));

export async function users(box, _argument, current) {
  const draw = (data) => {
    if (!current()) return;
    keep("users", data);
    const name = h("input", { type: "text", name: "name", autocomplete: "off", maxlength: "80", required: true }), email = h("input", { type: "email", name: "email", autocomplete: "off", required: true }), role = roleSelect(data.roles, "editor", { name: "role" });
    const change = (one) => {
      const select = roleSelect(data.roles, one.role, { "aria-label": `Role of ${one.name}`, onchange: busy(async () => {
        draw(await call("POST", `users/${one.id}/role`, { role: select.value }));
        toast(`${one.name} is now ${ROLES[select.value].toLowerCase()}.`);
      }, (error) => { select.value = one.role; toast(error.message, "bad"); }) });
      return select;
    };
    box.replaceChildren(...[
      head("Users", "People here can open this admin page. They sign in with a code sent to their email, with no password."),
      !data.email && h("div.notice.bad", {}, "Sending emails is not set up, so nobody can be invited yet."),
      h("form.card", { onsubmit: busy(async () => { draw(await call("POST", "users", { name: name.value, email: email.value, role: role.value })); toast("The invite is sent."); }) },
        h("h2", {}, "Invite a user"), h("div.tools", {}, field("Full name", name), field("Email", email), field("Role", role, null, ".narrow"), h("button.btn.primary", {}, "Send invite")), h("p.muted", {}, "Editors manage everything except users. Admins also manage users. Only a system admin can add, change or remove a system admin.")),
      table("Admin users", [["Full name", "strong"], ["Email"], ["Role"], ["State"], ["Last signed in"], ["Action", "actions"]], data.users.map((one) => [
        one.name, one.email, one.mayChange ? change(one) : ROLES[one.role], one.state === "active" ? chip("Active", "good") : one.expired ? chip("Invite ran out", "bad") : chip("Invited", "warn"), one.signedInAt ? when(one.signedInAt) : "Not yet",
        one.me ? h("span.faint", {}, "This is you") : !one.mayChange ? "" : [
          one.state === "invited" && h("button.btn", { type: "button", onclick: busy(async () => { draw(await call("POST", `users/${one.id}/resend`)); toast("The invite is sent again."); }) }, "Send again"),
          h("button.btn.danger", { type: "button", onclick: () => confirm(`Remove ${one.name}?`, `${one.email} can no longer open this page.`, "Remove", async () => { draw(await call("DELETE", `users/${one.id}`)); }) }, "Remove")],
      ])),
      h("p.after", {}, "Removing a user signs them out at once. History keeps what they changed. Users can see the right answers, so they should not play for the prize."),
    ].filter(Boolean));
  };
  draw(await get("users"));
}

// MARK: Quizzes

const QUIZ_STATES = { planned: ["Planned", "info"], starting: ["About to start", "warn"], running: ["Running", "good.live"], finished: ["Finished", "good"], cancelled: ["Cancelled", "bad"], skipped: ["Not held", ""] };

const isAhead = (one) => ["planned", "starting", "running"].includes(one.state);

export async function quizzes(box, _argument, current) {
  const draw = ({ on, rules, zone, locked, reports, quizzes: all }) => {
    if (!current()) return;
    const ahead = all.filter(isAhead).length;
    const share = async (changes, words) => {
      const after = await call("PUT", "settings", { on, rules, ...changes });
      keep("quizzes", after);
      draw(after);
      toast(words);
    };
    const power = h("input", { type: "checkbox", role: "switch", name: "on", checked: on, disabled: locked, onchange: async () => {
      const turn = (to) => share({ on: to }, to ? "Quizzes are on." : "Quizzes are off. The mobile apps show no quiz card.");
      if (power.checked) return turn(true).catch((error) => { power.checked = false; toast(error.message, "bad"); });
      if (!ahead) return turn(false).catch((error) => { power.checked = true; toast(error.message, "bad"); });
      power.checked = true;
      confirm("Turn quizzes off?", "The mobile apps then show no quiz card, and a quiz whose time comes while they are off is not held.", "Turn off", () => turn(false));
    } });
    const planned = all.filter(isAhead).sort((a, b) => a.startsAt - b.startsAt), [next, ...later] = planned, past = all.filter((one) => !isAhead(one));
    const button = (one, symbol, name, does) => iconButton(symbol, name, `${one.title ?? "the quiz"}, ${roundTime(one.startsAt, zone)}`, does);
    const named = (one, tab = "") => h("div", {}, h("a.name", { href: `#round/${one.id}${tab}` }, one.title ?? "No title"), h("small.when", {}, roundTime(one.startsAt, zone, true)));
    const how = (one) => { const words = enrolledHow(one.registered ?? 0, one.named); return words && h("small.when", {}, words); };
    const enrolled = (one) => (one.registered === null ? none() : h("div", {}, parted(enrolledIn(one), one.approved), how(one)));
    const legend = (these) => these.some((one) => enrolledIn(one) || one.players) && h("p.legend", {}, h("span.part.in", {}, "In the prize pool"), h("span.part.out", {}, "Out of it"));
    const section = (title, these, ...inside) => h("section.section", {}, h("div.section-head", {}, h("h2", {}, title), legend(these)), inside);
    box.replaceChildren(
      head("Quizzes", `Times are ${city(zone)} time.`, h("a.btn", { href: "#auto-approve" }, "Auto-approve list"), h("a.btn.primary", { href: "#round/new" }, icon("plus", 16), "New quiz")),
      ...all.filter((one) => one.state === "planned" && one.questions === 0).reverse().slice(0, 3).map((one) => notice(["bad", [`${roundTime(one.startsAt, zone)}, “${one.title}”, has no questions it can use yet: it will be cancelled about 5 minutes before the start. `, h("a", { href: "#questions" }, "Go to Questions")]])),
      ...(reports ? [notice(["warn", [`${many(reports, "name")} reported by players. `, h("a", { href: "#players" }, "Look at the reported names")]])] : []),
      h("section.card.power", {},
        h("label.switch", {}, power, on ? "Quizzes are on" : "Quizzes are off"),
        h("p", {}, locked ? "A quiz is about to start or is running. This can be changed when it has ended." : on ? "The mobile apps show the quiz card, and players can enroll." : ahead ? "The mobile apps show no quiz card, and a planned quiz whose time comes is not held." : "The mobile apps show no quiz card."),
        h("button.btn", { type: "button", disabled: locked, onclick: () => prizeRules(rules, (value) => share({ rules: value }, "The prize rules are saved.")) }, "Prize rules")),
      next ? h("section.card.next", {},
        h("div.next-main", {},
          h("div.next-top", {}, h("span.faint", {}, "Next quiz"), chip(...QUIZ_STATES[next.state])),
          h("h2", {}, h("a.name", { href: `#round/${next.id}` }, next.title ?? "No title")),
          h("p", {}, `${roundTime(next.startsAt, zone)}${next.state === "running" ? "" : `, in ${until(next.startsAt, Date.now())}`}`)),
        h("dl", {}, h("div", {}, h("dt", {}, "Questions"), h("dd", {}, questionCount(next) ?? "–")), h("div", {}, h("dt", {}, "Enrolled"), h("dd", {}, enrolledIn(next).toLocaleString("en"), how(next))), h("div", {}, h("dt", {}, "In the prize pool"), h("dd", {}, (next.approved ?? 0).toLocaleString("en")))),
        h("div.next-do", {}, h("a.btn", { href: `#round/${next.id}/players` }, icon("players", 16), "Players"),
          next.live ? h("a.btn.primary", { href: `#round/${next.id}/live` }, icon("live", 16), "Watch live") : h("a.btn", { href: `#round/${next.id}/details` }, icon("edit", 16), "Open")))
        : empty(all.length ? "No quiz is planned." : "No quiz has been created yet.", "calendar", h("a.btn.primary", { href: "#round/new" }, all.length ? "Plan the next quiz" : "Create the first quiz")),
      ...(later.length ? [section("After that", later, table("Planned quizzes", [["Quiz", "strong"], ["State"], ["Questions", "num"], ["Enrolled", "num"], ["Action", "actions"]], later.map((one) => [
        named(one), chip(...QUIZ_STATES[one.state]), questionCount(one) ?? none(), enrolled(one),
        h("div.wrap", {}, [one.live && button(one, "live", "Live", { href: `#round/${one.id}/live` }), button(one, "edit", "Open", { href: `#round/${one.id}/details` }), button(one, "players", "Players", { href: `#round/${one.id}/players` })]),
      ])))] : []),
      ...(past.length ? [section("Past and cancelled", past, table("Past quizzes", [["Quiz", "strong"], ["State"], ["Questions", "num"], ["Enrolled", "num"], ["Played", "num"], ["Winners"], ["Action", "actions"]], past.map((one) => [
        named(one, one.state === "finished" && one.players > 0 ? "/results" : ""), chip(...QUIZ_STATES[one.state]), questionCount(one) ?? none(), enrolled(one), one.state === "finished" ? parted(one.players, one.prizePlayers) : none(),
        one.winners.length ? h("ol.winners", {}, one.winners.map((winner) => h("li", {}, h("b", {}, ordinal(winner.place)), ` ${winner.name} `, h("span.faint", {}, `(${winner.points})`)))) : none(),
        h("div.wrap", {}, [
          enrolledIn(one) > 0 && button(one, "players", "Players", { href: `#round/${one.id}/players` }),
          one.state === "finished" && one.players > 0 && button(one, "bars", "Results", { href: `#round/${one.id}/results` }),
          one.drawn && button(one, "question", "Questions", { href: `#round/${one.id}/questions` }),
          button(one, "again", "Run again", { href: `#round/new?from=${one.id}` }),
        ]),
      ])))] : []),
      help("What these numbers and states mean",
        ahead > 1 && "The app shows one quiz at a time: players see and enroll for the next one, and the one after it follows when that has ended.",
        all.some((one) => one.state === "planned") && "Questions are drawn about 5 minutes before a quiz starts, from the approved ones or from those chosen for it; until then, the number is how many it would get now.",
        "Not held means that quizzes were off when it should have started.",
        "Enrolled counts everyone: those who confirmed an email, and those who enrolled with a name only, who just play and cannot win a place. From older versions of the app, the latter count only once they play. Enrollments are deleted after 30 days."));
  };
  draw(await get("quizzes"));
}

/** The questions that were drawn for a quiz that has ended, with all their answers. */
async function drawnFor(id) {
  const { languages, questions: drawn } = await call("GET", `quizzes/${encodeURIComponent(id)}/questions`);
  const choices = LANGUAGES.filter(([key]) => languages.includes(key)), body = h("div");
  const draw = (key) => body.replaceChildren(
    ...(choices.length > 1 ? [segments("Read the questions in", choices, key, (other) => { read(other); draw(other); })] : []),
    table("Questions of the quiz", [["Question", "strong"], ["Answers"], ["Chapter"]], drawn.map((one, index) => [
      h("div.numbered", { dir: key === "ur" && "rtl" }, h("span", {}, `${index + 1}.`), inLanguage(one.text, key)),
      h("ul.asked", { dir: key === "ur" && "rtl" }, one.options.map((option, place) => h(`li${place === one.correct ? ".good" : ""}`, {}, h("span", place === one.correct ? { role: "img", "aria-label": "Right answer" } : { "aria-hidden": "true" }, place === one.correct ? "✓" : ""), inLanguage(option, key)))),
      chapterName(one.chapter),
    ])));
  firstPage("Questions of the quiz");
  draw((choices.find(([key]) => key === readIn) ?? choices[0])[0]);
  return [body, h("p.after", {}, `${many(drawn.length, "question")}, as they were drawn for this quiz. The numbers are those in Answers and in the downloaded list; players may get the questions in another order.`)];
}

/** Those drawn for a quiz; while it is planned, how many it would get now. None is a problem: such a quiz is cancelled. */
const questionCount = ({ questions, state }) => (questions === null ? null : state === "planned" && !questions ? chip("0", "warn") : questions.toLocaleString("en"));

function prizeRules(rules, save) {
  const boxes = Object.fromEntries(LANGUAGES.map(([key]) => [key, h("textarea", { rows: "5", dir: key === "ur" ? "rtl" : null, lang: key === "ur" ? "ur" : null, maxlength: "4000", value: rules?.[key] ?? "" })]));
  dialog("Prize rules", h("div", {},
    h("p.muted", {}, "Shown in the app for every quiz: who can be approved for the prize round, how winners are chosen, what the prize is and how it is sent. Say that you run the contest, and that Apple and Google do not. Until this is written, the app shows no prize rules."),
    h("div.fields", {}, LANGUAGES.map(([key, name]) => field(name, boxes[key], null, ".wide")))),
  (close) => [
    h("button.btn", { type: "button", onclick: close }, "Go back"),
    h("button.btn.primary", { type: "button", onclick: busy(async () => { await save(Object.fromEntries(LANGUAGES.map(([key]) => [key, boxes[key].value]))); close(); }) }, "Save the rules"),
  ], { wide: true });
}

// MARK: History

export async function history(box, _argument, current) {
  const data = await get("history");
  if (!current()) return;
  const row = (one) => [one.text, one.player ?? none(), one.admin ?? "–", when(one.at)], rows = data.changes.map(row);
  let oldest = data.changes.at(-1)?.id;
  const older = async () => {
    const { changes, more } = await call("GET", `history?before=${oldest}`);
    rows.push(...changes.map(row));
    oldest = changes.at(-1)?.id ?? oldest;
    return more;
  };
  const list = rows.length ? table("Changes", [["What", "strong light"], ["Player"], ["Who"], ["When"]], rows, { older: data.more && older }) : empty("Nothing was changed yet.");
  box.replaceChildren(head("History", "Who changed what on this page. Past quizzes are under Quizzes."), list);
}
