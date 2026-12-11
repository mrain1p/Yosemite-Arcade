package android.annotation;

/** Only so Android's own org.json source (fakes/org/json, unchanged) compiles on the PC: a mark with no effect. */
public @interface SystemApi {
    enum Client { PRIVILEGED_APPS, MODULE_LIBRARIES, SYSTEM_SERVER }

    Client client() default Client.PRIVILEGED_APPS;
}
