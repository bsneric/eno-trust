package com.enotrust.contract.model;

/**
 * 国标数字合约状态（数字合约技术要求 6.2.1 表 2 第 4 项"合约状态"）。
 */
public enum ContractStatus {

    CREATED("发起"),
    NEGOTIATING("协商中"),
    SIGNED("已签署"),
    EXECUTING("履行中"),
    TERMINATED("终止");

    private final String label;

    ContractStatus(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
