package com.enotrust.database.h2.transferprocess;

import com.enotrust.database.h2.H2StatefulEntityMapping;
import com.enotrust.database.h2.translation.H2JsonFieldTranslator;
import org.eclipse.edc.connector.controlplane.store.sql.transferprocess.store.schema.TransferProcessStoreStatements;
import org.eclipse.edc.connector.controlplane.transfer.spi.types.TransferProcessStates;

/**
 * H2 版传输流程字段映射。
 * <p>
 * 继承 {@link H2StatefulEntityMapping} 以使用 H2 兼容的 JSON 路径查询。
 * </p>
 */
public class H2TransferProcessMapping extends H2StatefulEntityMapping {

    public H2TransferProcessMapping(TransferProcessStoreStatements statements) {
        super(statements, state -> TransferProcessStates.valueOf(state).code());
        add("type", statements.getTypeColumn());
        add("correlationId", statements.getCorrelationIdColumn());
        add("counterPartyAddress", statements.getCounterPartyAddressColumn());
        add("protocol", statements.getProtocolColumn());
        add("assetId", statements.getAssetIdColumn());
        add("contractId", statements.getContractIdColumn());
        add("dataDestination", new H2JsonFieldTranslator(statements.getDataDestinationColumn()));
        add("dataAddress", new H2JsonFieldTranslator(statements.getContentDataAddressColumn()));
        add("contentDataAddress", new H2JsonFieldTranslator(statements.getContentDataAddressColumn()));
        add("privateProperties", new H2JsonFieldTranslator(statements.getPrivatePropertiesColumn()));
        add("pending", statements.getPendingColumn());
        add("transferType", statements.getTransferTypeColumn());
        add("dataPlaneId", statements.getDataPlaneIdColumn());
        add("participantContextId", statements.getParticipantContextIdColumn());
        add("claims", new H2JsonFieldTranslator(statements.getClaimsColumn()));
    }
}
