package com.enotrust.identity.service;

import com.enotrust.gbapi.GbAuthService;
import com.enotrust.identity.model.ChallengeSession;
import com.enotrust.identity.store.ChallengeStore;
import org.bouncycastle.jce.provider.BouncyCastleProvider;

import java.nio.charset.StandardCharsets;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.Signature;
import java.util.Base64;

/**
 * 双向随机码挑战应答（身份国标 7.2.3.2，接入连接器之间）。
 *
 * <p>核心流程：B 用自己私钥签 B 随机码证明身份，A 用 B 证书公钥验；
 * A 用自己私钥签 A 随机码证明身份，B 用 A 证书公钥验。两次都通过才发授权码。
 * 随机码一次性、会话超时——防重放。</p>
 */
public class ChallengeService {

    private static final long DEFAULT_TTL_MS = 60_000L;

    private final ChallengeStore store;
    private final CredentialService credentialService;
    private final CredentialVerifier verifier;
    private final SecureRandom random = new SecureRandom();

    public ChallengeService(ChallengeStore store, CredentialService credentialService,
                            CredentialVerifier verifier) {
        this.store = store;
        this.credentialService = credentialService;
        this.verifier = verifier;
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
    }

    /** 发起挑战：校验 A 凭证 → 生成双随机码 → B 签自己随机码。 */
    public ChallengeResult challenge(String challengerId, String responderId, PrivateKey responderPrivateKey) {
        var validation = credentialService.validate(challengerId);
        if (!validation.valid()) {
            return ChallengeResult.failure("A 凭证校验失败: " + validation.detail());
        }
        // 7.2.2：注销后的凭证不得再用于跨节点协同认证——被挑战方同样要校验状态。
        var responderValidation = credentialService.validate(responderId);
        if (!responderValidation.valid()) {
            return ChallengeResult.failure("B 凭证校验失败: " + responderValidation.detail());
        }
        if (responderPrivateKey == null) {
            return ChallengeResult.failure("B 私钥不可用，无法签名（需从 Vault 提供）");
        }

        String aNonce = nonce();
        String bNonce = nonce();
        String bSignature;
        try {
            Signature signer = Signature.getInstance("SM3withSM2", BouncyCastleProvider.PROVIDER_NAME);
            signer.initSign(responderPrivateKey);
            signer.update(bNonce.getBytes(StandardCharsets.UTF_8));
            bSignature = Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception e) {
            return ChallengeResult.failure("B 随机码签名失败: " + e.getMessage());
        }

        ChallengeSession session = new ChallengeSession(
                challengerId, responderId, aNonce, bNonce, bSignature, DEFAULT_TTL_MS);
        store.put(session);
        return new ChallengeResult(true, session.sessionId(), aNonce,
                null, "挑战已发起，B 已签自身随机码；请 A 用 B 证书验签后对 A 随机码签名", null);
    }

    /**
     * 应答挑战：A 用 B 证书公钥验 B 签名 → 用 A 私钥签 A 随机码 → 校验 A 签名 → 发授权码。
     * 单进程内 A/B 凭证都在本地库，这里一次性完成 7.2.3.2 的 g~k 步。
     */
    public ChallengeResult respond(String sessionId, PrivateKey challengerPrivateKey) {
        ChallengeSession s = store.get(sessionId);
        if (s == null) {
            return ChallengeResult.failure("挑战会话不存在: " + sessionId);
        }
        if (s.expired()) {
            s.expire();
            return ChallengeResult.failure("挑战会话已超时（60 秒），请重新发起");
        }
        if (s.consumed()) {
            return ChallengeResult.failure("挑战会话已被使用（" + s.phase().label() + "），防重放拒绝");
        }

        // g) A 用 B 证书公钥验 B 签名 → 确认 B 身份
        PublicKey bPub = credentialService.publicKeyOf(s.responderId());
        var bVerify = verifier.verify(bPub, s.bNonce(), s.bSignature());
        if (!bVerify.cryptoVerified()) {
            s.failed();
            return ChallengeResult.failure("B 身份验证失败: " + bVerify.detail());
        }

        // h) A 用自己私钥签 A 随机码
        if (challengerPrivateKey == null) {
            return ChallengeResult.failure("A 私钥不可用，无法签名");
        }
        String aSignature;
        try {
            Signature signer = Signature.getInstance("SM3withSM2", BouncyCastleProvider.PROVIDER_NAME);
            signer.initSign(challengerPrivateKey);
            signer.update(s.aNonce().getBytes(StandardCharsets.UTF_8));
            aSignature = Base64.getEncoder().encodeToString(signer.sign());
        } catch (Exception e) {
            s.failed();
            return ChallengeResult.failure("A 随机码签名失败: " + e.getMessage());
        }

        // j) B 用 A 证书公钥验 A 签名 → 确认 A 身份
        PublicKey aPub = credentialService.publicKeyOf(s.challengerId());
        var aVerify = verifier.verify(aPub, s.aNonce(), aSignature);
        if (!aVerify.cryptoVerified()) {
            s.failed();
            return ChallengeResult.failure("A 身份验证失败: " + aVerify.detail());
        }

        // k) 返回授权码
        String authorizationCode = "AUTH-" + Base64.getEncoder().encodeToString(nonce().getBytes(StandardCharsets.UTF_8));
        s.authenticated(authorizationCode);
        // 双向验签通过后签发的授权码注册为 2 级凭证（标准 9.2.4 强认证），
        // 归属挑战方 A；业务接口 connectorProof 用它即可通过统一认证。
        // 身份标识取 challengerId（A）；业务请求的 issuerConnectorId 需与之匹配。
        GbAuthService.shared().register(authorizationCode, s.challengerId(), 2,
                "CHALLENGE", DEFAULT_TTL_MS * 30);
        return new ChallengeResult(true, s.sessionId(), null, aSignature,
                "双向认证通过：B 身份（" + bVerify.detail() + "）+ A 身份（" + aVerify.detail() + "）",
                authorizationCode);
    }

    /** 查询会话（供控制器取 challengerId 对应的演示私钥）。 */
    public ChallengeSession session(String sessionId) {
        return store.get(sessionId);
    }

    private String nonce() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public record ChallengeResult(boolean ok, String sessionId, String aNonce,
                                  String aSignature, String detail, String authorizationCode) {
        static ChallengeResult failure(String message) {
            return new ChallengeResult(false, null, null, null, message, null);
        }
    }
}
