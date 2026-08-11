package com.enotrust.database.h2.contractdefinition;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.contractdefinition.schema.BaseSqlDialectStatements;
import org.eclipse.edc.connector.controlplane.store.sql.contractdefinition.schema.ContractDefinitionStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

import static java.lang.String.format;

/**
 * H2 版的合约定义方言实现。
 * <p>
 * 与 PostgreSQL 版的主要区别：
 * <ul>
 *   <li>使用 {@link H2OperatorTranslator} 替代 {@link org.eclipse.edc.sql.translation.PostgresqlOperatorTranslator}</li>
 *   <li>不重写 {@code createQuery()} 的 {@code json_array_elements()} 分支（H2 无等价函数）</li>
 *   <li>使用 {@link H2ContractDefinitionMapping} 替代 {@link org.eclipse.edc.connector.controlplane.store.sql.contractdefinition.schema.postgres.ContractDefinitionMapping}</li>
 * </ul>
 * </p>
 */
public class H2ContractDefinitionStatements extends BaseSqlDialectStatements implements ContractDefinitionStatements {

    private final H2OperatorTranslator h2OperatorTranslator;

    public H2ContractDefinitionStatements() {
        super(new H2OperatorTranslator());
        this.h2OperatorTranslator = new H2OperatorTranslator();
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        var select = format("SELECT * FROM %s", getContractDefinitionTable());
        return new SqlQueryStatement(select, querySpec, new H2ContractDefinitionMapping(this), h2OperatorTranslator);
    }
}
