import matrix.db.Context;
import matrix.db.MQLCommand;
import com.matrixone.apps.domain.DomainObject;
import com.matrixone.apps.domain.util.ContextUtil;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.format.ResolverStyle;
import java.util.Arrays;
import java.util.Locale;

/** Number the object using an update transaction. */
public class sdxEcrNumbering_mxJPO {
    private static final String ORGANIZATION_ATTRIBUTE = "sdxECOrganization";

    public sdxEcrNumbering_mxJPO(Context context, String[] args) { }

    public int createECRTriggerTest(Context context, String[] args) throws Exception {
        if (args == null || args.length < 1 || args.length > 2 || args[0] == null
                || args[0].trim().isEmpty() || args[0].contains("${")) {
            throw new IllegalArgumentException("Pass the resolved object ID and, for the trigger, the attribute name");
        }
        if (args.length == 2) {
            if (args[1] == null || args[1].trim().isEmpty() || args[1].contains("${")) {
                throw new IllegalArgumentException("Pass the resolved ${ATTRNAME} argument");
            }
            if (!ORGANIZATION_ATTRIBUTE.equals(args[1])) return 0;
        }
        int transactionType = context.getTransactionType();
        boolean ownsTransaction = transactionType == Context.TRANSACTION_TYPE_INACTIVE && args.length == 1;
        if (!ownsTransaction && transactionType != Context.TRANSACTION_TYPE_UPDATE) {
            throw new IllegalStateException("Cannot number the object in transaction state " + transactionType);
        }
        if (ownsTransaction) {
            ContextUtil.startTransaction(context, true);
        }
        try {
            numbering: {
                final String targetType = "sdxECChangeAction";
                final int maxOrdinal = 9999 + 26 * 999;
                final int maxAttempts = 100;
                String objectId = args[0].trim();

                // Read separately to preserve empty revisions and avoid delimiter ambiguity.
                String type = MQLCommand.exec(context, "print bus $1 select type dump", Arrays.asList(objectId));
                if (type == null || type.trim().isEmpty()) {
                    throw new IllegalStateException("Missing object type");
                }
                if (!targetType.equals(type.trim())) break numbering;
                // The policy determines the number series.
                String policy = MQLCommand.exec(context, "print bus $1 select policy dump", Arrays.asList(objectId));
                if (policy == null || policy.trim().isEmpty()) {
                    throw new IllegalStateException("Missing object policy");
                }
                policy = policy.trim();
                String changeKind;
                if ("sdxECR".equals(policy)) changeKind = "ECR";
                else if ("sdxECO".equals(policy)) changeKind = "ECO";
                else throw new IllegalStateException("Expected sdxECR or sdxECO policy; actual: " + policy);
                String namePrefix = changeKind + "-";
                String originalName = MQLCommand.exec(context, "print bus $1 select name dump", Arrays.asList(objectId));
                if (originalName == null || originalName.trim().isEmpty()) {
                    throw new IllegalStateException("Missing object name");
                }
                originalName = originalName.trim();
                boolean numbered = false;
                if (originalName.matches(namePrefix + "[WNVAH][0-9]{6}([0-9]{4}|[A-Z][0-9]{3})")) {
                    try {
                        LocalDate.parse("20" + originalName.substring(5, 11),
                                DateTimeFormatter.ofPattern("uuuuMMdd", Locale.ROOT)
                                        .withResolverStyle(ResolverStyle.STRICT));
                        String tail = originalName.substring(11);
                        numbered = Integer.parseInt(Character.isDigit(tail.charAt(0))
                                ? tail : tail.substring(1)) >= 1;
                    } catch (IllegalArgumentException | java.time.DateTimeException invalidName) {
                        numbered = false;
                    }
                }
                if (numbered) break numbering;
                if (originalName.startsWith("ECR-") || originalName.startsWith("ECO-")) {
                    throw new IllegalStateException("Malformed or policy-mismatched " + changeKind + " name: " + originalName);
                }
                String revision = MQLCommand.exec(context, "print bus $1 select revision dump", Arrays.asList(objectId));
                if (revision == null) throw new IllegalStateException("Missing revision result buffer");
                revision = revision.trim(); // An empty revision is valid.

                String division;
                if (args.length == 1 && originalName.startsWith("SDXEC-TMP-")) {
                    if (!originalName.matches("SDXEC-TMP-(MX|NW|VD|DA|HME|W|N|V|A|H)-[0-9a-z]{1,13}-[0-9a-f]{16}")) {
                        throw new IllegalArgumentException("Invalid temporary change action name: " + originalName);
                    }
                    division = originalName.split("-", 4)[2];
                } else {
                    division = MQLCommand.exec(context, "print bus $1 select $2 dump",
                            Arrays.asList(objectId, "attribute[" + ORGANIZATION_ATTRIBUTE + "]"));
                }
                if (division == null || division.trim().isEmpty() || "-".equals(division.trim())) {
                    throw new IllegalStateException("Missing sdxECOrganization for " + objectId);
                }
                String divisionCode;
                switch (division.trim().toUpperCase(Locale.ROOT)) {
                    case "MX": case "W": divisionCode = "W"; break;
                    case "NW": case "N": divisionCode = "N"; break;
                    case "VD": case "V": divisionCode = "V"; break;
                    case "DA": case "A": divisionCode = "A"; break;
                    case "HME": case "H": divisionCode = "H"; break;
                    default: throw new IllegalArgumentException("Unknown sdxECOrganization: " + division);
                }
                // Capture once; retries across midnight stay in the same daily series.
                LocalDate day = LocalDate.now(ZoneId.of("Asia/Seoul"));
                String prefix = namePrefix + divisionCode
                        + day.format(DateTimeFormatter.ofPattern("yyMMdd", Locale.ROOT));
                int next = 1;
                Exception lastConflict = null;
                for (int attempt = 0; attempt < maxAttempts; attempt++) {
                    String result;
                    // Number series span collaborative spaces, including objects hidden from the creator.
                    ContextUtil.pushContext(context);
                    try {
                        result = MQLCommand.exec(context,
                                "temp query bus $1 $2 $3 vault $4 select name dump $5",
                                Arrays.asList("*", prefix + "*", "*", "*", "|"));
                    } finally {
                        ContextUtil.popContext(context);
                    }
                    if (result == null) throw new IllegalStateException("Missing existing-number query buffer");
                    int last = 0;
                    for (String row : result.split("\\r?\\n")) {
                        if (row.trim().isEmpty()) continue;
                        String[] fields = row.split("\\|", -1);
                        if (fields.length != 4 || !fields[1].equals(fields[3])
                                || !fields[3].startsWith(prefix)) {
                            throw new IllegalStateException("Unexpected existing-number query row");
                        }
                        String name = fields[3];
                        if (name.length() != 15) continue;
                        String tail = name.substring(11);
                        int ordinal;
                        if (tail.matches("[0-9]{4}") && Integer.parseInt(tail) >= 1) {
                            ordinal = Integer.parseInt(tail);
                        } else if (tail.matches("[A-Z][0-9]{3}")
                                && Integer.parseInt(tail.substring(1)) >= 1) {
                            ordinal = 10000 + (tail.charAt(0) - 'A') * 999
                                    + Integer.parseInt(tail.substring(1)) - 1;
                        } else {
                            throw new IllegalArgumentException("Invalid " + changeKind + " suffix: " + tail);
                        }
                        last = Math.max(last, ordinal);
                    }
                    next = Math.max(next, last + 1);
                    if (next > maxOrdinal) {
                        throw new IllegalStateException(changeKind + " sequence exhausted: " + prefix, lastConflict);
                    }
                    String suffix;
                    if (next <= 9999) {
                        suffix = String.format(Locale.ROOT, "%04d", next);
                    } else {
                        int offset = next - 10000;
                        suffix = (char) ('A' + offset / 999)
                                + String.format(Locale.ROOT, "%03d", offset % 999 + 1);
                    }
                    String candidate = prefix + suffix;
                    try {
                        DomainObject object = DomainObject.newInstance(context, objectId);
                        object.setName(context, candidate);
                    } catch (Exception renameFailure) {
                        // Retry only if the outer transaction survived, our name is
                        // unchanged, and another object occupies this exact T/N/R.
                        // Do not classify localized error text by substring matching.
                        try {
                            if (context.getTransactionType() != Context.TRANSACTION_TYPE_UPDATE) {
                                throw new IllegalStateException("Rename ended the update transaction");
                            }
                            String actualName = MQLCommand.exec(context,
                                    "print bus $1 select name dump", Arrays.asList(objectId));
                            if (actualName == null || !originalName.equals(actualName.trim())) {
                                throw renameFailure;
                            }
                            String conflicts;
                            ContextUtil.pushContext(context);
                            try {
                                conflicts = MQLCommand.exec(context,
                                        "temp query bus $1 $2 $3 vault $4 select id dump $5",
                                        Arrays.asList(targetType, candidate, revision, "*", "|"));
                            } finally {
                                ContextUtil.popContext(context);
                            }
                            if (conflicts == null) throw new IllegalStateException("Missing conflict query buffer");
                            boolean occupied = false;
                            for (String row : conflicts.split("\\r?\\n")) {
                                if (row.trim().isEmpty()) continue;
                                String[] fields = row.split("\\|", -1);
                                if (fields.length != 4 || !targetType.equals(fields[0])
                                        || !candidate.equals(fields[1]) || !revision.equals(fields[2])
                                        || fields[3].trim().isEmpty()) {
                                    throw new IllegalStateException("Unexpected conflict query row");
                                }
                                if (!objectId.equals(fields[3])) occupied = true;
                            }
                            if (!occupied) throw renameFailure;
                        } catch (Exception verificationFailure) {
                            if (verificationFailure != renameFailure) {
                                renameFailure.addSuppressed(verificationFailure);
                            }
                            throw renameFailure;
                        }
                        lastConflict = renameFailure;
                        next++;
                        continue;
                    }
                    // Verification remains outside the retry catch.
                    String actualName = MQLCommand.exec(context,
                            "print bus $1 select name dump", Arrays.asList(objectId));
                    if (actualName == null || !candidate.equals(actualName.trim())) {
                        throw new IllegalStateException(changeKind + " name changed during rename: " + candidate);
                    }
                    break numbering;
                }
                throw new IllegalStateException(changeKind + " rename conflict retry limit exceeded", lastConflict);
            }

            if (ownsTransaction && !context.commitWithCheck()) {
                throw new IllegalStateException("Could not commit ECR/ECO numbering");
            }
            return 0;
        } catch (Exception | Error failure) {
            try {
                if (ownsTransaction && context.getTransactionType() != Context.TRANSACTION_TYPE_INACTIVE) {
                    ContextUtil.abortTransaction(context);
                }
            } catch (Exception rollbackFailure) {
                failure.addSuppressed(rollbackFailure);
            }
            throw failure;
        }
    }
}
