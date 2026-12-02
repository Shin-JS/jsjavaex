package com.matrixone.apps.domain.util;

import matrix.db.Context;

/** Test double only. Tracks the scope used for numbering queries. */
public final class ContextUtil {
    private ContextUtil() { }

    public static void pushContext(Context context) {
        if (context.elevated) throw new AssertionError("Already elevated");
        context.elevated = true;
    }

    public static void popContext(Context context) {
        if (!context.elevated) throw new AssertionError("Context stack is empty");
        context.elevated = false;
    }
}
