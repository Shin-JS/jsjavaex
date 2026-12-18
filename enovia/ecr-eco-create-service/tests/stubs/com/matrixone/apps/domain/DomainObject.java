package com.matrixone.apps.domain;
import com.matrixone.apps.domain.util.MapList;
import matrix.db.Context;
import java.util.*;

public class DomainObject {
    public static final String SELECT_ID="id", SELECT_TYPE="type", SELECT_POLICY="policy",
            SELECT_DESCRIPTION="description", SELECT_NAME="name", SELECT_CURRENT="current";
    String id;
    public DomainObject() {}
    public DomainObject(String id) { this.id = id; }
    public String getId(Context c) { return "physical:" + id; }
    public String getInfo(Context c, String key) {
        if (SELECT_ID.equals(key)) return id;
        if (SELECT_CURRENT.equals(key)) return "src".equals(id) ? c.sourceState : c.targetState;
        if ("type".equals(key)) return "sdxECChangeAction";
        if ("policy".equals(key)) return "src".equals(id) ? c.policy : c.destinationPolicy;
        if ("description".equals(key)) return "original";
        return c.name;
    }
    public String getAttributeValue(Context c, String key) {
        if ("sdxECProcessStep".equals(key)) return "src".equals(id)
                ? (String) c.sourceFields.getOrDefault(key, "STEP3") : (String) c.target.get(key);
        return "NW";
    }
    public int setState(Context c, String state) {
        assert "new".equals(id) && c.moves > 0;
        c.stateWrites++;
        if (c.failState) throw new IllegalStateException("Transition refused");
        if (c.ignoreState) return 0;
        if (c.loseSourceDoc) c.links.remove("doc1");
        if (c.changeStep) c.target.put("sdxECProcessStep", "STEP1");
        c.targetState = state;
        return 1;
    }
    public void setAttributeValue(Context c, String key, String value) { c.singleWrites++; c.target.put(key, value); }
    public void setDescription(Context c, String value) { c.description = value; }
    public void setAttributeValues(Context c, Map<String,?> values) {
        c.bulkWrites++;
        c.target.putAll(values);
        if (c.dropSelections) c.target.remove("Multi");
    }
    public Map<String,?> getAttributeMap(Context c) {
        if ("new".equals(id)) return c.target;
        Map<String,Object> values = new HashMap<>();
        for (String key : Arrays.asList("sdxECType","sdxECPlan","ClassCCMAttr","Synopsis","Owner","sdxMissing"))
            values.put(key, "copied");
        values.putAll(c.sourceFields);
        return values;
    }
    public void createObject(Context c, String type, String name, String rev, String policy, String vault) {
        if (!name.startsWith("SDXEC-TMP-NW-")) throw new AssertionError(name);
        c.creates++;
        c.destinationPolicy = policy;
        if (c.changeOnCreate) c.links.put("a", "src,changed");
        id = "new";
        for (String key : c.sourceFields.keySet()) c.target.put(key, "Clear".equals(key) ? "default" : "");
        for (String key : Arrays.asList("sdxECPlanText","sdxECReasonText","sdxECConditionText"))
            c.target.put(key, "stale");
        c.name = c.failNumber ? name : policy.substring(3) + "-N2612140001";
        for (String key : Arrays.asList("sdxECPlan","ClassCCMAttr","Synopsis","Owner")) c.target.put(key,"");
    }
    public static MapList findObjects(Context c, Object... ignored) {
        MapList rows = new MapList();
        rows.add(Collections.singletonMap("id","library"));
        return rows;
    }
    public MapList getRelatedObjects(Context c, String rel, Object... ignored) {
        MapList rows = new MapList();
        if ("Related Item".equals(rel)) {
            assert "Document".equals(ignored[0]) && ((List<?>) ignored[1]).contains("id");
            assert !(boolean) ignored[3] && (boolean) ignored[4] && (short) ignored[5] == 1;
            c.attachmentQueries++;
            for (Map.Entry<String,String> link : c.links.entrySet()) {
                if (link.getKey().startsWith("doc") && link.getValue().startsWith(id + ",")) {
                    rows.add(Map.of("id", link.getValue().split(",")[1]));
                }
            }
            return rows;
        }
        if ("sdxECBSheetItem".equals(rel) || "sdxECBSheetBOM".equals(rel)) {
            c.sheetQueries++;
            assert "*".equals(ignored[0]) && ((List<?>) ignored[1]).contains("id");
            assert ((List<?>) ignored[2]).contains("id[connection]");
            assert (boolean) ignored[3] && (boolean) ignored[4] && (short) ignored[5] == 1;
            for (Map.Entry<String,String> link : c.links.entrySet()) {
                String key = link.getKey();
                if ("class".equals(key) || "denied".equals(key) || key.startsWith("doc")
                        || key.startsWith("bom") != "sdxECBSheetBOM".equals(rel)) continue;
                String[] ends = link.getValue().split(",");
                if (!id.equals(ends[0]) && !id.equals(ends[1])) continue;
                rows.add(Map.of("id", id.equals(ends[0]) ? ends[1] : ends[0], "id[connection]", key));
            }
            return rows;
        }
        if ("Classified Item".equals(rel)) {
            for (String classId : "src".equals(id) ? c.sourceClasses : c.assignedClasses)
                rows.add(Collections.singletonMap("id", classId));
        } else if ("Subclass".equals(rel)) {
            rows.add(Collections.singletonMap("id","class"));
        }
        return rows;
    }
}
