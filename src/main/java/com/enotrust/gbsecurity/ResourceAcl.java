package com.enotrust.gbsecurity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 数据资源 ACL（连接器国标 8.2 b：ACL 策略）。
 *
 * <p>粒度是「数据产品 → 允许的调用方身份」。{@code *} 表示该产品对任意已认证调用方开放。
 * 未在规则表里的产品按 {@code gb.acl.default} 处理——默认 <b>deny</b>：
 * 白名单的含义就是"没写进去的不许"，写反了就成了黑名单。</p>
 *
 * <p>规则可在运行期由 ADMIN 通过 {@code POST /api/gb/security/acl} 增改，
 * 便于验收"改一条规则访问就通过"——否则 ACL 只是一张静态清单，没法证明它真的参与判定。</p>
 */
public final class ResourceAcl {

    private final Map<String, Set<String>> rules = new ConcurrentHashMap<>();
    private final AtomicLong updates = new AtomicLong();
    private volatile boolean defaultDeny = true;
    private final List<String> invalid = new ArrayList<>();

    /** 解析 {@code productId=a|b;c=d} 形式；空身份列表视为非法。 */
    public static ResourceAcl parse(String spec, boolean defaultDeny) {
        ResourceAcl acl = new ResourceAcl();
        acl.defaultDeny = defaultDeny;
        if (spec == null || spec.isBlank()) {
            return acl;
        }
        for (String block : spec.split(";")) {
            String s = block.trim();
            if (s.isEmpty()) {
                continue;
            }
            int eq = s.indexOf('=');
            if (eq <= 0) {
                acl.invalid.add("规则应为 productId=id1|id2，实际=" + s);
                continue;
            }
            String product = s.substring(0, eq).trim();
            Set<String> ids = new LinkedHashSet<>();
            for (String id : s.substring(eq + 1).split("\\|")) {
                String v = id.trim();
                if (!v.isEmpty()) {
                    ids.add(v);
                }
            }
            if (ids.isEmpty()) {
                acl.invalid.add("产品 " + product + " 的允许身份列表为空");
                continue;
            }
            acl.rules.put(product, ids);
        }
        return acl;
    }

    public boolean defaultDeny() {
        return defaultDeny;
    }

    public int size() {
        return rules.size();
    }

    public long updates() {
        return updates.get();
    }

    public List<String> invalid() {
        return new ArrayList<>(invalid);
    }

    /** 运行期增改一条规则（ADMIN 动作，调用方须先过角色闸门）。 */
    public void put(String productId, Set<String> identities) {
        if (productId == null || productId.isBlank() || identities == null || identities.isEmpty()) {
            return;
        }
        rules.put(productId.trim(), new LinkedHashSet<>(identities));
        updates.incrementAndGet();
    }

    public void setDefaultDeny(boolean v) {
        this.defaultDeny = v;
        updates.incrementAndGet();
    }

    public Set<String> identitiesOf(String productId) {
        Set<String> s = productId == null ? null : rules.get(productId);
        return s == null ? Set.of() : new LinkedHashSet<>(s);
    }

    /** 判定结果。 */
    public record Verdict(boolean allowed, String reason) {
    }

    public Verdict check(String productId, String consumerIdentity) {
        if (productId == null || productId.isBlank()) {
            return new Verdict(false, "缺少 productId，无法定位资源");
        }
        Set<String> ids = rules.get(productId);
        if (ids == null) {
            return new Verdict(!defaultDeny,
                    defaultDeny ? "产品 " + productId + " 未在 ACL 规则表内（默认拒绝）"
                            : "产品 " + productId + " 未在规则表内，按默认放行策略处理");
        }
        if (ids.contains("*")) {
            return new Verdict(true, "产品 " + productId + " 对任意已认证调用方开放（*）");
        }
        String who = consumerIdentity == null ? "" : consumerIdentity.trim();
        if (who.isEmpty()) {
            return new Verdict(false, "调用方身份为空，无法与 ACL 比对");
        }
        if (ids.contains(who)) {
            return new Verdict(true, "调用方 " + who + " 在产品 " + productId + " 的允许清单内");
        }
        return new Verdict(false, "调用方 " + who + " 不在产品 " + productId
                + " 的允许清单 [" + String.join("|", ids) + "] 内");
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("defaultPolicy", defaultDeny ? "deny" : "allow");
        m.put("ruleCount", rules.size());
        Map<String, Object> table = new LinkedHashMap<>();
        rules.entrySet().stream().sorted(Map.Entry.comparingByKey())
                .forEach(e -> table.put(e.getKey(), new ArrayList<>(e.getValue())));
        m.put("rules", table);
        m.put("runtimeUpdates", updates.get());
        if (!invalid.isEmpty()) {
            m.put("invalid", new ArrayList<>(invalid));
        }
        return m;
    }
}
