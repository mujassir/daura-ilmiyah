// The live screen of a quiz: joining, a question that is open, the pause after it, and the end. It asks the service about once a
// second, and at once when a question opens or closes.

import { call, chip, h, icon, parted } from "./ui.js";

const RING = 2 * Math.PI * 32;
const n = (value) => value.toLocaleString("en"), many = (value, one, more = `${one}s`) => `${n(value)} ${value === 1 ? one : more}`;
const percent = (part, all) => Math.round((part / Math.max(1, all)) * 100);
const seconds = (ms) => `${(ms / 1000).toFixed(1)} s`;
const minutes = (ms) => { const left = Math.max(0, Math.ceil(ms / 1000)); return `${Math.floor(left / 60)}:${String(left % 60).padStart(2, "0")}`; };
const sized = (element, key, value) => { element.style[key] = value; return element; };
const stat = (label, value, ...more) => h("div.live-stat", {}, h("span", {}, label), h("strong", {}, value), more);
const card = (title, ...inside) => h("section.card", {}, h("h2", {}, title), inside);
const row = (...inside) => h("li", {}, inside);
/** One line, green for `value` percent. */
const line = (...parts) => h("div.live-line", {}, parts.map(([kind, value]) => sized(h(`i.${kind}`), "width", `${value}%`)));

/**
 * Draws into `box` for as long as `watching()` says so. `when` is the time of the quiz in words, `cancel` makes its button, `results`
 * opens them, `inLanguage` shows a text in the language `read()` gives, and `moved` is told when the quiz goes to another phase.
 */
export async function watch(box, id, { watching, when, cancel, results, moved, languages, inLanguage, read }) {
  const hero = h("div"), problem = h("p.notice.warn", { role: "status", hidden: true }), parts = h("div"), drawn = new Map();
  let ahead = -Infinity, data = null, phase = null, tick = () => {};
  const now = () => Date.now() + ahead;
  box.replaceChildren(problem, hero, parts);

  /** Makes a part again only when its numbers changed, so that nothing moves away under the mouse. */
  const part = (name, about, make) => {
    const key = JSON.stringify(about), had = drawn.get(name);
    if (had?.key === key) return had.element;
    const element = make();
    drawn.set(name, { key, element });
    return element;
  };
  const place = (into, elements) => {
    const same = into.children.length === elements.length && elements.every((one, index) => into.children[index] === one);
    if (!same) into.replaceChildren(...elements);
  };
  const two = (name, ...cards) => { const grid = part(`grid ${name}`, 0, () => h("div.live-two")); place(grid, cards); return grid; };

  const steps = () => sized(h("div.live-steps", { "aria-hidden": "true" }, Array.from({ length: data.total }, (_, at) => h(`i${at < data.index ? ".done" : at === data.index ? ".open" : ""}`))), "gap", data.total > 20 ? "2px" : "4px");
  const answers = (at, title) => {
    const { right, wrong, asked: all } = data.closed[at], none = Math.max(0, all - right - wrong);
    return [h(title, {}, `Question ${at + 1}: ${percent(right, all)}% were right`), line(["right", percent(right, all)], ["wrong", percent(wrong, all)]),
      h("p.live-key", {}, h("span.right", {}, `${n(right)} right`), h("span.wrong", {}, `${n(wrong)} wrong`), h("span.none", {}, `${n(none)} no answer`))];
  };
  const top = (moves) => part("top", [moves, data.top], () => card("Top 3 in the prize pool", data.top.length ? h("ol.live-list", {}, data.top.map((one) => row(h("b", {}, String(one.place)), h("span.who", {}, one.name),
    moves && (one.was === null ? h("span.up", {}, "New") : one.was > one.place ? h("span.up", {}, `▲ ${one.was - one.place}`) : one.was < one.place ? h("span.down", {}, `▼ ${one.place - one.was}`) : null),
    h("span.end", {}, `${many(one.points, "point")} `, h("small", { title: "Average time of the right answers" }, seconds(one.average)))))) : h("p.muted", {}, data.closed.length ? "Nobody in the prize pool has a point yet." : "Shows after the first question.")));
  const news = () => part("news", [data.closed.length, data.news], () => {
    const { leader, fastest, allRight } = data.news, asked = data.closed.length;
    return card("What just happened", h("ul.live-list", {},
      leader && row(icon("trophy"), h("span.who", {}, asked === 1 ? `${leader} leads` : `${leader} takes the lead`)),
      fastest ? row(icon("bolt"), h("span.who", {}, `Fastest: ${fastest.name}, ${seconds(fastest.ms)}`)) : row(icon("bolt"), h("span.who", {}, "Nobody had this one right")),
      asked > 1 && allRight > 0 && row(icon("star"), h("span.who", {}, `${many(allRight, "player")} ${allRight === 1 ? "has" : "have"} all ${asked} right`))));
  });

  const screens = {
    waiting: () => {
      place(hero, [part("hero", phase, () => { const clock = h("strong.live-title", { role: "timer" }); tick = () => { clock.textContent = `Joining opens in ${minutes(data.joinsAt - now())}`; }; return h("div.card.live-hero", {}, h("div", {}, chip("About to start", "warn"), clock, h("p", {}, about())), cancel()); })]);
      place(parts, []);
    },
    joining: () => {
      place(hero, [part("hero", phase, () => {
        const clock = h("strong.live-title", { role: "timer" });
        tick = () => { clock.textContent = `Starts in ${minutes(data.startsAt - now())}`; };
        return h("div.card.live-hero", {}, h("div", {}, chip("Joining", "warn.live"), clock, h("p", {}, about())), cancel());
      })]);
      const most = Math.max(1, ...data.arrivals);
      place(parts, [
        part("joining", [data.joined, data.inPool, data.missing, data.registered, data.ios], () => h("div.live-stats", {},
          stat("Joined", n(data.joined), h("small", {}, parted(data.joined, data.inPool, true))),
          data.missing !== null && stat("Enrolled, not here yet", n(data.missing), h("small", {}, `of ${n(data.registered)} by email`)),
          stat("Phones", `${n(data.ios)} / ${n(data.joined - data.ios)}`, h("small", {}, "iPhone / Android")))),
        two("joining",
          part("arrivals", data.arrivals, () => card("Joined each 5 seconds", h("div.live-bars", { role: "img", "aria-label": `Joined in the last minute, each 5 seconds: ${data.arrivals.join(", ")}` }, data.arrivals.map((one) => h("span", {}, sized(h("i", { title: many(one, "player") }), "height", `${(one / most) * 100}%`)))))),
          part("latest", data.latest, () => card("Just joined", data.latest.length ? h("ul.live-list", {}, data.latest.map((one) => row(h("span.who", {}, one.name), h("span.end", {}, one.inPool ? h("span.part.in", {}, "Prize pool") : h("span.part.out", {}, "Just playing"))))) : h("p.muted", {}, "Nobody yet.")))),
      ]);
    },
    question: () => {
      place(hero, [part("hero", [phase, data.index], () => {
        const number = h("strong"), ring = document.createElementNS("http://www.w3.org/2000/svg", "svg");
        ring.setAttribute("viewBox", "0 0 76 76");
        ring.setAttribute("aria-hidden", "true");
        const [, left] = ["track", "left"].map((kind) => {
          const circle = document.createElementNS("http://www.w3.org/2000/svg", "circle");
          for (const [key, value] of Object.entries({ cx: 38, cy: 38, r: 32, class: kind })) circle.setAttribute(key, value);
          ring.append(circle);
          return circle;
        });
        left.style.strokeDasharray = String(RING);
        tick = () => {
          const rest = Math.max(0, data.closesAt - now());
          number.textContent = String(Math.ceil(rest / 1000));
          left.style.strokeDashoffset = String(RING * (1 - Math.min(1, rest / (data.answerSeconds * 1000))));
          ring.classList.toggle("last", rest <= 5000);
        };
        return h("div.card.live-hero", {}, h("div.live-ring", { role: "timer" }, ring, number, h("span.sr-only", {}, " seconds left")), h("div.grow", {}, chip("Live", "bad.live"), h("strong.live-title", {}, `Question ${data.index + 1} of ${data.total}`), steps()));
      })]);
      place(parts, [stats(), two("question", top(data.closed.length > 1), soFar()), ...(data.closed.length ? [two("last", part("last", [data.closed.length, data.joined], () => h("section.card", {}, answers(data.closed.length - 1, "h2"))), news())] : [])]);
    },
    pause: () => {
      place(hero, [part("hero", [phase, data.index, data.joined], () => {
        const next = h("span", { role: "timer" });
        tick = () => { next.textContent = phase === "saving" || data.index + 1 >= data.total ? "Working out the results" : `Question ${data.index + 2} opens in ${many(Math.max(0, Math.ceil((data.nextAt - now()) / 1000)), "second")}`; };
        const closed = data.closed.length ? answers(data.closed.length - 1, "strong.live-title") : [];
        return h("div.card", {}, h("p.live-next", {}, chip("Live", "bad.live"), next), closed);
      })]);
      place(parts, data.closed.length ? [two("pause", top(data.closed.length > 1), news())] : []);
    },
    saving: () => screens.pause(),
    done: () => {
      tick = () => {};
      const first = data.top.filter((one) => one.place === 1).map((one) => one.name);
      place(hero, [part("hero", [phase, data.top], () => h("div.card.live-hero", {}, h("div", {}, chip("Finished", "good"),
        h("strong.live-title", {}, !data.joined ? "Nobody played this quiz" : !first.length ? "Nobody won this time" : `${first.join(" and ")} ${first.length > 1 ? "share 1st place" : "wins"} with ${many(data.top[0].points, "point")}`),
        h("p", {}, `${n(data.joined)} played${data.stayed === null ? "" : `, ${n(data.stayed)} stayed to the end`}`)), data.joined > 0 && h("button.btn", { type: "button", onclick: results }, "Open the results")))]);
      place(parts, !data.joined ? [] : [two("done",
        part("winners", data.top, () => card("Winners", data.top.length ? h("ol.live-list", {}, data.top.map((one) => row(h("b", {}, String(one.place)), h("span.who", {}, one.name), h("span.end", {}, `${many(one.points, "point")} `, h("small", { title: "Average time of the right answers" }, seconds(one.average)))))) : h("p.muted", {}, "Nobody in the prize pool had a right answer."))),
        part("hardest", [data.hardest, read()], () => {
          const body = h("div"), show = () => body.replaceChildren(data.hardest.length ? h("ul.live-list", {}, data.hardest.map((one) => row(h("div.who", {}, inLanguage(one.text, read())), h("span.end.part.out", {}, `${percent(one.right, one.asked)}%`, h("span.sr-only", {}, " right"))))) : h("p.muted", {}, "Everyone had every question right."));
          show();
          return card("Hardest questions", languages && languages(show), body);
        }))]);
    },
    cancelled: () => {
      tick = () => {};
      place(hero, [part("hero", phase, () => h("div.card.live-hero", {}, h("div", {}, chip("Cancelled", "bad"), h("strong.live-title", {}, "This quiz was cancelled"), h("p", {}, about()))))]);
      place(parts, []);
    },
  };
  const about = () => `${data.title}, ${when}, ${many(data.total, "question")}`;
  const stats = () => {
    const asked = data.closed.length, right = data.closed.reduce((sum, one) => sum + one.right, 0), got = data.closed.reduce((sum, one) => sum + one.asked, 0), lost = Math.max(0, data.joined - data.connected), later = data.joined - data.asked;
    return part("stats", [data.joined, data.inPool, data.connected, data.answered, data.asked, asked], () => h("div.live-stats", {},
      stat("Joined", n(data.joined), h("small", {}, parted(data.joined, data.inPool, true))),
      stat("Connected now", n(data.connected), h("small", {}, lost ? `${n(lost)} lost connection` : "everyone")),
      stat("Answered", `${n(data.answered)} of ${n(data.asked)}`, line(["right", (data.answered / Math.max(1, data.asked)) * 100]), later > 0 && h("small", {}, `${n(later)} joined late, from the next question on`)),
      stat("Right so far", asked ? `${percent(right, got)}%` : "–", h("small", {}, asked ? `after ${many(asked, "question")}` : "after the first question"))));
  };
  const soFar = () => part("so far", [data.closed, data.joined], () => {
    const list = h("ol.live-each", { tabindex: "0", "aria-label": "Right answers to each question so far" }, data.closed.map((one, at) => h("li", {}, h("span", {}, String(at + 1)), line(["right", percent(one.right, one.asked)]), h("span", {}, `${percent(one.right, one.asked)}%`))));
    requestAnimationFrame(() => { list.scrollTop = list.scrollHeight; });
    return card("Right answers so far", data.closed.length ? list : h("p.muted", {}, "Shows after the first question."));
  });

  const clock = setInterval(() => (box.isConnected && watching() ? data && tick() : null), 200);
  try {
    while (watching()) {
      let wait = 1000;
      try {
        // Nobody is looking at a hidden tab.
        if (!document.hidden) {
          const next = await call("GET", `quizzes/${encodeURIComponent(id)}/live`);
          if (!watching()) return;
          problem.hidden = true;
          // The answer was some time on its way, so the largest difference is the closest one.
          ahead = Math.max(ahead, next.serverTime - Date.now());
          data = next;
          if (phase !== next.phase) {
            const from = phase;
            phase = next.phase;
            if (moved(from, phase)) return;
          }
          screens[phase]();
          tick();
          if (phase === "done" || phase === "cancelled") return;
          const change = { waiting: data.joinsAt, joining: data.startsAt, question: data.closesAt + 500, pause: data.nextAt }[phase] - now() + 60;
          if (change > 0 && change < wait) wait = Math.max(150, change);
        }
      } catch (error) {
        if (error.status === 401) return void window.dispatchEvent(new Event("signed-out"));
        if (error.status === 404) throw error;
        if (!("status" in error)) console.error(error);
        problem.textContent = `${error.message} The numbers may be old.`;
        problem.hidden = false;
        wait = 2000;
      }
      await new Promise((resolve) => setTimeout(resolve, wait));
      if (!box.isConnected) return;
    }
  } finally { clearInterval(clock); }
}
