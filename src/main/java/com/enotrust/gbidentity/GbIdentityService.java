package com.enotrust.gbidentity;

import com.enotrust.gbapi.GbAuthService;
import com.enotrust.gbapi.GbReturnCode;
import com.enotrust.identity.model.IdentityCredential;
import com.enotrust.identity.service.CredentialService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 身份国标 8.2 表 1 接口的服务实现（注册 / 更新 / 注销 / 状态 / 提供方列表 / 区域证书 / 区域节点解析）。
 *
 * <p><b>哪些是真的、哪些只是配置位</b>：</p>
 * <ul>
 *   <li>真实现：注册表增改注销、https 强制、注销联动吊销凭证、状态聚合（凭证 + 注册 + 信任锚 + 认证等级）</li>
 *   <li>配置驱动：区域证书与区域节点解析——区域节点地址与证书标识从 properties 读，
 *       没配就明确返回 12005"区域节点未接入"，不返回假数据充数</li>
 * </ul>
 *
 * <p>诚实边界：注册表是进程内单例，不对接底座注册中心；跨连接器互认仍需真实重要功能设施。</p>
 */
public final class GbIdentityService {

    /** 结果封装：code 为五位国标返回码，data 为业务数据。 */
    public record Result(String code, String message, Map<String, Object> data) {
        public boolean ok() {
            return GbReturnCode.isSuccess(code);
        }

        static Result ok(Map<String, Object> data) {
            return new Result(GbReturnCode.SUCCESS, GbReturnCode.message(GbReturnCode.SUCCESS), data);
        }

        static Result fail(String code, String detail) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("reason", detail);
            d.put("category", GbReturnCode.category(code));
            return new Result(code, detail == null ? GbReturnCode.message(code) : detail, d);
        }

        static Result fail(String code, String detail, Map<String, Object> extra) {
            Map<String, Object> d = new LinkedHashMap<>(extra);
            d.put("reason", detail);
            d.put("category", GbReturnCode.category(code));
            return new Result(code, detail, d);
        }
    }

    private static final int ID_MAX = 32;

    private final CredentialService credentials;
    private final ConnectorRegistryStore registry;
    private final String regionCode;
    private final String regionNode;
    private final String regionCertIdentity;

    public GbIdentityService(CredentialService credentials, ConnectorRegistryStore registry,
                             String regionCode, String regionNode, String regionCertIdentity) {
        this.credentials = credentials;
        this.registry = registry;
        this.regionCode = regionCode == null ? "" : regionCode.trim();
        this.regionNode = regionNode == null ? "" : regionNode.trim();
        this.regionCertIdentity = regionCertIdentity == null ? "" : regionCertIdentity.trim();
    }

    // ── connectorRegistry ──────────────────────────────────────────────

    public Result register(String connectorId, String name, String endpoint, String reqRegionCode,
                           String fingerprint, List<String> capabilities) {
        Result invalid = validateIdentityInput(connectorId, endpoint, name);
        if (invalid != null) {
            return invalid;
        }
        if (registry.contains(connectorId)) {
            return Result.fail(GbReturnCode.UNKNOWN,
                    "连接器已注册，改用 connectorUpdate：" + connectorId,
                    Map.of("connectorId", connectorId));
        }
        if (fingerprint != null && !fingerprint.isBlank() && !credentialKnown(fingerprint)) {
            return Result.fail(GbReturnCode.CERT_INVALID,
                    "凭证指纹未在本连接器凭证库中，注册被拒（先导入 X.509 凭证）: " + fingerprint);
        }
        ConnectorRegistration r = registry.put(new ConnectorRegistration(
                connectorId, name, endpoint, reqRegionCode, fingerprint, capabilities));
        Map<String, Object> data = r.toData();
        data.put("registrySize", registry.size());
        data.put("note", "注册入本地注册表；同步至底座注册中心待举证（需真实重要功能设施）");
        auditIdentity("IDENTITY_REGISTER", connectorId, "SUCCESS", data);
        return Result.ok(data);
    }

    public Result update(String connectorId, String name, String endpoint, String reqRegionCode,
                         List<String> capabilities) {
        if (isBlank(connectorId)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY, "必填参数为空: connectorId");
        }
        ConnectorRegistration r = registry.get(connectorId);
        if (r == null) {
            return Result.fail(GbReturnCode.UNKNOWN, "连接器未注册，无法更新：" + connectorId);
        }
        if (!ConnectorRegistration.ACTIVE.equals(r.status())) {
            return Result.fail(GbReturnCode.UNKNOWN,
                    "连接器已注销，不可更新：" + connectorId + "（状态 " + r.status() + "）");
        }
        if (endpoint != null && !endpoint.isBlank() && !endpoint.startsWith("https://")) {
            return Result.fail(GbReturnCode.FORMAT_ERROR,
                    "接入地址必须为 https（IAM-02）：" + endpoint);
        }
        r.touch(name, endpoint, reqRegionCode, capabilities);
        Map<String, Object> data = r.toData();
        data.put("note", "更新已生效；底座侧注册中心同步待举证");
        auditIdentity("IDENTITY_UPDATE", connectorId, "SUCCESS", data);
        return Result.ok(data);
    }

    public Result close(String connectorId, String reason) {
        if (isBlank(connectorId)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY, "必填参数为空: connectorId");
        }
        ConnectorRegistration r = registry.get(connectorId);
        if (r == null) {
            return Result.fail(GbReturnCode.UNKNOWN, "连接器未注册，无法注销：" + connectorId);
        }
        String why = isBlank(reason) ? "调用方注销" : reason;
        r.close(why);

        // 7.2.2：注销后凭证吊销，状态标已注销
        IdentityCredential c = credentials.revoke(connectorId, "连接器注销：" + why);
        boolean revoked = c != null;

        // 授权码同样失效：否则已签发的 connectorProof 还能继续取数
        int tickets = GbAuthService.shared().revokeIdentity(connectorId);

        Map<String, Object> data = r.toData();
        data.put("credentialRevoked", revoked);
        data.put("authTicketsRevoked", tickets);
        data.put("note", revoked
                ? "注册记录置 CLOSED，本地凭证已吊销，其授权码全部失效；失效身份库同步待举证"
                : "注册记录置 CLOSED，授权码已失效；该身份在本连接器无本地凭证，未发生凭证吊销");
        auditIdentity("IDENTITY_CLOSE", connectorId, "SUCCESS", data);
        return Result.ok(data);
    }

    /** 身份变更入操作日志（IAM-09 d：身份变更/凭证签发吊销）。 */
    private void auditIdentity(String event, String connectorId, String result,
                               Map<String, Object> detail) {
        if (!com.enotrust.gbaudit.GbAuditLog.shared().enabled()) {
            return;
        }
        Map<String, Object> d = detail == null ? new LinkedHashMap<>() : new LinkedHashMap<>(detail);
        d.put("connectorId", connectorId);
        com.enotrust.gbaudit.GbAuditLog.shared().record(
                com.enotrust.gbaudit.AuditCategory.OPERATION, event,
                com.enotrust.gbaudit.AuditContext.of(connectorId), result, d);
    }

    // ── GetIdentityProviderList ───────────────────────────────────────

    public Result providers() {
        List<Map<String, Object>> list = new ArrayList<>();
        for (IdentityCredential root : credentials.store().roots()) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("identityId", root.identityId());
            m.put("subject", root.subject());
            m.put("issuer", root.issuer());
            m.put("serialNumber", root.serialNumber());
            m.put("fingerprint", root.sha256Fingerprint());
            m.put("notBefore", root.notBefore());
            m.put("notAfter", root.notAfter());
            m.put("status", root.status().label());
            m.put("source", root.source().label());
            m.put("trustAnchor", true);
            list.add(m);
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("total", list.size());
        data.put("providers", list);
        data.put("note", list.isEmpty()
                ? "本地信任锚为空：尚未导入任何根凭证，双向认证无法建立"
                : "本地根凭证缓存；未与底座 GetIdentityProviderList 服务同步（待举证）");
        return Result.ok(data);
    }

    // ── getIdentityStatus ─────────────────────────────────────────────

    public Result status(String identityId) {
        if (isBlank(identityId)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY, "必填参数为空: identityId");
        }
        IdentityCredential c = credentials.store().get(identityId);
        ConnectorRegistration r = registry.get(identityId);
        if (c == null && r == null) {
            return Result.fail(GbReturnCode.UNKNOWN, "身份未知：既无凭证也无注册记录 " + identityId,
                    Map.of("identityId", identityId));
        }
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("identityId", identityId);
        data.put("credentialStatus", c == null ? "ABSENT" : c.status().label());
        data.put("credentialSource", c == null ? "" : c.source().label());
        data.put("notAfter", c == null ? "" : c.notAfter());
        data.put("registryStatus", r == null ? "UNREGISTERED" : r.status());
        data.put("endpoint", r == null ? "" : r.endpoint());
        data.put("regionCode", r == null ? "" : (r.regionCode() == null ? "" : r.regionCode()));
        data.put("trustAnchor", c != null && credentials.store().roots().stream()
                .anyMatch(root -> root.sha256Fingerprint().equals(c.sha256Fingerprint())));
        data.put("minAuthLevel", GbAuthService.shared().minLevel());

        String verdict;
        if (c == null) {
            verdict = "CLOSED_OR_UNKNOWN_CREDENTIAL";
        } else if (!"ACTIVE".equals(c.status().label())) {
            verdict = c.status().label();
        } else if (r != null && !ConnectorRegistration.ACTIVE.equals(r.status())) {
            verdict = "CONNECTOR_CLOSED";
        } else {
            verdict = "ACTIVE";
        }
        data.put("identityStatus", verdict);
        data.put("note", "状态由本连接器凭证库 + 注册表聚合；失效身份库比对待举证");
        return Result.ok(data);
    }

    // ── getRegionCert ─────────────────────────────────────────────────

    public Result regionCert(String reqRegionCode) {
        if (regionCode.isBlank()) {
            return Result.fail(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "区域节点未接入：edc.gb.identity.region.code 未配置，无区域证书可提供");
        }
        if (!isBlank(reqRegionCode) && !reqRegionCode.equals(regionCode)) {
            return Result.fail(GbReturnCode.UNKNOWN,
                    "区域编码不匹配：请求 " + reqRegionCode + "，本节点属于 " + regionCode);
        }
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("regionCode", regionCode);
        if (regionCertIdentity.isBlank()) {
            return Result.fail(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "区域节点已配置但区域证书未导入：edc.gb.identity.region.cert.identity 为空", base);
        }
        IdentityCredential c = credentials.store().get(regionCertIdentity);
        if (c == null) {
            return Result.fail(GbReturnCode.CERT_INVALID,
                    "区域证书标识 " + regionCertIdentity + " 在凭证库中不存在", base);
        }
        base.put("certIdentity", c.identityId());
        base.put("subject", c.subject());
        base.put("issuer", c.issuer());
        base.put("fingerprint", c.sha256Fingerprint());
        base.put("notBefore", c.notBefore());
        base.put("notAfter", c.notAfter());
        base.put("status", c.status().label());
        base.put("certPem", c.pem());
        base.put("note", "区域证书取自本地凭证库；由真实区域节点签发的能力待举证");
        return Result.ok(base);
    }

    // ── regionNodeResolution ──────────────────────────────────────────

    public Result resolveRegion(String reqRegionCode, String identityId) {
        String target = !isBlank(reqRegionCode) ? reqRegionCode : regionCode;
        if (isBlank(target)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY,
                    "必填参数为空: regionCode（且未配置默认区域 edc.gb.identity.region.code）");
        }
        Map<String, Object> base = new LinkedHashMap<>();
        base.put("regionCode", target);
        if (!isBlank(identityId)) {
            base.put("identityId", identityId);
        }
        if (regionNode.isBlank()) {
            return Result.fail(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "区域节点地址未配置：edc.gb.identity.region.node 为空，无法解析 " + target, base);
        }
        if (!regionCode.isBlank() && !target.equals(regionCode)) {
            return Result.fail(GbReturnCode.UNKNOWN,
                    "跨区域解析未接入：本节点属于 " + regionCode + "，请求 " + target
                            + "（跨区域路由需底座区域节点）", base);
        }
        base.put("node", regionNode);
        base.put("resolution", "LOCAL_CONFIG");
        base.put("note", "解析结果来自本地配置，非区域节点实时查询");
        if (!isBlank(identityId)) {
            IdentityCredential c = credentials.store().get(identityId);
            base.put("identityResolved", c != null);
            if (c != null) {
                base.put("identityFingerprint", c.sha256Fingerprint());
            }
        }
        return Result.ok(base);
    }

    // ── helpers ───────────────────────────────────────────────────────

    private Result validateIdentityInput(String connectorId, String endpoint, String name) {
        if (isBlank(connectorId)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY, "必填参数为空: connectorId");
        }
        if (connectorId.length() > ID_MAX) {
            return Result.fail(GbReturnCode.LENGTH_EXCEEDED,
                    "connectorId 长度 " + connectorId.length() + " 超出 " + ID_MAX + " 位（与请求头字段一致）");
        }
        if (isBlank(endpoint)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY, "必填参数为空: endpoint");
        }
        if (!endpoint.startsWith("https://")) {
            return Result.fail(GbReturnCode.FORMAT_ERROR,
                    "接入地址必须为 https（IAM-02，A.7/A.8）：" + endpoint);
        }
        if (isBlank(name)) {
            return Result.fail(GbReturnCode.REQUIRED_EMPTY, "必填参数为空: name");
        }
        return null;
    }

    private boolean credentialKnown(String fingerprint) {
        return credentials.store().all().stream()
                .anyMatch(c -> fingerprint.equalsIgnoreCase(c.sha256Fingerprint()));
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
