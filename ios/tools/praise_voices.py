#!/usr/bin/env python3
"""Makes the spoken feedback at the end of a Nazra or Hifz practice, in English, Urdu and Arabic, by a man and a woman.

    pip3 install edge-tts
    python3 ios/tools/praise_voices.py          # only the clips whose words changed
    python3 ios/tools/praise_voices.py --all

Writes ios/Daura/Resources/praise/<kind>-<number>-<language>-<voice>.mp3, which both apps carry. When each kind is said is decided in
Praise.swift and Praise.kt, which also know that there are three of each. The words suit a boy and a girl alike. What was made is kept
in tools/praise-voices.json, to see what changed.
"""
import asyncio
import json
import sys
from pathlib import Path

import edge_tts

IOS = Path(__file__).resolve().parent.parent
OUT, KEPT = IOS / "Daura/Resources/praise", IOS / "tools/praise-voices.json"
# Language: its man, its woman, and how fast they speak.
VOICES = {
    "en": {"man": "en-US-AndrewNeural", "woman": "en-US-AvaNeural", "rate": "-5%"},
    "ur": {"man": "ur-PK-AsadNeural", "woman": "ur-PK-UzmaNeural", "rate": "+9%"},
    "ar": {"man": "ar-AE-HamdanNeural", "woman": "ar-AE-FatimaNeural", "rate": "+0%"},
}
LINES = {
    "perfect": {
        "en": ["Masha Allah, every word was correct!", "Perfect! May Allah bless your recitation.", "Masha Allah, not a single mistake!"],
        "ur": ["ماشاءاللہ، ہر لفظ درست تھا!", "بہترین! اللہ آپ کی تلاوت میں برکت دے۔", "ماشاءاللہ، ایک بھی غلطی نہیں!"],
        "ar": ["ما شاءَ اللهُ، كُلُّ الكَلِماتِ صَحيحَة!", "مُمْتاز! بارَكَ اللهُ في هٰذِهِ التِّلاوَة.", "ما شاءَ اللهُ، بِلا أَيِّ خَطَأ!"],
    },
    "memory": {
        "en": ["Masha Allah, all from memory!", "Masha Allah, you remembered every word!", "Beautiful, all of it by heart. May Allah keep it there."],
        "ur": ["ماشاءاللہ، سب کچھ زبانی!", "ماشاءاللہ، آپ کو ہر لفظ یاد ہے!", "بہت خوب، پورا سبق زبانی۔ اللہ اسے دل میں محفوظ رکھے۔"],
        "ar": ["ما شاءَ اللهُ، كُلُّهُ مِنَ الحِفْظ!", "ما شاءَ اللهُ، حِفْظٌ مُتْقَن!", "حِفْظٌ جَميل، ثَبَّتَهُ اللهُ في القَلْب."],
    },
    "great": {
        "en": ["Masha Allah, you did very well!", "Beautiful! Only a little left to polish.", "Excellent recitation, alhamdulillah!"],
        "ur": ["ماشاءاللہ، آپ نے بہت اچھا پڑھا!", "بہت خوب! بس تھوڑی سی بہتری باقی ہے۔", "الحمدللہ، بہت عمدہ تلاوت!"],
        "ar": ["ما شاءَ اللهُ، قِراءَةٌ رائِعَة!", "جَميلٌ جِدّاً! لَمْ يَبْقَ إلّا القَليل.", "تِلاوَةٌ مُمْتازَة، والحَمْدُ لله!"],
    },
    "passed": {
        "en": ["Very good, keep it up!", "You are doing well, alhamdulillah.", "Good work! Keep going like this."],
        "ur": ["بہت اچھے، اسی طرح جاری رکھیں!", "الحمدللہ، آپ اچھا پڑھ رہے ہیں۔", "شاباش! اسی طرح محنت جاری رکھیں۔"],
        "ar": ["جَيِّدٌ جِدّاً، إلى الأَمام!", "عَمَلٌ طَيِّب، والحَمْدُ لله.", "بارَكَ اللهُ في هٰذا الجُهْد!"],
    },
    "better": {
        "en": ["You are improving, alhamdulillah!", "Better than last time! Your practice is showing.", "Masha Allah, you are getting better and better!"],
        "ur": ["الحمدللہ، آپ کی تلاوت بہتر ہو رہی ہے!", "پچھلی بار سے بہتر! آپ کی محنت نظر آ رہی ہے۔", "ماشاءاللہ، ہر بار پہلے سے بہتر!"],
        "ar": ["القِراءَةُ تَتَحَسَّن، والحَمْدُ لله!", "أَفْضَلُ مِنَ المَرَّةِ السّابِقَة! ثَمَرَةُ الاِجْتِهادِ ظاهِرَة.", "ما شاءَ اللهُ، تَقَدُّمٌ واضِح!"],
    },
    "again": {
        "en": ["Good effort. Let's go over these ayat once more.", "Every try brings reward. Listen again, and then recite.", "Well tried! A little more practice, insha Allah."],
        "ur": ["اچھی کوشش ہے۔ آئیے، یہ آیات ایک بار پھر پڑھتے ہیں۔", "ہر کوشش پر اجر ہے۔ دوبارہ سنیں، پھر پڑھیں۔", "اچھی کوشش! تھوڑی سی اور مشق، ان شاء اللہ۔"],
        "ar": ["مُحاوَلَةٌ جَيِّدَة. هَيّا نُراجِعُ هٰذِهِ الآياتِ مَرَّةً أُخْرى.", "في كُلِّ مُحاوَلَةٍ أَجْر. نَسْتَمِعُ مَرَّةً أُخْرى، ثُمَّ نَقْرَأ.", "مُحاوَلَةٌ طَيِّبَة! قَليلٌ مِنَ التَّدْريب، إنْ شاءَ الله."],
    },
    "hints": {
        "en": ["Good start. Listen a few more times, and then try again.", "It is coming along. A few more repeats will make it firm.", "Well done for going on. Next time with fewer hints, insha Allah."],
        "ur": ["اچھی شروعات ہے۔ چند بار اور سنیں، پھر کوشش کریں۔", "یاد ہو رہا ہے۔ چند بار اور دہرانے سے پکا ہو جائے گا۔", "شاباش، ہمت نہیں ہاری۔ اگلی بار کم اشاروں کے ساتھ، ان شاء اللہ۔"],
        "ar": ["بِدايَةٌ جَيِّدَة. نَسْتَمِعُ مَرّاتٍ أُخْرى، ثُمَّ نُحاوِل.", "الحِفْظُ يَتَقَدَّم، وبِالتَّكْرارِ يَثْبُت.", "جُهْدٌ طَيِّب. في المَرَّةِ القادِمَةِ بِتَلْميحاتٍ أَقَلّ، إنْ شاءَ الله."],
    },
    "streak": {
        "en": ["You came back again today, masha Allah!", "Another day of practice! Allah loves deeds that are kept up.", "Day after day, masha Allah. Keep it up!"],
        "ur": ["ماشاءاللہ، آج پھر سبق پڑھا!", "ایک اور دن کی مشق! اللہ کو وہ عمل پسند ہے جو ہمیشہ کیا جائے۔", "ماشاءاللہ، روز بہ روز۔ اسی طرح جاری رکھیں!"],
        "ar": ["ما شاءَ اللهُ، عَوْدَةٌ جَديدَةٌ اليَوْم!", "يَوْمٌ آخَرُ مِنَ التَّدْريب! أَحَبُّ الأَعْمالِ إلى اللهِ أَدْوَمُها.", "يَوْماً بَعْدَ يَوْم، ما شاءَ الله!"],
    },
    "early": {
        "en": ["That's fine. Carry on whenever you are ready.", "A good place to rest. Come back soon, insha Allah.", "No hurry. We can go on from here later."],
        "ur": ["کوئی بات نہیں۔ جب چاہیں، دوبارہ شروع کریں۔", "تھوڑا آرام کر لیں۔ پھر ملتے ہیں، ان شاء اللہ۔", "کوئی جلدی نہیں۔ باقی بعد میں پڑھ لیں گے۔"],
        "ar": ["لا بَأْس. نُكْمِلُ في أَيِّ وَقْت.", "اِسْتِراحَةٌ طَيِّبَة، وإلى لِقاءٍ قَريب، إنْ شاءَ الله.", "لا داعِيَ لِلعَجَلَة. نُكْمِلُ لاحِقاً."],
    },
}


async def make(name, text, voice, rate, gate):
    async with gate:
        for attempt in range(4):
            try:
                await asyncio.wait_for(edge_tts.Communicate(text, voice, rate=rate).save(str(OUT / name)), 20)
                return
            except Exception:
                if attempt == 3:
                    raise
                await asyncio.sleep(1 + attempt)


async def main():
    OUT.mkdir(parents=True, exist_ok=True)
    made = json.loads(KEPT.read_text()) if KEPT.exists() and "--all" not in sys.argv else {}
    wanted = {}
    for kind, languages in LINES.items():
        for language, lines in languages.items():
            assert len(lines) == 3, (kind, language)
            for number, text in enumerate(lines, 1):
                for who in ("man", "woman"):
                    wanted[f"{kind}-{number}-{language}-{who}.mp3"] = [text, VOICES[language][who], VOICES[language]["rate"]]
    for file in OUT.glob("*.mp3"):
        if file.name not in wanted:
            file.unlink()
    gate = asyncio.Semaphore(8)
    todo = [n for n, what in wanted.items() if made.get(n) != what or not (OUT / n).exists() or (OUT / n).stat().st_size < 2000]
    results = await asyncio.gather(*(make(n, *wanted[n], gate) for n in todo), return_exceptions=True)
    failed = [n for n, result in zip(todo, results) if isinstance(result, Exception)]
    KEPT.write_text(json.dumps({n: w for n, w in wanted.items() if n not in failed}, ensure_ascii=False, indent=1) + "\n")
    size = sum(f.stat().st_size for f in OUT.glob("*.mp3"))
    print(f"{len(todo) - len(failed)} clips made of {len(wanted)}. {size / 1e6:.1f} MB")
    if failed:
        sys.exit("Failed, run again: " + ", ".join(failed))


asyncio.run(main())
