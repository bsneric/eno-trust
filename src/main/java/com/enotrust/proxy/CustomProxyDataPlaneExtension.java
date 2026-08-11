package com.enotrust.proxy;

import org.eclipse.edc.connector.dataplane.spi.Endpoint;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.connector.dataplane.spi.iam.PublicEndpointGeneratorService;
import org.eclipse.edc.runtime.metamodel.annotation.Configuration;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.runtime.metamodel.annotation.Setting;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;
import org.eclipse.edc.web.spi.configuration.PortMapping;
import org.eclipse.edc.web.spi.configuration.PortMappingRegistry;

/**
 * Consumer Pull 数据面扩展：为 HttpData 传输类型注册 EndpointGenerator，并暴露 public 代理端点。
 * <p>
 * Consumer Pull 模式下，Provider 不主动推数据，而是通过 DSP 把 EDR（含 public 端点 + 令牌）
 * 交给 Consumer，Consumer 持令牌访问 {@link ProxyController} 拉取。EDC 自带的 data-plane-http
 * 不提供该生成器，必须自定义扩展注册，否则传输阶段报
 * "No Endpoint generator function registered for transfer type destination 'HttpData'"。
 * </p>
 */
public class CustomProxyDataPlaneExtension implements ServiceExtension {
    private static final int DEFAULT_PUBLIC_PORT = 8185;
    private static final String DEFAULT_PUBLIC_PATH = "/api/public";

    @Configuration
    private PublicApiConfiguration apiConfiguration;
    @Setting(description = "Base url of the public API endpoint without the trailing slash. This should point to the public endpoint configured.",
            key = "edc.dataplane.proxy.public.endpoint")
    private String proxyPublicEndpoint;

    @Inject
    private PortMappingRegistry portMappingRegistry;
    @Inject
    private PublicEndpointGeneratorService generatorService;
    @Inject
    private WebService webService;
    @Inject
    private DataPlaneAuthorizationService authorizationService;

    @Override
    public void initialize(ServiceExtensionContext context) {
        portMappingRegistry.register(new PortMapping("public", apiConfiguration.port(), apiConfiguration.path()));

        generatorService.addGeneratorFunction("HttpData", dataAddress -> Endpoint.url(proxyPublicEndpoint));

        webService.registerResource("public", new ProxyController(authorizationService, context.getMonitor()));
    }

    record PublicApiConfiguration(
            @Setting(key = "web.http.public.port", description = "Port for public api context", defaultValue = DEFAULT_PUBLIC_PORT + "")
            int port,
            @Setting(key = "web.http.public.path", description = "Path for public api context", defaultValue = DEFAULT_PUBLIC_PATH)
            String path
    ) {
    }
}
