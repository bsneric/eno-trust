package com.enotrust.gbsecurity;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * 网络访问白名单（连接器国标 8.2 b：白名单管控网络访问）。
 *
 * <p>只支持 IPv4 精确地址与 CIDR（{@code 10.0.0.0/8}），IPv6 只做字面量精确匹配
 * （{@code ::1}）。不支持就明说，不做"看起来支持"的半成品。</p>
 *
 * <p><b>来源 IP 从哪来</b>：本实现只信 附录 B.1 的可选头 {@code X-Forwarded-For}
 * 的首段。头缺失时来源 IP 记为不可判定——白名单生效期间<b>拒绝</b>而不是放行。
 * 这不是洁癖：若缺失就当本机放行，任何人省掉一个头即可绕过白名单。</p>
 */
public final class NetworkAcl {

    private record Cidr(int network, int maskBits, String raw) {

        boolean contains(int ip) {
            if (maskBits == 0) {
                return true;
            }
            int mask = maskBits == 32 ? -1 : (0xFFFFFFFF << (32 - maskBits));
            return (ip & mask) == (network & mask);
        }
    }

    private final List<Cidr> cidrs = new ArrayList<>();
    private final Set<String> literals = new LinkedHashSet<>();
    private final List<String> invalid = new ArrayList<>();

    public static NetworkAcl parse(String csv) {
        NetworkAcl acl = new NetworkAcl();
        if (csv == null || csv.isBlank()) {
            return acl;
        }
        for (String part : csv.split(",")) {
            String s = part.trim();
            if (s.isEmpty()) {
                continue;
            }
            if (s.contains(":") && !s.contains(".")) {
                acl.literals.add(s.toLowerCase(java.util.Locale.ROOT));
                continue;
            }
            int slash = s.indexOf('/');
            String ipPart = slash < 0 ? s : s.substring(0, slash);
            Integer ip = parseIpv4(ipPart);
            if (ip == null) {
                acl.invalid.add(s);
                continue;
            }
            int bits = 32;
            if (slash >= 0) {
                try {
                    bits = Integer.parseInt(s.substring(slash + 1).trim());
                } catch (RuntimeException e) {
                    acl.invalid.add(s);
                    continue;
                }
                if (bits < 0 || bits > 32) {
                    acl.invalid.add(s);
                    continue;
                }
            }
            acl.cidrs.add(new Cidr(ip, bits, s));
        }
        return acl;
    }

    /** 白名单是否配置了有效条目。 */
    public boolean configured() {
        return !cidrs.isEmpty() || !literals.isEmpty();
    }

    public List<String> invalid() {
        return new ArrayList<>(invalid);
    }

    public List<String> describe() {
        List<String> out = new ArrayList<>();
        cidrs.forEach(c -> out.add(c.raw()));
        out.addAll(literals);
        return out;
    }

    /**
     * 判定来源 IP 是否可访问。
     *
     * @param clientIp 请求方 IP，空表示不可判定
     * @return true 允许；白名单未配置时恒为 true
     */
    public boolean allows(String clientIp) {
        if (!configured()) {
            return true;
        }
        String ip = normalize(clientIp);
        if (ip.isEmpty()) {
            return false;
        }
        if (literals.contains(ip)) {
            return true;
        }
        Integer v4 = parseIpv4(ip);
        if (v4 == null) {
            return false;
        }
        for (Cidr c : cidrs) {
            if (c.contains(v4)) {
                return true;
            }
        }
        return false;
    }

    /** 取 X-Forwarded-For 首段（代理链最左即真实来源），去端口、去空白。 */
    public static String normalize(String forwardedFor) {
        if (forwardedFor == null) {
            return "";
        }
        String first = forwardedFor.split(",")[0].trim();
        if (first.isEmpty() || "unknown".equalsIgnoreCase(first)) {
            return "";
        }
        if (first.startsWith("[") && first.contains("]")) {
            return first.substring(1, first.indexOf(']')).toLowerCase(java.util.Locale.ROOT);
        }
        // IPv4 带端口形式 10.1.2.3:51234
        if (first.indexOf(':') > 0 && first.indexOf(':') == first.lastIndexOf(':')) {
            String head = first.substring(0, first.indexOf(':'));
            if (parseIpv4(head) != null) {
                return head;
            }
        }
        return first.toLowerCase(java.util.Locale.ROOT);
    }

    static Integer parseIpv4(String text) {
        if (text == null) {
            return null;
        }
        String[] seg = text.split("\\.");
        if (seg.length != 4) {
            return null;
        }
        int ip = 0;
        for (String s : seg) {
            if (s.isEmpty() || s.length() > 3) {
                return null;
            }
            int v;
            try {
                v = Integer.parseInt(s);
            } catch (RuntimeException e) {
                return null;
            }
            if (v < 0 || v > 255) {
                return null;
            }
            ip = (ip << 8) | v;
        }
        return ip;
    }
}
