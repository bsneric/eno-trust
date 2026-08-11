package com.enotrust.gm;

import com.nimbusds.jose.JWSSigner;
import org.eclipse.edc.jwt.spi.signer.JwsSignerProvider;
import org.eclipse.edc.keys.spi.PrivateKeyResolver;
import org.eclipse.edc.spi.result.Result;

/**
 * 国密 JWS 签名器提供者：替换 EDC 默认的 {@code DefaultJwsSignerProvider}。
 * <p>
 * 默认实现用 {@code CryptoConverter.createSignerFor} 按 key.getAlgorithm() 分发，
 * SM2 私钥会被当成 EC 用 ECDSA 签名（算法不对）。本类从 {@link PrivateKeyResolver}
 * 解析 SM2 私钥后返回 {@link SM2JwsSigner}，实现 SM3withSM2 签名。
 * </p>
 */
public class GmJwsSignerProvider implements JwsSignerProvider {

    private final PrivateKeyResolver privateKeyResolver;

    public GmJwsSignerProvider(PrivateKeyResolver privateKeyResolver) {
        this.privateKeyResolver = privateKeyResolver;
    }

    @Override
    public Result<JWSSigner> createJwsSigner(String privateKeyId) {
        return privateKeyResolver.resolvePrivateKey(privateKeyId)
                .map(SM2JwsSigner::new);
    }

    @Override
    public Result<JWSSigner> createJwsSigner(String participantContextId, String privateKeyId) {
        return privateKeyResolver.resolvePrivateKey(participantContextId, privateKeyId)
                .map(SM2JwsSigner::new);
    }
}
