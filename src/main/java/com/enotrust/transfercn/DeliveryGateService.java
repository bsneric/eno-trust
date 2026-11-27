package com.enotrust.transfercn;

import com.enotrust.contract.model.ContractStatus;
import com.enotrust.contract.model.GbContract;
import com.enotrust.contract.store.ContractStore;
import com.enotrust.usagecontrol.model.Decision;
import com.enotrust.usagecontrol.model.UsageStrategy;
import com.enotrust.usagecontrol.model.VerificationContext;
import com.enotrust.usagecontrol.service.DecisionService;
import com.enotrust.usagecontrol.store.StrategyStore;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 数据交付闸门：把数字合约状态与使用控制决策串进交付链路。
 *
 * <p>这是 M5 自评暴露的 P0 缺口的修复——此前 /api/data 只查本地授权码，
 * 不看合约、不调决策引擎，接口齐全但不合规。现在两道关：</p>
 * <ol>
 *   <li>{@link #authorize} 下发授权时：合约生效（SIGNED/EXECUTING）+ 策略已解析无冲突</li>
 *   <li>{@link #check} 每次交付时：合约仍未终止 + 本次行为通过四态决策</li>
 * </ol>
 *
 * <p><b>诚实边界</b>：CONDITIONAL 放行时把义务与待举证项原样带回响应，
 * 不把"有条件允许"伪装成"允许"；标准未定义合约类专用返回码，
 * 业务拒绝统一用 13000 并在 detail 里写明原因，记为国标意见。</p>
 */
public final class DeliveryGateService {

    private final ContractStore contractStore;
    private final StrategyStore strategyStore;
    private final DecisionService decisionService;

    public DeliveryGateService(ContractStore contractStore, StrategyStore strategyStore) {
        this.contractStore = contractStore;
        this.strategyStore = strategyStore;
        this.decisionService = new DecisionService(strategyStore, contractStore);
    }

    /** 闸门结论。 */
    public record GateResult(boolean pass, String code, String detail,
                             String contractId, String strategyId, String contractStatus,
                             String verdict, List<String> obligations, List<String> evidenceGap) {

        /** 附决策溯源的响应 data，供检查工具识别"这次交付确实过了闸门"。 */
        public Map<String, Object> toData() {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("complianceGate", pass ? "PASS" : "BLOCKED");
            d.put("contractId", contractId == null ? "" : contractId);
            d.put("contractStatus", contractStatus == null ? "" : contractStatus);
            d.put("strategyId", strategyId == null ? "" : strategyId);
            d.put("verdict", verdict == null ? "" : verdict);
            d.put("obligations", obligations == null ? List.of() : obligations);
            d.put("evidenceGap", evidenceGap == null ? List.of() : evidenceGap);
            return d;
        }
    }

    /**
     * 授权下发校验：合约必须生效，策略必须存在且解析通过。
     * 这里不跑行为决策——行为依赖当次请求上下文，留到 check() 做。
     */
    public GateResult authorize(String contractId, String strategyId) {
        if (contractId == null || contractId.isBlank() || strategyId == null || strategyId.isBlank()) {
            return blocked(null, null, null, "contractId 与 strategyId 为必填");
        }
        GbContract contract = contractStore.get(contractId);
        if (contract == null) {
            return blocked(contractId, strategyId, null, "数字合约不存在: " + contractId);
        }
        ContractStatus status = contract.getStatus();
        if (status != ContractStatus.SIGNED && status != ContractStatus.EXECUTING) {
            return blocked(contractId, strategyId, status.label(),
                    "数字合约尚未生效（当前 " + status.label() + "），仅 SIGNED/EXECUTING 可下发授权");
        }
        UsageStrategy strategy = strategyStore.active(contractId, strategyId);
        if (strategy == null) {
            return blocked(contractId, strategyId, status.label(),
                    "无生效策略（contractId=" + contractId + ", strategyId=" + strategyId + "）");
        }
        if (!strategy.isParsed() || !strategy.conflicts().isEmpty()) {
            return blocked(contractId, strategyId, status.label(),
                    "策略未解析或存在冲突，不可下发授权");
        }
        return new GateResult(true, "10000", "授权前置校验通过：" + status.label(),
                contractId, strategyId, status.label(), null, List.of(), List.of());
    }

    /**
     * 交付校验：合约未终止 + 本次行为通过四态决策。
     *
     * @param flipToExecuting 授权下发时为 false（不改状态）；实际交付时为 true（推进到履行中）
     */
    public GateResult check(TransferStore.Grant grant, VerificationContext ctx, boolean flipToExecuting) {
        if (grant == null) {
            return blocked(null, null, null, "授权记录不存在");
        }
        String contractId = grant.contractId();
        String strategyId = grant.strategyId();
        if (contractId == null || contractId.isBlank() || strategyId == null || strategyId.isBlank()) {
            // 关键：未绑定合约的遗留授权一律拒绝。此前 /transferGrant 手工登记
            // 再取数的路径正是 SC-05 不通过的根因，不能为了兼容演示继续放行。
            return blocked(contractId, strategyId, null,
                    "授权未绑定数字合约与策略，拒绝交付（SC-05：按数字合约交付）");
        }

        GbContract contract = contractStore.get(contractId);
        if (contract == null) {
            return blocked(contractId, strategyId, null, "数字合约不存在: " + contractId);
        }
        ContractStatus status = contract.getStatus();
        if (status == ContractStatus.TERMINATED) {
            return blocked(contractId, strategyId, status.label(), "数字合约已终止，拒绝交付");
        }
        if (status != ContractStatus.SIGNED && status != ContractStatus.EXECUTING) {
            return blocked(contractId, strategyId, status.label(),
                    "数字合约尚未生效（当前 " + status.label() + "），仅 SIGNED/EXECUTING 可交付");
        }

        // 交付时刷新为履行中——让合约状态反映真实交付，而不是一直停在已签署。
        if (flipToExecuting && status == ContractStatus.SIGNED) {
            contract.setStatus(ContractStatus.EXECUTING);
        }
        String statusLabel = flipToExecuting ? ContractStatus.EXECUTING.label() : status.label();

        Decision d = decisionService.decide(contractId, strategyId, ctx);
        String verdict = d.verdict().label();
        if (d.verdict() == Decision.Verdict.DENIED || d.verdict() == Decision.Verdict.DEFAULT_DENIED) {
            return blocked(contractId, strategyId, statusLabel,
                    verdict + "：" + d.reason(), verdict, d.obligations(), d.evidenceGap());
        }

        // ALLOWED / CONDITIONAL 都放行；CONDITIONAL 的义务与 gap 必须原样带回。
        return new GateResult(true, "10000", "交付闸门通过：" + verdict,
                contractId, strategyId, statusLabel,
                verdict, d.obligations(), d.evidenceGap());
    }

    public GateResult check(TransferStore.Grant grant, VerificationContext ctx) {
        return check(grant, ctx, true);
    }

    private static GateResult blocked(String contractId, String strategyId, String status, String detail) {
        return blocked(contractId, strategyId, status, detail, null, List.of(), List.of());
    }

    private static GateResult blocked(String contractId, String strategyId, String status, String detail,
                                      String verdict, List<String> obligations, List<String> gaps) {
        return new GateResult(false, "13000", detail, contractId, strategyId, status,
                verdict, obligations, gaps);
    }

    /** 从交付请求构造行为校验上下文；缺省项交给决策引擎标"待举证"，不猜。 */
    public static VerificationContext contextFrom(Map<String, String> headers, Map<String, Object> body) {
        VerificationContext ctx = new VerificationContext();
        ctx.setConnectorId(str(headers.get("issuerConnectorId")));
        ctx.setDataProductId(str(headers.get("productId")));
        ctx.setProtocol("HTTP"); // 当前默认 web context 未启用 TLS，不伪装成 HTTPS
        ctx.setRequestTime(Instant.now().toString());

        if (body != null) {
            ctx.setSubjectId(str(body.get("subjectId")));
            ctx.setSubjectRole(str(body.get("subjectRole")));
            ctx.setConnectorId(first(str(body.get("connectorId")), ctx.getConnectorId()));
            ctx.setApplicationId(str(body.get("applicationId")));
            ctx.setAlgorithmId(str(body.get("algorithmId")));
            ctx.setOperation(first(str(body.get("operation")), "view"));
            ctx.setRequestTime(first(str(body.get("requestTime")), ctx.getRequestTime()));
            ctx.setRegion(str(body.get("region")));
            ctx.setEnvironment(str(body.get("environment")));
            ctx.setDataState(str(body.get("dataState")));
            Object enc = body.get("encryptedChannel");
            if (enc instanceof Boolean b) {
                ctx.setEncryptedChannel(b);
            }
            Object count = body.get("usageCount");
            if (count instanceof Number n) {
                ctx.setUsageCount(n.intValue());
            }
        }
        return ctx;
    }

    private static String first(String a, String b) {
        return a == null || a.isBlank() ? b : a;
    }

    private static String str(Object o) {
        return o == null ? null : o.toString();
    }
}
