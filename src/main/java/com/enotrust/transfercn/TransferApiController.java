package com.enotrust.transfercn;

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

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 国标数据交付接口（NDI—TR—2025—05 第 7.3 节 + 附录 B）。
 *
 * <p>四个接口：API 数据接口（B.1/B.2）、批量流推（B.3/B.4）、批量流拉（B.5/B.6）、
 * 传输协商（B.7/B.8）。全部走 /api，与 EDC 原生 data plane 并存。</p>
 *
 * <p>诚实边界：数据传输用进程内演示数据源，未接 EDC DataPlane/DPS。
 * 响应里 note 字段明确标注，不冒充真实交付。</p>
 */
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class TransferApiController {

    private final TransferStore store;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public TransferApiController(TransferStore store) {
        this.store = store;
    }

    /** 7.3.1 API 数据接口（B.1/B.2）。 */
    @POST
    @Path("/data")
    public Response dataApi(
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

        String grantErr = store.verifyGrant(h.ctrlInstructionId(), h.productId(),
                extractAuthCode(body, h.connectorProof()));
        if (grantErr != null) {
            return Response.ok(GbResponse.error(grantErr, null)).build();
        }

        String payload = store.payload(h.productId());
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("sequenceNum", h.sequenceNum());
        data.put("bodyHashVerified", h.bodyHash() != null);
        data.put("note", "进程内演示数据源；真实交付应接 EDC DataPlane/DPS");
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("Content-Type", MediaType.APPLICATION_JSON);
        header.put("X-Demo-Source", "enotrust-transfercn");
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功",
                data, header, payload == null ? "" : payload)).build();
    }

    /** 7.3.2 批量数据流（推）（B.3/B.4）。Body 是二进制流，方法级覆盖类级 JSON Consumes。 */
    @POST
    @Path("/batchPush")
    @Consumes({"application/octet-stream", MediaType.APPLICATION_JSON, MediaType.TEXT_PLAIN})
    public Response batchPush(
            @HeaderParam("sequenceNum") String sequenceNum,
            @HeaderParam("productId") String productId,
            @HeaderParam("ctrlInstructiontId") String ctrlInstructiontId,
            @HeaderParam("ctrlInstructionId") String ctrlInstructionIdAlias,
            @HeaderParam("targetConnectorId") String targetConnectorId,
            @HeaderParam("sourceConnectorId") String sourceConnectorId,
            @HeaderParam("connectorProof") String connectorProof,
            @HeaderParam("bodyHash") String bodyHash,
            @HeaderParam("traceId") String traceId,
            @HeaderParam("streamId") String streamId,
            String body) {

        Map<String, String> raw = headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, sourceConnectorId, connectorProof, bodyHash, null);
        if (traceId != null) raw.put("traceId", traceId);
        if (streamId != null) raw.put("streamId", streamId);
        GbHeaders h = GbHeaders.from(raw);
        // 批量流推的发起方字段是 sourceConnectorId（B.3），复用 issuerConnectorId 槽位
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        String grantErr = store.verifyGrant(h.ctrlInstructionId(), h.productId(),
                extractAuthCode(body, connectorProof));
        if (grantErr != null) {
            return Response.ok(GbResponse.error(grantErr, null)).build();
        }
        store.payload(productId, body);
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功",
                Map.of("note", "批量推已接收（演示）", "bytes", body == null ? 0 : body.length()),
                null, null)).build();
    }

    /** 7.3.2 批量数据流（拉）（B.5/B.6）。 */
    @POST
    @Path("/batchPull")
    public Response batchPull(
            @HeaderParam("sequenceNum") String sequenceNum,
            @HeaderParam("productId") String productId,
            @HeaderParam("ctrlInstructiontId") String ctrlInstructiontId,
            @HeaderParam("ctrlInstructionId") String ctrlInstructionIdAlias,
            @HeaderParam("targetConnectorId") String targetConnectorId,
            @HeaderParam("sourceConnectorId") String sourceConnectorId,
            @HeaderParam("connectorProof") String connectorProof,
            @HeaderParam("bodyHash") String bodyHash,
            @HeaderParam("techProviderCode") String techProviderCode,
            @HeaderParam("shardingInfo") String shardingInfo,
            String body) {

        Map<String, String> raw = headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, sourceConnectorId, connectorProof, bodyHash, null);
        if (techProviderCode != null) raw.put("techProviderCode", techProviderCode);
        if (shardingInfo != null) raw.put("shardingInfo", shardingInfo);
        GbHeaders h = GbHeaders.from(raw);
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        String grantErr = store.verifyGrant(h.ctrlInstructionId(), h.productId(),
                extractAuthCode(body, connectorProof));
        if (grantErr != null) {
            return Response.ok(GbResponse.error(grantErr, null)).build();
        }
        String payload = store.payload(productId);
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("X-Demo-Source", "enotrust-transfercn-batch");
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功",
                Map.of("note", "B.6 无额外响应参数，报文内容为二进制数据流"),
                header, payload == null ? "" : payload)).build();
    }

    /** 7.3.3 数据传输协商（B.7/B.8）。 */
    @POST
    @Path("/transferNegotiate")
    public Response negotiate(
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
        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        String mode = text(req, "transferMode");
        if (mode == null || !(mode.equals("push") || mode.equals("pull"))) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.FORMAT_ERROR, "transferMode 只接受 push 或 pull")).build();
        }
        String issuedTime = text(req, "issuedTime");
        if (issuedTime == null || issuedTime.isBlank()) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.REQUIRED_EMPTY, "issuedTime 为必填（附录 B.7，标准原文类型写 Sting 为笔误）")).build();
        }
        // 标准写长度 20 但未给格式，带时区的 ISO-8601 会超过 20；这里只校验非空，
        // 长度异常写进响应 note 而不拒绝，避免把实现选择当成标准强制。
        boolean lengthNote = issuedTime.length() != 20;

        TransferSession s = new TransferSession(h.sequenceNum(), h.productId(),
                h.ctrlInstructionId(), h.targetConnectorId(), h.issuerConnectorId(), mode,
                text(req, "receiveAddr"), text(req, "transferprotocolType"),
                text(req, "transferreceiveaddrUrl"), System.currentTimeMillis());
        store.session(h.sequenceNum(), s);

        Map<String, Object> data = new LinkedHashMap<>();
        data.putAll(s.toMap(h.targetConnectorId()));
        data.put("dataacquiAddr", Map.of(
                "transferprotocolType", "HTTPS",
                "transferreceiveaddrUrl", "https://localhost:19191/api/batchPull"));
        data.put("note", "协商会话存于进程内；真实场景应联动 EDC TransferProcess"
                + (lengthNote ? "；issuedTime 长度非 20（标准未给格式，带时区 ISO-8601 会更长）" : ""));
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功", data, null, null)).build();
    }

    /** 本地注册授权（非国标接口，演示用）。 */
    @POST
    @Path("/transferGrant")
    public Response grant(String body) {
        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        String ctrl = text(req, "ctrlInstructiontId");
        if (ctrl == null) ctrl = text(req, "ctrlInstructionId");
        String pid = text(req, "productId");
        if (ctrl == null || pid == null) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.REQUIRED_EMPTY, "ctrlInstructiontId/productId 为必填")).build();
        }
        String authCode = text(req, "authCode");
        long ttl = 0;
        String ttlText = text(req, "ttlSeconds");
        if (ttlText != null) {
            try {
                ttl = System.currentTimeMillis() + Long.parseLong(ttlText) * 1000;
            } catch (NumberFormatException ignored) {
                ttl = 0;
            }
        }
        store.grant(ctrl, pid, authCode, ttl);
        String payload = text(req, "payload");
        if (payload != null) store.payload(pid, payload);
        return Response.ok(Map.of("status", "10000", "message", "授权已登记",
                "note", "本地演示授权；真实场景应由合约/策略模块下发控制指令")).build();
    }

    /** 授权码来源：Body 里的 authCode 字段，或 connectorProof 头。 */
    private String extractAuthCode(String body, String connectorProof) {
        JsonNode req = parse(body);
        String fromBody = req == null ? null : text(req, "authCode");
        return fromBody != null ? fromBody : connectorProof;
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
}
