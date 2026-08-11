package com.enotrust.database;

/**
 * 支持的数据库方言（对应配置项 {@code edc.sql.dialect} 的取值）。
 * 每种方言由 {@code com.enotrust.database.<dialect>} 子包中的扩展实现。
 */
public enum Dialect {
    POSTGRES("postgres"),
    H2("h2"),
    OPENGAUSS("opengauss"),
    KINGBASE("kingbase"),
    POLARDB("polardb");

    private final String configValue;

    Dialect(String configValue) {
        this.configValue = configValue;
    }

    public String configValue() {
        return configValue;
    }

    /**
     * 解析配置值；未知取值回退到 PostgreSQL（EDC 默认方言）。
     */
    public static Dialect from(String value) {
        if (value != null) {
            for (var d : values()) {
                if (d.configValue.equalsIgnoreCase(value.trim())) {
                    return d;
                }
            }
        }
        return POSTGRES;
    }
}
