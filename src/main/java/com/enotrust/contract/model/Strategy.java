package com.enotrust.contract.model;

/**
 * 使用控制策略信息（数字合约技术要求 附录 B 表 B.4 第 5 项 strategy）。
 */
public class Strategy {

    private String strategyId;

    private String strategyContent;

    public Strategy() {
    }

    public Strategy(String strategyId, String strategyContent) {
        this.strategyId = strategyId;
        this.strategyContent = strategyContent;
    }

    public String getStrategyId() {
        return strategyId;
    }

    public void setStrategyId(String strategyId) {
        this.strategyId = strategyId;
    }

    public String getStrategyContent() {
        return strategyContent;
    }

    public void setStrategyContent(String strategyContent) {
        this.strategyContent = strategyContent;
    }
}
