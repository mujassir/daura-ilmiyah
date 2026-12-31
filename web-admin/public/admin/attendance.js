// Writes names on the association's certificate of attendance. The PDF that was added stays as it is, byte for byte: what is new is
// written after its end, as PDF allows, with one page for each person.

// The design is one picture of 1677 by 2382 dots, 4 to a point. Everything here is measured in those dots.
const DOTS = 4, HEIGHT = 2382;
/** The gold of the course's title in the design. The names are bold like it too. */
const INK = [0x72, 0x5a, 0x17];
/** The letters of the design, from admin.css. The others are for a sign that Amiri does not have. */
const FONT = '"Amiri", "Times New Roman", serif';
// The two dotted lines: `from` and `to` are the ends of the dots, `base` is what the letters stand on. A name longer than the dots runs on,
// away from the words before it, as far as `free`; only then do its letters get smaller.
const LINES = {
  arabic: { from: 384, to: 1013, free: 200, base: 542, size: 39.8 },
  english: { from: 748, to: 1106, free: 1480, base: 1440, size: 35.8 },
};
/** The name is drawn this much finer than the design, so that it is sharp on paper. */
const FINE = 4;

/** Where a name of this width goes, and how much smaller it must be. */
export function place(line, width) {
  const { from, to, free } = LINES[line], room = Math.abs(free - (free > to ? from : to)), scale = Math.min(1, room / width), wide = width * scale;
  // In Arabic it follows the words before it. In English a short one stands in the middle of the dots.
  const left = free < to ? to - wide : wide <= to - from ? (from + to - wide) / 2 : from;
  return { left, scale, width: wide };
}

const isArabic = (name) => /\p{Script=Arabic}/u.test(name);

/** Draws one name. The browser joins the letters and puts them in order. */
function drawn(name, line) {
  const { base, size } = LINES[line], canvas = document.createElement("canvas"), pen = canvas.getContext("2d", { willReadFrequently: true });
  const set = (px) => { pen.font = `bold ${px}px ${FONT}`; pen.direction = isArabic(name) ? "rtl" : "ltr"; pen.textAlign = "left"; };
  set(size * FINE);
  const { left, scale, width } = place(line, pen.measureText(name).width / FINE);
  // Room for the marks over and under the letters, and for those that lean over the ends.
  const side = 16, over = 64, under = 40;
  canvas.width = Math.ceil((width + 2 * side) * FINE);
  canvas.height = (over + under) * FINE;
  set(size * scale * FINE);
  pen.fillText(name, side * FINE, over * FINE);
  const { data } = pen.getImageData(0, 0, canvas.width, canvas.height), mask = new Uint8Array(canvas.width * canvas.height);
  for (let at = 0; at < mask.length; at++) mask[at] = data[at * 4 + 3];
  return { line, name, mask, across: canvas.width, down: canvas.height, x: left - side, y: base - over, width: canvas.width / FINE, height: over + under };
}

const text = new TextEncoder(), latin = new TextDecoder("latin1");
const packed = async (bytes) => new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(new CompressionStream("deflate"))).arrayBuffer());
const joined = (parts) => {
  const all = new Uint8Array(parts.reduce((sum, part) => sum + part.length, 0));
  let at = 0;
  for (const part of parts) { all.set(part, at); at += part.length; }
  return all;
};
const points = (dots) => +(dots / DOTS).toFixed(3);

/** What is written on a page: white over the dots, the name, and the name again unseen, to be found and copied like the other words. */
function marks(names) {
  return names.map(({ line, name, x, y, width, height }, index) => {
    const { from, to, free, base } = LINES[line], start = from - (free < to ? 14 : 4), end = to + (free < to ? 4 : 14), letters = isArabic(name) ? [...name].reverse() : [...name];
    // The font of the unseen words has only the first 65,536 letters.
    const hex = letters.filter((one) => one.length === 1).map((one) => one.charCodeAt(0).toString(16).padStart(4, "0")).join("");
    return `q 1 1 1 rg ${points(start)} ${points(HEIGHT - base - 6)} ${points(end - start)} ${points(20)} re f Q\n`
      + `q ${points(width)} 0 0 ${points(height)} ${points(x)} ${points(HEIGHT - y - height)} cm /Name${index} Do Q\n`
      + `BT 3 Tr /F0 9 Tf 100 Tz 1 0 0 1 ${points(x)} ${points(HEIGHT - base)} Tm <${hex}> Tj ET\n`;
  }).join("");
}

/** people: for each one, the names as `drawn` gives them. Without `document`, so that the tests can use it. */
export async function written(design, people) {
  const old = latin.decode(design), broken = new Error("The PDF of the certificate could not be read. Add it again.");
  const last = (pattern) => [...old.matchAll(pattern)].at(-1);
  const trailer = last(/trailer\s*<<(.*?)>>\s*startxref\s*(\d+)\s*%%EOF/gs), size = Number(/\/Size (\d+)/.exec(trailer?.[1] ?? "")?.[1]);
  const pages = last(/(\d+) 0 obj\s*<< \/Type \/Pages \/Kids \[(\d+) 0 R\] \/Count 1 >>/g);
  const page = pages && last(new RegExp(`(?<!\\d)${pages[2]} 0 obj\\s*(<< /Type /Page .*?>>)\\s*endobj`, "gs"))?.[1];
  const under = /\/Contents (\d+) 0 R/.exec(page ?? "")?.[1];
  if (!trailer || !size || !under || !page.includes("/XObject << ")) throw broken;

  const parts = [design, text.encode("\n")], places = new Map();
  let at = design.length + 1, next = size;
  const put = (id, ...inside) => {
    const all = [text.encode(`${id} 0 obj\n`), ...inside.map((one) => (typeof one === "string" ? text.encode(one) : one)), text.encode("\nendobj\n")];
    places.set(id, at);
    for (const one of all) { parts.push(one); at += one.length; }
  };
  const stream = (id, entries, bytes) => put(id, `<< ${entries} /Length ${bytes.length} >>\nstream\n`, bytes, "\nendstream");

  const kids = [];
  for (const [index, names] of people.entries()) {
    const own = [];
    for (const one of names) {
      const mask = next++, image = next++;
      stream(mask, `/Type /XObject /Subtype /Image /Width ${one.across} /Height ${one.down} /ColorSpace /DeviceGray /BitsPerComponent 8 /Filter /FlateDecode`, await packed(one.mask));
      stream(image, `/Type /XObject /Subtype /Image /Width 1 /Height 1 /ColorSpace /DeviceRGB /BitsPerComponent 8 /SMask ${mask} 0 R`, new Uint8Array(INK));
      own.push(image);
    }
    const content = next++, id = index ? next++ : Number(pages[2]);
    stream(content, "", text.encode(marks(names)));
    let mine = page.replace(/\/Contents \d+ 0 R/, `/Contents [${under} 0 R ${content} 0 R]`).replace("/XObject << ", `/XObject << ${own.map((image, n) => `/Name${n} ${image} 0 R`).join(" ")} `);
    // The outline for screen readers belongs to the first page alone.
    if (index) mine = mine.replace(/ \/StructParents \d+/, "").replace(" /Tabs /S", "");
    put(id, mine);
    kids.push(`${id} 0 R`);
  }
  put(Number(pages[1]), `<< /Type /Pages /Kids [${kids.join(" ")}] /Count ${kids.length} >>`);

  const table = [...places].sort(([a], [b]) => a - b).map(([id, from]) => `${id} 1\n${String(from).padStart(10, "0")} 00000 n \n`).join("");
  parts.push(text.encode(`xref\n${table}trailer\n<<${trailer[1].replace(/\/Size \d+/, `/Size ${next}`)}/Prev ${trailer[2]} >>\nstartxref\n${at}\n%%EOF\n`));
  return joined(parts);
}

/** What the service gives for the chosen people, as a PDF with a page for each. */
export async function certificatesOf({ pdf, people }) {
  // Ready before the first name is measured.
  const [font] = await document.fonts.load("bold 40px Amiri", "aع").catch(() => []);
  if (!font) throw new Error("The letters of the certificate could not be loaded. Try again.");
  const design = Uint8Array.from(atob(pdf), (sign) => sign.charCodeAt(0));
  return written(design, people.map((one) => [drawn(one.arabicName, "arabic"), drawn(one.name, "english")]));
}
