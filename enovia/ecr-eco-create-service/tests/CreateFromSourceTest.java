import java.util.*;
import java.util.logging.*;
import matrix.db.*;
import matrix.util.StringList;

public class CreateFromSourceTest {
    static Context fixture() {
        Context c = new Context();
        c.links.put("a","src,left");
        c.links.put("b","right,src");
        c.links.put("keep","src,stay");
        c.links.put("other","x,y");
        c.links.put("loop","src,src");
        c.links.put("class","classId,src");
        return c;
    }

    static Map<String,String> run(Context c, String kind, String... ids) {
        return request(c, kind, ids == null ? null : Arrays.asList(ids));
    }

    static Map<String,String> request(Context c, String kind, Object ids) {
        return request(c, kind, ids, null);
    }

    static Map<String,String> request(Context c, String kind, Object ids, String count) {
        return request(c, kind, ids, count, "sdxECBSheetItem");
    }

    static Map<String,String> request(Context c, String kind, Object ids, String count, Object type) {
        Map<String,Object> input = new HashMap<>();
        input.put("sourceId","src");
        input.put("changeKind",kind);
        if (type != null) input.put("relationshipType", type);
        if (count != null) input.put("targetObjectCount",count);
        if (ids != null) input.put("targetObjectIds", ids);
        JPO.args = input;
        return new sdxEcCreateFromSource_mxJPO(c,null).createFromSource(c,new String[]{"packed"});
    }

    static void verifyEcnSplit() {
        for (String rel : List.of("sdxECBSheetItem", "sdxECBSheetBOM")) {
            Context c = fixture();
            c.policy = "sdxECN";
            c.sourceFields.put("sdxECProcessStep", "STEP4");
            c.links.put("bom1", "src,left");
            c.links.put("doc1", "src,file1");
            c.links.put("doc2", "src,file2");
            c.links.put("doc3", "src,file1");
            c.links.put("doc4", "src,file3");
            c.links.put("docIncoming", "file4,src");
            c.links.put("docAlready", "new,file2");
            Map<String,String> result = request(c, "ECN", "left", "1", rel);
            assert "SUCCESS".equals(result.get("status")) && "1".equals(result.get("movedCount"));
            assert c.sourceState.equals(c.targetState) && c.stateWrites == 1 && c.commits == 1;
            assert "STEP4".equals(c.target.get("sdxECProcessStep")) && c.bulkWrites == 1;
            assert c.attachmentWrites == 2 && c.links.values().containsAll(
                    List.of("new,file1", "new,file2", "new,file3", "new,left", "src,stay"));
            assert !c.links.containsValue("new,file4");
            for (String key : c.backup.keySet()) {
                if (key.startsWith("doc")) assert c.backup.get(key).equals(c.links.get(key));
            }
        }
        Context same = fixture();
        same.policy = "sdxECN";
        same.sourceState = same.targetState;
        assert "SUCCESS".equals(run(same,"ECN","left").get("status"));
        assert same.stateWrites == 0 && same.attachmentWrites == 0;
        for (String failure : List.of("attach", "skip", "detach", "state", "ignore", "step")) {
            Context c = fixture();
            c.policy = "sdxECN";
            c.links.put("doc1", "src,file1");
            c.failAttachment = "attach".equals(failure);
            c.skipAttachment = "skip".equals(failure);
            c.loseSourceDoc = "detach".equals(failure);
            c.failState = "state".equals(failure);
            c.ignoreState = "ignore".equals(failure);
            c.changeStep = "step".equals(failure);
            Map<String,String> result = run(c,"ECN","left");
            String stage = c.failAttachment || c.skipAttachment || c.loseSourceDoc
                    ? "COPY_ATTACHMENTS" : "COPY_MATURITY";
            assert stage.equals(result.get("failedStage")) && "FAIL".equals(result.get("status")) : result;
            assert c.aborted && c.commits == 0 && c.target.isEmpty() && c.links.equals(c.backup);
        }
        System.out.println("PASS: ECN split state, step, shared documents, deduplication and rollback");
    }

    public static void main(String[] args) {
        List<String> publicMethods = new ArrayList<>();
        for (java.lang.reflect.Method method : sdxEcCreateFromSource_mxJPO.class.getDeclaredMethods()) {
            if (java.lang.reflect.Modifier.isPublic(method.getModifiers())) publicMethods.add(method.getName());
        }
        Collections.sort(publicMethods);
        assert publicMethods.equals(List.of("createBusFromSource", "createFromSource", "moveRelationships")) : publicMethods;
        assert sdxEcCreateFromSource_mxJPO.class.getDeclaredMethods().length == 3;
        assert sdxEcCreateFromSource_mxJPO.class.getDeclaredClasses().length == 0;
        Logger.getLogger("sdx.createFromSource").setLevel(Level.OFF);
        verifyEcnSplit();
        for (String kind : Arrays.asList("ECR","ECO","ECN")) {
            for (Object ids : Arrays.asList(null, "", "   ", Collections.emptyList())) {
                Context none = fixture();
                Map<String,String> result = request(none, kind, ids, "0");
                assert "FAIL".equals(result.get("status")) && result.get("id") == null;
                assert "CONNECTION_SELECTION".equals(result.get("failedStage"));
                assert none.creates == 0 && none.moves == 0 && none.aborted;
            }
        }
        for (Object type : Arrays.asList(null, "", "Other", "sdxECBSheetBom", "sdxECBSheetBOM",
                "sdxECBSheetItem,sdxECBSheetBOM", Arrays.asList("sdxECBSheetItem"))) {
            Context bad = fixture();
            assert "CONNECTION_SELECTION".equals(request(bad,"ECN","left",null,type).get("failedStage"));
            assert bad.moves == 0 && bad.creates == 0 && bad.aborted;
        }
        for (String kind : Arrays.asList("ECR","ECO","ECN")) {
            Context bom = fixture();
            bom.sourceFields.put("sdxECProcessStep", "STEP3");
            bom.links.put("bom1","src,left");
            bom.links.put("bom2","right,src");
            assert "2".equals(request(bom,kind,"left,right","2","sdxECBSheetBOM").get("movedCount"));
            assert "new,left".equals(bom.links.get("bomNew1")) && "right,new".equals(bom.links.get("bomNew2"));
            assert !bom.links.containsKey("bom1") && !bom.links.containsKey("bom2");
            assert "src,left".equals(bom.links.get("a"));
            assert "STEP1".equals(bom.target.get("sdxECProcessStep"));
            assert "STEP3".equals(bom.sourceFields.get("sdxECProcessStep"));
        }
        Context mixed = fixture();
        List<String> mixedIds = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            mixedIds.add("p" + i);
            mixed.links.put("item" + i,"src,p" + i);
        }
        mixed.links.put("bom1","src,extra");
        mixedIds.add("extra");
        assert "CONNECTION_SELECTION".equals(request(mixed,"ECO",mixedIds,"501","sdxECBSheetItem").get("failedStage"));
        assert mixed.reads.isEmpty() && mixed.creates == 0 && mixed.moves == 0 && mixed.aborted;
        for (Object invalid : Arrays.asList("left,,right", "left,", ",right", 5, Arrays.asList("a",null))) {
            Context bad = fixture();
            assert "CONNECTION_SELECTION".equals(request(bad,"ECR",invalid).get("failedStage"));
            assert bad.creates == 0 && bad.aborted;
        }
        Context repeated = fixture();
        assert "1".equals(request(repeated,"ECO","left, left","2").get("movedCount"));
        assert repeated.moves == 1 && "new,left".equals(repeated.links.get("new1"));
        for (String endpoints : Arrays.asList("src,left", "left,src")) {
            Context ambiguous = fixture();
            ambiguous.links.put("second", endpoints);
            assert "CONNECTION_SELECTION".equals(run(ambiguous,"ECO","right","left").get("failedStage"));
            assert ambiguous.creates == 0 && ambiguous.moves == 0 && ambiguous.aborted;
        }
        Context truncated = fixture();
        assert "CONNECTION_SELECTION".equals(request(truncated,"ECO","left","2").get("failedStage"));
        assert truncated.creates == 0 && truncated.reads.isEmpty() && truncated.aborted;
        assert "2".equals(request(fixture(),"ECN","left,right","2").get("movedCount"));
        Context stale = fixture();
        stale.changeNext = true;
        assert "MOVE_CONNECTIONS".equals(request(stale,"ECR","left, right").get("failedStage"));
        assert stale.moves == 1 && stale.aborted && stale.links.equals(fixture().links);

        for (int count : new int[]{499,500,501,1000,1001,10000}) {
            Context bulk = fixture();
            List<String> ids = new ArrayList<>();
            for (int i = 0; i < count; i++) {
                ids.add("p" + i);
                bulk.links.put("rel" + i, i % 2 == 0 ? "src,p" + i : "p" + i + ",src");
            }
            Object selection = count % 2 == 0 ? String.join(", ", ids) : ids;
            Map<String,String> response = request(bulk,"ECN",selection);
            assert Integer.toString(count).equals(response.get("movedCount")) : response;
            assert bulk.moves == count && bulk.creates == 1 && bulk.commits == 1;
            assert "src,stay".equals(bulk.links.get("keep"));
            for (int i = 0; i < count; i++) {
                assert (i % 2 == 0 ? "new,p" + i : "p" + i + ",new").equals(bulk.links.get("new" + (i + 1)));
            }
            List<Integer> batches = new ArrayList<>();
            for (int i = 0; i < count; i += 500) batches.add(Math.min(500, count - i));
            List<Integer> expected = new ArrayList<>(batches);
            expected.addAll(Collections.nCopies(count, 1));
            expected.addAll(batches);
            assert expected.equals(bulk.reads);
            System.out.println(count + " moves, " + bulk.reads.size() + " reads, one creation and commit");
            if (count != 1000) continue;
            for (int at : new int[]{2,1004}) {
                for (boolean omit : new boolean[]{false,true}) {
                    Context failed = fixture();
                    failed.links.putAll(bulk.backup);
                    if (omit) failed.omitAt = at;
                    else failed.duplicateAt = at;
                    String stage = at == 2 ? "CONNECTION_SELECTION" : "MOVE_CONNECTIONS";
                    assert stage.equals(request(failed,"ECO",selection).get("failedStage"));
                    assert failed.moves == (at == 2 ? 0 : count);
                    assert failed.aborted && failed.commits == 0 && failed.name == null;
                    assert failed.links.equals(bulk.backup);
                }
            }
        }
        Context denied = fixture();
        denied.links.put("denied","src,other");
        assert "FAIL".equals(run(denied,"ECN","left","other").get("status"));
        assert denied.moves == 0 && denied.aborted && denied.name == null;

        for (String failure : List.of("disconnect","connect","attributes","restore","corrupt")) {
            Context failed = fixture();
            failed.attrs.put("a", Map.of("Order","10"));
            failed.failDisconnect = failure.equals("disconnect");
            failed.failSecond = failure.equals("connect");
            failed.failAttributes = failure.equals("attributes");
            failed.restoreOriginal = failure.equals("restore");
            failed.corruptAttributes = failure.equals("corrupt");
            Map<String,String> result = run(failed,"ECN","left","right");
            assert "MOVE_CONNECTIONS".equals(result.get("failedStage"));
            assert "FAIL".equals(result.get("status")) && result.get("id") == null;
            assert !result.containsKey("name") && !result.containsKey("movedCount");
            assert failed.creates == 1 && failed.bulkWrites == 1 && failed.target.isEmpty();
            assert failed.aborted && failed.commits == 0 && failed.name == null;
            assert failed.links.equals(fixture().links) && failed.attrs.equals(Map.of("a",Map.of("Order","10")));
        }

        Context reverted = fixture();
        reverted.revertFirst = true;
        assert "MOVE_CONNECTIONS".equals(run(reverted,"ECO","left","right").get("failedStage"));
        assert reverted.moves == 2 && reverted.aborted && reverted.links.equals(fixture().links);

        Context rich = fixture();
        rich.sourceFields.put("sdxECPlan","<p>변경 &amp; 개선<br>두 번째</p><p>완료</p>");
        rich.sourceFields.put("sdxECPlanText","");
        rich.sourceFields.put("sdxECReason","<p><b>사유</b>&nbsp;확인</p>");
        rich.sourceFields.put("sdxECReasonText","incorrect");
        rich.sourceFields.put("sdxECInternalFlag","Y");
        rich.sourceFields.put("Custom Field","일반 속성");
        rich.sourceFields.put("sdxECOrganization"," nw ");
        rich.sourceFields.put("sdxECConditionText","old");
        rich.sourceFields.put("sdxECCondition","<p>stale</p>");
        rich.sourceFields.put("sdxECModelProjectName","Project");
        assert "SUCCESS".equals(run(rich,"ECN","left").get("status"));
        assert "변경 & 개선\n두 번째\n완료".equals(rich.target.get("sdxECPlanText")) : rich.target;
        assert rich.sourceFields.get("sdxECPlan").equals(rich.target.get("sdxECPlan"));
        assert "사유 확인".equals(rich.target.get("sdxECReasonText"));
        assert "stale".equals(rich.target.get("sdxECConditionText"));
        assert "Y".equals(rich.target.get("sdxECInternalFlag"));
        assert "일반 속성".equals(rich.target.get("Custom Field"));
        assert "NW".equals(rich.target.get("sdxECOrganization"));
        Context empty = fixture();
        empty.sourceFields.put("sdxECCondition","<p>&nbsp;</p>");
        assert "SUCCESS".equals(run(empty,"ECO","left").get("status"));
        assert "".equals(empty.target.get("sdxECConditionText"));
        assert "Project".equals(rich.target.get("sdxECModelProjectName"));

        Context markup = fixture();
        markup.sourceFields.put("sdxECPlan","<style>p{color:red}</style><p>A<br></p><p>B<br><br>C</p>");
        markup.sourceFields.put("sdxECReason","<table><tr><td>A</td><td>B</td></tr></table>");
        markup.sourceFields.put("sdxECCondition","<script>hidden</script><ul><li>A</li><li>B</li></ul>");
        assert "SUCCESS".equals(run(markup,"ECO","left").get("status"));
        assert "A\nB\n\nC".equals(markup.target.get("sdxECPlanText")) : markup.target;
        assert "A\nB".equals(markup.target.get("sdxECReasonText"));
        assert "A\nB".equals(markup.target.get("sdxECConditionText"));

        Context multi = fixture();
        StringList selected = new StringList();
        selected.add("항목, A");
        selected.add("B|C");
        StringList one = new StringList();
        one.add("one");
        multi.sourceFields.put("Multi", selected);
        multi.sourceFields.put("Single", one);
        multi.sourceFields.put("Empty", new StringList());
        multi.sourceFields.put("Clear", new StringList());
        assert "SUCCESS".equals(run(multi,"ECN","left").get("status"));
        assert selected.equals(multi.target.get("Multi")) && selected != multi.target.get("Multi");
        assert one.equals(multi.target.get("Single"));
        assert "".equals(multi.target.get("Empty"));
        assert new StringList().equals(multi.target.get("Clear"));
        assert multi.bulkWrites == 1 && multi.moves == 1;
        Context lost = fixture();
        lost.sourceFields.put("Multi", selected);
        lost.dropSelections = true;
        assert "COPY_ATTRIBUTES".equals(run(lost,"ECR","left").get("failedStage"));
        assert lost.aborted && lost.commits == 0 && lost.moves == 0 && lost.events.isEmpty();
        assert lost.target.isEmpty() && lost.links.equals(fixture().links);
        Context invalid = fixture();
        invalid.sourceFields.put("sdxECModel",Arrays.asList("multi"));
        assert "COPY_ATTRIBUTES".equals(run(invalid,"ECR","left").get("failedStage"));
        assert invalid.aborted && invalid.moves == 0;
        for (String source : Arrays.asList("sdxECR","sdxECO","sdxECN")) {
            for (String kind : Arrays.asList("ECR","ECO","ECN")) {
                Context c = fixture();
                c.policy = source;
                c.sourceFields.put("sdxECProcessStep", "STEP3");
                c.attrs.put("a", Map.of("Note", "한글", "Order", "3"));
                c.attrs.put("b", Map.of("Note", "other"));
                Map<String,String> result = run(c,kind,"left","right");
                boolean split = "sdxECN".equals(source) && "ECN".equals(kind);
                assert (split ? "STEP3" : "STEP1").equals(c.target.get("sdxECProcessStep"));
                assert (split ? c.sourceState : "CREATE").equals(c.targetState);
                assert c.attachmentQueries == (split ? 1 : 0);
                assert "SUCCESS".equals(result.get("status")) && "new".equals(result.get("id"));
                assert (kind + "-N2612140001").equals(result.get("name"));
                assert !result.containsKey("failedStage");
                assert "2".equals(result.get("movedCount")) && c.tx == 0;
                assert "new,left".equals(c.links.get("new1")) && "right,new".equals(c.links.get("new2"));
                assert !c.links.containsKey("a") && !c.links.containsKey("b");
                assert c.events.equals(List.of("disconnect a","connect new1","disconnect b","connect new2"));
                assert c.attrs.get("new1").equals(c.attrBackup.get("a"));
                assert c.attrs.get("new2").equals(c.attrBackup.get("b"));
                assert "src,stay".equals(c.links.get("keep"));
                assert c.singleWrites == 0 && c.bulkWrites == 1 : "Expected one bulk attribute write";
                assert kind.equals(c.target.get("sdxECType")) && "NW".equals(c.target.get("sdxECOrganization"));
                assert "original".equals(c.description) && c.classified;
                for (String key : Arrays.asList("Synopsis","ClassCCMAttr","sdxECPlan"))
                    assert "copied".equals(c.target.get(key));
                assert "copied".equals(c.target.get("Owner")) && !c.target.containsKey("sdxMissing");
            }
        }
        for (String id : Arrays.asList("x","src","a","classId","missing","")) {
            Context c = fixture();
            assert "FAIL".equals(run(c,"ECN","left",id).get("status"));
            assert c.moves == 0 && c.aborted;
        }
        Context c = fixture();
        c.failSecond = true;
        assert "FAIL".equals(run(c,"ECR","left","right").get("status"));
        assert c.moves == 2 && c.aborted && c.name == null && c.links.equals(fixture().links);
        c = fixture();
        c.failNumber = true;
        Map<String,String> numberingFailure = run(c,"ECO","left");
        assert "FAIL".equals(numberingFailure.get("status")) && "NUMBERING".equals(numberingFailure.get("failedStage"));
        assert c.bulkWrites == 0 && c.events.isEmpty() && c.aborted;
        c = fixture();
        c.policy = "sdxUnknown";
        assert "FAIL".equals(run(c,"ECO","left").get("status"));
        assert "FAIL".equals(run(fixture(),"BAD").get("status"));
        assert "FAIL".equals(run(fixture(),"ECR",(String[]) null).get("status"));
        c = fixture();
        c.tx = 1;
        assert "FAIL".equals(run(c,"ECO","left").get("status")) && !c.aborted && c.tx == 1;
        Map<String,String> plain = new HashMap<>();
        plain.put("organization","NW");
        for (String kind : Arrays.asList("ECR", "ECO")) {
            c = fixture();
            plain.put("changeKind",kind);
            JPO.args = plain;
            assert "SUCCESS".equals(new sdxEcrEcoCreateService_mxJPO(c,null)
                    .createEcrEco(c,new String[]{"packed"}).get("status"));
            assert "REST 등록".equals(c.target.get("Synopsis"));
            assert c.moves == 0;
        }
        plain.put("changeKind","ECN");
        JPO.args = plain;
        assert "FAIL".equals(new sdxEcrEcoCreateService_mxJPO(c,null)
                .createEcrEco(c,new String[]{"packed"}).get("status"));
        System.out.println("PASS: nine conversions, common attributes, relationship allowlist, HTML, final endpoints, rollback, validation and original entry point");
    }
}
