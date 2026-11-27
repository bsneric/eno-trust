package com.enotrust.contract.model;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * 国标数字合约内存模型（数字合约技术要求 6.2.1 合约信息 + 6.2.2 合约策略）。
 *
 * <p>这是国标合约，与 EDC 原生 ContractNegotiation 并存、互不替换。
 * 本类只保存合约内容与状态，不参与 EDC 的 DSP 协商流程。</p>
 */
public class GbContract {

    private String contractId;

    private String contractName;

    private String contractAbstract;

    /** ISO8601 时间戳。 */
    private String issueTime;

    private String activationTime;

    private String endTime;

    /** 01 点对点协商；02 中介参与协商。 */
    private String signMode;

    private String issuerId;

    private String issuerEntityId;

    /** 发起方签名（SM3withSM2）。 */
    private String signature;

    /** 发起方身份标识码（可选）——提供时用 cn-identity 凭证公钥真验签。 */
    private String identityId;

    private ContractStatus status = ContractStatus.CREATED;

    private DataProductInfo dataProductInfo;

    private Strategy strategy;

    private List<Signatory> signatureList = new ArrayList<>();

    private List<Constraint> constraints = new ArrayList<>();

    private String contractHash;

    private String contractExpansionItem;

    public GbContract() {
        this.contractId = UUID.randomUUID().toString();
    }

    /** 合约规范化 JSON：用于签名/验签的稳定输入（字段顺序固定，排除签名与状态字段）。 */
    public String canonicalJson() {
        StringBuilder sb = new StringBuilder("{");
        append(sb, "contractId", contractId, false);
        append(sb, "contractName", contractName, true);
        append(sb, "contractAbstract", contractAbstract, true);
        append(sb, "issueTime", issueTime, true);
        append(sb, "activationTime", activationTime, true);
        append(sb, "endTime", endTime, true);
        append(sb, "signMode", signMode, true);
        append(sb, "issuerId", issuerId, true);
        append(sb, "issuerEntityId", issuerEntityId, true);
        if (dataProductInfo != null) {
            sb.append(",\"dataProductId\":\"").append(esc(dataProductInfo.getDataProductId())).append("\"");
            sb.append(",\"dataProductEntityId\":\"").append(esc(dataProductInfo.getDataProductEntityId())).append("\"");
        }
        if (strategy != null) {
            sb.append(",\"strategyId\":\"").append(esc(strategy.getStrategyId())).append("\"");
            sb.append(",\"strategyContent\":\"").append(esc(strategy.getStrategyContent())).append("\"");
        }
        return sb.append('}').toString();
    }

    private static void append(StringBuilder sb, String key, String value, boolean leadingComma) {
        if (leadingComma) {
            sb.append(',');
        }
        sb.append('"').append(key).append("\":\"").append(esc(value)).append('"');
    }

    private static String esc(String v) {
        return v == null ? "" : v.replace("\\", "\\\\").replace("\"", "\\\"");
    }

    public String getContractId() {
        return contractId;
    }

    public void setContractId(String contractId) {
        this.contractId = contractId;
    }

    public String getContractName() {
        return contractName;
    }

    public void setContractName(String contractName) {
        this.contractName = contractName;
    }

    public String getContractAbstract() {
        return contractAbstract;
    }

    public void setContractAbstract(String contractAbstract) {
        this.contractAbstract = contractAbstract;
    }

    public String getIssueTime() {
        return issueTime;
    }

    public void setIssueTime(String issueTime) {
        this.issueTime = issueTime;
    }

    public String getActivationTime() {
        return activationTime;
    }

    public void setActivationTime(String activationTime) {
        this.activationTime = activationTime;
    }

    public String getEndTime() {
        return endTime;
    }

    public void setEndTime(String endTime) {
        this.endTime = endTime;
    }

    public String getSignMode() {
        return signMode;
    }

    public void setSignMode(String signMode) {
        this.signMode = signMode;
    }

    public String getIssuerId() {
        return issuerId;
    }

    public void setIssuerId(String issuerId) {
        this.issuerId = issuerId;
    }

    public String getIssuerEntityId() {
        return issuerEntityId;
    }

    public void setIssuerEntityId(String issuerEntityId) {
        this.issuerEntityId = issuerEntityId;
    }

    public String getSignature() {
        return signature;
    }

    public void setSignature(String signature) {
        this.signature = signature;
    }

    public String getIdentityId() {
        return identityId;
    }

    public void setIdentityId(String identityId) {
        this.identityId = identityId;
    }

    public ContractStatus getStatus() {
        return status;
    }

    public void setStatus(ContractStatus status) {
        this.status = status;
    }

    public DataProductInfo getDataProductInfo() {
        return dataProductInfo;
    }

    public void setDataProductInfo(DataProductInfo dataProductInfo) {
        this.dataProductInfo = dataProductInfo;
    }

    public Strategy getStrategy() {
        return strategy;
    }

    public void setStrategy(Strategy strategy) {
        this.strategy = strategy;
    }

    public List<Signatory> getSignatureList() {
        return signatureList;
    }

    public void setSignatureList(List<Signatory> signatureList) {
        this.signatureList = signatureList;
    }

    public List<Constraint> getConstraints() {
        return constraints;
    }

    public void setConstraints(List<Constraint> constraints) {
        this.constraints = constraints;
    }

    public String getContractHash() {
        return contractHash;
    }

    public void setContractHash(String contractHash) {
        this.contractHash = contractHash;
    }

    public String getContractExpansionItem() {
        return contractExpansionItem;
    }

    public void setContractExpansionItem(String contractExpansionItem) {
        this.contractExpansionItem = contractExpansionItem;
    }
}
