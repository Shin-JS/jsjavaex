package com.matrixone.apps.domain.util;
import matrix.db.Context;
public class ContextUtil {
    public static void startTransaction(Context c, boolean update) {
        assert c.tx == Context.TRANSACTION_TYPE_INACTIVE && update;
        c.tx = Context.TRANSACTION_TYPE_UPDATE;
        c.attrBackup = new java.util.HashMap<>(c.attrs);
        c.backup = new java.util.HashMap<>(c.links);
    }
    public static void abortTransaction(Context c) {
        c.links = c.backup;
        c.attrs = c.attrBackup;
        c.target.clear();
        c.targetState = "CREATE";
        c.name = null;
        c.tx = 0;
        c.aborted = true;
    }
}
