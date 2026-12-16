import com.matrixone.apps.domain.util.ContextUtil;
import matrix.db.Context;
import matrix.db.JPO;
import matrix.util.StringList;

import java.util.List;
import java.util.Map;

public class IndependentOperationsTest {
    private static final String ITEM = "sdxECBSheetItem";
    private static final String BOM = "sdxECBSheetBOM";
    private static final String[] PACKED = {"packed"};

    private static String[] copyArgs(String policy) throws Exception {
        return JPO.packArgs(Map.of("sourceId", "src", "targetPolicy", policy));
    }

    private static String[] moveArgs(String target, String type, List<String> ids) throws Exception {
        return JPO.packArgs(Map.of("sourceId", "src", "targetId", target,
                "relationshipType", type, "targetObjectIds", ids));
    }

    private static Context active() {
        Context c = CreateFromSourceTest.fixture();
        ContextUtil.startTransaction(c, true);
        return c;
    }

    private static void assertOwnedByCaller(Context c) {
        assert c.tx == Context.TRANSACTION_TYPE_UPDATE && c.commits == 0 && !c.aborted;
    }

    private interface Action {
        void run() throws Exception;
    }

    private static void expectFailure(Action action) throws Exception {
        try {
            action.run();
            throw new AssertionError("Expected operation to fail");
        } catch (IllegalArgumentException | IllegalStateException expected) {
            // The operation must propagate the failure to the transaction owner.
        }
    }

    public static void main(String[] args) throws Exception {
        for (String sourcePolicy : List.of("sdxECR", "sdxECO", "sdxECN")) {
            for (String targetPolicy : List.of("sdxECR", "sdxECO", "sdxECN")) {
                Context c = active();
                c.policy = sourcePolicy;
                c.sourceClasses.addAll(List.of("class", "extra", "standard"));
                c.sourceFields.put("sdxECProcessStep", "STEP3");
                c.sourceFields.put("sdxECPlan", "<p>복사 확인</p>");
                StringList multi = new StringList();
                multi.add("a,b");
                multi.add("c");
                c.sourceFields.put("Multi", multi);
                sdxEcCreateFromSource_mxJPO common = new sdxEcCreateFromSource_mxJPO(c, null);
                String id = common.createBusFromSource(c, copyArgs(targetPolicy));
                assert "new".equals(id) && targetPolicy.equals(c.destinationPolicy);
                assert c.creates == 1 && c.bulkWrites == 1 && c.classified;
                assert c.assignedClasses.equals(List.of("class", "extra")) : c.assignedClasses;
                assert c.sourceClasses.equals(List.of("class", "extra", "standard"));
                assert "original".equals(c.description) && "copied".equals(c.target.get("Synopsis"));
                assert targetPolicy.substring(3).equals(c.target.get("sdxECType"));
                assert "STEP1".equals(c.target.get("sdxECProcessStep"));
                assert "STEP3".equals(c.sourceFields.get("sdxECProcessStep"));
                assert "복사 확인".equals(c.target.get("sdxECPlanText"));
                assert multi.equals(c.target.get("Multi")) && multi != c.target.get("Multi");
                assert c.links.equals(c.backup) && c.sheetQueries == 0 && c.moves == 0;
                assertOwnedByCaller(c);
                ContextUtil.abortTransaction(c);
                assert c.target.isEmpty() && c.name == null;
            }
        }

        Context copy = active();
        copy.links.clear();
        JPO.args = Map.of("sourceId", "src", "targetPolicy", "sdxECO");
        String eco = new sdxEcCreateFromSource_mxJPO(copy, null).createBusFromSource(copy, PACKED);
        assert "new".equals(eco) && copy.name.startsWith("ECO-") && copy.sheetQueries == 0;
        assert copy.assignedClasses.equals(List.of("class"));
        assertOwnedByCaller(copy);
        assert copy.commitWithCheck() && copy.commits == 1;

        Context preclassified = active();
        preclassified.assignedClasses.add("class");
        preclassified.sourceClasses.add("extra");
        new sdxEcCreateFromSource_mxJPO(preclassified, null).createBusFromSource(preclassified, copyArgs("sdxECO"));
        assert preclassified.assignedClasses.equals(List.of("class", "extra"));

        Context move = active();
        move.attrs.put("a", Map.of("Order", "4"));
        int count = new sdxEcCreateFromSource_mxJPO(move, null).moveRelationships(
                move, moveArgs("existing", ITEM, List.of("left", "right", "left")));
        assert count == 2 && move.creates == 0 && move.bulkWrites == 0 && !move.classified;
        assert "existing,left".equals(move.links.get("new1")) && "right,existing".equals(move.links.get("new2"));
        assert "src,stay".equals(move.links.get("keep")) && !move.links.containsKey("a") && !move.links.containsKey("b");
        assert Map.of("Order", "4").equals(move.attrs.get("new1"));
        assertOwnedByCaller(move);
        assert move.commitWithCheck();

        Context packed = active();
        packed.links.put("bom1", "right,src");
        JPO.args = Map.of("sourceId", "src", "targetId", "existing", "relationshipType", BOM,
                "targetObjectIds", "right", "targetObjectCount", "1");
        Integer moved = new sdxEcCreateFromSource_mxJPO(packed, null).moveRelationships(packed, PACKED);
        assert moved == 1 && packed.creates == 0 && "right,existing".equals(packed.links.get("bomNew1"));
        assert "right,src".equals(packed.links.get("b"));
        assertOwnedByCaller(packed);

        Context invalid = active();
        sdxEcCreateFromSource_mxJPO common = new sdxEcCreateFromSource_mxJPO(invalid, null);
        for (String policy : List.of("", "ECO", "Other", "sdxECO2")) {
            expectFailure(() -> common.createBusFromSource(invalid, copyArgs(policy)));
        }
        for (String target : List.of("src", "left", " ")) {
            expectFailure(() -> common.moveRelationships(invalid, moveArgs(target, ITEM, List.of("left"))));
        }
        expectFailure(() -> common.moveRelationships(invalid, moveArgs("existing", ITEM, List.of())));
        expectFailure(() -> common.moveRelationships(invalid, moveArgs("existing", "Other", List.of("left"))));
        invalid.destinationPolicy = "Other";
        expectFailure(() -> common.moveRelationships(invalid, moveArgs("existing", ITEM, List.of("left"))));
        invalid.destinationPolicy = "sdxECO";
        invalid.links.put("duplicate", "right,existing");
        expectFailure(() -> common.moveRelationships(invalid, moveArgs("existing", ITEM, List.of("left","right"))));
        assert invalid.events.isEmpty() && invalid.creates == 0;
        assertOwnedByCaller(invalid);

        Context inactive = CreateFromSourceTest.fixture();
        sdxEcCreateFromSource_mxJPO unowned = new sdxEcCreateFromSource_mxJPO(inactive, null);
        expectFailure(() -> unowned.createBusFromSource(inactive, copyArgs("sdxECO")));
        expectFailure(() -> unowned.moveRelationships(inactive, moveArgs("existing", ITEM, List.of("left"))));
        assert inactive.creates == 0 && inactive.events.isEmpty() && inactive.tx == 0;

        Context composed = active();
        sdxEcCreateFromSource_mxJPO service = new sdxEcCreateFromSource_mxJPO(composed, null);
        String id = service.createBusFromSource(composed, copyArgs("sdxECO"));
        composed.failSecond = true;
        expectFailure(() -> service.moveRelationships(composed, moveArgs(id, ITEM, List.of("left", "right"))));
        assertOwnedByCaller(composed);
        assert composed.creates == 1 && composed.moves == 2;
        ContextUtil.abortTransaction(composed);
        assert composed.links.equals(composed.backup) && composed.target.isEmpty() && composed.name == null;

        java.util.logging.Logger.getLogger("sdx.createFromSource").setLevel(java.util.logging.Level.OFF);
        Context changed = CreateFromSourceTest.fixture();
        changed.changeOnCreate = true;
        Map<String,String> result = CreateFromSourceTest.run(changed, "ECO", "left");
        assert "MOVE_CONNECTIONS".equals(result.get("failedStage"));
        assert changed.events.isEmpty() && changed.aborted && changed.links.equals(changed.backup);
        System.out.println("PASS: independent copy, existing destinations, packed arguments, caller transaction and split snapshot");
    }
}
