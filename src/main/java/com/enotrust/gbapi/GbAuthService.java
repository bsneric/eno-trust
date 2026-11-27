package com.enotrust.gbapi;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 国标统一认证服务（连接器技术要求 6.2.1 b / 身份国标 7.2.3 / 9.2.4）。
 *
 * <p>M5 自评发现：业务接口的 connectorProof 头从未被校验——任意字符串都能取数。
 * 本服务把"凭证"从字符串变成有注册来源、有效期、认证等级的对象，所有走国标请求头的
 * 业务接口在参数校验通过后统一调用 {@link #authenticate}。</p>
 *
 * <p><b>认证等级</b>（标准 9.2.4，0/1/2 三级，与数据风险匹配）：</p>
 * <ul>
 *   <li>1 级：凭证存在且有效（注册来源 + 未过期）——合约/策略模块下发的业务授权码</li>
 *   <li>2 级：1 级 + 双向随机码挑战应答（SM3withSM2 真验签）签发的凭证</li>
 * </ul>
 * <p>全局最低等级由 {@code edc.gb.auth.level} 配置（默认 1）。
 * 接口要求等级 = 全局最低等级；凭证等级低于要求时拒绝，即"高风险访问不得用低等级替代"。</p>
 *
 * <p>凭证来源：</p>
 * <ul>
 *   <li>{@code CHALLENGE}——/identity/challenge/respond 双向验签通过签发（2 级）</li>
 *   <li>{@code CONTRACT}——/transferAuthorize 合约+策略闸门签发（1 级）</li>
 *   <li>{@code LOCAL_DEMO}——本地演示签发，明确标注，不能当真凭证</li>
 * </ul>
 *
 * <p>诚实边界：凭证是进程内注册表，跨连接器互认需真实重要功能设施 + 底座，
 * 见身份国标待举证项；本服务不冒充已接入底座。</p>
 */
public final class GbAuthService {

    private final Map<String, AuthTicket> tickets = new ConcurrentHashMap<>();
    private volatile int minLevel = 1;

    private GbAuthService() {
    }

    public static GbAuthService shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final GbAuthService INSTANCE = new GbAuthService();
    }

    /** 全局最低认证等级：0 关闭，1 凭证有效，2 挑战应答强认证。 */
    public void setMinLevel(int level) {
        this.minLevel = Math.max(0, Math.min(2, level));
    }

    public int minLevel() {
        return minLevel;
    }

    /** 注册凭证。重复注册以新值覆盖（如授权码换发）。 */
    public void register(String code, String identityId, int level, String source, long ttlMs) {
        if (code == null || code.isBlank()) {
            return;
        }
        long expiry = ttlMs > 0 ? System.currentTimeMillis() + ttlMs : 0;
        tickets.put(code, new AuthTicket(code, identityId, Math.max(1, Math.min(2, level)),
                source == null ? "UNKNOWN" : source, System.currentTimeMillis(), expiry));
    }

    /** 注销凭证（凭证吊销/合约终止时联动）。 */
    public boolean revoke(String code) {
        return code != null && tickets.remove(code) != null;
    }

    /**
     * 按身份注销其全部授权码（连接器注销时联动，防止已签发凭证继续取数）。
     *
     * @return 被注销的凭证数量
     */
    public int revokeIdentity(String identityId) {
        if (identityId == null || identityId.isBlank()) {
            return 0;
        }
        int before = tickets.size();
        tickets.entrySet().removeIf(e -> identityId.equals(e.getValue().identityId()));
        return before - tickets.size();
    }

    public int size() {
        return tickets.size();
    }

    /**
     * 统一认证入口。参数校验通过后由各业务接口调用。
     *
     * @param connectorProof 连接器凭证（connectorProof 头）
     * @param issuerConnectorId 发起方连接器标识，用于凭证归属比对
     * @return 认证结果；ok=false 时 code 为 12*** 类返回码
     */
    public AuthResult authenticate(String connectorProof, String issuerConnectorId) {
        AuthResult r = authenticateInternal(connectorProof, issuerConnectorId);
        audit(r, issuerConnectorId);
        return r;
    }

    /**
     * 认证判定本体。
     *
     * <p>审计放在 {@link #authenticate} 外层统一记一次，而不是散在各个 return 分支——
     * 分支里漏一个就少一条"认证失败"证据，而失败记录恰恰是审计最需要的。</p>
     */
    private AuthResult authenticateInternal(String connectorProof, String issuerConnectorId) {
        if (minLevel == 0) {
            return AuthResult.ok(0, "LOCAL_DEMO", null,
                    "认证等级 0：已关闭校验（edc.gb.auth.level=0），不得据此判定合规");
        }
        if (connectorProof == null || connectorProof.isBlank()) {
            return AuthResult.fail(GbReturnCode.CERT_INVALID,
                    "未提供连接器凭证 connectorProof，未认证请求拒绝");
        }
        AuthTicket t = tickets.get(connectorProof);
        if (t == null) {
            return AuthResult.fail(GbReturnCode.BAD_AUTH_CODE,
                    "连接器凭证未注册或已注销: " + mask(connectorProof));
        }
        if (t.expiry > 0 && System.currentTimeMillis() > t.expiry) {
            tickets.remove(connectorProof);
            return AuthResult.fail(GbReturnCode.AUTH_CODE_EXPIRED, "连接器凭证已过期");
        }
        if (t.identityId != null && issuerConnectorId != null
                && !t.identityId.isBlank() && !t.identityId.equals(issuerConnectorId)) {
            return AuthResult.fail(GbReturnCode.BAD_AUTH_CODE,
                    "凭证归属与 issuerConnectorId 不一致（凭证=" + t.identityId
                            + "，请求=" + issuerConnectorId + "）");
        }
        if (t.level < minLevel) {
            return AuthResult.fail(GbReturnCode.CERT_INVALID,
                    "认证等级不足：凭证 " + t.level + " 级 < 接口要求 " + minLevel
                            + " 级（高风险访问不得用低等级替代，标准 9.2.4）");
        }
        return AuthResult.ok(t.level, t.source, t.identityId,
                "认证通过：" + t.source + " 签发，" + t.level + " 级凭证");
    }

    /** 给响应追加认证溯源字段，供符合性检查工具取证。 */
    public static Map<String, Object> trace(AuthResult r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("authLevel", r.level);
        m.put("authSource", r.source);
        m.put("authIdentity", r.identityId == null ? "" : r.identityId);
        m.put("authDetail", r.detail);
        return m;
    }

    /** 认证事件入操作日志（IAM-09 d：用户登录/访问行为）。不写凭证明文，只写掩码后的判定结果。 */
    private void audit(AuthResult r, String issuerConnectorId) {
        if (!com.enotrust.gbaudit.GbAuditLog.shared().enabled()) {
            return;
        }
        String identity = r.identityId != null && !r.identityId.isBlank()
                ? r.identityId
                : (issuerConnectorId == null ? "" : issuerConnectorId);
        Map<String, Object> d = new LinkedHashMap<>();
        d.put("code", r.code);
        d.put("authLevel", r.level);
        d.put("authSource", r.source);
        d.put("minLevel", minLevel);
        com.enotrust.gbaudit.GbAuditLog.shared().record(
                com.enotrust.gbaudit.AuditCategory.OPERATION,
                r.ok ? "AUTH_SUCCESS" : "AUTH_FAIL",
                com.enotrust.gbaudit.AuditContext.of(identity),
                r.ok ? "SUCCESS" : "FAILED", d);
    }

    private static String mask(String s) {
        if (s == null || s.length() <= 8) return "***";
        return s.substring(0, 4) + "***" + s.substring(s.length() - 4);
    }

    private record AuthTicket(String code, String identityId, int level, String source,
                              long issuedAt, long expiry) {
    }

    /** 认证结果。 */
    public static final class AuthResult {
        public final boolean ok;
        public final String code;
        public final String detail;
        public final int level;
        public final String source;
        public final String identityId;

        private AuthResult(boolean ok, String code, String detail,
                           int level, String source, String identityId) {
            this.ok = ok;
            this.code = code;
            this.detail = detail;
            this.level = level;
            this.source = source;
            this.identityId = identityId;
        }

        static AuthResult ok(int level, String source, String identityId, String detail) {
            return new AuthResult(true, GbReturnCode.SUCCESS, detail, level, source, identityId);
        }

        static AuthResult fail(String code, String detail) {
            return new AuthResult(false, code, detail, 0, "NONE", null);
        }

        public Map<String, Object> toData() {
            return trace(this);
        }
    }
}
