package com.enotrust.gbidentity;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 接入连接器注册记录（身份国标 8.2 表 1：connectorRegistry / connectorUpdate / connectorClose）。
 *
 * <p>字段只保留国标语义里必要的几项：身份标识码、名称、接入地址、区域编码、凭证指纹、能力清单。
 * 地址必须是 https——这是 IAM-02 在运行时被强制执行的落点，不是只写在 schema 里的 pattern。</p>
 *
 * <p>状态只有 ACTIVE / CLOSED 两态。注销（7.2.2）后记录保留、状态置 CLOSED，
 * 并联动吊销该身份的本批凭证——不是删记录假装没发生过。</p>
 */
public final class ConnectorRegistration {

    public static final String ACTIVE = "ACTIVE";
    public static final String CLOSED = "CLOSED";

    private final String connectorId;
    private volatile String name;
    private volatile String endpoint;
    private volatile String regionCode;
    private final String credentialFingerprint;
    private final List<String> capabilities;
    private final long registeredAt;

    private volatile long updatedAt;
    private volatile String status;
    private volatile String closeReason;

    public ConnectorRegistration(String connectorId, String name, String endpoint, String regionCode,
                                 String credentialFingerprint, List<String> capabilities) {
        long now = System.currentTimeMillis();
        this.connectorId = connectorId;
        this.name = name;
        this.endpoint = endpoint;
        this.regionCode = regionCode;
        this.credentialFingerprint = credentialFingerprint;
        this.capabilities = capabilities == null ? new ArrayList<>() : new ArrayList<>(capabilities);
        this.registeredAt = now;
        this.updatedAt = now;
        this.status = ACTIVE;
    }

    public String connectorId() { return connectorId; }
    public String name() { return name; }
    public String endpoint() { return endpoint; }
    public String regionCode() { return regionCode; }
    public String credentialFingerprint() { return credentialFingerprint; }
    public List<String> capabilities() { return new ArrayList<>(capabilities); }
    public long registeredAt() { return registeredAt; }
    public long updatedAt() { return updatedAt; }
    public String status() { return status; }
    public String closeReason() { return closeReason; }

    void touch(String name, String endpoint, String regionCode, List<String> capabilities) {
        if (name != null && !name.isBlank()) this.name = name;
        if (endpoint != null && !endpoint.isBlank()) this.endpoint = endpoint;
        if (regionCode != null && !regionCode.isBlank()) this.regionCode = regionCode;
        if (capabilities != null) {
            this.capabilities.clear();
            this.capabilities.addAll(capabilities);
        }
        this.updatedAt = System.currentTimeMillis();
    }

    void close(String reason) {
        this.status = CLOSED;
        this.closeReason = reason;
        this.updatedAt = System.currentTimeMillis();
    }

    public Map<String, Object> toData() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("connectorId", connectorId);
        m.put("name", name);
        m.put("endpoint", endpoint);
        m.put("regionCode", regionCode == null ? "" : regionCode);
        m.put("credentialFingerprint", credentialFingerprint == null ? "" : credentialFingerprint);
        m.put("capabilities", capabilities());
        m.put("status", status);
        m.put("registeredAt", registeredAt);
        m.put("updatedAt", updatedAt);
        if (closeReason != null) {
            m.put("closeReason", closeReason);
        }
        return m;
    }
}
