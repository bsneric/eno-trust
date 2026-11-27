package com.enotrust.contract;

import com.enotrust.contract.model.Constraint;
import com.enotrust.contract.model.ContractStatus;
import com.enotrust.contract.model.DataProductInfo;
import com.enotrust.contract.model.GbContract;
import com.enotrust.contract.model.Signatory;
import com.enotrust.contract.model.Strategy;
import com.enotrust.contract.service.ContractService;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 国标数字合约 6 个接口（数字合约技术要求 附录 B 表 B.1）。
 *
 * <p>挂载在 default web context（/api）下，路径与国标接口编码一致：
 * /api/contractCreate、/api/contractNegotiate 等。与 EDC 原生
 * /management/v3/contractnegotiations 并存，互不干扰。</p>
 */
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class ContractApiController {

    private final ContractService service;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public ContractApiController(ContractService service) {
        this.service = service;
    }

    /** 接口 1：/contractTemplate —— 平台为提供方，本连接器只返回内置模板（mock）。 */
    @POST
    @Path("/contractTemplate")
    public Response contractTemplate(String body) {
        JsonNode req = parse(body);
        String templateId = text(req, "templateId");
        String issuerId = text(req, "issuerId");
        String issuerEntityId = text(req, "issuerEntityId");

        if (issuerId == null || issuerEntityId == null) {
            return badRequest("1", "issuerId 与 issuerEntityId 为必填");
        }
        Map<String, Object> template = new LinkedHashMap<>();
        template.put("templateId", templateId != null ? templateId : "builtin-default");
        template.put("templateName", "国标数字合约通用模板（本地 mock）");
        template.put("issuerId", issuerId);
        template.put("issuerEntityId", issuerEntityId);
        template.put("clauses", List.of(
                "合约信息（名称/简介/有效期/签署模式）",
                "合约标的（数据产品标识/所属主体）",
                "策略执行者信息",
                "使用控制策略（操作行为 + 约束条件）",
                "签署主体与签名"));
        return Response.ok(Map.of("status", "0", "template", template,
                "note", "本地内置模板；真实平台模板需配置 edc.contract.platform.url")).build();
    }

    /** 接口 2：/contractCreate —— 连接器为提供方，完整实现。 */
    @POST
    @Path("/contractCreate")
    public Response contractCreate(String body) {
        JsonNode req = parse(body);
        GbContract contract = convert(req, GbContract.class);
        if (contract == null) {
            return badRequest("1", "请求体不是合法 JSON 对象");
        }
        List<String> missing = new ArrayList<>();
        require(text(req, "contractName"), "contractName", missing);
        require(text(req, "contractAbstract"), "contractAbstract", missing);
        require(text(req, "issueTime"), "issueTime", missing);
        require(text(req, "activationTime"), "activationTime", missing);
        require(text(req, "endTime"), "endTime", missing);
        require(text(req, "signMode"), "signMode", missing);
        require(text(req, "issuerId"), "issuerId", missing);
        require(text(req, "issuerEntityId"), "issuerEntityId", missing);
        require(text(req, "signature"), "signature", missing);
        String signMode = text(req, "signMode");
        if (signMode != null && !"01".equals(signMode) && !"02".equals(signMode)) {
            return badRequest("1", "signMode 非法（01 点对点 / 02 中介参与）: " + signMode);
        }
        if (!missing.isEmpty()) {
            return badRequest("1", "缺少必填字段: " + String.join(", ", missing));
        }
        ContractService.CreateResult r = service.create(contract);
        return Response.ok(Map.of(
                "contractId", r.contractId() == null ? "" : r.contractId(),
                "creationFlag", r.code(),
                "message", r.message())).build();
    }

    /** 接口 3：/contractNegotiate —— 平台、连接器均可为提供方，完整实现。 */
    @POST
    @Path("/contractNegotiate")
    public Response contractNegotiate(String body) {
        JsonNode req = parse(body);
        String contractId = text(req, "contractId");
        if (contractId == null) {
            return badRequest("1", "contractId 为必填");
        }
        DataProductInfo product = convert(req.get("dataProductInfo"), DataProductInfo.class);
        Strategy strategy = convert(req.get("strategy"), Strategy.class);
        List<Signatory> signatures = list(req.get("signatureList"), Signatory.class);

        ContractService.NegotiateResult r = service.negotiate(
                contractId, text(req, "contractName"), product, strategy, signatures);
        return Response.ok(Map.of(
                "negotiationStatus", r.code(),
                "contractStatus", r.status() == null ? "" : r.status(),
                "message", r.message())).build();
    }

    /** 接口 4：/contractRegistrate —— 平台为提供方；连接器算 SM3 摘要并入本地存证。 */
    @POST
    @Path("/contractRegistrate")
    public Response contractRegistrate(String body) {
        JsonNode req = parse(body);
        String contractId = text(req, "contractId");
        if (contractId == null) {
            return badRequest("1", "contractId 为必填");
        }
        List<Constraint> constraints = list(req.get("constraints"), Constraint.class);
        List<Signatory> signatories = list(req.get("signatoryEntities"), Signatory.class);

        ContractService.RegistrateResult r = service.registrate(
                contractId, constraints, signatories, text(req, "signatoryTime"));
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("status", r.status());
        out.put("contractHash", r.contractHash() == null ? "" : r.contractHash());
        out.put("message", r.message());
        return Response.ok(out).build();
    }

    /** 接口 5：/contractExecution —— 连接器、平台均可为提供方，完整实现。 */
    @POST
    @Path("/contractExecution")
    public Response contractExecution(String body) {
        JsonNode req = parse(body);
        String contractId = text(req, "contractId");
        if (contractId == null) {
            return badRequest("1", "contractId 为必填");
        }
        Strategy executed = convert(req.get("executedStrategy"), Strategy.class);
        ContractService.ExecutionResult r = service.execute(contractId, executed, text(req, "reportTime"));
        return Response.ok(Map.of("status", r.status(), "message", r.message())).build();
    }

    /** 接口 6：/contractTerminate —— 平台、连接器均可为提供方，完整实现。 */
    @POST
    @Path("/contractTerminate")
    public Response contractTerminate(String body) {
        JsonNode req = parse(body);
        String contractId = text(req, "contractId");
        if (contractId == null) {
            return badRequest("1", "contractId 为必填");
        }
        // 标准原文字段拼写错误 erminateType（缺 t），两种都接受
        String type = firstText(req, "terminateType", "erminateType");
        ContractService.TerminateResult r = service.terminate(contractId, type, text(req, "issueTime"));
        return Response.ok(Map.of("status", r.status(), "message", r.message())).build();
    }

    /** 辅助查询：按 contractId 查看合约当前状态（不属于国标 6 接口，便于本地验收）。 */
    @GET
    @Path("/contract/{contractId}")
    public Response getContract(@PathParam("contractId") String contractId) {
        GbContract contract = service.get(contractId);
        if (contract == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("error", "合约不存在: " + contractId)).build();
        }
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("contractId", contract.getContractId());
        out.put("contractName", contract.getContractName());
        out.put("status", contract.getStatus().name());
        out.put("statusLabel", contract.getStatus().label());
        out.put("strategy", contract.getStrategy());
        out.put("signatureCount", contract.getSignatureList() == null ? 0 : contract.getSignatureList().size());
        out.put("contractHash", contract.getContractHash());
        return Response.ok(out).build();
    }

    // ── helpers ───────────────────────────────────────────────────────
    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return mapper.createObjectNode();
        }
        try {
            JsonNode node = mapper.readTree(body);
            return node != null && node.isObject() ? node : mapper.createObjectNode();
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }

    private <T> T convert(JsonNode node, Class<T> type) {
        if (node == null || node.isNull()) {
            return null;
        }
        try {
            return mapper.treeToValue(node, type);
        } catch (Exception e) {
            return null;
        }
    }

    private <T> List<T> list(JsonNode node, Class<T> type) {
        List<T> result = new ArrayList<>();
        if (node == null || !node.isArray()) {
            return result;
        }
        for (JsonNode item : node) {
            T v = convert(item, type);
            if (v != null) {
                result.add(v);
            }
        }
        return result;
    }

    private static String text(JsonNode node, String field) {
        JsonNode v = node == null ? null : node.get(field);
        return v == null || v.isNull() ? null : v.asText();
    }

    private static String firstText(JsonNode node, String... fields) {
        for (String f : fields) {
            String v = text(node, f);
            if (v != null) {
                return v;
            }
        }
        return null;
    }

    private static void require(String value, String field, List<String> missing) {
        if (value == null || value.isBlank()) {
            missing.add(field);
        }
    }

    private static Response badRequest(String code, String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .entity(Map.of("code", code, "message", message)).build();
    }
}
