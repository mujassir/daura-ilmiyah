# Share with a preview: ayat, hadith and duas

A plan. Steps 1, 2 and 5 of the order of work are built, for iPhone, iPad (`SharePreview.swift`, `SharePhoto.swift`, `ShareVideo.swift`), and Android phones and tablets
([On Android](#on-android)); the rest is not. It answers points 1 and 2 of [issue 31](https://github.com/mujassir/daura-ilmiyah/issues/31).

Before this, every Share button sent plain text straight to the iOS share sheet, and the mushafs had only Copy. With this
plan, Share opens a preview of a picture card, and the mushafs get Share too. Copy stays as it is: one tap, plain text.

## The preview

The card stays in view above its tabs: Background, Text and Layout, and for a video Audio too. The translation's options are at the top of Text.
Choices show on it at once and are remembered for the next share. Cancel, Picture, Video and the number of ayat are to the left of the card, which
leaves it the height of the screen. Share, Save to Photos and Share Text are at the bottom.

| Part | Choices | Starts as |
|---|---|---|
| Layout: shape | Vertical 9:16, horizontal 16:9, square, portrait 4:5 | Vertical |
| Layout: style | Full photo, photo and panel, framed page, plain (below) | Full photo |
| Background | A photo from the library below, a plain colour or pattern, or the user's own picture. For a video also a moving one | By the time of day (below) |
| Shade | How strong the layer between photo and text is, and blur | Just dark enough to read the text |
| Text size | One slider for the Arabic, one for the translation | Auto, to fit the card |
| Arabic font | The app's own list (`ArabicFont`) | The font chosen in the app |
| Text colour and side | White, cream or gold over a photo and on dark; dark, green or brown on light. Centred or to the side | The first, centred |
| Text position | Top, middle or bottom; on a panel above or below the photo | Top over a photo, below the photo of a panel, else the middle |
| Translation | On or off, language, and for ayat the translator | On, in the supporting language |
| Pronunciation | On or off, for duas | Off |

- **All choices are kept** for the next share. Only the photo goes with the time: shared again in the same part of the day, it is the one used last; at another
  time, and the first time, it is that time's: sunrise in the morning (from 5), the sea by day (from 11), sunset in the evening (from 16), the crescent at
  night (from 20). The plain style stays plain.
- **The first language** is the supporting one of Settings, for all that is shared. For an ayah it is the reader's own translation where that is in this
  language, or else the first one offered in it. Another choice is kept for the next share, until the supporting language is changed.
- **Translators** are for ayat only: the ones the app offers (`QuranTranslation.offered`), two each in English, Urdu and
  Tamil. One not on the device yet needs the internet. Hadith have English and, for most, Urdu; Learn Duas also has Roman Urdu.
- **Not on the card,** nor in Share Text: the app's name and the translator's. Both were in step 1, and were taken out.
- **Always on the card:** the reference, and a hadith's grade where there is one, with who gave it.
- **Never cut off:** text too long for one card goes over several numbered pictures (step 3), or is shared as text. Until then the
  preview says what would make room, and only Share Text stays on.

On an iPad the preview is a page of its own, with the buttons right beside the card. On its side the tabs are beside the card too; upright, there is room for more of the choices under it.

### The four styles

| Style | Look |
|---|---|
| A. Full photo | The photo fills the card. The text is over its upper part, with the shade behind it |
| B. Photo and panel | The photo above, the text on a plain panel below it; side by side in horizontal |
| C. Framed page | A white page with a gold line, over the photo. Has the dua's title, and its pronunciation when that is on |
| D. Plain | Green, cream or dark with a gold line, no photo |

- Every style can be chosen for an ayah, a hadith or a dua. The full photo comes the first time, and then the style chosen last, whichever of the three is shared.
- Choosing a photo while in D goes to A. Choosing a plain background goes to D.
- The shade is for A only, as the text of the others is not on the photo.

### Save to Photos

- **Save to Photos** adds the finished card to the library. iOS asks once for "add only" access, which does not let the
  app see any photo. It needs `NSPhotoLibraryAddUsageDescription` in `project.yml`.
- **To copy the card** on iPhone and iPad, there is Copy in the share sheet. Android has no copying of pictures there.

### Favourite styles

A heart keeps the whole look (layout, background, shade, fonts, sizes, colours, translation) under a name. Favourites
are a row at the top of the preview: one tap uses one, a long press renames or deletes it. They stay on the device.
A favourite made with the user's own picture keeps a small copy of it in the app's folder, deleted with the favourite.

### The user's own picture, and the wallpaper

iOS gives apps no way to read the device's wallpaper, with or without permission. The nearest is **Your Photo**, which
opens the system photo picker (`PhotosPicker`). It needs no permission: the app gets only the picture chosen. Someone whose
wallpaper is one of their own photos can pick it there. Apple's built-in wallpapers are not in the photo library, and we
do not copy them into the app: they are Apple's.

## The video

An ayah, or a dua from the Qur'an, can also be shared as a short video with the reciter's voice ([issue 34](https://github.com/mujassir/daura-ilmiyah/issues/34)).
**Picture | Video** is beside the card, for a whole ayah and for the 54 duas of Learn that are from the Qur'an. It always opens as a picture. Hadith, other duas and the verse of the day have no video.

- **The card is the picture's:** the same layout, style, background, fonts, sizes and translation. The one line more is the
  reciter's name, "Recited by …", which is not in Share Text.
- **Moving backgrounds:** fifteen clips of sky, birds, flowers and stars, under Moving in the Background tab and after the photos in All ([below](#the-moving-backgrounds)).
  One takes the photo's place on the card, in every style that has a photo. A picture has the photo that was chosen last.
- **On the card's lower edge:** Play and the length, which are not in the video. They are at the top where the words are at the bottom, and under the card where there is room.
- **The Audio tab** has the reciter, Translation Audio and the translator. The reciter is the app's until another is chosen here, which does not change the app's.
  It shows the reciter's photo and opens the readers' own list. The translator is chosen the same way.
- **Several ayat** follow each other, each on its own card: up to 10 of the surah, for as long as the whole video is a minute or less
  (`ShareVideoPlan`), with the translation where that is read aloud. Only those numbers can be chosen. One ayah is always allowed, however long, as long as its words fit on the card. No ayah is ever cut.
- **A dua** is one card, with its title, and only its own words are heard, as when it plays in Learn. A reciter whose times do not have its first or last word
  cannot be chosen for it: the preview says so. On 31 December 2026 that was 6 of the 648 pairs of a dua and a Quran.com reciter.
- **The word being recited** has the accent's colour, or the first text colour where the text has the accent already. Mark Each Word, in the Text
  tab, turns it off. A reciter without word times has none marked. Its letters are coloured, not the ground behind them, which would reach under the words beside it.
- **The recitation is as it was recorded:** one piece from the first ayah to the last, at its own speed and with nothing over it, and 0.3 seconds
  of quiet before it and 0.7 after. The pause the Muallim recording leaves for the student is left out after the last ayah.
- **Play** makes no video. It plays the reciter's recording, and the translation's where that is chosen, while the card shows the ayah and the word being said.
- **The length** of the video follows the reciter, the number of ayat and the translation's audio.
- **Translation Audio** is No at first. It reads the translation aloud after each ayah, with half a second of quiet on both sides, for the
  translations that have a recording (`TranslationVoice`): Saheeh International, Jalandhari and Omar Sharif. With Yes only these can be chosen in the Audio tab, and a translation without one is changed for one that has it, in its language if possible.
  While it is Yes, the translation cannot be turned off or changed in the Text tab. Duas have no such option.
  While it is read, all of it has the colour of the word being recited, as its recordings do not tell when each word is said. Mark Each Word turns off both.
- **Share and Save to Photos** make the video, once: it is kept until a choice changes. It can be stopped at any time, which leaves no file.
- **Made on the device** and sent nowhere: 15 pictures a second, or 24 with a moving background, H.264 and AAC, in an MP4 file.

| Shape | Pixels |
|---|---|
| Vertical | 720 × 1280 |
| Portrait | 720 × 900 |
| Square | 720 × 720 |
| Horizontal | 1280 × 720 |

**Fetching the recitation.** A surah that is not downloaded needs the internet. Its file can be more than a hundred megabytes, so only the part that is
needed is asked for (`RecitationCut`): at one bit rate the place of any moment in an MP3 is known. Where the bit rate changes, or the server
gives no parts, the whole surah is fetched, and deleted once the video is made. Checked on 31 December 2026 on recordings of the 12 reciters of
Quran.com: a part began within 50 milliseconds of where the whole file has it, and Ayat al-Kursi took 2 MB or less. The bit rate changed in 3 of the
84 recordings looked at; one is AbdulBaset's Murattal of Al-Baqarah, 137 MB, for which one ayah fetches all of it.

| | iPhone and iPad | Android |
|---|---|---|
| The part of the recording | `RecitationCut.swift` | `core/audio`, `RecitationCut.kt` |
| Hearing it in the preview | `ShareVideo.swift` (`ShareFilm`) | `core/audio`, `PassagePlayer.kt` |
| The times and the making | `ShareVideo.swift`, with `QaidaVideoWriter` | `core/share`, `ShareVideo.kt`, with `VideoMaker` |
| Tests | `ShareVideoTests` | `RecitationCutTest`, `RecitationPlayerTest`, `ShareVideoTest`, `ShareRulesTest` |

## The photo library

Real photos: nine in the first version, of sky and nature, with no people in them. Worship comes later. Each is chosen for a calm upper half, where the text goes in style A: in the middle it would cover the sun or the waterfall.
The vertical cuts leave out what is under a subject that is too high, so that it comes below the text.

| Group | Photos | When |
|---|---|---|
| Sky (4) | Sunrise, sunset, night with a crescent, clouds | First version |
| Nature (5) | Waterfall, mountains, sea, desert, forest | First version |
| Worship (7) | Hands raised in dua, one person in dua, one person in sujud, a row in salah, a masjid at dusk, the inside of a masjid, the Kaaba | Later |

### Photos with people (later, with Worship)

- From behind or in silhouette only. No face, also not from the side, in a reflection or in the crowd behind.
- Nobody recognisable by anything else: a name, a number, a tattoo, an unusual place.
- Modest dress, and a posture of salah that is correct. Someone with knowledge of salah looks at each one.
- No children, and no photo taken of worshippers who may not have known.
- A signed model release where a person is the subject, even from behind.

### Where they come from

Read on 26 December 2026 from each site's own page. This is not legal advice.

| Source | In an app | Credit | Watch for |
|---|---|---|---|
| Pexels | Allowed; its page names apps | Not required | Its page says nothing of releases |
| Unsplash | Allowed | Not required | The licence does not cover recognisable people, logos or artworks |
| Pixabay | Its summary allows free use and changes | Not required | Not on its own, unchanged; only the summary was read, and the full terms bind |
| iStock | Standard licence has limits for apps and templates | Not required for commercial use | An extended licence for each photo is likely needed; ask them in writing. Its non-editorial photos come with releases |

- **Sky and Nature:** Pexels first, then Unsplash.
- **Worship (later):** paid photos with releases, or a photographer of our own with a written agreement; still to be decided. Never "editorial use
  only". A masjid or an artwork in it may need permission of its own (a property release).
- **Only the finished card leaves the app.** No button saves or shares a background by itself, as most of these licences
  do not allow the plain photo to be passed on.
- **A record of each photo** in the repository: file, photographer, address, licence, date, and where its release is
  kept. The photographers are named in Settings, also where that is not required.
- This repository is public, so a paid photo (none in the first version) must not be committed to it. Those are fetched when the app is built, or downloaded by it.

### In the app

- Each photo has a vertical and a horizontal crop; square and portrait are cut from these. HEIC, 2,160 pixels on the long side.
  At an estimated 300 KB a crop, the nine photos are about 5 MB.
- The clouds photo had a small moon in its empty sky, which looked like a mark on the Arabic over it. The script takes it out.
- They are made by `tools/share_photos.py`, and take 3.7 MB. `photos.json` beside them is the record of each, with its group and where its subject is.
- The app works out the shade itself, for the user's own photo too: it finds the brightest spot behind the text, and darkens that part until every
  text colour has a contrast of at least 4.5 to 1. The slider can only make it stronger.

## The moving backgrounds

Blue Sky, Moonlit Clouds, White Clouds, Red Sunset, Misty Morning, Over the Sea, Moonlit Flight, Great Flock, Lotus Lake, Lantern Tulips, Floating Blossoms, Blue Meadow, Deep Night, Shooting Stars and Star Trails. Each is a clip of
16 or 20 seconds that ends where it begins, so it goes round without a seam for as long as the video is, and runs on from ayah to ayah.

- **Drawn by our own code,** not filmed: there is nothing to license, and no person or place in them. The scenes are in `tools/share_loops.html`, and `tools/share_loops.mjs` makes the files from them.
- **The files** are vertical (720 × 1280) and horizontal (1280 × 720), 24 pictures a second, HEVC, without sound. `Resources/share-loops`, for both apps, has the first picture and the shade of each, and `loops.json` with their names and order.
- **Fetched when it is chosen:** a clip comes from `content.mujassir.com/share-loops/`, only in the cut the card needs, and is checked by its SHA-256 (`ShareClips`). A ring on its tile shows how far it is, and its first picture is on the card until then.
  It is kept in the cache, which the system may clear and which is not in backups. Share and Save to Photos wait for it: a video is never made without it. Without the internet the preview says so.
- **Shooting Stars comes with the app,** as the smallest (0.8 MB), so that one of them works without the internet. It has no `clips` in `loops.json`.
- **For a new or changed clip** run `tools/share_loops.mjs` (a new one is put into `loops.json` first, with `"clips": {}`), and upload what it made before the app update. A file in the cloud is never replaced, as older apps have its checksum: a changed one has a new number in its name.
- **The shade** is worked out from the brightest each spot ever is (`-light.png`, measured when the clip is made), so that the text can be read all the way through. The birds and stars that pass are part of that.
- **In the preview** the clip plays behind the card. With Reduce Motion, or Android's animations turned off, its first picture is shown there; the video that is made moves all the same.
- **Blur** is not offered for them.

## On Android

`android-native/core/share`, opened from anywhere with `SharePreviews.open(SharePiece…)` and shown once, over the whole app, by `SharePreviewHost`.
It has the same choices, styles, measures and photos (taken from `ios/Daura/Resources` when it is built). What differs:

| | iPhone and iPad | Android |
|---|---|---|
| Save | Save to Photos, after iOS asks for "add only" | Save to Photos, to Pictures/Daura, or Movies/Daura for a video. No permission |
| Your Photo | `PhotosPicker` | The system photo picker; its copy is not in the phone's backup |
| Translation Audio | Yes or No | A switch |
| The choices beside the card | iPad on its side | Tablet on its side, and phone on its side |

The card is drawn once, at the size it is sent in, and the preview shows that picture. `ShareCardsTest` draws every photo in every style and shape on a
device and measures the contrast behind the text.

## Order of work

1. Built: the preview for all three, the four shapes, style D, text and translation, Save to Photos. Share in the mushafs.
2. Built: the nine sky and nature photos, styles A, B and C, and Your Photo. Shuffle was built too, and later taken out.
3. Favourite styles, several ayat on one card, long text over several pictures, two translations together.
4. Later: the seven worship photos.
5. Built: a short video of ayat, and of duas from the Qur'an, with the reciter's voice ([issue 34](https://github.com/mujassir/daura-ilmiyah/issues/34)).

## Before release

- **Each reciter's recordings:** whether they may be passed on in a video, which is more than playing them in the app. The recordings are from Quran.com and MP3Quran.net.
  A reciter whose recordings may not be shared has to be left out of the video's list.
- The video on real phones: sound and text together from the first ayah to the last, a long ayah, and playing it in WhatsApp, vertical and horizontal.
- The terms of each Qur'an, hadith and dua translation for sharing: the app's own notes call them for personal study, and some may ask for
  the translator to be named, which the cards do not do.
- The licence record is complete for every photo in the build.
- The longest ayah (2:282), a long hadith, a dua in several parts, and Urdu, in every layout.
- A child's profile: whether Share is shown there at all.
