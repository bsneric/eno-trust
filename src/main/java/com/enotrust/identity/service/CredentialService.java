package com.enotrust.identity.service;

import com.enotrust.identity.model.CredentialStatus;
import com.enotrust.identity.model.IdentityCredential;
import com.enotrust.identity.store.CredentialStore;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.SubjectPublicKeyInfo;
import org.bouncycastle.cert.X509CertificateHolder;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.jcajce.JcaPEMWriter;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;

import java.io.StringWriter;
import java.math.BigInteger;
import java.security.KeyPair;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Date;

/**
 * 可信身份凭证服务（身份国标 附录 B / 7.2.1 / 7.2.2）。
 *
 * <p>凭证就是标准 X.509，subject CN 项放身份标识码。导入时解析并校验，
 * 自签仅用于本地闭环演示（来源标 LOCAL_SELF_SIGNED，不伪装成设施签发）。</p>
 */
public class CredentialService {

    private final CredentialStore store;

    public CredentialService(CredentialStore store) {
        this.store = store;
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    /** 导入外部凭证（重要功能设施签发）。 */
    public IdentityCredential importCredential(String pem, String identityId) {
        IdentityCredential c = IdentityCredential.fromPem(pem, identityId,
                IdentityCredential.Source.IMPORTED);
        if (c.status() == CredentialStatus.ACTIVE && !c.validAt(new Date())) {
            c.markExpired();
        }
        return store.put(c);
    }

    /** 导入根凭证（信任锚），用于验证其他凭证的签发链。 */
    public IdentityCredential importRoot(String pem, String identityId) {
        IdentityCredential root = IdentityCredential.fromPem(pem, identityId,
                IdentityCredential.Source.IMPORTED);
        store.addRoot(root);
        return root;
    }

    /** 本地生成自签 SM2 凭证——闭环演示用，CN = identityId。 */
    public IdentityCredential selfSign(String identityId, KeyPair keyPair, int validityDays) {
        try {
            X500Name subject = new X500Name("CN=" + identityId);
            BigInteger serial = new BigInteger(64, new SecureRandom());
            Date notBefore = new Date(System.currentTimeMillis() - 60_000L);
            Date notAfter = new Date(System.currentTimeMillis() + validityDays * 86_400_000L);
            SubjectPublicKeyInfo spki = SubjectPublicKeyInfo.getInstance(keyPair.getPublic().getEncoded());

            var builder = new JcaX509v3CertificateBuilder(
                    subject, serial, notBefore, notAfter, subject, keyPair.getPublic());
            var signer = new JcaContentSignerBuilder("SM3withSM2")
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                    .build(keyPair.getPrivate());
            X509CertificateHolder holder = builder.build(signer);
            var cert = new JcaX509CertificateConverter()
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME).getCertificate(holder);

            StringWriter sw = new StringWriter();
            try (JcaPEMWriter w = new JcaPEMWriter(sw)) {
                w.writeObject(cert);
            }
            IdentityCredential credential = IdentityCredential.fromPem(
                    sw.toString(), identityId, IdentityCredential.Source.LOCAL_SELF_SIGNED);
            return store.put(credential);
        } catch (Exception e) {
            throw new IllegalStateException("SM2 自签凭证生成失败: " + e.getMessage(), e);
        }
    }

    /**
     * 校验凭证有效性（7.2.3.1 c / 7.2.3.2 d）：
     * 状态 ACTIVE + 在有效期内 + 签发者在根凭证列表（自签凭证看自身）。
     */
    public ValidationResult validate(String identityId) {
        IdentityCredential c = store.get(identityId);
        if (c == null) {
            return new ValidationResult(false, "凭证不存在: " + identityId);
        }
        if (c.status() != CredentialStatus.ACTIVE) {
            return new ValidationResult(false, "凭证状态为 " + c.status().label()
                    + (c.revocationReason() == null ? "" : "（" + c.revocationReason() + "）"));
        }
        if (!c.validAt(new Date())) {
            c.markExpired();
            return new ValidationResult(false, "凭证已过期");
        }
        // 签发链：根列表为空时无法核验——标待举证，不假装通过。
        if (store.roots().isEmpty()) {
            return new ValidationResult(false,
                    "根凭证列表为空，签发链无法核验（待举证：需导入可信身份凭证提供商根凭证）");
        }
        boolean issuerKnown = store.roots().stream()
                .anyMatch(r -> r.subject().equals(c.issuer()) || r.sha256Fingerprint().equals(c.sha256Fingerprint()));
        if (!issuerKnown) {
            return new ValidationResult(false, "签发者不在根凭证列表: " + c.issuer());
        }
        return new ValidationResult(true, "凭证有效，签发链可核验");
    }

    public IdentityCredential revoke(String identityId, String reason) {
        IdentityCredential c = store.get(identityId);
        if (c == null) {
            return null;
        }
        c.revoke(reason);
        return c;
    }

    public CredentialStore store() {
        return store;
    }

    /** 从凭证取公钥——cn-contract / cn-policy 真验签的来源。 */
    public PublicKey publicKeyOf(String identityId) {
        IdentityCredential c = store.get(identityId);
        if (c == null) {
            return null;
        }
        if (c.status() != CredentialStatus.ACTIVE || !c.validAt(new Date())) {
            return null;
        }
        return c.publicKey();
    }

    public record ValidationResult(boolean valid, String detail) {
    }
}
