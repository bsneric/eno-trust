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
 */
public class CatalogApiExtension implements ServiceExtension {

    private static final CatalogStore SHARED = new CatalogStore();

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Catalog API";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        webService.registerResource(new CatalogApiController(SHARED));
        context.getMonitor().info("CatalogApiExtension: 国标目录检索/详情接口已注册于 /api；"
                + "本地演示条目=" + SHARED.size());
    }

    public static CatalogStore sharedCatalog() {
        return SHARED;
    }
}
