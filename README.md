# PasteTV

Paste on your phone or PC. Press OK on your TV.

PasteTV is a keyboard for Android TV and Google TV. It shows the links and text you send from any browser on the same Wi-Fi, so you don't have to type them with the remote.

![The PasteTV keyboard on a TV, with a received link selected](docs/keyboard.png)

## What it does

- **Paste:** paste a link on your phone or PC. It appears at the top of the TV keyboard, already selected.
- **Type:** write on your phone and the text appears on the TV as you type, in any language your phone supports.
- **Open on TV:** open a link on the TV without pasting it.
- **Remote-friendly keys:** letters, symbols, and `https://`, `www.` and `.com` keys.
- **Private text:** passwords are hidden on the TV, never saved, and removed after you paste them or after 10 minutes.

There is nothing to install on your phone or PC. There is no account, cloud service, tracking or advertising.

## Install

You need a TV with Android 8 or newer.

1. Download the APK from this repository's Releases page, or [build it](#build).
2. Install it with a file manager on the TV, or with ADB:
   ```sh
   adb connect <TV address>
   adb install PasteTV.apk
   ```
3. Open PasteTV on the TV and follow the steps on the screen.
4. Scan the QR code, or open the address in a browser and enter the code.

![The setup screen with steps, a QR code and a pairing code](docs/setup.png)

If your TV has no screen for a step, use ADB:

```sh
adb shell ime enable app.pastetv/.PasteKeyboard
adb shell ime set app.pastetv/.PasteKeyboard
adb shell appops set app.pastetv SYSTEM_ALERT_WINDOW allow   # only for "Open on TV"
```

If the first command says "Unknown input method", wait a few seconds after installing and run it again.

Your old keyboard stays installed. **Switch keyboard** on the PasteTV keyboard takes you back to it.

## Limits

- Some apps draw their own on-screen keyboard, often for search. PasteTV cannot appear there.
- "Open on TV" needs an app on the TV that can open the link, such as a browser.
- Your browser remembers the pairing for one address. If your router gives the TV a new address, pair again, or reserve an address for the TV in the router.
- PasteTV has to be the chosen keyboard to receive text while its own screen is closed.

## Security

- Only paired devices can send text or read the history. A pairing code works only while the setup screen is open, and repeated wrong codes lock pairing.
- The server accepts connections only from private network addresses.
- The connection is plain HTTP, because browsers don't accept certificates for home addresses. Somebody who can watch your Wi-Fi traffic could read what you send. Don't send passwords on a network you don't trust.

To report a vulnerability, see [SECURITY.md](SECURITY.md).

## Build

You need JDK 17 and the Android SDK (platform 35).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest lintDebug
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for how the code is organised.

## License

[MIT](LICENSE). QR codes are drawn with [ZXing](https://github.com/zxing/zxing) (Apache License 2.0).
