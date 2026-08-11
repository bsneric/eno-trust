package com.enotrust.database.h2.transferprocess;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.transferprocess.store.schema.BaseSqlDialectStatements;
import org.eclipse.edc.connector.controlplane.store.sql.transferprocess.store.schema.TransferProcessStoreStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.lease.spi.LeaseStatements;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

import java.time.Clock;

import static java.lang.String.format;

/**
 * H2 版的传输流程方言实现。
 * <p>
 * 与 PostgreSQL 版的主要区别：
 * <ul>
 *   <li>使用 {@link H2OperatorTranslator} 替代 {@link org.eclipse.edc.sql.translation.PostgresqlOperatorTranslator}</li>
 *   <li>使用 {@link H2TransferProcessMapping} 替代
 *       {@link org.eclipse.edc.connector.controlplane.store.sql.transferprocess.store.schema.postgres.TransferProcessMapping}</li>
 * </ul>
 * </p>
 */
public class H2TransferProcessStatements extends BaseSqlDialectStatements implements TransferProcessStoreStatements {

    private final H2OperatorTranslator h2OperatorTranslator;

    public H2TransferProcessStatements(LeaseStatements leaseStatements, Clock clock) {
        super(new H2OperatorTranslator(), leaseStatements, clock);
        this.h2OperatorTranslator = new H2OperatorTranslator();
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public String getUpsertStatement() {
        return h2MergeInto(super.getUpsertStatement());
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        return new SqlQueryStatement(getSelectTemplate(), querySpec, new H2TransferProcessMapping(this), h2OperatorTranslator);
    }

    @Override
    public SqlQueryStatement createNextNotLeaseQuery(QuerySpec querySpec) {
        var queryTemplate = "%s LEFT JOIN %s l ON %s.%s = l.%s".formatted(
                getSelectTemplate(),
                leaseStatements.getLeaseTableName(),
                getTransferProcessTableName(), getIdColumn(),
                leaseStatements.getResourceIdColumn());
        return new SqlQueryStatement(queryTemplate, querySpec, new H2TransferProcessMapping(this), h2OperatorTranslator)
                .addWhereClause(notLeasedFilter(), clock.millis(), getTransferProcessTableName());
    }

    /**
     * 生成租约检查过滤条件。父类中该方法为 private 权限，在此复制一份。
     */
    private String notLeasedFilter() {
        return format("(l.%s IS NULL OR (? > (%s + %s) AND ? = l.%s))",
                leaseStatements.getResourceIdColumn(),
                leaseStatements.getLeasedAtColumn(),
                leaseStatements.getLeaseDurationColumn(),
                leaseStatements.getResourceKindColumn());
    }

    private static String h2MergeInto(String pgSql) {
        var sql = pgSql.replace(";", "");
        var conflictIdx = sql.indexOf(" ON CONFLICT");
        if (conflictIdx < 0) return pgSql;
        var insertPart = sql.substring(0, conflictIdx);
        return insertPart.replace("INSERT INTO", "MERGE INTO") + ";";
    }
}
