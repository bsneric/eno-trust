package com.enotrust.catalog;

/**
 * 本地数据产品目录条目（附录 A.2 字段集）。
 *
 * <p>productName、dscription 为附录 A.2 必填字段。注意 dscription 是标准原文拼写
 * （少一个 i），本项目对外输出保留原文拼写，同时接受 description 作为输入别名。</p>
 */
public final class CatalogEntry {

    private final String productId;
    private final String productName;
    private final String dscription;
    private final String connectorId;
    private final String metadata;
    private final long updatedAt;

    public CatalogEntry(String productId, String productName, String dscription,
                        String connectorId, String metadata, long updatedAt) {
        this.productId = productId;
        this.productName = productName;
        this.dscription = dscription;
        this.connectorId = connectorId;
        this.metadata = metadata;
        this.updatedAt = updatedAt;
    }

    public String productId() { return productId; }
    public String productName() { return productName; }
    public String dscription() { return dscription; }
    public String connectorId() { return connectorId; }
    public String metadata() { return metadata; }
    public long updatedAt() { return updatedAt; }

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
