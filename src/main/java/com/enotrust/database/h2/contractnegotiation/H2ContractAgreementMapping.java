package com.enotrust.database.h2.contractnegotiation;

import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.contractnegotiation.store.schema.ContractNegotiationStatements;
import org.eclipse.edc.sql.translation.TranslationMapping;

/**
 * H2 版合约协议字段映射。使用 {@link H2JsonFieldTranslator} 替代
 * {@link org.eclipse.edc.sql.translation.JsonFieldTranslator}。
 */
public class H2ContractAgreementMapping extends TranslationMapping {

    public H2ContractAgreementMapping(ContractNegotiationStatements statements) {
        add("id", statements.getContractAgreementIdColumn());
        add("providerId", statements.getProviderAgentColumn());
        add("consumerId", statements.getConsumerAgentColumn());
        add("contractSigningDate", statements.getSigningDateColumn());
        add("assetId", statements.getAssetIdColumn());
        add("policy", new H2JsonFieldTranslator(statements.getPolicyColumn()));
        add("participantContextId", statements.getAgreementParticipantContextIdColumn());
        add("agreementId", statements.getContractAgreementContractIdColumn());
        add("claims", new H2JsonFieldTranslator(statements.getClaimsColumn()));
    }
}
