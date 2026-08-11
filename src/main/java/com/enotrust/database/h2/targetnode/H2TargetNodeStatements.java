package com.enotrust.database.h2.targetnode;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.catalog.directory.sql.BaseSqlDialectStatements;
import org.eclipse.edc.catalog.directory.sql.TargetNodeStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

/**
 * H2 版目标节点目录方言实现。
 * <p>
 * 必须重写 {@code createQuery()}，因为父类 {@code BaseSqlDialectStatements}
 * 硬编码了 {@code PostgresqlOperatorTranslator}。
 * </p>
 */
public class H2TargetNodeStatements extends BaseSqlDialectStatements implements TargetNodeStatements {

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        var select = getSelectStatement();
        return new SqlQueryStatement(select, querySpec, new H2TargetNodeMapping(this), new H2OperatorTranslator());
    }
}
