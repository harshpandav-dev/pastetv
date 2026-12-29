# PasteTV

Paste on your phone or PC. Press OK on your TV.

PasteTV is a keyboard for Android TV and Google TV. It shows the links and text you send from any browser on the same Wi-Fi, so you don't have to type them with the remote.

![The PasteTV keyboard on a TV, with a received link selected](docs/keyboard.png)

## What it does

- **Remote:** arrows, OK, Back, Home, play and volume on your phone.
- **Apps:** open YouTube or any other app on the TV with one tap.
- **Type and search:** the bar on the remote writes in the TV's text box as you type, in any language your phone supports. It also shows and clears text that is already there.
- **YouTube search:** results appear on the TV while you type. A new search replaces the old one.
- **Speak:** tap the microphone and say it instead.
- **Paste:** paste a link on your phone or PC. It appears at the top of the TV keyboard, already selected.
- **Send to phone:** send the text in a TV text box to your phone and copy it there.
- **Open on TV:** open a link on the TV without pasting it.
- **Remote-friendly keys:** letters, symbols, and `https://`, `www.` and `.com` keys.
- **Private text:** passwords are hidden on the TV, never saved, and removed after you paste them or after 10 minutes.

There is nothing to install on your phone or PC, and it works on iPhone and Android. There is no account, tracking or advertising.

<img src="docs/remote.png" width="260" alt="The Remote tab on a phone, with app buttons, arrows and a search bar"> <img src="docs/phone.png" width="260" alt="The Clipboard tab on a phone">

## Install

You need a TV with Android 8 or newer.

1. Download `PasteTV.apk` from the [latest release](https://github.com/harshpandav-dev/pastetv/releases/latest), or [build it](#build).
2. Install it with a file manager on the TV, or with ADB:
   ```sh
   adb connect <TV address>
   adb install PasteTV.apk
   ```
3. Open PasteTV on the TV and follow the steps on the screen.
4. Scan the QR code, or open the address in a browser and enter the code.

The code stays the same until you choose **Change code** on the TV, which also disconnects every phone and PC.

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

- Some apps draw their own on-screen keyboard. The PasteTV keyboard cannot appear there, but the bar on the remote can send them English letters, numbers and common symbols once their search is open. YouTube takes every language.
- App buttons and YouTube search need the "Open on TV" permission on the TV.
- The microphone needs the [website](#optional-website), because browsers allow it only on HTTPS pages. Where the browser has no speech recognition, use the microphone on your phone's keyboard.
- The remote cannot turn the TV on or off.
- "Open on TV" needs an app on the TV that can open the link, such as a browser.
- Without the [website](#optional-website), your browser remembers the TV by its address. If your router gives the TV a new address, scan the code again, or reserve an address for the TV in the router.
- Safari can clear saved websites that you have not opened for a while. Add the page to your home screen to avoid this.
- PasteTV has to be the chosen keyboard to receive text while its own screen is closed.

## Security

- Only paired devices can send text or read the history. Ten wrong codes lock pairing for 10 minutes. If somebody has seen your code, change it on the TV.
- The server accepts connections only from private network addresses.
- The connection is plain HTTP, because browsers don't accept certificates for home addresses. Somebody who can watch your Wi-Fi traffic could read what you send. Don't send passwords on a network you don't trust.

To report a vulnerability, see [SECURITY.md](SECURITY.md).

## Optional website

The TV app works on its own. The website in [`site`](site), at [pastetv.vercel.app](https://pastetv.vercel.app), adds a fixed address that remembers your TVs, so you open it, tap your TV and paste. In Chrome on Android you can install it like an app.

The APK on the Releases page uses this website. An APK you build yourself uses no website unless you set one.

- What you paste never passes through the website. It only opens the TV's own page on your home network.
- The TV sends the website its current home address and a one-way id made from its code. The code itself is not sent. An entry is deleted after 60 days without an update.
- Your browser keeps your list of TVs and their codes.
- The microphone opens a small window of the website. Your browser turns the speech into text, usually on its maker's servers, and hands the words directly to the TV's page. The website does not receive or store them.

To run your own on Vercel:

1. Import this repository and set the root directory to `site`.
2. Add an Upstash Redis database from the Vercel Marketplace. It sets `KV_REST_API_URL` and `KV_REST_API_TOKEN`.
3. Build the TV app with your address: `./gradlew assembleRelease -Ppastetv.site=https://your-site.example`

To try it on your computer, run `npm run dev` in `site` (Node.js 20 or newer).

## Build

You need JDK 17 and the Android SDK (platform 35).

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest lintDebug
cd site && npm test
```

See [CONTRIBUTING.md](CONTRIBUTING.md) for how the code is organised.

## License

[MIT](LICENSE). QR codes are drawn with [ZXing](https://github.com/zxing/zxing) (Apache License 2.0).
