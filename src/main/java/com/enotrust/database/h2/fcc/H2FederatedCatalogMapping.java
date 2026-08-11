package com.enotrust.database.h2.fcc;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import com.enotrust.database.h2.translation.H2PrefixedJsonFieldTranslator;
import org.eclipse.edc.catalog.cache.sql.FederatedCatalogCacheStatements;
import org.eclipse.edc.sql.translation.TranslationMapping;

/**
 * H2 版联邦目录缓存字段映射。
 */
public class H2FederatedCatalogMapping extends TranslationMapping {

    public H2FederatedCatalogMapping(FederatedCatalogCacheStatements statements) {
        add("id", statements.getIdColumn());
        add("participantId", new H2JsonFieldTranslator(statements.getCatalogColumn()));
        add("properties", new H2PrefixedJsonFieldTranslator(statements.getCatalogColumn(), "properties"));
        add("datasets", new H2JsonFieldTranslator("datasets"));
        add("dataServices", new H2JsonFieldTranslator("dataServices"));
    }
}
