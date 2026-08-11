package com.enotrust.database;

import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * 数据库方言扩展基类：按配置项 {@code edc.sql.dialect} 决定是否注册当前数据库的方言实现。
 * 子类声明支持的方言；方言匹配时才注册 statements，不匹配时回退 EDC 默认 PostgreSQL 方言。
 */
public abstract class DatabaseDialectExtension implements ServiceExtension {

    public static final String DIALECT_SETTING = "edc.sql.dialect";

    private final Dialect supportedDialect;
    private Dialect activeDialect;

    protected DatabaseDialectExtension(Dialect supportedDialect) {
        this.supportedDialect = supportedDialect;
    }

    protected Dialect supportedDialect() {
        return supportedDialect;
    }

    /**
     * 当前运行时是否启用了本扩展支持的方言（initialize 之后可用，start 中可用于判断是否执行建表等动作）。
     */
    protected boolean isActive() {
        return activeDialect == supportedDialect;
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        activeDialect = Dialect.from(context.getSetting(DIALECT_SETTING, Dialect.POSTGRES.configValue()));
        if (!isActive()) {
            context.getMonitor().info(getClass().getSimpleName() + ": dialect='" + activeDialect.configValue()
                    + "' is not " + supportedDialect.configValue() + ", skip registration "
                    + "(EDC default PostgreSQL dialect will be used). Set " + DIALECT_SETTING + "="
                    + supportedDialect.configValue() + " to enable " + supportedDialect.configValue() + " dialect.");
            return;
        }
        registerStatements(context);
    }

    /**
     * 方言匹配时注册该数据库的 statements；不匹配时不会被调用。
     */
    protected abstract void registerStatements(ServiceExtensionContext context);
}
