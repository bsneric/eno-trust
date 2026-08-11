package com.enotrust.blockchain.fisco;

import org.bouncycastle.util.encoders.Hex;
import org.fisco.bcos.sdk.v3.client.Client;
import org.fisco.bcos.sdk.v3.config.ConfigOption;
import org.fisco.bcos.sdk.v3.config.model.ConfigProperty;
import org.fisco.bcos.sdk.v3.crypto.keypair.CryptoKeyPair;
import org.fisco.bcos.sdk.v3.crypto.keypair.SM2KeyPair;
import org.fisco.bcos.sdk.v3.transaction.manager.AssembleTransactionProcessor;
import org.fisco.bcos.sdk.v3.transaction.manager.TransactionProcessorFactory;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.math.BigInteger;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.stream.Collectors;

/**
 * 部署 EvidenceStore 合约的开发工具。
 * <p>部署：./gradlew deployEvidenceContract -Pfisco.config=provider-configuration-fisco.properties</p>
 * <p>冒烟测试：./gradlew deployEvidenceContract -Pfisco.config=... --args="<配置> smoke"</p>
 */
public final class EvidenceContractDeployer {

    private EvidenceContractDeployer() {
    }

    public static void main(String[] args) throws Exception {
        String configFile = args.length > 0 ? args[0] : "provider-configuration-fisco.properties";
        boolean smoke = args.length > 1 && "smoke".equalsIgnoreCase(args[1]);
        var props = new Properties();
        try (var in = Files.newInputStream(Path.of(configFile))) {
            props.load(in);
        }

        String endpoint = props.getProperty("edc.blockchain.evidence.channel-endpoint", "127.0.0.1:20200");
        String certPath = props.getProperty("edc.blockchain.evidence.cert-path", ".fisco/chain20/conf");
        String groupId = props.getProperty("edc.blockchain.evidence.group-id", "group0");
        long chainId = Long.parseLong(props.getProperty("edc.blockchain.evidence.chain-id", "1"));

        var property = new ConfigProperty();
        property.setCryptoMaterial(Map.of(
                "useSMCrypto", "true",
                "certPath", certPath,
                "caCert", certPath + "/sm_ca.crt",
                "sslCert", certPath + "/sm_sdk.crt",
                "sslKey", certPath + "/sm_sdk.key"));
        property.setNetwork(Map.of("peers", List.of(endpoint)));

        Client client = Client.build(groupId, new ConfigOption(property));
        CryptoKeyPair keyPair = new SM2KeyPair().generateKeyPair();
        AssembleTransactionProcessor processor = TransactionProcessorFactory.createAssembleTransactionProcessor(client, keyPair);

        // 国密链必须使用 GM 编译器产物（SM3 方法选择器）
        String abi = readResource("fisco/sm/EvidenceStore.abi");
        if (smoke) {
            String contractAddress = props.getProperty("edc.blockchain.evidence.contract-address");
            runSmoke(processor, keyPair, abi, contractAddress);
            return;
        }

        byte[] bin = Hex.decode(readResource("fisco/sm/EvidenceStore.bin"));
        var receipt = processor.deployAndGetReceipt(bin, abi, "");

        System.out.println("CONTRACT_ADDRESS=" + receipt.getContractAddress());
        System.out.println("TX_HASH=" + receipt.getTransactionHash());
        System.out.println("BLOCK_NUMBER=" + receipt.getBlockNumber());
        System.out.println("KEY_ADDRESS=" + keyPair.getAddress());
    }

    private static void runSmoke(AssembleTransactionProcessor processor, CryptoKeyPair keyPair,
                                 String abi, String contractAddress) {
        try {
            String hash = org.bouncycastle.util.encoders.Hex.toHexString(
                    java.util.Arrays.copyOf("smoke-test-hash".getBytes(StandardCharsets.UTF_8), 32));
            var storeResp = processor.sendTransactionAndGetResponse(contractAddress, abi, "store",
                    List.of(org.bouncycastle.util.encoders.Hex.decode(hash), "{\"smoke\":true}"));
            System.out.println("STORE code=" + storeResp.getReturnCode() + " msg=" + storeResp.getReturnMessage()
                    + " tx=" + (storeResp.getTransactionReceipt() == null ? "null" : storeResp.getTransactionReceipt().getTransactionHash())
                    + " status=" + (storeResp.getTransactionReceipt() == null ? "null" : storeResp.getTransactionReceipt().getStatus()));

            var existsResp = processor.sendCall(keyPair.getAddress(), contractAddress, abi, "existsEvidence",
                    List.of(org.bouncycastle.util.encoders.Hex.decode(hash)));
            System.out.println("EXISTS code=" + existsResp.getReturnCode() + " values=" + existsResp.getReturnObject());

            var getResp = processor.sendCall(keyPair.getAddress(), contractAddress, abi, "getEvidence",
                    List.of(org.bouncycastle.util.encoders.Hex.decode(hash)));
            System.out.println("GET code=" + getResp.getReturnCode() + " values=" + getResp.getReturnObject());

            var countResp = processor.sendCall(keyPair.getAddress(), contractAddress, abi, "count", List.of());
            System.out.println("COUNT code=" + countResp.getReturnCode() + " values=" + countResp.getReturnObject());
        } catch (Exception e) {
            System.out.println("SMOKE FAILED: " + e);
        }
    }

    private static String readResource(String path) throws Exception {
        try (var is = EvidenceContractDeployer.class.getClassLoader().getResourceAsStream(path)) {
            if (is == null) {
                throw new IllegalStateException("resource not found: " + path);
            }
            return new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))
                    .lines().collect(Collectors.joining("\n"));
        }
    }
}
