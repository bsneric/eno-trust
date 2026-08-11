package com.enotrust.database.h2.asset;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.assetindex.schema.AssetStatements;
import org.eclipse.edc.connector.controlplane.store.sql.assetindex.schema.BaseSqlDialectStatements;
import org.eclipse.edc.spi.query.Criterion;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.sql.translation.SqlQueryStatement;

import java.util.List;

/**
 * H2 版的资产索引方言实现。
 * <p>
 * 与 {@link org.eclipse.edc.connector.controlplane.store.sql.assetindex.schema.postgres.PostgresDialectStatements}
 * 的区别：
 * <ul>
 *   <li>使用 {@link H2OperatorTranslator} 替代 {@link org.eclipse.edc.sql.translation.PostgresqlOperatorTranslator}</li>
 *   <li>不重写 {@code getFormatAsJsonOperator()}（H2 默认使用 FORMAT JSON，无需 PG 的 ::json 转换）</li>
 *   <li>使用 {@link H2AssetIndexMapping} 替代 {@link org.eclipse.edc.connector.controlplane.store.sql.assetindex.schema.postgres.AssetMapping}</li>
 * </ul>
 * </p>
 */
public class H2AssetStatements extends BaseSqlDialectStatements implements AssetStatements {

    private final H2OperatorTranslator h2OperatorTranslator;

    public H2AssetStatements() {
        super(new H2OperatorTranslator());
        this.h2OperatorTranslator = new H2OperatorTranslator();
    }

    @Override
    public String getFormatAsJsonOperator() {
        return "";
    }

    @Override
    public SqlQueryStatement createQuery(QuerySpec querySpec) {
        return new SqlQueryStatement(getSelectAssetTemplate(), querySpec, new H2AssetIndexMapping(this), h2OperatorTranslator);
    }

    @Override
    public SqlQueryStatement createQuery(List<Criterion> criteria) {
        return createQuery(QuerySpec.Builder.newInstance()
                .filter(criteria)
                .offset(0)
                .limit(Integer.MAX_VALUE)
                .build());
    }
}
