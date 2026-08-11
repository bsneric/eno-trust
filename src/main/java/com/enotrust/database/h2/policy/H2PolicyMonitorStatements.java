package com.enotrust.database.h2.policy;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.policy.monitor.store.sql.schema.BaseSqlPolicyMonitorStatements;
import org.eclipse.edc.connector.policy.monitor.store.sql.schema.PolicyMonitorStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.lease.spi.LeaseStatements;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

import java.time.Clock;

/**
 * H2 版策略监控方言实现。
 */
public class H2PolicyMonitorStatements extends BaseSqlPolicyMonitorStatements implements PolicyMonitorStatements {

    public H2PolicyMonitorStatements(LeaseStatements leaseStatements, Clock clock) {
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
        return new SqlQueryStatement(getSelectTemplate(), querySpec, new H2PolicyMonitorMapping(this), new H2OperatorTranslator());
    }

    @Override
    public SqlQueryStatement createNextNotLeaseQuery(QuerySpec querySpec) {
        return new SqlQueryStatement(getSelectTemplate(), querySpec, new H2PolicyMonitorMapping(this), new H2OperatorTranslator())
                .addWhereClause(notLeasedFilter(), getPolicyMonitorTable(), clock.millis());
    }

    private String notLeasedFilter() {
        return "(%s.%s NOT IN (SELECT resource_id FROM %s WHERE %s.%s = resource_id AND resource_kind = ? AND ((leased_at + lease_duration) > ?)))"
                .formatted(getPolicyMonitorTable(), getIdColumn(),
                        leaseStatements.getLeaseTableName(),
                        getPolicyMonitorTable(), getIdColumn());
    }

    private static String h2MergeInto(String pgSql) {
        var sql = pgSql.replace(";", "");
        var conflictIdx = sql.indexOf(" ON CONFLICT");
        if (conflictIdx < 0) return pgSql;
        var insertPart = sql.substring(0, conflictIdx);
        return insertPart.replace("INSERT INTO", "MERGE INTO") + ";";
    }
}
