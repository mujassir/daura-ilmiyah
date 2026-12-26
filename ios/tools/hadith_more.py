#!/usr/bin/env python3
"""Makes eight more books, 7 to 14, each a file of its own that the app downloads when the book is first opened.

    python3 ios/tools/hadith_more.py FOLDER          # from what FOLDER has
    python3 ios/tools/hadith_more.py FOLDER --fetch  # first gets the sources into FOLDER; about half an hour

The files are like that of hadith_books.py, with ids that do not meet those of another book. The Arabic, the English, the grades and the numbers are our server's (from Sunnah.com). The Urdu
is from islamicurdubooks.com, from the one translator named here, and where that has none from HadeethEnc.com, which is named
beside it. Both are taken only where their Arabic is that of our hadith. Where there is no Urdu the app shows the English.

Upload the files as printed, and put the printed lines in HadithBooks.swift. After a change, count `VERSION` up: a phone keeps
the file it has until the name changes.
"""
import collections
import gzip
import hashlib
import json
import lzma
import re
import sqlite3
import sys
import time
import unicodedata
import urllib.error
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path

from hadith_books import FABRICATED, HASAN, SAHIH, SERVER, TABLES, WEAK, each, labels, plain
import hadith_urdu
from hadith_urdu import SITE, text

VERSION = 3
HADEETHENC = "https://hadeethenc.com/api/v1/hadeeths/"
# In the order they are shown: those with more sahih and hasan hadith first, and last the one of duas. The last two: the book there, and its translator.
BOOKS = {
    "riyadussalihin": ("Riyad as-Salihin", "رياض الصالحين", "ریاض الصالحین", None, None),
    "bulugh": ("Bulugh al-Maram", "بلوغ المرام", "بلوغ المرام", 14, "علوی"),
    "forty": ("Forty Hadith", "الأربعينات", "اربعین", None, None),
    "adab": ("Al-Adab al-Mufrad", "الأدب المفرد", "الادب المفرد", 17, "عثمان منیب"),
    "mishkat": ("Mishkat al-Masabih", "مشكاة المصابيح", "مشکوٰۃ المصابیح", 23, "عبدالستار"),
    "malik": ("Muwatta Malik", "موطأ مالك", "موطا امام مالک", 26, "وحید الزماں"),
    "shamail": ("Ash-Shama'il al-Muhammadiyah", "الشمائل المحمدية", "شمائل ترمذی", 9, "ریالوی"),
    "hisn": ("Hisn al-Muslim", "حصن المسلم", "حصن المسلم", None, None),
}
# Three sets with numbers of their own.
SETS = {"1": "Nawawi", "2": "Qudsi", "3": "Dehlawi"}
# The server gives the English names of Malik's chapters as the Arabic ones.
MALIK = """كتاب وقوت الصلاة|كتاب الطهارة|كتاب الصلاة|كتاب السهو|كتاب الجمعة|كتاب الصلاة في رمضان|كتاب صلاة الليل|كتاب صلاة الجماعة|كتاب قصر الصلاة في السفر|كتاب العيدين|كتاب صلاة الخوف|كتاب صلاة الكسوف|كتاب الاستسقاء|كتاب القبلة|كتاب القرآن|كتاب الجنائز|كتاب الزكاة|كتاب الصيام|كتاب الاعتكاف|كتاب الحج|كتاب الجهاد|كتاب النذور والأيمان|كتاب الضحايا|كتاب الذبائح|كتاب الصيد|كتاب العقيقة|كتاب الفرائض|كتاب النكاح|كتاب الطلاق|كتاب الرضاع|كتاب البيوع|كتاب القراض|كتاب المساقاة|كتاب كراء الأرض|كتاب الشفعة|كتاب الأقضية|كتاب الوصية|كتاب العتق والولاء|كتاب المكاتب|كتاب المدبر|كتاب الحدود|كتاب الأشربة|كتاب العقول|كتاب القسامة|كتاب المدينة|كتاب القدر|كتاب حسن الخلق|كتاب اللباس|كتاب صفة النبي صلى الله عليه وسلم|كتاب العين|كتاب الشعر|كتاب الرؤيا|كتاب السلام|كتاب الاستئذان|كتاب البيعة|كتاب الكلام|كتاب جهنم|كتاب الصدقة|كتاب العلم|كتاب دعوة المظلوم|كتاب أسماء النبي صلى الله عليه وسلم""".split("|")


def load(address, wait=0.0):
    for pause in (3, 15, 40, 0):
        begun = time.time()
        try:
            data = urllib.request.urlopen(urllib.request.Request(address, headers={"User-Agent": "Mozilla/5.0"}), timeout=40).read()
            time.sleep(max(0, wait - (time.time() - begun)))
            return data
        except urllib.error.HTTPError as error:
            if error.code == 404:
                return None
        except OSError:
            pass
        time.sleep(pause)
    sys.exit(f"No answer: {address}")


def fetch(folder):
    for slug in BOOKS:
        file = folder / f"server-{slug}.json"
        if file.exists():
            continue
        out = {"books": json.loads(load(f"{SERVER}{slug}/books?limit=200", 1.03))["data"], "hadith": []}
        for book in out["books"]:
            page = 1
            while page:
                got = json.loads(load(f"{SERVER}{slug}/books/{book['bookNumber']}/hadiths?limit=100&page={page}", 1.03))
                out["hadith"] += got["data"]
                page = got.get("next")
        file.write_text(json.dumps(out, ensure_ascii=False))
        print(slug, len(out["hadith"]), flush=True)
    pages = folder / "urdu-pages"
    pages.mkdir(exist_ok=True)

    def chapter(job):
        slug, number = job
        done, todo = set(), [1]
        while todo:
            page = todo.pop(0)
            done.add(page)
            file = pages / f"{slug}-{number}-{page}.gz"
            if not file.exists():
                file.write_bytes(gzip.compress(load(f"{SITE}book.php?bc_id={number}&page={page}", 1) or b""))
            found = re.findall(rf"bc_id={number}&(?:amp;)?page=(\d+)", gzip.decompress(file.read_bytes()).decode(errors="ignore"))
            todo = sorted((set(todo) | set(map(int, found))) - done)

    jobs = []
    for slug, (*_, there, _) in BOOKS.items():
        if there:
            index = load(f"{SITE}index.php?bookid={there}").decode(errors="ignore")
            jobs += [(slug, n) for n in sorted(set(map(int, re.findall(r"bc_id=(\d+)", index))))]
    with ThreadPoolExecutor(2) as pool:
        list(pool.map(chapter, jobs))
        file = folder / "hadeethenc-ur.json"
        if not file.exists():
            ids = set()
            for category in range(1, 8):
                page = last = 1
                while page <= last:
                    got = json.loads(load(f"{HADEETHENC}list/?language=ur&category_id={category}&page={page}&per_page=500"))
                    ids |= {one["id"] for one in got["data"]}
                    page, last = page + 1, int(got["meta"]["last_page"])
            got = pool.map(lambda n: load(f"{HADEETHENC}one/?language=ur&id={n}", 0.5), sorted(ids, key=int))
            file.write_text(json.dumps([json.loads(one) for one in got if one], ensure_ascii=False))


def strength(grade):
    """None for one that is not plainly any of the four. "Sanad Da'if wal-Hadith Hasan" is hasan."""
    grade = "".join(c for c in unicodedata.normalize("NFD", grade.lower()) if not unicodedata.combining(c))
    grade = grade.split("wal-hadith")[-1]
    if re.search("mawdu|maudu|fabricat", grade):
        return FABRICATED
    if re.search("da.?if|munkar|shadh|weak|batil|mursal|munqati", grade):
        return WEAK
    if "sahih" in grade or "muttafaq" in grade:
        return SAHIH
    return HASAN if "hasan" in grade else None


def runs(arabic):
    """The words three by three, without "and his family", which one source writes and the other does not."""
    return hadith_urdu.runs(re.sub(r"\sو\s?آله(?=\s)", "", re.sub("[\u064b-\u065f\u0670\u0640]", "", arabic)))


def occasions(server):
    """Hisn al-Muslim is one long chapter at the server. Here every occasion ("When waking up") is one, and its texts have a line each."""
    books = []
    for h in server["hadith"]:
        if not books or books[-1]["nameEn"] != h["chapterEn"]:
            books.append({"bookNumber": str(len(books) + 1), "nameEn": h["chapterEn"], "nameAr": h["chapterAr"]})
        parts = [clean(part) for part in re.findall(r'<span class="(?:transliteration|translation|hisn_english_reference)">(.*?)</span>', h["bodyEn"], re.S)]
        h |= {"bookNumber": books[-1]["bookNumber"], "chapterEn": None, "chapterAr": None, "bodyEn": "<br>".join(parts) if parts else h["bodyEn"]}
    return {"books": books, "hadith": server["hadith"]}


class Translations:
    """Texts by their Arabic."""
    def __init__(self, texts):
        self.texts = [(number, runs(arabic), urdu) for number, arabic, urdu in texts]
        self.place = collections.defaultdict(list)
        for i, one in enumerate(self.texts):
            for run in one[1]:
                self.place[run].append(i)

    def find(self, arabic, numbers=()):
        """The Urdu of the text that shares at least three quarters of its Arabic with ours; of two alike, the one with our number."""
        ours = runs(arabic)
        common = collections.Counter(i for run in ours for i in self.place.get(run, ()))
        likes = [(round(2 * c / (len(ours) + len(self.texts[i][1])), 2), self.texts[i][0] in numbers, -i) for i, c in common.items()]
        if likes and (best := max(likes))[0] >= 0.75:
            return self.texts[-best[2]][2]


    def holder(self, arabic):
        """The text that has at least three quarters of this one within it."""
        ours = runs(arabic)
        common = collections.Counter(i for run in ours for i in self.place.get(run, ()))
        best = max(common, key=lambda i: (common[i], -len(self.texts[i][1])), default=None)
        return best if best is not None and common[best] >= 0.75 * len(ours) else None


# "2 - صحيح", but not "845 - وعن", which is the next hadith.
NOTE = re.compile(r"""(?<![\d/(])\d{1,2}\s?[-–]\s(?:\.\s)?(?=[\u0621-\u06d3"])(?!و\W?ع\W?ن|صلى)|[\s.][-–]\s?\.?\s?"?(?=صحيح|ضعيف|حسن|رواه)""")


def without_notes(hadith):
    """Bulugh al-Maram: after the Arabic come the notes of an editor, "1 - ...", with their numbers in the text."""
    for h in hadith:
        arabic = clean(h["bodyAr"])
        if found := NOTE.search(arabic):
            arabic = arabic[:found.start()].rstrip(" .") + " ."
        arabic = "" if arabic == " ." else arabic
        h["bodyAr"] = re.sub(r"^\+?\d+\s?[-ـ]\s?|\s?\(\d{4}\)|\s\d{1,2}(?=[\s.,]|$)", "", arabic)
        h["bodyEn"] = re.sub(r"\[\d+\]", "", h["bodyEn"] or "")
    return hadith


def join(hadith, translations):
    """Bulugh al-Maram: Sunnah.com has the other versions of a hadith ("and al-Bukhari has: ...") apart from it, often with the same
    number. They are one hadith in the book, and in its translation, which shows which belong together."""
    out = []
    for h in hadith:
        holder = translations.holder(clean(h["bodyAr"]))
        if out and holder is not None and holder == out[-1]["holder"] and h["bookNumber"] == out[-1]["bookNumber"]:
            last = out[-1]
            last["hadithNumber"] = ", ".join(dict.fromkeys(labels(last["hadithNumber"]) + labels(h["hadithNumber"])))
            last["bodyAr"] += "<br>" + h["bodyAr"]
            last["bodyEn"] += "<br>" + h["bodyEn"]
        else:
            out.append({**h, "holder": holder})
    return out


def site(folder, slug, translator):
    """(number there, Arabic, Urdu) of every hadith on the pages of a book."""
    out = {}
    for file in sorted((folder / "urdu-pages").glob(f"{slug}-*.gz")):
        page = gzip.decompress(file.read_bytes()).decode(errors="ignore")
        for part in re.split(r'(?=<div id="tashkeel_\w+_with")', page)[1:]:
            arabic = re.match(r'<div id="tashkeel_\w+_with"[^>]*>(.*?)</div>', part, re.S)
            number = re.search(r'data-no="([^"]*)"', part)
            for tab, name in re.findall(r"href='#(tabcontent\w+)' role='tab'>([^<]*)<", part):
                if translator in name:
                    found = re.search(rf"id='{tab}'[^>]*>\s*<div[^>]*>(.*?)</div>", part, re.S)
                    # Without the site's own label at the end, such as "[بلوغ المرام/حدیث: 14]".
                    if arabic and found and len(urdu := re.sub(r"\s*\[[^\[\]]*/حدیث:[^\[\]]*\]\s*$", "", text(found[1]))) >= 20:
                        out.setdefault((number[1] if number else "", text(arabic[1])), urdu)
                    break
    return [(number, arabic, urdu) for (number, arabic), urdu in out.items()]


def clean(html):
    """Without the numbers of footnotes that are not there."""
    found = plain(re.sub(r"<sup\d*>.*?</sup\d*>", "", html or "", flags=re.S))
    return re.sub(r"\s+(?=[\u064b-\u0652])", "", found)


def build(folder):
    encyclopedia = Translations((h["id"], plain(h.get("hadeeth_ar")), plain(h.get("hadeeth"))) for h in json.loads((folder / "hadeethenc-ur.json").read_text())
                                if h.get("hadeeth_ar") and h.get("hadeeth"))
    for number, (slug, (en, ar, ur, there, translator)) in enumerate(BOOKS.items(), 7):
        server = json.loads((folder / f"server-{slug}.json").read_text())
        if slug == "hisn":
            server = occasions(server)
        translations = Translations(site(folder, slug, translator) if there else [])
        found, rows = collections.Counter(), collections.defaultdict(list)
        for h in join(without_notes(server["hadith"]), translations) if slug == "bulugh" else server["hadith"]:
            arabic, english = clean(h["bodyAr"]), clean(h["bodyEn"])
            if slug == "hisn":
                english = english.replace("\n", "\n\n")
            if not arabic and not english:
                found["empty, left out"] += 1
                continue
            if not (n := ", ".join(labels(h["hadithNumber"] or ""))):
                found["no number, left out"] += 1
                continue
            one = {"n": f"{SETS[h['bookNumber']]} {n}" if slug == "forty" else n, "ar": arabic, "en": english}
            for short, long in (("ca", "chapterAr"), ("ce", "chapterEn")):
                if title := clean(h.get(long)).replace("\n", " "):
                    one[short] = title
            if arabic and (urdu := translations.find(arabic, each(n))):
                one["ur"] = urdu
                found["Urdu"] += 1
            elif arabic and (urdu := encyclopedia.find(arabic)):
                one["ur"], one["us"] = urdu, "HadeethEnc.com"
                found["Urdu of HadeethEnc"] += 1
            grade = plain(h.get("grade")).replace("\n", " ")
            if grade and "[" not in grade:
                one["g"] = [["Sunnah.com", grade]]
                if (kind := strength(grade)) is not None:
                    one["k"] = kind
            found["hadith"] += 1
            found["no Arabic"] += not arabic
            found["no English"] += not english
            found[("sahih", "hasan", "weak", "fabricated")[one["k"]] if "k" in one else "not graded"] += 1
            rows[h["bookNumber"]].append(one)
        file = folder / f"{slug}-v{VERSION}.db"
        file.unlink(missing_ok=True)
        db = sqlite3.connect(file)
        db.executescript(TABLES)
        identity, chapter = number * 100_000, number * 1000
        db.execute("INSERT INTO book VALUES(?,?,?,?,?,?)", (number, slug, en, ar, ur, found["hadith"]))
        listed = {b["bookNumber"]: b for b in server["books"]}
        for name in sorted(rows, key=lambda n: 0 if n == "introduction" else int(n)):
            hadith = rows[name]
            title = MALIK[int(name) - 1] if slug == "malik" else plain(listed[name]["nameAr"]).strip("- ").replace("ـ", "")
            chapter += 1
            data = lzma.compress(json.dumps(hadith, ensure_ascii=False, separators=(",", ":")).encode(), preset=6)
            first, last = hadith[0]["n"].split(", ")[0], hadith[-1]["n"].split(", ")[-1]
            db.execute("INSERT INTO chapter VALUES(?,?,?,?,?,?,?,?,?)", (chapter, number, name, plain(listed[name]["nameEn"]), title, identity + 1, len(hadith),
                                                                       first if first == last else f"{first}–{last}", data))
            for one in hadith:
                identity += 1
                for label in each(one["n"]):
                    # Some numbers are there twice; the first is meant.
                    db.execute("INSERT OR IGNORE INTO place VALUES(?,?,?)", (number, label.replace(" ", "").lower(), identity))
        db.execute(f"PRAGMA user_version = {VERSION}")
        db.commit()
        db.execute("VACUUM")
        db.close()
        data = file.read_bytes()
        print(slug, dict(found), file=sys.stderr, flush=True)
        print(f'        HadithBook(id: {number}, slug: "{slug}", en: "{en}", ar: "{ar}", ur: "{ur}", count: {found["hadith"]},\n'
              f'                   file: File(name: "{file.stem}", bytes: {len(data)}, checksum: "{hashlib.sha256(data).hexdigest()}")),')


if __name__ == "__main__":
    where = Path(sys.argv[1])
    if "--fetch" in sys.argv:
        fetch(where)
    build(where)
