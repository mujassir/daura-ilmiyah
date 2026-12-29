# Daura-e-Ilmiyah

Two native apps with the app id `com.mujassir.daura`: iPhone and iPad (Swift, SwiftUI, in `ios/`) and Android (Kotlin, Jetpack Compose, in `android-native/`). `web-admin/` is the Daura Live Quiz service and its admin page (Cloudflare Workers, Durable Objects, D1). A feature built in one app goes into the other unless the request says one platform.

How to work with the user, and the lessons to remind them of, are in `~/.claude/CLAUDE.md`.

**This repository is public.** Never commit `keystore.properties`, a `.jks` file, passwords, API keys, device IDs or anything else private. That includes this file.

## Branches

- New work starts from `main` and goes back to it by pull request.
- Use a worktree of its own for each session that edits or builds. Never two sessions in one folder.
- Commit subjects follow the history: `feat(ios): …`, `fix(android): …`, `chore: …`, `docs: …`, `test: …`.

## iPhone and iPad

- The project file is made from `ios/project.yml` with XcodeGen. After changing that file, or adding or removing source files: `cd ios && xcodegen generate`.
- Scheme `Daura`. Tests are in `DauraTests`: `xcodebuild test -scheme Daura` from `ios/`, with a simulator destination.
- The version is `MARKETING_VERSION` and `CURRENT_PROJECT_VERSION` in `ios/project.yml`.
- More in `ios/README.md`.

## Android

- Gradle needs Android Studio's Java and the Android SDK:
  `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home" ANDROID_HOME="$HOME/Library/Android/sdk"`
- From `android-native/`:
  - Build: `./gradlew :app:assembleDebug`
  - Tests: `./gradlew testDebugUnitTest :recite-engine:test`
- The version is `daura.versionName` and `daura.versionCode` in `android-native/gradle.properties`. Google Play never accepts the same code twice.
- A Google Play bundle leaves the family account out: `./gradlew :app:bundleRelease -Pdaura.familyApiUrl=`. It needs `keystore.properties`, which stays out of git.
- The Android build takes the Qur'an text, lessons, fonts and sounds from `ios/Daura/Resources`. Changing those files changes both apps.
- How features work is written in `android-native/docs/features`; the plan is `android-native/PLAN.md`.

## Quiz service (`web-admin/`)

- Tests: `npm test` (type check, then Node tests).
- Run it locally: `npm run dev` (port 8791), or `npm run dev:android` (port 8792) for the Android emulator.
- `npm run deploy` and `npm run migrate` change the live service and its database.
- What the apps call is in `web-admin/API.md`; what was decided is in `web-admin/DECISIONS.md`.

## Other folders

- `family/` and `search/` hold one file each, copied from the LearningManagementSystem repository for the Android tests. Copy them again when they change there; don't edit them here.
- `ios/tools/arabic_course.py` only runs in a checkout of that repository.

## Rules

- Commit and push only when asked.
- Deploys, database migrations on the live service, and uploads to the App Store or Google Play each need the user's own yes.
- Version and build numbers only go up.
