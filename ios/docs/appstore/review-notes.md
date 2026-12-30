# App Review notes: Daura 1.0

> **For the version that adds Family** (issue #15), replace "Daura has no accounts, no user-generated content and no paid content" in section 1 with the block under "Family" at the end of this file, and give the reviewer a way to sign in.

Paste the block below into App Store Connect → version page → App Review Information → Notes. It is plain text and under 4,000 characters.

```
1. SCREEN RECORDING
Attached: recorded on a physical iPhone. It starts on the Home Screen, opens Daura and shows Today, Learn, Prayer and the Qur'an tab; Al-Fatihah with a translation while a reciter plays, and the translation picker; a Nazra Quran lesson where the app plays an ayah, listens through the microphone while the user recites it, and shows the report; and Practice Hifz, where the words appear as they are recited from memory, then the report. Daura has no accounts, no user-generated content and no paid content.

2. PURPOSE AND TARGET AUDIENCE
Daura is a free Qur'an learning app for Muslim students of any age and their teachers. It helps a learner go from the Arabic alphabet (Noorani Qaida) to reading the Qur'an correctly (Nazra) and memorising it (Hifz), and gives daily prayer times and the Qibla.

3. SETUP AND MAIN FEATURES
No login is needed and there is nothing to set up.
a) Today: next prayer, prayer tracker, verse of the day, shortcuts. Allow location for prayer times (or deny: Daura then shows a message and a Try Again button).
b) Qur'an tab: tap a surah to read it with a translation; tap Play to hear a reciter. Audio keeps playing in the background. "15-Line", "16-Line" and "Madinah Mushaf" open page-by-page mushafs.
c) Learn tab → Noorani Qaida: tap any letter or line to hear it. Checklist button → Lessons: make one, Start; each letter plays and is checked on the device. Recordings stay local.
d) Learn tab → Nazra Quran: tap "Download (41 MB)" once (the speech model), then Start. The app plays an ayah, then listens while you recite it, and marks each word correct, to improve or missed. Any recitation of Al-Fatihah played near the device works. A report appears at the end.
e) Learn tab → Practice Hifz: tap Start, recite from memory, tap Stop for the report.
f) Learn tab → Duas and Learn Salah: daily supplications and the prayer step by step.
g) Prayer tab: times, tracker, Qibla compass (needs a physical device) and an optional Salah alert at the salah time, at iqamah or at both (local notifications).
h) On iPad the same features are in a sidebar.

4. EXTERNAL SERVICES
No third-party SDKs, analytics, advertising, authentication or payment services. Network requests only download content:
- api.quran.com, api.qurancdn.com, audio.qurancdn.com, static.qurancdn.com, quran.com: Qur'an text, translations, recitations, word timings, reciter photos and the Madinah mushaf page fonts.
- everyayah.com and quranenc.com: ayah recordings and recorded translations.
- audio.mujassir.com (our own storage): Noorani Qaida audio and the speech model file (data only, verified by checksum).
- duare-shariye.fly.dev (our own server): Qur'an text search.
- itunes.apple.com: "Check for Updates" version lookup.
Recitation checking in Nazra Quran and Practice Hifz runs on the device with Core ML; audio is not uploaded. Recite-along in the Qaida uses Apple's Speech framework. Prayer times are calculated on the device (Core Location). Reminders use UserNotifications.

5. REGIONAL DIFFERENCES
None. The app works the same in every region. The interface is in English with Arabic and Urdu text.

6. REGULATED INDUSTRY / THIRD-PARTY MATERIAL
Not a regulated industry. Third-party material is credited in Settings → Terms of Service, under Sources and credits: Qur'an text and page layouts from the Quranic Universal Library and Quran.com (King Fahd Complex Madinah Mushaf), recitations and translations from Quran.com, EveryAyah.com and QuranEnc.com, Noorani Qaida pages by Qamar Apps (CC BY-SA 4.0), the KFGQPC Hafs font under its free licence, and the speech model HisnLabs Tajweed v2 (Apache 2.0). Daura is an independent app; it is not affiliated with any of these sources or with any school or organisation.

Permissions: Location (when in use) for prayer times and Qibla; Microphone and Speech Recognition for recitation practice; Notifications only if the Salah alert is turned on. No camera, photos, contacts or tracking.
Privacy policy: https://mujassir.com/daura-ilmiyah/privacy/
```

## Family (add when the build has it)

```
FAMILY (OPTIONAL ACCOUNT)
The app works fully without an account. Settings > Account Setup lets a parent sign in to share lessons with a child's device. Sign in with Apple is offered, with Google and an email code beside it.
- To review: sign in with Sign in with Apple, or with the email REVIEW-EMAIL (the 6-digit code for it is REVIEW-CODE).
- Parental consent: before anything about a child is sent, the parent reads what is kept and agrees.
- A child never signs in. On a second device choose Settings > Account Setup > This Is My Child's iPad and scan the code the parent's device shows under Account Setup > the child > Their Own Device.
- Account deletion (5.1.1(v)): Settings > Account Setup > Account and Data > Delete My Account. "Delete My Family's Data" removes everything kept for the children.
- Voice recordings are sent only if the parent turns on "Sync Voice Recording", and camera clips only with "Sync Video Recording". Both are off by default. Clips are deleted from the server after 30 days.
- Notifications: a parent is alerted when a child finishes a lesson, and gets a weekly summary. Both can be turned off under Account Setup > Alerts and Recordings.
- Camera: scans the connection code, and films the child in a lesson or quiz when the parent turns that on.
```

A fixed review code needs a reviewer account on the service; set one up before submitting, or give Sign in with Apple as the way in.


## Version 1.1.10 (as submitted on 30 December 2026)

This is the text in App Store Connect for 1.1.10 (20), 3998 characters of the 4,000 allowed. It replaces the 1.0 block above, which is kept only for its history. For the next version, change the "NEW IN" part and keep the rest true to the code. The text for 1.1.9 is in this file's git history.

```
NEW IN 1.1.10
- Tasbeeh (Today card, and Prayer > Tasbeeh): ticks in place of the counter of 1.1.9. One tick after each daily prayer, once its time has come in, and one for each once-a-day dhikr. Ticks stay on the device.

FROM 1.1.9
- Self Tazkiyah (Learn > Self Tazkiyah): a private self-review with ayat and hadith. What a person writes stays on the device and is never sent. Optional Face ID lock and an optional local reminder. Its pages carry a note that a scholar's review of the texts is still under way. Child profiles do not see it.
- Scan a Page (Qur'an tab > Scan a Page): the camera reads Arabic text on the device with VisionKit and opens the matching ayah. No picture is kept. Needs a physical device. "Find Ayah" in the share sheet does it for shared text.
- Siri, Spotlight and Shortcuts (App Intents): prayer times, mark a prayer, play or open a surah, verse and hadith of the day.
- Daura Live Quiz: "Try a demo" (Learn > Daura Live Quiz) works at any time. A live quiz only runs at its scheduled time.

DAURA LIVE QUIZ
A free quiz on Learn Salah that everyone plays at the same time. A player can enroll with a name only (sent to us with a random ID of the app, and deleted 30 days after the quiz), or, to be considered for the prize round, with a name and an email and the code we send there; our team approves players. Winners are decided by score, not chance. Entry is free and nothing can be bought. We run the quiz and give the prizes; Apple is not a sponsor or involved. An enrollment can be deleted in the quiz. The quiz keeps name, email, answers and a device id.

ASK AI
Type or speak a question, e.g. "dua for travelling". Before the first question a sheet explains that it goes through our Cloudflare service to Claude (Anthropic) and asks Allow or Search Without AI. The AI only finds places in the app and writes no answers. Questions are not stored by us. A child's profile or device never uses the AI.

OPTIONAL FAMILY ACCOUNT
The app works fully without an account.
- To review: Settings > Account Setup > Sign In > Sign in with Apple (or Google). Any Apple Account works; no demo account is needed.
- Before anything about a child is sent, the parent reads what is kept and must agree.
- Add Child, then plan lessons under Learn. Profiles on one device need no account: Account Setup > Share With My Children.
- Deletion: Account Setup > Account and Data > Delete My Account, or Delete My Family's Data.
- Voice recordings and camera clips are sent only if the parent turns on Sync Voice Recording / Sync Video Recording. Both are off by default; clips are deleted from the server after 30 days.
- Camera: films the child in a quiz or a Qaida lesson when the parent turns that on, scans the connection code, and reads a page in Scan a Page.

1. PURPOSE AND AUDIENCE
A free Qur'an learning app for Muslim students of any age, their parents and teachers. No ads or purchases.

2. MAIN FEATURES
a) Today: next prayer, tracker, verse of the day; Prayer has times, Qibla (physical device) and optional reminders.
b) Qur'an tab: read with translation; Play for a reciter (background audio); page-by-page mushafs.
c) Learn > Noorani Qaida: tap a letter to hear it.
d) Learn > Nazra Quran: tap "Download (41 MB)" once (speech model), then Start. It plays an ayah, listens while you recite and marks each word.

3. EXTERNAL SERVICES
No third-party SDKs, analytics, ads or payments.
- daura-search.mujassir.com (ours, Cloudflare): Ask AI, using Anthropic's Claude.
- daura-family.mujassir.com, daura-quiz.mujassir.com (ours, Cloudflare): family account, live quiz.
- Sign in with Apple; Google sign-in in a web session.
- api.quran.com, api.qurancdn.com, audio.qurancdn.com, static.qurancdn.com, quran.com, everyayah.com, quranenc.com: Qur'an text, translations, audio, fonts.
- audio.mujassir.com, content.mujassir.com (ours): lesson audio, hadith text, speech model (data only).
- duare-shariye.fly.dev (ours): Qur'an search.
- itunes.apple.com: Check for Updates.

Privacy policy: https://mujassir.com/daura-ilmiyah/privacy/
```
