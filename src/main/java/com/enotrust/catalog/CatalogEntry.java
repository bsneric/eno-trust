package com.enotrust.catalog;

/**
 * 本地数据产品目录条目（附录 A.2 字段集）。
 *
 * <p>productName、dscription 为附录 A.2 必填字段。注意 dscription 是标准原文拼写
 * （少一个 i），本项目对外输出保留原文拼写，同时接受 description 作为输入别名。</p>
 *
 * <p>{@code source} 记录条目来路：{@code EDC_ASSET} 表示由 EDC AssetIndex 中的资产映射而来，
 * {@code LOCAL_DEMO} 表示进程内演示条目。这个字段存在的唯一目的是让详情响应能说清
 * "这条产品是真的还是假的"——不写它，接到演示数据的接口看起来和真的一模一样。</p>
 */
public final class CatalogEntry {

    /** 来自 EDC AssetIndex 的真实资产。 */
    public static final String SOURCE_EDC_ASSET = "EDC_ASSET";
    /** 进程内演示条目。 */
    public static final String SOURCE_LOCAL_DEMO = "LOCAL_DEMO";

    private final String productId;
    private final String productName;
    private final String dscription;
    private final String connectorId;
    private final String metadata;
    private final long updatedAt;
    private final String source;

    public CatalogEntry(String productId, String productName, String dscription,
                        String connectorId, String metadata, long updatedAt) {
        this(productId, productName, dscription, connectorId, metadata, updatedAt, SOURCE_LOCAL_DEMO);
    }

    public CatalogEntry(String productId, String productName, String dscription,
                        String connectorId, String metadata, long updatedAt, String source) {
        this.productId = productId;
        this.productName = productName;
        this.dscription = dscription;
        this.connectorId = connectorId;
        this.metadata = metadata;
        this.updatedAt = updatedAt;
        this.source = source == null ? SOURCE_LOCAL_DEMO : source;
    }

    public String productId() { return productId; }
    public String productName() { return productName; }
    public String dscription() { return dscription; }
    public String connectorId() { return connectorId; }
    public String metadata() { return metadata; }
    public long updatedAt() { return updatedAt; }
    public String source() { return source; }

    /** 关键字匹配：多个关键字"与"关系，按名称/简介/元数据模糊匹配（附录 A.1）。 */
    public boolean matches(String[] keywords) {
        if (keywords == null || keywords.length == 0) {
            return true;
        }
        String haystack = ((productName == null ? "" : productName) + " "
                + (dscription == null ? "" : dscription) + " "
                + (metadata == null ? "" : metadata)).toLowerCase(java.util.Locale.ROOT);
        for (String kw : keywords) {
            if (!haystack.contains(kw)) {
                return false;
            }
        }
        return true;
    }
}
