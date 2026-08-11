package com.enotrust.database.polardb;

import com.enotrust.database.DatabaseDialectExtension;
import com.enotrust.database.Dialect;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * PolarDB-PG（阿里云）方言扩展。
 * PolarDB-PG 与 PostgreSQL 同源，直接用 PostgreSQL JDBC 驱动，复用 EDC 默认 PostgreSQL 方言，零自定义 statements。
 */
public class PolarDbDialectExtension extends DatabaseDialectExtension {

    public PolarDbDialectExtension() {
        super(Dialect.POLARDB);
    }

    @Override
    protected void registerStatements(ServiceExtensionContext context) {
        // PolarDB-PG 与 PostgreSQL 同源：直接复用 EDC 默认 PostgreSQL 方言
        context.getMonitor().info("PolarDbDialectExtension: relying on EDC default PostgreSQL dialect (zero custom statements).");
    }
}
