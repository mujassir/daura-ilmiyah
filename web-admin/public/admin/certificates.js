// The Certificates tab of a quiz: who completed the course, whose place is approved, and what each person gets.

import { busy, call, chip, confirm, dialog, empty, field, h, help, icon, iconButton, ordinal, table, toast } from "./ui.js";

const KINDS = { course: "Course completion", both: "Course and quiz", quiz: "Quiz" };
const RESULTS = { 1: "1st place", 2: "2nd place", 3: "3rd place", top5: "top 5", top10: "top 10" };
const nameOf = ({ kind, result }) => (result ? `${KINDS[kind]}, ${RESULTS[result]}` : KINDS[kind]);
const quizResult = (one) => one.percent === null ? h("span.faint", {}, "Did not play") : !one.passed ? `Below the pass mark, ${one.percent}%` : one.place ? `${ordinal(one.place)} place, ${one.percent}%` : `Passed, ${one.percent}%`;

/** `browser` is the search box over a table, from pages.js. */
export async function certificateList(box, id, current, browser) {
  const path = `certificates/${encodeURIComponent(id)}`;
  let data = await call("GET", path);
  if (!current()) return;
  const change = async (what, body, words) => {
    data = await call("POST", `${path}/${what}`, body);
    if (words) toast(words);
    draw();
  };

  const rename = (one) => {
    const name = h("input", { value: one.name, maxlength: 40, required: true });
    dialog("Name on the certificate", field("Full name", name, "Up to 40 characters. The person can then no longer change it."), (close) => [
      h("button.btn", { type: "button", onclick: close }, "Go back"),
      h("button.btn.primary", { type: "button", onclick: busy(async () => { await change("name", { keys: [one.key], name: name.value }, "The name is changed."); close(); }) }, "Save the name"),
    ]);
  };
  const add = () => {
    const name = h("input", { maxlength: 40 }), email = h("input", { type: "email", autocomplete: "off" });
    dialog("Add a person", [h("p", {}, "For someone who completed the course and is not in the list."), field("Full name", name, "As it is written on the certificate"), field("Email", email, "Leave it empty if they have none. You can then open the certificate and print it.")], (close) => [
      h("button.btn", { type: "button", onclick: close }, "Go back"),
      h("button.btn.primary", { type: "button", onclick: busy(async () => { await change("add", { name: name.value, email: email.value }, "Added, with the course completed."); close(); }) }, "Add"),
    ]);
  };
  const more = (one) => {
    const act = (label, work, kind = "") => (close) => h(`button.btn${kind}`, { type: "button", onclick: busy(async () => { await work(); close(); }) }, label);
    const mine = one.certificate, back = mine?.state === "withdrawn";
    dialog(one.name, [h("p", {}, one.email ?? "No email"), h("p", {}, mine ? nameOf(mine) : "No certificate")], (close) => [
      h("button.btn", { type: "button", onclick: () => { close(); rename(one); } }, "Change the name"),
      mine && act(back ? "Give it back" : "Take it back", () => change("withdraw", { keys: [one.key], withdrawn: !back }, back ? "The certificate is given back." : "The certificate is taken back."), back ? ".primary" : ".danger")(close),
      one.added && act("Remove from the list", () => change("remove", { keys: [one.key] }, "Removed."), ".danger")(close),
    ]);
  };

  const status = (one) => {
    const mine = one.certificate;
    if (!mine) return null;
    if (mine.state === "waiting") return h("button.btn.primary", { type: "button", "aria-label": `Approve ${one.name}`, onclick: busy(() => change("approve", { keys: [one.key] }, "Approved.")) }, "Approve");
    return mine.state === "withdrawn" ? chip("Taken back", "bad") : chip(one.mailed ? "Available, emailed" : "Available", "good");
  };
  const completed = (one) => one.completed ? h("span.ticked", { role: "img", "aria-label": "Completed", title: "Completed" }, icon("done", 22)) : null;
  const actions = (one) => h("div.wrap", {},
    iconButton(one.completed ? "undo" : "check", one.completed ? "Unmark" : "Mark", `${one.name} as having completed the course`, { onclick: busy(() => change("complete", { keys: [one.key], completed: !one.completed })) }),
    // Its place is kept, so that the icons stand in columns.
    one.certificate ? iconButton("eye", "Open", `certificate of ${one.name}`, { href: `/admin/api/${path}/page/${encodeURIComponent(one.key)}`, target: "_blank" }) : h("span.gap"),
    iconButton("dots", "More", one.name, { onclick: () => more(one) }));

  const around = h("div"), bar = h("div"), rest = h("div");
  // Made once, so that what is searched for stays while people are marked one after the other.
  const list = browser({
    of: "Certificates", label: "Find a person", placeholder: "Email or name", filters: [["all", "Everyone"], ["approve", "To approve"], ["open", "Course not marked"]],
    draw: (words, filter) => {
      const { people } = data;
      const found = people.filter((one) => (filter === "all" || (filter === "approve" ? one.certificate?.state === "waiting" : !one.completed)) && (!words || `${one.email ?? ""} ${one.name}`.toLowerCase().includes(words)));
      if (!found.length) return empty(people.length ? "Nobody matches." : "Nobody yet.");
      return table("Certificates", [["Name", "strong"], ["Course"], ["Quiz result"], ["Certificate"], ["Status"], ["Action", "actions"]], found.map((one) => [
        h("div", {}, one.name, h("span.mail", { title: one.email }, one.email ?? "No email, name only")), completed(one), quizResult(one), one.certificate ? chip(nameOf(one.certificate), "good") : chip("None", ""), status(one),
        actions(one),
      ]));
    },
  });

  /** Only at first and after saving, so that marking someone does not undo what is typed here. */
  const drawRules = () => {
    const { rules } = data;
    const given = h("input", { type: "checkbox", checked: rules.given }), course = h("input", { value: rules.course, maxlength: 40 }), instructor = h("input", { value: rules.instructor, maxlength: 40 }),
      mark = h("input", { type: "number", min: 1, max: 100, value: String(rules.passMark) });
    const form = h("form.card", { onsubmit: busy(async () => {
      data = await call("PUT", path, { given: given.checked, course: course.value, instructor: instructor.value, passMark: Number(mark.value) });
      toast("Saved.");
      drawRules();
      draw();
    }) }, h("label.check", {}, given, "This quiz gives certificates"),
    h("div.fields.spaced", {}, field("Course", course, "The title on every certificate"), field("Instructor", instructor, "Not on a certificate for the quiz alone"), field("Pass mark, in percent", mark, "Right answers out of the questions a player got")),
    h("p.spaced", {}, h("button.btn.primary", { type: "submit" }, "Save")));
    around.replaceChildren(form);
  };

  const draw = () => {
    if (!current()) return;
    const { rules, people } = data, waiting = people.filter((one) => one.certificate?.state === "waiting"), open = people.filter((one) => !one.completed);
    const mail = async () => {
      let sent = 0, failed = 0;
      for (;;) {
        const done = await call("POST", `${path}/mail`);
        sent += done.sent;
        failed += done.failed;
        // Those that failed would come first again.
        if (!done.left || !done.sent) break;
      }
      data = await call("GET", path);
      toast(failed ? `${sent} sent. ${failed} could not be sent: check their addresses, then try again.` : `${sent} sent.`, failed ? "bad" : "good");
      draw();
    };
    rest.hidden = bar.hidden = !rules.given;
    bar.replaceChildren(h("div.bar.spaced", {}, h("p", {}, h("strong", {}, `${people.length - open.length} of ${people.length} marked as completed`)),
        h("button.btn", { type: "button", onclick: add }, icon("plus", 16), "Add a person"),
        open.length > 0 && h("button.btn", { type: "button", onclick: () => confirm("Mark everyone?", `${open.length} more people will be marked as having completed the course. Those who had no certificate get one at once.`, "Mark all", () => change("complete", { keys: open.map((one) => one.key), completed: true }, "Everyone is marked."), { danger: false }) }, "Mark all"),
        waiting.length > 0 && h("button.btn.primary", { type: "button", onclick: () => confirm("Approve all?", `Check the names first: ${waiting.map((one) => one.name).join(", ")}. After this the names can no longer be changed by the winners.`, `Approve ${waiting.length}`, () => change("approve", { keys: waiting.map((one) => one.key) }, "Approved."), { danger: false }) }, `Approve all ${waiting.length}`),
        data.toMail > 0 && h("button.btn", { type: "button", onclick: () => confirm("Email the certificates?", `${data.toMail} ${data.toMail === 1 ? "person gets" : "people get"} an email with a link to their certificate. Nobody gets the same one twice.`, `Email ${data.toMail}`, mail, { danger: false }) }, `Email ${data.toMail}`)));
    // The keyboard stays where it was, though the table is drawn again.
    const at = rest.contains(document.activeElement) ? document.activeElement.getAttribute("aria-label") : null;
    list.refresh();
    if (at) [...rest.querySelectorAll("[aria-label]")].find((one) => one.getAttribute("aria-label") === at)?.focus();
  };
  rest.replaceChildren(list.element, help("Who gets which certificate",
    "1st, 2nd and 3rd place are only for players approved for the prize round, and wait for your approval. Everyone else who passed can download at once: Top 5 for the best five of all players together, Top 10 for the others.",
    "Marking the course gives a course certificate, or one for course and quiz to those who passed.",
    "Before the first download a person can correct their name once. Taking a certificate back hides it, but a PDF that was saved stays with the person. Those who played with a name only find theirs on the phone they played on, for 30 days."));
  box.replaceChildren(around, bar, rest);
  drawRules();
  draw();
}
