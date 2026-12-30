// Reads and writes Excel files (.xlsx): a zip of XML parts. Only what the question bank needs: sheets of text.

const encode = (text) => new TextEncoder().encode(text), decode = (bytes) => new TextDecoder().decode(bytes);
const through = async (bytes, stream) => new Uint8Array(await new Response(new Blob([bytes]).stream().pipeThrough(stream)).arrayBuffer());

/** Something is wrong with the file itself, in words for the person who chose it. */
export class FileProblem extends Error {}

// MARK: Zip

const CRC = Uint32Array.from({ length: 256 }, (_, n) => { for (let bit = 0; bit < 8; bit++) n = n & 1 ? (n >>> 1) ^ 0xedb88320 : n >>> 1; return n >>> 0; });
const crc32 = (bytes) => { let crc = 0xffffffff; for (const byte of bytes) crc = CRC[(crc ^ byte) & 255] ^ (crc >>> 8); return (crc ^ 0xffffffff) >>> 0; };

async function zip(files) {
  const parts = [], central = [];
  let at = 0;
  for (const [name, text] of Object.entries(files)) {
    const path = encode(name), plain = encode(text), packed = await through(plain, new CompressionStream("deflate-raw"));
    // Version 2.0, UTF-8 names, deflate, and a fixed date: 1 January 2026.
    const about = new DataView(new ArrayBuffer(26));
    [[0, 20], [2, 0x800], [4, 8], [6, 0], [8, (46 << 9) | (1 << 5) | 1], [22, path.length], [24, 0]].forEach(([offset, value]) => about.setUint16(offset, value, true));
    [[10, crc32(plain)], [14, packed.length], [18, plain.length]].forEach(([offset, value]) => about.setUint32(offset, value, true));
    const rest = new DataView(new ArrayBuffer(14));
    rest.setUint32(10, at, true);
    parts.push(encode("PK\x03\x04"), about, path, packed);
    central.push(encode("PK\x01\x02"), new Uint8Array([20, 0]), about, rest, path);
    at += 30 + path.length + packed.length;
  }
  const size = central.reduce((sum, part) => sum + part.byteLength, 0), end = new DataView(new ArrayBuffer(18)), count = Object.keys(files).length;
  end.setUint16(4, count, true);
  end.setUint16(6, count, true);
  end.setUint32(8, size, true);
  end.setUint32(12, at, true);
  return new Blob([...parts, ...central, encode("PK\x05\x06"), end], { type: "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" });
}

/** The files of a zip, by name; each is unpacked when it is asked for. */
function unzip(bytes) {
  const view = new DataView(bytes.buffer, bytes.byteOffset, bytes.byteLength), files = new Map();
  let end = bytes.length - 22;
  while (end >= 0 && view.getUint32(end, true) !== 0x06054b50) end--;
  if (end < 0) throw new FileProblem("This is not an Excel file (.xlsx), or it has a password. In Excel, use “Save as” and choose “Excel Workbook (.xlsx)”.");
  for (let left = view.getUint16(end + 10, true), at = view.getUint32(end + 16, true); left > 0; left--) {
    const method = view.getUint16(at + 10, true), size = view.getUint32(at + 20, true), name = view.getUint16(at + 28, true), start = view.getUint32(at + 42, true);
    const from = start + 30 + view.getUint16(start + 26, true) + view.getUint16(start + 28, true), packed = bytes.subarray(from, from + size);
    files.set(decode(bytes.subarray(at + 46, at + 46 + name)), async () => decode(method ? await through(packed, new DecompressionStream("deflate-raw")) : packed));
    at += 46 + name + view.getUint16(at + 30, true) + view.getUint16(at + 32, true);
  }
  return files;
}

// MARK: XML

const NAMED = { lt: "<", gt: ">", amp: "&", quot: '"', apos: "'" };
const unescape = (text) => text.replace(/&(?:#x([\da-f]+)|#(\d+)|(\w+));/gi, (all, hex, number, name) => (name ? NAMED[name] ?? all : String.fromCodePoint(hex ? parseInt(hex, 16) : Number(number))));
// The last part leaves out characters that XML cannot hold at all.
const escape = (text) => String(text).replace(/[&<>"]/g, (one) => ({ "&": "&amp;", "<": "&lt;", ">": "&gt;", '"': "&quot;" })[one]).replace(/[^\t\n\r\u0020-\uD7FF\uE000-\uFFFD\u{10000}-\u{10FFFF}]/gu, "");

/** A small tree of an XML part: names without their prefix, as programs choose different ones. */
function parse(xml) {
  const root = { name: "", of: {}, children: [], text: "" }, open = [root];
  for (const [, close, name, attributes, alone, raw, text] of xml.matchAll(/<(\/?)(?:[\w.-]+:)?([\w.-]+)((?:\s+[\w:.-]+\s*=\s*(?:"[^"]*"|'[^']*'))*)\s*(\/?)>|<!\[CDATA\[([\s\S]*?)\]\]>|<[!?][\s\S]*?>|([^<]+)/g)) {
    const here = open.at(-1);
    if (close) { if (open.length > 1) open.pop(); }
    else if (name) {
      const one = { name, of: Object.fromEntries([...attributes.matchAll(/([\w:.-]+)\s*=\s*(?:"([^"]*)"|'([^']*)')/g)].map(([, key, a, b]) => [key, unescape(a ?? b)])), children: [], text: "" };
      here.children.push(one);
      if (!alone) open.push(one);
    } else here.text += raw ?? unescape(text ?? "");
  }
  return root;
}
const all = (node, name) => node.children.flatMap((one) => [...(one.name === name ? [one] : []), ...all(one, name)]);
/** The words of a cell or a shared text: its runs together, without the reading aids of East Asian text. */
const wordsOf = (node) => node.children.map((one) => (one.name === "t" ? one.text.replace(/_x([\dA-F]{4})_/gi, (_, code) => String.fromCharCode(parseInt(code, 16))) : one.name === "rPh" ? "" : wordsOf(one))).join("");

// MARK: Read

const columnOf = (ref) => [...ref.replace(/\d+$/, "")].reduce((sum, letter) => sum * 26 + letter.charCodeAt(0) - 64, 0) - 1;

/** The sheets of a file, each with its rows: { number, cells }, where a cell is text. */
export async function readXlsx(bytes) {
  const files = unzip(bytes);
  const part = async (name) => (files.has(name) ? parse(await files.get(name)()) : null);
  try {
    const book = await part("xl/workbook.xml"), links = await part("xl/_rels/workbook.xml.rels");
    if (!book || !links) throw new FileProblem("This is not an Excel file (.xlsx).");
    const targets = new Map(all(links, "Relationship").map(({ of }) => [of.Id, of.Target.startsWith("/") ? of.Target.slice(1) : `xl/${of.Target}`]));
    const shared = all((await part("xl/sharedStrings.xml")) ?? parse(""), "si").map(wordsOf), sheets = [];
    for (const { of } of all(book, "sheet")) {
      const link = Object.entries(of).find(([key]) => key.endsWith(":id"))?.[1], sheet = await part(targets.get(link));
      if (!sheet) continue;
      let number = 0;
      sheets.push({ name: of.name, rows: all(sheet, "row").map((row) => {
        const cells = [];
        let at = -1;
        number = Number(row.of.r) || number + 1;
        for (const cell of row.children) {
          if (cell.name !== "c") continue;
          at = cell.of.r ? columnOf(cell.of.r) : at + 1;
          const value = all(cell, "v")[0]?.text ?? "";
          cells[at] = cell.of.t === "s" ? shared[Number(value)] ?? "" : cell.of.t === "inlineStr" ? wordsOf(cell) : value;
        }
        return { number, cells };
      }) });
    }
    return sheets;
  } catch (error) {
    if (error instanceof FileProblem) throw error;
    throw new FileProblem("This file could not be read. It may be damaged: open it in Excel, save it again as .xlsx, and choose it again.");
  }
}

// MARK: Write

const letters = (index) => (index < 26 ? "" : letters(Math.floor(index / 26) - 1)) + String.fromCharCode(65 + (index % 26));
const XML = '<?xml version="1.0" encoding="UTF-8" standalone="yes"?>\n', MAIN = "http://schemas.openxmlformats.org/spreadsheetml/2006/main", OFFICE = "http://schemas.openxmlformats.org/officeDocument/2006/relationships", PACKAGE = "http://schemas.openxmlformats.org/package/2006";

// The looks of a cell. All are "text", so that Excel leaves what is typed as it is: 45.10 does not become 45.1.
const LOOKS = { "": 1, head: 2, rtl: 3, quiet: 4 };
const STYLES = `${XML}<styleSheet xmlns="${MAIN}"><fonts count="3"><font><sz val="11"/><name val="Calibri"/></font><font><b/><sz val="11"/><color rgb="FFFFFFFF"/><name val="Calibri"/></font><font><sz val="11"/><color rgb="FF808080"/><name val="Calibri"/></font></fonts>`
  + '<fills count="3"><fill><patternFill patternType="none"/></fill><fill><patternFill patternType="gray125"/></fill><fill><patternFill patternType="solid"><fgColor rgb="FF1F5B47"/></patternFill></fill></fills>'
  + '<borders count="1"><border/></borders><cellStyleXfs count="1"><xf/></cellStyleXfs><cellXfs count="5"><xf/>'
  + [[0, 0, ""], [1, 2, ""], [0, 0, ' horizontal="right" readingOrder="2"'], [2, 0, ""]].map(([font, fill, way]) => `<xf numFmtId="49" fontId="${font}" fillId="${fill}" borderId="0" xfId="0" applyNumberFormat="1" applyFont="1" applyFill="1" applyAlignment="1"><alignment vertical="top" wrapText="1"${way}/></xf>`).join("")
  + "</cellXfs></styleSheet>";

/** sheets: { name, columns: [{ label, width, look, list }], rows: [[text]] }. `list` is where a column's choices are, like Lists!$A$2:$A$12. */
export function writeXlsx(sheets) {
  const cell = (value, row, column, look) => (value === "" || value === null || value === undefined ? "" : `<c r="${letters(column)}${row}" s="${LOOKS[look]}" t="inlineStr"><is><t xml:space="preserve">${escape(value)}</t></is></c>`);
  const sheet = ({ columns, rows }) => {
    const lists = columns.flatMap(({ list }, index) => (list ? [`<dataValidation type="list" allowBlank="1" showErrorMessage="1" sqref="${letters(index)}2:${letters(index)}5000"><formula1>${escape(list)}</formula1></dataValidation>`] : []));
    return `${XML}<worksheet xmlns="${MAIN}"><sheetViews><sheetView workbookViewId="0"><pane ySplit="1" topLeftCell="A2" activePane="bottomLeft" state="frozen"/></sheetView></sheetViews>`
      + `<cols>${columns.map(({ width, look = "" }, index) => `<col min="${index + 1}" max="${index + 1}" width="${width}" style="${LOOKS[look]}" customWidth="1"/>`).join("")}</cols>`
      + `<sheetData>${[columns.map(({ label }) => label), ...rows].map((row, index) => `<row r="${index + 1}">${row.map((value, column) => cell(value, index + 1, column, index ? columns[column].look ?? "" : "head")).join("")}</row>`).join("")}</sheetData>`
      + `${lists.length ? `<dataValidations count="${lists.length}">${lists.join("")}</dataValidations>` : ""}</worksheet>`;
  };
  return zip({
    "[Content_Types].xml": `${XML}<Types xmlns="${PACKAGE}/content-types"><Default Extension="rels" ContentType="application/vnd.openxmlformats-package.relationships+xml"/><Default Extension="xml" ContentType="application/xml"/><Override PartName="/xl/workbook.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.sheet.main+xml"/><Override PartName="/xl/styles.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.styles+xml"/>${sheets.map((_, index) => `<Override PartName="/xl/worksheets/sheet${index + 1}.xml" ContentType="application/vnd.openxmlformats-officedocument.spreadsheetml.worksheet+xml"/>`).join("")}</Types>`,
    "_rels/.rels": `${XML}<Relationships xmlns="${PACKAGE}/relationships"><Relationship Id="rId1" Type="${OFFICE}/officeDocument" Target="xl/workbook.xml"/></Relationships>`,
    "xl/workbook.xml": `${XML}<workbook xmlns="${MAIN}" xmlns:r="${OFFICE}"><sheets>${sheets.map(({ name }, index) => `<sheet name="${escape(name)}" sheetId="${index + 1}" r:id="rId${index + 1}"/>`).join("")}</sheets></workbook>`,
    "xl/_rels/workbook.xml.rels": `${XML}<Relationships xmlns="${PACKAGE}/relationships">${sheets.map((_, index) => `<Relationship Id="rId${index + 1}" Type="${OFFICE}/worksheet" Target="worksheets/sheet${index + 1}.xml"/>`).join("")}<Relationship Id="rId${sheets.length + 1}" Type="${OFFICE}/styles" Target="styles.xml"/></Relationships>`,
    "xl/styles.xml": STYLES,
    ...Object.fromEntries(sheets.map((one, index) => [`xl/worksheets/sheet${index + 1}.xml`, sheet(one)])),
  });
}
