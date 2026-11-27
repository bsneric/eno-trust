package com.enotrust.delivery;

import java.util.Map;

/**
 * 交付正文的数据来源。
 *
 * <p>国标数据接口（NDI—TR—2025—05 附录 B.1/B.2、B.5/B.6）返回的报文正文，
 * 到底是从哪儿取出来的，必须是一个可以指认的地方，而不是"进程里有人塞过一个字符串"。
 * 这里把这件事收成一个接口，两种实现：</p>
 *
 * <ul>
 *   <li>{@link DemoDeliverySource}：读进程内 map，仅用于离线回归。</li>
 *   <li>{@link DataPlaneDeliverySource}：按数据产品的资产声明，经 EDC 数据面管线取数。</li>
 * </ul>
 *
 * <p><b>不静默降级</b>：配置指向真实数据面却取不到数时抛
 * {@link DeliverySourceUnavailable}，由调用方转成明确返回码。
 * 回落演示数据会让一次"成功交付"变成假证据，比直接失败危险得多。</p>
 */
public interface DeliverySource {

    String MODE_DEMO = "demo";
    String MODE_EDC = "edc";

    /** 当前配置模式：{@code demo} 或 {@code edc}。 */
    String mode();

    /**
     * 取数据产品的交付正文。
     *
     * @param productId     数据产品标识（等于资产 id）
     * @param participantId 调用方连接器标识，用于数据面链路归属
     * @param agreementId   本次交付所依据的合约标识
     */
    Fetched fetch(String productId, String participantId, String agreementId)
            throws DeliverySourceUnavailable;

    /** 供能力接口与运维排查：说清当前正文到底从哪来、最近一次取数结果如何。 */
    Map<String, Object> snapshot();

    /**
     * 取到的一次正文。
     *
     * @param body            正文字节
     * @param contentType     数据源声明的内容类型，未知为空串
     * @param source          来源标识，如 {@code EDC_DATA_PLANE} / {@code IN_PROCESS_DEMO}
     * @param dataAddressType 资产数据地址类型，如 {@code HttpData}；演示模式为空串
     * @param assetId         命中的资产标识；演示模式为产品标识
     */
    record Fetched(byte[] body, String contentType, String source,
                   String dataAddressType, String assetId) { }

    /** 数据源不可用或取数失败。{@code code} 是国标五位返回码，调用方直接透出。 */
    final class DeliverySourceUnavailable extends Exception {

        private final String code;

        public DeliverySourceUnavailable(String code, String message) {
            super(message);
            this.code = code;
        }

        public DeliverySourceUnavailable(String code, String message, Throwable cause) {
            super(message, cause);
            this.code = code;
        }

        public String code() {
            return code;
        }
    }
}
