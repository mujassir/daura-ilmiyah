// The clock with real 10-second questions, each case on a server of its own so that they run side by side.
import assert from "node:assert/strict";
import { describe, test } from "node:test";
import { start, wait } from "./harness.mjs";

describe("with 10 seconds the next question opens at 12, whenever anyone answers", { concurrency: true }, () => {
  for (const answered of [1, 7, 9, null]) {
    test(answered ? `answered at ${answered}` : "not answered: it is missed", async () => {
      const app = await start();
      try {
        const round = await app.round({ in: 1, join: 1, questions: 2, answer: 10 }), { right } = await app.key(round.id);
        const phone = await app.connect(round.id, { name: "Ali" });
        const first = await phone.until("question");
        assert.equal(first.closesAt, first.opensAt + 10_000);
        if (answered) {
          await wait(first.opensAt + answered * 1000 - Date.now());
          phone.send({ type: "answer", index: 0, choice: right(first) });
          await phone.until("accepted");
        }
        const closed = await phone.until("closed", undefined, 12_000), second = await phone.until("question", (message) => message.index === 1);
        assert.ok(closed.serverTime >= first.closesAt);
        assert.equal(closed.until, first.opensAt + 12_000);
        assert.equal(closed.yourChoice, answered ? right(first) : null);
        assert.equal(second.opensAt, first.opensAt + 12_000);
        assert.ok(Math.abs(second.at - second.opensAt) < 400, "and it is really sent then");
      } finally { await app.stop(); }
    });
  }
});
