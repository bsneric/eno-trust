package com.enotrust.gbsecurity;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Set;

/**
 * 受保护动作与角色白名单（连接器国标 8.2 a）。
 *
 * <p>矩阵是<b>硬编码</b>的，不从配置读——若谁能改配置就能给自己加权限，
 * 权限分离等于没做。要改矩阵就得改代码、走代码评审。</p>
 *
 * <p>互斥设计：</p>
 * <ul>
 *   <li>ADMIN 不在 {@link #AUDIT_READ}/{@link #USAGE_READ} 里——管理员改完配置不能自己看日志自证清白</li>
 *   <li>AUDITOR 不在 {@link #AUDIT_PRUNE} 里——审计员只能读，不能删</li>
 *   <li>OPERATOR 不在任何身份/ACL 写操作里——运营员碰不到身份体系</li>
 * </ul>
 */
public enum SecurityAction {

    IDENTITY_REGISTER("IDENTITY_REGISTER", "注册接入连接器", Role.ADMIN),
    IDENTITY_UPDATE("IDENTITY_UPDATE", "更新连接器注册信息", Role.ADMIN),
    IDENTITY_CLOSE("IDENTITY_CLOSE", "注销连接器（联动吊销凭证）", Role.ADMIN),

    ACL_WRITE("ACL_WRITE", "修改 ACL / 网络白名单", Role.ADMIN),

    AUDIT_READ("AUDIT_READ", "查询与校验审计日志", Role.AUDITOR),
    USAGE_READ("USAGE_READ", "查询用量聚合", Role.OPERATOR, Role.AUDITOR),

    AUDIT_PRUNE("AUDIT_PRUNE", "执行日志留存清理", Role.ADMIN),
    AUDIT_BACKDATE("AUDIT_BACKDATE", "写入回填合成日志", Role.ADMIN),

    STATUS_TRIGGER("STATUS_TRIGGER", "手工触发运行状态上报", Role.OPERATOR);

    private final String code;
    private final String description;
    private final Set<Role> allowed;

    SecurityAction(String code, String description, Role... allowed) {
        this.code = code;
        this.description = description;
        this.allowed = Collections.unmodifiableSet(
                allowed.length == 0 ? EnumSet.noneOf(Role.class) : EnumSet.of(allowed[0], allowed));
    }

    public String code() {
        return code;
    }

    public String description() {
        return description;
    }

    public Set<Role> allowed() {
        return allowed;
    }

    public boolean permits(Role role) {
        return role != null && allowed.contains(role);
    }

    public static SecurityAction of(String code) {
        if (code == null) {
            return null;
        }
        String c = code.trim().toUpperCase(java.util.Locale.ROOT);
        for (SecurityAction a : values()) {
            if (a.code.equals(c)) {
                return a;
            }
        }
        return null;
    }
}
