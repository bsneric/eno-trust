package com.enotrust.delivery;

import com.enotrust.gbapi.GbReturnCode;
import com.enotrust.transfercn.TransferStore;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 演示数据源：正文来自进程内 {@link TransferStore} 的 payload 表。
 *
 * <p>保留它是为了让离线回归与现场演示不依赖外部数据源。它取到的每一个字节都是
 * 之前某次请求手工塞进去的，所以响应里必须标 {@code IN_PROCESS_DEMO}——
 * 检查工具看到这个来源就不应该判"交付正文来自真实数据源"。</p>
 */
public final class DemoDeliverySource implements DeliverySource {

    private final TransferStore store;

    public DemoDeliverySource(TransferStore store) {
        this.store = store;
    }

    @Override
    public String mode() {
        return MODE_DEMO;
    }

    @Override
    public Fetched fetch(String productId, String participantId, String agreementId)
            throws DeliverySourceUnavailable {
        String payload = store.payload(productId);
        if (payload == null) {
            // 演示模式下正文缺失仍是失败：宁可让调用方看到 13000，
            // 也不要返回一个空 body 让"交付成功"看起来成立。
            throw new DeliverySourceUnavailable(GbReturnCode.UNKNOWN,
                    "演示数据源中没有该数据产品的正文: " + productId
                            + "（可先经 /transferAuthorize 的 payload 字段写入）");
        }
        return new Fetched(payload.getBytes(StandardCharsets.UTF_8),
                "application/json", "IN_PROCESS_DEMO", "", productId);
    }

    @Override
    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("configuredMode", MODE_DEMO);
        m.put("activeSource", "IN_PROCESS_DEMO");
        m.put("demoPayloads", store.payloadCount());
        m.put("detail", "gb.delivery.source=demo，交付正文读进程内演示数据，不代表真实数据源");
        return m;
    }
}
