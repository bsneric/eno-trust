package com.enotrust.gm;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.jca.JCAContext;
import com.nimbusds.jose.util.Base64URL;

import java.security.PrivateKey;
import java.security.Signature;
import java.util.Collections;
import java.util.Set;

import static com.nimbusds.jose.Requirement.REQUIRED;

/**
 * 基于国密 SM2 的 JWS 签名器。
 * <p>
 * EDC 的 {@code CryptoConverter.createSignerFor} 按 key.getAlgorithm() 分发（RS/EC/EdDSA），
 * SM2 私钥的 getAlgorithm() 返回 "EC" 会被当成 ECDSA 处理，但 SM2 签名算法是 SM3withSM2。
 * 本类用 BouncyCastle 实现 SM3withSM2 签名，弥补 Nimbus JOSE 对 SM2 的支持缺失。
 * </p>
 */
public class SM2JwsSigner implements JWSSigner {

    /** 自定义 JWS 算法标识（EDR/DSP 令牌 header 的 alg）。 */
    public static final JWSAlgorithm SM2 = new JWSAlgorithm("SM2", REQUIRED);

    private final PrivateKey privateKey;
    private final JCAContext context = new JCAContext();

    public SM2JwsSigner(PrivateKey privateKey) {
        this.privateKey = privateKey;
    }

    @Override
    public Base64URL sign(JWSHeader header, byte[] signingInput) throws JOSEException {
        try {
            var signature = Signature.getInstance("SM3withSM2", "BC");
            signature.initSign(privateKey);
            signature.update(signingInput);
            return Base64URL.encode(signature.sign());
        } catch (Exception e) {
            throw new JOSEException(e.getMessage(), e);
        }
    }

    @Override
    public Set<JWSAlgorithm> supportedJWSAlgorithms() {
        return Collections.singleton(SM2);
    }

    @Override
    public JCAContext getJCAContext() {
        return context;
    }
}
