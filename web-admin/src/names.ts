import { HttpError } from "./http";

// Words that may not be a name, or part of one written with spaces or marks. Short on purpose: the Report button and
// the admin page catch the rest.
const WORDS = [
  "fuck", "shit", "bitch", "cunt", "dick", "pussy", "whore", "slut", "bastard", "asshole", "nigger", "faggot", "porn", "sex",
  "kutta", "kutti", "kutiya", "harami", "haramzada", "haramzadi", "kanjar", "kanjri", "randi", "gandu", "chutiya", "bhenchod", "behnchod", "madarchod", "lund",
];
/** These also count inside a longer word; the others only as a word of their own, since names such as Essex exist. */
const ANYWHERE = /fuck|nigger|faggot|chutiya|chod$|madarchod|haramzad|asshole/;

const bad = (message: string) => new HttpError(400, "bad_name", message);

/** A first name or nickname that others may see, cleaned; or a `bad_name` error that says what is wrong. */
export function playerName(value: unknown, longest = 20): string {
  if (typeof value !== "string") throw bad("Enter your name.");
  // Control characters and marks that turn the direction of text around are dropped.
  const name = value.normalize("NFC").replace(/[\p{Cc}\u200E\u200F\u202A-\u202E\u2066-\u2069]/gu, "").replace(/\s+/g, " ").trim();
  if (!name) throw bad("Enter your name.");
  if ([...name].length > longest) throw bad(`A name can have up to ${longest} characters.`);
  if (!/\p{L}/u.test(name)) throw bad("A name needs at least one letter.");
  if ((name.match(/\p{Nd}/gu) ?? []).length > 4) throw bad("A name cannot have a phone number in it.");
  if (/[@/\\<>]|www\.|https?:|\p{L}\.(com|net|org|info|io|me|pk|co|app|link|xyz|tv)\b/iu.test(name)) throw bad("A name cannot have a link or an address in it.");

  const plain = name.toLowerCase().replace(/[0@!1$35]/g, (sign) => ({ "0": "o", "@": "a", "!": "i", "1": "i", $: "s", "3": "e", "5": "s" })[sign]!);
  const words = plain.split(/[^\p{L}]+/u), joined = words.join("");
  if (words.some((word) => WORDS.includes(word)) || WORDS.includes(joined) || ANYWHERE.test(joined)) throw bad("Please choose another name.");
  return name;
}
