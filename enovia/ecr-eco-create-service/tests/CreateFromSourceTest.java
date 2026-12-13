import java.util.*;
import java.util.logging.*;
import matrix.db.*;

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
        Map<String,Object> input = new HashMap<>();
        input.put("sourceId","src");
        input.put("changeKind",kind);
        if (ids != null) input.put("connectionIds", Arrays.asList(ids));
        JPO.args = input;
        return new sdxEcCreateFromSource_mxJPO(c,null).createFromSource(c,new String[]{"packed"});
    }

    public static void main(String[] args) {
        assert sdxEcCreateFromSource_mxJPO.class.getDeclaredMethods().length == 1;
        Logger.getLogger("sdx.createFromSource").setLevel(Level.OFF);
        System.clearProperty("sdx.ec.movableRelationships");
        Context unset = fixture();
        assert "CONNECTION_SELECTION".equals(run(unset,"ECN","a").get("failedStage"));
        assert unset.moves == 0 && unset.name == null && unset.aborted;
        assert "SUCCESS".equals(run(fixture(),"ECR").get("status"));
        System.setProperty("sdx.ec.movableRelationships","Test One, Test, Classified Item");
        Context denied = fixture();
        denied.links.put("denied","src,other");
        assert "FAIL".equals(run(denied,"ECN","a","denied").get("status"));
        assert denied.moves == 0 && denied.aborted && denied.name == null;

        Context reverted = fixture();
        reverted.revertFirst = true;
        assert "MOVE_CONNECTIONS".equals(run(reverted,"ECO","a","b").get("failedStage"));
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
        assert "SUCCESS".equals(run(rich,"ECN").get("status"));
        assert "변경 & 개선\n두 번째\n완료".equals(rich.target.get("sdxECPlanText")) : rich.target;
        assert rich.sourceFields.get("sdxECPlan").equals(rich.target.get("sdxECPlan"));
        assert "사유 확인".equals(rich.target.get("sdxECReasonText"));
        assert "stale".equals(rich.target.get("sdxECConditionText"));
        assert "Y".equals(rich.target.get("sdxECInternalFlag"));
        assert "일반 속성".equals(rich.target.get("Custom Field"));
        assert "NW".equals(rich.target.get("sdxECOrganization"));
        Context empty = fixture();
        empty.sourceFields.put("sdxECCondition","<p>&nbsp;</p>");
        assert "SUCCESS".equals(run(empty,"ECO").get("status"));
        assert "".equals(empty.target.get("sdxECConditionText"));
        assert "Project".equals(rich.target.get("sdxECModelProjectName"));

        Context markup = fixture();
        markup.sourceFields.put("sdxECPlan","<style>p{color:red}</style><p>A<br></p><p>B<br><br>C</p>");
        markup.sourceFields.put("sdxECReason","<table><tr><td>A</td><td>B</td></tr></table>");
        markup.sourceFields.put("sdxECCondition","<script>hidden</script><ul><li>A</li><li>B</li></ul>");
        assert "SUCCESS".equals(run(markup,"ECO").get("status"));
        assert "A\nB\n\nC".equals(markup.target.get("sdxECPlanText")) : markup.target;
        assert "A\nB".equals(markup.target.get("sdxECReasonText"));
        assert "A\nB".equals(markup.target.get("sdxECConditionText"));

        Context invalid = fixture();
        invalid.sourceFields.put("sdxECModel",Arrays.asList("multi"));
        assert "COPY_ATTRIBUTES".equals(run(invalid,"ECR","a").get("failedStage"));
        assert invalid.aborted && invalid.moves == 0;
        for (String source : Arrays.asList("sdxECR","sdxECO")) {
            for (String kind : Arrays.asList("ECR","ECO","ECN")) {
                Context c = fixture();
                c.policy = source;
                Map<String,String> result = run(c,kind,"a","b");
                assert "SUCCESS".equals(result.get("status")) && "new".equals(result.get("id"));
                assert !result.containsKey("failedStage");
                assert "2".equals(result.get("movedCount")) && c.tx == 0;
                assert "new,left".equals(c.links.get("a")) && "right,new".equals(c.links.get("b"));
                assert "src,stay".equals(c.links.get("keep"));
                assert kind.equals(c.target.get("sdxECType")) && "NW".equals(c.target.get("sdxECOrganization"));
                assert "original".equals(c.description) && c.classified;
                for (String key : Arrays.asList("Synopsis","ClassCCMAttr","sdxECPlan"))
                    assert "copied".equals(c.target.get(key));
                assert "copied".equals(c.target.get("Owner")) && !c.target.containsKey("sdxMissing");
            }
        }
        for (String id : Arrays.asList("other","loop","a","class","missing","")) {
            Context c = fixture();
            assert "FAIL".equals(run(c,"ECN","a",id).get("status"));
            assert c.moves == 0 && c.aborted;
        }
        Context c = fixture();
        c.failSecond = true;
        assert "FAIL".equals(run(c,"ECR","a","b").get("status"));
        assert c.moves == 2 && c.aborted && c.name == null && c.links.equals(fixture().links);
        c = fixture();
        c.failNumber = true;
        assert "FAIL".equals(run(c,"ECO","a").get("status")) && c.moves == 0 && c.aborted;
        c = fixture();
        c.policy = "sdxECN";
        assert "FAIL".equals(run(c,"ECO").get("status"));
        assert "FAIL".equals(run(fixture(),"BAD").get("status"));
        assert "FAIL".equals(run(fixture(),"ECR",(String[]) null).get("status"));
        assert "0".equals(run(fixture(),"ECO").get("movedCount"));
        c = fixture();
        c.tx = 1;
        assert "FAIL".equals(run(c,"ECO","a").get("status")) && !c.aborted && c.tx == 1;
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
        System.out.println("PASS: six conversions, common attributes, relationship allowlist, HTML, final endpoints, rollback, validation and original entry point");
    }
}
