package com.enotrust.blockchain.evidence;

/**
 * 一条待上链的证据。
 * 上链内容为 {@link #metaJson()}（确定性 JSON），链上哈希 = SM3(metaJson)。
 *
 * @param eventType      事件类型（如 TRANSFER_COMPLETED / CONTRACT_AGREED）
 * @param subjectId      主体 ID（传输流程 ID / 合约协商 ID）
 * @param counterPartyId 对端参与方 ID
 * @param timestamp      事件时间戳（毫秒）
 * @param detailsJson    事件详情 JSON（资产 ID、合约 ID、状态等，由监听器构造）
 */
public record EvidenceRecord(
        String eventType,
        String subjectId,
        String counterPartyId,
        long timestamp,
        String detailsJson) {

    /**
     * 确定性元数据 JSON（作为链上存证内容）。
     */
    public String metaJson() {
        return "{\"eventType\":\"" + escape(eventType)
                + "\",\"subjectId\":\"" + escape(subjectId)
                + "\",\"counterPartyId\":\"" + escape(counterPartyId)
                + "\",\"timestamp\":" + timestamp
                + ",\"details\":" + (detailsJson == null || detailsJson.isBlank() ? "{}" : detailsJson) + "}";
    }

    /**
     * 证据哈希 = SM3(metaJson)，与链上存储的 bytes32 一致。
     */
    public String sm3Hash() {
        return Sm3.hash(metaJson());
    }

    private static String escape(String value) {
        if (value == null) {
            return "";
        }
        return value.replace("\\", "\\\\").replace("\"", "\\\"");
    }
}
