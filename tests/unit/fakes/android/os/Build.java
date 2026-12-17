package android.os;

/**
 * Test stand-in: android.jar's Build has no values on the PC (its fields are left unset). These say "a 64-bit
 * device of no known make on no known version", the same as the stub for every check of SDK_INT (0).
 */
public class Build {
    public static final String UNKNOWN = "unknown";
    public static final String MODEL = "test", MANUFACTURER = "test", DEVICE = "test", SOC_MODEL = UNKNOWN;
    public static final String[] SUPPORTED_ABIS = {"x86_64"}, SUPPORTED_64_BIT_ABIS = {"x86_64"}, SUPPORTED_32_BIT_ABIS = {};

    public static class VERSION {
        public static final int SDK_INT = 0;
        public static final String RELEASE = "0";
    }
}
