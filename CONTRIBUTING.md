# Contributing

Bug reports, translations and pull requests are welcome. For a large change, open an issue first so we can agree on the direction.

## How it fits together

| File | Job |
|---|---|
| `PasteKeyboard.kt`, `KeyboardView.kt` | The TV keyboard and how the remote moves around it |
| `SetupActivity.kt` | First steps and pairing |
| `Hub.kt` | Joins the keyboard, setup screen and server |
| `HttpServer.kt`, `Api.kt` | The local web server and its API |
| `Pairing.kt`, `Clips.kt`, `TextLogic.kt` | Rules without Android classes, covered by unit tests |
| `TvApps.kt` | The TV's apps and their pictures for the remote |
| `Directory.kt` | Tells the optional website the TV's current home address |
| `site` | The optional website. `app.css` must stay identical to the one in `assets/web` |
| `site/mic.html`, `site/mic.js` | Listens for the remote, because browsers allow the microphone only on HTTPS |
| `app/src/main/assets/web` | The page for phones and PCs: plain HTML, CSS and JavaScript, no build step |

Android keeps the chosen keyboard running, so the server needs no background service.

## Before you open a pull request

1. Run `./gradlew testDebugUnitTest lintDebug`, and `npm test` in `site`.
2. Try the change on a TV or the Android TV emulator. Debug builds include test text boxes:
   ```sh
   adb shell am start -n app.pastetv/.TryActivity
   ```
   With the emulator, run `adb forward tcp:8765 tcp:8765` and open `http://127.0.0.1:8765`.
3. Check that everything on the TV works with only the arrow keys, OK and Back.

Please keep dependencies to a minimum, and never add analytics or send pasted text to an outside server.

## Translations

TV text is in `app/src/main/res/values/strings.xml`. Copy it to `values-<language>/` and translate every entry that is not marked `translatable="false"`. The web page is English only for now.

## Releases

1. Raise `versionCode` and `versionName` in `app/build.gradle.kts` and update `CHANGELOG.md`.
2. Commit, then run `./release.sh`. It tests, builds and signs the APK on your computer and creates a tag that contains it.
3. Push the tag, for example `git push origin v0.2.0`. GitHub Actions checks the APK's version and signature and publishes the release.

The signing key stays on your computer. Put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `keystore.properties`, which git ignores. In a fork, also set `CERTIFICATE` in `.github/workflows/release.yml` to the SHA-256 digest of your own certificate. `PASTETV_SITE` chooses another website, and an empty value builds without one.

Vercel deploys `site` to pastetv.vercel.app on every push to `main`.
