package com.matrixone.apps.domain;
import com.matrixone.apps.domain.util.MapList;
import matrix.db.Context;
import matrix.util.StringList;
import java.util.*;

public class DomainRelationship {
    public static MapList getInfo(Context c, String[] ids, StringList fields) {
        MapList rows = new MapList();
        c.reads.add(ids.length);
        for (int i = ids.length - 1; i >= 0; i--) {
            String id = ids[i];
            if (i == 0 && c.reads.size() == c.omitAt) continue;
            if (i == 0 && c.reads.size() == c.duplicateAt) id = ids[1];
            if (!c.links.containsKey(id)) continue;
            String[] ends = c.links.get(id).split(",");
            Map<String,String> row = new HashMap<>();
            row.put("id", id);
            row.put("type", "class".equals(id) ? "Classified Item" : "denied".equals(id) ? "Other"
                    : id.startsWith("bom") ? "sdxECBSheetBOM" : "sdxECBSheetItem");
            row.put("from.id", ends[0]);
            row.put("to.id", ends[1]);
            row.keySet().retainAll(fields);
            rows.add(row);
        }
        return rows;
    }
    private final String id;
    public DomainRelationship(String id) { this.id = id; }
    public Map<String,Object> getAttributeMap(Context c, boolean hidden) {
        assert hidden && c.links.containsKey(id);
        return c.attrs.getOrDefault(id, Collections.emptyMap());
    }
    public void setAttributeValues(Context c, Map<String,Object> values) {
        if (c.failAttributes) throw new IllegalStateException("Attribute failure");
        c.attrs.computeIfAbsent(id, k -> new HashMap<>()).putAll(values);
    }
    public static void disconnect(Context c, String id) {
        if (c.failDisconnect) throw new IllegalStateException("Disconnect failure");
        if (c.links.remove(id) == null) throw new IllegalStateException("Missing link");
        c.attrs.remove(id);
        c.events.add("disconnect " + id);
    }
    public static Map<String,String> connect(Context c, DomainObject object, String type,
                                             boolean isFrom, String[] peers) {
        if ("Related Item".equals(type)) {
            assert isFrom && "new".equals(object.getInfo(c, DomainObject.SELECT_ID));
            assert c.stateWrites == 0 && c.moves > 0;
            Map<String,String> created = new HashMap<>();
            for (String peer : peers) {
                if (c.failAttachment) throw new IllegalStateException("Attachment refused");
                if (c.skipAttachment) continue;
                String relId = "docCopy" + (++c.attachmentWrites);
                c.links.put(relId, "new," + peer);
                created.put(peer, relId);
            }
            return created;
        }
        assert peers.length == 1;
        String current = object.getInfo(c, DomainObject.SELECT_ID);
        String key = ("sdxECBSheetBOM".equals(type) ? "bomNew" : "new") + (++c.moves);
        c.events.add("connect " + key);
        if (c.moves == 2 && c.failSecond) throw new IllegalStateException("Simulated failure");
        c.links.put(key, isFrom ? current + "," + peers[0] : peers[0] + "," + current);
        if (c.changeNext && c.moves == 1) c.links.put("b","changed,src");
        if (c.revertFirst && c.moves == 2) c.links.put("new1","wrong,left");
        if (c.restoreOriginal) c.links.put("restored","src,left");
        if (c.corruptAttributes && c.moves == 2) c.attrs.remove("new1");
        return Map.of(peers[0], key);
    }
}
