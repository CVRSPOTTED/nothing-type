<p align="center"><img src="design/logo/icon-512.png" width="112" alt="Nothing Type icon"></p>

# Nothing Type

A Nothing-inspired Android keyboard with offline gesture typing, movable layouts and Glyph Sync. Free and open source under the MIT license. Runs on Android 8.0 and later.

[Download APK](https://github.com/CVRSPOTTED/nothing-type/releases/latest) · [Version history](https://github.com/CVRSPOTTED/nothing-type/releases) · [Setup and FAQ](docs/SETUP.md) · [Русский](README.ru.md)

> **Rear Glyph Matrix.** The GitHub APK includes the on-screen preview. Build **Nothing Type Glyph** with Nothing’s SDK to show letters, digits and animations on the rear matrix. Verified on a Nothing Phone (3). [Build guide for Phone (3) and Phone (4a) Pro](docs/BUILD.md#glyph-sync-на-nothing-phone-3)

## Why Nothing Type?

- **Glide to write a word.** Swipe from letter to letter and lift your finger. Choose an alternative in the suggestion strip or press Backspace to undo the last glide word. Recognition uses the active layout and its local dictionary.
- **Bring the keys within reach.** Dock the keyboard, pin it to either side for one-handed use, or drag the floating keyboard by its handle. It remembers where you leave it. The layout icon in the toolbar opens the mode picker.
- **Make typing visible with Glyph Sync.** Show the latest letter or digit with Sparks, or run one of six animations without text. The Glyph tab has a master switch, brightness and previews for Phone (3) and Phone (4a) Pro. A local build with Nothing’s SDK enables the rear matrix. [Glyph Sync build guide](docs/BUILD.md#glyph-sync-на-nothing-phone-3)
- **Make the keyboard feel like yours.** Dark, Light and NP2(a)SE themes, four accent options for Enter and Backspace, Roboto, Geist and Ndot font import. Adjust key height, spacing, corner radius, character size and navigation clearance.
- **Keep typing local.** Offline dictionaries power suggestions and autocorrect. Nothing Type has no account, advertising SDK, typing history or Internet permission. Optional dictation runs through Android’s speech service, which can be restricted to its on-device recognizer. [Privacy policy](PRIVACY.md)

## Screenshots

<p align="center">
  <img src="screenshots/1.1.0/phone-keyboard.png" width="205" alt="Keyboard with yellow accents on Nothing Phone (3)">
  <img src="screenshots/1.1.0/phone-placement.png" width="205" alt="Keyboard placement options on Nothing Phone (3)">
  <img src="screenshots/1.1.0/phone-style.png" width="205" alt="Fonts, themes and accents on Nothing Phone (3)">
  <img src="screenshots/1.1.0/phone-glyph.png" width="205" alt="Glyph Sync controls and animation preview on Nothing Phone (3)">
</p>

Typing modes. [Glide typing](screenshots/1.1.0/glide.png) · [One-handed mode](screenshots/1.1.0/one-hand.png) · [Floating keyboard](screenshots/1.1.0/floating.png)

## Typing tools

| Feature | Details |
| --- | --- |
| Built-in layouts | English, Russian, French, German, Hindi, Arabic, Turkish, Spanish and Italian. The app language is independent of the keyboard language. |
| Swipe typing | English, Russian, French, German, Arabic, Turkish, Spanish and Italian. Turn it on in **Settings → Input → Glide typing**. |
| Suggestions and autocorrect | Offline completions and conservative typo correction across all nine built-in layouts. Backspace can undo an automatic correction. Add up to 500 personal words manually. |
| Layout switching and cursor | Hold Space and swipe left or right to change languages, or enable a globe key. A short horizontal slide on Space moves the cursor. |
| Symbols and layout import | Long-press for alternate symbols, open the emoji panel, toggle the number row or import a KLC layout. |
| Voice and feedback | Optional Android dictation, microphone control and haptics. |

## Nothing Type and Gboard

| | Nothing Type | Gboard |
| --- | --- | --- |
| Glide typing | Offline dictionaries for eight languages, alternative words and Backspace undo | Glide typing on supported languages |
| Keyboard placement | Docked, left or right one-handed, and a draggable floating keyboard | One-handed, floating and resizing options |
| Customization | Nothing-inspired themes, adjustable key geometry, Ndot import and KLC import | Themes, resizing and additional input tools such as handwriting |
| Voice and advanced tools | Android speech recognition with an optional on-device-only mode | Voice typing and additional features that depend on language, device and availability |
| Glyph Matrix | Letters, digits and typing animations. Rear output through a local SDK build | No Glyph Matrix integration described in Google’s feature guides |
| Source and local processing | MIT-licensed source, offline typing dictionaries and no app Internet permission | Google Play distribution with its own privacy and data controls |

Sources for Gboard features. [Google’s Gboard overview](https://www.android.com/gboard/) · [Glide typing help](https://support.google.com/gboard/answer/2811346) · [Google Play feature list](https://play.google.com/store/apps/details?id=com.google.android.inputmethod.latin&hl=en)

## Install and build

1. Download the signed APK and its SHA-256 checksum from [GitHub Releases](https://github.com/CVRSPOTTED/nothing-type/releases/latest).
2. Open Nothing Type, tap **Enable Nothing Type**, then select it as your keyboard.
3. Open **Settings** to enable glide typing. Use the layout icon on the keyboard to choose its position.

[Build from source](docs/BUILD.md) · [Android testing](docs/TESTING.md) · [F-Droid build recipe](fdroid/metadata/dev.nothingtype.keyboard.yml) · [License and third-party assets](THIRD_PARTY.md)
