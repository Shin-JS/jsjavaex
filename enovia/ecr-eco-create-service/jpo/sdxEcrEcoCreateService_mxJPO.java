import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.DomainRelationship;
import com.matrixone.apps.domain.util.ContextUtil;
import com.matrixone.apps.domain.util.MapList;
import com.matrixone.apps.library.Classification;
import com.matrixone.apps.library.LibraryCentralConstants;
import matrix.db.Context;
import matrix.db.JPO;
import matrix.util.StringList;

import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class sdxEcrEcoCreateService_mxJPO {
    public sdxEcrEcoCreateService_mxJPO(Context context, String[] args) {
    }

    public Map<String, String> createEcrEco(Context context, String[] args) {
        return create(context, args, false);
    }

    public Map<String, String> createFromSource(Context context, String[] args) {
        return create(context, args, true);
    }

    private Map<String, String> create(Context context, String[] args, boolean fromSource) {
        Map<String, String> result = new LinkedHashMap<>();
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
            logger.log(Level.WARNING, "Could not unpack creation arguments", failure);
            return result;
        }
        if (!(unpacked instanceof Map<?, ?>)) {
            return result;
        }

        Map<?, ?> programMap = (Map<?, ?>) unpacked;
        boolean transactionStarted = false;
        try {
            if (context.getTransactionType() != Context.TRANSACTION_TYPE_INACTIVE) {
                throw new IllegalStateException("Creation requires a context with no active transaction");
            }
            String changeKind = required(programMap.get("changeKind")).toUpperCase(java.util.Locale.ROOT);
            if (!"ECR".equals(changeKind) && !"ECO".equals(changeKind) && !(fromSource && "ECN".equals(changeKind))) {
                throw new IllegalArgumentException("Expected ECR, ECO or ECN");
            }
            String policy = "sdx" + changeKind;
            ContextUtil.startTransaction(context, true);
            transactionStarted = true;

            DomainObject source = null;
            Map<String, String[]> connections = Collections.emptyMap();
            String organization;
            if (fromSource) {
                source = new DomainObject(required(programMap.get("sourceId")));
                String sourcePolicy = source.getInfo(context, DomainObject.SELECT_POLICY);
                if (!"sdxECChangeAction".equals(source.getInfo(context, DomainObject.SELECT_TYPE))
                        || !("sdxECR".equals(sourcePolicy) || "sdxECO".equals(sourcePolicy))) {
                    throw new IllegalArgumentException("Expected an ECR or ECO source");
                }
                organization = required(source.getAttributeValue(context, "sdxECOrganization"));
                connections = selectedConnections(context, source.getId(context), programMap.get("connectionIds"));
            } else {
                organization = required(programMap.get("organization"));
            }
            organization = organization.toUpperCase(java.util.Locale.ROOT);
            String divisionCode;
            switch (organization) {
                case "MX": divisionCode = "W"; break;
                case "NW": divisionCode = "N"; break;
                case "VD": divisionCode = "V"; break;
                case "DA": divisionCode = "A"; break;
                case "HME": divisionCode = "H"; break;
                default: throw new IllegalArgumentException("Unknown organization");
            }

            String timestamp = Long.toString(System.currentTimeMillis(), 36);
            String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
            String temporaryName = "SDXEC-TMP-" + organization + "-" + timestamp + "-" + nonce;

            StringList classSelects = new StringList();
            classSelects.add(DomainObject.SELECT_ID);
            MapList libraries = DomainObject.findObjects(context, "General Library",
                    "*", "*", "*", "*", "attribute[Title] == 'EC Library'", false, classSelects);
            if (libraries.size() != 1) {
                throw new IllegalStateException("Expected exactly one visible EC Library");
            }
            String libraryId = (String) ((Map<?, ?>) libraries.get(0)).get(DomainObject.SELECT_ID);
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
            String classId = (String) ((Map<?, ?>) classes.get(0)).get(DomainObject.SELECT_ID);
            if (classId == null || classId.isEmpty()) {
                throw new IllegalStateException("Missing class ID for " + classCode);
            }

            Classification classification = new Classification(classId);
            String classUsage = classification.getAttributeValue(context, LibraryCentralConstants.ATTRIBUTE_ClassUsage);
            if (!"Definition".equals(classUsage)) {
                throw new IllegalStateException("Expected Definition ClassUsage for " + classCode + ": " + classUsage);
            }

            DomainObject object = new DomainObject();
            object.createObject(context, "sdxECChangeAction", temporaryName, null, policy, null);
            String id = object.getId(context);
            if (id == null || id.trim().isEmpty()) {
                throw new IllegalStateException("Missing ID after creating " + changeKind);
            }

            DomainObject created = new DomainObject(id);
            created.setAttributeValue(context, "sdxECOrganization", organization);
            created.setAttributeValue(context, "sdxECType", changeKind);
            if (!fromSource) created.setAttributeValue(context, "Synopsis", "REST 등록");
            String name = created.getInfo(context, DomainObject.SELECT_NAME);
            String expectedName = changeKind + "-" + divisionCode + "[0-9]{6}([0-9]{4}|[A-Z][0-9]{3})";
            if (name == null || !name.matches(expectedName)) {
                throw new IllegalStateException("Create Action did not assign the expected number: " + name);
            }

            classification.addClassifiedItems(context, new String[] {id}, classUsage);

            MapList assignedClasses = created.getRelatedObjects(context,
                    LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM, "General Class",
                    classSelects, null, true, false, (short) 1, "id == '" + classId + "'", null, 1);
            if (assignedClasses.isEmpty()) {
                throw new IllegalStateException(classUsage + " classification was not saved for " + classCode);
            }

            if (fromSource) {
                copyAttributes(context, source, created);
                moveConnections(context, source.getId(context), created, connections);
            }

            if (!context.commitWithCheck()) {
                throw new IllegalStateException("Could not commit " + changeKind + " creation");
            }
            transactionStarted = false;
            result.put("status", "SUCCESS");
            result.put("id", id);
            if (fromSource) {
                result.put("name", name);
                result.put("movedCount", Integer.toString(connections.size()));
            }
        } catch (Exception failure) {
            logger.log(Level.WARNING, "Could not create change action", failure);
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

    private static String required(Object value) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException("Expected a non-empty string");
        }
        return ((String) value).trim();
    }

    private static void copyAttributes(Context context, DomainObject source, DomainObject target) throws Exception {
        Map<?, ?> original = source.getAttributeMap(context);
        Map<?, ?> available = target.getAttributeMap(context);
        Map<String, String> values = new HashMap<>();
        for (Object key : original.keySet()) {
            String name = (String) key;
            if (!available.containsKey(name) || "sdxECType".equals(name) || "sdxECOrganization".equals(name)) continue;
            if (!name.startsWith("sdx") && !name.endsWith("CCMAttr") && !"Synopsis".equals(name)) continue;
            Object value = original.get(name);
            if (value != null && !value.equals(available.get(name))) values.put(name, (String) value);
        }
        if (!values.isEmpty()) target.setAttributeValues(context, values);
        String description = source.getInfo(context, DomainObject.SELECT_DESCRIPTION);
        if (description != null) target.setDescription(context, description);
    }

    // Store both endpoints so a stale selection cannot silently move a different connection.
    private static Map<String, String[]> selectedConnections(Context context, String sourceId, Object selection)
            throws Exception {
        if (!(selection instanceof List<?>)) throw new IllegalArgumentException("connectionIds must be a List");
        Map<String, String[]> selected = new LinkedHashMap<>();
        for (Object value : (List<?>) selection) {
            String id = required(value);
            if (selected.containsKey(id)) throw new IllegalArgumentException("Duplicate connection ID");
            String[] ends = endpoints(context, id);
            boolean from = sourceId.equals(ends[0]);
            boolean to = sourceId.equals(ends[1]);
            if (from == to) {
                throw new IllegalArgumentException("Exactly one endpoint must be the source");
            }
            selected.put(id, ends);
        }
        return selected;
    }

    private static String[] endpoints(Context context, String id) throws Exception {
        StringList fields = new StringList();
        fields.add("id");
        fields.add("type");
        fields.add("from.id");
        fields.add("to.id");
        MapList rows = DomainRelationship.getInfo(context, new String[] {id}, fields);
        if (rows.size() != 1) throw new IllegalArgumentException("Missing or ambiguous connection");
        Map<?, ?> row = (Map<?, ?>) rows.get(0);
        String type = required(row.get("type"));
        if (!id.equals(row.get("id")) || LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM.equals(type)
                || LibraryCentralConstants.RELATIONSHIP_SUBCLASS.equals(type)) {
            throw new IllegalArgumentException("Invalid connection or protected classification");
        }
        return new String[] {required(row.get("from.id")), required(row.get("to.id"))};
    }

    private static void moveConnections(Context context, String sourceId, DomainObject target,
                                        Map<String, String[]> selected) throws Exception {
        for (Map.Entry<String, String[]> entry : selected.entrySet()) {
            String id = entry.getKey();
            String[] ends = entry.getValue();
            if (!java.util.Arrays.equals(ends, endpoints(context, id))) {
                throw new IllegalStateException("Connection changed before transfer");
            }
            boolean from = sourceId.equals(ends[0]);
            if (from) DomainRelationship.setFromObject(context, id, target);
            else DomainRelationship.setToObject(context, id, target);
            String[] actual = endpoints(context, id);
            if (!target.getId(context).equals(actual[from ? 0 : 1])
                    || !ends[from ? 1 : 0].equals(actual[from ? 1 : 0])) {
                throw new IllegalStateException("Connection transfer failed");
            }
        }
    }
}
