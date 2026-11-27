package com.enotrust.gbsecurity;

/**
 * 连接器管理面的三类角色（连接器国标 8.2 a：区分管理员角色实现权限制约）。
 *
 * <p>角色不是"标签"，而是与 {@link SecurityAction} 组成白名单矩阵，未列出的组合即拒绝。
 * 三者<b>互斥</b>：没有任何一个角色能做全部事，这是权限分离的本意——
 * 若管理员既能改配置又能改日志，审计就变成自我审查。</p>
 */
public enum Role {

    /** 系统管理员：改身份注册、改 ACL、执行日志留存清理。不能读审计内容。 */
    ADMIN("admin", "系统管理员"),

    /** 业务运营员：触发状态上报、查用量。不能改身份/ACL，不能清理日志。 */
    OPERATOR("operator", "业务运营员"),

    /** 审计员：只读审计日志与用量，用于独立复核。不能改配置、不能清理日志。 */
    AUDITOR("auditor", "审计员");

    private final String code;
    private final String label;

    Role(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** 按配置里的角色码解析；无法识别返回 null（调用方应视为配置错误）。 */
    public static Role of(String code) {
        if (code == null) {
            return null;
        }
        String c = code.trim().toLowerCase(java.util.Locale.ROOT);
        for (Role r : values()) {
            if (r.code.equals(c)) {
                return r;
            }
        }
        return null;
    }
}
