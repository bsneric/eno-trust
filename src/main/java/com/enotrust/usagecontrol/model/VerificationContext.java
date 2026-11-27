package com.enotrust.usagecontrol.model;

/**
 * 行为校验收到的当前上下文（使用控制技术要求 6.1.2.3 a)）。
 *
 * <p>标准要求从身份认证模块、数据库、数据使用环境动态获取：
 * 数据使用主体标识、数据产品标识、连接器标识、应用标识、操作类型、
 * 请求时间、地点、使用环境等。这里把这些上下文显式建模，
 * 缺哪项就对相应约束标注"待举证"，不猜。</p>
 */
public class VerificationContext {

    private String subjectId;
    private String subjectRole;
    private String connectorId;
    private String applicationId;
    private String algorithmId;
    private String dataProductId;
    private String operation;
    private String requestTime;
    private String region;
    private String environment;
    private String dataState;
    private Boolean encryptedChannel;
    private String protocol;
    private Integer usageCount;

    public String getSubjectId() {
        return subjectId;
    }

    public void setSubjectId(String subjectId) {
        this.subjectId = subjectId;
    }

    public String getSubjectRole() {
        return subjectRole;
    }

    public void setSubjectRole(String subjectRole) {
        this.subjectRole = subjectRole;
    }

    public String getConnectorId() {
        return connectorId;
    }

    public void setConnectorId(String connectorId) {
        this.connectorId = connectorId;
    }

    public String getApplicationId() {
        return applicationId;
    }

    public void setApplicationId(String applicationId) {
        this.applicationId = applicationId;
    }

    public String getAlgorithmId() {
        return algorithmId;
    }

    public void setAlgorithmId(String algorithmId) {
        this.algorithmId = algorithmId;
    }

    public String getDataProductId() {
        return dataProductId;
    }

    public void setDataProductId(String dataProductId) {
        this.dataProductId = dataProductId;
    }

    public String getOperation() {
        return operation;
    }

    public void setOperation(String operation) {
        this.operation = operation;
    }

    public String getRequestTime() {
        return requestTime;
    }

    public void setRequestTime(String requestTime) {
        this.requestTime = requestTime;
    }

    public String getRegion() {
        return region;
    }

    public void setRegion(String region) {
        this.region = region;
    }

    public String getEnvironment() {
        return environment;
    }

    public void setEnvironment(String environment) {
        this.environment = environment;
    }

    public String getDataState() {
        return dataState;
    }

    public void setDataState(String dataState) {
        this.dataState = dataState;
    }

    public Boolean getEncryptedChannel() {
        return encryptedChannel;
    }

    public void setEncryptedChannel(Boolean encryptedChannel) {
        this.encryptedChannel = encryptedChannel;
    }

    public String getProtocol() {
        return protocol;
    }

    public void setProtocol(String protocol) {
        this.protocol = protocol;
    }

    public Integer getUsageCount() {
        return usageCount;
    }

    public void setUsageCount(Integer usageCount) {
        this.usageCount = usageCount;
    }
}
