package com.enotrust.transfercn;

import java.util.LinkedHashMap;
import java.util.Map;

/** 数据传输协商会话（附录 B.7/B.8）。 */
public final class TransferSession {

    private final String sequenceNum;
    private final String productId;
    private final String ctrlInstructionId;
    private final String targetConnectorId;
    private final String issuerConnectorId;
    private final String transferMode;
    private final String receiveAddr;
    private final String transferProtocolType;
    private final String transferReceiveAddrUrl;
    private final long createdAt;

    public TransferSession(String sequenceNum, String productId, String ctrlInstructionId,
                           String targetConnectorId, String issuerConnectorId, String transferMode,
                           String receiveAddr, String transferProtocolType,
                           String transferReceiveAddrUrl, long createdAt) {
        this.sequenceNum = sequenceNum;
        this.productId = productId;
        this.ctrlInstructionId = ctrlInstructionId;
        this.targetConnectorId = targetConnectorId;
        this.issuerConnectorId = issuerConnectorId;
        this.transferMode = transferMode;
        this.receiveAddr = receiveAddr;
        this.transferProtocolType = transferProtocolType;
        this.transferReceiveAddrUrl = transferReceiveAddrUrl;
        this.createdAt = createdAt;
    }

    public String sequenceNum() { return sequenceNum; }
    public String productId() { return productId; }
    public String ctrlInstructionId() { return ctrlInstructionId; }
    public String targetConnectorId() { return targetConnectorId; }
    public String issuerConnectorId() { return issuerConnectorId; }
    public String transferMode() { return transferMode; }
    public String receiveAddr() { return receiveAddr; }
    public String transferProtocolType() { return transferProtocolType; }
    public String transferReceiveAddrUrl() { return transferReceiveAddrUrl; }
    public long createdAt() { return createdAt; }

    public Map<String, Object> toMap(String connectorId) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("connectorId", connectorId);
        m.put("productId", productId);
        m.put("transferMode", transferMode);
        return m;
    }
}
