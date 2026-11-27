package com.enotrust.contract.store;

import com.enotrust.contract.model.GbContract;

import java.util.Collection;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 国标合约内存存储。持久化留到 M3 阶段接 H2/PostgreSQL（与 EDC 存储分层一致）。
 */
public class ContractStore {

    /** 进程内共享实例：合约模块与使用控制模块必须看到同一份状态，异常中止才能真联动。 */
    private static final ContractStore SHARED = new ContractStore();

    public static ContractStore shared() {
        return SHARED;
    }

    private final Map<String, GbContract> contracts = new ConcurrentHashMap<>();

    public GbContract put(GbContract contract) {
        contracts.put(contract.getContractId(), contract);
        return contract;
    }

    public GbContract get(String contractId) {
        return contracts.get(contractId);
    }

    public boolean contains(String contractId) {
        return contracts.containsKey(contractId);
    }

    public Collection<GbContract> all() {
        return contracts.values();
    }
}
