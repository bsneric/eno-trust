package com.enotrust.database.h2.edr;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.edr.store.index.sql.schema.BaseSqlDialectStatements;
import org.eclipse.edc.edr.store.index.sql.schema.EndpointDataReferenceEntryStatements;

/**
 * H2 版 EDR 索引方言实现。
 * <p>
 * EDR 索引表只有纯文本列，无 JSON 列，实现最简单。
 * 父类的 {@code createQuery()} 已经使用 {@code H2OperatorTranslator}（通过构造函数注入）。
 * </p>
 */
public class H2EdrIndexStatements extends BaseSqlDialectStatements implements EndpointDataReferenceEntryStatements {

    public H2EdrIndexStatements() {
        super(new H2OperatorTranslator());
    }
}
