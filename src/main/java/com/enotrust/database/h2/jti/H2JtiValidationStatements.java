package com.enotrust.database.h2.jti;

import com.enotrust.database.h2.H2OperatorTranslator;
import org.eclipse.edc.jtivalidation.store.sql.schema.BaseSqlDialectStatements;
import org.eclipse.edc.jtivalidation.store.sql.schema.JtiValidationStoreStatements;

/**
 * H2 版 JTI 验证方言实现。
 * <p>
 * JTI 验证表只有纯文本列，无 JSON 列，实现最简单。
 * </p>
 */
public class H2JtiValidationStatements extends BaseSqlDialectStatements implements JtiValidationStoreStatements {

    public H2JtiValidationStatements() {
        super(new H2OperatorTranslator());
    }
}
