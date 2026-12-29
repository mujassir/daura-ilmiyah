// Every player gets the questions of a round in an order of their own, so that the phone beside them shows another question.

/**
 * The order of one entry: at each position, which of the round's questions it gets. It is worked out from the entry's id, which
 * the server made at random and no phone is told, so it is the same every time it is asked for, and nothing has to be kept.
 */
export function orderOf(entryId: string, total: number): number[] {
  const hex = entryId.replace(/[^0-9a-f]/gi, "").padEnd(32, "0");
  let [a, b, c, d] = [0, 8, 16, 24].map((from) => parseInt(hex.slice(from, from + 8), 16) >>> 0) as [number, number, number, number];
  // sfc32: small, and even enough for a few dozen questions.
  const next = () => {
    const sum = (a + b + d) >>> 0;
    d = (d + 1) >>> 0;
    a = b ^ (b >>> 9);
    b = (c + (c << 3)) >>> 0;
    c = ((c << 21) | (c >>> 11)) >>> 0;
    c = (c + sum) >>> 0;
    return sum / 2 ** 32;
  };
  for (let warm = 0; warm < 12; warm++) next();
  const order = Array.from({ length: total }, (_, index) => index);
  for (let index = total - 1; index > 0; index--) {
    const other = Math.floor(next() * (index + 1));
    [order[index], order[other]] = [order[other]!, order[index]!];
  }
  return order;
}

/** The order of an entry in a round: its own if the round mixes them, otherwise the round's, as in rounds from before. */
export const orderIn = (mixed: boolean | undefined, entryId: string, total: number): number[] =>
  mixed ? orderOf(entryId, total) : Array.from({ length: total }, (_, index) => index);
