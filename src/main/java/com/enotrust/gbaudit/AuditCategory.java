package com.enotrust.gbaudit;

/**
 * 日志三类（连接器国标 6.2.5 a/b：系统日志、操作日志、业务日志）。
 *
 * <p>分类不是标签，决定这条记录该回答什么问题：</p>
 * <ul>
 *   <li>{@code SYSTEM}——连接器自身运行：启动/停止、清理任务、上报任务结果。回答"系统本身是否正常"</li>
 *   <li>{@code OPERATION}——人对系统的动作：认证、身份注册/变更/注销、凭证签发/吊销。回答"谁改了什么"</li>
 *   <li>{@code BUSINESS}——数据访问：交付请求、调用次数/时长/用量。回答"谁用了多少数据"</li>
 * </ul>
 * <p>每类独立一条哈希链（见 {@link GbAuditLog}），不混链——混链后无法按类归档，
 * 而三类的留存期与审计场景本来就不同。</p>
 */
public enum AuditCategory {

    SYSTEM("system", "系统日志"),
    OPERATION("operation", "操作日志"),
    BUSINESS("business", "业务日志");

    private final String code;
    private final String label;

    AuditCategory(String code, String label) {
        this.code = code;
        this.label = label;
    }

    public String code() {
        return code;
    }

    public String label() {
        return label;
    }

    /** 按配置值（system/operation/business）解析，未知返回 null。 */
    public static AuditCategory of(String code) {
        for (AuditCategory c : values()) {
            if (c.code.equalsIgnoreCase(code)) {
                return c;
            }
        }
        return null;
    }
}
