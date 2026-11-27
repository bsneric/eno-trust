package com.enotrust.contract.service;

import com.enotrust.blockchain.evidence.EvidenceRecord;
import com.enotrust.blockchain.evidence.EvidenceService;
import com.enotrust.contract.model.ContractStatus;
import com.enotrust.contract.model.Constraint;
import com.enotrust.contract.model.DataProductInfo;
import com.enotrust.contract.model.GbContract;
import com.enotrust.contract.model.Signatory;
import com.enotrust.contract.model.Strategy;
import com.enotrust.contract.store.ContractStore;
import com.fasterxml.jackson.databind.ObjectMapper;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 国标合约业务服务：6 个接口背后的状态机与存证逻辑。
 * <p>存证服务可为 null（edc.blockchain.evidence.enabled=false 时），此时备案
 * 只算 SM3 摘要并返回，明确标注"未上链"，不伪装成已存证。</p>
 */
public class ContractService {

    private final ContractStore store;
    private final ContractSignatureService signatureService;
    private final EvidenceService evidenceService;
    private final ObjectMapper mapper = new ObjectMapper();

    public ContractService(ContractStore store, ContractSignatureService signatureService, EvidenceService evidenceService) {
        this.store = store;
        this.signatureService = signatureService;
        this.evidenceService = evidenceService;
    }

    // ── 1. /contractCreate ──────────────────────────────────────────────
    public record CreateResult(boolean ok, String contractId, String code, String message) {
    }

    public CreateResult create(GbContract contract) {
        var verify = signatureService.verify(contract.canonicalJson(), contract.getSignature(),
                contract.getIdentityId());
        if (!verify.structurallyValid()) {
            return new CreateResult(false, contract.getContractId(), "1", "签名校验不通过: " + verify.detail());
        }
        // 提供了身份凭证（或显式开启严格模式）就意味着必须密码学验签通过：
        // 不能只凭"Base64 结构合规"就创建——那等于把未通过说成通过。
        boolean hasCredential = contract.getIdentityId() != null && !contract.getIdentityId().isBlank();
        if ((hasCredential || signatureService.isStrict()) && !verify.cryptoVerified()) {
            return new CreateResult(false, contract.getContractId(), "1",
                    (hasCredential ? "凭证验签失败" : "严格模式验签失败") + "，合约创建拒绝: " + verify.detail());
        }
        contract.setStatus(ContractStatus.CREATED);
        store.put(contract);
        return new CreateResult(true, contract.getContractId(), "0", verify.detail());
    }

    // ── 2. /contractNegotiate ───────────────────────────────────────────
    public record NegotiateResult(boolean ok, String code, String status, String message) {
    }

    /**
     * 协商：策略增删改查 + 签署列表累积。多次协商时合约状态保持 NEGOTIATING，
     * 收到 signatureList 且校验通过后转 SIGNED。
     */
    public NegotiateResult negotiate(String contractId, String contractName,
                                     DataProductInfo productInfo, Strategy strategy,
                                     List<Signatory> signatureList) {
        GbContract c = store.get(contractId);
        if (c == null) {
            return new NegotiateResult(false, "1", null, "合约不存在: " + contractId);
        }
        if (c.getStatus() != ContractStatus.CREATED && c.getStatus() != ContractStatus.NEGOTIATING) {
            return new NegotiateResult(false, "1", c.getStatus().name(), "当前状态不允许协商: " + c.getStatus().label());
        }
        if (contractName != null && !contractName.isBlank()) {
            c.setContractName(contractName);
        }
        if (productInfo != null) {
            c.setDataProductInfo(productInfo);
        }
        if (strategy != null) {
            c.setStrategy(strategy);
        }
        c.setStatus(ContractStatus.NEGOTIATING);

        if (signatureList != null && !signatureList.isEmpty()) {
            for (Signatory s : signatureList) {
                var verify = signatureService.verify(c.canonicalJson(), s.getSignature(),
                        s.getSignatoryEntityId());
                if (!verify.structurallyValid()) {
                    return new NegotiateResult(false, "1", c.getStatus().name(),
                            "签署方 " + s.getSignatoryEntityId() + " 签名无效: " + verify.detail());
                }
            }
            if (c.getSignatureList() == null) {
                c.setSignatureList(new ArrayList<>());
            }
            c.getSignatureList().addAll(signatureList);
            c.setStatus(ContractStatus.SIGNED);
            return new NegotiateResult(true, "0", c.getStatus().name(), "签署完成，合约生效");
        }
        return new NegotiateResult(true, "0", c.getStatus().name(), "协商更新已接受，等待签署");
    }

    // ── 3. /contractRegistrate ──────────────────────────────────────────
    public record RegistrateResult(boolean ok, String status, String contractHash, String message) {
    }

    /** 备案：SM3 摘要作为 contractHash；有链则上链，无链则标注未上链。 */
    public RegistrateResult registrate(String contractId, List<Constraint> constraints,
                                       List<Signatory> signatories, String signatoryTime) {
        GbContract c = store.get(contractId);
        if (c == null) {
            return new RegistrateResult(false, "1", null, "合约不存在: " + contractId);
        }
        if (c.getStatus() != ContractStatus.SIGNED && c.getStatus() != ContractStatus.EXECUTING) {
            return new RegistrateResult(false, "1", null, "只有已签署/履行中的合约可备案，当前=" + c.getStatus().label());
        }
        if (constraints != null) {
            c.setConstraints(constraints);
        }
        if (signatories != null && !signatories.isEmpty()) {
            c.setSignatureList(signatories);
        }

        String meta = c.canonicalJson();
        String hash = com.enotrust.blockchain.evidence.Sm3.hash(meta);
        c.setContractHash(hash);

        if (evidenceService != null) {
            EvidenceRecord record = new EvidenceRecord(
                    "CONTRACT_REGISTRATED", contractId, c.getIssuerId(),
                    System.currentTimeMillis(), toJson(meta));
            evidenceService.store(record);
            return new RegistrateResult(true, "0", hash, "备案成功并已上链");
        }
        return new RegistrateResult(true, "0", hash, "备案成功（SM3 摘要已生成，链存证未启用，待举证）");
    }

    // ── 4. /contractExecution ───────────────────────────────────────────
    public record ExecutionResult(boolean ok, String status, String message) {
    }

    /** 履行上报：记录已执行策略，状态转 EXECUTING。 */
    public ExecutionResult execute(String contractId, Strategy executedStrategy, String reportTime) {
        GbContract c = store.get(contractId);
        if (c == null) {
            return new ExecutionResult(false, "1", "合约不存在: " + contractId);
        }
        if (c.getStatus() != ContractStatus.SIGNED && c.getStatus() != ContractStatus.EXECUTING) {
            return new ExecutionResult(false, "1", "当前状态不允许履行上报: " + c.getStatus().label());
        }
        if (executedStrategy == null || executedStrategy.getStrategyId() == null) {
            return new ExecutionResult(false, "1", "已执行策略 id 为空");
        }
        c.setStatus(ContractStatus.EXECUTING);
        if (evidenceService != null) {
            EvidenceRecord record = new EvidenceRecord(
                    "CONTRACT_EXECUTED", contractId, c.getIssuerId(), System.currentTimeMillis(),
                    toJson(Map.of("executedStrategyId", executedStrategy.getStrategyId(),
                            "executedStrategyContent", nullToEmpty(executedStrategy.getStrategyContent()),
                            "reportTime", nullToEmpty(reportTime))));
            evidenceService.store(record);
        }
        return new ExecutionResult(true, "0", "履行上报成功");
    }

    // ── 5. /contractTerminate ───────────────────────────────────────────
    public record TerminateResult(boolean ok, String status, String message) {
    }

    public TerminateResult terminate(String contractId, String terminateType, String issueTime) {
        GbContract c = store.get(contractId);
        if (c == null) {
            return new TerminateResult(false, "1", "合约不存在: " + contractId);
        }
        if (c.getStatus() == ContractStatus.TERMINATED) {
            return new TerminateResult(false, "1", "合约已终止，不可重复解除");
        }
        if (!"01".equals(terminateType) && !"02".equals(terminateType)) {
            return new TerminateResult(false, "1", "解除类型非法（01 提前解除 / 02 到期解除）: " + terminateType);
        }
        c.setStatus(ContractStatus.TERMINATED);
        if (evidenceService != null) {
            EvidenceRecord record = new EvidenceRecord(
                    "CONTRACT_TERMINATED", contractId, c.getIssuerId(), System.currentTimeMillis(),
                    toJson(Map.of("terminateType", terminateType, "issueTime", nullToEmpty(issueTime))));
            evidenceService.store(record);
        }
        return new TerminateResult(true, "0", "合约已解除");
    }

    public GbContract get(String contractId) {
        return store.get(contractId);
    }

    private String toJson(Object obj) {
        try {
            return mapper.writeValueAsString(obj);
        } catch (Exception e) {
            return "{}";
        }
    }

    private static String nullToEmpty(String v) {
        return v == null ? "" : v;
    }
}
