package com.enotrust.transfercn;

import com.enotrust.delivery.DataPlaneDeliverySource;
import com.enotrust.delivery.DeliverySource;
import com.enotrust.delivery.DemoDeliverySource;
import com.enotrust.delivery.SpillStore;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.util.Locale;

/**
 * 国标数据交付扩展（NDI—TR—2025—05 第 7.3 节 + 附录 B）。
 *
 * <p>四个接口注册于 /api：/data、/batchPush、/batchPull、/transferNegotiate。
 * 与 EDC 原生 TransferProcess + DPS 双栈并存，不替换数据面。</p>
 *
 * <p>交付正文的数据来源由 {@code gb.delivery.source} 决定：</p>
 * <ul>
 *   <li>{@code demo}（默认）：进程内演示数据，用于离线回归；</li>
 *   <li>{@code edc}：按数据产品的资产声明经 EDC 数据面管线取数。</li>
 * </ul>
 *
 * <p>未知取值直接启动失败，不按 demo 兜底——拼错一个词就静默跑演示数据，
 * 是最难发现的一类事故。</p>
 */
public class TransferApiExtension implements ServiceExtension {

    private static DeliverySource SOURCE;
    private static SpillStore SPILL;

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

        String mode = context.getSetting("gb.delivery.source", DeliverySource.MODE_DEMO)
                .trim().toLowerCase(Locale.ROOT);
        SOURCE = switch (mode) {
            case DeliverySource.MODE_DEMO -> new DemoDeliverySource(store);
            case DeliverySource.MODE_EDC -> new DataPlaneDeliverySource(
                    context,
                    parseInt(context.getSetting("gb.delivery.timeout.seconds", "30"), 30),
                    parseLong(context.getSetting("gb.delivery.maxBytes", "33554432"), 32L * 1024 * 1024),
                    context.getSetting("gb.delivery.destination.type", "HttpData"));
            default -> throw new IllegalArgumentException(
                    "gb.delivery.source=" + mode + " 非法，只接受 demo 或 edc。"
                            + "拒绝按 demo 兜底：配置写错时静默跑演示数据会污染符合性证据");
        };

        boolean spillEnabled = Boolean.parseBoolean(
                context.getSetting("gb.delivery.spill.enabled", "true"));
        SPILL = new SpillStore(context.getSetting("gb.delivery.spill.dir", "data/spill"),
                spillEnabled, context.getMonitor());

        webService.registerResource(new TransferApiController(store, gate, SOURCE, SPILL));
        context.getMonitor().info("TransferApiExtension: 国标数据交付接口已注册于 /api；"
                + "合约+策略闸门已启用；交付数据源=" + mode
                + (DeliverySource.MODE_EDC.equals(mode)
                        ? "（按资产数据地址经数据面取数，首次交付时解析服务）" : "（进程内演示数据）")
                + "；批量推落地=" + (spillEnabled ? "启用" : "禁用")
                + "；授权=" + store.size());
    }

    private static int parseInt(String v, int def) {
        try {
            return Integer.parseInt(v.trim());
        } catch (RuntimeException e) {
            return def;
        }
    }

    private static long parseLong(String v, long def) {
        try {
            return Long.parseLong(v.trim());
        } catch (RuntimeException e) {
            return def;
        }
    }

    public static TransferStore sharedTransfer() {
        return TransferStore.shared();
    }

    /** 供能力接口读取交付数据源的真实运行态；扩展未初始化时返回 null。 */
    public static DeliverySource sharedDeliverySource() {
        return SOURCE;
    }

    public static SpillStore sharedSpillStore() {
        return SPILL;
    }
}
