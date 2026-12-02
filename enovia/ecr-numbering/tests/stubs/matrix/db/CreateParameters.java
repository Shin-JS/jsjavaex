package matrix.db;
import java.util.ArrayList;
import java.util.List;

public class CreateParameters {
    private String type;
    private String name;
    private final List<Attribute> attributes = new ArrayList<>();
    public interface CreateHandler { BusinessObject create(Context context) throws Exception; }
    public CreateHandler createHandler;
    public BusinessObject create(Context context) throws Exception { return createHandler.create(context); }
    public List<Attribute> getAttributeList() { return attributes; }
    public String getType() { return type; }
    public String getName() { return name; }
    public CreateParameters setType(String type) { this.type = type; return this; }
    public CreateParameters setName(String name) { this.name = name; return this; }
}
