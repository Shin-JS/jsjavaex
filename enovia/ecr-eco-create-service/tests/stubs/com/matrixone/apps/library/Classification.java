package com.matrixone.apps.library;
import matrix.db.Context;
public class Classification {
    public Classification(String id) {}
    public String getAttributeValue(Context c, String key) { return "Definition"; }
    public void addClassifiedItems(Context c, String[] ids, String usage) { c.classified = true; }
}
