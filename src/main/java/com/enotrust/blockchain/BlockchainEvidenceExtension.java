package com.enotrust.blockchain;

import com.enotrust.blockchain.evidence.EvidenceApiController;
import com.enotrust.blockchain.evidence.EvidenceRecord;
import com.enotrust.blockchain.evidence.EvidenceService;
import com.enotrust.blockchain.fisco.FiscoEvidenceService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.eclipse.edc.connector.controlplane.contract.spi.negotiation.observe.ContractNegotiationListener;
import org.eclipse.edc.connector.controlplane.contract.spi.negotiation.observe.ContractNegotiationObservable;
import org.eclipse.edc.connector.controlplane.contract.spi.types.negotiation.ContractNegotiation;
import org.eclipse.edc.connector.controlplane.transfer.spi.observe.TransferProcessListener;
import org.eclipse.edc.connector.controlplane.transfer.spi.observe.TransferProcessObservable;
import org.eclipse.edc.connector.controlplane.transfer.spi.observe.TransferProcessStartedData;
import org.eclipse.edc.connector.controlplane.transfer.spi.types.TransferProcess;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provides;
import org.eclipse.edc.spi.EdcException;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 区块链可信存证扩展：监听合约协商与传输流程生命周期事件，
 * 将关键事件（SM3 摘要 + 元数据）写入 FISCO 国密链，并提供查询/验证 API。
 *
 * <p>配置项：</p>
 * <ul>
 *   <li>{@code edc.blockchain.evidence.enabled}（默认 false）</li>
 *   <li>{@code edc.blockchain.evidence.channel-endpoint}（如 127.0.0.1:20400）</li>
 *   <li>{@code edc.blockchain.evidence.cert-path}（SDK 证书目录，含 sm_ca.crt/sm_sdk.crt/sm_sdk.key）</li>
 *   <li>{@code edc.blockchain.evidence.group-id}（默认 group0）</li>
 *   <li>{@code edc.blockchain.evidence.chain-id}（与创世配置一致）</li>
 *   <li>{@code edc.blockchain.evidence.contract-address}（EvidenceStore 合约地址）</li>
 * </ul>
 */
@Provides(EvidenceService.class)
public class BlockchainEvidenceExtension implements ServiceExtension {

    public static final String SETTING_ENABLED = "edc.blockchain.evidence.enabled";
    public static final String SETTING_CHANNEL_ENDPOINT = "edc.blockchain.evidence.channel-endpoint";
    public static final String SETTING_CERT_PATH = "edc.blockchain.evidence.cert-path";
    public static final String SETTING_GROUP_ID = "edc.blockchain.evidence.group-id";
    public static final String SETTING_CHAIN_ID = "edc.blockchain.evidence.chain-id";
    public static final String SETTING_CONTRACT_ADDRESS = "edc.blockchain.evidence.contract-address";

    @Inject
    private WebService webService;

    @Inject
    private TransferProcessObservable transferProcessObservable;

    @Inject
    private ContractNegotiationObservable contractNegotiationObservable;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    public void initialize(ServiceExtensionContext context) {
        boolean enabled = context.getSetting(SETTING_ENABLED, false);
        if (!enabled) {
            context.getMonitor().info("BlockchainEvidenceExtension: disabled, set " + SETTING_ENABLED + "=true to enable.");
            return;
        }

        String endpoint = context.getSetting(SETTING_CHANNEL_ENDPOINT, "127.0.0.1:20200");
        String certPath = context.getSetting(SETTING_CERT_PATH, ".fisco/chain20/conf");
        String groupId = context.getSetting(SETTING_GROUP_ID, "group0");
        long chainId = context.getSetting(SETTING_CHAIN_ID, 1L);
        String contractAddress = context.getSetting(SETTING_CONTRACT_ADDRESS, null);
        if (contractAddress == null || contractAddress.isBlank()) {
            throw new EdcException("BlockchainEvidenceExtension: " + SETTING_CONTRACT_ADDRESS + " must be set (deploy contract first: ./gradlew deployEvidenceContract)");
        }

        try {
            EvidenceService service = new FiscoEvidenceService(endpoint, certPath, groupId, chainId, contractAddress);
            context.registerService(EvidenceService.class, service);
            webService.registerResource(new EvidenceApiController(service));

            transferProcessObservable.registerListener(new EvidenceTransferListener(service));
            contractNegotiationObservable.registerListener(new EvidenceNegotiationListener(service));
            context.getMonitor().info("BlockchainEvidenceExtension: FISCO 国密存证已启用，channel=" + endpoint + ", contract=" + contractAddress);
        } catch (Exception e) {
            throw new EdcException("BlockchainEvidenceExtension: failed to init FISCO evidence service", e);
        }
    }

    /**
     * 传输流程监听：传输完成 / 终止时上链。
     */
    private static final class EvidenceTransferListener implements TransferProcessListener {
        private final EvidenceService service;
        private final ObjectMapper mapper = new ObjectMapper();

        private EvidenceTransferListener(EvidenceService service) {
            this.service = service;
        }

        @Override
        public void started(TransferProcess process, TransferProcessStartedData startedData) {
            anchor(process, "TRANSFER_STARTED");
        }

        @Override
        public void completed(TransferProcess process) {
            anchor(process, "TRANSFER_COMPLETED");
        }

        @Override
        public void terminated(TransferProcess process) {
            anchor(process, "TRANSFER_TERMINATED");
        }

        private void anchor(TransferProcess process, String eventType) {
            try {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("assetId", process.getAssetId());
                details.put("contractId", process.getContractId());
                details.put("type", String.valueOf(process.getType()));
                var record = new EvidenceRecord(eventType, process.getId(), process.getCounterPartyAddress(),
                        System.currentTimeMillis(), mapper.writeValueAsString(details));
                var result = service.store(record);
                System.out.println("[evidence] " + eventType + " process=" + process.getId()
                        + " hash=" + result.hash() + " tx=" + result.txHash());
            } catch (Exception e) {
                System.err.println("[evidence] anchor failed: " + e
                        + (e.getCause() != null ? " cause=" + e.getCause() : ""));
            }
        }
    }

    /**
     * 合约协商监听：协商达成 / 终止时上链。
     */
    private static final class EvidenceNegotiationListener implements ContractNegotiationListener {
        private final EvidenceService service;
        private final ObjectMapper mapper = new ObjectMapper();

        private EvidenceNegotiationListener(EvidenceService service) {
            this.service = service;
        }

        @Override
        public void agreed(ContractNegotiation negotiation) {
            anchor(negotiation, "CONTRACT_AGREED");
        }

        @Override
        public void terminated(ContractNegotiation negotiation) {
            anchor(negotiation, "CONTRACT_TERMINATED");
        }

        private void anchor(ContractNegotiation negotiation, String eventType) {
            try {
                Map<String, Object> details = new LinkedHashMap<>();
                details.put("type", String.valueOf(negotiation.getType()));
                if (negotiation.getContractAgreement() != null) {
                    details.put("agreementId", negotiation.getContractAgreement().getId());
                }
                var record = new EvidenceRecord(eventType, negotiation.getId(), negotiation.getCounterPartyId(),
                        System.currentTimeMillis(), mapper.writeValueAsString(details));
                var result = service.store(record);
                System.out.println("[evidence] " + eventType + " negotiation=" + negotiation.getId()
                        + " hash=" + result.hash() + " tx=" + result.txHash());
            } catch (Exception e) {
                System.err.println("[evidence] anchor failed: " + e
                        + (e.getCause() != null ? " cause=" + e.getCause() : ""));
            }
        }
    }
}
