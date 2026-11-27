package com.enotrust.identity.model;

import java.util.UUID;

/**
 * 双向挑战应答会话（身份国标 7.2.3.2）。
 *
 * <p>记录 A 随机码、B 随机码、B 签名、会话状态。随机码一次性使用，
 * 会话超时后失效——防重放。</p>
 */
public class ChallengeSession {

    public enum Phase {
        CHALLENGE_ISSUED("已发挑战，待 A 应答"),
        AUTHENTICATED("认证通过"),
        FAILED("认证失败"),
        EXPIRED("已超时");

        private final String label;

        Phase(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    private final String sessionId;
    private final String challengerId;   // A（发起方）
    private final String responderId;    // B（被挑战方）
    private final String aNonce;
    private final String bNonce;
    private final String bSignature;
    private final long createdAt;
    private final long expiresAt;
    private Phase phase = Phase.CHALLENGE_ISSUED;
    private String authorizationCode;

    public ChallengeSession(String challengerId, String responderId, String aNonce,
                            String bNonce, String bSignature, long ttlMillis) {
        this.sessionId = UUID.randomUUID().toString();
        this.challengerId = challengerId;
        this.responderId = responderId;
        this.aNonce = aNonce;
        this.bNonce = bNonce;
        this.bSignature = bSignature;
        this.createdAt = System.currentTimeMillis();
        this.expiresAt = createdAt + ttlMillis;
    }

    public boolean expired() {
        return System.currentTimeMillis() > expiresAt;
    }

    public boolean consumed() {
        return phase != Phase.CHALLENGE_ISSUED;
    }

    public void authenticated(String code) {
        this.phase = Phase.AUTHENTICATED;
        this.authorizationCode = code;
    }

    public void failed() {
        this.phase = Phase.FAILED;
    }

    public void expire() {
        if (phase == Phase.CHALLENGE_ISSUED) {
            this.phase = Phase.EXPIRED;
        }
    }

    public String sessionId() {
        return sessionId;
    }

    public String challengerId() {
        return challengerId;
    }

    public String responderId() {
        return responderId;
    }

    public String aNonce() {
        return aNonce;
    }

    public String bNonce() {
        return bNonce;
    }

    public String bSignature() {
        return bSignature;
    }

    public long createdAt() {
        return createdAt;
    }

    public long expiresAt() {
        return expiresAt;
    }

    public Phase phase() {
        return phase;
    }

    public String authorizationCode() {
        return authorizationCode;
    }
}
