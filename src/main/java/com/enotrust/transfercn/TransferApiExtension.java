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

    private static final TransferStore SHARED = new TransferStore();

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Transfer API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        webService.registerResource(new TransferApiController(SHARED));
        context.getMonitor().info("TransferApiExtension: 国标数据交付接口已注册于 /api；"
                + "演示授权=" + SHARED.size());
    }

    public static TransferStore sharedTransfer() {
        return SHARED;
    }
}
