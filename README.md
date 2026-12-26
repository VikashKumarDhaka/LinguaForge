# LinguaForge for Android

Practice spoken English and grammar in two original courses. Each course offers 15-, 30- and 90-day routes. A day is one suggested session, and you can work at your own pace.

## Learning

- **Spoken English** covers practical exchanges, intelligibility, calls, stories, workplace situations and group discussion.
- **Grammar** covers everyday sentences and questions, tense and aspect, clause structure, reporting, reference, register and editing.
- A lesson pairs an explanation and model with a check and an independent task. Both tracks include a baseline, three checkpoints and scheduled recall practice.
- Models can use an offline Android English voice. Recordings are optional, saved on the device and available for playback or deletion.
- Course material, progress and review work offline. LinguaForge has no app account. Network requests for random matching are limited to the opt-in Partner Practice screen.

Checkpoints give feedback on short recognition questions. Use the real-world tasks and your own responses to observe what you can do. See the [research review and design record](docs/research-and-design.md) for source coverage, trade-offs and an effectiveness study design.

## Practice with other people

From **Together**, create or paste a Jitsi invite and share it with people you know. Open it in a compatible app or browser. Jitsi may require an authenticated host. Use the provider’s lobby and room controls. Use Jitsi’s call chat during a conversation or share the discussion prompt into an existing messaging app.

For ongoing text or group discussion, save a private room invite from Matrix. The link opens outside LinguaForge, where your Matrix provider handles membership and messages. LinguaForge also provides four structured discussion rounds with a two-minute timer for solo, pair or small-group practice. The calling and messaging services require connectivity and are run by their respective providers.

## Meet a practice partner

From **Together**, open **Partner Practice** for an opt-in, one-to-one conversation. Both learners accept before opening Jitsi. The screen includes starter prompts, cancellation, blocking and reporting. The original call invitation and sharing options are also available in Together. [Deployment and safety guide](docs/partner-practice.md)

## Build and verify

Requirements are a JDK 17, Android SDK Platform 35 and Android Build Tools 35.0.0. The app supports Android 8.0 and newer. Use Python 3 to check the curriculum.

```sh
tools/check.sh
./gradlew :app:lintDebug :app:assembleDebug
```

Install the preview with `adb install -r app/build/outputs/apk/debug/app-debug.apk`. Preview application ID is `dev.phrasecraft.english.preview`. The distribution application ID is `dev.phrasecraft.english`.

## GitHub Releases

The GitHub Actions workflow checks the curriculum and matchmaking service, runs Android lint, and installs both signed APKs on Android 8.0 and Android 15 emulators. The Android 15 walkthrough also exercises lessons, saved progress, checkpoints and practice tools. Both emulator jobs must pass before the APKs and SHA-256 checksums are published to **Releases**.

- `LinguaForge-debug.apk` is the debuggable build and uses the existing preview application ID.
- `LinguaForge-release.apk` uses production signing when configured. Without signing secrets, it is a non-debuggable release candidate with a separate Android package ID and a temporary key. That build is published as a prerelease. Installing a later candidate may require reinstalling.

For upgradable distributions, configure these **repository Actions secrets** before publishing a signed release. Store a protected copy of your Android signing keystore separately from this repository.

| Secret | Contents |
| --- | --- |
| `ANDROID_KEYSTORE_BASE64` | Distribution keystore encoded as base64 |
| `ANDROID_KEYSTORE_PASSWORD` | Keystore password |
| `ANDROID_KEY_ALIAS` | Alias of the distribution key |
| `ANDROID_KEY_PASSWORD` | Distribution key password |

Use the same keystore and increasing version codes to update installed releases. The workflow uses its repository run number as the version code. Keep the application ID and key consistent across future versions. Do not commit a keystore or password. For local release signing, see the four `LINGUAFORGE_…` signing environment variables in [app/build.gradle](app/build.gradle).
