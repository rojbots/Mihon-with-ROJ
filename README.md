<div align="center">
  <img src="docs/images/emblem.png" width="100" alt="ROJ">
  <h1>Mihon with ROJ</h1>
  <p><strong>Read manga, manhwa and webtoons on Android. Long-press a speech bubble to translate it.</strong></p>
  <p><a href="https://github.com/rojbots/Mihon-with-ROJ/releases/latest"><img alt="Download the signed APK" src="https://img.shields.io/badge/Download_APK-ARM64-70e6d2?style=for-the-badge"></a> <a href="https://github.com/rojbots/Mihon-with-ROJ/releases/latest"><img alt="Latest version" src="https://img.shields.io/github/v/release/rojbots/Mihon-with-ROJ?style=for-the-badge&color=ffc694"></a></p>
  <p><a href="README.ar.md">Arabic edition</a> · <a href="GUIDE.md">Illustrated guide</a> · <a href="https://github.com/rojbots/Mihon-with-ROJ/releases/latest/download/ROJ-26-Handbook.zip">Offline handbook</a> · <a href="mailto:91230bot@gmail.com">Contact ROJ</a></p>
</div>

**Mihon with ROJ** is an open-source manga reader and translator for Android. [ROJ](https://github.com/rojbots) maintains this independent fork of [Mihon](https://github.com/mihonapp/mihon), which continues the work of [Tachiyomi](https://github.com/tachiyomiorg/website). It keeps Mihon’s reader, library, tracking and backups.

ROJ uses optical character recognition (OCR) to read text in images. Translate one bubble at a time with a local model or an online provider. Save names in a glossary, group different editions of the same comic and customize each shelf.

## Read a line in your language

Open a chapter and tap the middle of the page. **Hold the translation icon** in the bottom bar to choose an engine. A short tap turns the translator on or off. Press and hold a line to translate it.

<div align="center">
  <img src="docs/images/settings.png" width="30%" alt="Translator settings">
  <img src="docs/images/selection.png" width="30%" alt="Text selection and hold timing">
  <img src="docs/images/indicator.png" width="30%" alt="Translator overlay options">
</div>

[Follow the illustrated walkthrough](GUIDE.md#first-translation) or open **More → Help** in the app. The built-in guide works offline.

## What ROJ adds to Mihon

| Area | In this edition |
| --- | --- |
| Touch translation | Select a bubble with a tap, a double tap, a hold, a two-finger tap or a movable target. Tune the hold duration and proximity. |
| Manga translation | Translate the current page, turn on automatic translation as you read or translate a whole chapter. Show an icon, a status message or a toolbar in your preferred position. |
| OCR and editing | Detect text regions, clean the background, adjust lettering, edit results and reveal the original. |
| Translation engines | Download a compatible model for offline translation or configure an online AI provider. Manage profiles, glossary rules, translation history and cached chapters. |
| Title details | Translate titles, summaries and tags, then keep your own corrections. |
| Smart search | Compare exact and close matches, artists, authors, series and similar tags. |
| Library | Group editions of the same manga, manhwa or manhua across sources. Assign categories by source, use subcategories and review progress badges. |
| Sources | Organize source cards, inspect recent connection health and save or transfer filter presets. |
| Image gallery | Search multiple providers, sort using provider-specific capabilities, filter by dimensions and tags, save favorites and organize albums. |
| Appearance | Crop still images, animations or video for a specific surface. Pair them with illustrated frames, icons and buttons. Tap the reader in More to feed her. |
| Extensions | Explore the [ROJ plugin catalog](https://github.com/rojbots/roj-mihon-plugins) and optional model packs. |

<div align="center">
  <img src="docs/images/card.png" width="31%" alt="Cropping a source card in its actual aspect ratio">
  <img src="docs/images/templates.png" width="31%" alt="Comparison of four illustrated ROJ themes">
  <img src="docs/images/contact.png" width="31%" alt="Review a support message before opening email">
</div>

## Coming from Mihon or Tachiyomi?

ROJ installs alongside Mihon under a separate Android app ID. To try it with your library, make a backup in your current reader, restore a compatible backup in ROJ and check your titles and reading progress before removing anything. Keep the original backup until you have verified the transfer.

ROJ publishes its own [Android releases](https://github.com/rojbots/Mihon-with-ROJ/releases/latest). If you use ROJ 25, install version 26 manually once. Version 26 checks this repository for future updates.

## Install and verify

1. Download the **.apk** from the [latest release](https://github.com/rojbots/Mihon-with-ROJ/releases/latest). You need Android 8 or later on an ARM64 device.
2. Back up your library before upgrading. You can install the signed APK over the previous official ROJ build.
3. Choose a storage folder. Open your own files or configure a source you trust. This repository distributes no comic library.

Package **app.mihon.roj** · [Signing certificate and checksum instructions](SECURITY.md)

## Languages and privacy

The app lists 68 interface locales. ROJ ships 1,712 interface keys and checks for missing entries during the build. Some wording still needs review by native speakers. Southern Kurdish keeps its existing translations and uses supplementary Sorani strings for missing entries. Interface language and translation output are separate settings.

Online engines receive the text and relevant context required to translate it. For local translation, install a supported model and select offline-only processing. [Privacy details](PRIVACY.md)

## Contact and support

Send bugs, feature ideas and language corrections to [91230bot@gmail.com](mailto:91230bot@gmail.com). **More → Support and contact** lets you prepare a report. Device details are optional. Please remove personal information and API keys before sending.

You can support ROJ by starring this repository, sharing the official download or sending a correction.

Explore related projects on GitHub · [Mihon](https://github.com/topics/mihon) · [Tachiyomi alternatives](https://github.com/topics/tachiyomi-alternative) · [Manga readers](https://github.com/topics/manga-reader) · [Manga translation](https://github.com/topics/manga-translation) · [OCR](https://github.com/topics/ocr)

[Build instructions](BUILDING.md) · [Contributing](CONTRIBUTING.md) · [Attribution](AUTHORS.md) · [Notices](NOTICE) · [License](LICENSE)
