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

    /** 控制指令编号 → {productId, authCode, expiryMs}。 */
    private final Map<String, Grant> grants = new ConcurrentHashMap<>();
    /** 数据产品 ID → 演示数据正文。 */
    private final Map<String, String> payloads = new ConcurrentHashMap<>();
    private final Map<String, TransferSession> sessions = new ConcurrentHashMap<>();

    public static TransferStore shared() {
        return INSTANCE;
    }

    public void grant(String ctrlInstructionId, String productId, String authCode, long expiryMs) {
        grants.put(ctrlInstructionId, new Grant(productId, authCode, expiryMs));
    }

    public void payload(String productId, String body) {
        payloads.put(productId, body);
    }

    public String payload(String productId) {
        return payloads.get(productId);
    }

    public void session(String sequenceNum, TransferSession s) {
        sessions.put(sequenceNum, s);
    }

    public TransferSession session(String sequenceNum) {
        return sessions.get(sequenceNum);
    }

    /** 校验控制指令与授权码：返回 null 表示通过，否则返回国标返回码。 */
    public String verifyGrant(String ctrlInstructionId, String productId, String authCode) {
        Grant g = grants.get(ctrlInstructionId);
        if (g == null) {
            return GbReturnCode.BAD_AUTH_CODE;
        }
        if (!g.productId.equals(productId)) {
            return GbReturnCode.BAD_AUTH_CODE;
        }
        if (g.authCode != null && !g.authCode.equals(authCode)) {
            return GbReturnCode.BAD_AUTH_CODE;
        }
        if (g.expiryMs > 0 && System.currentTimeMillis() > g.expiryMs) {
            return GbReturnCode.AUTH_CODE_EXPIRED;
        }
        return null;
    }

    public int size() {
        return grants.size();
    }

    private record Grant(String productId, String authCode, long expiryMs) { }
}
