package com.enotrust.gbsecurity;

import com.enotrust.gbaudit.AuditCategory;
import com.enotrust.gbaudit.AuditContext;
import com.enotrust.gbaudit.GbAuditLog;
import com.enotrust.gbapi.GbReturnCode;

import java.time.Instant;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 权限分离与访问控制闸门（连接器国标 8.2 a/b）。
 *
 * <p>两层判定，分开计数、分开取证：</p>
 * <ul>
 *   <li><b>角色层</b>：管理面动作要求令牌持有者具备 {@link SecurityAction} 允许的角色。
 *       无令牌、令牌无效、角色越权三种情况分别记不同原因，不用一句"禁止访问"糊过去。</li>
 *   <li><b>网络/资源层</b>：交付面先看来源 IP 是否在白名单（{@link NetworkAcl}），
 *       再看该数据产品是否授权给调用方身份（{@link ResourceAcl}）。</li>
 * </ul>
 *
 * <p><b>为什么状态不能只看配置</b>：{@code gb.security.roleSeparation.enabled=true}
 * 谁都会写。本类只按运行事实报告——接了线但一次判定都没跑过记 ARMED，
 * 只有同时观察到"放行"和"拒绝"才记 {@code IMPLEMENTED}。
 * 一个只会拒绝的闸门和一个只会放行的闸门，都证明不了它在做判断。</p>
 */
public final class GbSecurityGuard {

    public static final String IMPLEMENTED = "IMPLEMENTED";
    public static final String ARMED = "ARMED";
    public static final String CONFIG_ONLY = "CONFIG_ONLY";
    public static final String NOT_ENABLED = "NOT_ENABLED";

    /** 附录 D 未定义"角色越权/资源 ACL 拒绝"专用码，统一归 13*** 业务错误的 13000，HTTP 另给 403。 */
    public static final String CODE_ROLE_DENY = GbReturnCode.UNKNOWN;
    public static final String CODE_NETWORK_DENY = GbReturnCode.IP_NOT_ALLOWED;
    public static final String CODE_ACL_DENY = GbReturnCode.UNKNOWN;
    public static final String CODE_TOKEN_INVALID = GbReturnCode.BAD_AUTH_CODE;

    private static final int MAX_DECISIONS = 200;

    private volatile boolean roleSeparationEnabled;
    private volatile boolean aclEnabled;
    private volatile OperatorRegistry operators = OperatorRegistry.parse("");
    private volatile NetworkAcl networkAcl = NetworkAcl.parse("");
    private volatile ResourceAcl resourceAcl = ResourceAcl.parse("", true);

    private final Map<String, long[]> counters = new ConcurrentHashMap<>();
    private final Deque<Map<String, Object>> decisions = new ArrayDeque<>();

    private final AtomicLong roleAllowed = new AtomicLong();
    private final AtomicLong roleDenied = new AtomicLong();
    private final AtomicLong netAllowed = new AtomicLong();
    private final AtomicLong netDenied = new AtomicLong();
    private final AtomicLong resAllowed = new AtomicLong();
    private final AtomicLong resDenied = new AtomicLong();

    private GbSecurityGuard() {
    }

    public static GbSecurityGuard shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final GbSecurityGuard INSTANCE = new GbSecurityGuard();
    }

    public void configure(boolean roleSeparationEnabled, boolean aclEnabled,
                          OperatorRegistry operators, NetworkAcl networkAcl, ResourceAcl resourceAcl) {
        this.roleSeparationEnabled = roleSeparationEnabled;
        this.aclEnabled = aclEnabled;
        this.operators = operators == null ? OperatorRegistry.parse("") : operators;
        this.networkAcl = networkAcl == null ? NetworkAcl.parse("") : networkAcl;
        this.resourceAcl = resourceAcl == null ? ResourceAcl.parse("", true) : resourceAcl;
    }

    public boolean roleSeparationWired() {
        return roleSeparationEnabled && !operators.isEmpty();
    }

    public boolean aclWired() {
        return aclEnabled && (networkAcl.configured() || resourceAcl.size() > 0);
    }

    public ResourceAcl resourceAcl() {
        return resourceAcl;
    }

    public NetworkAcl networkAcl() {
        return networkAcl;
    }

    // ── 判定 ──────────────────────────────────────────────────────────

    /**
     * 管理面角色判定。
     *
     * @param action     受保护动作
     * @param operatorId 调用方自报账号（仅用于日志；真实身份取自令牌解析结果）
     * @param token      运维令牌（{@code X-GB-Operator-Token}）
     */
    public Decision checkOperator(SecurityAction action, String operatorId, String token) {
        Decision d = evaluateOperator(action, operatorId, token);
        if (!d.enforced()) {
            return d;
        }
        record(d);
        return d;
    }

    /** 只判定不计数（自检/预览用），不会污染"是否真的在拦人"的证据。 */
    public Decision evaluateOperator(SecurityAction action, String operatorId, String token) {
        if (!roleSeparationWired()) {
            return new Decision(true, GbReturnCode.SUCCESS, "角色分离未启用，不做角色校验", "ROLE",
                    action.code(), operatorId == null ? "" : operatorId, "", false);
        }
        if (token == null || token.isBlank()) {
            return new Decision(false, CODE_TOKEN_INVALID,
                    "未提供运维令牌（X-GB-Operator-Token），管理操作拒绝", "ROLE",
                    action.code(), operatorId == null ? "" : operatorId, "", true);
        }
        OperatorRegistry.Operator op = operators.resolve(token);
        if (op == null) {
            return new Decision(false, CODE_TOKEN_INVALID,
                    "运维令牌无效或已停用", "ROLE", action.code(),
                    operatorId == null ? "" : operatorId, "", true);
        }
        if (operatorId != null && !operatorId.isBlank() && !operatorId.equals(op.id())) {
            return new Decision(false, CODE_TOKEN_INVALID,
                    "自报账号 " + operatorId + " 与令牌归属 " + op.id() + " 不一致", "ROLE",
                    action.code(), op.id(), op.role().code(), true);
        }
        if (!action.permits(op.role())) {
            return new Decision(false, CODE_ROLE_DENY,
                    "角色越权：" + op.role().label() + "（" + op.role().code() + "）无权执行 "
                            + action.description() + "；允许角色=" + codes(action.allowed()), "ROLE",
                    action.code(), op.id(), op.role().code(), true);
        }
        return new Decision(true, GbReturnCode.SUCCESS,
                "角色校验通过：" + op.role().label() + " 可执行 " + action.description(), "ROLE",
                action.code(), op.id(), op.role().code(), true);
    }

    /**
     * 交付面网络 + 资源判定。
     *
     * @param productId        数据产品标识
     * @param consumerIdentity 调用方身份（issuerConnectorId）
     * @param forwardedFor     X-Forwarded-For 原值
     */
    public Decision checkDataAccess(String productId, String consumerIdentity, String forwardedFor) {
        String ip = NetworkAcl.normalize(forwardedFor);

        if (aclEnabled && networkAcl.configured()) {
            boolean ok = networkAcl.allows(forwardedFor);
            if (!ok) {
                Decision d = new Decision(false, CODE_NETWORK_DENY,
                        ip.isEmpty()
                                ? "来源 IP 不可判定（未提供 X-Forwarded-For），白名单生效期间拒绝"
                                : "来源 IP " + ip + " 不在网络白名单 [" + String.join(", ",
                                networkAcl.describe()) + "] 内", "NETWORK",
                        "DATA_ACCESS", consumerIdentity == null ? "" : consumerIdentity, "", true);
                record(d);
                return d;
            }
        }

        if (!aclEnabled || resourceAcl.size() == 0) {
            return new Decision(true, GbReturnCode.SUCCESS, "ACL 未启用，只做网络与认证校验",
                    "RESOURCE", "DATA_ACCESS", consumerIdentity == null ? "" : consumerIdentity, "", false);
        }

        ResourceAcl.Verdict v = resourceAcl.check(productId, consumerIdentity);
        Decision d = new Decision(v.allowed(),
                v.allowed() ? GbReturnCode.SUCCESS : CODE_ACL_DENY, v.reason(), "RESOURCE",
                "DATA_ACCESS", consumerIdentity == null ? "" : consumerIdentity, "", true);
        record(d);
        return d;
    }

    /** 只做网络层判定，不做资源层（自检用）。 */
    public boolean networkAllows(String forwardedFor) {
        return !aclEnabled || !networkAcl.configured() || networkAcl.allows(forwardedFor);
    }

    // ── 记录 ──────────────────────────────────────────────────────────

    private void record(Decision d) {
        String key = d.layer() + ":" + d.action();
        long[] c = counters.computeIfAbsent(key, k -> new long[3]);
        synchronized (c) {
            c[0]++;
            if (d.allowed()) {
                c[1]++;
            } else {
                c[2]++;
            }
        }
        switch (d.layer()) {
            case "ROLE" -> {
                (d.allowed() ? roleAllowed : roleDenied).incrementAndGet();
            }
            case "NETWORK" -> {
                (d.allowed() ? netAllowed : netDenied).incrementAndGet();
            }
            default -> {
                (d.allowed() ? resAllowed : resDenied).incrementAndGet();
            }
        }

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("at", Instant.now().toString());
        m.put("layer", d.layer());
        m.put("action", d.action());
        m.put("principal", d.principal());
        m.put("role", d.role());
        m.put("allowed", d.allowed());
        m.put("code", d.code());
        m.put("detail", d.detail());
        synchronized (decisions) {
            decisions.addFirst(m);
            while (decisions.size() > MAX_DECISIONS) {
                decisions.removeLast();
            }
        }

        // 拒绝必记审计；放行只记状态变更类动作，避免每个取数请求都写一条
        boolean auditAllow = d.allowed() && ("ROLE".equals(d.layer())
                ? !"USAGE_READ".equals(d.action()) && !"AUDIT_READ".equals(d.action())
                : false);
        if (!d.allowed() || auditAllow) {
            Map<String, Object> detail = new LinkedHashMap<>();
            detail.put("layer", d.layer());
            detail.put("action", d.action());
            detail.put("role", d.role());
            detail.put("code", d.code());
            detail.put("reason", d.detail());
            GbAuditLog.shared().record(AuditCategory.OPERATION,
                    d.allowed() ? "ACCESS_ALLOW" : "ACCESS_DENY",
                    AuditContext.of(d.principal().isBlank() ? "unknown" : d.principal()),
                    d.allowed() ? "SUCCESS" : "DENIED", detail);
        }
    }

    // ── 状态 ──────────────────────────────────────────────────────────

    public String status() {
        if (!roleSeparationEnabled && !aclEnabled) {
            return NOT_ENABLED;
        }
        if (!roleSeparationWired() || !aclWired()) {
            return CONFIG_ONLY;
        }
        boolean allowSeen = roleAllowed.get() + netAllowed.get() + resAllowed.get() > 0;
        boolean denySeen = roleDenied.get() + netDenied.get() + resDenied.get() > 0;
        if (!allowSeen || !denySeen) {
            return ARMED;
        }
        return IMPLEMENTED;
    }

    private String roleStatus() {
        if (!roleSeparationEnabled) {
            return NOT_ENABLED;
        }
        if (operators.isEmpty()) {
            return CONFIG_ONLY;
        }
        if (roleAllowed.get() == 0 || roleDenied.get() == 0) {
            return ARMED;
        }
        return IMPLEMENTED;
    }

    private String networkStatus() {
        if (!aclEnabled) {
            return NOT_ENABLED;
        }
        if (!networkAcl.configured()) {
            return CONFIG_ONLY;
        }
        return netDenied.get() > 0 ? IMPLEMENTED : ARMED;
    }

    private String resourceStatus() {
        if (!aclEnabled) {
            return NOT_ENABLED;
        }
        if (resourceAcl.size() == 0) {
            return CONFIG_ONLY;
        }
        return resDenied.get() > 0 ? IMPLEMENTED : ARMED;
    }

    /** 能力接口用的紧凑快照（不含明细，避免 /capabilities 变成日志接口）。 */
    public Map<String, Object> summary() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("roleSeparationEnabled", roleSeparationWired());
        s.put("aclEnabled", aclWired());
        s.put("status", status());
        s.put("roleSeparationStatus", roleStatus());
        s.put("networkAclStatus", networkStatus());
        s.put("resourceAclStatus", resourceStatus());
        s.put("operatorCount", operators.size());
        s.put("aclRuleCount", resourceAcl.size());
        s.put("networkWhitelist", networkAcl.describe());
        s.put("defaultAclPolicy", resourceAcl.defaultDeny() ? "deny" : "allow");

        Map<String, Object> c = new LinkedHashMap<>();
        c.put("roleChecks", roleAllowed.get() + roleDenied.get());
        c.put("roleDenied", roleDenied.get());
        c.put("networkChecks", netAllowed.get() + netDenied.get());
        c.put("networkDenied", netDenied.get());
        c.put("resourceChecks", resAllowed.get() + resDenied.get());
        c.put("resourceDenied", resDenied.get());
        s.put("counters", c);

        s.put("boundary", "角色矩阵与 ACL 在进程内真实参与判定，判定结果入操作日志；"
                + "运维令牌为单因子共享令牌（只存 SHA-256 摘要），不是企业 IdP，也不做有效期轮换。"
                + "来源 IP 只信 X-Forwarded-For 首段，头缺失按不可判定拒绝。");
        return s;
    }

    /** 全量快照（/api/gb/security/status）。 */
    public Map<String, Object> snapshot(int decisionLimit) {
        Map<String, Object> s = new LinkedHashMap<>(summary());

        List<Map<String, Object>> matrix = new ArrayList<>();
        for (SecurityAction a : SecurityAction.values()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("action", a.code());
            m.put("description", a.description());
            m.put("allowedRoles", codes(a.allowed()));
            matrix.add(m);
        }
        s.put("roleMatrix", matrix);
        s.put("operators", operators.describe());
        s.put("acl", resourceAcl.snapshot());

        Map<String, Object> c = new LinkedHashMap<>();
        counters.entrySet().stream().sorted(Map.Entry.comparingByKey()).forEach(e -> {
            long[] v = e.getValue();
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("checks", v[0]);
            m.put("allowed", v[1]);
            m.put("denied", v[2]);
            c.put(e.getKey(), m);
        });
        s.put("countersByAction", c);

        List<Map<String, Object>> recent = new ArrayList<>();
        synchronized (decisions) {
            int n = 0;
            for (Map<String, Object> d : decisions) {
                if (n++ >= Math.max(1, Math.min(decisionLimit, MAX_DECISIONS))) {
                    break;
                }
                recent.add(d);
            }
        }
        s.put("recentDecisions", recent);

        List<String> cfgErrors = new ArrayList<>(operators.configErrors());
        cfgErrors.addAll(networkAcl.invalid().stream().map(v -> "白名单条目非法：" + v).toList());
        cfgErrors.addAll(resourceAcl.invalid());
        if (!cfgErrors.isEmpty()) {
            s.put("configErrors", cfgErrors);
        }
        return s;
    }

    private static String codes(java.util.Set<Role> roles) {
        StringBuilder sb = new StringBuilder();
        roles.stream().sorted(java.util.Comparator.comparing(Role::code)).forEach(r -> {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(r.code());
        });
        return sb.toString();
    }

    /**
     * 判定结果。
     *
     * @param enforced false 表示该层未启用、未做真实判定（不能计入合规证据）
     */
    public record Decision(boolean allowed, String code, String detail, String layer,
                           String action, String principal, String role, boolean enforced) {
    }
}
