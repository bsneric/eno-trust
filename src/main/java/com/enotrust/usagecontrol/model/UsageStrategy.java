package com.enotrust.usagecontrol.model;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * 服务平台下发的使用控制策略（使用控制技术要求 7.2.1 / 附录 B）。
 *
 * <p>策略载荷直接保留原始 JSON 树，不做强类型映射——附录 B 的
 * usageControlStrategy 有 8 个维度、几十个字段，强类型会在标准调整时立刻返工。
 * 这里按 JSON 路径读取需要的字段，未识别字段原样保存，便于后续扩展。</p>
 */
public class UsageStrategy {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final String strategyId;
    private final String contractId;
    private final String version;
    private final String issuedAt;
    private final String signature;
    private final JsonNode payload;

    /** 解析阶段产出的诊断信息。 */
    private final List<String> parseErrors = new ArrayList<>();
    private final List<String> conflicts = new ArrayList<>();
    private boolean parsed = false;
    private boolean terminated = false;

    public UsageStrategy(String contractId, String strategyId, String version,
                         String issuedAt, String signature, JsonNode payload) {
        this.contractId = contractId;
        this.strategyId = strategyId;
        this.version = version;
        this.issuedAt = issuedAt;
        this.signature = signature;
        this.payload = payload;
    }

    /** 从下发请求构造，兼容附录 B 的 transactionExecutionStrategy 包裹层。 */
    public static UsageStrategy from(String contractId, String strategyId, String version,
                                     String issuedAt, String signature, JsonNode request) {
        JsonNode strategyNode = request;
        // 7.2.1 表 2 第 4 项：transactionExecutionStrategy（json，必选，示例见附录 B）
        JsonNode wrapper = request.get("transactionExecutionStrategy");
        if (wrapper != null && wrapper.isObject()) {
            // 附录 B 的结构是 { deliveryInfo, usageControlStrategy }
            strategyNode = wrapper.has("usageControlStrategy")
                    ? wrapper.get("usageControlStrategy") : wrapper;
        }
        ObjectNode copy = MAPPER.createObjectNode();
        if (strategyNode != null && strategyNode.isObject()) {
            copy.setAll((ObjectNode) strategyNode);
        }
        return new UsageStrategy(contractId, strategyId, version, issuedAt, signature, copy);
    }

    /** 按点分路径读取字段，如 "time.validTimeRange.start"。 */
    public JsonNode at(String path) {
        JsonNode cur = payload;
        if (cur == null) {
            return null;
        }
        for (String part : path.split("\\.")) {
            if (cur == null || !cur.isObject()) {
                return null;
            }
            cur = cur.get(part);
        }
        return cur == null || cur.isNull() ? null : cur;
    }

    public String text(String path) {
        JsonNode n = at(path);
        return n == null ? null : n.asText();
    }

    public List<String> stringList(String path) {
        JsonNode n = at(path);
        if (n == null) {
            return Collections.emptyList();
        }
        List<String> out = new ArrayList<>();
        if (n.isArray()) {
            n.forEach(x -> out.add(x.asText()));
        } else if (!n.isNull()) {
            out.add(n.asText());
        }
        return out;
    }

    public boolean bool(String path, boolean defaultValue) {
        JsonNode n = at(path);
        return n == null ? defaultValue : n.asBoolean(defaultValue);
    }

    public int intValue(String path, int defaultValue) {
        JsonNode n = at(path);
        return n == null ? defaultValue : n.asInt(defaultValue);
    }

    public boolean hasDimension(String name) {
        JsonNode n = at(name);
        return n != null && n.isObject() && n.size() > 0;
    }

    public JsonNode payload() {
        return payload;
    }

    public String strategyId() {
        return strategyId;
    }

    public String contractId() {
        return contractId;
    }

    public String version() {
        return version;
    }

    public String issuedAt() {
        return issuedAt;
    }

    public String signature() {
        return signature;
    }

    public List<String> parseErrors() {
        return parseErrors;
    }

    public List<String> conflicts() {
        return conflicts;
    }

    public boolean isParsed() {
        return parsed;
    }

    public void markParsed() {
        this.parsed = true;
    }

    public boolean isTerminated() {
        return terminated;
    }

    public void setTerminated(boolean terminated) {
        this.terminated = terminated;
    }

    /** 策略规范化 JSON：用于签名/存证比对。 */
    public String canonicalJson() {
        ObjectNode node = MAPPER.createObjectNode();
        node.put("contractId", nullToEmpty(contractId));
        node.put("strategyId", nullToEmpty(strategyId));
        node.put("strategyVersion", nullToEmpty(version));
        node.put("issuedAt", nullToEmpty(issuedAt));
        node.set("transactionExecutionStrategy", payload);
        try {
            return MAPPER.writeValueAsString(node);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }

    /** 兼容字段：某些下发方用 strategyVer sion / strategyVersion 之外的写法。 */
    public static String readVersion(JsonNode req) {
        JsonNode n = req.get("strategyVersion");
        if (n == null) {
            n = req.get("strategyVer sion");
        }
        if (n == null) {
            n = req.get("strategyVer");
        }
        return n == null ? null : n.asText();
    }

    public static String readProofId(JsonNode req) {
        return readAlias(req, "proofId");
    }

    private static String readAlias(JsonNode req, String name) {
        JsonNode n = req.get(name);
        return n == null ? null : n.asText();
    }

    public static String newId() {
        return UUID.randomUUID().toString();
    }
}
