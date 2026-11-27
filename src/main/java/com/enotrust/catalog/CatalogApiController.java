package com.enotrust.catalog;

import com.enotrust.gbapi.GbAuthService;
import com.enotrust.gbapi.GbHeaders;
import com.enotrust.gbapi.GbResponse;
import com.enotrust.gbapi.GbReturnCode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 国标数据产品目录查询接口（NDI—TR—2025—05 第 7.2 节 + 附录 A）。
 *
 * <p>路径 /api/catalogSearch、/api/catalogDetail，与 EDC 原生
 * /management/v3/catalog 并存。响应字段 code/message + status/msg 双写。</p>
 *
 * <p>诚实边界：本目录是进程内演示数据，未接真实 EDC AssetIndex/FederatedCatalog。
 * 注册条目时若来源标记为 LOCAL_DEMO，详情响应里带 note 字段说明，不冒充真实产品。</p>
 */
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class CatalogApiController {

    private final CatalogStore store;
    private final CatalogAssetSource source;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public CatalogApiController(CatalogStore store, CatalogAssetSource source) {
        this.store = store;
        this.source = source;
    }

    /** 7.2.1 目录检索（附录 A.1/A.2）。 */
    @POST
    @Path("/catalogSearch")
    public Response catalogSearch(
            @HeaderParam("sequenceNum") String sequenceNum,
            @HeaderParam("productId") String productId,
            @HeaderParam("ctrlInstructiontId") String ctrlInstructiontId,
            @HeaderParam("ctrlInstructionId") String ctrlInstructionIdAlias,
            @HeaderParam("targetConnectorId") String targetConnectorId,
            @HeaderParam("issuerConnectorId") String issuerConnectorId,
            @HeaderParam("connectorProof") String connectorProof,
            @HeaderParam("bodyHash") String bodyHash,
            @HeaderParam("X-Forwarded-For") String xForwardedFor,
            String body) {

        GbHeaders h = GbHeaders.from(headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, issuerConnectorId, connectorProof, bodyHash, xForwardedFor));
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        Response auth = authCheck(h);
        if (auth != null) return auth;

        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }

        String keywords = text(req, "keywords");
        String order = text(req, "order");
        if (order != null && !"asc".equalsIgnoreCase(order) && !"dsc".equalsIgnoreCase(order)) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.FORMAT_ERROR, "order 只接受 dsc 或 asc")).build();
        }
        int offset = parseInt(text(req, "offset"), 0);
        int limit = parseInt(text(req, "limit"), 10);
        if (offset < 0 || limit < 0 || limit > 1000) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.FORMAT_ERROR, "offset/limit 非法或 limit>1000")).build();
        }

        List<CatalogEntry> page;
        int total;
        try {
            page = source.search(keywords, order, offset, limit);
            total = source.count(keywords);
        } catch (CatalogAssetSource.CatalogSourceUnavailable e) {
            return Response.ok(GbResponse.catalog(
                    GbReturnCode.INTERFACE_UNAVAILABLE, e.getMessage(), null)).build();
        }

        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", String.valueOf(total));
        List<Map<String, Object>> resultData = new ArrayList<>();
        for (CatalogEntry e : page) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("productId", e.productId());
            item.put("productName", e.productName());
            item.put("dscription", e.dscription());
            item.put("connectorId", e.connectorId());
            resultData.add(item);
        }
        data.put("resultData", resultData);
        data.put("source", source.edcActive() ? "EDC_ASSET_INDEX" : "LOCAL_DEMO");
        return Response.ok(GbResponse.catalog(GbReturnCode.SUCCESS, "请求成功", data)).build();
    }

    /** 7.2.2 目录详情（附录 A.3/A.4）。 */
    @POST
    @Path("/catalogDetail")
    public Response catalogDetail(
            @HeaderParam("sequenceNum") String sequenceNum,
            @HeaderParam("productId") String productId,
            @HeaderParam("ctrlInstructiontId") String ctrlInstructiontId,
            @HeaderParam("ctrlInstructionId") String ctrlInstructionIdAlias,
            @HeaderParam("targetConnectorId") String targetConnectorId,
            @HeaderParam("issuerConnectorId") String issuerConnectorId,
            @HeaderParam("connectorProof") String connectorProof,
            @HeaderParam("bodyHash") String bodyHash,
            @HeaderParam("X-Forwarded-For") String xForwardedFor,
            String body) {

        GbHeaders h = GbHeaders.from(headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, issuerConnectorId, connectorProof, bodyHash, xForwardedFor));
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        Response auth = authCheck(h);
        if (auth != null) return auth;

        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        String pid = text(req, "productId");
        if (pid == null || pid.isBlank()) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.REQUIRED_EMPTY, "productId 为必填")).build();
        }
        CatalogEntry entry;
        try {
            entry = source.find(pid);
        } catch (CatalogAssetSource.CatalogSourceUnavailable e) {
            return Response.ok(GbResponse.catalog(
                    GbReturnCode.INTERFACE_UNAVAILABLE, e.getMessage(), null)).build();
        }
        if (entry == null) {
            return Response.ok(GbResponse.catalog(GbReturnCode.UNKNOWN, "数据产品不存在", null)).build();
        }
        Map<String, Object> product = new LinkedHashMap<>();
        product.put("productId", entry.productId());
        product.put("productName", entry.productName());
        product.put("dscription", entry.dscription());
        product.put("description", entry.dscription()); // 修正拼写别名
        product.put("connectorId", entry.connectorId());
        product.put("metadata", entry.metadata());
        product.put("updatedAt", entry.updatedAt());
        product.put("source", entry.source());
        product.put("note", CatalogEntry.SOURCE_EDC_ASSET.equals(entry.source())
                ? "来自 EDC AssetIndex：资产管理面里的资产即数据产品，属性 gb:* 映射为国标字段"
                : "进程内演示条目（gb.catalog.source=demo）；未接 EDC AssetIndex");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("product", product);
        return Response.ok(GbResponse.catalog(GbReturnCode.SUCCESS, "请求成功", data)).build();
    }

    /** 本地注册演示条目（非国标接口，便于自检与联调）。 */
    @POST
    @Path("/catalogRegister")
    public Response register(String body) {
        if (source.edcConfigured()) {
            // edc 模式下检索读 AssetIndex，这里注册的条目不会被搜到——不制造"注册了却查不到"的假象
            return Response.ok(Map.of(
                    "status", GbReturnCode.INTERFACE_UNAVAILABLE,
                    "message", "当前 gb.catalog.source=edc，演示注册不参与检索；"
                            + "请经 Management API POST /management/v4/assets 建资产，"
                            + "资产 id 即 productId")).build();
        }
        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        String pid = text(req, "productId");
        String name = text(req, "productName");
        String desc = text(req, "dscription");
        if (desc == null) desc = text(req, "description");
        if (pid == null || name == null || desc == null) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.REQUIRED_EMPTY, "productId/productName/dscription 为必填")).build();
        }
        String connectorId = text(req, "connectorId");
        String metadata = text(req, "metadata");
        store.register(new CatalogEntry(pid, name, desc,
                connectorId == null ? "local-demo-connector" : connectorId,
                metadata, System.currentTimeMillis()));
        return Response.ok(Map.of("status", "10000", "message", "已注册", "productId", pid)).build();
    }

    private static Map<String, String> headers(String sequenceNum, String productId,
                                                String ctrl, String target, String issuer,
                                                String proof, String bodyHash, String xff) {
        Map<String, String> m = new LinkedHashMap<>();
        put(m, "sequenceNum", sequenceNum);
        put(m, "productId", productId);
        put(m, "ctrlInstructiontId", ctrl);
        put(m, "targetConnectorId", target);
        put(m, "issuerConnectorId", issuer);
        put(m, "connectorProof", proof);
        put(m, "bodyHash", bodyHash);
        put(m, "X-Forwarded-For", xff);
        return m;
    }

    private static void put(Map<String, String> m, String k, String v) {
        if (v != null) m.put(k, v);
    }

    /** 统一认证拦截：参数校验通过后、业务逻辑前调用；失败返回 12*** 码。 */
    private static Response authCheck(GbHeaders h) {
        var r = GbAuthService.shared().authenticate(h.connectorProof(), h.issuerConnectorId());
        if (r.ok) return null;
        return Response.status(Response.Status.UNAUTHORIZED)
                .entity(GbResponse.validationError(r.code, r.detail)).build();
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) return null;
        try {
            JsonNode n = mapper.readTree(body);
            return n != null && n.isObject() ? n : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String text(JsonNode n, String field) {
        JsonNode v = n.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static int parseInt(String s, int def) {
        if (s == null) return def;
        try {
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            return -1;
        }
    }
}
