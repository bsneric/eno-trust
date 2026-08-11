package com.enotrust.database.h2.policy;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.policydefinition.store.schema.BaseSqlDialectStatements;
import org.eclipse.edc.connector.controlplane.store.sql.policydefinition.store.schema.SqlPolicyStoreStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

/**
 * H2 版的策略定义方言实现。
 * <p>
 * 与 PostgreSQL 版的主要区别：
 * <ul>
 *   <li>使用 {@link H2OperatorTranslator} 替代 {@link org.eclipse.edc.sql.translation.PostgresqlOperatorTranslator}</li>
 *   <li>不重写 {@code createQuery()}，跳过 {@code json_array_elements()} JSON 数组展开（H2 无等价函数）</li>
 *   <li>使用 {@link H2PolicyDefinitionMapping} 替代 {@link org.eclipse.edc.connector.controlplane.store.sql.policydefinition.store.schema.postgres.PolicyDefinitionMapping}</li>
 * </ul>
 * </p>
 */
public class H2PolicyStatements extends BaseSqlDialectStatements implements SqlPolicyStoreStatements {

    private final H2OperatorTranslator h2OperatorTranslator;

    public H2PolicyStatements() {
        super(new H2OperatorTranslator());
        this.h2OperatorTranslator = new H2OperatorTranslator();
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        return new SqlQueryStatement(getSelectTemplate(), querySpec, new H2PolicyDefinitionMapping(this), h2OperatorTranslator);
    }
}
