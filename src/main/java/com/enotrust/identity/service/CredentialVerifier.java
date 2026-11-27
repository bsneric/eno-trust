package com.enotrust.identity.service;

import org.bouncycastle.jce.provider.BouncyCastleProvider;

import java.nio.charset.StandardCharsets;
import java.security.PublicKey;
import java.security.Security;
import java.security.Signature;
import java.util.Base64;

/**
 * 凭证公钥验签器：cn-contract / cn-policy 真验签的公共入口。
 *
 * <p>公钥来自 cn-identity 的 X.509 凭证，而不是 Vault 里自己的公钥——
 * 这是从"结构校验/待举证"升级到"真验签"的关键。</p>
 */
public class CredentialVerifier {

    public CredentialVerifier() {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    public record Result(boolean structurallyValid, boolean cryptoVerified, String detail) {
    }

    /** 用指定凭证公钥验 SM3withSM2 签名。 */
    public Result verify(PublicKey publicKey, String signedPayload, String signatureBase64) {
        if (publicKey == null) {
            return new Result(false, false, "凭证公钥不可用（凭证未导入/已注销/已过期）");
        }
        if (signatureBase64 == null || signatureBase64.isBlank()) {
            return new Result(false, false, "签名为空");
        }
        byte[] sig;
        try {
            sig = Base64.getDecoder().decode(signatureBase64);
        } catch (IllegalArgumentException e) {
            return new Result(false, false, "签名不是合法 Base64");
        }
        try {
            Signature verifier = Signature.getInstance("SM3withSM2", BouncyCastleProvider.PROVIDER_NAME);
            verifier.initVerify(publicKey);
            verifier.update(signedPayload.getBytes(StandardCharsets.UTF_8));
            boolean ok = verifier.verify(sig);
            return new Result(true, ok, ok
                    ? "SM3withSM2 密码学验签通过（公钥来自 X.509 凭证）"
                    : "SM3withSM2 密码学验签失败：签名与凭证公钥不匹配");
        } catch (Exception e) {
            return new Result(true, false, "验签执行失败: " + e.getMessage());
        }
    }
}
