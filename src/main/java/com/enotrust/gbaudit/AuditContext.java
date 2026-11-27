package com.enotrust.gbaudit;

import java.util.function.Function;

/**
 * 审计责任链上下文（身份国标 9.1 d / 检查项 IAM-10）。
 *
 * <p>标准要求：受托执行者、程序或智能体发起的操作，日志须记录
 * <b>责任主体、实际执行者、执行通道、调用用途、处理结果</b>。前四项由本类承载，
 * 处理结果由调用方作为 {@code result} 传入。</p>
 *
 * <p><b>关键诚实点</b>：真实系统中"责任主体"与"实际执行者"通常不是同一个——
 * 人授权、程序执行、智能体代跑。若请求没带责任链头，我们只能从
 * {@code issuerConnectorId} 推断，此时 {@code executorSource=INFERRED}，
 * 记录里明确标注"推断"，绝不假装是对方声明的。审计日志最怕的就是
 * 把推断值写成观测值。</p>
 */
public record AuditContext(
        String identityId,
        String principalId,
        String executorId,
        String executorType,
        String channel,
        String purpose,
        String executorSource) {

    public static final String HEADER_PRINCIPAL = "X-GB-Principal-Id";
    public static final String HEADER_EXECUTOR = "X-GB-Executor-Id";
    public static final String HEADER_EXECUTOR_TYPE = "X-GB-Executor-Type";
    public static final String HEADER_CHANNEL = "X-GB-Channel";
    public static final String HEADER_PURPOSE = "X-GB-Purpose";

    /** 最小上下文（无请求头可用时）。 */
    public static AuditContext of(String identityId) {
        return new AuditContext(nn(identityId), nn(identityId), nn(identityId),
                "CONNECTOR", "HTTP", "", "INFERRED");
    }

    /**
     * 从请求头构建。头缺失时退回推断值并标 INFERRED。
     *
     * @param headerGetter 取请求头（可为 null，表示无 HTTP 上下文）
     * @param fallback     推断用的身份（通常是 issuerConnectorId）
     */
    public static AuditContext from(Function<String, String> headerGetter, String fallback) {
        if (headerGetter == null) {
            return of(fallback);
        }
        String principal = trim(headerGetter.apply(HEADER_PRINCIPAL));
        String executor = trim(headerGetter.apply(HEADER_EXECUTOR));
        String type = trim(headerGetter.apply(HEADER_EXECUTOR_TYPE));
        String channel = trim(headerGetter.apply(HEADER_CHANNEL));
        String purpose = trim(headerGetter.apply(HEADER_PURPOSE));

        boolean declared = !executor.isBlank();
        return new AuditContext(
                nn(fallback),
                principal.isBlank() ? nn(fallback) : principal,
                declared ? executor : nn(fallback),
                type.isBlank() ? "CONNECTOR" : type,
                channel.isBlank() ? "HTTP" : channel,
                purpose,
                declared ? "HEADER" : "INFERRED");
    }

    /** 供日志详情输出。 */
    public java.util.Map<String, Object> toMap() {
        java.util.Map<String, Object> m = new java.util.LinkedHashMap<>();
        m.put("identityId", identityId);
        m.put("principalId", principalId);
        m.put("executorId", executorId);
        m.put("executorType", executorType);
        m.put("channel", channel);
        m.put("purpose", purpose);
        m.put("executorSource", executorSource);
        return m;
    }

    public boolean declaredByCaller() {
        return "HEADER".equals(executorSource);
    }

    private static String trim(String s) {
        return s == null ? "" : s.trim();
    }

    private static String nn(String s) {
        return s == null ? "" : s;
    }
}
