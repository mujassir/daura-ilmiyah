// Starts a local round, for trying the apps:
//   npm run dev:round -- --in 90 --questions 5 [--answer 20] [--join 60] [--max 2000] [--languages en,ur,roman] [--then 600]
//                                           --then plans a second quiz too, that many seconds after the start of the first
//   npm run dev:round -- --in 120 --keep        plans one more, also earlier, and keeps the others and who enrolled
//   npm run dev:round -- --none                 on, but no quiz planned; the last results stay, if there are any
//   npm run dev:round -- --none --no-results    the same, as if none was ever held
//   npm run dev:round -- --none --results       plays a short one first, so that there are last results with a winner
//   npm run dev:round -- --enroll someone@example.com
//   npm run dev:round -- --mail
//   npm run dev:round -- --answers          the right answers of the last test round
// The server must be running: `npm run dev` on port 8791, or `npm run dev:android` with --port 8792 here.

const args = process.argv.slice(2), given = {};
for (let index = 0; index < args.length; index++) {
  const name = args[index].replace(/^--/, "");
  given[name] = args[index + 1] && !args[index + 1].startsWith("--") ? args[++index] : true;
}
const base = given.url ?? `http://localhost:${given.port ?? 8791}`;

async function call(method, path, body) {
  let response;
  try {
    response = await fetch(base + path, { method, headers: { "content-type": "application/json" }, body: body && JSON.stringify(body) });
  } catch {
    console.error(`Nothing answers at ${base}. Start it with: npm run dev`);
    process.exit(1);
  }
  if (!response.ok) {
    console.error(response.status, await response.text());
    process.exit(1);
  }
  const text = await response.text();
  return text ? JSON.parse(text) : null;
}

const wait = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Plays a round of two short questions with one made-up player, who is approved and wins. */
async function playOne() {
  const { id, startsAt } = await call("POST", "/dev/round", { in: 8, questions: 2, answer: 1, join: 3 });
  const device = crypto.randomUUID().toUpperCase(), email = `sample-${device.slice(0, 8).toLowerCase()}@example.com`;
  await call("POST", "/v1/code", { email, device });
  const code = /\b\d{6}\b/.exec((await call("GET", `/dev/mail?to=${email}`))[0].body)[0];
  const { token } = await call("POST", "/v1/register", { roundId: id, name: "Sample winner", email, code, device, platform: "ios" });
  await call("POST", "/dev/enroll", { email });
  await wait(startsAt - 2500 - Date.now());
  const { answers } = await call("GET", `/dev/answers?round=${id}`);
  await new Promise((resolve, reject) => {
    const socket = new WebSocket(`${base.replace(/^http/, "ws")}/v1/rounds/${id}/play`);
    socket.onopen = () => socket.send(JSON.stringify({ type: "join", token, device, platform: "ios" }));
    socket.onmessage = ({ data }) => {
      const message = JSON.parse(data);
      // Found by its words: every player has the questions in an order of their own.
      if (message.type === "question") socket.send(JSON.stringify({ type: "answer", index: message.index, choice: answers.find((one) => JSON.stringify(one.question) === JSON.stringify(message.text)).correct }));
      if (message.type === "error") reject(new Error(data));
      if (message.type === "finished") { socket.close(); resolve(); }
    };
    setTimeout(() => reject(new Error("The round did not finish in time.")), 30_000).unref();
  });
}

if (given.none) {
  if (given.results) await playOne();
  await call("POST", "/dev/none", { results: !given["no-results"] });
  const { round, lastResults } = await call("GET", "/v1/next");
  console.log(`${round ? "A quiz is still planned!" : "The quiz is on and none is planned."} ${lastResults ? `The last results are of round ${lastResults}.` : "There are no last results."}`);
} else if (given.mail) {
  for (const { to, subject, at } of await call("GET", "/dev/mail")) console.log(new Date(at).toLocaleTimeString(), to, "-", subject);
} else if (given.answers) {
  const { roundId, answers } = await call("GET", "/dev/answers");
  console.log(answers.length ? `Round ${roundId}` : `Round ${roundId} has not drawn its questions yet.`);
  if (answers.length) console.log("Every phone has these in an order of its own, so find a question by its words.");
  for (const { question, answer } of answers) console.log(`- ${Object.values(question)[0]}  ->  ${Object.values(answer)[0]}`);
} else if (given.enroll) {
  const { enrolled } = await call("POST", "/dev/enroll", { email: given.enroll });
  console.log(enrolled ? `${given.enroll} is in the prize round.` : `${given.enroll} is not enrolled for the next round.`);
} else {
  const body = {};
  for (const name of ["in", "questions", "answer", "join", "max", "then"]) if (given[name] !== undefined) body[name] = Number(given[name]);
  if (given.keep) body.keep = true;
  if (given.languages !== undefined) body.languages = String(given.languages).split(",");
  const { id, startsAt, config, then } = await call("POST", "/dev/round", body);
  console.log(`Round ${id}\nstarts at ${new Date(startsAt).toLocaleTimeString()}, joining opens ${config.joinSeconds} s before: ${config.questions} placeholder questions, ${config.answerSeconds} s each, in ${config.languages.join(", ")}.`);
  if (given.keep) console.log("The rounds planned before are kept, with who enrolled for them.");
  if (then) console.log(`Second round ${then.id}\nstarts at ${new Date(then.startsAt).toLocaleTimeString()}. It becomes the next round when the first has ended.`);
}
