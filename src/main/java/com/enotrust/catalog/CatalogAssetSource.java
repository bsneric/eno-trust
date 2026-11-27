package com.enotrust.catalog;

import org.eclipse.edc.connector.controlplane.asset.spi.domain.Asset;
import org.eclipse.edc.connector.controlplane.asset.spi.index.AssetIndex;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.query.QuerySpec;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 目录数据源：把"哪来的产品"这件事收在一个地方。
 *
 * <p>两种模式：</p>
 * <ul>
 *   <li>{@code demo}（默认）：读 {@link CatalogStore} 进程内条目，用于离线演示与回归。</li>
 *   <li>{@code edc}：读 EDC {@link AssetIndex}，产品即资产管理面里的真实资产。</li>
 * </ul>
 *
 * <p><b>不静默降级</b>：配了 {@code edc} 却拿不到 AssetIndex 时抛
 * {@link CatalogSourceUnavailable}，而不是回落到演示数据。回落会让一份"看起来正常"的
 * 目录检索结果变成假证据——这比直接报错危险得多。</p>
 *
 * <p><b>字段映射约定</b>（写进 DESIGN 7.2）：{@code Asset.id = productId}；
 * {@code productName / dscription / connectorId / metadata / updatedAt} 取自资产属性，
 * 按 {@code gb:xxx} → {@code https://w3id.org/edc/v0.0.1/ns/xxx} → {@code xxx} 三种键名
 * 依次回退，前两种供国标侧使用，第三种兼容 EDC 惯例。未命中的属性不进输出，
 * 避免把 EDC 内部字段（如 contenttype、isCatalog）泄露到国标接口契约里。</p>
 */
public final class CatalogAssetSource {

    public static final String MODE_DEMO = "demo";
    public static final String MODE_EDC = "edc";

    /** 本地扫描上限：目录条目超过这个量级应下推 SQL 过滤，而不是全量拉进内存。 */
    private static final int MAX_SCAN = 50_000;

    private static final String GB_PREFIX = "gb:";
    private static final String EDC_NS = "https://w3id.org/edc/v0.0.1/ns/";

    private final CatalogStore demoStore;
    private final ServiceExtensionContext context;
    private final Monitor monitor;
    private final String mode;
    private final String defaultConnectorId;

    private volatile AssetIndex resolved;
    private volatile boolean resolveAttempted;

    public CatalogAssetSource(CatalogStore demoStore, ServiceExtensionContext context,
                              String mode, String defaultConnectorId) {
        this.demoStore = demoStore;
        this.context = context;
        this.monitor = context.getMonitor();
        this.mode = mode == null || mode.isBlank()
                ? MODE_DEMO
                : mode.trim().toLowerCase(Locale.ROOT);
        this.defaultConnectorId = defaultConnectorId == null ? "" : defaultConnectorId;
    }

    public String mode() {
        return mode;
    }

    public boolean edcConfigured() {
        return MODE_EDC.equals(mode);
    }

    public boolean edcActive() {
        return edcConfigured() && resolveIndex() != null;
    }

    /** 懒解析 AssetIndex：扩展初始化顺序不保证它已注册，首次用目录时再取。 */
    private AssetIndex resolveIndex() {
        if (!resolveAttempted) {
            synchronized (this) {
                if (!resolveAttempted) {
                    resolved = context.getService(AssetIndex.class, true);
                    resolveAttempted = true;
                    if (resolved == null) {
                        monitor.severe("CatalogAssetSource: gb.catalog.source=edc，但 AssetIndex "
                                + "服务不可用。目录检索将返回错误码，不回落演示数据。");
                    }
                }
            }
        }
        return resolved;
    }

    private AssetIndex requireIndex() throws CatalogSourceUnavailable {
        AssetIndex idx = resolveIndex();
        if (idx == null) {
            throw new CatalogSourceUnavailable(
                    "gb.catalog.source=edc，但 EDC AssetIndex 服务不可用；目录无法提供真实产品");
        }
        return idx;
    }

    /** 检索：关键词按附录 A.1 做"与"匹配，排序与分页在内存完成。 */
    public List<CatalogEntry> search(String keywords, String order, int offset, int limit)
            throws CatalogSourceUnavailable {
        List<CatalogEntry> all = all(keywords);
        sort(all, order);
        int from = Math.max(0, Math.min(offset, all.size()));
        int to = Math.min(all.size(), from + Math.max(0, limit));
        return new ArrayList<>(all.subList(from, to));
    }

    public int count(String keywords) throws CatalogSourceUnavailable {
        return all(keywords).size();
    }

    public CatalogEntry find(String productId) throws CatalogSourceUnavailable {
        if (!edcConfigured()) {
            return demoStore.find(productId);
        }
        Asset asset = requireIndex().findById(productId);
        return asset == null ? null : fromAsset(asset);
    }

    /** 供能力接口与运维排查：说清当前目录到底在读哪一边。 */
    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean indexOk = edcConfigured() && resolveIndex() != null;
        m.put("configuredMode", mode);
        m.put("edcConfigured", edcConfigured());
        m.put("assetIndexAvailable", indexOk);
        m.put("activeSource", edcConfigured() && indexOk ? "EDC_ASSET_INDEX" : "LOCAL_DEMO");
        m.put("demoEntries", demoStore.size());
        if (edcConfigured() && indexOk) {
            try {
                m.put("assetCount", requireIndex().countAssets(List.of()));
            } catch (Exception e) {
                m.put("assetCount", -1);
                m.put("assetCountError", e.getMessage());
            }
        } else {
            m.put("assetCount", demoStore.size());
        }
        m.put("maxScan", MAX_SCAN);
        return m;
    }

    private List<CatalogEntry> all(String keywords) throws CatalogSourceUnavailable {
        String[] kws = split(keywords);
        List<CatalogEntry> out = new ArrayList<>();

        if (!edcConfigured()) {
            for (CatalogEntry e : demoStore.search(keywords, "asc", 0, Integer.MAX_VALUE)) {
                out.add(e);
            }
            return out;
        }

        AssetIndex idx = requireIndex();
        int[] scanned = {0};
        try (var stream = idx.queryAssets(QuerySpec.max())) {
            stream.limit(MAX_SCAN + 1L).forEach(asset -> {
                scanned[0]++;
                CatalogEntry e = fromAsset(asset);
                if (e != null && e.matches(kws)) {
                    out.add(e);
                }
            });
        }
        if (scanned[0] > MAX_SCAN) {
            monitor.warning("CatalogAssetSource: 资产数超过本地扫描上限 " + MAX_SCAN
                    + "，结果已截断；应改为下推 QuerySpec 过滤。");
        }
        return out;
    }

    private static void sort(List<CatalogEntry> list, String order) {
        boolean desc = !"asc".equalsIgnoreCase(order);
        Comparator<CatalogEntry> cmp = Comparator.comparingLong(CatalogEntry::updatedAt)
                .thenComparing(CatalogEntry::productId);
        list.sort(desc ? cmp.reversed() : cmp);
    }

    private static String[] split(String keywords) {
        if (keywords == null || keywords.isBlank()) {
            return new String[0];
        }
        return keywords.toLowerCase(Locale.ROOT).split("\\s+");
    }

    /** 资产 → 国标产品条目。 */
    private CatalogEntry fromAsset(Asset asset) {
        if (asset == null || asset.getId() == null) {
            return null;
        }
        Map<String, Object> p = asset.getProperties() == null ? Map.of() : asset.getProperties();

        String name = firstNonBlank(
                attr(p, "productName"),
                attr(p, "name"),
                asset.getId());
        String desc = firstNonBlank(
                attr(p, "dscription"),
                attr(p, "description"),
                asset.getDescription(),
                "");
        String connectorId = firstNonBlank(
                attr(p, "connectorId"),
                defaultConnectorId,
                "");
        String metadata = firstNonBlank(attr(p, "metadata"), "");
        long updatedAt = parseLong(attr(p, "updatedAt"));

        return new CatalogEntry(asset.getId(), name, desc, connectorId, metadata, updatedAt,
                CatalogEntry.SOURCE_EDC_ASSET);
    }

    /** 按 gb:xxx → 完整 URI → 裸键 依次查找。 */
    private static String attr(Map<String, Object> props, String key) {
        Object v = props.get(GB_PREFIX + key);
        if (v == null) {
            v = props.get(EDC_NS + key);
        }
        if (v == null) {
            v = props.get(key);
        }
        return v == null ? null : String.valueOf(v);
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) {
            if (v != null && !v.isBlank()) {
                return v;
            }
        }
        return "";
    }

    private static long parseLong(String s) {
        if (s == null || s.isBlank()) {
            return 0L;
        }
        try {
            return Long.parseLong(s.trim());
        } catch (NumberFormatException e) {
            return 0L;
        }
    }

    /** 目录数据源不可用。调用方应转成明确的返回码，而不是吞掉。 */
    public static final class CatalogSourceUnavailable extends Exception {
        public CatalogSourceUnavailable(String message) {
            super(message);
        }
    }
}
