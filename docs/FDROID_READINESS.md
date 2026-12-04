# F15: F-Droid readiness (repository side)

This report covers the current working tree and local build defaults for `com.shslabs.shstube`. It is not a claim of F-Droid acceptance or a complete transitive-license certification. No dependency or license has been removed or changed, and no signing credentials have been added.

## Packaging change

Added inside `android` in `app/build.gradle.kts`:

```kotlin
dependenciesInfo {
    includeInApk = false
    includeInBundle = false
}
```

Existing package-migration edits in the same build file are preserved.

## License: GPL-3.0-or-later

The exact project SPDX identifier is **`GPL-3.0-or-later`**:

- Root `LICENSE` contains the GNU GPL version 3 text, including section 14 on later versions and the standard example notice near the end. The generic example notice alone does not establish a project's choice of "only" versus "or later."
- `README.md`, License section, expressly grants GNU GPL v3.0 **or later**.
- `CONTRIBUTING.md`, License section, expressly names **GPL-3.0-or-later** for contributions.
- Searched the first 70 lines of all 354 Kotlin, Java and Kotlin build-script files under `app`, `core`, `feature`, `desktopApp` and `build-logic`, excluding generated `build` and `.gradle` trees. There are no source-header GPL/SPDX declarations contradicting the explicit project grants. A full source-text search also found no alternative project grant.

The root `LICENSE` is byte-identical to `HEAD:LICENSE` and has not been edited. Its SHA-256 is `fb981668c18a279e285fc4d83fba1e836cc84dd4daa73c9697d3cfd2d8aca6e0`.

## Fastlane metadata

Created `fastlane/metadata/android/en-US/` with:

- `title.txt`: `SHS Tube`.
- `short_description.txt`: 69 characters, within the 80-character limit.
- `full_description.txt`: English description of the existing search, download, playback, browser, library and settings features, with usage/DRM limitations and the existing project license.
- `changelogs/1.txt`: 249 characters, describing the repository-side packaging preparation.
- `images/icon.png`: 512 x 512 RGBA PNG, upscaled with Pillow's Lanczos resampling from the existing **`app/src/main/res/mipmap-xxxhdpi/ic_launcher.png` (192 x 192)**. No new icon artwork was created.
- `images/phoneScreenshots/`: byte-for-byte copies of all eight current `docs/screenshots/*.jpg` files, verified against their sources:
  - `01_home.jpg` (1080 x 1920)
  - `02_formats.jpg` (1080 x 1920)
  - `03_browser.jpg` (1080 x 1920)
  - `04_watch.jpg` (1080 x 1920)
  - `05_music.jpg` (1080 x 1920)
  - `06_themes.jpg` (1080 x 1920)
  - `07_light.jpg` (2160 x 1920)
  - `banner.jpg` (2400 x 1200)

The eight-file glob includes seven numbered JPEGs and `banner.jpg`; `07_light.jpg` and `banner.jpg` are landscape/composite images, not eight distinct portrait captures. They were copied unchanged as requested, not relabeled or altered.

### Version evidence

`app/build.gradle.kts` uses the `appVersionCode` project property, otherwise **1**. It uses `appVersionName`, otherwise `${appVersionBase}.0-dev`; `gradle.properties` sets `appVersionBase=1.0`.

There are no `appVersionCode`/`appVersionName` overrides in project or user Gradle properties, and no `ORG_GRADLE_PROJECT_appVersionCode` or `ORG_GRADLE_PROJECT_appVersionName` environment overrides were present. The pre-existing debug `app/build/outputs/apk/debug/output-metadata.json` confirms application ID `com.shslabs.shstube`, **versionCode 1** and **versionName 1.0.0-dev** for all three APK outputs. This is why the changelog is `1.txt`, not an invented release number. No debug APK was assembled for this task.

## Dependency and binary audit

Scope: reviewed `gradle/libs.versions.toml` (all version, library and plugin declarations), all 29 repository `build.gradle.kts` files listed below, repository plugin/dependency repository declarations, code references to Firebase and Play Services, app signing/configuration presence, and every `.jar`/`.so` found outside generated Gradle `build` output. Also distinguished generated native libraries in the existing Android build intermediates from checked-in inputs. This is a targeted audit of Google Play Services, Firebase and bundled binary artifacts, not a certification of every transitive dependency's license.

### Exact build-script inventory

`build.gradle.kts`; `app/build.gradle.kts`; `desktopApp/build.gradle.kts`; `build-logic/convention/build.gradle.kts`; `core/analytics/build.gradle.kts`; `core/common/build.gradle.kts`; `core/data/build.gradle.kts`; `core/database/build.gradle.kts`; `core/datastore/build.gradle.kts`; `core/designsystem/build.gradle.kts`; `core/download/build.gradle.kts`; `core/downloadsheet/build.gradle.kts`; `core/extractor/build.gradle.kts`; `core/media/build.gradle.kts`; `core/model/build.gradle.kts`; `core/navigation/build.gradle.kts`; `core/playerui/build.gradle.kts`; `core/ui/build.gradle.kts`; `core/update/build.gradle.kts`; `core/ytdlp/build.gradle.kts`; `feature/browser/build.gradle.kts`; `feature/gallery/build.gradle.kts`; `feature/home/build.gradle.kts`; `feature/library/build.gradle.kts`; `feature/player/build.gradle.kts`; `feature/search/build.gradle.kts`; `feature/settings/build.gradle.kts`; `feature/tools/build.gradle.kts`; `feature/video/build.gradle.kts`.

### Google services and Firebase findings — present, report for F-Droid

- `gradle/libs.versions.toml:33,84-86,141-142` declares Firebase BOM, Analytics, Crashlytics, Google Services and Crashlytics Gradle plugins.
- These aren't only unused catalog aliases: `core/analytics/build.gradle.kts:7-9` directly adds the Firebase BOM, Analytics and Crashlytics to the Android source set. `core/analytics/src/androidMain/kotlin/com/shslabs/shstube/core/analytics/FirebaseAnalyticsTracker.kt:6-8,13-15` imports and constructs their SDK classes.
- `app/build.gradle.kts:8-13` applies Google Services and the Crashlytics plugin when `app/google-services.json` exists. That optional configuration guard **does not condition or remove the Firebase library dependencies** from `core:analytics`.
- Presence-only check: `app/google-services.json` **absent**; root `google-services.json` **absent**. With no initialized Firebase app the analytics module falls back to `NoOpAnalytics` (`FirebaseAnalyticsTracker.kt:62-69`), but this does not change the direct Firebase dependency declarations. No Firebase config contents were accessed.
- **F-Droid blocker to address in a separately agreed code change:** make the F-Droid/reproducible-source build exclude the Firebase Analytics and Crashlytics SDK dependencies and tracker. I have not removed or disabled those libraries: Firebase tracking is a current official-build feature, and the request explicitly requires reporting rather than silently removing a needed library. Google Services/Firebase plugins are also catalogued/applied for configured official builds, but the two absent JSON files do not demonstrate a Firebase-free dependency graph.
- No direct `com.google.android.gms:play-services-*` library declaration or GMS API code reference was found in the catalog, build scripts or application code checked. This is **not a claim about every transitive dependency** of configured libraries.

### Binary inventory and provenance

- The only repository-root, non-generated `.jar` input located is `gradle/wrapper/gradle-wrapper.jar` (45,457 bytes), the Gradle wrapper itself; there is no application/vendor `.jar` checked into app, core or feature source trees.
- One pre-existing local untracked scratch binary is present at `.f14-preview-q5kryzl0/ocr/tesserocr/tesserocr.cpython-312-x86_64-linux-gnu.so`. This is an OCR/tesserocr Python extension in a preview scratch directory, not an Android or Gradle dependency and not referenced by any Android build file inspected. Its provenance and license could not be verified from project sources; do not include it in a release/source submission. I did not alter or remove it.
- No other source-tree `.so` files were found outside generated `build` output. Existing ignored Gradle intermediates contain Android native outputs named `libandroidx.graphics.path.so`, `libdatastore_shared_counter.so`, `libffmpegJNI.so`, `libpython.so`, `libpython.zip.so`, `libqjs.so` and `libtorrent4j.so` (for debug and/or release ABIs). They are **generated from declared dependency/build artifacts**, not source-tree binary blobs checked into the repository. Corresponding build declarations include `core/media/build.gradle.kts:8-21` (Jellyfin Media3 FFmpeg audio decoder and Nextlib media3 extension; Nextlib's separate video decoder pack is fetched at runtime), `core/ytdlp/build.gradle.kts:13-15` (youtubedl-android) and `core/download/build.gradle.kts:19-28` (libtorrent4j Android libraries); the Gradle dependency outputs are outside the audited non-generated source-file inventory. These artifacts are relevant to any full F-Droid reproducible-build and license review; no native dependency was removed.
- The tree also has a locally generated and ignored `build/turn25-tls/full-truststore.jks`; as recorded above, it is not an app signing key or distributable application library.

## Release signing

A conditional signing configuration already exists, so it was preserved rather than adding a conflicting `signing.properties` mechanism:

- Read `RELEASE_KEYSTORE_PATH` from the environment or ignored `local.properties`.
- Create the `release` signing configuration only when that path is configured and the referenced file exists.
- Assign the release build's signing config only if that configuration was created.
- Preserve the existing environment-based signing path used by `.github/workflows/release.yml`.

During verification, `RELEASE_KEYSTORE_PATH` was unset, and root/app `signing.properties`, root/app `keystore.properties`, and root `local.properties` were absent. No app release keystore was present or supplied. The generated `build/turn25-tls/full-truststore.jks` is a TLS truststore, not an app signing keystore, and was not used for signing. No passwords, properties contents, keys or keystores were printed, generated, moved or committed.

## Build verification

The exact requested compile command was run:

```bash
bash ~/workspace/shs-tube/run-gradle.sh :app:compileDebugKotlin --console=plain --no-configuration-cache
```

Result: **BUILD SUCCESSFUL in 30s**, exit code 0; 186 actionable tasks (16 executed, 170 up-to-date).

The no-keystore release command was also run:

```bash
bash ~/workspace/shs-tube/run-gradle.sh :app:assembleRelease --console=plain --no-configuration-cache
```

The first invocation was killed by the environment during release lint analysis before APK creation. It was retried with the same exact command; the retry was also killed after reaching `:app:lintVitalRelease`, before APK creation. Both logs have no `BUILD SUCCESSFUL`/`BUILD FAILED` marker and there are no `app/build/outputs/apk/release/*.apk` files. Therefore the release verification result is **failed/incomplete due to environment termination; no APK produced**, not a claimed success. The release signing configuration was not exercised to APK output because the build did not finish. The logs showed no signing or keystore error before termination.

The dependency/binary audit is recorded above. In particular, Firebase Analytics and Crashlytics are direct Android dependencies of `core:analytics`, despite the absent `google-services.json`; they were reported and not removed. The only checked-in/non-generated JAR is the Gradle wrapper JAR, and no checked-in application `.so` blobs were found. The untracked `.f14-preview-q5kryzl0/ocr/tesserocr/tesserocr.cpython-312-x86_64-linux-gnu.so` is a local scratch ELF OCR extension and is not an app input; its provenance/license is unknown and it should not be included in a source/release submission.

`assembleDebug` was not run. No commit, push or release publication was requested or performed.
