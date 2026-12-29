# 08 Self Tazkiyah

A private place to look at oneself, repent and build good habits
([issue 59](https://github.com/mujassir/daura-ilmiyah/issues/59)). Built on both apps at the same time.

| | iPhone and iPad | Android |
|---|---|---|
| Texts and evidence | `ios/Daura/Resources/tazkiyah.json` | the same file |
| Rules and what is kept | `Tazkiyah.swift` | `TazkiyahBook.kt`, `TazkiyahRecord.kt` |
| File, lock, reminder | `TazkiyahStore.swift` | `TazkiyahStore.kt`, `ReviewReminders.kt` |
| Screens | `TazkiyahViews.swift` | `Parts.kt`, `Evidence.kt`, `Screens.kt`, `PlanScreens.kt` |
| Tests | `TazkiyahTests.swift` | `TazkiyahTest.kt`, `ScreensTest.kt` |

It opens from Learn, and from the sidebar on a tablet. A child's profile or device does not have it.

## What it does

- **Learn about 40 practices** in ten categories, with a search in English, Urdu, Roman Urdu and Arabic. Each has its level, the
  catalogue's own classification, the ruling in short, what it does *not* mean, and its ayat and hadith.
- **Levels:** Creed, Major sin, Very serious, Prohibited, Blameworthy, Not a sin. Each is explained on a page of its own.
- **Look at yourself:** one question at a time. Applies to me, Unsure, Does not apply, Prefer not to answer. It goes on where it stopped.
- **A private plan** for what one works on: the steps of repentance, whether another person's right is involved, a note, a good
  habit instead, a day to look at it again, and "I kept away from it" or "I slipped" for each day.
- **Good deeds** to tick each day, and a **daily review** of four questions.

## Rules to keep

- **Only on the phone.** One file, left out of the backup (Android: `noBackupFilesDir`; iOS: excluded, with complete file
  protection). Not in the database the family syncs. Nothing is sent anywhere, except an export the person makes.
- **No verdict on a person.** Matters of creed, and what is not a sin, have nothing to tick. "Unsure" decides nothing.
- **No score,** and no comparison with others.
- **Suicide:** the page opens with where to get help, shows no level, and asks nothing.
- **Reminders** are off at first and only say "Time for your review." There is at most one regular and one for each review day. Android plans the next whenever one rings; iOS cannot while it is closed, so it keeps the three soonest review days waiting and plans them again when the app opens.
- **A file that cannot be read is never written over.** The person can try again or delete it.
- An entry's `id` is kept with what a person writes, so it never changes.

## Before a release: the texts

`"reviewed": false` in `tazkiyah.json` shows "Draft: these texts still wait for a scholar's review" on every page that has them.
Set it to `true` only after a scholar has approved them. To check first:

1. **TZ-024 (zina):** the catalogue names Sahih Muslim 1006, which is about charity. It was left out, and a fitting hadith is needed.
2. **TZ-003 (visiting graves):** the catalogue names Muslim 976a and quotes "they remind of death"; that wording may be in 976b.
3. **All hadith numbers.** They follow the catalogue. Those also in `learn-hadith.json` were compared with it: Bukhari 10, 33, 5984,
   6018, 6065, 6114 and Muslim 91, 2589. The others were not compared with a text.
4. **The Urdu and Roman Urdu,** which were translated from the English for this feature.
5. **The levels.** The catalogue gives a classification in words; which of the six levels it belongs to was decided here.

## Left out

The catalogue's plan also has accounts, a web version, a scholars' console and a server. The issue asks for the phone only, so they
are not here. The pages have no Arabic version; the evidence is in Arabic.
