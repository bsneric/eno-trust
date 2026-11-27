package com.enotrust.contract.service;

import com.enotrust.identity.service.CredentialVerifier;
import com.enotrust.identity.store.CredentialStore;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.security.Vault;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.openssl.PEMKeyPair;
import org.bouncycastle.openssl.PEMParser;
import org.bouncycastle.openssl.jcajce.JcaPEMKeyConverter;
import org.bouncycastle.util.encoders.Hex;

import java.io.StringReader;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.util.Base64;

/**
 * 国标合约 SM2 签名/验签服务。
 *
 * <p>设计边界：合约发起方的签名来自对端，其公钥应从身份凭证（cn-identity 的 X.509）
 * 取得。当前身份模块未就绪，验签分两级：</p>
 * <ul>
 *   <li>结构校验（默认）：签名非空、Base64 可解码——通过只表示"格式合规"，不等于"签名有效"；</li>
 *   <li>密码学严格校验（可选，配置 edc.contract.signature.strict=true）：用本地公钥验签，
 *       仅适用于点对点自测（双方共享密钥）场景。</li>
 * </ul>
 * <p>这一分级遵守检查工具的诚实边界：不把"待举证"输出成"通过"。</p>
 */
public class ContractSignatureService {

    public static final String SETTING_STRICT = "edc.contract.signature.strict";
    public static final String KEY_ALIAS_PRIVATE = "private-key";
    public static final String KEY_ALIAS_PUBLIC = "public-key";

    private final Vault vault;
    private final Monitor monitor;
    private final boolean strict;
    private final CredentialStore credentialStore;
    private final CredentialVerifier credentialVerifier = new CredentialVerifier();

    public ContractSignatureService(Vault vault, Monitor monitor, boolean strict) {
        this(vault, monitor, strict, null);
    }

    /** 注入凭证库后，严格模式改用凭证公钥真验签，不再用 Vault 自己的公钥。 */
    public ContractSignatureService(Vault vault, Monitor monitor, boolean strict,
                                    CredentialStore credentialStore) {
        this.vault = vault;
        this.monitor = monitor;
        this.strict = strict;
        this.credentialStore = credentialStore;
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    /** 用本地 SM2 私钥对合约规范化 JSON 签名，返回 Base64。 */
    public String sign(String canonicalJson) {
        try {
            PrivateKey privateKey = loadPrivateKey();
            Signature signer = Signature.getInstance("SM3withSM2", BouncyCastleProvider.PROVIDER_NAME);
            signer.initSign(privateKey);
            signer.update(canonicalJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception e) {
            throw new IllegalStateException("合约 SM2 签名失败: " + e.getMessage(), e);
        }
    }

    public boolean isStrict() {
        return strict;
    }

    /** 返回签名的 SM3 摘要（用于存证/比对，避免直接存原始签名）。 */
    public String fingerprint(String signature) {
        return signature == null ? "" : Hex.toHexString(
                sm3(signature.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
    }

    private static byte[] sm3(byte[] input) {
        var digest = new org.bouncycastle.crypto.digests.SM3Digest();
        digest.update(input, 0, input.length);
        byte[] out = new byte[digest.getDigestSize()];
        digest.doFinal(out, 0);
        return out;
    }

    /**
     * 验签结果。
     *
     * @param structurallyValid 格式合规（非空、Base64 可解码）
     * @param cryptoVerified    密码学验证通过（仅严格模式且本地密钥可用时才有意义）
     * @param detail            说明
     */
    public record VerifyResult(boolean structurallyValid, boolean cryptoVerified, String detail) {
    }

    /** 验证合约签名（无凭证上下文）。返回结构校验与密码学校验两个独立结论。 */
    public VerifyResult verify(String canonicalJson, String signature) {
        return verify(canonicalJson, signature, null);
    }

    /**
     * 验证合约签名，可指定签发方身份凭证。
     *
     * <p>验签优先级：
     * <ol>
     *   <li>提供 identityId 且凭证库可用 → 用凭证公钥真验签（cn-identity 路径，可信来源）；</li>
     *   <li>否则严格模式用 Vault 本地公钥——只能验自己签的名，标注"点对点自测"；</li>
     *   <li>非严格模式只做结构校验，标注"待举证"。</li>
     * </ol>
     * </p>
     */
    public VerifyResult verify(String canonicalJson, String signature, String identityId) {
        if (signature == null || signature.isBlank()) {
            return new VerifyResult(false, false, "签名为空");
        }
        byte[] sigBytes;
        try {
            sigBytes = Base64.getDecoder().decode(signature);
        } catch (IllegalArgumentException e) {
            return new VerifyResult(false, false, "签名不是合法 Base64");
        }
        if (sigBytes.length == 0) {
            return new VerifyResult(false, false, "签名解码后为空");
        }

        // 优先：用 X.509 凭证公钥真验签（对端公钥的可信来源）
        if (identityId != null && !identityId.isBlank() && credentialStore != null) {
            var c = credentialStore.get(identityId);
            if (c == null) {
                return new VerifyResult(true, false, "结构校验通过；凭证 " + identityId + " 未导入，密码学验签待举证");
            }
            var r = credentialVerifier.verify(c.publicKey(), canonicalJson, signature);
            return new VerifyResult(r.structurallyValid(), r.cryptoVerified(), r.detail());
        }

        if (!strict) {
            return new VerifyResult(true, false, "结构校验通过；未提供签发方身份凭证，密码学验签待举证");
        }
        // 降级：Vault 本地公钥（点对点自测，非可信来源）
        try {
            PublicKey publicKey = loadPublicKey();
            Signature verifier = Signature.getInstance("SM3withSM2", BouncyCastleProvider.PROVIDER_NAME);
            verifier.initVerify(publicKey);
            verifier.update(canonicalJson.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            boolean ok = verifier.verify(sigBytes);
            return new VerifyResult(true, ok, ok
                    ? "SM2 密码学验签通过（Vault 本地公钥，点对点自测）"
                    : "SM2 密码学验签失败（Vault 本地公钥）");
        } catch (Exception e) {
            monitor.warning("合约严格验签不可用，降级为结构校验: " + e.getMessage());
            return new VerifyResult(true, false, "严格验签不可用（" + e.getMessage() + "），降级为结构校验");
        }
    }

    private PrivateKey loadPrivateKey() throws Exception {
        String pem = vault.resolveSecret(KEY_ALIAS_PRIVATE);
        if (pem == null) {
            throw new IllegalStateException("Vault 中无密钥别名 " + KEY_ALIAS_PRIVATE);
        }
        try (PEMParser parser = new PEMParser(new StringReader(pem))) {
            Object obj = parser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME);
            if (obj instanceof PEMKeyPair kp) {
                return converter.getKeyPair(kp).getPrivate();
            }
            if (obj instanceof org.bouncycastle.asn1.pkcs.PrivateKeyInfo pki) {
                return converter.getPrivateKey(pki);
            }
            throw new IllegalStateException("无法解析 SM2 私钥 PEM: " + (obj == null ? "null" : obj.getClass().getSimpleName()));
        }
    }

    private PublicKey loadPublicKey() throws Exception {
        String pem = vault.resolveSecret(KEY_ALIAS_PUBLIC);
        if (pem == null) {
            throw new IllegalStateException("Vault 中无密钥别名 " + KEY_ALIAS_PUBLIC);
        }
        try (PEMParser parser = new PEMParser(new StringReader(pem))) {
            Object obj = parser.readObject();
            JcaPEMKeyConverter converter = new JcaPEMKeyConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME);
            if (obj instanceof org.bouncycastle.asn1.x509.SubjectPublicKeyInfo spki) {
                return converter.getPublicKey(spki);
            }
            throw new IllegalStateException("无法解析 SM2 公钥 PEM: " + obj.getClass().getSimpleName());
        }
    }
}
