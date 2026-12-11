package org.json;

/**
 * Test stand-in: the conversions Android's org.json makes when a value is read as another type (its opt and get
 * methods), and the writing of values. Written to Android's documented behaviour, not copied from it:
 *   a String "12" reads as the number 12, "true" / "FALSE" as a boolean; a JSON null reads as the text "null"
 *   (optString never takes its fallback for it: RommApi.str exists for that); a whole double is written without ".0".
 */
final class JSON {
    private JSON() { }

    static double checkDouble(double d) throws JSONException {
        if (Double.isInfinite(d) || Double.isNaN(d)) throw new JSONException("Forbidden numeric value: " + d);
        return d;
    }

    static Boolean toBoolean(Object value) {
        if (value instanceof Boolean) return (Boolean) value;
        if (value instanceof String) {
            String s = (String) value;
            if ("true".equalsIgnoreCase(s)) return true;
            if ("false".equalsIgnoreCase(s)) return false;
        }
        return null;
    }

    static Double toDouble(Object value) {
        if (value instanceof Double) return (Double) value;
        if (value instanceof Number) return ((Number) value).doubleValue();
        if (value instanceof String) {
            try { return Double.valueOf((String) value); } catch (NumberFormatException ignored) { }
        }
        return null;
    }

    static Integer toInteger(Object value) {
        if (value instanceof Integer) return (Integer) value;
        if (value instanceof Number) return ((Number) value).intValue();
        if (value instanceof String) {
            try { return (int) Double.parseDouble((String) value); } catch (NumberFormatException ignored) { }
        }
        return null;
    }

    static Long toLong(Object value) {
        if (value instanceof Long) return (Long) value;
        if (value instanceof Number) return ((Number) value).longValue();
        if (value instanceof String) {
            try { return (long) Double.parseDouble((String) value); } catch (NumberFormatException ignored) { }
        }
        return null;
    }

    static String toString(Object value) {
        if (value instanceof String) return (String) value;
        return value == null ? null : String.valueOf(value);
    }

    static JSONException typeMismatch(Object indexOrName, Object actual, String requiredType) {
        if (actual == null) return new JSONException("Value at " + indexOrName + " is null.");
        return new JSONException("Value " + actual + " at " + indexOrName + " of type " + actual.getClass().getName()
                + " cannot be converted to " + requiredType);
    }

    static JSONException typeMismatch(Object actual, String requiredType) {
        if (actual == null) return new JSONException("Value is null.");
        return new JSONException("Value " + actual + " of type " + actual.getClass().getName() + " cannot be converted to " + requiredType);
    }

    // ---- writing ----

    static void write(StringBuilder out, Object value, int indent, int level) throws JSONException {
        if (value == null || value == JSONObject.NULL) out.append("null");
        else if (value instanceof JSONObject) ((JSONObject) value).write(out, indent, level);
        else if (value instanceof JSONArray) ((JSONArray) value).write(out, indent, level);
        else if (value instanceof Boolean) out.append(value);
        else if (value instanceof Number) out.append(JSONObject.numberToString((Number) value));
        else quote(out, value.toString());
    }

    static void newline(StringBuilder out, int indent, int level) {
        if (indent <= 0) return;
        out.append('\n');
        for (int i = 0; i < indent * level; i++) out.append(' ');
    }

    static void quote(StringBuilder out, String s) {
        out.append('"');
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            switch (c) {
                case '"': case '\\': case '/': out.append('\\').append(c); break;
                case '\t': out.append("\\t"); break;
                case '\b': out.append("\\b"); break;
                case '\n': out.append("\\n"); break;
                case '\r': out.append("\\r"); break;
                case '\f': out.append("\\f"); break;
                default:
                    if (c <= 0x1F) out.append(String.format("\\u%04x", (int) c));
                    else out.append(c);
            }
        }
        out.append('"');
    }
}
