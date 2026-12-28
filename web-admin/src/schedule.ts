/** How far a time zone is ahead of UTC at a moment. */
function offset(zone: string, at: number): number {
  const parts = new Intl.DateTimeFormat("en-US", { timeZone: zone, hourCycle: "h23", year: "numeric", month: "numeric", day: "numeric", hour: "numeric", minute: "numeric", second: "numeric" }).formatToParts(at);
  const part = (type: string) => Number(parts.find((one) => one.type === type)!.value);
  return Date.UTC(part("year"), part("month") - 1, part("day"), part("hour"), part("minute"), part("second")) - Math.floor(at / 1000) * 1000;
}

/** The moment a date and time happen in a time zone. A time the clocks skip in spring moves an hour on. */
export function moment(date: string, time: string, zone: string): number {
  const local = Date.parse(`${date}T${time}:00Z`);
  const first = local - offset(zone, local);
  return local - offset(zone, first);
}
