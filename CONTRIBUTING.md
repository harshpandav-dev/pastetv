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
| `Directory.kt` | Tells the optional website the TV's current home address |
| `site` | The optional website. `app.css` must stay identical to the one in `assets/web` |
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
2. Push a tag such as `v0.1.0`. GitHub Actions builds the signed APK and creates a draft release.

The release workflow needs these repository secrets: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS` and `KEY_PASSWORD`. To use a website, also set the repository variable `PASTETV_SITE` to its address. For a local signed build, put `storeFile`, `storePassword`, `keyAlias` and `keyPassword` in `keystore.properties`, which git ignores.
