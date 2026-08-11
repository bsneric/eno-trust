package com.enotrust.database.h2.dpi;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.dataplane.selector.store.sql.schema.BaseSqlDataPlaneInstanceStatements;
import org.eclipse.edc.connector.dataplane.selector.store.sql.schema.DataPlaneInstanceStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.lease.spi.LeaseStatements;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

import java.time.Clock;

import static java.lang.String.format;

/**
 * H2 版数据平面实例方言实现。
 */
public class H2DataPlaneInstanceStatements extends BaseSqlDataPlaneInstanceStatements implements DataPlaneInstanceStatements {

    public H2DataPlaneInstanceStatements(LeaseStatements leaseStatements, Clock clock) {
        super(new H2OperatorTranslator(), leaseStatements, clock);
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public String getUpsertTemplate() {
        return h2MergeInto(super.getUpsertTemplate());
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        return new SqlQueryStatement(getSelectTemplate(), querySpec, new H2DataPlaneInstanceMapping(this), new H2OperatorTranslator());
    }

    @Override
    public SqlQueryStatement createNextNotLeaseQuery(QuerySpec querySpec) {
        var queryTemplate = "%s LEFT JOIN %s l ON %s.%s = l.%s".formatted(
                getSelectTemplate(),
                leaseStatements.getLeaseTableName(),
                getDataPlaneInstanceTable(), getIdColumn(),
                leaseStatements.getResourceIdColumn());
        return new SqlQueryStatement(queryTemplate, querySpec, new H2DataPlaneInstanceMapping(this), new H2OperatorTranslator())
                .addWhereClause(notLeasedFilter(), clock.millis(), getDataPlaneInstanceTable());
    }

    private String notLeasedFilter() {
        return format("(l.%s IS NULL OR (? > (%s + %s) AND ? = l.%s))",
                leaseStatements.getResourceIdColumn(),
                leaseStatements.getLeasedAtColumn(),
                leaseStatements.getLeaseDurationColumn(),
                leaseStatements.getResourceKindColumn());
    }

    /**
     * 将 PostgreSQL 的 ON CONFLICT ... EXCLUDED UPSERT 转换为 H2 的 MERGE INTO。
     * H2 2.x MERGE INTO 不需要 KEY 关键字，自动使用主键判断插入或更新。
     */
    private static String h2MergeInto(String pgSql) {
        var sql = pgSql.replace(";", "");
        var conflictIdx = sql.indexOf(" ON CONFLICT");
        if (conflictIdx < 0) return pgSql;
        var insertPart = sql.substring(0, conflictIdx);
        return insertPart.replace("INSERT INTO", "MERGE INTO") + ";";
    }
}
