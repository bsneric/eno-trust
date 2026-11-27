package com.enotrust.transfercn;

import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

/**
 * 国标数据交付扩展（NDI—TR—2025—05 第 7.3 节 + 附录 B）。
 *
 * <p>四个接口注册于 /api：/data、/batchPush、/batchPull、/transferNegotiate。
 * 与 EDC 原生 TransferProcess + DPS 双栈并存，不替换数据面。</p>
 */
public class TransferApiExtension implements ServiceExtension {

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Transfer API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        // 必须用 TransferStore.shared()：此前这里另 new 了一个实例，
        // 与授权接口看到的不是同一份数据——和 ContractStore 踩过的是同一个坑。
        TransferStore store = TransferStore.shared();
        var gate = new com.enotrust.transfercn.DeliveryGateService(
                com.enotrust.contract.store.ContractStore.shared(),
                com.enotrust.usagecontrol.store.StrategyStore.shared());
        webService.registerResource(new TransferApiController(store, gate));
        context.getMonitor().info("TransferApiExtension: 国标数据交付接口已注册于 /api；"
                + "合约+策略闸门已启用；授权=" + store.size());
    }

    public static TransferStore sharedTransfer() {
        return TransferStore.shared();
    }
}
