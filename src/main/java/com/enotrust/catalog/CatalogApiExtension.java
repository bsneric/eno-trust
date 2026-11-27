package com.enotrust.catalog;

import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

/**
 * 国标数据产品目录扩展（NDI—TR—2025—05 第 7.2 节 + 附录 A）。
 *
 * <p>与 EDC 原生 catalog（DSP/DCAT）双栈并存：国标走 /api/catalogSearch、
 * /api/catalogDetail，EDC 走 /management/v3/catalog。两个体系语义不同，
 * 不强行互转。</p>
 *
 * <p>数据来源由 {@code gb.catalog.source} 决定：{@code demo} 读进程内演示条目，
 * {@code edc} 读 EDC AssetIndex 里的真实资产。AssetIndex 延迟到首次检索时解析，
 * 避免扩展初始化顺序导致"启动时没注册、之后永远认为不可用"。</p>
 */
public class CatalogApiExtension implements ServiceExtension {

    private static final CatalogStore SHARED = new CatalogStore();
    private static CatalogAssetSource SOURCE;

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Catalog API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        String mode = context.getSetting("gb.catalog.source", CatalogAssetSource.MODE_DEMO);
        String connectorId = context.getSetting("gb.connector.address", "");
        SOURCE = new CatalogAssetSource(SHARED, context, mode, connectorId);
        webService.registerResource(new CatalogApiController(SHARED, SOURCE));
        context.getMonitor().info("CatalogApiExtension: 国标目录检索/详情接口已注册于 /api；"
                + "配置数据源=" + mode + "（edc 模式下 AssetIndex 于首次检索时解析）"
                + "；进程内演示条目=" + SHARED.size());
    }

    public static CatalogStore sharedCatalog() {
        return SHARED;
    }

    /** 供能力接口读取目录真实来源；扩展未初始化时返回 null。 */
    public static CatalogAssetSource sharedSource() {
        return SOURCE;
    }
}
