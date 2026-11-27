package com.enotrust.contract.model;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * 签署主体信息（数字合约技术要求 附录 B 表 B.4 第 6 项 signatureList 元素、表 B.5 第 7 项）。
 *
 * <p>标准里字段命名不统一：协商接口写作 EntityId，备案接口写作 signatoryEntityId，
 * 用别名同时兼容。</p>
 */
public class Signatory {

    @JsonAlias({"EntityId", "entityId"})
    private String signatoryEntityId;

    private String signatoryEntityName;

    private String signature;

    private String signatoryTime;

    public String getSignatoryEntityId() {
        return signatoryEntityId;
    }

    public void setSignatoryEntityId(String signatoryEntityId) {
        this.signatoryEntityId = signatoryEntityId;
    }

    public String getSignatoryEntityName() {
        return signatoryEntityName;
    }

    public void setSignatoryEntityName(String signatoryEntityName) {
        this.signatoryEntityName = signatoryEntityName;
    }

    public String getSignature() {
        return signature;
    }

    public void setSignature(String signature) {
        this.signature = signature;
    }

    public String getSignatoryTime() {
        return signatoryTime;
    }

    public void setSignatoryTime(String signatoryTime) {
        this.signatoryTime = signatoryTime;
    }
}
