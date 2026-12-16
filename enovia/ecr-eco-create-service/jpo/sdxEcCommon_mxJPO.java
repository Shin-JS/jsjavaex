import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.DomainRelationship;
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
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

/** All mutations participate in the calling business operation's update transaction. */
public class sdxEcCommon_mxJPO {
    private static final int BATCH_SIZE = 500;
    private static final List<String> RICH_FIELDS = Arrays.asList(
            "sdxECPlan", "sdxECReason", "sdxECCondition");

    public sdxEcCommon_mxJPO(Context context, String[] args) {
    }

    /** Copy one change without requiring or moving any BSheet connection. */
    public String createBusFromSource(Context context, String sourceId, String targetPolicy) throws Exception {
        return createBusFromSource(context, requireChange(context, sourceId), targetPolicy, stage -> {});
    }

    public String createBusFromSource(Context context, String[] args) throws Exception {
        Map<?, ?> input = unpack(args);
        return createBusFromSource(context, requiredString(input.get("sourceId"), "sourceId"),
                requiredString(input.get("targetPolicy"), "targetPolicy"));
    }

    /** Move selected peers between existing changes without creating a Bus. */
    public int moveRelationships(Context context, String sourceId, String targetId,
                                 String relationshipType, List<String> targetObjectIds) throws Exception {
        DomainObject source = requireChange(context, sourceId);
        ConnectionSelection selected = selectRelationships(context, source, relationshipType, targetObjectIds);
        return moveRelationships(context, selected, targetId);
    }

    public Integer moveRelationships(Context context, String[] args) throws Exception {
        Map<?, ?> input = unpack(args);
        DomainObject source = requireChange(context, input.get("sourceId"));
        String targetId = requiredString(input.get("targetId"), "targetId");
        return moveRelationships(context, selectRelationships(context, source, input), targetId);
    }

    private static Map<?, ?> unpack(String[] args) throws Exception {
        if (args == null || args.length == 0) throw new IllegalArgumentException("Missing arguments");
        Object input = JPO.unpackArgs(args);
        if (!(input instanceof Map<?, ?>)) throw new IllegalArgumentException("Expected a packed Map");
        return (Map<?, ?>) input;
    }

    private static String requiredString(Object value, String field) {
        if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
            throw new IllegalArgumentException("Missing " + field);
        }
        return ((String) value).trim();
    }

    private static void requireUpdate(Context context) throws Exception {
        if (context.getTransactionType() != Context.TRANSACTION_TYPE_UPDATE) {
            throw new IllegalStateException("The caller must start an update transaction");
        }
    }

    private static boolean isChangePolicy(String policy) {
        return "sdxECR".equals(policy) || "sdxECO".equals(policy) || "sdxECN".equals(policy);
    }

    DomainObject requireChange(Context context, Object id) throws Exception {
        DomainObject change = new DomainObject(requiredString(id, "change ID"));
        if (!"sdxECChangeAction".equals(change.getInfo(context, DomainObject.SELECT_TYPE))
                || !isChangePolicy(change.getInfo(context, DomainObject.SELECT_POLICY))) {
            throw new IllegalArgumentException("Expected an ECR, ECO or ECN");
        }
        return change;
    }

    // The split entry point also reports the failing creation stage to its caller.
    String createBusFromSource(Context context, DomainObject source, String targetPolicy,
                               Consumer<String> stage) throws Exception {
        requireUpdate(context);
        stage.accept("INPUT");
        String policy = requiredString(targetPolicy, "targetPolicy");
        if (!isChangePolicy(policy)) throw new IllegalArgumentException("Expected sdxECR, sdxECO or sdxECN");
        String changeKind = policy.substring(3);
        stage.accept("SOURCE");
        String organization = requiredString(source.getAttributeValue(context, "sdxECOrganization"),
                "sdxECOrganization").toUpperCase(java.util.Locale.ROOT);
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

        stage.accept("CLASS_LOOKUP");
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

        stage.accept("CREATE");
        DomainObject object = new DomainObject();
        object.createObject(context, "sdxECChangeAction", temporaryName, null, policy, null);
        String id = object.getId(context);
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalStateException("Missing ID after creating " + changeKind);
        }

        DomainObject created = new DomainObject(id);
        stage.accept("NUMBERING");
        String name = created.getInfo(context, DomainObject.SELECT_NAME);
        String expectedName = changeKind + "-" + divisionCode + "[0-9]{6}([0-9]{4}|[A-Z][0-9]{3})";
        if (name == null || !name.matches(expectedName)) {
            throw new IllegalStateException("Create Action did not assign the expected number: " + name);
        }

        stage.accept("CLASSIFICATION");
        classification.addClassifiedItems(context, new String[] {id}, classUsage);

        MapList assignedClasses = created.getRelatedObjects(context,
                LibraryCentralConstants.RELATIONSHIP_CLASSIFIED_ITEM, "General Class",
                classSelects, null, true, false, (short) 1, "id == '" + classId + "'", null, 1);
        if (assignedClasses.isEmpty()) {
            throw new IllegalStateException(classUsage + " classification was not saved for " + classCode);
        }

        stage.accept("COPY_ATTRIBUTES");
        copyAttributes(context, source, created, organization, changeKind);
        return id;
    }

    private void copyAttributes(Context context, DomainObject source, DomainObject created,
                                String organization, String changeKind) throws Exception {
        Map<?, ?> original = source.getAttributeMap(context);
        Map<?, ?> available = created.getAttributeMap(context);
        Map<String, Object> values = new HashMap<>();
        Map<String, StringList> expectedLists = new HashMap<>();
        for (Object key : original.keySet()) {
            if (!(key instanceof String) || !available.containsKey(key)) continue;
            String attrName = (String) key;
            // These fields are initialized for the new change.
            if ("sdxECType".equals(attrName) || "sdxECOrganization".equals(attrName)
                    || "sdxECProcessStep".equals(attrName)) continue;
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
        values.put("sdxECProcessStep", "STEP1");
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
    }

    ConnectionSelection selectRelationships(Context context, DomainObject source, Map<?, ?> programMap)
            throws Exception {
        Object selection = programMap.get("targetObjectIds");
        List<?> selectionValues;
        if (selection instanceof String) {
            String csv = ((String) selection).trim();
            selectionValues = csv.isEmpty() ? java.util.Collections.emptyList() : Arrays.asList(csv.split(",", -1));
        } else if (selection instanceof List<?>) {
            selectionValues = (List<?>) selection;
        } else {
            throw new IllegalArgumentException("targetObjectIds must be a List or comma-separated string");
        }

        // UM5Tools can send the original count before the potentially long ID string.
        if (programMap.containsKey("targetObjectCount")
                && !Integer.toString(selectionValues.size()).equals(String.valueOf(programMap.get("targetObjectCount")))) {
            throw new IllegalArgumentException("Target object count mismatch");
        }

        return selectRelationships(context, source, programMap.get("relationshipType"), selectionValues);
    }

    private ConnectionSelection selectRelationships(Context context, DomainObject source, Object requestedType,
                                                      List<?> selectionValues) throws Exception {
        if (selectionValues == null || selectionValues.isEmpty()) {
            throw new IllegalArgumentException("Select at least one target object");
        }
        String sourceId = source.getId(context);
        Map<String, String> byTarget = new LinkedHashMap<>();
        for (Object value : selectionValues) {
            if (!(value instanceof String) || ((String) value).trim().isEmpty()) {
                throw new IllegalArgumentException("Missing target object ID");
            }
            byTarget.put(((String) value).trim(), null);
        }
        if (!"sdxECBSheetItem".equals(requestedType) && !"sdxECBSheetBOM".equals(requestedType)) {
            throw new IllegalArgumentException("Expected relationshipType sdxECBSheetItem or sdxECBSheetBOM");
        }
        ConnectionSelection selected = new ConnectionSelection(source, sourceId, (String) requestedType, byTarget);
        MapList links = source.getRelatedObjects(context, selected.type, "*",
                selected.busFields, selected.relFields, true, true, (short) 1, null, null, 0);
        for (Object link : links) {
            Map<?, ?> row = (Map<?, ?>) link;
            String target = (String) row.get(DomainObject.SELECT_ID);
            if (!byTarget.containsKey(target)) continue;
            String relId = (String) row.get("id[connection]");
            if (relId == null || relId.trim().isEmpty() || byTarget.put(target, relId) != null) {
                throw new IllegalArgumentException("Missing or ambiguous connection for target: " + target);
            }
        }
        // Preserve request order and check both endpoints again before creation.
        for (Map.Entry<String, String> entry : byTarget.entrySet()) {
            String relId = entry.getValue();
            if (relId == null || selected.connections.containsKey(relId)) {
                throw new IllegalArgumentException("No unique connection for target: " + entry.getKey());
            }
            selected.connections.put(relId, null);
        }
        String[] connectionIds = selected.connections.keySet().toArray(new String[0]);
        for (int start = 0; start < connectionIds.length; start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, connectionIds.length);
            String[] batch = Arrays.copyOfRange(connectionIds, start, end);
            HashSet<String> pending = new HashSet<>(Arrays.asList(batch));
            MapList rows = DomainRelationship.getInfo(context, batch, selected.fields);
            for (Object item : rows) {
                Map<?, ?> row = (Map<?, ?>) item;
                String relId = (String) row.get("id");
                if (!pending.remove(relId)) throw new IllegalStateException("Unexpected connection: " + relId);
                String type = (String) row.get("type");
                String from = (String) row.get("from.id");
                String to = (String) row.get("to.id");
                if (!selected.type.equals(type)) {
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
                selected.connections.put(relId, new String[] {from, to, type});
            }
            if (!pending.isEmpty()) throw new IllegalStateException("Missing connection: " + pending.iterator().next());
        }

        return selected;
    }

    // Reuse the pre-creation snapshot so triggers cannot silently change the selection.
    int moveRelationships(Context context, ConnectionSelection selected, String targetId) throws Exception {
        requireUpdate(context);
        DomainObject source = selected.source;
        String sourceId = selected.sourceId;
        DomainObject target = requireChange(context, targetId);
        String destinationId = target.getId(context);
        if (sourceId.equals(destinationId) || selected.byTarget.containsKey(destinationId)) {
            throw new IllegalArgumentException("Destination must differ from the source and selected peers");
        }
        MapList existing = target.getRelatedObjects(context, selected.type, "*",
                selected.busFields, selected.relFields, true, true, (short) 1, null, null, 0);
        for (Object link : existing) {
            if (selected.byTarget.containsKey(((Map<?, ?>) link).get(DomainObject.SELECT_ID))) {
                throw new IllegalArgumentException("Selected peer already connected to destination");
            }
        }

        Map<String, String[]> replacements = new LinkedHashMap<>();
        Map<String, Map<?, ?>> savedAttributes = new HashMap<>();
        // A previous move can trigger a change to a later connection.
        for (Map.Entry<String, String[]> entry : selected.connections.entrySet()) {
            String relId = entry.getKey();
            String[] ends = entry.getValue();
            MapList rows = DomainRelationship.getInfo(context, new String[] {relId}, selected.fields);
            if (rows.size() != 1) throw new IllegalStateException("Missing or ambiguous connection");
            Map<?, ?> row = (Map<?, ?>) rows.get(0);
            if (!relId.equals(row.get("id")) || !ends[2].equals(row.get("type"))
                    || !ends[0].equals(row.get("from.id")) || !ends[1].equals(row.get("to.id"))) {
                throw new IllegalStateException("Connection changed before transfer: " + relId);
            }
            Map<?, ?> attributes = new HashMap<>(new DomainRelationship(relId).getAttributeMap(context, true));
            boolean sourceFrom = sourceId.equals(ends[0]);
            String peerId = sourceFrom ? ends[1] : ends[0];
            DomainRelationship.disconnect(context, relId);
            Map<?, ?> connected = DomainRelationship.connect(context, target, ends[2],
                    sourceFrom, new String[] {peerId});
            String newRelId = (String) connected.get(peerId);
            if (newRelId == null || newRelId.trim().isEmpty() || selected.connections.containsKey(newRelId)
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
                    sourceFrom ? destinationId : ends[0], sourceFrom ? ends[1] : destinationId, ends[2]});
        }

        // A trigger may have reattached a selected target to the source.
        MapList remaining = source.getRelatedObjects(context, selected.type, "*",
                selected.busFields, selected.relFields, true, true, (short) 1, null, null, 0);
        for (Object link : remaining) {
            if (selected.byTarget.containsKey(((Map<?, ?>) link).get(DomainObject.SELECT_ID))) {
                throw new IllegalStateException("Selected target still connected to source");
            }
        }

        String[] connectionIds = replacements.keySet().toArray(new String[0]);
        // Verify every expected endpoint after all moves, before the single commit.
        for (int start = 0; start < connectionIds.length; start += BATCH_SIZE) {
            int end = Math.min(start + BATCH_SIZE, connectionIds.length);
            String[] batch = Arrays.copyOfRange(connectionIds, start, end);
            HashSet<String> pending = new HashSet<>(Arrays.asList(batch));
            MapList rows = DomainRelationship.getInfo(context, batch, selected.fields);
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

    static final class ConnectionSelection {
        private final DomainObject source;
        private final String sourceId;
        private final String type;
        private final Map<String, String> byTarget;
        private final Map<String, String[]> connections = new LinkedHashMap<>();
        private final StringList busFields = new StringList();
        private final StringList relFields = new StringList();
        private final StringList fields = new StringList();

        private ConnectionSelection(DomainObject source, String sourceId, String type, Map<String, String> byTarget) {
            this.source = source;
            this.sourceId = sourceId;
            this.type = type;
            this.byTarget = byTarget;
            busFields.add(DomainObject.SELECT_ID);
            relFields.add("id[connection]");
            fields.add("id");
            fields.add("type");
            fields.add("from.id");
            fields.add("to.id");
        }
    }
}
