# Android's own org.json

The six `.java` files here are Android's JSON reader as Android ships it, copied unchanged from the Android Open
Source Project (`platform/libcore`, tag `android-14.0.0_r1`, folder `json/src/main/java/org/json`). They are
Apache 2.0 licensed; each file keeps its notice.

They are here because `android.jar` holds no code (every method throws `Stub!`), and the unit tests run the app's
real reading of RomM's answers on the PC. They are used by the tests only and are not part of the app.

- Never edit them. A difference from a device would make a test pass on the PC and fail on a TV.
- To take a newer version, fetch the same six files from another tag and replace all six together:
  `https://android.googlesource.com/platform/libcore/+/refs/tags/<tag>/json/src/main/java/org/json/<File>.java?format=TEXT`
  (the answer is base64).
- The empty marks they import (`android.compat.annotation.UnsupportedAppUsage`, `android.annotation.SystemApi`,
  `libcore.util.NonNull`, `libcore.util.Nullable`) are ours, in `fakes\`, and do nothing.
