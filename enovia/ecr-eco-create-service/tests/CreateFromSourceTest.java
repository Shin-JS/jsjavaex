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
        return new sdxEcrEcoCreateService_mxJPO(c,null).createFromSource(c,new String[]{"packed"});
    }

    public static void main(String[] args) {
        Logger.getLogger("sdx.createEcrEco").setLevel(Level.OFF);
        for (String source : Arrays.asList("sdxECR","sdxECO")) {
            for (String kind : Arrays.asList("ECR","ECO","ECN")) {
                Context c = fixture();
                c.policy = source;
                Map<String,String> result = run(c,kind,"a","b");
                assert "SUCCESS".equals(result.get("status")) && "new".equals(result.get("id"));
                assert "2".equals(result.get("movedCount")) && c.tx == 0;
                assert "new,left".equals(c.links.get("a")) && "right,new".equals(c.links.get("b"));
                assert "src,stay".equals(c.links.get("keep"));
                assert kind.equals(c.target.get("sdxECType")) && "NW".equals(c.target.get("sdxECOrganization"));
                assert "original".equals(c.description) && c.classified;
                for (String key : Arrays.asList("Synopsis","ClassCCMAttr","sdxECPlan"))
                    assert "copied".equals(c.target.get(key));
                assert "".equals(c.target.get("Owner")) && !c.target.containsKey("sdxMissing");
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
        c = fixture();
        Map<String,String> plain = new HashMap<>();
        plain.put("organization","NW");
        plain.put("changeKind","ECR");
        JPO.args = plain;
        assert "SUCCESS".equals(new sdxEcrEcoCreateService_mxJPO(c,null)
                .createEcrEco(c,new String[]{"packed"}).get("status"));
        assert "REST 등록".equals(c.target.get("Synopsis"));
        System.out.println("PASS: six conversions, selected endpoints, rollback, validation and original entry point");
    }
}
