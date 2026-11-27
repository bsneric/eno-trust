package com.enotrust.gbsecurity;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 运维人员账号表：账号 → 角色 + 令牌摘要（8.2 a）。
 *
 * <p>工程只存令牌的 <b>SHA-256 摘要</b>，不存明文——配置泄露不等于凭据泄露。
 * 比对用 {@link MessageDigest#isEqual} 做定长比较，避免逐字节短路带来的时序泄漏。</p>
 *
 * <p><b>诚实边界</b>：这是"单因子共享令牌 + 角色矩阵"，能证明权限分离真的在拦人，
 * 但不是生产级身份体系（无有效期、无轮换、无审计追溯的人员目录）。
 * 演示令牌强度不足，生产须换高熵随机串并接企业 IdP。</p>
 */
public final class OperatorRegistry {

    /** 一个运维账号。令牌摘要不对外输出。 */
    public record Operator(String id, Role role) {
    }

    private record Entry(Role role, byte[] tokenHash) {
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();
    private final List<String> configErrors = new ArrayList<>();

    /**
     * 解析配置：{@code id:role:sha256hex} 逗号分隔。格式不对的条目记入 configErrors，
     * 不静默丢弃——否则"配错了"和"没配"看起来一样。
     */
    public static OperatorRegistry parse(String spec) {
        OperatorRegistry reg = new OperatorRegistry();
        if (spec == null || spec.isBlank()) {
            return reg;
        }
        for (String part : spec.split(",")) {
            String s = part.trim();
            if (s.isEmpty()) {
                continue;
            }
            String[] seg = s.split(":");
            if (seg.length != 3 || seg[0].isBlank() || seg[2].isBlank()) {
                reg.configErrors.add("条目格式应为 id:role:tokenHash，实际=" + maskEntry(s));
                continue;
            }
            Role role = Role.of(seg[1]);
            if (role == null) {
                reg.configErrors.add("未知角色 " + seg[1] + "（账号 " + seg[0] + "）");
                continue;
            }
            String hash = seg[2].trim().toLowerCase(java.util.Locale.ROOT);
            if (!hash.matches("[0-9a-f]{64}")) {
                reg.configErrors.add("账号 " + seg[0] + " 的令牌摘要不是 64 位十六进制");
                continue;
            }
            reg.entries.put(seg[0], new Entry(role, hexToBytes(hash)));
        }
        return reg;
    }

    /** 按令牌解析账号；令牌为空/不匹配返回 null。 */
    public Operator resolve(String token) {
        if (token == null || token.isBlank()) {
            return null;
        }
        byte[] digest = sha256(token);
        Operator found = null;
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            if (MessageDigest.isEqual(e.getValue().tokenHash(), digest)) {
                found = new Operator(e.getKey(), e.getValue().role());
            }
        }
        return found;
    }

    /** 按账号 ID 解析（只用于日志展示角色，不用于鉴权）。 */
    public Operator byId(String id) {
        Entry e = id == null ? null : entries.get(id);
        return e == null ? null : new Operator(id, e.role());
    }

    public int size() {
        return entries.size();
    }

    public boolean isEmpty() {
        return entries.isEmpty();
    }

    public List<String> configErrors() {
        return new ArrayList<>(configErrors);
    }

    /** 对外展示用：只有账号与角色，没有摘要。 */
    public List<Map<String, Object>> describe() {
        List<Map<String, Object>> out = new ArrayList<>();
        entries.entrySet().stream()
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("operatorId", e.getKey());
                    m.put("role", e.getValue().role().code());
                    m.put("roleLabel", e.getValue().role().label());
                    out.add(m);
                });
        return out;
    }

    static byte[] sha256(String text) {
        try {
            return MessageDigest.getInstance("SHA-256")
                    .digest(text.getBytes(StandardCharsets.UTF_8));
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    static String sha256Hex(String text) {
        byte[] d = sha256(text);
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }

    private static byte[] hexToBytes(String hex) {
        byte[] out = new byte[hex.length() / 2];
        for (int i = 0; i < out.length; i++) {
            out[i] = (byte) Integer.parseInt(hex.substring(i * 2, i * 2 + 2), 16);
        }
        return out;
    }

    private static String maskEntry(String s) {
        int i = s.lastIndexOf(':');
        return i > 0 ? s.substring(0, i) + ":***" : s;
    }
}
