package com.enotrust.transfer;

import org.eclipse.edc.connector.controlplane.asset.spi.index.AssetIndex;
import org.eclipse.edc.connector.controlplane.transfer.spi.flow.DataFlowController;
import org.eclipse.edc.connector.controlplane.transfer.spi.types.DataAddressStore;
import org.eclipse.edc.connector.dataplane.spi.manager.DataPlaneManager;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Provider;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * 提供自定义 DataFlowController，覆盖 0.18 有缺陷的 DataPlaneSignalingFlowController。
 * <p>
 * @Inject 已有的 DataFlowController 建立依赖，确保本扩展在 DataPlaneSignalingFlowControllerExtension
 * 之后初始化，@Provider 后注册覆盖它。Consumer Pull 时绕开有缺陷的 HTTP signaling client：
 * Consumer 端返回成功推进传输，Provider 端用 EndpointDataReferenceService 生成 EDR（懒加载，
 * 避免 initialize 时序导致 required 注入失败）。
 * </p>
 */
public class CustomFlowControllerExtension implements ServiceExtension {

    @Inject
    private DataFlowController existingDataFlowController;

    @Inject
    private DataPlaneManager dataPlaneManager;

    @Inject
    private DataAddressStore dataAddressStore;

    @Inject
    private AssetIndex assetIndex;

    private ServiceExtensionContext context;

    @Override
    public void initialize(ServiceExtensionContext context) {
        this.context = context;
    }

    @Provider
    public DataFlowController dataFlowController() {
        return new CustomPullFlowController(dataPlaneManager, dataAddressStore, assetIndex, context);
    }
}
