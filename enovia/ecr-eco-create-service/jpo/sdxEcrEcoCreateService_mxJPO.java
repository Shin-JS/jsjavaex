import matrix.db.Context;

import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

public class sdxEcrEcoCreateService_mxJPO {
    private static final List<String> ORGANIZATIONS =
            Arrays.asList("MX", "NW", "VD", "DA", "HME");

    public sdxEcrEcoCreateService_mxJPO(Context context, String[] args) {
    }

    public Map<String, String> create(Context context, String[] args) {
        if (args == null || args.length != 2 || args[0] == null || args[1] == null) {
            return response(null);
        }

        String organization = args[0].trim().toUpperCase(Locale.ROOT);
        String changeKind = args[1].trim().toUpperCase(Locale.ROOT);
        if (!ORGANIZATIONS.contains(organization)) {
            return response(null);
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
                return response(null);
        }

        return response(createObject(context, organization, policy));
    }

    private String createObject(Context context, String organization, String policy) {
        // The next step will create the object and return its ID after commit.
        return null;
    }

    private Map<String, String> response(String id) {
        Map<String, String> result = new LinkedHashMap<>();
        result.put("status", id == null ? "FAIL" : "SUCCESS");
        result.put("id", id);
        return result;
    }
}
