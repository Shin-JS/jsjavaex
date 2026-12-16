import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.util.ContextUtil;
import matrix.db.Context;
import matrix.db.JPO;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;

public class sdxEcCreateFromSource_mxJPO {
    public sdxEcCreateFromSource_mxJPO(Context context, String[] args) {
    }

    public Map<String, String> createFromSource(Context context, String[] args) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("status", "FAIL");
        result.put("id", null);

        result.put("failedStage", "INPUT");
        Logger logger = Logger.getLogger("sdx.createFromSource");
        if (args == null || args.length == 0) {
            return result;
        }

        Object unpacked;
        try {
            unpacked = JPO.unpackArgs(args);
        } catch (Exception failure) {
            logger.log(Level.WARNING, "Could not unpack creation arguments", failure);
            return result;
        }
        if (!(unpacked instanceof Map<?, ?>)) {
            return result;
        }

        Map<?, ?> programMap = (Map<?, ?>) unpacked;
        boolean transactionStarted = false;
        try {
            result.put("failedStage", "TRANSACTION");
            if (context.getTransactionType() != Context.TRANSACTION_TYPE_INACTIVE) {
                throw new IllegalStateException("Creation requires a context with no active transaction");
            }
            result.put("failedStage", "INPUT");
            Object kind = programMap.get("changeKind");
            if (!(kind instanceof String)) throw new IllegalArgumentException("Missing changeKind");
            String changeKind = ((String) kind).trim().toUpperCase(java.util.Locale.ROOT);
            if (!"ECR".equals(changeKind) && !"ECO".equals(changeKind) && !"ECN".equals(changeKind)) {
                throw new IllegalArgumentException("Expected ECR, ECO or ECN");
            }
            ContextUtil.startTransaction(context, true);
            transactionStarted = true;

            result.put("failedStage", "SOURCE");
            sdxEcCommon_mxJPO common = new sdxEcCommon_mxJPO(context, null);
            DomainObject source = common.requireChange(context, programMap.get("sourceId"));

            // Reject missing or ambiguous selections before the Create Action runs.
            result.put("failedStage", "CONNECTION_SELECTION");
            sdxEcCommon_mxJPO.ConnectionSelection selected = common.selectRelationships(context, source, programMap);

            String id = common.createBusFromSource(context, source, "sdx" + changeKind,
                    stage -> result.put("failedStage", stage));
            String name = new DomainObject(id).getInfo(context, DomainObject.SELECT_NAME);

            result.put("failedStage", "MOVE_CONNECTIONS");
            int movedCount = common.moveRelationships(context, selected, id);

            result.put("failedStage", "COMMIT");
            if (!context.commitWithCheck()) {
                throw new IllegalStateException("Could not commit " + changeKind + " creation");
            }
            transactionStarted = false;
            result.put("status", "SUCCESS");
            result.put("id", id);
            result.remove("failedStage");
            result.put("name", name);
            result.put("movedCount", Integer.toString(movedCount));
        } catch (Exception failure) {
            String stage = result.get("failedStage");
            logger.log(Level.WARNING, "Could not create change action at " + stage, failure);
        } finally {
            if (transactionStarted) {
                try {
                    if (context.getTransactionType() != Context.TRANSACTION_TYPE_INACTIVE) {
                        ContextUtil.abortTransaction(context);
                    }
                } catch (Exception rollbackFailure) {
                    logger.log(Level.SEVERE, "Could not roll back change creation", rollbackFailure);
                }
            }
        }
        return result;
    }
}
