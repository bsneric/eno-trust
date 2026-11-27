package com.enotrust.identity.model;

/** 可信身份凭证状态（身份国标 7.2.2 注销流程 + 9.1 f 跨域状态同步）。 */
public enum CredentialStatus {
    ACTIVE("有效"),
    REVOKED("已注销"),
    EXPIRED("已过期");

    private final String label;

    CredentialStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
