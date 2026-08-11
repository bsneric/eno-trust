package com.enotrust.blockchain.evidence;

/**
 * 链上证据查询结果。
 *
 * @param hash        证据哈希（SM3 十六进制）
 * @param meta        链上存储的元数据 JSON
 * @param submitter   提交者链上地址
 * @param timestamp   上链时间（秒）
 * @param blockNumber 上链区块号
 * @param txHash      存证交易哈希（store 时返回；查询时可能为空）
 */
public record EvidenceResult(
        String hash,
        String meta,
        String submitter,
        long timestamp,
        long blockNumber,
        String txHash) {
}
