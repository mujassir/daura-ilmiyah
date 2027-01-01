"""Makes Daura/AskRomanUrdu.txt: Roman Urdu words, their Urdu spelling and how often they are used, for Search on iPhone.

The words come from the app's own lessons, which have the same sentences in both. Two sentences with the same number of
words are matched word by word, and a pair is kept only when its consonants agree. Run from ios/: python3 tools/roman_urdu.py
"""
import collections
import glob
import json
import re

# Said in searches, and spelled in more ways or meant otherwise than in the lessons.
OWN = {
    "ayat": "آیات", "ayaat": "آیات", "aayat": "آیات", "ayah": "آیت", "hadees": "حدیث", "hadis": "حدیث", "hadith": "حدیث",
    "ahadees": "احادیث", "ahadith": "احادیث", "quran": "قرآن", "surah": "سورہ", "surat": "سورت", "namaz": "نماز",
    "bare": "بارے", "baare": "بارے", "mein": "میں", "main": "میں", "me": "میں", "hai": "ہے", "hain": "ہیں", "kya": "کیا",
    "allah": "اللہ", "walidain": "والدین", "dikhao": "دکھاؤ", "dikhaein": "دکھائیں", "kholo": "کھولو", "kholein": "کھولیں",
    "batao": "بتاؤ", "bataein": "بتائیں", "tasbeeh": "تسبیح", "qibla": "قبلہ", "tilawat": "تلاوت", "tarjuma": "ترجمہ",
    "maa": "ماں", "maan": "ماں", "auqat": "اوقات", "auqaat": "اوقات", "alaihissalam": "علیہ السلام", "yaseen": "یاسین", "yasin": "یاسین",
    "rahman": "رحمن", "mulk": "ملک", "kahf": "کہف", "waqiah": "واقعہ", "baqarah": "بقرہ", "fatiha": "فاتحہ", "ikhlas": "اخلاص", "yusuf": "یوسف",
    "maryam": "مریم", "ibrahim": "ابراہیم", "ramzan": "رمضان", "ramadan": "رمضان", "istikhara": "استخارہ", "tahajjud": "تہجد",
    "waldain": "والدین", "sahaba": "صحابہ", "rizq": "رزق", "rozi": "روزی", "qayamat": "قیامت", "jahannum": "جہنم", "khawateen": "خواتین",
    "sadqah": "صدقہ", "kahaniyan": "کہانیاں", "shohar": "شوہر", "mohabbat": "محبت", "naseehat": "نصیحت", "padosi": "پڑوسی", "parosi": "پڑوسی",
    "wudu": "وضو", "gussa": "غصہ", "duain": "دعائیں", "duaen": "دعائیں", "duaein": "دعائیں", "zikar": "ذکر",
}
SOUNDS = [("ch", "C"), ("kh", "K"), ("gh", "G"), ("sh", "S"), ("ph", "f"), ("th", "t"), ("dh", "d"), ("bh", "b"), ("jh", "j"), ("rh", "r"), ("ck", "k")]
LETTERS = {**dict.fromkeys("ثسص", "s"), **dict.fromkeys("ذزضظ", "z"), **dict.fromkeys("تطٹۃ", "t"), **dict.fromkeys("دڈ", "d"), **dict.fromkeys("رڑ", "r"),
           **dict.fromkeys("نں", "n"), "ب": "b", "پ": "p", "ج": "j", "چ": "C", "خ": "K", "ش": "S", "غ": "G", "ف": "f", "ق": "q", "ک": "k", "گ": "g", "ل": "l", "م": "m"}


def roman_sounds(word):
    for letters, sound in SOUNDS:
        word = word.replace(letters, sound)
    return re.sub(r"(.)\1+", r"\1", re.sub(r"[^a-zCKGS]|[aeiouhwvy]", "", word))


def urdu_sounds(word):
    word = word.replace("کھ", "K").replace("گھ", "G")
    return re.sub(r"(.)\1+", r"\1", "".join(LETTERS.get(c, c if c in "KG" else "") for c in word))


def pairs(value):
    if isinstance(value, dict):
        roman, urdu = value.get("ro"), value.get("ur")
        if not roman and "urdu" in value:
            roman, urdu = value.get("ur"), value["urdu"]
        if isinstance(roman, str) and isinstance(urdu, str):
            yield roman, urdu
        for one in value.values():
            yield from pairs(one)
    elif isinstance(value, list):
        for one in value:
            yield from pairs(one)


votes = collections.defaultdict(collections.Counter)
for path in sorted(glob.glob("Daura/Resources/**/*.json", recursive=True)):
    with open(path) as file:
        for roman, urdu in pairs(json.load(file)):
            left = [p.split() for p in re.split(r"[.,;:!?()\"“”/—–-]+", roman.lower().replace("’", "'")) if p.strip()]
            right = [p.split() for p in re.split(r"[۔،؛:!؟()\"“”/—–-]+", urdu) if p.strip()]
            if [len(p) for p in left] != [len(p) for p in right]:
                continue
            for a, b in zip(sum(left, []), sum(right, [])):
                a = a.replace("'", "")
                if re.fullmatch("[a-z]+", a) and re.fullmatch("[\u0621-\u06D3\u0670]+", b) and roman_sounds(a) == urdu_sounds(b):
                    votes[a][b] += 1

words = {}
for roman, spellings in votes.items():
    urdu, count = min(spellings.items(), key=lambda pair: (-pair[1], pair[0]))
    if count / sum(spellings.values()) >= 0.6:
        words[roman] = (urdu, count)
# These are what people search for, so they are chosen first when a word is spelled in an unknown way.
words.update({roman: (urdu, 1000 + words.get(roman, ("", 0))[1]) for roman, urdu in OWN.items()})
with open("Daura/AskRomanUrdu.txt", "w") as file:
    for roman, (urdu, count) in sorted(words.items()):
        file.write(f"{roman}\t{urdu}\t{count}\n")
print(len(words), "words")
