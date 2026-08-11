package com.enotrust.transfer;

import org.eclipse.edc.connector.controlplane.asset.spi.domain.Asset;
import org.eclipse.edc.connector.controlplane.asset.spi.index.AssetIndex;
import org.eclipse.edc.connector.controlplane.transfer.spi.flow.DataFlowController;
import org.eclipse.edc.connector.controlplane.transfer.spi.types.DataAddressStore;
import org.eclipse.edc.connector.controlplane.transfer.spi.types.DataFlowResponse;
import org.eclipse.edc.connector.controlplane.transfer.spi.types.TransferProcess;
import org.eclipse.edc.connector.dataplane.spi.DataFlow;
import org.eclipse.edc.connector.dataplane.spi.manager.DataPlaneManager;
import org.eclipse.edc.policy.model.Policy;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.response.StatusResult;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.spi.types.domain.transfer.FlowType;
import org.eclipse.edc.spi.types.domain.transfer.TransferType;

import java.util.Set;

import static org.eclipse.edc.spi.response.ResponseStatus.FATAL_ERROR;

/**
 * 自定义数据流控制器：绕开 EDC 0.18 有缺陷的 {@code DataPlaneSignalingFlowController}。
 * <p>
 * 0.18 的 DataPlaneSignalingClient 序列化 signaling 消息无 JSON-LD @type，导致 Consumer Pull
 * 在 Consumer 端 prepare 时 400 missing @context。本控制器对 Consumer Pull（HttpData-PULL）：
 * <ul>
 *   <li>Consumer 端（type=CONSUMER）：直接返回成功，让传输推进，绕过 HTTP signaling</li>
 *   <li>Provider 端（type=PROVIDER）：用 {@link EndpointDataReferenceService} 直接生成 EDR，绕过有缺陷的 client</li>
 * </ul>
 * </p>
 */
public class CustomPullFlowController implements DataFlowController {

    private static final Set<String> SUPPORTED = Set.of("HttpData-PULL");

    private final DataPlaneManager dataPlaneManager;
    private final DataAddressStore dataAddressStore;
    private final AssetIndex assetIndex;
    private final ServiceExtensionContext context;
    private final Monitor monitor;

    public CustomPullFlowController(DataPlaneManager dataPlaneManager, DataAddressStore dataAddressStore,
                                    AssetIndex assetIndex, ServiceExtensionContext context) {
        this.dataPlaneManager = dataPlaneManager;
        this.dataAddressStore = dataAddressStore;
        this.assetIndex = assetIndex;
        this.context = context;
        this.monitor = context.getMonitor();
    }

    @Override
    public boolean canHandle(TransferProcess transferProcess) {
        return transferProcess.getTransferType() != null && SUPPORTED.contains(transferProcess.getTransferType());
    }

    @Override
    public StatusResult<DataFlowResponse> prepare(TransferProcess transferProcess, Policy policy) {
        if (transferProcess.getType() == TransferProcess.Type.CONSUMER) {
            // Consumer 端：返回空响应让传输继续（绕开有缺陷的 HTTP signaling client）
            return StatusResult.success(DataFlowResponse.Builder.newInstance().build());
        }

        // Provider 端：直接用 DataPlaneAuthorizationService(EndpointDataReferenceService) 生成 EDR
        return generateEdr(transferProcess, policy);
    }

    @Override
    public StatusResult<DataFlowResponse> start(TransferProcess transferProcess, Policy policy) {
        if (transferProcess.getType() == TransferProcess.Type.CONSUMER) {
            return StatusResult.success(DataFlowResponse.Builder.newInstance().build());
        }
        // Provider 端 start：生成 EDR
        return generateEdr(transferProcess, policy);
    }

    private StatusResult<DataFlowResponse> generateEdr(TransferProcess transferProcess, Policy policy) {
        // DataPlaneAuthorizationServiceImpl 同时实现 EndpointDataReferenceService，但只按 DataPlaneAuthorizationService 注册，故经该接口强转获取
        var authorizationService = context.getService(org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService.class, true);
        if (!(authorizationService instanceof org.eclipse.edc.connector.dataplane.spi.edr.EndpointDataReferenceService endpointDataReferenceService)) {
            return StatusResult.failure(FATAL_ERROR, "EndpointDataReferenceService not available");
        }
        var source = assetIndex.findById(transferProcess.getAssetId()).getDataAddress();
        var dataFlow = DataFlow.Builder.newInstance()
                .id(transferProcess.getId())
                .source(source)
                .transferType(new TransferType("HttpData", FlowType.PULL))
                .participantId(policy.getAssignee())
                .agreementId(transferProcess.getContractId())
                .assetId(transferProcess.getAssetId())
                .build();

        var result = endpointDataReferenceService.createEndpointDataReference(dataFlow);
        if (result.failed()) {
            monitor.warning("CustomPullFlowController createEndpointDataReference failed: " + result.getFailureDetail());
            return StatusResult.failure(FATAL_ERROR, result.getFailureDetail());
        }
        var edr = result.getContent();
        return StatusResult.success(DataFlowResponse.Builder.newInstance().dataAddress(edr).build());
    }

    @Override
    public StatusResult<Void> suspend(TransferProcess transferProcess) {
        return StatusResult.success();
    }

    @Override
    public StatusResult<DataFlowResponse> resume(TransferProcess transferProcess) {
        return StatusResult.failure(FATAL_ERROR, "Resume not supported");
    }

    @Override
    public StatusResult<Void> terminate(TransferProcess transferProcess) {
        return StatusResult.success();
    }

    @Override
    public StatusResult<Void> started(TransferProcess transferProcess) {
        return StatusResult.success();
    }

    @Override
    public StatusResult<Void> completed(TransferProcess transferProcess) {
        return StatusResult.success();
    }

    @Override
    public Set<String> transferTypesFor(Asset asset) {
        return SUPPORTED;
    }

    @Override
    public Set<String> transferTypesFor(String assetId) {
        return SUPPORTED;
    }
}
