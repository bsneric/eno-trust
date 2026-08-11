package com.enotrust.blockchain.evidence;

/**
 * 区块链存证服务抽象：屏蔽底层链差异（当前 FISCO BCOS 国密，后续可换 BSN 链等）。
 */
public interface EvidenceService {

    /**
     * 存证并返回链上结果（含交易哈希）。
     */
    EvidenceResult store(EvidenceRecord record);

    /**
     * 按哈希查询链上证据；不存在返回 {@code null}。
     */
    EvidenceResult get(String hash);

    /**
     * 某哈希是否已上链。
     */
    boolean exists(String hash);

    /**
     * 链上已存证条目数（演示/监控用）。
     */
    long count();
}
