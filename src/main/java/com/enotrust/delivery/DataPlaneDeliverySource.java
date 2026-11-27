package com.enotrust.delivery;

import com.enotrust.gbapi.GbReturnCode;
import org.eclipse.edc.connector.controlplane.asset.spi.domain.Asset;
import org.eclipse.edc.connector.controlplane.asset.spi.index.AssetIndex;
import org.eclipse.edc.connector.dataplane.spi.DataFlow;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSink;
import org.eclipse.edc.connector.dataplane.spi.pipeline.DataSource;
import org.eclipse.edc.connector.dataplane.spi.pipeline.PipelineService;
import org.eclipse.edc.connector.dataplane.spi.pipeline.StreamResult;
import org.eclipse.edc.spi.monitor.Monitor;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.spi.types.domain.DataAddress;
import org.eclipse.edc.spi.types.domain.transfer.FlowType;
import org.eclipse.edc.spi.types.domain.transfer.TransferType;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 真实数据源：交付正文由 EDC 数据面管线从资产声明的数据地址取。
 *
 * <p>链路是：{@code productId → AssetIndex.findById → Asset.dataAddress}，
 * 据此构造 {@link DataFlow}，交给 {@link PipelineService#transfer} 跑数据面的
 * {@code DataSource} 管线（如 {@code HttpData} 由 {@code HttpDataSource} 直连后端起 HTTP），
 * 由一个收集型 {@link DataSink} 把流读成字节返回。</p>
 *
 * <p>这样数据产品"是什么、从哪来"由资产管理面决定，接口只是把它取出来；
 * 换数据源不需要改交付代码，也不会再出现"返回的正文和资产无关"的情况。</p>
 *
 * <p><b>诚实边界</b>：这里没有走数据面的 public API 令牌通道——本运行时未装配
 * {@code data-plane-public-api}，EDR 的 endpoint 没有接收方。因此
 * {@link CustomPullFlowController} 签发的 EDR 对标准 DSP 消费者当前不可用，
 * 国标交付走的是本文这条进程内管线。两者共用同一份资产数据地址，取数语义一致。</p>
 */
public final class DataPlaneDeliverySource implements DeliverySource {

    private final ServiceExtensionContext context;
    private final Monitor monitor;
    private final int timeoutSeconds;
    private final long maxBytes;
    private final String defaultDestinationType;

    private volatile AssetIndex assetIndex;
    private volatile boolean assetIndexTried;
    private volatile PipelineService pipeline;
    private volatile boolean pipelineTried;

    private final AtomicLong fetchCount = new AtomicLong();
    private final AtomicLong successCount = new AtomicLong();
    private final AtomicLong failureCount = new AtomicLong();
    private final AtomicReference<Map<String, Object>> lastFetch = new AtomicReference<>(Map.of());
    private final AtomicReference<Map<String, Object>> lastSuccess = new AtomicReference<>(Map.of());

    public DataPlaneDeliverySource(ServiceExtensionContext context, int timeoutSeconds,
                                   long maxBytes, String defaultDestinationType) {
        this.context = context;
        this.monitor = context.getMonitor();
        this.timeoutSeconds = timeoutSeconds;
        this.maxBytes = maxBytes;
        this.defaultDestinationType = defaultDestinationType == null || defaultDestinationType.isBlank()
                ? "HttpData" : defaultDestinationType;
    }

    @Override
    public String mode() {
        return MODE_EDC;
    }

    /** 扩展初始化顺序不保证这两个服务已注册，首次交付时再解析。 */
    private AssetIndex resolveAssetIndex() {
        if (!assetIndexTried) {
            synchronized (this) {
                if (!assetIndexTried) {
                    assetIndex = context.getService(AssetIndex.class, true);
                    assetIndexTried = true;
                    if (assetIndex == null) {
                        monitor.severe("DataPlaneDeliverySource: gb.delivery.source=edc，"
                                + "但 AssetIndex 服务不可用。交付将返回 12005，不回落演示数据。");
                    }
                }
            }
        }
        return assetIndex;
    }

    private PipelineService resolvePipeline() {
        if (!pipelineTried) {
            synchronized (this) {
                if (!pipelineTried) {
                    pipeline = context.getService(PipelineService.class, true);
                    pipelineTried = true;
                    if (pipeline == null) {
                        monitor.severe("DataPlaneDeliverySource: gb.delivery.source=edc，"
                                + "但数据面 PipelineService 不可用。交付将返回 12005。");
                    }
                }
            }
        }
        return pipeline;
    }

    @Override
    public Fetched fetch(String productId, String participantId, String agreementId)
            throws DeliverySourceUnavailable {
        long t0 = System.nanoTime();
        fetchCount.incrementAndGet();
        try {
            Fetched f = doFetch(productId, participantId, agreementId);
            successCount.incrementAndGet();
            record(productId, "SUCCESS", f.source(), f.dataAddressType(),
                    f.body().length, t0, null);
            return f;
        } catch (DeliverySourceUnavailable e) {
            failureCount.incrementAndGet();
            record(productId, "FAILED", "", "", 0, t0, e.getMessage());
            throw e;
        }
    }

    private Fetched doFetch(String productId, String participantId, String agreementId)
            throws DeliverySourceUnavailable {
        AssetIndex idx = resolveAssetIndex();
        if (idx == null) {
            throw new DeliverySourceUnavailable(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "gb.delivery.source=edc，但 AssetIndex 服务不可用，无法定位数据产品");
        }
        Asset asset = idx.findById(productId);
        if (asset == null) {
            throw new DeliverySourceUnavailable(GbReturnCode.UNKNOWN,
                    "资产管理面不存在该数据产品: " + productId
                            + "（请先在 POST /management/v4/assets 登记资产，国标目录与交付都读同一份资产）");
        }
        DataAddress source = asset.getDataAddress();
        if (source == null || source.getType() == null) {
            throw new DeliverySourceUnavailable(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "资产未声明数据地址: " + productId);
        }

        PipelineService ps = resolvePipeline();
        if (ps == null) {
            throw new DeliverySourceUnavailable(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "gb.delivery.source=edc，但数据面管线不可用");
        }

        String flowId = UUID.randomUUID().toString();
        // destination 只为满足 DataFlow 结构；本次走 transfer(request, sink)，
        // 由调用方直接给出 sink，不参与数据面 sink 工厂的匹配。
        DataAddress destination = DataAddress.Builder.newInstance()
                .type(defaultDestinationType)
                .build();
        var flow = DataFlow.Builder.newInstance()
                .id(flowId)
                .source(source)
                .destination(destination)
                .transferType(new TransferType(source.getType(), FlowType.PULL))
                .assetId(productId)
                .participantId(participantId == null ? "" : participantId)
                .agreementId(agreementId == null ? "" : agreementId)
                .build();

        CollectingSink sink = new CollectingSink(maxBytes);
        StreamResult<Object> result;
        try {
            result = ps.transfer(flow.toRequest(), sink)
                    .get(timeoutSeconds, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new DeliverySourceUnavailable(GbReturnCode.SERVICE_BUSY,
                    "数据面取数超时（" + timeoutSeconds + "s）：数据地址类型 " + source.getType());
        } catch (ExecutionException e) {
            Throwable c = e.getCause() == null ? e : e.getCause();
            throw new DeliverySourceUnavailable(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "数据面取数异常：" + describe(c), c);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new DeliverySourceUnavailable(GbReturnCode.SERVICE_BUSY, "数据面取数被中断");
        } catch (RuntimeException e) {
            // 数据面的 DataSource 实现在 IO 失败时抛非受检的 EdcException（不返回 StreamResult），
            // 会在 transfer 调用栈里同步冒出来。这里兜住，否则一个连不上的数据源
            // 会变成 500 而不是国标返回码——调用方无法区分"服务炸了"和"数据源不可达"。
            monitor.severe("DataPlaneDeliverySource: 数据面取数抛出未受检异常", e);
            throw new DeliverySourceUnavailable(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "数据面取数异常：" + describe(e), e);
        }

        if (result == null || result.failed() || !sink.completed()) {
            String detail = result == null
                    ? "数据面未返回结果"
                    : (result.failed() ? result.getFailureDetail() : sink.error());
            throw new DeliverySourceUnavailable(GbReturnCode.INTERFACE_UNAVAILABLE,
                    "数据面未取到数据：" + (detail == null || detail.isBlank() ? "未知原因" : detail));
        }

        return new Fetched(sink.bytes(), sink.mediaType(), "EDC_DATA_PLANE",
                source.getType(), asset.getId());
    }

    /** 异常摘要：类名 + 消息，消息为空时退回原因的消息。用于返回码 detail 与日志。 */
    private static String describe(Throwable t) {
        if (t == null) {
            return "未知异常";
        }
        String msg = t.getMessage();
        if (msg == null || msg.isBlank()) {
            Throwable cause = t.getCause();
            msg = cause == null ? ""
                    : (cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage());
        }
        return t.getClass().getSimpleName() + (msg == null || msg.isBlank() ? "" : " " + msg);
    }

    private void record(String productId, String result, String source, String dataAddressType,
                        long bytes, long startNanos, String error) {        Map<String, Object> m = new LinkedHashMap<>();
        m.put("at", System.currentTimeMillis());
        m.put("productId", productId);
        m.put("result", result);
        m.put("source", source);
        m.put("dataAddressType", dataAddressType);
        m.put("bytes", bytes);
        m.put("durationMs", Math.max(0, (System.nanoTime() - startNanos) / 1_000_000));
        if (error != null) {
            m.put("error", error);
        }
        lastFetch.set(m);
        if ("SUCCESS".equals(result)) {
            lastSuccess.set(m);
        }
    }

    @Override
    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        boolean idxOk = resolveAssetIndex() != null;
        boolean pipeOk = resolvePipeline() != null;
        m.put("configuredMode", MODE_EDC);
        m.put("activeSource", idxOk && pipeOk ? "EDC_DATA_PLANE" : "UNAVAILABLE");
        m.put("assetIndexAvailable", idxOk);
        m.put("pipelineServiceAvailable", pipeOk);
        m.put("supportDataSourceTypes", pipeOk ? pipeline.supportedSourceTypes() : java.util.Set.of());
        m.put("fetchCount", fetchCount.get());
        m.put("successCount", successCount.get());
        m.put("failureCount", failureCount.get());
        m.put("lastFetch", lastFetch.get());
        m.put("lastSuccess", lastSuccess.get());
        m.put("timeoutSeconds", timeoutSeconds);
        m.put("maxBytes", maxBytes);
        return m;
    }

    /**
     * 收集型数据汇：把 {@link DataSource} 的部件流读进内存。
     *
     * <p>数据面原本的汇是"推进 HTTP 端点"或"写文件"，这里换成"读成字节返回"，
     * 供同步的国标交付接口使用。大小上限是硬的：超限直接失败，
     * 不截断——截断的正文比失败更难被发现。</p>
     */
    private static final class CollectingSink implements DataSink {

        private final long maxBytes;
        private final ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        private volatile byte[] bytes;
        private volatile String mediaType;
        private volatile String error;

        CollectingSink(long maxBytes) {
            this.maxBytes = maxBytes;
        }

        @Override
        public CompletableFuture<StreamResult<Object>> transfer(DataSource source) {
            StreamResult<java.util.stream.Stream<DataSource.Part>> opened;
            try {
                // 数据源的 openPartStream 在 IO 失败时会抛非受检异常而不是返回 StreamResult，
                // 必须在这里兜住，否则异常会穿过管线把 12005 变成 500。
                opened = source.openPartStream();
            } catch (RuntimeException e) {
                error = describe(e);
                return CompletableFuture.completedFuture(StreamResult.error(error));
            }
            if (opened == null || opened.failed()) {
                error = opened == null ? "数据源未返回部件流" : opened.getFailureDetail();
                return CompletableFuture.completedFuture(StreamResult.error(error));
            }
            try (var parts = opened.getContent()) {
                var it = parts.iterator();
                while (it.hasNext()) {
                    DataSource.Part part = it.next();
                    if (mediaType == null && part.mediaType() != null) {
                        mediaType = part.mediaType();
                    }
                    try (InputStream in = part.openStream()) {
                        byte[] chunk = new byte[8192];
                        int n;
                        while ((n = in.read(chunk)) > 0) {
                            if (buffer.size() + (long) n > maxBytes) {
                                error = "交付正文超过上限 " + maxBytes + " 字节";
                                return CompletableFuture.completedFuture(StreamResult.error(error));
                            }
                            buffer.write(chunk, 0, n);
                        }
                    }
                }
                bytes = buffer.toByteArray();
                return CompletableFuture.completedFuture(StreamResult.success(bytes));
            } catch (Exception e) {
                error = e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " " + e.getMessage());
                return CompletableFuture.completedFuture(StreamResult.error(error));
            }
        }

        boolean completed() {
            return bytes != null;
        }

        byte[] bytes() {
            return bytes == null ? new byte[0] : bytes;
        }

        String mediaType() {
            return mediaType == null ? "" : mediaType;
        }

        String error() {
            return error;
        }
    }
}
