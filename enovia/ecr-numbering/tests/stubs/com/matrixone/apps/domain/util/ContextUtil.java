package com.matrixone.apps.domain.util;

import matrix.db.Context;

/** Test double only. Tracks the scope used for numbering queries. */
public final class ContextUtil {
    private ContextUtil() { }

    public static void startTransaction(Context context, boolean update) {
        if (context.transactionType != Context.TRANSACTION_TYPE_INACTIVE || !update) {
            throw new AssertionError("Expected an inactive context and an update transaction");
        }
        context.startedTransactions++;
        context.transactionType = Context.TRANSACTION_TYPE_UPDATE;
    }

    public static void abortTransaction(Context context) {
        context.abortedTransactions++;
        context.transactionType = Context.TRANSACTION_TYPE_INACTIVE;
    }

    public static void pushContext(Context context) {
        if (context.elevated) throw new AssertionError("Already elevated");
        context.elevated = true;
    }

    public static void popContext(Context context) {
        if (!context.elevated) throw new AssertionError("Context stack is empty");
        context.elevated = false;
    }
}
