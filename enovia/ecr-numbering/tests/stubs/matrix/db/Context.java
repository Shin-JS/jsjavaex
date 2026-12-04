package matrix.db;

/** Test double only. Never deploy this package. */
public class Context {
    public static final int TRANSACTION_TYPE_INACTIVE = 0;
    public static final int TRANSACTION_TYPE_READ = 1;
    public static final int TRANSACTION_TYPE_UPDATE = 2;
    public static final int TRANSACTION_TYPE_ABORTING = 3;
    public int transactionType = TRANSACTION_TYPE_UPDATE;
    public int startedTransactions;
    public int committedTransactions;
    public int abortedTransactions;
    public boolean elevated;
    public String user = "test-user";
    public String role = "test-role";
    public int getTransactionType() { return transactionType; }
    public boolean commitWithCheck() {
        if (transactionType != TRANSACTION_TYPE_UPDATE) return false;
        committedTransactions++;
        transactionType = TRANSACTION_TYPE_INACTIVE;
        return true;
    }
    public String getUser() { return user; }
    public String getRole() { return role; }
}
