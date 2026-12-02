package com.matrixone.apps.domain.util;

import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;
import matrix.db.Context;

/** Test double only. Models visibility within one test context. */
public final class PropertyUtil {
    private static final Map<Context, Map<String, String>> VALUES = new WeakHashMap<>();

    private PropertyUtil() { }

    public static String getGlobalRPEValue(Context context, String key) {
        Map<String, String> values = VALUES.get(context);
        return values == null ? null : values.get(key);
    }

    public static void setGlobalRPEValue(Context context, String key, String value) {
        VALUES.computeIfAbsent(context, ignored -> new HashMap<>()).put(key, value);
    }

    public static void unsetGlobalRPEValue(Context context, String key) {
        Map<String, String> values = VALUES.get(context);
        if (values != null) values.remove(key);
    }
}
