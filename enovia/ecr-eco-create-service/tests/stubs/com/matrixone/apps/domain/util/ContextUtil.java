package com.matrixone.apps.domain.util;
import matrix.db.Context;
public class ContextUtil {
    public static void startTransaction(Context c, boolean update) {
        c.tx = 1;
        c.backup = new java.util.HashMap<>(c.links);
    }
    public static void abortTransaction(Context c) {
        c.links = c.backup;
        c.target.clear();
        c.name = null;
        c.tx = 0;
        c.aborted = true;
    }
}
