package com.enotrust.identity.store;

import com.enotrust.identity.model.IdentityCredential;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** 凭证库：按 identityId 索引，保存导入的可信身份凭证与本地自签凭证。 */
public class CredentialStore {

    private final Map<String, IdentityCredential> credentials = new ConcurrentHashMap<>();
    private final List<IdentityCredential> roots = new ArrayList<>();

    public IdentityCredential put(IdentityCredential credential) {
        credentials.put(credential.identityId(), credential);
        return credential;
    }

    public IdentityCredential get(String identityId) {
        return credentials.get(identityId);
    }

    public boolean contains(String identityId) {
        return credentials.containsKey(identityId);
    }

    public void addRoot(IdentityCredential root) {
        synchronized (roots) {
            if (!roots.stream().anyMatch(r -> r.sha256Fingerprint().equals(root.sha256Fingerprint()))) {
                roots.add(root);
            }
        }
    }

    /** 根凭证列表（信任锚）——对应 GetIdentityProviderList 的本地缓存。 */
    public List<IdentityCredential> roots() {
        synchronized (roots) {
            return new ArrayList<>(roots);
        }
    }

    public Collection<IdentityCredential> all() {
        return new ArrayList<>(credentials.values());
    }
}
