package com.enotrust.gm;

import com.nimbusds.jose.JWSHeader;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.eclipse.edc.keys.spi.PrivateKeyResolver;
import org.eclipse.edc.spi.result.Result;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.Security;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 国密最小验证：GmJwsSignerProvider 从 PrivateKeyResolver 解析 SM2 私钥并创建签名器。
 */
class GmJwsSignerProviderTest {

    @Test
    void createsSm2Signer() throws Exception {
        Security.addProvider(new BouncyCastleProvider());

        var kpg = KeyPairGenerator.getInstance("EC", "BC");
        kpg.initialize(ECNamedCurveTable.getParameterSpec("sm2p256v1"));
        var keyPair = kpg.generateKeyPair();

        PrivateKeyResolver resolver = new PrivateKeyResolver() {
            @Override
            public Result<PrivateKey> resolvePrivateKey(String id) {
                return Result.success(keyPair.getPrivate());
            }

            @Override
            public Result<PrivateKey> resolvePrivateKey(String participantContextId, String id) {
                return Result.success(keyPair.getPrivate());
            }
        };

        var provider = new GmJwsSignerProvider(resolver);
        var signerResult = provider.createJwsSigner("sm2-key");

        assertTrue(signerResult.succeeded());
        assertTrue(signerResult.getContent() instanceof SM2JwsSigner, "应返回 SM2JwsSigner");

        var data = "test".getBytes(StandardCharsets.UTF_8);
        var header = new JWSHeader(SM2JwsSigner.SM2);
        var signature = signerResult.getContent().sign(header, data);
        assertTrue(new SM2JwsVerifier(keyPair.getPublic()).verify(header, data, signature), "SM2 签名验证应通过");
    }
}
