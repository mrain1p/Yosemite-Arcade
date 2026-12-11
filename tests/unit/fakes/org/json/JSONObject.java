package org.json;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * Test stand-in for Android's JSONObject (android.jar's only throws "Stub!"), so code that reads RomM's answers runs on
 * the PC: the stream start (StartRig) reads every answer through it. Keys keep the order they were put in, as on
 * Android. How values convert when read is JSON's (that file says what follows Android's behaviour).
 */
public class JSONObject {

    /** JSON's null: equal to null and to itself, written "null". */
    public static final Object NULL = new Object() {
        @Override public boolean equals(Object o) { return o == this || o == null; }
        @Override public int hashCode() { return 0; }
        @Override public String toString() { return "null"; }
    };

    private final LinkedHashMap<String, Object> map = new LinkedHashMap<>();

    public JSONObject() { }

    public JSONObject(Map copyFrom) {
        for (Object o : copyFrom.entrySet()) {
            Map.Entry e = (Map.Entry) o;
            String key = (String) e.getKey();
            if (key == null) throw new NullPointerException("key == null");
            map.put(key, wrap(e.getValue()));
        }
    }

    public JSONObject(JSONTokener readFrom) throws JSONException {
        Object object = readFrom.nextValue();
        if (!(object instanceof JSONObject)) throw JSON.typeMismatch(object, "JSONObject");
        map.putAll(((JSONObject) object).map);
    }

    public JSONObject(String json) throws JSONException { this(new JSONTokener(json)); }

    public JSONObject(JSONObject copyFrom, String[] names) throws JSONException {
        for (String name : names) {
            Object value = copyFrom.opt(name);
            if (value != null) map.put(name, value);
        }
    }

    public int length() { return map.size(); }

    public JSONObject put(String name, boolean value) throws JSONException { map.put(checkName(name), value); return this; }
    public JSONObject put(String name, double value) throws JSONException { map.put(checkName(name), JSON.checkDouble(value)); return this; }
    public JSONObject put(String name, int value) throws JSONException { map.put(checkName(name), value); return this; }
    public JSONObject put(String name, long value) throws JSONException { map.put(checkName(name), value); return this; }

    public JSONObject put(String name, Object value) throws JSONException {
        if (value == null) { map.remove(name); return this; }
        if (value instanceof Number) JSON.checkDouble(((Number) value).doubleValue());
        map.put(checkName(name), value);
        return this;
    }

    public JSONObject putOpt(String name, Object value) throws JSONException {
        if (name == null || value == null) return this;
        return put(name, value);
    }

    public JSONObject accumulate(String name, Object value) throws JSONException {
        Object current = map.get(checkName(name));
        if (current == null) return put(name, value);
        if (current instanceof JSONArray) ((JSONArray) current).put(value);
        else { JSONArray array = new JSONArray(); array.put(current); array.put(value); map.put(name, array); }
        return this;
    }

    public JSONObject append(String name, Object value) throws JSONException {
        Object current = map.get(checkName(name));
        JSONArray array;
        if (current instanceof JSONArray) array = (JSONArray) current;
        else if (current == null) { array = new JSONArray(); map.put(name, array); }
        else throw new JSONException("Key " + name + " is not a JSONArray");
        array.put(value);
        return this;
    }

    String checkName(String name) throws JSONException {
        if (name == null) throw new JSONException("Names must be non-null");
        return name;
    }

    public Object remove(String name) { return map.remove(name); }

    public boolean isNull(String name) { Object value = map.get(name); return value == null || value == NULL; }

    public boolean has(String name) { return map.containsKey(name); }

    public Object get(String name) throws JSONException {
        Object result = map.get(name);
        if (result == null) throw new JSONException("No value for " + name);
        return result;
    }

    public Object opt(String name) { return name == null ? null : map.get(name); }

    public boolean getBoolean(String name) throws JSONException {
        Object object = get(name);
        Boolean result = JSON.toBoolean(object);
        if (result == null) throw JSON.typeMismatch(name, object, "boolean");
        return result;
    }
    public boolean optBoolean(String name) { return optBoolean(name, false); }
    public boolean optBoolean(String name, boolean fallback) { Boolean result = JSON.toBoolean(opt(name)); return result != null ? result : fallback; }

    public double getDouble(String name) throws JSONException {
        Object object = get(name);
        Double result = JSON.toDouble(object);
        if (result == null) throw JSON.typeMismatch(name, object, "double");
        return result;
    }
    public double optDouble(String name) { return optDouble(name, Double.NaN); }
    public double optDouble(String name, double fallback) { Double result = JSON.toDouble(opt(name)); return result != null ? result : fallback; }

    public int getInt(String name) throws JSONException {
        Object object = get(name);
        Integer result = JSON.toInteger(object);
        if (result == null) throw JSON.typeMismatch(name, object, "int");
        return result;
    }
    public int optInt(String name) { return optInt(name, 0); }
    public int optInt(String name, int fallback) { Integer result = JSON.toInteger(opt(name)); return result != null ? result : fallback; }

    public long getLong(String name) throws JSONException {
        Object object = get(name);
        Long result = JSON.toLong(object);
        if (result == null) throw JSON.typeMismatch(name, object, "long");
        return result;
    }
    public long optLong(String name) { return optLong(name, 0L); }
    public long optLong(String name, long fallback) { Long result = JSON.toLong(opt(name)); return result != null ? result : fallback; }

    public String getString(String name) throws JSONException {
        Object object = get(name);
        String result = JSON.toString(object);
        if (result == null) throw JSON.typeMismatch(name, object, "String");
        return result;
    }
    public String optString(String name) { return optString(name, ""); }
    public String optString(String name, String fallback) { String result = JSON.toString(opt(name)); return result != null ? result : fallback; }

    public JSONArray getJSONArray(String name) throws JSONException {
        Object object = get(name);
        if (object instanceof JSONArray) return (JSONArray) object;
        throw JSON.typeMismatch(name, object, "JSONArray");
    }
    public JSONArray optJSONArray(String name) { Object object = opt(name); return object instanceof JSONArray ? (JSONArray) object : null; }

    public JSONObject getJSONObject(String name) throws JSONException {
        Object object = get(name);
        if (object instanceof JSONObject) return (JSONObject) object;
        throw JSON.typeMismatch(name, object, "JSONObject");
    }
    public JSONObject optJSONObject(String name) { Object object = opt(name); return object instanceof JSONObject ? (JSONObject) object : null; }

    public JSONArray toJSONArray(JSONArray names) throws JSONException {
        JSONArray result = new JSONArray();
        if (names == null) return null;
        int length = names.length();
        if (length == 0) return null;
        for (int i = 0; i < length; i++) result.put(opt(JSON.toString(names.opt(i))));
        return result;
    }

    public Iterator<String> keys() { return map.keySet().iterator(); }

    public Set<String> keySet() { return map.keySet(); }

    public JSONArray names() { return map.isEmpty() ? null : new JSONArray(new ArrayList<>(map.keySet())); }

    @Override public String toString() {
        try { StringBuilder out = new StringBuilder(); write(out, 0, 0); return out.toString(); }
        catch (JSONException e) { return null; }
    }

    public String toString(int indentSpaces) throws JSONException {
        StringBuilder out = new StringBuilder();
        write(out, indentSpaces, 0);
        return out.toString();
    }

    void write(StringBuilder out, int indent, int level) throws JSONException {
        out.append('{');
        boolean first = true;
        for (Map.Entry<String, Object> e : map.entrySet()) {
            if (!first) out.append(',');
            first = false;
            JSON.newline(out, indent, level + 1);
            JSON.quote(out, e.getKey());
            out.append(indent > 0 ? ": " : ":");
            JSON.write(out, e.getValue(), indent, level + 1);
        }
        if (!first) JSON.newline(out, indent, level);
        out.append('}');
    }

    public static String numberToString(Number number) throws JSONException {
        if (number == null) throw new JSONException("Number must be non-null");
        double doubleValue = number.doubleValue();
        JSON.checkDouble(doubleValue);
        if (number.equals(-0.0d)) return "-0";
        long longValue = number.longValue();
        if (doubleValue == (double) longValue) return Long.toString(longValue);
        return number.toString();
    }

    public static String quote(String data) {
        if (data == null) return "\"\"";
        StringBuilder out = new StringBuilder();
        JSON.quote(out, data);
        return out.toString();
    }

    public static Object wrap(Object o) {
        if (o == null) return NULL;
        if (o instanceof JSONArray || o instanceof JSONObject || o.equals(NULL)) return o;
        try {
            if (o instanceof Collection) return new JSONArray((Collection) o);
            if (o.getClass().isArray()) return new JSONArray(o);
            if (o instanceof Map) return new JSONObject((Map) o);
            if (o instanceof Boolean || o instanceof Byte || o instanceof Character || o instanceof Double || o instanceof Float
                    || o instanceof Integer || o instanceof Long || o instanceof Short || o instanceof String) return o;
            if (o.getClass().getPackage() != null && o.getClass().getPackage().getName().startsWith("java.")) return o.toString();
        } catch (Exception ignored) { }
        return null;
    }
}
