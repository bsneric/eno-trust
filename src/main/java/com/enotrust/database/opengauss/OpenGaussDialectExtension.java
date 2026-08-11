package com.enotrust.database.opengauss;

import com.enotrust.database.DatabaseDialectExtension;
import com.enotrust.database.Dialect;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * openGauss 方言扩展：openGauss 与 PostgreSQL 9.2 同源，复用 EDC 默认 PostgreSQL 方言，零自定义 statements。
 * 该扩展作为 openGauss 方言的选择锚点；后续若遇到语法差异，可在此按 H2 模式增量覆盖。
 */
public class OpenGaussDialectExtension extends DatabaseDialectExtension {

    public OpenGaussDialectExtension() {
        super(Dialect.OPENGAUSS);
    }

    @Override
    protected void registerStatements(ServiceExtensionContext context) {
        // openGauss 与 PostgreSQL 同源：直接复用 EDC 默认 PostgreSQL 方言（PostgresDialectStatements）
        context.getMonitor().info("OpenGaussDialectExtension: relying on EDC default PostgreSQL dialect (zero custom statements).");
    }
}
