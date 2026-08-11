package com.enotrust.database.h2.contractdefinition;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.contractdefinition.schema.ContractDefinitionStatements;
import org.eclipse.edc.sql.translation.TranslationMapping;

/**
 * H2 版合约定义字段映射。使用 {@link H2JsonFieldTranslator} 替代
 * {@link org.eclipse.edc.sql.translation.JsonFieldTranslator}。
 */
public class H2ContractDefinitionMapping extends TranslationMapping {

    public H2ContractDefinitionMapping(ContractDefinitionStatements statements) {
        add("id", statements.getIdColumn());
        add("createdAt", statements.getCreatedAtColumn());
        add("accessPolicyId", statements.getAccessPolicyIdColumn());
        add("accessPolicy", statements.getAccessPolicyIdColumn());
        add("contractPolicyId", statements.getContractPolicyIdColumn());
        add("contractPolicy", statements.getContractPolicyIdColumn());
        add("assetsSelector", new H2JsonFieldTranslator(statements.getAssetsSelectorColumn()));
        add("privateProperties", new H2JsonFieldTranslator(statements.getPrivatePropertiesColumn()));
        add("participantContextId", statements.getParticipantContextIdColumn());
    }
}
