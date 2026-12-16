# Should the app also build with Gradle?

**In short: not now.** The build this app has is small, fast, pinned and checked, and since 2026-12-16 it covers
the two things Gradle was most wanted for (Android Lint and fixed tool versions). A Gradle build alongside it would
be a second way to make the same APK that has to be kept in step by hand, and the release would still be made by
the scripts. This page records what was measured, what Gradle would add, what it would cost, and what would change
the answer. Nothing in the build was changed for it.

## What the build is today

| | |
|---|---|
| Steps | `aapt2 compile` → `aapt2 link` → `javac` → `d8` → native sound library (NDK, four ABIs) → `zipalign` → `apksigner` |
| Scripts | `build.ps1` (Windows, makes the releases) and `build.sh` (CI, Linux, Git Bash): 378 lines together, plus 278 for finding tools and fetching libraries |
| Time | about 60 seconds for a whole unsigned build on the owner's PC; there is no incremental build |
| Code | 273 classes in one package, about 91,600 lines of Java, no Kotlin, no annotation processors, no generated code but `R` |
| Resources | icons, banners and two XML files; every screen is built in code |
| Libraries | three in the app (androidx webkit and core, zxing), two compile-only; each named in `libs.txt` with its SHA-256 and refused when it differs |
| Tools | exactly the versions `tools/versions.txt` names; a build stops on any other |
| Outputs | signed APK, Play Store bundle (`-Bundle`, through bundletool), unsigned APK for CI |
| Checks | `tests/ci.sh`: compile, old-Android (API 24) compile, 1,653 unit tests on a plain JVM, the controllers' generators, Android Lint, the whole unsigned build |

## What Gradle would add

1. **Android Studio opens the project properly.** Code completion against the SDK, the layout of a normal Android
   project, the debugger attached with one click. Today the project opens as plain Java files.
2. **Incremental builds.** A one-line change would rebuild in seconds instead of 60. This is the largest real gain
   for day-to-day work.
3. **The standard tools without glue.** Lint, instrumented tests (`connectedAndroidTest`), R8 shrinking, and
   dependency updates (Dependabot, Renovate) all expect Gradle. Lint already runs without it
   (`tests/lint.sh`); the UI tests drive the app from outside with adb and need no test APK.
4. **Contributors know it.** Anyone who has built an Android app can build this one without reading `build.sh`.
5. **Manifest merging and AAR resources.** A library that ships its own resources or manifest entries cannot be
   used today: `libs.sh` takes only an AAR's `classes.jar`. The three libraries in use need nothing more.

## What it would cost

1. **Two builds that must agree.** "Alongside" means every change to how the app is built (a library, a flag, the
   native library's compiler options, the store variant's manifest edits) is made twice. The first time they
   differ, a bug exists in one build and not the other. A check that both produce the same APK is possible
   (compare the dex and the file list) but is new work and slow.
2. **The release would still come from the scripts.** The signing key never leaves the owner's PC and
   `release.ps1` is built around `build.ps1`. So Gradle would be a convenience build, and the build that matters
   would be the one fewer people use.
3. **A much larger thing to trust and to pin.** The Android Gradle Plugin downloads several hundred artifacts on
   first use. Today the supply chain is five jars with checksums in one file. Gradle can verify checksums
   (`verification-metadata.xml`), but that file runs to thousands of lines and changes with every plugin update.
4. **Version churn.** AGP, Gradle, the Kotlin plugin it carries and the JDK they accept move together a few times
   a year, and old combinations stop working. The scripts name four tools and have had to move one of them so far (build-tools 34 to 35).
5. **The source layout.** Gradle expects `app/src/main/java`, `res`, `assets`, `jniLibs`. The current layout
   (`app/java`, `app/res`, `app/assets`, `app/jni`) can be mapped with `sourceSets`, so nothing has to move, but
   the native library would need a CMake or ndk-build file beside the two-line compiler call it is now.
6. **The store variant.** `-Store` rewrites the manifest (no install permission) and sets a build flag. In Gradle
   that is a product flavor, which means flavor-specific source or manifest files: a second copy of that rule.
7. **CI time.** A cold Gradle build on a hosted runner is several minutes before caching and needs its own cache
   to stay reasonable. The check job took about two minutes before Lint was added and two and a half with it.

## What was considered and left out

- **Switching to Gradle outright.** Larger than this whole review, and it would put the release path, which was
  just given tests and a CI gate, back at zero. Not proposed.
- **Gradle only for Lint.** Was the main reason to want it. Standalone lint with a written project description
  does the same job in a minute (`tests/lint.sh`).
- **Gradle only for the IDE** (a `build.gradle` that compiles but is never used for a release). The cheapest
  variant, and the one worth doing if anything is: about a day, no change to the scripts, clearly marked as not
  the release build. Its cost is item 1 above in a mild form: when it drifts, the IDE shows errors the real build
  does not have, or the other way round.

## What would change the answer

Any one of these is a reason to look again:

- **A second regular contributor** who works in Android Studio. Then the IDE-only build earns its day.
- **A library that needs its resources or manifest merged** (most of androidx beyond webkit and core, any UI
  library, Media3). Hand-merging AARs is where a script build stops being small.
- **Kotlin, or an annotation processor.** Both are possible without Gradle and neither is pleasant.
- **Build time past a few minutes**, so that the missing incremental build costs real time every day.
- **The Play Store asking for something only AGP produces** (a new bundle format, baseline profiles, a required
  SDK-version declaration that bundletool alone does not write).

## Recommendation

1. Keep `build.ps1` / `build.sh` as the only build.
2. Do not add a Gradle build alongside now.
3. If working in Android Studio becomes a daily need, add the IDE-only `build.gradle` from "What was considered",
   with a line at its top saying releases are not made with it.
