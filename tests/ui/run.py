"""Runs the UI tests on one emulator against the pretend RomM.

    python tests/ui/run.py [serial] [part of a test's name ...]

serial: the emulator to use (default: $ADB_SERIAL, else the only emulator running). Emulators only: the tests wipe
the app's data and switch the device's animations off, so a real TV or phone is refused.
The build under test is whatever is installed; install first (tests\\device\\loop.ps1 install, or adb install -r).
A failed test leaves a picture of its screen in tests/ui/out/.
"""
import os, subprocess, sys

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import harness  # noqa: E402
import tests  # noqa: E402,F401


def main():
    args = sys.argv[1:]
    serial = args.pop(0) if args and (args[0].startswith("emulator-") or ":" in args[0]) else os.environ.get("ADB_SERIAL", "")
    if not serial:
        out = subprocess.run([harness.ADB, "devices"], capture_output=True).stdout.decode()
        emus = [l.split()[0] for l in out.splitlines() if l.startswith("emulator-") and "\tdevice" in l]
        if len(emus) != 1:
            sys.exit("Say which emulator: python tests/ui/run.py emulator-5556   (running: %s)" % (", ".join(emus) or "none"))
        serial = emus[0]
    if not serial.startswith("emulator-"):
        sys.exit("%s is not an emulator. The UI tests wipe the app's data: they run on emulators only." % serial)
    device = harness.Device(serial)
    if harness.PKG not in device.sh("pm list packages " + harness.PKG):
        sys.exit("Yosemite Arcade is not installed on %s. Install the build to test first." % serial)
    mock = harness.Mock(int(os.environ.get("MOCK_PORT", "8098")))
    print("UI tests on %s (%s), pretend RomM at %s" % (serial, device.kind, mock.address), flush=True)
    ran, failed = harness.run(device, mock, args)
    device.stop()
    if failed or not ran:
        print("UI TESTS FAILED: %d of %d  (%s)" % (len(failed), ran, ", ".join(failed) or "none ran"))
        sys.exit(1)
    print("UI TESTS OK: %d on the %s" % (ran, device.kind))


if __name__ == "__main__":
    main()
