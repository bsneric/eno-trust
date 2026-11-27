package com.enotrust.identity.store;

import com.enotrust.identity.model.ChallengeSession;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 挑战会话库：随机码一次性使用，防重放。 */
public class ChallengeStore {

    private final Map<String, ChallengeSession> sessions = new ConcurrentHashMap<>();

    public void put(ChallengeSession session) {
        sessions.put(session.sessionId(), session);
    }

    public ChallengeSession get(String sessionId) {
        ChallengeSession s = sessions.get(sessionId);
        if (s != null && s.expired()) {
            s.expire();
        }
        return s;
    }

    /** 取会话并原子性标记为已消费——应答接口只能调用一次。 */
    public ChallengeSession consume(String sessionId) {
        return sessions.computeIfPresent(sessionId, (k, s) -> {
            if (s.consumed() || s.expired()) {
                if (s.expired()) {
                    s.expire();
                }
                return s;
            }
            return s;
        });
    }

    public int size() {
        return sessions.size();
    }
}
