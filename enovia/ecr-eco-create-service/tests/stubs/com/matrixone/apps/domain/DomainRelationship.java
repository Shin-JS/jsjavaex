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
    public static void setFromObject(Context c, String id, DomainObject target) { move(c,id,target,0); }
    public static void setToObject(Context c, String id, DomainObject target) { move(c,id,target,1); }
    private static void move(Context c, String id, DomainObject target, int index) {
        if (++c.moves == 2 && c.failSecond) throw new IllegalStateException("Simulated failure");
        String[] ends = c.links.get(id).split(",");
        ends[index] = target.getId(c);
        c.links.put(id, String.join(",",ends));
        if (c.changeNext && c.moves == 1) c.links.put("b","changed,src");
        if (c.revertFirst && c.moves == 2) c.links.put("a","src,left");
    }
}
