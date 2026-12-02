package com.sdx.enovia.ecr;

import com.matrixone.apps.domain.util.PropertyUtil;
import matrix.db.Attribute;
import matrix.db.BusinessObject;
import matrix.db.Context;
import matrix.db.CreateParameters;

/** Exposes the pending organization to the immediate Create Action during object creation. */
public final class SdxEcrCreateOrganization {
    // Keep this key in sync with the standalone sdxEcrNumbering JPO.
    private static final String KEY = "SDX_EC_CREATE_ORGANIZATION";

    private SdxEcrCreateOrganization() { }

    public static BusinessObject create(Context context, CreateParameters parameters) throws Exception {
        if (!"sdxECChangeAction".equals(parameters.getType())) {
            return parameters.create(context);
        }

        String division = null;
        for (Attribute attribute : parameters.getAttributeList()) {
            if ("sdxECOrganization".equals(attribute.getName())) {
                division = attribute.getValue();
                break;
            }
        }

        String previous = PropertyUtil.getGlobalRPEValue(context, KEY);
        try {
            if (division == null || division.trim().isEmpty()) {
                PropertyUtil.unsetGlobalRPEValue(context, KEY);
            } else {
                PropertyUtil.setGlobalRPEValue(context, KEY, division.trim());
            }
            return parameters.create(context);
        } finally {
            if (previous == null || previous.isEmpty()) {
                PropertyUtil.unsetGlobalRPEValue(context, KEY);
            } else {
                PropertyUtil.setGlobalRPEValue(context, KEY, previous);
            }
        }
    }
}
