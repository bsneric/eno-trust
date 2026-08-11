package com.enotrust.database.h2.fcc;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.catalog.cache.sql.BaseSqlDialectStatements;
import org.eclipse.edc.catalog.cache.sql.FederatedCatalogCacheStatements;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

/**
 * H2 版联邦目录缓存方言实现。
 * <p>
 * 不覆盖 {@code createQuery()} 中的 {@code json_array_elements()} JSON 数组展开逻辑，
 * 但基础 CRUD 不受影响。
 * </p>
 */
public class H2FederatedCatalogCacheStatements extends BaseSqlDialectStatements implements FederatedCatalogCacheStatements {

    public H2FederatedCatalogCacheStatements() {
        super(new H2OperatorTranslator());
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        return new SqlQueryStatement(getSelectStatement(), querySpec, new H2FederatedCatalogMapping(this), new H2OperatorTranslator());
    }
}
