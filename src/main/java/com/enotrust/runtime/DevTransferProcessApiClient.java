package com.enotrust.runtime;

import org.eclipse.edc.connector.dataplane.spi.DataFlow;
import org.eclipse.edc.connector.dataplane.spi.port.TransferProcessApiClient;
import org.eclipse.edc.spi.response.StatusResult;

/**
 * 开发阶段使用的 {@link TransferProcessApiClient} 桩实现。
 * <p>
 * 当数据平面框架在开发模式下需要此服务时，提供默认的空操作响应。
 * 生产环境应替换为完整的信号发送实现。
 * </p>
 */
public class DevTransferProcessApiClient implements TransferProcessApiClient {

    @Override
    public StatusResult<Void> completed(DataFlow flow) {
        return StatusResult.success();
    }

    @Override
    public StatusResult<Void> failed(DataFlow flow, String errorMessage) {
        return StatusResult.success();
    }

    @Override
    public StatusResult<Void> provisioned(DataFlow flow) {
        return StatusResult.success();
    }
}
