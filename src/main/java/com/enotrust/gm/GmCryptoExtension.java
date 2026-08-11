package com.enotrust.gm;

import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.eclipse.edc.jwt.spi.signer.JwsSignerProvider;
import org.eclipse.edc.keys.spi.PrivateKeyResolver;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.token.spi.TokenValidationService;

import java.security.Security;

/**
 * 国密密码学扩展：替换 EDC 默认的 JWT 签名/验证器，实现 SM2/SM3 全覆盖。
 * <p>
 * 装配后所有 JWT（EDR 令牌、DSP 消息签名等）均用 SM3withSM2 签名和验证。
 * 在 {@code initialize} 中注册 BouncyCastle security provider，使默认 PemParser
 * 的 JcaPEMKeyConverter 能解析 SM2 密钥（sm2p256v1 曲线）。
 * </p>
 */
public class GmCryptoExtension implements ServiceExtension {

    @Inject
    private PrivateKeyResolver privateKeyResolver;

    @Override
    public void initialize(ServiceExtensionContext context) {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    @Provider
    public JwsSignerProvider gmJwsSignerProvider() {
        return new GmJwsSignerProvider(privateKeyResolver);
    }

    @Provider
    public TokenValidationService gmTokenValidationService() {
        return new Sm2TokenValidationService();
    }
}
