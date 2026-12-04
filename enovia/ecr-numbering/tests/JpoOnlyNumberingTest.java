import matrix.db.Context;
import matrix.db.MQLCommand;
import com.matrixone.apps.domain.DomainObject;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

/** Command-flow doubles; does NOT prove real database uniqueness/rollback. */
public class JpoOnlyNumberingTest {
    private static final String DAY = LocalDate.now(ZoneId.of("Asia/Seoul"))
            .format(DateTimeFormatter.ofPattern("yyMMdd"));
    static class Fixture {
        String name = "temporary";
        String type = "sdxECChangeAction";
        String policy = "sdxECR";
        String organization = "MX";
        String divisionCode = "W";
        String maxSuffix = null;
        int renames = 0;
        boolean conflict, permissionFailure, aborted, changedName, queryFailure;
        Context context = new Context();
        String prefix() { return policy.substring(3) + "-" + divisionCode + DAY; }
        void install() {
            DomainObject.nameHandler = (ctx, id, candidate) -> {
                check(ctx == context && "own-id".equals(id));
                check(!ctx.elevated);
                renames++;
                if (permissionFailure) throw new Exception("permission denied");
                if (conflict && renames == 1) {
                    maxSuffix = "0001";
                    if (aborted) context.transactionType = 0;
                    throw new Exception("simulated duplicate");
                }
                name = changedName ? "changed-by-trigger" : candidate;
            };
            MQLCommand.handler = (cmd, args) -> {
                if (cmd.startsWith("print")) {
                    check(!context.elevated);
                    if (cmd.contains("sdxECType") || args.contains("attribute[sdxECType]")) {
                        throw new AssertionError("Numbering must use the policy for the change kind");
                    }
                    if (cmd.equals("print bus $1 select $2 dump")) {
                        check(args.size() == 2 && "own-id".equals(args.get(0))
                                && "attribute[sdxECOrganization]".equals(args.get(1)));
                        return organization;
                    }
                    if (cmd.contains("select type")) return type;
                    if (cmd.contains("select policy")) return policy;
                    if (cmd.contains("select revision")) return "";
                    return name;
                }
                if (cmd.contains("select id")) {
                    check(context.elevated);
                    check(args.get(1).equals(prefix() + "0001"));
                    return conflict ? type + "|" + prefix() + "0001||other-id" : "";
                }
                if (cmd.startsWith("temp")) {
                    // Exact series restriction is part of every max-number query.
                    check(args.get(1).equals(prefix() + "*"));
                    if (queryFailure) throw new Exception("lookup failed");
                    if (!context.elevated) return ""; // Simulate active-space visibility.
                    return maxSuffix == null ? ""
                        : type + "|" + prefix() + maxSuffix + "||" + prefix() + maxSuffix;
                }
                if (cmd.startsWith("modify")) throw new AssertionError("Rename must use DomainObject.setName");
                throw new AssertionError(cmd);
            };
        }
        void run(String... eventArgs) throws Exception {
            install();
            String[] args = eventArgs.length == 0 ? new String[]{"own-id"} : eventArgs;
            new sdxEcrNumbering_mxJPO(context, null).createECRTriggerTest(context, args);
        }
    }
    static Fixture fixture(String policy) { Fixture f = new Fixture(); f.policy = policy; return f; }
    static void check(boolean value) { if (!value) throw new AssertionError(); }
    static void fails(Fixture f) throws Exception {
        try { f.run(); } catch (Exception expected) { return; }
        throw new AssertionError("Expected failure");
    }

    static void checkCreateActionOrganization() throws Exception {
        for (String policy : new String[]{"sdxECR", "sdxECO"}) {
            Fixture f = fixture(policy);
            f.name = "SDXEC-TMP-NW-mq4vxf00-123456789abcdef0";
            f.organization = null;
            f.divisionCode = "N";
            f.run();
            check(f.name.equals(f.prefix() + "0001"));

            f = fixture(policy);
            f.name = "SDXEC-TMP-NW-invalid";
            fails(f);
            check(f.renames == 0);
        }
    }

    static void checkTransactionOwnership() throws Exception {
        for (String policy : new String[]{"sdxECR", "sdxECO"}) {
            Fixture f = fixture(policy);
            f.run();
            check(f.context.startedTransactions == 0 && f.context.committedTransactions == 0);
            check(f.context.transactionType == Context.TRANSACTION_TYPE_UPDATE);

            f = fixture(policy);
            f.context.transactionType = Context.TRANSACTION_TYPE_INACTIVE;
            f.run();
            check(f.name.equals(f.prefix() + "0001"));
            check(f.context.startedTransactions == 1 && f.context.committedTransactions == 1);
            check(f.context.transactionType == Context.TRANSACTION_TYPE_INACTIVE);

            f = fixture(policy);
            f.context.transactionType = Context.TRANSACTION_TYPE_INACTIVE;
            f.permissionFailure = true;
            fails(f);
            check(f.context.startedTransactions == 1 && f.context.abortedTransactions == 1);
            check(f.context.committedTransactions == 0);
            check(f.context.transactionType == Context.TRANSACTION_TYPE_INACTIVE);
        }
        Fixture alreadyNumbered = fixture("sdxECR");
        alreadyNumbered.context.transactionType = Context.TRANSACTION_TYPE_INACTIVE;
        alreadyNumbered.name = alreadyNumbered.prefix() + "0001";
        alreadyNumbered.run();
        check(alreadyNumbered.renames == 0 && alreadyNumbered.context.committedTransactions == 1);

        Fixture otherType = new Fixture();
        otherType.context.transactionType = Context.TRANSACTION_TYPE_INACTIVE;
        otherType.type = "Change Action";
        otherType.run();
        check(otherType.renames == 0 && otherType.context.committedTransactions == 1);

        for (int state : new int[]{Context.TRANSACTION_TYPE_READ, Context.TRANSACTION_TYPE_ABORTING}) {
            Fixture f = new Fixture();
            f.context.transactionType = state;
            fails(f);
            check(f.renames == 0 && f.context.transactionType == state);
            check(f.context.startedTransactions == 0 && f.context.abortedTransactions == 0);
        }
    }

    public static void main(String[] args) throws Exception {
        for (String policy : new String[]{"sdxECR", "sdxECO"}) {
            String kind = policy.substring(3), prefix = kind + "-W" + DAY;
            Fixture f = fixture(policy); f.run(); check(f.name.equals(prefix + "0001"));
            f = fixture(policy); f.maxSuffix = "A999"; f.run(); check(f.name.equals(prefix + "B001"));
            f = fixture(policy); f.maxSuffix = "0042"; f.run();
            check(f.renames == 1 && f.name.equals(prefix + "0043") && !f.context.elevated);
            f = fixture(policy); f.queryFailure = true; fails(f);
            check(f.renames == 0 && !f.context.elevated);
            f = fixture(policy); f.conflict = true; f.run();
            check(f.renames == 2 && f.name.equals(prefix + "0002"));
            f = fixture(policy); f.permissionFailure = true; fails(f); check(f.renames == 1);
            f = fixture(policy); f.conflict = true; f.aborted = true; fails(f); check(f.renames == 1);
            f = fixture(policy); f.changedName = true; fails(f); check(f.renames == 1);
            f = fixture(policy); f.maxSuffix = "Z999"; fails(f); check(f.renames == 0);
            f = fixture(policy); f.name = kind + "-W2610210001"; f.run(); check(f.renames == 0);
            f = fixture(policy); f.name = kind + "-W261021A001"; f.run(); check(f.renames == 0);
            for (String invalid : new String[]{"-W2610210000", "-W261021A000", "-W2602300001"}) {
                f = fixture(policy); f.name = kind + invalid; fails(f); check(f.renames == 0);
            }
            f = fixture(policy); f.name = (kind.equals("ECR") ? "ECO" : "ECR") + "-W2610210001";
            fails(f); check(f.renames == 0);
            for (String invalid : new String[]{null, "", "  ", "-", "unrecognized"}) {
                f = fixture(policy); f.organization = invalid; fails(f); check(f.renames == 0);
            }
            f = fixture(policy); f.name = kind + "-W2610210001"; f.organization = "NW";
            f.run(); check(f.renames == 0);
            for (String[] division : new String[][]{{" nw ", "N"}, {"VD", "V"}, {"DA", "A"}, {"HME", "H"}}) {
                f = fixture(policy); f.organization = division[0]; f.divisionCode = division[1];
                f.run("own-id", "sdxECOrganization"); check(f.name.equals(f.prefix() + "0001"));
            }
            f = fixture(policy); f.maxSuffix = "9999"; f.run(); check(f.name.equals(prefix + "A001"));
            f = fixture(policy); f.maxSuffix = "Z998"; f.run(); check(f.name.equals(prefix + "Z999"));
            f = fixture(policy); f.maxSuffix = "A000"; fails(f); check(f.renames == 0);
            f = fixture(policy); f.install();
            for (String[] badArgs : new String[][]{null, {}, {"own-id", ""}, {"own-id", "${ATTRNAME}"},
                    {"own-id", "sdxECOrganization", "extra"}, {"${OBJECTID}"}, {""}}) {
                try {
                    new sdxEcrNumbering_mxJPO(f.context, null).createECRTriggerTest(f.context, badArgs);
                    throw new AssertionError("Expected valid resolved trigger arguments");
                } catch (IllegalArgumentException expected) { }
            }
        }
        // Different policies start independent series even on the same day/division.
        Fixture ecr = fixture("sdxECR"); ecr.maxSuffix = "0042"; ecr.run();
        Fixture eco = fixture("sdxECO"); eco.run();
        check(ecr.name.equals("ECR-W" + DAY + "0043"));
        check(eco.name.equals("ECO-W" + DAY + "0001"));
        Fixture f = new Fixture(); f.type = "Change Action"; f.run(); check(f.renames == 0);
        f = new Fixture(); f.policy = "Change Action"; fails(f);
        f = new Fixture(); f.organization = null;
        f.run("own-id", "sdxECReason"); check(f.renames == 0);
        checkCreateActionOrganization();
        checkTransactionOwnership();
        check(sdxEcrNumbering_mxJPO.class.getDeclaredMethods().length == 1);
        System.out.println("ECR/ECO JPO numbering checks passed (command-flow doubles; real DB concurrency not simulated)");
    }
}
