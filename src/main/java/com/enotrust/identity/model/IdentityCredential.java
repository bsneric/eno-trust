package com.enotrust.identity.model;

import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.util.encoders.Hex;
import org.bouncycastle.asn1.x500.RDN;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x500.style.BCStyle;

import java.io.StringReader;
import java.security.PublicKey;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.util.Date;

/**
 * 可信身份凭证记录（身份国标 附录 B 表 B.1/B.2）。
 *
 * <p>国标凭证结构就是标准 X.509 三段式：tbsCertificate / signatureAlgorithm /
 * signatureValue，其中 subject 的 CN 项放身份标识码。这里直接用 BouncyCastle
 * 解析 X.509，不另造私有格式——这样和真实重要功能设施签发的凭证天然兼容。</p>
 */
public class IdentityCredential {

    /** 凭证来源。本地自签只用于闭环演示，不伪装成重要功能设施签发。 */
    public enum Source {
        LOCAL_SELF_SIGNED("本地自签（演示）"),
        IMPORTED("外部导入");

        private final String label;

        Source(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final String identityId;
    private final String pem;
    private final String subject;
    private final String issuer;
    private final String serialNumber;
    private final String signatureAlgorithm;
    private final String notBefore;
    private final String notAfter;
    private final String sha256Fingerprint;
    private final Source source;
    private final X509Certificate certificate;
    private CredentialStatus status = CredentialStatus.ACTIVE;
    private String revocationReason;

    private IdentityCredential(String identityId, String pem, Source source, X509Certificate cert) {
        this.identityId = identityId;
        this.pem = pem;
        this.source = source;
        this.certificate = cert;
        this.subject = cert.getSubjectX500Principal().getName();
        this.issuer = cert.getIssuerX500Principal().getName();
        this.serialNumber = cert.getSerialNumber().toString(16);
        this.signatureAlgorithm = cert.getSigAlgName();
        this.notBefore = cert.getNotBefore().toInstant().toString();
        this.notAfter = cert.getNotAfter().toInstant().toString();
        this.sha256Fingerprint = fingerprint(cert);
    }

    /** 从 PEM 解析凭证，并按附录 B 约定从 subject CN 项取身份标识码。 */
    public static IdentityCredential fromPem(String pem, String explicitIdentityId, Source source) {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        try (PEMParser parser = new PEMParser(new StringReader(pem))) {
            Object obj = parser.readObject();
            if (!(obj instanceof org.bouncycastle.cert.X509CertificateHolder holder)) {
                throw new IllegalArgumentException("PEM 不是 X.509 证书");
            }
            X509Certificate cert = new JcaX509CertificateConverter()
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME).getCertificate(holder);
            String identityId = explicitIdentityId;
            if (identityId == null || identityId.isBlank()) {
                // 附录 B：subject CN 项 = 身份标识码
                identityId = cnFromSubject(cert);
            }
            if (identityId == null || identityId.isBlank()) {
                throw new IllegalArgumentException("证书 subject 缺少 CN 项（身份标识码）");
            }
            return new IdentityCredential(identityId, pem, source, cert);
        } catch (IllegalArgumentException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalArgumentException("X.509 凭证解析失败: " + e.getMessage(), e);
        }
    }

    /** 取 subject CN 项。国标约定此项为身份标识码。 */
    public static String cnFromSubject(X509Certificate cert) {
        try {
            X500Name name = new X500Name(cert.getSubjectX500Principal().getName());
            RDN[] rdns = name.getRDNs(BCStyle.CN);
            return rdns.length > 0 ? rdns[0].getFirst().getValue().toString() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String fingerprint(X509Certificate cert) {
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            return Hex.toHexString(md.digest(cert.getEncoded()));
        } catch (Exception e) {
            return "";
        }
    }

    /** 证书是否在有效期内（按本地当前时间）。 */
    public boolean validAt(Date now) {
        return !now.before(certificate.getNotBefore()) && !now.after(certificate.getNotAfter());
    }

    public PublicKey publicKey() {
        return certificate.getPublicKey();
    }

    public X509Certificate certificate() {
        return certificate;
    }

    public String identityId() {
        return identityId;
    }

    public String pem() {
        return pem;
    }

    public String subject() {
        return subject;
    }

    public String issuer() {
        return issuer;
    }

    public String serialNumber() {
        return serialNumber;
    }

    public String signatureAlgorithm() {
        return signatureAlgorithm;
    }

    public String notBefore() {
        return notBefore;
    }

    public String notAfter() {
        return notAfter;
    }

    public String sha256Fingerprint() {
        return sha256Fingerprint;
    }

    public Source source() {
        return source;
    }

    public CredentialStatus status() {
        return status;
    }

    public String revocationReason() {
        return revocationReason;
    }

    public void revoke(String reason) {
        this.status = CredentialStatus.REVOKED;
        this.revocationReason = reason;
    }

    public void markExpired() {
        if (this.status == CredentialStatus.ACTIVE) {
            this.status = CredentialStatus.EXPIRED;
        }
    }
}
