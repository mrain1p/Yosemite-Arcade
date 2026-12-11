package libcore.util;

import java.lang.annotation.ElementType;
import java.lang.annotation.Target;

/** Only so Android's own org.json source (fakes/org/json, unchanged) compiles on the PC: a mark with no effect. */
@Target({ElementType.FIELD, ElementType.METHOD, ElementType.PARAMETER, ElementType.TYPE_USE})
public @interface Nullable { }
