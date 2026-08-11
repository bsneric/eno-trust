package com.enotrust.gm;

import com.nimbusds.jose.JWSHeader;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.security.KeyPairGenerator;
import java.security.Security;

import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 国密最小验证：SM2 密钥签名/验签。
 */
class SM2JwtTest {

    @Test
    void sm2SignVerify() throws Exception {
        Security.addProvider(new BouncyCastleProvider());

        var kpg = KeyPairGenerator.getInstance("EC", "BC");
        kpg.initialize(ECNamedCurveTable.getParameterSpec("sm2p256v1"));
        var keyPair = kpg.generateKeyPair();

        var data = "test-signing-data".getBytes(StandardCharsets.UTF_8);
        var header = new JWSHeader(SM2JwsSigner.SM2);

        var signature = new SM2JwsSigner(keyPair.getPrivate()).sign(header, data);
        boolean valid = new SM2JwsVerifier(keyPair.getPublic()).verify(header, data, signature);

        assertTrue(valid, "SM2withSM3 签名验证应通过");
    }
}
