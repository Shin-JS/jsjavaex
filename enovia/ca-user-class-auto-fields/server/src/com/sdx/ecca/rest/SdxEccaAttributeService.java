package com.sdx.ecca.rest;

import com.dassault_systemes.platform.restServices.RestService;
import com.matrixone.apps.domain.DomainObject;
import jakarta.json.Json;
import jakarta.json.JsonArrayBuilder;
import jakarta.json.JsonObject;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.WebApplicationException;
import jakarta.ws.rs.core.Response;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import matrix.db.Context;
import matrix.util.StringList;

/** CA 속성 제어 객체와 상세 조회에 필요한 CA 정보를 현재 사용자 권한으로 읽습니다. */
@Path("/attributes")
public class SdxEccaAttributeService extends RestService {
    // 등록창 속성 제어 기준정보 타입입니다.
    private static final String CONTROL_TYPE = "sdxECAttributeControl";
    private static final String CA_ORGANIZATION = "attribute[sdxECOrganization]";
    private static final String[] FIELDS = {
        "sdxECAttributeName", "sdxECAttributeOrder", "sdxECAttributeOrganization",
        "sdxECAttributeState", "sdxECAttributeRead", "sdxECAttributeEdit",
        "sdxECAttributeMandatory", "sdxECAttributeMandatoryCheck"
    };
    private static final Logger LOG = Logger.getLogger(SdxEccaAttributeService.class.getName());

    @GET
    @Path("/context/{objectId}")
    @Produces("application/json")
    public Response readObjectContext(@jakarta.ws.rs.core.Context HttpServletRequest request,
            @PathParam("objectId") String objectId) {
        Context context = null;
        try {
            context = getAuthenticatedContext(request, true);
            if (context == null) return error(401, "LOGIN_REQUIRED");
            if (objectId == null || !objectId.matches("[A-Za-z0-9.-]{1,128}")) {
                return error(400, "INVALID_OBJECT_ID");
            }
            StringList selects = new StringList();
            selects.add("type");
            selects.add("policy");
            selects.add("current");
            selects.add(CA_ORGANIZATION);
            selects.add("current.access[read]");
            Map<?, ?> info = DomainObject.newInstance(context, objectId).getInfo(context, selects);
            if (!"true".equalsIgnoreCase(String.valueOf(info.get("current.access[read]")))) {
                return error(403, "OBJECT_READ_DENIED");
            }
            return Response.ok(Json.createObjectBuilder().add("success", true).add("id", objectId)
                .add("type", scalar(info, "type")).add("policy", scalar(info, "policy"))
                .add("current", scalar(info, "current")).add("organization", scalar(info, CA_ORGANIZATION))
                .build().toString(), "application/json").header("Cache-Control", "no-store").build();
        } catch (WebApplicationException exception) {
            return error(exception.getResponse().getStatus(), "AUTHENTICATION_FAILED");
        } catch (Exception exception) {
            LOG.log(Level.WARNING, "[sdxECCA] Object control context query failed", exception);
            return error(500, "OBJECT_CONTROL_CONTEXT_QUERY_FAILED");
        } finally {
            if (context != null) {
                try { context.shutdown(); }
                catch (Exception exception) { LOG.log(Level.WARNING, "[sdxECCA] Context shutdown failed", exception); }
            }
        }
    }

    private static String scalar(Map<?, ?> info, String name) {
        Object value = info.get(name);
        if (value == null) return "";
        if (!(value instanceof String)) throw new IllegalArgumentException("Non-scalar object field: " + name);
        return ((String) value).trim();
    }

    @GET
    @Path("/control")
    @Produces("application/json")
    public Response readControl(@jakarta.ws.rs.core.Context HttpServletRequest request,
            @QueryParam("state") String state, @QueryParam("policy") String policy,
            @QueryParam("organizationCode") String organizationCode) {
        Context context = null;
        try {
            context = getAuthenticatedContext(request, true);
            if (context == null) return error(401, "LOGIN_REQUIRED");
            // MQL where에 보간하기 전에 따옴표/역슬래시/연산자를 허용하지 않는 상태명만 받습니다.
            if (state == null || !state.matches("[\\p{L}\\p{N}_ .:-]{1,128}") ||
                    !state.equals(state.trim())) return error(400, "INVALID_STATE");
            String organization = organizationCode == null ? "MX" : organizationCode;
            if (!"MX".equals(organization) && !"NW".equals(organization)) return error(400, "INVALID_ORGANIZATION");
            StringList selects = new StringList();
            // 등록창은 저장에 사용하는 policy를 전달합니다. 기존 상태 전용 호출은 유지합니다.
            if (policy != null && (!policy.matches("[A-Za-z0-9_]{3,128}"))) {
                return error(400, "INVALID_POLICY");
            }
            for (String field : FIELDS) selects.add("attribute[" + field + "]");
            // DB 조회 단계부터 조건을 제한합니다. 다른 사업부/상태의 규칙은 읽지 않습니다.
            String where = "attribute[sdxECAttributeOrganization] == '" + organization + "' && " +
                "attribute[sdxECAttributeState] == '" + state + "'";
            if (policy != null) {
                where += " && attribute[sdxECAttributeType] == '" + policy.substring(policy.length() - 3) + "'";
            }
            List rows = DomainObject.findObjects(context, CONTROL_TYPE, "*", "*", "*", "*",
                where, false, selects);
            if (rows == null) throw new IllegalStateException("Control query returned null");
            return Response.ok(makeResponse(rows, state, organization).toString(), "application/json")
                .header("Cache-Control", "no-store").build();
        } catch (WebApplicationException exception) {
            return error(exception.getResponse().getStatus(), "AUTHENTICATION_FAILED");
        } catch (IllegalArgumentException exception) {
            LOG.log(Level.WARNING, "[sdxECCA] Invalid attribute control configuration", exception);
            return error(409, "INVALID_ATTRIBUTE_CONTROL");
        } catch (Exception exception) {
            LOG.log(Level.WARNING, "[sdxECCA] Attribute control query failed", exception);
            return error(500, "ATTRIBUTE_CONTROL_QUERY_FAILED");
        } finally {
            if (context != null) {
                try { context.shutdown(); }
                catch (Exception exception) { LOG.log(Level.WARNING, "[sdxECCA] Context shutdown failed", exception); }
            }
        }
    }

    static JsonObject makeResponse(List rows, String state, String organization) {
        if (rows.size() > 1000) throw new IllegalArgumentException("Too many attribute controls");
        Map<String, JsonObject> rulesByName = new HashMap<>();
        for (Object item : rows) {
            if (!(item instanceof Map)) throw new IllegalArgumentException("Invalid control row");
            Map row = (Map) item;
            if (!organization.equals(value(row, FIELDS[2])) || !state.equals(value(row, FIELDS[3]))) {
                throw new IllegalArgumentException("Unexpected control scope");
            }
            String name = value(row, FIELDS[0]);
            if (name.isEmpty()) throw new IllegalArgumentException("Empty attribute name");
            String order = value(row, FIELDS[1]);
            if (!order.matches("[0-9]{1,9}")) throw new IllegalArgumentException("Invalid attribute order: " + name);
            JsonObject rule = Json.createObjectBuilder().add("name", name).add("order", Integer.parseInt(order))
                .add("read", flag(row, FIELDS[4])).add("edit", flag(row, FIELDS[5]))
                .add("mandatory", flag(row, FIELDS[6])).add("mandatoryCheck", flag(row, FIELDS[7])).build();
            JsonObject existing = rulesByName.putIfAbsent(name, rule);
            if (existing != null && !existing.equals(rule)) {
                throw new IllegalArgumentException("Conflicting attribute controls: " + name
                    + " (organization=" + organization + ", state=" + state + ")");
            }
        }
        List<JsonObject> rules = new ArrayList<>(rulesByName.values());
        rules.sort(Comparator.comparingInt((JsonObject rule) -> rule.getInt("order"))
            .thenComparing(rule -> rule.getString("name")));
        JsonArrayBuilder attributes = Json.createArrayBuilder();
        for (JsonObject rule : rules) attributes.add(rule);
        return Json.createObjectBuilder().add("success", true).add("type", "sdxECChangeAction")
            .add("organization", organization).add("state", state).add("attributes", attributes).build();
    }

    private static String value(Map row, String name) {
        Object value = row.get("attribute[" + name + "]");
        if (!(value instanceof String)) throw new IllegalArgumentException("Missing or non-scalar control: " + name);
        return ((String) value).trim();
    }

    private static boolean flag(Map row, String name) {
        String value = value(row, name);
        // X는 N과 동일하게 false로 내려 UI/분류의 기존 boolean 처리를 사용합니다.
        if (!"Y".equals(value) && !"N".equals(value) && !"X".equals(value)) {
            throw new IllegalArgumentException("Expected Y/N/X: " + name);
        }
        return "Y".equals(value);
    }

    private static Response error(int status, String message) {
        return Response.status(status).entity(Json.createObjectBuilder().add("success", false)
            .add("error", message).build().toString()).type("application/json")
            .header("Cache-Control", "no-store").build();
    }
}
