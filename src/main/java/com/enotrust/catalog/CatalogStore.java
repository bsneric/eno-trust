package com.enotrust.catalog;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 进程内本地数据产品目录（演示用；生产应接 EDC AssetIndex / FederatedCatalog）。
 *
 * <p>静态单例，保证目录注册与检索跨扩展可见，与 ContractStore.shared() 同样的理由。</p>
 */
public final class CatalogStore {

    private static final CatalogStore INSTANCE = new CatalogStore();

    private final Map<String, CatalogEntry> entries = new ConcurrentHashMap<>();

    public static CatalogStore shared() {
        return INSTANCE;
    }

    public void register(CatalogEntry entry) {
        entries.put(entry.productId(), entry);
    }

    public CatalogEntry find(String productId) {
        return entries.get(productId);
    }

    /** 按附录 A.1：keywords 空格分割 AND；order=dsc/asc；offset/limit 分页。 */
    public List<CatalogEntry> search(String keywords, String order, int offset, int limit) {
        String[] kws = keywords == null || keywords.isBlank()
                ? new String[0]
                : keywords.toLowerCase(java.util.Locale.ROOT).split("\\s+");
        List<CatalogEntry> matched = new ArrayList<>();
        entries.values().stream().filter(e -> e.matches(kws)).forEach(matched::add);
        boolean desc = !"asc".equalsIgnoreCase(order);
        matched.sort(Comparator.comparingLong(CatalogEntry::updatedAt)
                .thenComparing(CatalogEntry::productId));
        if (desc) {
            java.util.Collections.reverse(matched);
        }
        int from = Math.max(0, Math.min(offset, matched.size()));
        int to = Math.min(matched.size(), from + Math.max(0, limit));
        return new ArrayList<>(matched.subList(from, to));
    }

    public int size() {
        return entries.size();
    }
}
