# Daura-e-Ilmiyah

Read and listen to the Qur'an, learn to recite it step by step, and keep your prayer times, all in one free app made for
the Qur'an school Daura-e-Ilmiyah Shariyah.

This repository has the two mobile apps. Both are native and share the app id `com.mujassir.daura`.

| | iPhone and iPad | Android phones and tablets |
|---|---|---|
| Folder | [`ios/`](ios/README.md) | [`android-native/`](android-native/PLAN.md) |
| Built with | Swift, SwiftUI | Kotlin, Jetpack Compose |
| Runs on | iOS and iPadOS 18 or newer | Android 10 or newer, 64-bit ARM |
| Get it | [App Store](https://apps.apple.com/us/app/daura-e-ilmiyah/id6849989169) | [Join the closed test on Google Play](https://mujassir.com/daura-ilmiyah/android/) |

[Website](https://mujassir.com/daura-ilmiyah/) · [Privacy](https://mujassir.com/daura-ilmiyah/privacy/) ·
[Terms](https://mujassir.com/daura-ilmiyah/terms/) ·
[Report a problem or suggest a feature](https://github.com/mujassir/daura-ilmiyah/issues)

## What the app does

- **Qur'an:** read ayah by ayah or in a mushaf, with translations, reciters and tajweed colours. Reading Mode moves the
  text up at your speed and can highlight the words as you read aloud.
- **Learn to recite:** Noorani Qaida, Nazra and Hifz. Listen, recite, and have it checked on the device.
- **Learn more:** Salah, duas, hadith and Arabic.
- **Prayer:** times, reminders, a tracker and the Qibla.
- **Ask AI:** ask by text or voice, and the app opens the ayah, dua or lesson. The AI only names the place.
- **Children:** profiles on a shared device, with lessons planned by a parent.

No account is needed to read, pray or practise.

## Build the iOS app

You need a Mac with Xcode 16 or newer.

```bash
open ios/Daura.xcodeproj
```

Choose the **Daura** scheme and run it. The project file is made from `ios/project.yml` with
[XcodeGen](https://github.com/yonaskolb/XcodeGen). After changing that file, or adding or removing source files:

```bash
cd ios && xcodegen generate
```

## Build the Android app

Open `android-native/` in Android Studio, or use the command line with Android Studio's Java and the Android SDK:

```bash
cd android-native
./gradlew :app:assembleDebug        # build
./gradlew testDebugUnitTest :recite-engine:test   # run the tests
```

A release for Google Play:

1. Raise `daura.versionCode` in `android-native/gradle.properties`. Google Play never accepts the same code twice.
2. Put `keystore.properties` in `android-native/`, with `storeFile`, `storePassword`, `keyAlias` and `keyPassword`.
   Without it the release is signed with the debug key, and Google Play refuses it.
3. Build the bundle. Google Play builds leave the family account out, with an empty address:

```bash
./gradlew :app:bundleRelease -Pdaura.familyApiUrl=
```

The file is `app/build/outputs/bundle/release/app-release.aab`.

> This repository is public. Never commit `keystore.properties`, a `.jks` file, passwords or API keys.

## Good to know

- **Keep `ios/` and `android-native/` side by side.** The Android build takes the Qur'an text, lessons, fonts and sounds
  from `ios/Daura/Resources`, so changing those files changes both apps.
- **How features work** is written down in [`android-native/docs/features`](android-native/docs/features/README.md).
- **The servers are elsewhere.** The family and search services, the recitation model's tools and the website are in
  [LearningManagementSystem](https://github.com/mouzam-dev/LearningManagementSystem). `family/` and `search/` here hold
  one file each, copied from there for the Android tests. Copy them again when they change.
- **Older history** is there too, up to commit `e4575d28`. Issue numbers in the older documents are from that repository.
- **`ios/tools/arabic_course.py`** also needs the website's sound files, so it only runs in a checkout of that repository.
