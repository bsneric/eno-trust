package com.enotrust.transfercn;

import com.enotrust.gbapi.GbReturnCode;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内传输会话与 API 数据源（演示用；生产应接 EDC TransferProcess + DataPlane）。
 *
 * <p>授权码/控制指令→数据产品的映射来自"控制指令信息"。本演示通过
 * /api/transferGrant 本地注册，真实场景应由合约/策略模块下发，不冒充真实授权。</p>
 */
public final class TransferStore {

    private static final TransferStore INSTANCE = new TransferStore();

    /** 控制指令编号 → 授权记录（含合约/策略绑定）。 */
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();
    /** 数据产品 ID → 演示数据正文。 */
    private final Map<String, String> payloads = new ConcurrentHashMap<>();
    private final Map<String, TransferSession> sessions = new ConcurrentHashMap<>();

    public static TransferStore shared() {
        return INSTANCE;
    }

    /** 遗留演示授权：不绑定合约，交付闸门会拒绝（SC-05）。保留仅为接口兼容。 */
    public void grant(String ctrlInstructionId, String productId, String authCode, long expiryMs) {
        grants.put(ctrlInstructionId, new Grant(productId, authCode, expiryMs, null, null));
    }

    /** 合规授权：由合约/策略模块经 /transferAuthorize 下发，绑定合约与策略。 */
    public void grant(String ctrlInstructionId, String productId, String authCode, long expiryMs,
                      String contractId, String strategyId) {
        grants.put(ctrlInstructionId,
                new Grant(productId, authCode, expiryMs, contractId, strategyId));
    }

    public void payload(String productId, String body) {
        payloads.put(productId, body);
    }

    public String payload(String productId) {
        return payloads.get(productId);
    }

    /** 进程内演示正文的条数，供能力接口如实反映"当前有多少条演示数据"。 */
    public int payloadCount() {
        return payloads.size();
    }

    public void session(String sequenceNum, TransferSession s) {
        sessions.put(sequenceNum, s);
    }

    public TransferSession session(String sequenceNum) {
        return sessions.get(sequenceNum);
    }

    /**
     * 校验控制指令与授权码，返回授权记录供交付闸门继续校验合约与策略。
     * 返回 null 表示授权层通过；null 之外的字符串是国标返回码，放在 result.code。
     */
    public ResolveResult resolve(String ctrlInstructionId, String productId, String authCode) {
        Grant g = grants.get(ctrlInstructionId);
        if (g == null) {
            return ResolveResult.fail(GbReturnCode.BAD_AUTH_CODE, "控制指令编号未登记授权");
        }
        if (!g.productId.equals(productId)) {
            return ResolveResult.fail(GbReturnCode.BAD_AUTH_CODE,
                    "授权绑定的数据产品不一致: " + g.productId + " != " + productId);
        }
        if (g.authCode != null && !g.authCode.equals(authCode)) {
            return ResolveResult.fail(GbReturnCode.BAD_AUTH_CODE, "授权码不匹配");
        }
        if (g.expiryMs > 0 && System.currentTimeMillis() > g.expiryMs) {
            return ResolveResult.fail(GbReturnCode.AUTH_CODE_EXPIRED, "授权码已过期");
        }
        return new ResolveResult(null, null, g);
    }

    /** 兼容旧调用方：只做授权层校验，不取绑定信息。 */
    public String verifyGrant(String ctrlInstructionId, String productId, String authCode) {
        return resolve(ctrlInstructionId, productId, authCode).code();
    }

    public int size() {
        return grants.size();
    }

    /** 授权记录。contractId/strategyId 为 null 表示遗留演示授权，闸门会拒绝。 */
    public record Grant(String productId, String authCode, long expiryMs,
                        String contractId, String strategyId) { }

    public record ResolveResult(String code, String detail, Grant grant) {
        static ResolveResult fail(String code, String detail) {
            return new ResolveResult(code, detail, null);
        }
    }
}
