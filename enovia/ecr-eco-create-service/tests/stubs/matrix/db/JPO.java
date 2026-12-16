package matrix.db;

import java.io.*;
import java.util.Base64;

public class JPO {
    public static Object args;

    public static String[] packArgs(Object value) throws Exception {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (ObjectOutputStream stream = new ObjectOutputStream(bytes)) {
            stream.writeObject(value);
        }
        return new String[] {Base64.getEncoder().encodeToString(bytes.toByteArray())};
    }

    public static Object unpackArgs(String[] packed) {
        if ("packed".equals(packed[0])) return args;
        byte[] bytes = Base64.getDecoder().decode(packed[0]);
        try (ObjectInputStream stream = new ObjectInputStream(new ByteArrayInputStream(bytes))) {
            return stream.readObject();
        } catch (Exception failure) {
            throw new AssertionError(failure);
        }
    }
}
