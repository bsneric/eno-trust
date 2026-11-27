package com.enotrust.identity;

import com.enotrust.identity.service.ChallengeService;
import com.enotrust.identity.service.CredentialService;
import com.enotrust.identity.service.CredentialVerifier;
import com.enotrust.identity.store.ChallengeStore;
import com.enotrust.identity.store.CredentialStore;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

/**
 * 国标可信身份凭证扩展（身份国标 7.2 / 8.2 / 附录 B）。
 *
 * <p>与 cn-contract / cn-policy 并列，提供凭证公钥这一可信验签来源。
 * 凭证库进程内共享（静态单例），保证验签与吊销状态全局一致。</p>
 */
public class IdentityApiExtension implements ServiceExtension {

    private static final CredentialStore SHARED_CREDENTIALS = new CredentialStore();

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Identity Credential API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        CredentialService credentialService = new CredentialService(SHARED_CREDENTIALS);
        CredentialVerifier verifier = new CredentialVerifier();
        ChallengeService challengeService = new ChallengeService(
                new ChallengeStore(), credentialService, verifier);

        webService.registerResource(new IdentityApiController(
                credentialService, challengeService, verifier));

        context.getMonitor().info("IdentityApiExtension: 可信身份凭证接口已注册于 /api/identity；"
                + "凭证结构 X.509（CN=身份标识码）；根凭证列表=" + SHARED_CREDENTIALS.roots().size());
    }

    /** 供其它扩展取共享凭证服务（真验签来源）。 */
    public static CredentialStore sharedCredentialStore() {
        return SHARED_CREDENTIALS;
    }
}
