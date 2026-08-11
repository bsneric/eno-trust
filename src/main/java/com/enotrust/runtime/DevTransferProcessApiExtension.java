package com.enotrust.runtime;

import org.eclipse.edc.connector.dataplane.spi.port.TransferProcessApiClient;
import org.eclipse.edc.runtime.metamodel.annotation.Provides;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * 开发阶段扩展，注册 {@link DevTransferProcessApiClient} 供数据平面框架使用。
 * <p>
 * 解决 {@code DataPlaneFrameworkExtension} 要求 {@code TransferProcessApiClient} 但无模块提供的依赖注入错误。
 * 生产环境应替换为完整的信号发送扩展（如 {@code data-plane-signaling-client} + {@code transfer-data-plane-signaling}）。
 * </p>
 */
@Provides(TransferProcessApiClient.class)
public class DevTransferProcessApiExtension implements ServiceExtension {

    @Override
    public void initialize(ServiceExtensionContext context) {
        context.getMonitor().info("DevTransferProcessApiExtension: Registering dev TransferProcessApiClient stub.");
        context.registerService(TransferProcessApiClient.class, new DevTransferProcessApiClient());
    }
}
