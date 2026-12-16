package com.matrixone.apps.library;
import matrix.db.Context;
public class Classification {
    private final String id;
    public Classification(String id) { this.id = id; }
    public String getAttributeValue(Context c, String key) {
        return "standard".equals(id) ? "Standard" : "Definition";
    }
    public void addClassifiedItems(Context c, String[] ids, String usage) {
        assert ids.length == 1 && "new".equals(ids[0]) && "Definition".equals(usage);
        c.classified = true;
        c.assignedClasses.add(id);
    }
}
