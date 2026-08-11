package com.enotrust.database.h2.contractnegotiation;

import com.enotrust.database.h2.H2StatefulEntityMapping;
import org.eclipse.edc.connector.controlplane.contract.spi.types.negotiation.ContractNegotiationStates;
import org.eclipse.edc.connector.controlplane.store.sql.contractnegotiation.store.schema.ContractNegotiationStatements;

/**
 * H2 版合约协商字段映射。
 * <p>
 * 继承 {@link H2StatefulEntityMapping} 以使用 H2 兼容的 JSON 路径查询。
 * </p>
 */
public class H2ContractNegotiationMapping extends H2StatefulEntityMapping {

    public static final String FIELD_PARTICIPANT_CONTEXT_ID = "participantContextId";

    public H2ContractNegotiationMapping(ContractNegotiationStatements statements) {
        super(statements, state -> ContractNegotiationStates.valueOf(state).code());
        add("correlationId", statements.getCorrelationIdColumn());
        add("counterPartyId", statements.getCounterPartyIdColumn());
        add("counterPartyAddress", statements.getCounterPartyAddressColumn());
        add("protocol", statements.getProtocolColumn());
        add("type", statements.getTypeColumn());
        add("pending", statements.getPendingColumn());
        add("contractAgreement", new H2ContractAgreementMapping(statements));
        add(FIELD_PARTICIPANT_CONTEXT_ID, statements.getParticipantContextIdColumn());
    }
}
