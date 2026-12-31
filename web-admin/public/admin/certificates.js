// The Certificates tab of a quiz: who completed the course, whose place is approved, and what each person gets.

import { certificatesOf } from "./attendance.js";
import { busy, call, chip, confirm, dialog, empty, field, h, help, icon, iconButton, ordinal, save, table, toast } from "./ui.js";

const KINDS = { course: "Course completion", both: "Course and quiz", quiz: "Quiz" };
const RESULTS = { 1: "1st place", 2: "2nd place", 3: "3rd place", top5: "top 5", top10: "top 10" };
const nameOf = ({ kind, result }) => (result ? `${KINDS[kind]}, ${RESULTS[result]}` : KINDS[kind]);
const quizResult = (one) => one.percent === null ? h("span.faint", {}, "Did not play") : !one.passed ? `Below the pass mark, ${one.percent}%` : one.place ? `${ordinal(one.place)} place, ${one.percent}%` : `Passed, ${one.percent}%`;

/** Everything about one person, in one window. `save` gets the names that were changed; `more` may add buttons. Also for the list of players. */
export function editPerson(one, save, more) {
  const name = h("input", { value: one.name, maxlength: 40, required: true }), arabic = h("input", { value: one.arabicName ?? "", maxlength: 40, dir: "rtl", lang: "ar" }), problem = h("p.error", { role: "alert", hidden: true });
  let box;
  const run = (work) => busy(async () => { problem.hidden = true; await work(); box.close(); }, (error) => { problem.textContent = error.message; problem.hidden = false; });
  const act = (label, work, kind = "") => h(`button.btn${kind}`, { type: "button", onclick: run(work) }, label);
  const submit = run(async () => {
    const names = { ...(name.value.trim() !== one.name && { name: name.value }), ...(arabic.value.trim() !== (one.arabicName ?? "") && { arabicName: arabic.value }) };
    if (Object.keys(names).length) await save(names);
  });
  box = dialog("Edit details", h("form", { id: "person", novalidate: true, onsubmit: submit },
    field("Email", h("input", { value: one.email ?? "No email", readonly: true })),
    field("English name", name, "For the certificates. If you change it, the person can no longer do so."),
    field("Arabic name", arabic, "For the certificate of attendance. If empty, it shows the English name."), problem), (close) => [
    more?.(act),
    h("button.btn", { type: "button", onclick: close }, "Close"),
    h("button.btn.primary", { type: "submit", form: "person" }, "Save"),
  ]);
}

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

  const edit = (one) => editPerson(one, async (names) => { await change("name", { keys: [one.key], ...names }, "Saved."); }, (act) => [
    // Only where there is something to undo.
    one.certificate?.state === "withdrawn" && act("Give the certificate back", () => change("withdraw", { keys: [one.key], withdrawn: false }, "The certificate is given back.")),
    one.added && act("Remove from the list", () => change("remove", { keys: [one.key] }, "Removed."), ".danger"),
  ]);

  /** The certificate of attendance: one PDF, with a page for each of these people. */
  const attend = async (people) => {
    const file = await certificatesOf(await call("POST", `${path}/attendance`, { keys: people.map((one) => one.key) }));
    save(new Blob([file], { type: "application/pdf" }), people.length === 1 ? `Attendance - ${people[0].name}.pdf` : `Attendance - ${people.length} people.pdf`);
    toast(people.length === 1 ? "The certificate is downloaded." : `${people.length} certificates are downloaded, in one PDF.`);
  };
  const drawAttendance = () => {
    const done = data.people.filter((one) => one.completed), input = h("input", { type: "file", accept: "application/pdf,.pdf", hidden: true });
    input.addEventListener("change", busy(async () => {
      const [file] = input.files;
      input.value = "";
      if (!file) return;
      if (file.size > 1024 * 1024) return toast("The PDF can be up to 1 MB.", "bad");
      const bytes = new Uint8Array(await file.arrayBuffer());
      let text = "";
      for (let from = 0; from < bytes.length; from += 8192) text += String.fromCharCode(...bytes.subarray(from, from + 8192));
      await change("design", { pdf: btoa(text) }, "The certificate of attendance is added.");
    }));
    attendance.replaceChildren(h("div.bar.spaced", {}, h("p", {}, h("strong", {}, "Certificate of attendance"), h("br"),
      h("small", {}, data.design ? "For people marked as completed. Only the name is put in; everything else, also the marks, is as printed in the PDF." : "Add its PDF to download it with the names of people marked as completed.")), input,
    h("button.btn", { type: "button", onclick: () => input.click() }, data.design ? "Change the PDF" : "Add the PDF"),
    data.design && h("button.btn", { type: "button", onclick: () => confirm("Remove the PDF?", "The certificate of attendance can then no longer be downloaded for this quiz. You can add it again.", "Remove", () => change("design", { pdf: null }, "Removed.")) }, "Remove"),
    data.design && done.length > 0 && h("button.btn.primary", { type: "button", onclick: busy(() => attend(done)) }, `Download all ${done.length}`)));
  };

  const add = () => {
    const name = h("input", { maxlength: 40 }), email = h("input", { type: "email", autocomplete: "off" });
    dialog("Add a person", [h("p", {}, "For someone who completed the course and is not in the list."), field("Full name", name, "As it is written on the certificate"), field("Email", email, "Leave it empty if they have none. You can then open the certificate and print it.")], (close) => [
      h("button.btn", { type: "button", onclick: close }, "Go back"),
      h("button.btn.primary", { type: "button", onclick: busy(async () => { await change("add", { name: name.value, email: email.value }, "Added, with the course completed."); close(); }) }, "Add"),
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
    // First, as the icons stand at the right: who has none leaves no hole between the others.
    data.design && one.completed && iconButton("paper", "Attendance", `certificate of ${one.name}, download`, { onclick: busy(() => attend([one])) }),
    iconButton(one.completed ? "undo" : "check", one.completed ? "Unmark" : "Mark", `${one.name} as having completed the course`, { onclick: busy(() => change("complete", { keys: [one.key], completed: !one.completed })) }),
    // Its place is kept, so that the icons stand in columns.
    one.certificate ? iconButton("eye", "Open", `certificate of ${one.name}`, { href: `/admin/api/${path}/page/${encodeURIComponent(one.key)}`, target: "_blank" }) : h("span.gap"),
    iconButton("dots", "Edit", `details of ${one.name}`, { onclick: () => edit(one) }));

  const around = h("div"), bar = h("div"), attendance = h("div"), rest = h("div");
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
    rest.hidden = bar.hidden = attendance.hidden = !rules.given;
    drawAttendance();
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
    "Before the first download a person can correct their name once. Those who played with a name only find theirs on the phone they played on, for 30 days.",
    "The certificate of attendance is a separate PDF from the association. It is only for people marked as having completed the course, and only an admin can download it."));
  box.replaceChildren(around, attendance, bar, rest);
  drawRules();
  draw();
}
