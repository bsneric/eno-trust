package com.enotrust.blockchain.fisco;

import com.enotrust.blockchain.evidence.EvidenceRecord;
import com.enotrust.blockchain.evidence.EvidenceResult;
import com.enotrust.blockchain.evidence.EvidenceService;
import org.bouncycastle.util.encoders.Hex;
import org.fisco.bcos.sdk.v3.client.Client;
import org.fisco.bcos.sdk.v3.config.ConfigOption;
import org.fisco.bcos.sdk.v3.config.model.ConfigProperty;
import org.fisco.bcos.sdk.v3.crypto.keypair.CryptoKeyPair;
import org.fisco.bcos.sdk.v3.crypto.keypair.SM2KeyPair;
import org.fisco.bcos.sdk.v3.transaction.manager.AssembleTransactionProcessor;
import org.fisco.bcos.sdk.v3.transaction.manager.TransactionProcessorFactory;
import org.fisco.bcos.sdk.v3.transaction.model.dto.TransactionResponse;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * FISCO BCOS（国密模式）存证服务实现。
 * <p>通过 Channel（TLS/SM SSL）连接国密链，使用 SM2 账户签名交易，调用 EvidenceStore 合约。</p>
 */
public class FiscoEvidenceService implements EvidenceService {

    private static final int RETURN_CODE_SUCCESS = 0;

    private final Client client;
    private final AssembleTransactionProcessor processor;
    private final CryptoKeyPair keyPair;
    private final String contractAddress;
    private final String groupId;
    private final String abi;

    public FiscoEvidenceService(String channelEndpoint, String certPath, String groupId, long chainId, String contractAddress)
            throws Exception {
        this.groupId = groupId;
        this.contractAddress = contractAddress;
        // 国密链必须使用 GM 编译器产物（solc-gm，SM3 方法选择器），普通 solc 产物选择器不匹配会 revert
        this.abi = readResource("fisco/sm/EvidenceStore.abi");

        var property = new ConfigProperty();
        property.setCryptoMaterial(Map.of(
                "useSMCrypto", "true",
                "certPath", certPath,
                "caCert", certPath + "/sm_ca.crt",
                "sslCert", certPath + "/sm_sdk.crt",
                "sslKey", certPath + "/sm_sdk.key"));
        property.setNetwork(Map.of("peers", List.of(channelEndpoint)));

        this.client = Client.build(groupId, new ConfigOption(property));
        this.keyPair = new SM2KeyPair().generateKeyPair();
        this.processor = TransactionProcessorFactory.createAssembleTransactionProcessor(client, keyPair);
    }

    @Override
    public EvidenceResult store(EvidenceRecord record) {
        try {
            String hash = record.sm3Hash();
            var response = processor.sendTransactionAndGetResponse(contractAddress, abi, "store",
                    List.of(Hex.decode(hash), record.metaJson()));
            System.out.println("[fisco] store hash=" + hash + " meta=" + record.metaJson());
            ensureSuccess(response);
            return new EvidenceResult(hash, record.metaJson(), keyAddress(), 0, 0,
                    response.getTransactionReceipt().getTransactionHash());
        } catch (Exception e) {
            throw new IllegalStateException("evidence store failed", e);
        }
    }

    @Override
    public EvidenceResult get(String hash) {
        try {
            var response = processor.sendCall(keyPair.getAddress(), contractAddress, abi, "getEvidence", List.of(Hex.decode(hash)));
            if (response.getReturnCode() != RETURN_CODE_SUCCESS) {
                return null;
            }
            var values = response.getReturnObject();
            if (values == null || values.size() < 4) {
                return null;
            }
            return new EvidenceResult(hash,
                    String.valueOf(values.get(0)),
                    String.valueOf(values.get(1)),
                    ((Number) values.get(2)).longValue(),
                    ((Number) values.get(3)).longValue(),
                    null);
        } catch (Exception e) {
            throw new IllegalStateException("evidence query failed", e);
        }
    }

    @Override
    public boolean exists(String hash) {
        try {
            var response = processor.sendCall(keyPair.getAddress(), contractAddress, abi, "existsEvidence", List.of(Hex.decode(hash)));
            if (response.getReturnCode() != RETURN_CODE_SUCCESS) {
                return false;
            }
            var values = response.getReturnObject();
            return values != null && !values.isEmpty() && Boolean.TRUE.equals(values.get(0));
        } catch (Exception e) {
            throw new IllegalStateException("evidence exists check failed", e);
        }
    }

    @Override
    public long count() {
        try {
            var response = processor.sendCall(keyPair.getAddress(), contractAddress, abi, "count", List.of());
            if (response.getReturnCode() != RETURN_CODE_SUCCESS) {
                return -1;
            }
            var values = response.getReturnObject();
            return values != null && !values.isEmpty() && values.get(0) instanceof Number n ? n.longValue() : -1;
        } catch (Exception e) {
            throw new IllegalStateException("evidence count failed", e);
        }
    }

    private String keyAddress() {
        return keyPair.getAddress();
    }

    private void ensureSuccess(TransactionResponse response) {
        if (response.getReturnCode() != RETURN_CODE_SUCCESS) {
            var receipt = response.getTransactionReceipt();
            System.out.println("[fisco] receipt status=" + (receipt == null ? "null" : receipt.getStatus())
                    + " output=" + (receipt == null ? "null" : receipt.getOutput())
                    + " txHash=" + (receipt == null ? "null" : receipt.getTransactionHash()));
            throw new IllegalStateException("evidence store failed: code=" + response.getReturnCode()
                    + ", message=" + response.getReturnMessage());
        }
    }

    private static String readResource(String path) throws Exception {
        try (var is = FiscoEvidenceService.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) {
                throw new IllegalStateException("resource not found: " + path);
            }
            return new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))
                    .lines().collect(Collectors.joining("\n"));
        }
    }
}
