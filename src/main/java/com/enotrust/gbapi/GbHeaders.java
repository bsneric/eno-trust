package com.enotrust.gbapi;

import com.enotrust.blockchain.evidence.Sm3;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 国标请求头解析与校验（NDI—TR—2025—05 附录 B.1 表 B.1）。
 *
 * <p>五必填：sequenceNum(32)、productId(65)、ctrlInstructiontId(32)、
 * targetConnectorId(32)、issuerConnectorId(32)。三可选：connectorProof(128)、
 * bodyHash(64)、X-Forwarded-For。</p>
 *
 * <p>字段名陷阱：标准附录 B.1 把控制指令编号写成 ctrlInstructiontId（多一个 t），
 * 附录 B.3/B.5/B.7 又写 ctrlInstructiontId 的断行形式。本项目以 ctrlInstructiontId 为准，
 * 同时接受修正拼写 ctrlInstructionId。大小写不敏感（HTTP 头语义）。</p>
 *
 * <p>bodyHash 若提供，用 SM3 对请求体计算摘要并比对；不一致按 11003 处理。
 * 标准只说"哈希加密算法"，未指定具体算法——本项目选国密 SM3，与 eno-trust 全链一致，
 * 并在报告中记为实现选择。</p>
 */
public final class GbHeaders {

    private final String sequenceNum;
    private final String productId;
    private final String ctrlInstructionId;
    private final String targetConnectorId;
    private final String issuerConnectorId;
    private final String connectorProof;
    private final String bodyHash;
    private final String xForwardedFor;

    private GbHeaders(Map<String, String> h) {
        this.sequenceNum = h.get("sequencenum");
        this.productId = h.get("productid");
        String ctrl = h.get("ctrlinstructiontid");
        this.ctrlInstructionId = ctrl != null ? ctrl : h.get("ctrlinstructionid");
        this.targetConnectorId = h.get("targetconnectorid");
        this.issuerConnectorId = h.get("issuerconnectorid");
        this.connectorProof = h.get("connectorproof");
        this.bodyHash = h.get("bodyhash");
        this.xForwardedFor = h.get("x-forwarded-for");
    }

    /** 把 JAX-RS 传入的 HttpHeaders 转成小写键名 Map。 */
    public static GbHeaders from(Map<String, String> raw) {
        Map<String, String> lower = new LinkedHashMap<>();
        if (raw != null) {
            raw.forEach((k, v) -> {
                if (k != null) {
                    lower.put(k.toLowerCase(java.util.Locale.ROOT), v);
                }
            });
        }
        return new GbHeaders(lower);
    }

    /**
     * 校验五必填与字段长度；bodyHash 可选，提供则做 SM3 比对。
     *
     * @param body 原始请求体，用于 bodyHash 校验；可为 null
     * @return 校验结果，code=10000 表示通过
     */
    public ValidationResult validate(String body) {
        return validate(body == null ? null : body.getBytes(java.nio.charset.StandardCharsets.UTF_8));
    }

    /**
     * 按原始字节校验。批量流接口（B.3/B.5）报文是二进制，必须用这个入口，
     * 否则 bodyHash 会因为字符集转换对不上。
     *
     * @param body 原始请求体字节；可为 null
     */
    public ValidationResult validate(byte[] body) {
        List<String> missing = new ArrayList<>();
        if (isBlank(sequenceNum)) missing.add("sequenceNum");
        if (isBlank(productId)) missing.add("productId");
        if (isBlank(ctrlInstructionId)) missing.add("ctrlInstructiontId");
        if (isBlank(targetConnectorId)) missing.add("targetConnectorId");
        if (isBlank(issuerConnectorId)) missing.add("issuerConnectorId");
        if (!missing.isEmpty()) {
            return ValidationResult.fail(GbReturnCode.REQUIRED_EMPTY,
                    "必填参数为空: " + String.join(", ", missing));
        }

        List<String> overlong = new ArrayList<>();
        checkLength(overlong, "sequenceNum", sequenceNum, 32);
        checkLength(overlong, "productId", productId, 65);
        checkLength(overlong, "ctrlInstructiontId", ctrlInstructionId, 32);
        checkLength(overlong, "targetConnectorId", targetConnectorId, 32);
        checkLength(overlong, "issuerConnectorId", issuerConnectorId, 32);
        if (connectorProof != null) checkLength(overlong, "connectorProof", connectorProof, 128);
        if (bodyHash != null) checkLength(overlong, "bodyHash", bodyHash, 64);
        if (!overlong.isEmpty()) {
            return ValidationResult.fail(GbReturnCode.LENGTH_EXCEEDED,
                    "参数长度超限: " + String.join(", ", overlong));
        }

        if (bodyHash != null && !bodyHash.isBlank()) {
            String actual = Sm3.hash(body);
            if (!actual.equalsIgnoreCase(bodyHash)) {
                return ValidationResult.fail(GbReturnCode.FORMAT_ERROR,
                        "bodyHash 与请求体 SM3 摘要不一致");
            }
        }

        return new ValidationResult(true, GbReturnCode.SUCCESS, "请求头校验通过", this);
    }

    private static void checkLength(List<String> overlong, String name, String v, int max) {
        if (v != null && v.length() > max) {
            overlong.add(name + "(实际" + v.length() + ">" + max + ")");
        }
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }

    public String sequenceNum() { return sequenceNum; }
    public String productId() { return productId; }
    public String ctrlInstructionId() { return ctrlInstructionId; }
    public String targetConnectorId() { return targetConnectorId; }
    public String issuerConnectorId() { return issuerConnectorId; }
    public String connectorProof() { return connectorProof; }
    public String bodyHash() { return bodyHash; }
    public String xForwardedFor() { return xForwardedFor; }

    /** 校验结果。失败时 header 为 null。 */
    public static final class ValidationResult {
        public final boolean ok;
        public final String code;
        public final String message;
        public final GbHeaders header;

        private ValidationResult(boolean ok, String code, String message, GbHeaders header) {
            this.ok = ok;
            this.code = code;
            this.message = message;
            this.header = header;
        }

        static ValidationResult fail(String code, String message) {
            return new ValidationResult(false, code, message, null);
        }
    }
}
