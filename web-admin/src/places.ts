export interface Score { enrolled: boolean; points: number; totalMs: number }

/**
 * The places, among enrolled players with at least one point: more points first, then the lower total time on right answers. Players equal in
 * both share a place, and the next one is not moved up (1, 1, 3). Everyone else gets null.
 */
export function places(scores: readonly Score[]): (number | null)[] {
  const better = (a: Score, b: Score) => b.points - a.points || a.totalMs - b.totalMs;
  const order = scores.map((score, index) => ({ score, index })).filter(({ score }) => score.enrolled && score.points > 0).sort((a, b) => better(a.score, b.score));
  const result: (number | null)[] = scores.map(() => null);
  order.forEach(({ score, index }, at) => {
    const before = order[at - 1];
    result[index] = before && better(before.score, score) === 0 ? result[before.index]! : at + 1;
  });
  return result;
}
