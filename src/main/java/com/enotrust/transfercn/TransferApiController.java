package com.enotrust.transfercn;

import com.enotrust.blockchain.evidence.Sm3;
import com.enotrust.delivery.DeliverySource;
import com.enotrust.delivery.SpillStore;
import com.enotrust.gbaudit.AuditCategory;
import com.enotrust.gbaudit.AuditContext;
import com.enotrust.gbaudit.GbAuditLog;
import com.enotrust.gbaudit.UsageMeter;
import com.enotrust.gbapi.GbAuthService;
import com.enotrust.gbapi.GbHeaders;
import com.enotrust.gbapi.GbResponse;
import com.enotrust.gbapi.GbReturnCode;
import com.enotrust.gbsecurity.GbSecurityGuard;
import com.enotrust.gbsecurity.NetworkAcl;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 国标数据交付接口（NDI—TR—2025—05 第 7.3 节 + 附录 B）。
 *
 * <p>四个接口：API 数据接口（B.1/B.2）、批量流推（B.3/B.4）、批量流拉（B.5/B.6）、
 * 传输协商（B.7/B.8）。全部走 /api，与 EDC 原生 data plane 并存。</p>
 *
 * <p><b>M5 修复</b>：所有交付接口先过 {@link DeliveryGateService}——
 * 授权码必须绑定数字合约与策略，合约须生效且未被终止，本次行为须通过四态决策。
 * 遗留的 /transferGrant 手工授权一律拒绝，不再当"演示通过"。</p>
 *
 * <p><b>交付正文</b>由 {@link DeliverySource} 决定：{@code gb.delivery.source=edc} 时
 * 按数据产品的资产声明经 EDC 数据面管线取数；{@code demo} 时才读进程内演示数据。
 * 响应里的 {@code bodySource} 如实写明这一次的正文到底从哪来，
 * 配了真实数据源却取不到数一律返回错误码，不回落演示数据。</p>
 */
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class TransferApiController {

    private final TransferStore store;
    private final DeliveryGateService gate;
    private final DeliverySource delivery;
    private final SpillStore spill;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public TransferApiController(TransferStore store, DeliveryGateService gate,
                                 DeliverySource delivery, SpillStore spill) {
        this.store = store;
        this.gate = gate;
        this.delivery = delivery;
        this.spill = spill;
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
            @Context HttpHeaders hh,
            String body) {
        long t0 = System.nanoTime();

        GbHeaders h = GbHeaders.from(headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, issuerConnectorId, connectorProof, bodyHash, xForwardedFor));
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            auditBusiness("DATA_API", h, "VALIDATION_ERROR", t0, 0, hh);
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        Response auth = authCheck(h, "DATA_API", t0, hh);
        if (auth != null) return auth;
        Response aclDenied = dataAccess(h, "DATA_API", t0, hh);
        if (aclDenied != null) return aclDenied;

        var rr = store.resolve(h.ctrlInstructionId(), h.productId(),
                extractAuthCode(body, h.connectorProof()));
        if (rr.code() != null) {
            auditBusiness("DATA_API", h, "DENIED_GRANT", t0, 0, hh);
            return Response.ok(GbResponse.error(rr.code(), rr.detail())).build();
        }

        // 合约状态 + 四态决策闸门：不通过就不给数据。
        var gr = gate.check(rr.grant(), DeliveryGateService.contextFrom(headerMap(h), parseObject(body)));
        if (!gr.pass()) {
            return blocked(gr, h, "DATA_API", t0, hh);
        }

        DeliverySource.Fetched f;
        try {
            f = delivery.fetch(h.productId(), h.issuerConnectorId(), gr.contractId());
        } catch (DeliverySource.DeliverySourceUnavailable e) {
            auditBusiness("DATA_API", h, "DELIVERY_SOURCE_ERROR", t0, 0,
                    e.code() + " " + e.getMessage(), hh);
            return Response.ok(GbResponse.error(e.code(), e.getMessage())).build();
        } catch (RuntimeException e) {
            // 兜底：交付链路任何未受检异常都必须落成国标返回码，
            // 不能把 500 抛给调用方——500 无法区分"服务不可用"和"数据源不可达"。
            auditBusiness("DATA_API", h, "DELIVERY_SOURCE_ERROR", t0, 0,
                    GbReturnCode.INTERFACE_UNAVAILABLE + " " + e, hh);
            return Response.ok(GbResponse.error(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "交付取数异常：" + e.getClass().getSimpleName())).build();
        }
        auditBusiness("DATA_API", h, "SUCCESS", t0, f.body().length, hh);
        Map<String, Object> data = new LinkedHashMap<>(gr.toData());
        data.put("sequenceNum", h.sequenceNum());
        data.put("bodyHashVerified", h.bodyHash() != null);
        putBodyFacts(data, f);
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("Content-Type", contentType(f));
        header.put("X-Delivery-Source", f.source());
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功",
                data, header, decodeBody(f))).build();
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
            @HeaderParam("X-Forwarded-For") String xForwardedFor,
            @Context HttpHeaders hh,
            byte[] body) {
        long t0 = System.nanoTime();

        Map<String, String> raw = headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, sourceConnectorId, connectorProof, bodyHash, xForwardedFor);
        if (traceId != null) raw.put("traceId", traceId);
        if (streamId != null) raw.put("streamId", streamId);
        GbHeaders h = GbHeaders.from(raw);
        // 批量流推的发起方字段是 sourceConnectorId（B.3），复用 issuerConnectorId 槽位
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            auditBusiness("BATCH_PUSH", h, "VALIDATION_ERROR", t0, 0, hh);
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        Response auth = authCheck(h, "BATCH_PUSH", t0, hh);
        if (auth != null) return auth;
        Response aclDenied = dataAccess(h, "BATCH_PUSH", t0, hh);
        if (aclDenied != null) return aclDenied;
        var rr = store.resolve(h.ctrlInstructionId(), h.productId(),
                extractAuthCode(textOf(body), connectorProof));
        if (rr.code() != null) {
            auditBusiness("BATCH_PUSH", h, "DENIED_GRANT", t0, 0, hh);
            return Response.ok(GbResponse.error(rr.code(), rr.detail())).build();
        }
        var gr = gate.check(rr.grant(), DeliveryGateService.contextFrom(headerMap(h), parseObject(textOf(body))));
        if (!gr.pass()) {
            return blocked(gr, h, "BATCH_PUSH", t0, hh);
        }

        byte[] pushed = body == null ? new byte[0] : body;
        Map<String, Object> data = new LinkedHashMap<>(gr.toData());
        data.put("bytes", pushed.length);
        if (DeliverySource.MODE_EDC.equals(delivery.mode())) {
            // 真实数据源模式下，推送正文必须落到可指认的位置。
            // 落不了盘就报错——退回内存会让"推送成功"在重启后无从核对。
            if (!spill.enabled()) {
                auditBusiness("BATCH_PUSH", h, "SPILL_DISABLED", t0, pushed.length,
                        "gb.delivery.source=edc 但未启用落地目录", hh);
                return Response.ok(GbResponse.error(GbReturnCode.INTERFACE_UNAVAILABLE,
                        "gb.delivery.source=edc 但未启用落地目录（gb.delivery.spill.enabled / "
                                + "gb.delivery.spill.dir），拒绝把推送正文写入进程内存")).build();
            }
            try {
                SpillStore.Spilled s = spill.spill(h.productId(), h.sequenceNum(), pushed);
                data.put("spilledTo", s.path().toString());
                data.put("digest", s.digest());
                data.put("digestAlg", "SM3");
                data.put("note", "批量推正文已按原始字节落盘并给出 SM3 摘要；"
                        + "落盘不等于入库——该文件未登记为资产，/batchPull 不会自动看到它，"
                        + "需由数据提供方在管理面登记指向该文件的资产");
            } catch (IOException e) {
                auditBusiness("BATCH_PUSH", h, "SPILL_FAILED", t0, pushed.length, e.getMessage(), hh);
                return Response.ok(GbResponse.error(GbReturnCode.INTERFACE_UNAVAILABLE,
                        "批量推落盘失败：" + e.getMessage())).build();
            }
        } else {
            store.payload(h.productId(), textOf(body));
            data.put("note", "批量推已接收（进程内演示数据源，重启即丢）");
        }
        auditBusiness("BATCH_PUSH", h, "SUCCESS", t0, pushed.length, hh);
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功", data, null, null)).build();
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
            @HeaderParam("X-Forwarded-For") String xForwardedFor,
            @Context HttpHeaders hh,
            String body) {
        long t0 = System.nanoTime();

        Map<String, String> raw = headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, sourceConnectorId, connectorProof, bodyHash, xForwardedFor);
        if (techProviderCode != null) raw.put("techProviderCode", techProviderCode);
        if (shardingInfo != null) raw.put("shardingInfo", shardingInfo);
        GbHeaders h = GbHeaders.from(raw);
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            auditBusiness("BATCH_PULL", h, "VALIDATION_ERROR", t0, 0, hh);
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        Response auth = authCheck(h, "BATCH_PULL", t0, hh);
        if (auth != null) return auth;
        Response aclDenied = dataAccess(h, "BATCH_PULL", t0, hh);
        if (aclDenied != null) return aclDenied;
        var rr = store.resolve(h.ctrlInstructionId(), h.productId(),
                extractAuthCode(body, connectorProof));
        if (rr.code() != null) {
            auditBusiness("BATCH_PULL", h, "DENIED_GRANT", t0, 0, hh);
            return Response.ok(GbResponse.error(rr.code(), rr.detail())).build();
        }
        var gr = gate.check(rr.grant(), DeliveryGateService.contextFrom(headerMap(h), parseObject(body)));
        if (!gr.pass()) {
            return blocked(gr, h, "BATCH_PULL", t0, hh);
        }
        DeliverySource.Fetched f;
        try {
            f = delivery.fetch(h.productId(), h.issuerConnectorId(), gr.contractId());
        } catch (DeliverySource.DeliverySourceUnavailable e) {
            auditBusiness("BATCH_PULL", h, "DELIVERY_SOURCE_ERROR", t0, 0,
                    e.code() + " " + e.getMessage(), hh);
            return Response.ok(GbResponse.error(e.code(), e.getMessage())).build();
        } catch (RuntimeException e) {
            auditBusiness("BATCH_PULL", h, "DELIVERY_SOURCE_ERROR", t0, 0,
                    GbReturnCode.INTERFACE_UNAVAILABLE + " " + e, hh);
            return Response.ok(GbResponse.error(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "交付取数异常：" + e.getClass().getSimpleName())).build();
        }
        auditBusiness("BATCH_PULL", h, "SUCCESS", t0, f.body().length, hh);
        Map<String, Object> header = new LinkedHashMap<>();
        header.put("Content-Type", contentType(f));
        header.put("X-Delivery-Source", f.source());
        Map<String, Object> data = new LinkedHashMap<>(gr.toData());
        putBodyFacts(data, f);
        data.put("note", "B.6 无额外响应参数，报文内容为二进制数据流；"
                + "正文来源见 bodySource，SM3 摘要可用于核对完整性");
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功",
                data, header, decodeBody(f))).build();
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
            @Context HttpHeaders hh,
            String body) {
        long t0 = System.nanoTime();

        GbHeaders h = GbHeaders.from(headers(sequenceNum, productId,
                ctrlInstructiontId != null ? ctrlInstructiontId : ctrlInstructionIdAlias,
                targetConnectorId, issuerConnectorId, connectorProof, bodyHash, xForwardedFor));
        GbHeaders.ValidationResult vr = h.validate(body);
        if (!vr.ok) {
            auditBusiness("TRANSFER_NEGOTIATE", h, "VALIDATION_ERROR", t0, 0, hh);
            return Response.status(400).entity(GbResponse.validationError(vr.code, vr.message)).build();
        }
        Response auth = authCheck(h, "TRANSFER_NEGOTIATE", t0, hh);
        if (auth != null) return auth;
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
        auditBusiness("TRANSFER_NEGOTIATE", h, "SUCCESS", t0, 0, hh);
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "请求成功", data, null, null)).build();
    }

    /**
     * 合规授权下发（非国标接口，M5 新增）：合约+策略模块校验通过后下发授权码。
     * 这是 /data 认可的授权来源；此前 /transferGrant 手工登记的授权已被闸门拒绝。
     */
    @POST
    @Path("/transferAuthorize")
    public Response authorize(String body) {
        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        String ctrl = text(req, "ctrlInstructiontId");
        if (ctrl == null) ctrl = text(req, "ctrlInstructionId");
        String productId = text(req, "productId");
        String contractId = text(req, "contractId");
        String strategyId = text(req, "strategyId");
        if (ctrl == null || productId == null || contractId == null || strategyId == null) {
            return Response.status(400).entity(GbResponse.validationError(
                    GbReturnCode.REQUIRED_EMPTY,
                    "ctrlInstructiontId/productId/contractId/strategyId 为必填")).build();
        }

        var gr = gate.authorize(contractId, strategyId);
        if (!gr.pass()) {
            return Response.ok(GbResponse.data(gr.code(), gr.detail(), gr.toData(), null, null)).build();
        }

        String authCode = text(req, "authCode");
        if (authCode == null || authCode.isBlank()) {
            authCode = "AUTH-" + UUID.randomUUID().toString().replace("-", "");
        }
        long expiryMs = 0;
        String ttlText = text(req, "ttlSeconds");
        if (ttlText != null) {
            try {
                long ttl = Long.parseLong(ttlText);
                expiryMs = ttl > 0 ? System.currentTimeMillis() + ttl * 1000 : 0;
            } catch (NumberFormatException ignored) {
                expiryMs = 0;
            }
        }
        store.grant(ctrl, productId, authCode, expiryMs, contractId, strategyId);
        // 合约+策略闸门签发的授权码同时注册为 1 级可认证凭证（来源 CONTRACT）。
        // 身份标识取 body 的 identityId（缺省用发起方），使 /data 的凭证归属校验可核对。
        String authIdentity = text(req, "identityId");
        GbAuthService.shared().register(authCode, authIdentity, 1,
                "CONTRACT", expiryMs > 0 ? expiryMs - System.currentTimeMillis() : 0);
        String payload = text(req, "payload");
        boolean payloadIgnored = false;
        if (payload != null) {
            if (DeliverySource.MODE_EDC.equals(delivery.mode())) {
                // 真实数据源模式下正文由资产声明决定，这里再塞一个 payload
                // 就成了绕过资产库的旁路数据源，必须拒绝写入。
                payloadIgnored = true;
            } else {
                store.payload(productId, payload);
            }
        }

        Map<String, Object> out = new LinkedHashMap<>(gr.toData());
        out.put("authCode", authCode);
        out.put("ctrlInstructiontId", ctrl);
        out.put("productId", productId);
        out.put("expiryMs", expiryMs);
        out.put("payloadAccepted", !payloadIgnored);
        out.put("note", payloadIgnored
                ? "授权由合约+策略模块校验后下发；gb.delivery.source=edc，payload 已被忽略——"
                        + "交付正文取自数据产品的资产数据地址，/data 时仍会重跑四态决策"
                : "授权由合约+策略模块校验后下发；/data 交付时仍会重跑四态决策");
        return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, "授权已下发", out, null, null)).build();
    }

    /** 遗留手工授权接口：保留但闸门会拒绝，避免误以为它还能用于交付。 */
    @POST
    @Path("/transferGrant")
    public Response grant(String body) {
        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(
                    GbResponse.validationError(GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        if (DeliverySource.MODE_EDC.equals(delivery.mode())) {
            // edc 模式下这条路径既是"绕过合约"又是"绕过资产库"，两个口子都不能留。
            return Response.ok(GbResponse.error(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "gb.delivery.source=edc 时不接受手工授权与手工正文；"
                            + "请用 /transferAuthorize 由合约+策略下发授权，"
                            + "正文由资产数据地址决定")).build();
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
                "note", "遗留演示授权：未绑定合约与策略，/data 将拒绝；请改用 /transferAuthorize")).build();
    }

    // ── helpers ────────────────────────────────────────────────────────
    /**
     * 把"这次正文到底从哪来"写进响应 data。
     *
     * <p>四个字段是检查工具判定"交付正文是否来自真实数据源"的唯一依据：
     * bodySource（来源标识）、dataAddressType（资产声明类型）、bytes、SM3 摘要。
     * 演示模式与真实模式的区别在响应里必须一眼看得出来。</p>
     */
    private void putBodyFacts(Map<String, Object> data, DeliverySource.Fetched f) {
        byte[] body = f.body() == null ? new byte[0] : f.body();
        data.put("bodySource", f.source());
        data.put("dataAddressType", f.dataAddressType() == null ? "" : f.dataAddressType());
        data.put("assetId", f.assetId() == null ? "" : f.assetId());
        data.put("bytes", body.length);
        data.put("digest", Sm3.hash(body));
        data.put("digestAlg", "SM3");
        if ("EDC_DATA_PLANE".equals(f.source())) {
            data.put("note", "正文由 EDC 数据面按资产声明的数据地址（" + f.dataAddressType()
                    + "）取回；合约与策略闸门已实际执行");
        } else {
            data.put("note", "正文来自进程内演示数据，不是真实数据源；合约与策略闸门已实际执行");
        }
    }

    private static String contentType(DeliverySource.Fetched f) {
        String ct = f.contentType();
        return ct == null || ct.isBlank() ? MediaType.APPLICATION_JSON : ct;
    }

    /**
     * 正文字节 → 报文体字符串。
     *
     * <p>B.1/B.2 的报文体是结构化报文，二进制本应走 B.5/B.6 流式接口。
     * 这里按 UTF-8 解码让文本类数据可直接读取，同时返回 bytes 与 SM3 摘要，
     * 调用方据此能判断是否发生了字符集损失——不假装二进制也是纯文本。</p>
     */
    private static String decodeBody(DeliverySource.Fetched f) {
        byte[] b = f.body();
        return b == null ? "" : new String(b, StandardCharsets.UTF_8);
    }

    private static String textOf(byte[] body) {
        return body == null ? null : new String(body, StandardCharsets.UTF_8);
    }

    /** 授权码来源：Body 里的 authCode 字段，或 connectorProof 头。 */
    private String extractAuthCode(String body, String connectorProof) {
        JsonNode req = parse(body);
        String fromBody = req == null ? null : text(req, "authCode");
        return fromBody != null ? fromBody : connectorProof;
    }

    /** 统一认证拦截：参数校验通过后、业务闸门前调用；失败返回 12*** 码，并记审计。 */
    private Response authCheck(GbHeaders h, String event, long t0, HttpHeaders hh) {
        var r = GbAuthService.shared().authenticate(h.connectorProof(), h.issuerConnectorId());
        if (r.ok) return null;
        auditBusiness(event, h, "DENIED_AUTH", t0, 0, r.code + " " + r.detail, hh);
        return Response.status(Response.Status.UNAUTHORIZED)
                .entity(GbResponse.validationError(r.code, r.detail)).build();
    }

    private Response blocked(DeliveryGateService.GateResult g, GbHeaders h, String event,
                             long t0, HttpHeaders hh) {
        auditBusiness(event, h, "DENIED_POLICY", t0, 0, g.code() + " " + g.detail(), hh);
        Map<String, Object> d = new LinkedHashMap<>(g.toData());
        d.put("reason", g.detail());
        return Response.ok(GbResponse.data(g.code(), g.detail(), d, null, null)).build();
    }

    /**
     * 网络白名单 + 数据资源 ACL 闸门（连接器国标 8.2 b）。
     *
     * <p>位置在统一认证之后、授权码解析之前：先判"这个来源、这个身份能不能碰这个产品"，
     * 再判"有没有授权码、合约是否生效"。这样被 ACL 拦下的请求不会因为"顺便也没授权码"
     * 而把拒绝原因说成授权问题——拒绝原因必须准确，否则排障和追责都会走错方向。</p>
     */
    private Response dataAccess(GbHeaders h, String event, long t0, HttpHeaders hh) {
        var d = GbSecurityGuard.shared().checkDataAccess(
                h.productId(), h.issuerConnectorId(), h.xForwardedFor());
        if (d.allowed()) {
            return null;
        }
        auditBusiness(event, h, "DENIED_ACL", t0, 0, d.code() + " " + d.detail(), hh);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("layer", d.layer());
        data.put("reason", d.detail());
        data.put("sourceIp", NetworkAcl.normalize(h.xForwardedFor()));
        return Response.status(Response.Status.FORBIDDEN)
                .entity(GbResponse.data(d.code(), d.detail(), data, null, null)).build();
    }

    /**
     * 业务日志 + 用量计量（SC-07 b / SC-08 / IAM-10）。
     *
     * <p>一条记录同时承载三件事：访问了哪个数据产品（productId/ctrlInstructiontId）、
     * 责任链（责任主体/执行者/通道/用途，见 {@link AuditContext}）、以及本次的
     * 字节数与耗时（用量口径）。耗时是本方法入口到返回的真实耗时，不是估算。</p>
     */
    private void auditBusiness(String event, GbHeaders h, String result,
                               long startNanos, long bytes, HttpHeaders hh) {
        auditBusiness(event, h, result, startNanos, bytes, "", hh);
    }

    private void auditBusiness(String event, GbHeaders h, String result,
                               long startNanos, long bytes, String reason, HttpHeaders hh) {
        long ms = Math.max(0, (System.nanoTime() - startNanos) / 1_000_000);
        AuditContext ctx = auditContext(hh, h.issuerConnectorId());
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("productId", h.productId());
        d.put("ctrlInstructiontId", h.ctrlInstructionId());
        d.put("targetConnectorId", h.targetConnectorId());
        d.put("sequenceNum", h.sequenceNum());
        d.put("bytes", bytes);
        d.put("durationMs", ms);
        if (reason != null && !reason.isBlank()) {
            d.put("reason", reason);
        }
        GbAuditLog.shared().record(AuditCategory.BUSINESS, event, ctx, result, d);

        Map<String, String> dims = new LinkedHashMap<>();
        dims.put("identityId", ctx.identityId());
        dims.put("principalId", ctx.principalId());
        dims.put("executorId", ctx.executorId());
        dims.put("executorType", ctx.executorType());
        dims.put("channel", ctx.channel());
        dims.put("productId", h.productId());
        dims.put("ctrlInstructionId", h.ctrlInstructionId());
        UsageMeter.shared().record(dims, ms, bytes);
    }

    /** 责任链上下文：请求头优先，缺失则退回 issuerConnectorId 并标 INFERRED。 */
    private AuditContext auditContext(HttpHeaders hh, String issuer) {
        return AuditContext.from(hh == null ? null : hh::getHeaderString, issuer);
    }

    private static Map<String, String> headerMap(GbHeaders h) {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("issuerConnectorId", h.issuerConnectorId());
        m.put("productId", h.productId());
        return m;
    }

    private Map<String, Object> parseObject(String body) {
        if (body == null || body.isBlank()) return Map.of();
        try {
            return mapper.readValue(body, new TypeReference<Map<String, Object>>() { });
        } catch (Exception e) {
            return Map.of();
        }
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
