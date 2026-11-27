package com.enotrust.contract;

import com.enotrust.blockchain.evidence.EvidenceService;
import com.enotrust.identity.IdentityApiExtension;
import com.enotrust.contract.service.ContractService;
import com.enotrust.contract.service.ContractSignatureService;
import com.enotrust.contract.store.ContractStore;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

/**
 * 国标数字合约扩展：注册 6 个合约接口（数字合约技术要求 附录 B）。
 *
 * <p>存证服务是可选的：BlockchainEvidenceExtension 仅在
 * {@code edc.blockchain.evidence.enabled=true} 时注册 EvidenceService。
 * 这里用 {@code context.getService()} 手动取，未注册时降级为"备案只算 SM3 摘要、标注未上链"，
 * 不用 @Inject（required 默认 true，会在存证未启用时导致启动失败）。</p>
 *
 * <p>配置项：</p>
 * <ul>
 *   <li>{@code edc.contract.signature.strict}（默认 false）——SM2 密码学严格验签开关</li>
 *   <li>{@code edc.contract.platform.url}（预留）——真实平台模板/备案地址</li>
 * </ul>
 */
public class ContractApiExtension implements ServiceExtension {

    public static final String SETTING_STRICT_SIGNATURE = "edc.contract.signature.strict";
    public static final String SETTING_PLATFORM_URL = "edc.contract.platform.url";

    @Inject
    private WebService webService;

    @Inject
    private Vault vault;

    @Override
    public void initialize(ServiceExtensionContext context) {
        boolean strict = context.getSetting(SETTING_STRICT_SIGNATURE, false);
        String platformUrl = context.getSetting(SETTING_PLATFORM_URL, null);

        ContractSignatureService signatureService = new ContractSignatureService(
                vault, context.getMonitor(), strict, IdentityApiExtension.sharedCredentialStore());
        // EDC 0.18.0 的 getService() 在服务未注册时抛 EdcException（不是返回 null），
        // BlockchainEvidenceExtension 未启用时 EvidenceService 不存在，必须捕获降级。
        EvidenceService evidenceService = null;
        try {
            evidenceService = context.getService(EvidenceService.class);
        } catch (Exception e) {
            context.getMonitor().info("ContractApiExtension: EvidenceService 未注册，备案将降级为本地 SM3 摘要。");
        }
        ContractService contractService = new ContractService(
                ContractStore.shared(), signatureService, evidenceService);

        webService.registerResource(new ContractApiController(contractService));

        context.getMonitor().info("ContractApiExtension: 国标数字合约 6 接口已注册于 /api；"
                + "SM2 严格验签=" + strict + "；链存证=" + (evidenceService != null ? "已启用" : "未启用（降级）")
                + "；平台地址=" + (platformUrl == null ? "本地 mock" : platformUrl));
    }
}
