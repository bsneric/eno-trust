package com.enotrust.database.kingbase;

import com.enotrust.database.DatabaseDialectExtension;
import com.enotrust.database.Dialect;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * KingbaseES（人大金仓）方言扩展。
 * KingbaseES 提供 PostgreSQL 兼容模式（sql_compatibility=PG），可直接复用 EDC 默认 PostgreSQL 方言。
 * 注意：KingbaseES 默认是 Oracle 兼容模式，接入 EDC 前必须显式启用 PG 兼容模式（建库/初始化时指定）。
 * 若后续遇到语法差异，可在此按 H2 模式增量覆盖。
 */
public class KingbaseDialectExtension extends DatabaseDialectExtension {

    public KingbaseDialectExtension() {
        super(Dialect.KINGBASE);
    }

    @Override
    protected void registerStatements(ServiceExtensionContext context) {
        // PG 兼容模式下复用 EDC 默认 PostgreSQL 方言（PostgresDialectStatements），零自定义 statements
        context.getMonitor().info("KingbaseDialectExtension: relying on EDC default PostgreSQL dialect (PG compatibility mode, zero custom statements).");
    }
}
