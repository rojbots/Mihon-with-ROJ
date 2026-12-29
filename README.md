<div align="center">
  <img src="docs/images/emblem.png" width="100" alt="ROJ">
  <h1>Mihon with ROJ</h1>
  <p><strong>Your library. Your language. Your way to read.</strong></p>
  <p>Touch translation, smart shelves and illustrated themes for Android.</p>
  <p><a href="https://github.com/rojbots/Mihon-with-ROJ/releases/latest"><img alt="Download the signed APK" src="https://img.shields.io/badge/Download_APK-ARM64-70e6d2?style=for-the-badge"></a> <a href="https://github.com/rojbots/Mihon-with-ROJ/releases/latest"><img alt="Latest version" src="https://img.shields.io/github/v/release/rojbots/Mihon-with-ROJ?style=for-the-badge&color=ffc694"></a></p>
  <p><a href="README.ar.md"><strong>العربية</strong></a> · <a href="GUIDE.md">Illustrated guide</a> · <a href="https://github.com/rojbots/Mihon-with-ROJ/releases/latest/download/ROJ-26-Handbook.zip">Offline handbook</a> · <a href="mailto:91230bot@gmail.com">Contact ROJ</a></p>
</div>

**Mihon with ROJ** is an independent edition of [Mihon](https://github.com/mihonapp/mihon) developed by [ROJ](https://github.com/rojbots). It retains Mihon’s reader, library, tracking and backups. ROJ adds tools for translating as you read, finding related works and personalizing each collection.

## Read a line in your language

Open a chapter and tap the middle of the page. **Hold the translation icon** in the bottom bar to choose an engine. A short tap turns the translator on or off. Press and hold a line to translate it.

<div align="center">
  <img src="docs/images/settings.png" width="30%" alt="Translator settings">
  <img src="docs/images/selection.png" width="30%" alt="Text selection and hold timing">
  <img src="docs/images/indicator.png" width="30%" alt="Translator overlay options">
</div>

The screenshots show Arabic controls in a test build. [Follow the illustrated walkthrough](GUIDE.md#first-translation) or open **More → Help** in the app. The built-in guide works offline.

## What ROJ adds

| Area | In this edition |
| --- | --- |
| Touch translation | Select a bubble with a tap, a double tap, a hold, a two-finger tap or a movable target. Tune the hold duration and proximity. |
| Reader tools | Translate a page, follow reading automatically or process a chapter. Show an icon, a status message or a toolbar in your preferred position. |
| OCR and editing | Detect text regions, clean the background, adjust lettering, edit results and reveal the original. |
| Translation engines | Choose a compatible local model or configure an online provider. Manage profiles, glossary rules, translation history and cached chapters. |
| Title details | Translate titles, summaries and tags, then keep your own corrections. |
| Smart search | Compare exact and close matches, artists, authors, series and similar tags. |
| Library | Group editions from different sources, assign categories by source, use subcategories and review progress badges. |
| Sources | Organize source cards, inspect recent connection health and save or transfer filter presets. |
| Image gallery | Search multiple providers, sort using provider-specific capabilities, filter by dimensions and tags, save favorites and organize albums. |
| Appearance | Crop still images, animations or video for a specific surface. Pair them with illustrated frames, icons and buttons. Tap the reader in More to feed her. |
| Extensions | Explore the [ROJ plugin catalog](https://github.com/rojbots/roj-mihon-plugins) and optional model packs. |

<div align="center">
  <img src="docs/images/card.png" width="31%" alt="Cropping a source card in its actual aspect ratio">
  <img src="docs/images/templates.png" width="31%" alt="Comparison of four illustrated ROJ themes">
  <img src="docs/images/contact.png" width="31%" alt="Review a support message before opening email">
</div>

## Install and verify

1. Download the **.apk** from the [latest release](https://github.com/rojbots/Mihon-with-ROJ/releases/latest). You need Android 8 or later on an ARM64 device.
2. Back up your library before upgrading. The official ROJ signature allows an in-place upgrade from the previous signed ROJ build. Original Mihon is a separate app.
3. Choose a storage folder. Open your own files or configure a source you trust. This repository distributes no comic library.

Package **app.mihon.roj** · [Signing certificate and checksum instructions](SECURITY.md)

## Languages and privacy

The app lists 68 interface locales. ROJ ships 1,712 interface keys and checks for missing entries during the build. Some wording still needs review by native speakers. Southern Kurdish keeps its existing translations and uses supplementary Sorani strings for missing entries. Interface language and translation output are separate settings.

Online engines receive the text and relevant context required to translate it. For local translation, install a supported model and select offline-only processing. [Privacy details](PRIVACY.md)

## Contact and support

Send bugs, feature ideas and language corrections to [91230bot@gmail.com](mailto:91230bot@gmail.com). **More → Support and contact** lets you prepare a report. Device details are optional. Please remove personal information and API keys before sending.

You can support ROJ by starring this repository, sharing the official download or sending a correction.

[Build instructions](BUILDING.md) · [Contributing](CONTRIBUTING.md) · [Attribution](AUTHORS.md) · [Notices](NOTICE) · [License](LICENSE)
