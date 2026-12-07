import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.util.ContextUtil;
import com.matrixone.apps.domain.util.MapList;
import com.matrixone.apps.library.Classification;
import com.matrixone.apps.library.LibraryCentralConstants;
import matrix.db.Context;
import matrix.db.JPO;
import matrix.util.StringList;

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

        Logger logger = Logger.getLogger("sdx.createEcrEco");
        if (args == null || args.length == 0) {
            return result;
        }

        Object unpacked;
        try {
            unpacked = JPO.unpackArgs(args);
        } catch (Exception failure) {
            logger.log(Level.WARNING, "Could not unpack ECR/ECO creation arguments", failure);
            return result;
        }
        if (!(unpacked instanceof java.util.Map<?, ?>)) {
            return result;
        }

        java.util.Map<?, ?> programMap = (java.util.Map<?, ?>) unpacked;
        Object division = programMap.get("organization");
        Object kind = programMap.get("changeKind");
        if (!(division instanceof String) || !(kind instanceof String)) {
            return result;
        }

        String organization = ((String) division).trim().toUpperCase(java.util.Locale.ROOT);
        String changeKind = ((String) kind).trim().toUpperCase(java.util.Locale.ROOT);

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

            StringList classSelects = new StringList();
            classSelects.add(DomainObject.SELECT_ID);
            MapList libraries = DomainObject.findObjects(context, "General Library",
                    "*", "*", "*", "*", "attribute[Title] == 'EC Library'", false, classSelects);
            if (libraries.size() != 1) {
                throw new IllegalStateException("Expected exactly one visible EC Library");
            }
            String libraryId = (String) ((java.util.Map<?, ?>) libraries.get(0)).get(DomainObject.SELECT_ID);
            if (libraryId == null || libraryId.isEmpty()) {
                throw new IllegalStateException("Missing EC Library ID");
            }

            String classCode = "EC_" + organization;
            String classWhere = "current == 'Active' && attribute[sdxClassCode] == '" + classCode + "'";
            MapList classes = new DomainObject(libraryId).getRelatedObjects(context,
                    LibraryCentralConstants.RELATIONSHIP_SUBCLASS, "General Class",
                    classSelects, null, false, true, (short) 1, classWhere, null, 2);
            if (classes.size() != 1) {
                throw new IllegalStateException("Expected exactly one active class for " + classCode);
            }
            String classId = (String) ((java.util.Map<?, ?>) classes.get(0)).get(DomainObject.SELECT_ID);
            if (classId == null || classId.isEmpty()) {
                throw new IllegalStateException("Missing class ID for " + classCode);
            }

            Classification classification = new Classification(classId);
            String classUsage = classification.getAttributeValue(context, LibraryCentralConstants.ATTRIBUTE_ClassUsage);
            if (!"Definition".equals(classUsage) && !"Standard".equals(classUsage)) {
                throw new IllegalStateException("Unsupported ClassUsage for " + classCode + ": " + classUsage);
            }
            String classificationRelationship = "Standard".equals(classUsage)
                    ? LibraryCentralConstants.RELATIONSHIP_STANDARD_CLASSIFIED_ITEM
                    : LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM;

            DomainObject object = new DomainObject();
            object.createObject(context, "sdxECChangeAction", temporaryName, null, policy, null);
            String id = object.getId(context);
            if (id == null || id.trim().isEmpty()) {
                throw new IllegalStateException("Missing ID after creating " + changeKind);
            }

            DomainObject created = new DomainObject(id);
            created.setAttributeValue(context, "sdxECOrganization", organization);
            created.setAttributeValue(context, "sdxECType", changeKind);
            created.setAttributeValue(context, "Synopsis", "REST 등록");
            String name = created.getInfo(context, DomainObject.SELECT_NAME);
            String expectedName = changeKind + "-" + divisionCode + "[0-9]{6}([0-9]{4}|[A-Z][0-9]{3})";
            if (name == null || !name.matches(expectedName)) {
                throw new IllegalStateException("Create Action did not assign the expected number: " + name);
            }

            classification.addClassifiedItems(context, new String[] {id}, classUsage);

            MapList assignedClasses = created.getRelatedObjects(context,
                    classificationRelationship, "General Class",
                    classSelects, null, true, false, (short) 1, "id == '" + classId + "'", null, 1);
            if (assignedClasses.isEmpty()) {
                throw new IllegalStateException(classUsage + " classification was not saved for " + classCode);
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
