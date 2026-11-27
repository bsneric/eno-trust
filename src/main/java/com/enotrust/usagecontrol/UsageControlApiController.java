package com.enotrust.usagecontrol;

import com.enotrust.blockchain.evidence.EvidenceRecord;
import com.enotrust.blockchain.evidence.EvidenceService;
import com.enotrust.blockchain.evidence.Sm3;
import com.enotrust.contract.store.ContractStore;
import com.enotrust.usagecontrol.model.Decision;
import com.enotrust.usagecontrol.model.UsageStrategy;
import com.enotrust.usagecontrol.model.VerificationContext;
import com.enotrust.usagecontrol.service.DecisionService;
import com.enotrust.usagecontrol.service.StrategyParser;
import com.enotrust.usagecontrol.store.StrategyStore;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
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
 * 国标使用控制 4 个接口（使用控制技术要求 第 7 章）+ 1 个辅助校验接口。
 *
 * <p>挂载在 default web context（/api）下。接口编码与标准一致：
 * /strategySend（别名 /strategyIssuance）、/executionFeedback、
 * /abnormalTermination、/fulfillmentProof。</p>
 */
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class UsageControlApiController {

    private final StrategyStore strategyStore;
    private final ContractStore contractStore;
    private final StrategyParser parser;
    private final DecisionService decisionService;
    private final EvidenceService evidenceService;
    private final boolean strict;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public UsageControlApiController(StrategyStore strategyStore, ContractStore contractStore,
                                     StrategyParser parser, DecisionService decisionService,
                                     EvidenceService evidenceService, boolean strict) {
        this.strategyStore = strategyStore;
        this.contractStore = contractStore;
        this.parser = parser;
        this.decisionService = decisionService;
        this.evidenceService = evidenceService;
        this.strict = strict;
    }

    /** 接口 1：服务平台策略下发（7.2.1）。标准表 1 写 /strategyIssuance，表 2 写 /strategySend，两个都注册。 */
    @POST
    @Path("/strategySend")
    public Response strategySend(String body) {
        return doStrategyIssuance(body);
    }

    @POST
    @Path("/strategyIssuance")
    public Response strategyIssuance(String body) {
        return doStrategyIssuance(body);
    }

    private Response doStrategyIssuance(String body) {
        JsonNode req = parse(body);
        if (req == null || !req.isObject()) {
            return badRequest("1", "请求体不是合法 JSON 对象");
        }
        List<String> missing = new ArrayList<>();
        String contractId = requireText(req, "contractId", missing);
        String strategyId = requireText(req, "strategyId", missing);
        String version = requireText(req, "strategyVersion", missing);
        String issuedAt = requireText(req, "issuedAt", missing);
        String signature = requireText(req, "signature", missing);
        JsonNode txStrategy = req.get("transactionExecutionStrategy");
        if (txStrategy == null || txStrategy.isNull()) {
            missing.add("transactionExecutionStrategy");
        }
        if (!missing.isEmpty()) {
            return badRequest("1", "缺少必填字段: " + String.join(", ", missing));
        }

        UsageStrategy strategy = UsageStrategy.from(
                contractId, strategyId, version, issuedAt, signature, req);
        boolean ok = parser.parse(strategy, strict);
        strategyStore.put(strategy);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", ok ? "0" : "1");
        out.put("contractId", contractId);
        out.put("strategyId", strategyId);
        out.put("strategyVersion", version);
        out.put("parseResult", ok ? "通过" : "未通过");
        out.put("parseErrors", strategy.parseErrors());
        out.put("conflicts", strategy.conflicts());
        out.put("evidenceGap", strict && !strategy.conflicts().isEmpty()
                ? List.of("签名密码学验签待举证：需 cn-identity 平台凭证") : List.of());
        out.put("note", ok ? "策略已保存并进入可执行状态"
                : "策略已保存但不可用，行为校验将按默认拒绝处理");
        return Response.ok(out).build();
    }

    /** 接口 2：策略执行情况反馈（7.2.2）。 */
    @POST
    @Path("/executionFeedback")
    public Response executionFeedback(String body) {
        JsonNode req = parse(body);
        if (req == null || !req.isObject()) {
            return badRequest("1", "请求体不是合法 JSON 对象");
        }
        List<String> missing = new ArrayList<>();
        requireText(req, "connectorId", missing);
        requireText(req, "contractId", missing);
        requireText(req, "strategyId", missing);
        String result = requireText(req, "result", missing);
        requireText(req, "timestamp", missing);
        requireText(req, "signature", missing);
        if (!missing.isEmpty()) {
            return badRequest("1", "缺少必填字段: " + String.join(", ", missing));
        }
        // result 合法值：allowed / denied / conditional（7.2.2 表 3）
        if (!List.of("allowed", "denied", "conditional").contains(result)) {
            return badRequest("1", "result 非法（应为 allowed/denied/conditional）: " + result);
        }
        if (!validSignature(req.get("signature").asText())) {
            return badRequest("1", "signature 不是合法 Base64");
        }

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "0");
        out.put("received", true);
        out.put("result", result);
        out.put("note", "反馈已接收；" + (evidenceService != null
                ? "可调用 /fulfillmentProof 生成履约证明" : "链存证未启用，履约证明须待举证"));
        return Response.ok(out).build();
    }

    /** 接口 3：异常中止控制（7.2.3）——停用策略并联动合约状态。 */
    @POST
    @Path("/abnormalTermination")
    public Response abnormalTermination(String body) {
        JsonNode req = parse(body);
        if (req == null || !req.isObject()) {
            return badRequest("1", "请求体不是合法 JSON 对象");
        }
        List<String> missing = new ArrayList<>();
        requireText(req, "terminationId", missing);
        String contractId = requireText(req, "contractId", missing);
        String strategyId = requireText(req, "strategyId", missing);
        requireText(req, "reason", missing);
        String triggeredBy = requireText(req, "triggeredBy", missing);
        requireText(req, "timestamp", missing);
        if (!missing.isEmpty()) {
            return badRequest("1", "缺少必填字段: " + String.join(", ", missing));
        }
        if (!List.of("provider", "system").contains(triggeredBy)) {
            return badRequest("1", "triggeredBy 非法（应为 provider/system）: " + triggeredBy);
        }

        int stopped = strategyStore.terminate(contractId, strategyId);
        var contract = contractStore.get(contractId);
        if (contract != null) {
            contract.setStatus(com.enotrust.contract.model.ContractStatus.TERMINATED);
        }

        EvidenceRecord record = new EvidenceRecord(
                "USAGE_ABNORMAL_TERMINATION", contractId, triggeredBy,
                System.currentTimeMillis(), toJson(Map.of(
                "terminationId", req.get("terminationId").asText(),
                "strategyId", strategyId,
                "reason", req.get("reason").asText(),
                "stoppedStrategies", stopped)));
        String hash = evidenceService != null ? evidenceService.store(record).hash() : Sm3.hash(record.metaJson());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "0");
        out.put("terminated", true);
        out.put("stoppedStrategies", stopped);
        out.put("contractStatus", contract == null ? "合约不存在" : "TERMINATED");
        out.put("logHash", hash);
        out.put("evidence", evidenceService != null ? "已上链" : "待举证（链存证未启用）");
        return Response.ok(out).build();
    }

    /** 接口 4：履约证明发送（7.2.4）。 */
    @POST
    @Path("/fulfillmentProof")
    public Response fulfillmentProof(String body) {
        JsonNode req = parse(body);
        if (req == null || !req.isObject()) {
            return badRequest("1", "请求体不是合法 JSON 对象");
        }
        List<String> missing = new ArrayList<>();
        requireText(req, "proofId", missing);
        String contractId = requireText(req, "contractId", missing);
        requireText(req, "strategyId", missing);
        String logHash = requireText(req, "logHash", missing);
        requireText(req, "timestamp", missing);
        requireText(req, "signature", missing);
        if (!missing.isEmpty()) {
            return badRequest("1", "缺少必填字段: " + String.join(", ", missing));
        }
        if (!validSignature(req.get("signature").asText())) {
            return badRequest("1", "signature 不是合法 Base64");
        }

        EvidenceRecord record = new EvidenceRecord(
                "FULFILLMENT_PROOF", contractId, "consumer",
                System.currentTimeMillis(), toJson(Map.of(
                "proofId", req.get("proofId").asText(),
                "strategyId", req.get("strategyId").asText(),
                "logHash", logHash,
                "blockchainTx", req.has("blockchainTx") ? req.get("blockchainTx").asText() : "")));
        String hash = evidenceService != null ? evidenceService.store(record).hash() : Sm3.hash(record.metaJson());

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", "0");
        out.put("proofId", req.get("proofId").asText());
        out.put("logHash", logHash);
        out.put("evidenceHash", hash);
        out.put("evidence", evidenceService != null ? "已上链" : "待举证（链存证未启用）");
        return Response.ok(out).build();
    }

    /** 辅助接口（非国标）：行为校验四态决策，便于本地验收。 */
    @POST
    @Path("/usageDecision")
    public Response usageDecision(String body) {
        JsonNode req = parse(body);
        if (req == null || !req.isObject()) {
            return badRequest("1", "请求体不是合法 JSON 对象");
        }
        String contractId = text(req, "contractId");
        String strategyId = text(req, "strategyId");
        if (contractId == null || strategyId == null) {
            return badRequest("1", "contractId 与 strategyId 为必填");
        }
        JsonNode ctxNode = req.get("context");
        VerificationContext ctx = ctxNode != null
                ? mapper.convertValue(ctxNode, VerificationContext.class)
                : new VerificationContext();

        Decision decision = decisionService.decide(contractId, strategyId, ctx);
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contractId", contractId);
        out.put("strategyId", strategyId);
        out.put("verdict", decision.verdict().label());
        out.put("result", decision.verdict().code());
        out.put("reason", decision.reason());
        out.put("checked", decision.checked());
        out.put("obligations", decision.obligations());
        out.put("evidenceGap", decision.evidenceGap());
        out.put("note", decision.hasGap() ? "含待举证项，检查工具不得据此输出通过" : "可自动判定");
        return Response.ok(out).build();
    }

    // ── helpers ────────────────────────────────────────────────────────
    private JsonNode parse(String body) {
        try {
            return body == null || body.isBlank() ? null : mapper.readTree(body);
        } catch (Exception e) {
            return null;
        }
    }

    private String requireText(JsonNode req, String field, List<String> missing) {
        String v = text(req, field);
        if (v == null) {
            missing.add(field);
        }
        return v;
    }

    private String text(JsonNode req, String field) {
        JsonNode n = req.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    private boolean validSignature(String sig) {
        try {
            java.util.Base64.getDecoder().decode(sig);
            return true;
        } catch (Exception e) {
            return false;
        }
    }

    private String toJson(Object obj) {
        try {
            return mapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private Response badRequest(String code, String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .entity(Map.of("status", code, "message", message)).build();
    }
}
