import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.util.ContextUtil;
import matrix.db.Context;

import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class sdxEcrEcoCreateService_mxJPO {
    public sdxEcrEcoCreateService_mxJPO(Context context, String[] args) {
    }

    public java.util.Map<String, String> createEcrEco(Context context, String[] args) {
        java.util.Map<String, String> result = new java.util.LinkedHashMap<>();
        result.put("status", "FAIL");
        result.put("id", null);

        if (args == null || args.length != 2 || args[0] == null || args[1] == null) {
            return result;
        }

        String organization = args[0].trim().toUpperCase(java.util.Locale.ROOT);
        String changeKind = args[1].trim().toUpperCase(java.util.Locale.ROOT);

        String divisionCode;
        switch (organization) {
            case "MX":
                divisionCode = "W";
                break;
            case "NW":
                divisionCode = "N";
                break;
            case "VD":
                divisionCode = "V";
                break;
            case "DA":
                divisionCode = "A";
                break;
            case "HME":
                divisionCode = "H";
                break;
            default:
                return result;
        }

        String policy;
        switch (changeKind) {
            case "ECR":
                policy = "sdxECR";
                break;
            case "ECO":
                policy = "sdxECO";
                break;
            default:
                return result;
        }

        Logger logger = Logger.getLogger("sdx.createEcrEco");
        boolean transactionStarted = false;
        try {
            if (context.getTransactionType() != Context.TRANSACTION_TYPE_INACTIVE) {
                throw new IllegalStateException("createEcrEco requires a context with no active transaction");
            }

            String timestamp = Long.toString(System.currentTimeMillis(), 36);
            String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            String temporaryName = "SDXEC-TMP-" + organization + "-" + timestamp + "-" + nonce;

            ContextUtil.startTransaction(context, true);
            transactionStarted = true;

            DomainObject object = new DomainObject();
            object.createObject(context, "sdxECChangeAction", temporaryName, null, policy, null);
            String id = object.getId(context);
            if (id == null || id.trim().isEmpty()) {
                throw new IllegalStateException("Missing ID after creating " + changeKind);
            }

            DomainObject created = new DomainObject(id);
            created.setAttributeValue(context, "sdxECOrganization", organization);
            created.setAttributeValue(context, "sdxECType", changeKind);
            String name = created.getInfo(context, DomainObject.SELECT_NAME);
            String expectedName = changeKind + "-" + divisionCode + "[0-9]{6}([0-9]{4}|[A-Z][0-9]{3})";
            if (name == null || !name.matches(expectedName)) {
                throw new IllegalStateException("Create Action did not assign the expected number: " + name);
            }

            if (!context.commitWithCheck()) {
                throw new IllegalStateException("Could not commit " + changeKind + " creation");
            }
            transactionStarted = false;
            result.put("status", "SUCCESS");
            result.put("id", id);
        } catch (Exception failure) {
            logger.log(Level.WARNING, "Could not create " + changeKind + " for " + organization, failure);
        } finally {
            if (transactionStarted) {
                try {
                    if (context.getTransactionType() != Context.TRANSACTION_TYPE_INACTIVE) {
                        ContextUtil.abortTransaction(context);
                    }
                } catch (Exception rollbackFailure) {
                    logger.log(Level.SEVERE, "Could not roll back " + changeKind + " creation", rollbackFailure);
                }
            }
        }
        return result;
    }
}
