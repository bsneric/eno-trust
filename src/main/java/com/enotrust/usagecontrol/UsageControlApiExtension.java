package com.enotrust.usagecontrol;

import com.enotrust.blockchain.evidence.EvidenceService;
import com.enotrust.contract.store.ContractStore;
import com.enotrust.usagecontrol.service.DecisionService;
import com.enotrust.usagecontrol.service.StrategyParser;
import com.enotrust.usagecontrol.store.StrategyStore;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

/**
 * 国标使用控制扩展：注册 4 个接口 + 辅助校验接口（使用控制技术要求 第 7 章）。
 *
 * <p>与 EDC 原生策略引擎（com.enotrust.policy）并存，不劫持 DSP 协商。
 * 存证服务可选，未注册时降级为本地 SM3 摘要并标注"待举证"。</p>
 *
 * <p>配置项：{@code edc.usagecontrol.signature.strict}（默认 false）——
 * 签名密码学严格校验；当前对端公钥未就绪，严格模式只标注待举证。</p>
 */
public class UsageControlApiExtension implements ServiceExtension {

    public static final String SETTING_STRICT_SIGNATURE = "edc.usagecontrol.signature.strict";

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Usage Control API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        boolean strict = context.getSetting(SETTING_STRICT_SIGNATURE, false);

        // 三处共享同一实例：异常中止联动合约状态；策略下发与交付闸门看到同一份策略。
        StrategyStore strategyStore = StrategyStore.shared();
        ContractStore contractStore = ContractStore.shared();
        StrategyParser parser = new StrategyParser();
        DecisionService decisionService = new DecisionService(strategyStore, contractStore);

        // EDC 0.18.0 getService() 未注册时抛异常，手动捕获降级。
        EvidenceService evidenceService = null;
        try {
            evidenceService = context.getService(EvidenceService.class);
        } catch (Exception e) {
            context.getMonitor().info("UsageControlApiExtension: EvidenceService 未注册，履约证明/中止将降级为本地摘要。");
        }

        webService.registerResource(new UsageControlApiController(
                strategyStore, contractStore, parser, decisionService, evidenceService, strict));

        context.getMonitor().info("UsageControlApiExtension: 使用控制 4 接口已注册于 /api；"
                + "策略下发 /strategySend（别名 /strategyIssuance）；辅助校验 /usageDecision；"
                + "签名严格模式=" + strict + "；链存证=" + (evidenceService != null ? "已启用" : "未启用（降级）"));
    }
}
