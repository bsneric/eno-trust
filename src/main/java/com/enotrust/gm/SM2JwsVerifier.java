package com.enotrust.gm;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSVerifier;
import com.nimbusds.jose.jca.JCAContext;
import com.nimbusds.jose.util.Base64URL;

import java.security.PublicKey;
import java.security.Signature;
import java.util.Collections;
import java.util.Set;

/**
 * 基于国密 SM2 的 JWS 验证器，配合 {@link SM2JwsSigner} 使用。
 */
public class SM2JwsVerifier implements JWSVerifier {

    private final PublicKey publicKey;
    private final JCAContext context = new JCAContext();

    public SM2JwsVerifier(PublicKey publicKey) {
        this.publicKey = publicKey;
    }

    @Override
    public boolean verify(JWSHeader header, byte[] signingInput, Base64URL signature) throws JOSEException {
        try {
            var verifier = Signature.getInstance("SM3withSM2", "BC");
            verifier.initVerify(publicKey);
            verifier.update(signingInput);
            return verifier.verify(signature.decode());
        } catch (Exception e) {
            throw new JOSEException(e.getMessage(), e);
        }
    }

    @Override
    public Set<JWSAlgorithm> supportedJWSAlgorithms() {
        return Collections.singleton(SM2JwsSigner.SM2);
    }

    @Override
    public JCAContext getJCAContext() {
        return context;
    }
}
