package com.enotrust.database.h2.policy;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.policydefinition.store.schema.SqlPolicyStoreStatements;
import org.eclipse.edc.sql.translation.TranslationMapping;

/**
 * H2 版策略定义字段映射。使用 {@link H2JsonFieldTranslator} 替代
 * {@link org.eclipse.edc.sql.translation.JsonFieldTranslator}。
 */
public class H2PolicyDefinitionMapping extends TranslationMapping {

    public H2PolicyDefinitionMapping(SqlPolicyStoreStatements statements) {
        add("uid", statements.getPolicyIdColumn());
        add("id", statements.getPolicyIdColumn());
        add("createdAt", statements.getCreatedAtColumn());
        add("policy", new H2PolicyMapping(statements));
        add("privateProperties", new H2JsonFieldTranslator(statements.getPrivatePropertiesColumn()));
        add("participantContextId", statements.getParticipantContextIdColumn());
    }
}
