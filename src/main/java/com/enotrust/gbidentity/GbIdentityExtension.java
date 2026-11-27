package com.enotrust.gbidentity;

import com.enotrust.identity.IdentityApiExtension;
import com.enotrust.identity.service.CredentialService;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

/**
 * 身份国标 8.2 表 1 接口扩展：连接器注册、身份状态、提供方列表、区域证书与区域节点解析。
 *
 * <p>与 {@link IdentityApiExtension} 共用同一个 {@code CredentialStore}（静态共享），
 * 保证"注册时校验凭证指纹、注销时吊销凭证、查询状态"读的是同一份数据。</p>
 *
 * <p>区域相关配置项：</p>
 * <ul>
 *   <li>{@code edc.gb.identity.region.code}——本节点所属区域编码；为空则不提供区域证书/解析</li>
 *   <li>{@code edc.gb.identity.region.node}——区域节点地址</li>
 *   <li>{@code edc.gb.identity.region.cert.identity}——区域证书在凭证库中的身份标识</li>
 * </ul>
 */
public class GbIdentityExtension implements ServiceExtension {

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Identity Registry API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        CredentialService credentialService = new CredentialService(IdentityApiExtension.sharedCredentialStore());
        String regionCode = context.getSetting("edc.gb.identity.region.code", "");
        String regionNode = context.getSetting("edc.gb.identity.region.node", "");
        String regionCertIdentity = context.getSetting("edc.gb.identity.region.cert.identity", "");

        GbIdentityService service = new GbIdentityService(credentialService,
                ConnectorRegistryStore.shared(), regionCode, regionNode, regionCertIdentity);
        webService.registerResource(new GbIdentityApiController(service));

        // IAM-01 第 12 项：证书签名请求。CSR 由申请方本地生成，不需要 CA 在场；
        // 已有 certs/connector-csr.pem 就复用，没有则按配置决定是否生成。
        String csrConfig = context.getSetting("gb.connector.csr", "");
        boolean csrGen = "true".equalsIgnoreCase(context.getSetting("gb.connector.csr.generate", "false"));
        // 分实例落盘：provider 与 consumer 同目录启动时，写死路径会让两者共用同一份
        // CSR 和私钥，等于同一个身份。默认值保持向后兼容，双实例时显式分开。
        ConnectorCsr.shared().configurePaths(
                context.getSetting("gb.connector.csr.file", ""),
                context.getSetting("gb.connector.csr.keyFile", ""));
        if (!csrConfig.isBlank()) {
            ConnectorCsr.shared().useConfigured(csrConfig);
        } else {
            ConnectorCsr.shared().ensure(
                    context.getSetting("gb.connector.subject.id", ""),
                    // 主体名可能是中文占位值，而 properties 按 ISO-8859-1 读取会乱码；
                    // CSR 的 O 用厂商英文名，保证 DN 可被 CA 正确解析
                    context.getSetting("gb.connector.vendor.name", ""),
                    context.getSetting("gb.connector.address", ""),
                    csrGen);
        }

        context.getMonitor().info("GbIdentityExtension: 8.2 身份接口已注册（register/update/close + "
                + "providerList/status/regionCert/regionResolve）；区域="
                + (regionCode.isBlank() ? "未配置（区域证书与解析返回 12005）" : regionCode)
                + "；注册表条目=" + ConnectorRegistryStore.shared().size()
                + "；CSR=" + (ConnectorCsr.shared().present() ? "已就绪" : "缺失"));
    }
}
