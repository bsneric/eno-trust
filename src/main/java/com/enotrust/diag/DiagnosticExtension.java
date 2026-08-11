package com.enotrust.diag;

import org.eclipse.edc.connector.controlplane.transfer.spi.flow.DataFlowController;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

/**
 * 诊断扩展：启动时打印 DataFlowController 的实际实现类，用于排查数据流控制器装配问题。
 * 注：本文件由编译产物反编译重建（2026-08-07，原文件意外丢失），逻辑与字节码一致。
 */
public class DiagnosticExtension implements ServiceExtension {

    @Inject
    private DataFlowController dataFlowController;

    @Override
    public void initialize(ServiceExtensionContext context) {
        var controllerName = dataFlowController == null ? "NULL" : dataFlowController.getClass().getName();
        context.getMonitor().info("=== DIAG DataFlowController: " + controllerName);
    }
}
