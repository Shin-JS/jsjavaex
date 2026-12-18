import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.DomainRelationship;
import com.matrixone.apps.domain.util.ContextUtil;
import com.matrixone.apps.domain.util.MapList;
import com.matrixone.apps.library.Classification;
import com.matrixone.apps.library.LibraryCentralConstants;
import matrix.db.Context;
import matrix.db.JPO;
import matrix.util.StringList;

import java.io.StringReader;
import javax.swing.text.Element;
import javax.swing.text.ElementIterator;
import javax.swing.text.html.HTML;
import javax.swing.text.html.HTMLDocument;
import javax.swing.text.html.HTMLEditorKit;
import javax.swing.text.html.parser.ParserDelegator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.logging.Level;
import java.util.logging.Logger;

public class sdxEcCreateFromSource_mxJPO {
    private static final List<String> POLICIES = Arrays.asList("sdxECR", "sdxECO", "sdxECN");
    private static final List<String> COPY_STAGES = Arrays.asList(
            "SOURCE", "CLASS_LOOKUP", "CREATE", "NUMBERING", "CLASSIFICATION", "COPY_ATTRIBUTES");
    private static final int BATCH_SIZE = 500;
    private static final String ATTACHMENT_REL = "Related Item";
    private static final String PROCESS_STEP = "sdxECProcessStep";
    private static final List<String> RICH_FIELDS = Arrays.asList(
            "sdxECPlan", "sdxECReason", "sdxECCondition");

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
            if (!POLICIES.contains("sdx" + changeKind)) {
                throw new IllegalArgumentException("Expected ECR, ECO or ECN");
            }
            ContextUtil.startTransaction(context, true);
            transactionStarted = true;

            result.put("failedStage", "SOURCE");
            Object sourceKey = programMap.get("sourceId");
            if (!(sourceKey instanceof String) || ((String) sourceKey).trim().isEmpty()) {
                throw new IllegalArgumentException("Missing sourceId");
            }
            DomainObject source = new DomainObject(((String) sourceKey).trim());
            String sourcePolicy = source.getInfo(context, DomainObject.SELECT_POLICY);
            if (!"sdxECChangeAction".equals(source.getInfo(context, DomainObject.SELECT_TYPE))
                    || !POLICIES.contains(sourcePolicy)) {
                throw new IllegalArgumentException("Expected an ECR, ECO or ECN source");
            }

            // Snapshot the selected connections before the Create Action can change them.
            result.put("failedStage", "CONNECTION_SELECTION");
            Object requestedType = programMap.get("relationshipType");
            if (!"sdxECBSheetItem".equals(requestedType) && !"sdxECBSheetBOM".equals(requestedType)) {
                throw new IllegalArgumentException("Expected sdxECBSheetItem or sdxECBSheetBOM");
            }
            String relationshipType = (String) requestedType;
            Object ids = programMap.get("targetObjectIds");
            if (ids instanceof String) ids = Arrays.asList(((String) ids).split(",", -1));
            if (!(ids instanceof List<?>) || ((List<?>) ids).isEmpty()) {
                throw new IllegalArgumentException("Select at least one target object");
            }
            List<?> peers = (List<?>) ids;
            if (programMap.containsKey("targetObjectCount")
                    && !String.valueOf(peers.size()).equals(String.valueOf(programMap.get("targetObjectCount")))) {
                throw new IllegalArgumentException("Target object count mismatch");
            }
            Map<String, String> byTarget = new LinkedHashMap<>();
            for (Object peer : peers) {
                if (!(peer instanceof String) || ((String) peer).trim().isEmpty()) {
                    throw new IllegalArgumentException("Missing target object ID");
                }
                byTarget.put(((String) peer).trim(), null);
            }

            StringList busFields = new StringList();
            busFields.add(DomainObject.SELECT_ID);
            StringList relFields = new StringList();
            relFields.add("id[connection]");
            MapList links = source.getRelatedObjects(context, relationshipType, "*",
                    busFields, relFields, true, true, (short) 1, null, null, 0);
            for (Object link : links) {
                Map<?, ?> row = (Map<?, ?>) link;
                String peer = (String) row.get(DomainObject.SELECT_ID);
                if (!byTarget.containsKey(peer)) continue;
                String relId = (String) row.get("id[connection]");
                if (relId == null || relId.trim().isEmpty() || byTarget.put(peer, relId) != null) {
                    throw new IllegalArgumentException("Missing or ambiguous connection for target: " + peer);
                }
            }
            HashSet<String> originalIds = new HashSet<>(byTarget.values());
            if (originalIds.contains(null) || originalIds.size() != byTarget.size()) {
                throw new IllegalArgumentException("Expected one unique connection per selected target");
            }
            StringList fields = new StringList();
            fields.add("id");
            fields.add("type");
            fields.add("from.id");
            fields.add("to.id");

            String sourceId = source.getInfo(context, DomainObject.SELECT_ID);
            Map<String, String[]> connections = new LinkedHashMap<>();
            String[] connectionIds = byTarget.values().toArray(new String[0]);
            for (int start = 0; start < connectionIds.length; start += BATCH_SIZE) {
                int end = Math.min(start + BATCH_SIZE, connectionIds.length);
                String[] batch = Arrays.copyOfRange(connectionIds, start, end);
                HashSet<String> pending = new HashSet<>(Arrays.asList(batch));
                MapList rows = DomainRelationship.getInfo(context, batch, fields);
                for (Object item : rows) {
                    Map<?, ?> row = (Map<?, ?>) item;
                    String relId = (String) row.get("id");
                    if (!pending.remove(relId)) throw new IllegalStateException("Unexpected connection: " + relId);
                    String type = (String) row.get("type");
                    String from = (String) row.get("from.id");
                    String to = (String) row.get("to.id");
                    if (!relationshipType.equals(type)) {
                        throw new IllegalArgumentException("Relationship type mismatch: " + relId);
                    }
                    if (from == null || from.trim().isEmpty() || to == null || to.trim().isEmpty()
                            || sourceId.equals(from) == sourceId.equals(to)) {
                        throw new IllegalArgumentException("Exactly one endpoint must be the source");
                    }
                    String target = sourceId.equals(from) ? to : from;
                    if (!relId.equals(byTarget.get(target))) {
                        throw new IllegalStateException("Target changed during selection: " + relId);
                    }
                    connections.put(relId, new String[] {from, to, type});
                }
                if (!pending.isEmpty()) throw new IllegalStateException("Missing connection: " + pending.iterator().next());
            }

            Map<String, Object> copy = new HashMap<>();
            copy.put("sourceId", sourceId);
            copy.put("targetPolicy", "sdx" + changeKind);
            boolean ecnSplit = "sdxECN".equals(sourcePolicy) && "ECN".equals(changeKind);
            String maturity = null;
            String processStep = null;
            LinkedHashSet<String> documents = new LinkedHashSet<>();
            if (ecnSplit) {
                result.put("failedStage", "SOURCE");
                maturity = source.getInfo(context, DomainObject.SELECT_CURRENT);
                processStep = source.getAttributeValue(context, PROCESS_STEP);
                if (maturity == null || maturity.trim().isEmpty() || processStep == null) {
                    throw new IllegalStateException("Missing ECN maturity or process step");
                }
                copy.put("ecnSplit", true);
                // Snapshot only outgoing document links before any Create or disconnect triggers.
                result.put("failedStage", "COPY_ATTACHMENTS");
                MapList attachments = source.getRelatedObjects(context, ATTACHMENT_REL, "Document",
                        busFields, null, false, true, (short) 1, null, null, 0);
                for (Object row : attachments) {
                    String docId = (String) ((Map<?, ?>) row).get(DomainObject.SELECT_ID);
                    if (docId == null || docId.trim().isEmpty()) throw new IllegalStateException("Missing document ID");
                    documents.add(docId);
                }
            }
            result.put("failedStage", "CREATE");
            String id = createBusFromSource(context, JPO.packArgs(copy));
            DomainObject created = new DomainObject(id);
            String name = created.getInfo(context, DomainObject.SELECT_NAME);

            result.put("failedStage", "MOVE_CONNECTIONS");
            Map<String, Object> move = new HashMap<>();
            move.put("sourceId", sourceId);
            move.put("targetId", id);
            move.put("relationshipType", relationshipType);
            move.put("targetObjectIds", new ArrayList<>(byTarget.keySet()));
            move.put("expectedConnections", connections);
            int movedCount = moveRelationships(context, JPO.packArgs(move));

            if (ecnSplit) {
                if (!documents.isEmpty()) {
                    result.put("failedStage", "COPY_ATTACHMENTS");
                    LinkedHashSet<String> missing = new LinkedHashSet<>(documents);
                    MapList existing = created.getRelatedObjects(context, ATTACHMENT_REL, "Document",
                            busFields, null, false, true, (short) 1, null, null, 0);
                    for (Object row : existing) missing.remove(((Map<?, ?>) row).get(DomainObject.SELECT_ID));
                    if (!missing.isEmpty()) {
                        DomainRelationship.connect(context, created, ATTACHMENT_REL, true, missing.toArray(new String[0]));
                    }
                }

                // Finish all edits before transitioning to a potentially read-only state.
                result.put("failedStage", "COPY_MATURITY");
                if (!maturity.equals(created.getInfo(context, DomainObject.SELECT_CURRENT))) {
                    created.setState(context, maturity);
                }
                if (!maturity.equals(created.getInfo(context, DomainObject.SELECT_CURRENT))
                        || !processStep.equals(created.getAttributeValue(context, PROCESS_STEP))) {
                    throw new IllegalStateException("ECN maturity or process step changed during split");
                }
                if (!documents.isEmpty()) {
                    result.put("failedStage", "COPY_ATTACHMENTS");
                    for (DomainObject owner : new DomainObject[] {source, created}) {
                        HashSet<String> missing = new HashSet<>(documents);
                        MapList saved = owner.getRelatedObjects(context, ATTACHMENT_REL, "Document",
                                busFields, null, false, true, (short) 1, null, null, 0);
                        for (Object row : saved) missing.remove(((Map<?, ?>) row).get(DomainObject.SELECT_ID));
                        if (!missing.isEmpty()) throw new IllegalStateException("Missing ECN attachment after split");
                    }
                }
            }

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
            if ("CREATE".equals(stage) && failure.getCause() != null && COPY_STAGES.contains(failure.getMessage())) {
                stage = failure.getMessage();
                result.put("failedStage", stage);
            }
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

    /** Copy the source classification and attributes into a new policy. Caller owns the transaction. */
    public String createBusFromSource(Context context, String[] args) throws Exception {
        if (context.getTransactionType() != Context.TRANSACTION_TYPE_UPDATE) {
            throw new IllegalStateException("The caller must start an update transaction");
        }
        if (args == null || args.length == 0) throw new IllegalArgumentException("Missing arguments");
        Object unpacked = JPO.unpackArgs(args);
        if (!(unpacked instanceof Map<?, ?>)) throw new IllegalArgumentException("Expected a packed Map");
        Map<?, ?> input = (Map<?, ?>) unpacked;
        String sourceId = (String) input.get("sourceId");
        if (sourceId == null || sourceId.trim().isEmpty()) throw new IllegalArgumentException("Missing sourceId");
        DomainObject source = new DomainObject(sourceId.trim());
        String policy = (String) input.get("targetPolicy");
        if (policy != null) policy = policy.trim();
        if (!POLICIES.contains(policy)) throw new IllegalArgumentException("Expected sdxECR, sdxECO or sdxECN");
        String changeKind = policy.substring(3);
        String stage = "SOURCE";
        try {
            if (!"sdxECChangeAction".equals(source.getInfo(context, DomainObject.SELECT_TYPE))
                    || !POLICIES.contains(source.getInfo(context, DomainObject.SELECT_POLICY))) {
                throw new IllegalArgumentException("Expected an ECR, ECO or ECN source");
            }
            String organization = source.getAttributeValue(context, "sdxECOrganization");
            if (organization == null) throw new IllegalArgumentException("Missing sdxECOrganization");
            organization = organization.trim().toUpperCase(java.util.Locale.ROOT);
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

            stage = "CLASS_LOOKUP";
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

            // Include the division class even for a legacy source without a classification.
            LinkedHashSet<String> classIds = new LinkedHashSet<>();
            classIds.add(classId);
            MapList sourceClasses = source.getRelatedObjects(context,
                    LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM, "General Class",
                    classSelects, null, true, false, (short) 1, null, null, 0);
            for (Object item : sourceClasses) {
                String sourceClassId = (String) ((Map<?, ?>) item).get(DomainObject.SELECT_ID);
                if (sourceClassId == null || sourceClassId.trim().isEmpty()) {
                    throw new IllegalStateException("Missing source classification ID");
                }
                classIds.add(sourceClassId);
            }

            stage = "CREATE";
            DomainObject object = new DomainObject();
            object.createObject(context, "sdxECChangeAction", temporaryName, null, policy, null);
            String id = object.getInfo(context, DomainObject.SELECT_ID);
            if (id == null || id.trim().isEmpty()) {
                throw new IllegalStateException("Missing ID after creating " + changeKind);
            }

            DomainObject created = new DomainObject(id);
            stage = "NUMBERING";
            String name = created.getInfo(context, DomainObject.SELECT_NAME);
            String expectedName = changeKind + "-" + divisionCode + "[0-9]{6}([0-9]{4}|[A-Z][0-9]{3})";
            if (name == null || !name.matches(expectedName)) {
                throw new IllegalStateException("Create Action did not assign the expected number: " + name);
            }

            stage = "CLASSIFICATION";
            // A Create Action may already have assigned one of the source classes.
            HashSet<String> existingClasses = new HashSet<>();
            MapList initial = created.getRelatedObjects(context,
                    LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM, "General Class",
                    classSelects, null, true, false, (short) 1, null, null, 0);
            for (Object item : initial) {
                existingClasses.add((String) ((Map<?, ?>) item).get(DomainObject.SELECT_ID));
            }
            HashSet<String> expectedClasses = new HashSet<>();
            for (String currentClassId : classIds) {
                Classification classification = new Classification(currentClassId);
                String usage = classification.getAttributeValue(context, LibraryCentralConstants.ATTRIBUTE_ClassUsage);
                if (!"Definition".equals(usage)) {
                    if (classId.equals(currentClassId)) throw new IllegalStateException("Expected Definition for " + classCode);
                    continue;
                }
                expectedClasses.add(currentClassId);
                if (!existingClasses.contains(currentClassId)) {
                    classification.addClassifiedItems(context, new String[] {id}, usage);
                }
            }
            MapList assigned = created.getRelatedObjects(context,
                    LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM, "General Class",
                    classSelects, null, true, false, (short) 1, null, null, 0);
            for (Object item : assigned) {
                expectedClasses.remove(((Map<?, ?>) item).get(DomainObject.SELECT_ID));
            }
            if (!expectedClasses.isEmpty()) throw new IllegalStateException("Missing classifications: " + expectedClasses);

            stage = "COPY_ATTRIBUTES";
            Map<?, ?> original = source.getAttributeMap(context);
            Map<?, ?> available = created.getAttributeMap(context);
            Map<String, Object> values = new HashMap<>();
            Map<String, StringList> expectedLists = new HashMap<>();
            for (Object key : original.keySet()) {
                if (!(key instanceof String) || !available.containsKey(key)) continue;
                String attrName = (String) key;
                // These fields are initialized for the new change.
                if ("sdxECType".equals(attrName) || "sdxECOrganization".equals(attrName)
                        || PROCESS_STEP.equals(attrName)) continue;
                Object raw = original.get(attrName);
                if (raw == null) continue;
                if (raw instanceof StringList) {
                    StringList selected = (StringList) raw;
                    expectedLists.put(attrName, selected);
                    Object current = available.get(attrName);
                    if (selected.equals(current) || (selected.isEmpty() && "".equals(current))) continue;
                    StringList copy = new StringList();
                    copy.addAll(selected);
                    values.put(attrName, copy);
                } else if (raw instanceof String) {
                    if (!raw.equals(available.get(attrName))) values.put(attrName, raw);
                } else {
                    throw new IllegalArgumentException("Unsupported value type for " + attrName);
                }
            }
            // Derive plain text last so stale source Text fields cannot override the HTML.
            for (String attrName : RICH_FIELDS) {
                String textName = attrName + "Text";
                if (!available.containsKey(attrName) || !available.containsKey(textName)
                        || original.get(attrName) == null) continue;
                HTMLDocument document = new HTMLDocument();
                // Parse text only, without loading stylesheets or resolving a base URL.
                Object richValue = original.get(attrName);
                if (richValue instanceof StringList) {
                    StringList entries = (StringList) richValue;
                    if (entries.size() > 1) throw new IllegalArgumentException("Multiple HTML values for " + attrName);
                    richValue = entries.isEmpty() ? "" : entries.get(0);
                }
                String html = ((String) richValue)
                        .replaceAll("(?is)<style\\b[^>]*>.*?</style\\s*>", "")
                        .replaceAll("(?is)<(?:link|base)\\b[^>]*>", "");
                HTMLEditorKit.ParserCallback reader = document.getReader(0);
                new ParserDelegator().parse(new StringReader(html), reader, true);
                reader.flush();
                StringBuilder buffer = new StringBuilder();
                ElementIterator elements = new ElementIterator(document);
                for (Element element = elements.next(); element != null; element = elements.next()) {
                    if (!element.isLeaf()) continue;
                    String tag = element.getName();
                    if (HTML.Tag.BR.toString().equals(tag)) {
                        buffer.append('\n');
                    } else if (HTML.Tag.CONTENT.toString().equals(tag)) {
                        int start = element.getStartOffset();
                        int end = Math.min(element.getEndOffset(), document.getLength());
                        if (end <= start) continue;
                        String part = document.getText(start, end - start);
                        if ("\n".equals(part) && buffer.length() > 0
                                && buffer.charAt(buffer.length() - 1) == '\n') continue;
                        buffer.append(part);
                    }
                }
                String text = buffer.toString().replace('\u00a0', ' ').trim();
                if (text.equals(available.get(textName))) values.remove(textName);
                else values.put(textName, text);
            }
            values.put("sdxECOrganization", organization);
            values.put("sdxECType", changeKind);
            boolean ecnSplit = Boolean.TRUE.equals(input.get("ecnSplit")) && "sdxECN".equals(policy)
                    && "sdxECN".equals(source.getInfo(context, DomainObject.SELECT_POLICY));
            String processStep = ecnSplit ? source.getAttributeValue(context, PROCESS_STEP) : "STEP1";
            values.put(PROCESS_STEP, processStep);
            created.setAttributeValues(context, values);
            if (!expectedLists.isEmpty()) {
                Map<?, ?> savedAttributes = created.getAttributeMap(context);
                for (Map.Entry<String, StringList> entry : expectedLists.entrySet()) {
                    Object saved = savedAttributes.get(entry.getKey());
                    StringList expected = entry.getValue();
                    if (!expected.equals(saved) && !(expected.isEmpty() && "".equals(saved))) {
                        throw new IllegalStateException("Multi-value attribute mismatch: " + entry.getKey());
                    }
                }
            }
            String description = source.getInfo(context, DomainObject.SELECT_DESCRIPTION);
            if (description != null) created.setDescription(context, description);
            return id;
        } catch (Exception failure) {
            // Keep the stage code separate from the original exception and its diagnostic message.
            throw new Exception(stage, failure);
        }
    }

    /** Move existing BSheet links without creating a Bus. Caller owns the transaction. */
    public Integer moveRelationships(Context context, String[] args) throws Exception {
        if (context.getTransactionType() != Context.TRANSACTION_TYPE_UPDATE) {
            throw new IllegalStateException("The caller must start an update transaction");
        }
        if (args == null || args.length == 0) throw new IllegalArgumentException("Missing arguments");
        Object unpacked = JPO.unpackArgs(args);
        if (!(unpacked instanceof Map<?, ?>)) throw new IllegalArgumentException("Expected a packed Map");
        Map<?, ?> input = (Map<?, ?>) unpacked;
        String sourceId = (String) input.get("sourceId");
        if (sourceId == null || sourceId.trim().isEmpty()) throw new IllegalArgumentException("Missing sourceId");
        DomainObject source = new DomainObject(sourceId.trim());
        String targetId = (String) input.get("targetId");
        if (targetId == null || targetId.trim().isEmpty()) throw new IllegalArgumentException("Missing targetId");
        DomainObject target = new DomainObject(targetId.trim());
        for (DomainObject change : new DomainObject[] {source, target}) {
            if (!"sdxECChangeAction".equals(change.getInfo(context, DomainObject.SELECT_TYPE))
                    || !POLICIES.contains(change.getInfo(context, DomainObject.SELECT_POLICY))) {
                throw new IllegalArgumentException("Expected an ECR, ECO or ECN");
            }
        }
        sourceId = source.getInfo(context, DomainObject.SELECT_ID);

        // Resolve the current links even when called independently of createFromSource.
        Object requestedType = input.get("relationshipType");
        if (!"sdxECBSheetItem".equals(requestedType) && !"sdxECBSheetBOM".equals(requestedType)) {
            throw new IllegalArgumentException("Expected sdxECBSheetItem or sdxECBSheetBOM");
        }
        String relationshipType = (String) requestedType;
        Object ids = input.get("targetObjectIds");
        if (ids instanceof String) ids = Arrays.asList(((String) ids).split(",", -1));
        if (!(ids instanceof List<?>) || ((List<?>) ids).isEmpty()) {
            throw new IllegalArgumentException("Select at least one target object");
        }
        List<?> peers = (List<?>) ids;
        if (input.containsKey("targetObjectCount")
                && !String.valueOf(peers.size()).equals(String.valueOf(input.get("targetObjectCount")))) {
            throw new IllegalArgumentException("Target object count mismatch");
        }
        Map<String, String> byTarget = new LinkedHashMap<>();
        for (Object peer : peers) {
            if (!(peer instanceof String) || ((String) peer).trim().isEmpty()) {
                throw new IllegalArgumentException("Missing target object ID");
            }
            byTarget.put(((String) peer).trim(), null);
        }

        StringList busFields = new StringList();
        busFields.add(DomainObject.SELECT_ID);
        StringList relFields = new StringList();
        relFields.add("id[connection]");
        MapList links = source.getRelatedObjects(context, relationshipType, "*",
                busFields, relFields, true, true, (short) 1, null, null, 0);
        for (Object link : links) {
            Map<?, ?> row = (Map<?, ?>) link;
            String peer = (String) row.get(DomainObject.SELECT_ID);
            if (!byTarget.containsKey(peer)) continue;
            String relId = (String) row.get("id[connection]");
            if (relId == null || relId.trim().isEmpty() || byTarget.put(peer, relId) != null) {
                throw new IllegalArgumentException("Missing or ambiguous connection for target: " + peer);
            }
        }
        HashSet<String> originalIds = new HashSet<>(byTarget.values());
        if (originalIds.contains(null) || originalIds.size() != byTarget.size()) {
            throw new IllegalArgumentException("Expected one unique connection per selected target");
        }
        StringList fields = new StringList();
        fields.add("id");
        fields.add("type");
        fields.add("from.id");
        fields.add("to.id");

        String destinationId = target.getInfo(context, DomainObject.SELECT_ID);
        if (sourceId.equals(destinationId) || byTarget.containsKey(destinationId)) {
            throw new IllegalArgumentException("Destination must differ from the source and selected peers");
        }
        MapList existing = target.getRelatedObjects(context, relationshipType, "*",
                busFields, relFields, true, true, (short) 1, null, null, 0);
        for (Object link : existing) {
            if (byTarget.containsKey(((Map<?, ?>) link).get(DomainObject.SELECT_ID))) {
                throw new IllegalArgumentException("Selected peer already connected to destination");
            }
        }

        Map<String, String[]> replacements = new LinkedHashMap<>();
        Map<String, Map<?, ?>> savedAttributes = new HashMap<>();
        Map<?, ?> expectedConnections = (Map<?, ?>) input.get("expectedConnections");
        if (expectedConnections != null && !originalIds.equals(expectedConnections.keySet())) {
            throw new IllegalStateException("Selected connections changed during creation");
        }
        // A previous move can trigger a change to a later connection.
        for (Map.Entry<String, String> entry : byTarget.entrySet()) {
            String peerId = entry.getKey();
            String relId = entry.getValue();
            MapList rows = DomainRelationship.getInfo(context, new String[] {relId}, fields);
            if (rows.size() != 1) throw new IllegalStateException("Missing or ambiguous connection");
            Map<?, ?> row = (Map<?, ?>) rows.get(0);
            String from = (String) row.get("from.id");
            String to = (String) row.get("to.id");
            boolean sourceFrom = sourceId.equals(from);
            if (!relId.equals(row.get("id")) || !relationshipType.equals(row.get("type"))
                    || sourceFrom == sourceId.equals(to) || !peerId.equals(sourceFrom ? to : from)) {
                throw new IllegalStateException("Invalid endpoints for connection: " + relId);
            }
            if (expectedConnections != null) {
                String[] ends = (String[]) expectedConnections.get(relId);
                if (!from.equals(ends[0]) || !to.equals(ends[1]) || !relationshipType.equals(ends[2])) {
                    throw new IllegalStateException("Connection changed before transfer: " + relId);
                }
            }
            Map<?, ?> attributes = new HashMap<>(new DomainRelationship(relId).getAttributeMap(context, true));
            DomainRelationship.disconnect(context, relId);
            Map<?, ?> connected = DomainRelationship.connect(context, target, relationshipType,
                    sourceFrom, new String[] {peerId});
            String newRelId = (String) connected.get(peerId);
            if (newRelId == null || newRelId.trim().isEmpty() || originalIds.contains(newRelId)
                    || replacements.containsKey(newRelId)) {
                throw new IllegalStateException("Invalid replacement for connection: " + relId);
            }
            if (!attributes.isEmpty()) {
                DomainRelationship replacement = new DomainRelationship(newRelId);
                Map<?, ?> defaults = replacement.getAttributeMap(context, true);
                Map<String, Object> changes = new HashMap<>();
                for (Map.Entry<?, ?> attribute : attributes.entrySet()) {
                    String key = (String) attribute.getKey();
                    if (!java.util.Objects.equals(attribute.getValue(), defaults.get(key))) {
                        changes.put(key, attribute.getValue());
                    }
                }
                if (!changes.isEmpty()) replacement.setAttributeValues(context, changes);
                savedAttributes.put(newRelId, attributes);
            }
            replacements.put(newRelId, new String[] {
                    sourceFrom ? destinationId : from, sourceFrom ? to : destinationId, relationshipType});
        }

        // A trigger may have reattached a selected target to the source.
        MapList remaining = source.getRelatedObjects(context, relationshipType, "*",
                busFields, relFields, true, true, (short) 1, null, null, 0);
        for (Object link : remaining) {
            if (byTarget.containsKey(((Map<?, ?>) link).get(DomainObject.SELECT_ID))) {
                throw new IllegalStateException("Selected target still connected to source");
            }
        }

        String[] connectionIds = replacements.keySet().toArray(new String[0]);
        // Verify every expected endpoint after all moves, before the single commit.
        for (int start = 0; start < connectionIds.length; start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, connectionIds.length);
            String[] batch = Arrays.copyOfRange(connectionIds, start, end);
            HashSet<String> pending = new HashSet<>(Arrays.asList(batch));
            MapList rows = DomainRelationship.getInfo(context, batch, fields);
            for (Object item : rows) {
                Map<?, ?> row = (Map<?, ?>) item;
                String relId = (String) row.get("id");
                if (!pending.remove(relId)) throw new IllegalStateException("Unexpected connection: " + relId);
                String[] expected = replacements.get(relId);
                if (!expected[2].equals(row.get("type")) || !expected[0].equals(row.get("from.id"))
                        || !expected[1].equals(row.get("to.id"))) {
                    throw new IllegalStateException("Connection transfer failed: " + relId);
                }
                Map<?, ?> saved = savedAttributes.get(relId);
                if (saved != null && !new DomainRelationship(relId).getAttributeMap(context, true)
                        .entrySet().containsAll(saved.entrySet())) {
                    throw new IllegalStateException("Connection attributes changed: " + relId);
                }
            }
            if (!pending.isEmpty()) throw new IllegalStateException("Missing connection: " + pending.iterator().next());
        }
        return replacements.size();
    }
}
