# Share with a preview: ayat, hadith and duas

A plan. Steps 1 and 2 of the order of work are built, for iPhone, iPad (`SharePreview.swift`, `SharePhoto.swift`), and Android phones and tablets
([On Android](#on-android)); the rest is not. It answers points 1 and 2 of [issue 31](https://github.com/mujassir/daura-ilmiyah/issues/31).

Before this, every Share button sent plain text straight to the iOS share sheet, and the mushafs had only Copy. With this
plan, Share opens a preview of a picture card, and the mushafs get Share too. Copy stays as it is: one tap, plain text.

## The preview

The card stays in view above four tabs: Background, Translation, Text and Layout (Android still has Layout first). Choices show on it at once and are
remembered for the next share. Cancel and Shuffle are at the top; Share, Save to Photos and Share Text at the bottom. (Android still has Share at the top, and Copy Picture.)

| Part | Choices | Starts as |
|---|---|---|
| Layout: shape | Vertical 9:16, horizontal 16:9, square, portrait 4:5 | Vertical |
| Layout: style | Full photo, photo and panel, framed page, plain (below) | Full photo |
| Background | A photo from the library below, a plain colour or pattern, or the user's own picture | By the time of day (below) |
| Shade | How strong the layer between photo and text is, and blur | Just dark enough to read the text |
| Text size | One slider for the Arabic, one for the translation | Auto, to fit the card |
| Arabic font | The app's own list (`ArabicFont`) | The font chosen in the app |
| Translation font (Android only) | Standard, Serif, Condensed; Nastaliq for Urdu | Standard |
| Text colour and side | White, cream or gold over a photo and on dark; dark, green or brown on light. Centred or to the side | The first, centred |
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

On an iPad the preview is a page of its own, and on its side the tabs are beside the card.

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

### Save to Photos and Copy Picture

- **Save to Photos** adds the finished card to the library. iOS asks once for "add only" access, which does not let the
  app see any photo. It needs `NSPhotoLibraryAddUsageDescription` in `project.yml`.
- **Copy Picture** (Android; on iPhone and iPad it is Copy in the share sheet) puts the card on the clipboard, to paste into a chat. It needs no permission.

### Favourite styles

A heart keeps the whole look (layout, background, shade, fonts, sizes, colours, translation) under a name. Favourites
are a row at the top of the preview: one tap uses one, a long press renames or deletes it. They stay on the device.
A favourite made with the user's own picture keeps a small copy of it in the app's folder, deleted with the favourite.

### Shuffle

One tap gives another background, with the shade and text colour that suit it. The layout, fonts, sizes and translation
stay. It goes through the whole library before one comes again, uses only the group that is open (Nature, for example),
and leaves out the user's own pictures. Undo brings the last one back.

### The user's own picture, and the wallpaper

iOS gives apps no way to read the device's wallpaper, with or without permission. The nearest is **Your Photo**, which
opens the system photo picker (`PhotosPicker`). It needs no permission: the app gets only the picture chosen. Someone whose
wallpaper is one of their own photos can pick it there. Apple's built-in wallpapers are not in the photo library, and we
do not copy them into the app: they are Apple's.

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

## On Android

`android-native/core/share`, opened from anywhere with `SharePreviews.open(SharePiece…)` and shown once, over the whole app, by `SharePreviewHost`.
It has the same choices, styles, measures and photos (taken from `ios/Daura/Resources` when it is built). What differs:

| | iPhone and iPad | Android |
|---|---|---|
| Save | Save to Photos, after iOS asks for "add only" | Save Picture, to Pictures/Daura. No permission |
| Translation font | No choice | Condensed, as Android has no rounded one |
| Your Photo | `PhotosPicker` | The system photo picker; its copy is not in the phone's backup |
| Beside the card | iPad on its side | Tablet on its side, and phone on its side |

The card is drawn once, at the size it is sent in, and the preview shows that picture. `ShareCardsTest` draws every photo in every style and shape on a
device and measures the contrast behind the text.

## Order of work

1. Built: the preview for all three, the four shapes, style D, text and translation, Save to Photos and Copy Picture. Share in the mushafs.
2. Built: the nine sky and nature photos, styles A, B and C, Your Photo and Shuffle.
3. Favourite styles, several ayat on one card, long text over several pictures, two translations together.
4. Later: the seven worship photos.
5. Later: a short video with the reciter's voice ([issue 34](https://github.com/mujassir/daura-ilmiyah/issues/34)).

## Before release

- The terms of each Qur'an, hadith and dua translation for sharing: the app's own notes call them for personal study, and some may ask for
  the translator to be named, which the cards do not do.
- The licence record is complete for every photo in the build.
- The longest ayah (2:282), a long hadith, a dua in several parts, and Urdu, in every layout.
- A child's profile: whether Share is shown there at all.
