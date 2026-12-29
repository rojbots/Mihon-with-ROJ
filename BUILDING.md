# Build the Android app

Install JDK 21, the Android SDK required by the Gradle build and Android Build Tools 36 or later. Set ANDROID_HOME or use local.properties. The Gradle wrapper resolves dependencies on first use.

```sh
python3 tools/check-locales.py
./gradlew :app:assembleDebug -ProjArm64Only=true -ProjFastBuild=true -Pinclude-telemetry=false
./gradlew :app:testDebugUnitTest --tests 'eu.kanade.tachiyomi.ui.gallery.*' --tests 'eu.kanade.tachiyomi.ui.reader.roj.RojTranslatorCoreTest' -ProjArm64Only=true -ProjFastBuild=true
./gradlew :domain:testDebugUnitTest --tests '*GetApplicationReleaseTest'
```

The local build includes the guide under docs/ and uses the bundled native libraries in app/src/main/jniLibs. This source distribution includes the prebuilt native translation runtime. Building the Android app does not rebuild that runtime from C++.

The debug build uses a local debug certificate. Signing material and optional Firebase configuration are excluded. Official binaries are published under [Releases](https://github.com/rojbots/Mihon-with-ROJ/releases/latest).

## Interface resources

Arabic keys are defined at ROJ call sites. The bundled catalogs under app/src/main/assets/roj-l10n/ are indexed by that same key. The Android base strings and plurals live in i18n/src/commonMain/moko-resources/. Preserve format arguments when editing. The resource check tests presence, non-empty ROJ values and format arguments. It cannot judge the wording of a translation.
