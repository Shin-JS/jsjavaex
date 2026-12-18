package matrix.db;
import java.util.*;

public class Context {
    public static final int TRANSACTION_TYPE_INACTIVE = 0;
    public static final int TRANSACTION_TYPE_UPDATE = 1;
    public List<String> sourceClasses = new ArrayList<>(), assignedClasses = new ArrayList<>();
    public int sheetQueries;
    public String destinationPolicy = "sdxECO";
    public String sourceState = "ECN_REVIEW", targetState = "CREATE";
    public int stateWrites, attachmentQueries, attachmentWrites;
    public boolean failAttachment, loseSourceDoc, changeStep, failState, ignoreState, skipAttachment;
    public boolean changeOnCreate;
    public int singleWrites, bulkWrites;
    public int tx, moves, commits, creates, duplicateAt, omitAt;
    public List<Integer> reads = new ArrayList<>();
    public boolean changeNext, failDisconnect, failAttributes, restoreOriginal, corruptAttributes;
    public Map<String,Map<String,Object>> attrs = new HashMap<>(), attrBackup;
    public List<String> events = new ArrayList<>();
    public boolean dropSelections;
    public Map<String,Object> sourceFields = new HashMap<>();
    public boolean revertFirst;
    public boolean aborted, classified, failSecond, failNumber;
    public String policy = "sdxECR", name, description;
    public Map<String,Object> target = new HashMap<>();
    public Map<String,String> links = new HashMap<>(), backup;
    public int getTransactionType() { return tx; }
    public boolean commitWithCheck() { commits++; tx = 0; return true; }
}
