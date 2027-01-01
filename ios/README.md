# Daura for iPhone

Native SwiftUI app for Daura-e-Ilmiyah Shariyah. The Android app is in [`android-native/`](../android-native/PLAN.md).

- Bundle id: `com.mujassir.daura`
- API: `https://duare-shariye.fly.dev`
- Qur'an text: `https://api.quran.com/api/v4`
- Prayer times: Umm al-Qura, calculated on the phone
- Ask AI: ask by text or voice, and the app opens the ayah, hadith, dua or lesson. The AI only names the place; every word shown is the app's own. For hadith it gives words, the device searches its six books with them, and the AI chooses among what was found; only sahih and hasan are suggested. The service is in [`../search`](https://github.com/mouzam-dev/LearningManagementSystem/blob/main/search/README.md). A child's profile searches by words on the device instead
- Search on iPhone (`AskPhoneView.swift`): it opens ready to type, and holding the mic asks by voice (`AskListener.swift`). In Auto, English, Urdu and Arabic recognisers hear the same sound and the surest is used. Apple writes spoken Urdu in Latin letters; `AskRomanUrdu.swift` writes it in Urdu, with words from the app's lessons (`python3 tools/roman_urdu.py` makes the list again). The iPad keeps `AskView.swift`
- Noorani Qaida voices: bundled with the app, so letters play without a network connection

Open `ios/Daura.xcodeproj` in Xcode, or regenerate it:

```bash
cd ios && xcodegen generate
```

## iPad

The same app runs on iPad with its own layout; the iPhone's screens are unchanged.

- A sidebar lists every part of Daura (Today, the Qur'an, Learn, Prayer, Settings), with the chosen part beside it (`PadViews.swift`).
- Today sets its widgets two to a row, in the order chosen in Customize Today. The surahs are a grid of cards, and Prayer puts the times beside the tracker and prayer tools.
- In landscape the mushafs open as a book: two pages side by side, the odd page on the right, turned a spread at a time.
- Lists and reading screens keep to a readable column (`ReadableWidth` and `ReadableBar` in `Theme.swift`).
- iPad turns every way and runs in Split View, Slide Over and Stage Manager. A narrow window gets the iPhone's tabs.

## Family

Settings → Account Setup (issues #15 and #33) is the one place for people: who uses Daura, where each child
practises (this device or their own), the parents and the account. A device shared by a parent and the children needs
no account. Signing in lets a parent's device and the children's share lessons and results through the
family service in [`family/`](https://github.com/mouzam-dev/LearningManagementSystem/blob/main/family/README.md). The app stays fully usable without it, and the sign-in part of the screen is
only there when the build has `FAMILY_API_URL` set in `project.yml`.

- **A parent** signs in (Apple, Google or an emailed code: `FamilySignIn.swift`), agrees to what is kept, and adds
  children as before. "Their Own Device" on a child's page shows a QR code and a short code for one child (`FamilyViews.swift`).
- **A child's device** scans or types the code and becomes that child's: no email, no password. It shows only that
  child, and planning, changing and deleting are hidden (`.parentOnly()`, and the stores refuse them too).
- **Sync** (`FamilySync.swift`, `FamilyStores.swift`): the lesson stores stay the one place lessons and results
  are kept. Every save tells the sync, which sends what changed and takes in what changed elsewhere; it works
  offline and sends later. A parent sees who practised today, scores, missed items and streaks, and is alerted
  when a lesson is finished (`FamilyApp.swift`).
- **Recordings** leave a child's device only if a parent turns on "Sync Voice Recording"; camera clips only with "Sync Video Recording",
  as small copies (`FamilyClip.swift`), over Wi-Fi, kept on the server for 30 days.
- Signing out, disconnecting a device or deleting the family's data never deletes what is on a device.

To turn it on: set `FAMILY_API_URL` (and `GOOGLE_CLIENT_ID` if Google is offered) in `project.yml`, run
`xcodegen generate`, and give the app id the Sign in with Apple and Push Notifications capabilities.

## Profiles on one device

Settings → Account Setup → Share With My Children (issue #33) is for a parent and children sharing one device. Off by default; no
account and no server.

- **`Profiles.swift`** is the one source for who is using the app: Myself, a child, or nobody yet (the profile
  screen). The app starts in Myself, on Today; with the lock on it starts on the profile screen. A child's profile stays while the app is in the background; a locked Myself closes after a minute there.
- **A child's profile is the view of a connected child's device.** `Family.isChildDevice` and `Family.canPlan` are
  true and false for both, so `.parentOnly()` and the stores' own checks cover it. `Family.isPairedDevice` means
  only a device connected with a code, which never has profiles.
- **A child sees only the places a parent chose for them** (`ChildStore.places`): in Learn, Today, the iPad sidebar and
  the reader's menu. Duas, Hadith, Learn Salah and Self Tazkiyah are not in a child's Learn, Duas and Learn Salah only among Today's shortcuts. Opening a child's profile lands on Learn, and Myself on Today.
- **`ChildStore.children` is what is shown; `ChildStore.all` is what is kept.** Anything that must not lose a child
  when a profile is open reads `all`. The sync above all: a child it does not see counts as deleted for the family.
- **The lock is off until a parent turns on "Use Face ID"** (`Profiles.isLocked`). Without it anyone opens any profile,
  and Myself does not close by itself. With it, Myself opens with Face ID or Touch ID, checked by iOS; where that does
  not work, iOS offers the device's passcode, so a parent is never locked out. There is no PIN of the app's own.
- **Locked settings** (Account Setup, Lesson Setup, Recitation Checking) open from a child's profile after the
  same check, for one visit. The screens are in `ProfileViews.swift`.
- A child whose own device is connected is not on the profile screen. With every child elsewhere there is no lock.
- It is a convenience, not security: a child can still delete the app.

## Supporting language

Settings → Supporting Language (`SupportSettings`): English, which it starts with, or Urdu. With Urdu the sections of Learn have
their Urdu names beside the English ones, also on Today and in the iPad sidebar. The Qur'an card on Today then names the surah in Urdu, and the verse of the day, there and in its widget, has Muhammad Junagarhi's translation instead of the English one. Choosing one also sets the translations of Learn Salah, Duas and Hadith; each can
then be changed in its own menu. On the first start with this setting, both go to English, whatever was chosen in them before.
The first time someone chooses Urdu in either while the app is in English, it asks whether to change the setting and opens Settings (`SupportOffer`). Learn Arabic and the Qur'an keep their own settings. A new language needs its names in that file and its
text in Learn Salah, Duas and Hadith.

## What's New

`NewsSplash.swift` covers the app once after an update: the logo, at most five new things and Continue, without scrolling, in the light or dark
theme. Not for a new install or a child, and it waits until Reading Mode is closed when the app reopened there. **For each release** change
`News.version` and `News.items`, and add a section to `WhatsNewView`. While the version is not the app's, nothing is shown.

## Reading Mode

`ReadingMode.swift`: the ayat, or the pages of a mushaf, move up by themselves on the full screen, with only the speed to
set (1 to 10, about 4 to 45 lines a minute). A tap stops and goes on. It opens from the button above the play button, on an iPad to the right of the player bar, and starts where the reader is. Closing it over the ayat goes to the Qur'an tab (`QuranTab`) and keeps the place; over a mushaf it goes back to the page in the middle of the screen.
Two fingers make it larger or smaller and the page waits for them: over the ayat they set the Arabic size of View Options (20 to 52) and the line at the
top stays there; a mushaf page grows up to three times around the fingers (`ReadingZoom`, not kept) and one finger moves it sideways.

**Highlight with mic** (`ReadingEar.swift`, off until switched on at the foot of Reading Mode) takes the place of the speed: the
speech checker listens, the word being read is marked, and the page follows it. Words tried again, or the ayah before, leave the mark where it is; it goes back after about ten words
read on from more than one ayah back (`ReadingHold.swift`). Nothing is judged or kept. It needs the
speech model (41 MB, downloaded once) and the microphone, and goes on through the surahs to the end of the Qur'an.

## Reading and listening

Each has a place of its own (`QuranResume`, `ListeningPlace`) and a card on Today: "Continue Reading" opens the last reader at once in Reading Mode, at the ayah reached last with its first word marked
(`QuranResume.verse`: the ayah the microphone heard last, or else the one at the top of the page); what plays is paused. Closing it goes to the Qur'an tab, or to the mushaf page.
With the microphone off, a long press in Reading Mode marks the words under the finger (`ReadingAyah.markedWords`), and `RingTick` comes up. An app that was closed in
Reading Mode opens there again (`ReadingAgain`), or with the microphone on at the ayah heard last, and listens. The first three
words are marked and blink three times. With the microphone off they stand in the middle of the screen (or as near as the page above allows), the page moves on from there
after the blinks, and the highlight goes away five seconds later. With it on they stand at 40%, in a darker green, and stay until the first word is heard.
"Continue Listening" goes on with the recitation where it stopped, and is the player while something plays. A page the reciter brings along is
not saved as read; once a finger moves it, it is. Before anything was played, listening starts at the reading place. The idle widget shows the
listening place, which is where its button goes on.

## Hifz in the car

"Hey Siri, Hifz in Daura" starts a drill without touching the phone: the reciter recites an ayah, then comes a silence to recite it from memory. Three
times, or as many as chosen, then the next ayah, and after the last one again from the first. It is written down in
[`04-nazra-hifz.md`](../android-native/docs/features/04-nazra-hifz.md#hifz-in-the-car).

- `HifzDrillPlan.swift` is the order and the length of the silences, without sound, and has the tests. `HifzDrill.swift` starts it with the surah and ayat
  of Hifz practice and keeps its place. `MushafAudio` plays it, the way it plays a translation after each ayah: the silence is a sound,
  `hifz-silence.m4a` (15 minutes, cut to length), because iOS suspends an app that plays nothing.
- `CarScene.swift` is CarPlay: the tabs Daura ("Hifz" and "Continue Recite"), Surahs and Parahs, then Now Playing. The car can start the app with nothing on the phone's screen. The scene and
  the entitlement `com.apple.developer.carplay-audio` are in `project.yml`.
- iOS takes ten App Shortcuts and a thousand phrases, and one with a surah in it counts 114 times. All ten are in use, so "I prayed" and "I prayed Asr" are one.
- `HifzDrillEar.swift` hears the listener's turns on the iPhone's microphone. The audio session's `videoRecording` mode is what keeps the sound in the car
  and takes the phone's microphone; Apple does not document it, so it needs trying in a real car. The microphone is open for the whole drill, because iOS
  lets no app open it in the background; what it hears while the reciter recites is thrown away. `HifzDrillLog.swift` keeps the words of each turn, and
  `HifzDrillView.swift` shows them and has the settings. Apple allows its own listening screen only in navigation and voice apps, so the microphone is Now
  Playing's picture.
- To try it: Xcode 27 has CarPlay only for a real iPhone on a cable (Device Hub, Device → CarPlay Simulator), not for simulators.

## View Options

In the ⋯ menu of a surah (`FlowingLines.swift`): Continuous or New Line (standard), the text size, the line height (1 to 5),
and, with New Line, the ayah number in the corner and the translation, both off until switched on.

## Sharing

Share on an ayah (the surah reader and the mushafs), the verse of the day, a hadith or a dua opens a preview of a picture card
(`SharePreview.swift`; the plan is [`docs/share-preview.md`](docs/share-preview.md)). It has the shape, the style, the background, the text and the translation
to choose, kept for the next time in `ShareLook`, and sends the picture or the text, saves it to Photos or copies it.
An ayah, a few in a row, or a dua from the Qur'an can also be a short video with a reciter's voice (`ShareVideo.swift`), made on the device.

- The words are made as large as fits the card. Where they would be too small to read, nothing is cut off: only the text can be shared.
- The styles are a full photo, a photo with a panel, a page over a photo, and plain. It starts with the full photo, and then with the one chosen last.
- The nine photos (`SharePhoto.swift`, `Resources/share-photos`) are from Pexels; `photos.json` has the photographer and the page of each, and
  `tools/share_photos.py` cuts them. The shade over a photo is worked out from what is behind the text. The user's own photo is a small copy on the device.
- The moving backgrounds of a video (`Resources/share-loops`) are drawn by our own code: `tools/share_loops.html` has the scenes and `tools/share_loops.mjs` makes the clips.
  One comes with the app; the others are fetched from `content.mujassir.com/share-loops/` when they are chosen (`ShareClips`).
- The reference and a hadith's grade are always on the card; the translator's name is not. The translation starts in the supporting language.
- An ayah in the Madinah font needs the King Fahd Complex's spelling (`FlowingVerse.hafs`), fetched with the surah. The other spelling shows wrong signs in it.

## Tajweed colours

Ayah by Ayah (the reader a surah opens in, `FlowingViews.swift`) can colour the letters a rule of tajweed falls on. It is off
until switched on in Settings › Qur'an › Tajweed Colours or in the reader's ⋯ menu (`TajweedColours.swift`). The settings also
have the colour profile, and an explanation of each colour. Touch
and hold an ayah for the rules in it.

The three colour profiles (`TajweedProfile`) colour the same twelve rules, listed in the same order: Tarteel (the default; Tarteel publishes its colours by name, so the shades are ours), Mushaf (Quran.com's published
tajweed colours; heavy letters are our addition) and Qamar (red, pink, blue and green are read from the pages of Qamar Apps'
16-line Qur'an; madd in purples, idgham without ghunnah and silent letters are our addition).

The explanations of tajweed, here and in Recitation Checking, the help on a word and the practice reports, are in English or
Urdu (`TajweedUrdu.swift`), as chosen in Settings › Supporting Language. The names of the rules are in Arabic in both.

- `python3 tools/tajweed.py` makes `Resources/tajweed.json` and prints its checks. It reads the rules from the Madinah
  spelling, carries them to the Indo-Pak one letter by letter, and compares every word with `recite-sounds`.
- Only the Indo-Pak and Madinah fonts are coloured: in the others a word changes shape when one letter has its own colour.
  Madinah then uses its ordinary font, as the page fonts draw a word in one piece.
- An ayah is taken as read in one breath. About 25 Indo-Pak words, such as اُنْثٰی, are partly one sign in the font and stay plain there.
- Heavy letters (tafkhim) may share a letter with another rule, whose colour is then drawn over theirs.
- A tajweed teacher has not checked the colours yet.

## Learn Salah

Learn → Learn Salah (`SalahViews.swift`): the book's chapters, each in short lessons, in the look of Learn Arabic, with the
lessons read and where to go on. `SalahBook.plan` says where each lesson starts: one is about a page of an 11-inch iPad.
A swipe or the buttons turn to the next and previous lesson, also across chapters. The menu of every screen sets the language of the explanations (English, Roman Urdu or Urdu), pronunciation, pictures
and footnotes. The book is `Resources/salah.json`, the website's file, in Urdu and Roman Urdu. The English is the app's own:
edit `tools/salah-english/*.txt` and run `python3 tools/salah_english.py`, which writes `Resources/salah-en.json`.

## Daura Live Quiz

The last card in Learn Salah: a live quiz on the book, the same questions for everyone at the same moment. The server (`web-admin/`, with the
contract in its `API.md` and what was decided in `DECISIONS.md`) keeps the time and the score. Its address is `QUIZ_API_URL` in `project.yml`; empty hides the quiz. A debug
build takes another one as a launch argument: `-quiz.api http://localhost:8791`.

- **`QuizCore.swift`** is the contract, the server's time (`QuizClock`), the card at each moment (`QuizMoment`) and the plan of the reminders, without screens.
  **`QuizLive.swift`** has a round as the server tells it (`QuizPlay`) and the connection, which comes back by itself with the round's key. **`QuizStore.swift`** is
  what this device knows. The token and the keys are in the Keychain.
- **Everything opens in one cover** (`QuizScreen`), from the card, a reminder or `daura://quiz`, and starts with what the moment calls for.
- **The right answers and the points** are not on the device before the results. The order of the options is worked out from the device, the round and the question, so it stays the same.
- **Reminders** are chosen for each quiz, kept for the two soonest, and follow the server's `me.rounds`: moved with a quiz and gone with it. iOS keeps 64 waiting notifications: `SalahAlertPlan.most` leaves room for these.
- **Enrolled with a name only** (`QuizStore.named`) is known to this device alone. `QuizChooseView.parts` puts it first on the page, and `QuizNameOnlyCard` can delete it (`deleteNameOnly`)
  or only its reminders (`stopReminders`). The service is not told.
- **The quiz language** is the quiz's own choice, of those allowed in the round; until one is made, Learn Salah's (`QuizLanguages.pick`).
- **A quiz can be on any date**, and often none is planned. Never write a fixed weekday or "every week".
- **Not for children**: `QuizStore.isAllowed`.
- **Tests**: `DauraTests`, run with Cmd-U or `xcodebuild test -scheme Daura`.

## Learn Arabic

Learn → Learn Arabic (issue #62): the website's four-book course with dialogues, words, quizzes and unit tests. Myself only
for now: a child's profile and a connected child's device do not show it (`ArabicStore.isShown`), and nothing of it is synced.

- **The course is in the app**, in `Resources/arabic`, written by `python3 ios/tools/arabic_course.py` from the website's
  course files, which it only reads. Do not edit the JSON by hand; run the script again after the website's course changes.
- **`ArabicCourse.swift`** is the course, scores and progress (Foundation only), **`ArabicAudio.swift`** the store, downloads and
  player, **`ArabicViews.swift`** the screens. Progress is in `arabic-progress.json` on the device.
- **Where a line's sound comes from**: a marked Qur'an line from the chosen reciter (`tools/arabic-quran.json` says which words),
  never a computer voice; else the website's clip; else ours at `audio.mujassir.com/arabic` (`tools/arabic-clips.json`); else the
  device's own Arabic voice. When new clips are uploaded, add them to `arabic-clips.json` and run the script.
- **Practice** (`ArabicPractice.swift`): a dialogue said out loud, alone or with a partner. A dialogue is shared out between its
  male and female parts, which `SPEAKERS` in the script sets for every speaker, or between its speakers by name if all are men or
  all women (`ArabicSide.both`). With three or more, one person can take any of them, and two partners have some each, so that they
  answer each other as often as possible. A text with one speaker is for one person. Its sheet, the menus and Options share two
  settings: the pronunciation, and the translation (`ArabicLanguage`), which is English, Roman Urdu or Urdu: the supporting language until another is chosen. `ReciteEngine/LineTurn.swift`
  notices when a line has been said, by the voice and, if the speech checker is on the device, by the words. The microphone stays on
  between lines, as starting it loses the first word. While it is said, the word to say is lit and the ones before it take their
  colour. `ReciteEngine/Talk.swift` compares what it heard with how
  the words should sound and colours them. A line with a red word is played and said again, at most twice more ("Repeat Red Words", on at first); then practice goes on. The end has a report (`ArabicReport.swift`) to share as a PDF, a sound file or a video, made on the device; the learner's voice is kept in memory for it until the practice is closed. A word to work on is tapped to hear it cut from the line's clip (a word of the Qur'an: read by a reciter), and then from the learner's voice. The limits and how they were
  measured are in that file. Face to Face uses the phone's bottom
  and top microphones in turn. The simulator has a made-up voice.
- **Sharing** (`ArabicPlace.link`): a lesson's menu sends `https://mujassir.com/daura-ilmiyah/arabic/?lesson=b1u01-1`, which opens its dialogue in
  Myself. The app needs the Associated Domains capability, and the website's `apple-app-site-association` must name it.
- **Urdu script** is ours, in `tools/arabic-urdu`, one file for a unit: the Roman Urdu text and the same in Urdu letters, where `{1}`
  is the first Arabic word of the Roman text. The script says how many are missing; the app shows Roman Urdu for those.
- Clips are kept after the first play. A unit can be downloaded for use offline. Nothing is locked; 60% finishes a lesson.

## Voice feedback

A few kind words are spoken when a practice, lesson or quiz ends in Qaida, Nazra, Hifz or Learn Arabic (`Praise.swift`). On at first; Settings → Learning → Voice Feedback
turns it off and has the language and the voice (a man's or a woman's), as buttons that play a sample. The language follows the supporting language until another is chosen.

- **The clips** are `Resources/praise`: nine kinds, three ways of saying each, in English, Urdu and Arabic, by a man and a woman. After a change
  to their words in `tools/praise_voices.py` run `python3 ios/tools/praise_voices.py` (`pip3 install edge-tts`), which makes only what changed.
  Android takes the same clips. They are computer voices, and no native speaker has checked the Urdu and Arabic yet.
- **What is said** is decided in `Praise.kind`: all correct first, then better than the time before, then the score. `Praise.kt` has the same rules.
- **Where**: some lines speak of ayat, reciting or each word. `Praise.Place` says which are used in Qaida and Learn Arabic. The coach on the Qaida pages ("Very nice.") is apart from it, in English only.
- **When it is quiet**: over a recitation or an open microphone, with the silent switch on, and for an old report. The speaker button on a new
  report says it again.

## Duas

Learn → Duas (`LearnDua.swift`), in the look of Learn Salah: 109 duas in sets (54 from the Qur’an), each on a page with its sound, its meaning in English, Roman Urdu or Urdu,
and a "Reference" (سند, in Urdu). Turning to the next one marks a dua as read. A child's profile and
device keep the earlier list (`DuasView`, `duas.json`) for now. Its menu turns the pronunciation off: the same choice as here, but on at first.

- **The text** is `tools/duas/duas.json`. Edit it there and run `python3 ios/tools/duas.py`, which checks it and writes
  `Resources/learn-duas.json`. The Qur'an's words are never typed: `quran` says which, and the script takes them from the app's Qur'an.
- **A teacher has not checked the Arabic, meanings and grades yet.** They must before a release.
- **Sound**: a reciter for the Qur'an. The others are clips in the voices of Learn Arabic's dialogues, Hamdan or Fatima, which come
  with the app: after a change to their words run `python3 ios/tools/dua_voices.py` (`pip3 install edge-tts`), which makes those of Hadith too. They are computer voices:
  a teacher has not listened to them, and permission to use them in a released app is still open.

## Hadith

Learn → Hadith: the screens of Duas (`LearnDua.swift`) with another book, `LearnBook.hadith`. 100 short hadith in 16 sets, 81 of them from Bukhari and Muslim,
each with its sound, meaning, who told it, its book and number, and its grade. Only sahih and hasan ones; in a set the strongest come first.
Not for a child yet. It has its own options and its own places read (`hadith.*`).
The Qur'an card on top can be closed, and comes back after five days.

- **The text** is `tools/hadith/hadith.txt`. Edit it there and run `python3 ios/tools/hadith.py`, which checks it and writes `Resources/learn-hadith.json`.
  The Arabic is never typed: the script takes it, with its grade, from `tools/hadith/source.json`, the hadith as our server has them (from Sunnah.com). To add
  one, first `python3 ios/tools/hadith.py --add bukhari/2/39` (collection, book, number).
- A page may show a part of a longer hadith. Our server does not keep who graded one of Tirmidhi or Abu Dawud, so the page names Sunnah.com.

**Books**, the second tab, shows each book as its cover, three across on an iPhone and six on a wide iPad. The covers are pictures in `Assets.xcassets/HadithBooks`, named by the book's `slug`: green leather for the six of Sihah Sitta, brown for the eight after them. The six are Bukhari, Muslim, Nasa'i, Abu Dawud, Tirmidhi and Ibn Majah, complete, in Arabic, English and Urdu (`HadithBooks.swift`, `HadithBookViews.swift`).
Hadith opens at Day to Day every time.

- **The file** with all six is not in the app. It is downloaded once from `audio.mujassir.com/hadith/`, in the background when Hadith is opened (not in Low Data Mode:
  then when the tab is opened), and checked by its SHA-256.
- **The search** has an index of the words, made on the device after the download. It can be interrupted and goes on where it stopped. The books can be read meanwhile.
- **To make the file again:** `python3 ios/tools/hadith_books.py FOLDER --fetch`. Then `python3 ios/tools/hadith_urdu.py FOLDER --fetch`
  for the Urdu that is missing, and `hadith_books.py FOLDER` once more. It prints the size and the checksum. Count `VERSION` up, upload the file under its
  new name, and change `version`, `checksum` and `megabytes` in `HadithLibrary`, here and on Android.
- **Urdu** is missing for 210 of the 34,178. 2,637 are from islamicurdubooks.com, each matched by its Arabic; what did not fit was left out, and so was Urdu beside the
  wrong hadith. The page then says so and shows the English.
- **More books** (7 to 14: Riyad as-Salihin, Bulugh al-Maram, Forty Hadith, Al-Adab al-Mufrad, Mishkat, Muwatta Malik, Shama'il, Hisn al-Muslim) are each a small file of
  their own in `content.mujassir.com/hadith/`, downloaded when the book is first opened, checked by its SHA-256, and given an index of its own for the search.
  `python3 ios/tools/hadith_more.py FOLDER --fetch` makes them and prints the lines for `HadithBook.more`. After a change count its `VERSION` up and upload
  under the new names. Hadith without a grade say "Not graded". Mishkat lacks chapters 25 and 26, which our server does not have. In Bulugh al-Maram the
  other versions of a hadith, which are apart at Sunnah.com, are put with it, and the notes of an editor left out; some numbers are still there twice, and the
  search opens the first. Hisn al-Muslim has a chapter for each occasion. Ask AI suggests only from the six.
- **`content.mujassir.com`** is the Cloudflare R2 bucket `daura-content`, with a folder for each kind of content. What was on `audio.mujassir.com` before it
  stays there: installed apps download it from there.
- **Grades:** for Bukhari and Muslim that of the book; for the others Al-Albani's first, with the rest behind a tap.
- To try another file in a debug build, set the default `hadith.source` to its address.
- **The meanings, titles and pronunciation are our own. A scholar has not checked them, nor the clips.** They must before a release.

## Self Tazkiyah

Learn → Self Tazkiyah (`TazkiyahViews.swift`): private self-review. What a person writes is one file on the phone, outside the backup and
the family sync. The texts are `Resources/tazkiyah.json`, shared with Android, and show a draft note until a scholar has approved them.
What it does, its rules and what a scholar must check: `../android-native/docs/features/08-self-tazkiyah.md`.

## Noorani Qaida lessons

A parent makes lessons inside the Qaida (the checklist button), on the same iPhone or iPad. No account or server.

- A lesson runs from a page and letter or line to another, with how many times each item plays (1–3), tries per item (1–3), a minimum score, an optional child's name and the speed (`QaidaLessons.swift`).
- Practice plays each item, listens, and checks the try on the device with the speech checker (`QaidaLessonRunner.swift`). Green scores 1, brown ½, red or skipped 0; the lesson's score is the average. Reaching the minimum passes it, with 1–3 stars. "Practise the missed ones" runs the red and brown items again.
- Every attempt is kept with its date, score, time and the result of each item. The child's best try at each item is kept in Application Support, outside backups, and can be deleted.
- The report (`QaidaLessonReport.swift`) is an image when it fits on one page and a PDF when longer, like the Nazra and Hifz reports. The audio is the child's tries in order, or teacher then child, as one file.
- Titles and lines of 30 seconds or more are left out of lessons: the checker cannot compare them. Checking was measured on adult voices, so keep a child's minimum around 60–70%.
