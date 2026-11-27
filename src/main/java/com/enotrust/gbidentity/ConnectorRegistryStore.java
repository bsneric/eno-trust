package com.enotrust.gbidentity;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 接入连接器注册表（身份国标 8.2 表 1 的本地存储实现）。
 *
 * <p>与 cn-contract / cn-policy 的 Store 一样用进程内单例，避免出现
 * "注册写一个实例、查询读另一个实例"的假联动。真实部署应替换为底座注册中心，
 * 这一项在报告里标待举证。</p>
 */
public final class ConnectorRegistryStore {

    private final Map<String, ConnectorRegistration> registry = new ConcurrentHashMap<>();

    private ConnectorRegistryStore() {
    }

    public static ConnectorRegistryStore shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final ConnectorRegistryStore INSTANCE = new ConnectorRegistryStore();
    }

    public ConnectorRegistration put(ConnectorRegistration registration) {
        registry.put(registration.connectorId(), registration);
        return registration;
    }

    public ConnectorRegistration get(String connectorId) {
        return connectorId == null ? null : registry.get(connectorId);
    }

    public boolean contains(String connectorId) {
        return connectorId != null && registry.containsKey(connectorId);
    }

    public List<ConnectorRegistration> all() {
        return new ArrayList<>(registry.values());
    }

    public int size() {
        return registry.size();
    }

    /** 按凭证指纹反查连接器——注销凭证时联动关闭注册记录。 */
    public Collection<ConnectorRegistration> byFingerprint(String fingerprint) {
        if (fingerprint == null || fingerprint.isBlank()) {
            return List.of();
        }
        return registry.values().stream()
                .filter(r -> fingerprint.equalsIgnoreCase(r.credentialFingerprint()))
                .toList();
    }
}
