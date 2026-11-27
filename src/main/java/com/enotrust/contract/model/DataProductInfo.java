package com.enotrust.contract.model;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * 合约标的信息（数字合约技术要求 附录 B 表 B.4 第 3 项 dataProductInfo）。
 */
public class DataProductInfo {

    private String dataProductId;

    private String dataProductName;

    private String dataProductAbstract;

    /** 标准原文写作 dataProductEntityID（ID 大写），保留别名兼容。 */
    @JsonAlias("dataProductEntityID")
    private String dataProductEntityId;

    /** 标准原文写作 dataProductExpansionItem。 */
    private String dataProductExpansionItem;

    public String getDataProductId() {
        return dataProductId;
    }

    public void setDataProductId(String dataProductId) {
        this.dataProductId = dataProductId;
    }

    public String getDataProductName() {
        return dataProductName;
    }

    public void setDataProductName(String dataProductName) {
        this.dataProductName = dataProductName;
    }

    public String getDataProductAbstract() {
        return dataProductAbstract;
    }

    public void setDataProductAbstract(String dataProductAbstract) {
        this.dataProductAbstract = dataProductAbstract;
    }

    public String getDataProductEntityId() {
        return dataProductEntityId;
    }

    public void setDataProductEntityId(String dataProductEntityId) {
        this.dataProductEntityId = dataProductEntityId;
    }

    public String getDataProductExpansionItem() {
        return dataProductExpansionItem;
    }

    public void setDataProductExpansionItem(String dataProductExpansionItem) {
        this.dataProductExpansionItem = dataProductExpansionItem;
    }
}
