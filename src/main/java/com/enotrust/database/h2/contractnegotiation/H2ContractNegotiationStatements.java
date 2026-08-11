package com.enotrust.database.h2.contractnegotiation;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.contractnegotiation.store.schema.BaseSqlDialectStatements;
import org.eclipse.edc.connector.controlplane.store.sql.contractnegotiation.store.schema.ContractNegotiationStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.lease.spi.LeaseStatements;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

import java.time.Clock;

/**
 * H2 版的合约协商方言实现。
 * <p>
 * 与 PostgreSQL 版的主要区别：
 * <ul>
 *   <li>使用 {@link H2OperatorTranslator} 替代 {@link org.eclipse.edc.sql.translation.PostgresqlOperatorTranslator}</li>
 *   <li>使用 {@link H2ContractNegotiationMapping} 替代
 *       {@link org.eclipse.edc.connector.controlplane.store.sql.contractnegotiation.store.schema.postgres.ContractNegotiationMapping}</li>
 * </ul>
 * </p>
 */
public class H2ContractNegotiationStatements extends BaseSqlDialectStatements implements ContractNegotiationStatements {

    private final H2OperatorTranslator h2OperatorTranslator;

    public H2ContractNegotiationStatements(LeaseStatements leaseStatements, Clock clock) {
        super(new H2OperatorTranslator(), leaseStatements, clock);
        this.h2OperatorTranslator = new H2OperatorTranslator();
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public String getUpsertNegotiationTemplate() {
        return h2MergeInto(super.getUpsertNegotiationTemplate());
    }

    @Override
    public String getUpsertAgreementTemplate() {
        return h2MergeInto(super.getUpsertAgreementTemplate());
    }

    @Override
    public SqlQueryStatement createNegotiationsQuery(QuerySpec querySpec) {
        var selectStmt = getSelectNegotiationsTemplate();
        return new SqlQueryStatement(selectStmt, querySpec, new H2ContractNegotiationMapping(this), h2OperatorTranslator);
    }

    @Override
    public SqlQueryStatement createNegotiationNextNotLeaseQuery(QuerySpec querySpec) {
        var queryTemplate = "%s LEFT JOIN %s l ON %s.%s = l.%s".formatted(
                getSelectNegotiationsTemplate(),
                leaseStatements.getLeaseTableName(),
                getContractNegotiationTable(), getIdColumn(),
                leaseStatements.getResourceIdColumn());
        return new SqlQueryStatement(queryTemplate, querySpec, new H2ContractNegotiationMapping(this), h2OperatorTranslator)
                .addWhereClause(getNotLeasedFilter(), clock.millis(), getContractNegotiationTable());
    }

    @Override
    public SqlQueryStatement createAgreementsQuery(QuerySpec querySpec) {
        var selectStmt = getSelectFromAgreementsTemplate();
        return new SqlQueryStatement(selectStmt, querySpec, new H2ContractAgreementMapping(this), h2OperatorTranslator);
    }

    private static String h2MergeInto(String pgSql) {
        var sql = pgSql.replace(";", "");
        var conflictIdx = sql.indexOf(" ON CONFLICT");
        if (conflictIdx < 0) return pgSql;
        var insertPart = sql.substring(0, conflictIdx);
        return insertPart.replace("INSERT INTO", "MERGE INTO") + ";";
    }
}
