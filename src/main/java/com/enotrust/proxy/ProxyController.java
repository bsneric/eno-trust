package com.enotrust.proxy;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.container.ContainerRequestContext;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.connector.dataplane.spi.iam.DataPlaneAuthorizationService;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;

import static jakarta.ws.rs.core.HttpHeaders.AUTHORIZATION;
import static jakarta.ws.rs.core.HttpHeaders.CONTENT_TYPE;
import static jakarta.ws.rs.core.MediaType.APPLICATION_OCTET_STREAM;
import static jakarta.ws.rs.core.MediaType.WILDCARD;
import static jakarta.ws.rs.core.Response.Status.FORBIDDEN;
import static jakarta.ws.rs.core.Response.Status.UNAUTHORIZED;
import static java.util.Collections.emptyMap;
import static org.eclipse.edc.spi.constants.CoreConstants.EDC_NAMESPACE;

/**
 * Consumer Pull 模式的公开代理端点。
 * <p>
 * Consumer 用 EDR 令牌访问 Provider 的 public 端点，本控制器校验令牌后，
 * 把请求转发到资产的实际数据源地址（asset 的 baseUrl）。这样 Provider 无需
 * 主动推送数据，数据面只暴露一个受令牌保护的转发代理。
 * </p>
 */
@Path("{any:.*}")
@Consumes(WILDCARD)
@Produces(WILDCARD)
public class ProxyController {

    private final DataPlaneAuthorizationService authorizationService;
    private final Monitor monitor;

    public ProxyController(DataPlaneAuthorizationService authorizationService, Monitor monitor) {
        this.authorizationService = authorizationService;
        this.monitor = monitor;
    }

    private final HttpClient httpClient = HttpClient.newHttpClient();

    @GET
    public Response proxyGet(@Context ContainerRequestContext requestContext) {
        var authHeader = requestContext.getHeaderString(AUTHORIZATION);
        if (authHeader == null) {
            return Response.status(UNAUTHORIZED).build();
        }
        // EDC 的 authorize 期望原始 token，需去掉 Authorization 头里的 Bearer 前缀
        var token = authHeader.replaceFirst("(?i)^bearer\\s+", "");

        var authorization = authorizationService.authorize(token, emptyMap());
        if (authorization.failed()) {
            monitor.warning("EDR authorize failed: " + authorization.getFailureDetail());
            return Response.status(FORBIDDEN).build();
        }

        var sourceDataAddress = authorization.getContent();

        try {
            var targetUrl = sourceDataAddress.getStringProperty(EDC_NAMESPACE + "baseUrl") + "/" + requestContext.getUriInfo().getPath();
            var request = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .method(requestContext.getMethod(), HttpRequest.BodyPublishers.ofInputStream(requestContext::getEntityStream))
                    .build();

            var response = httpClient.send(request, HttpResponse.BodyHandlers.ofInputStream());
            return Response.status(response.statusCode())
                    .header(CONTENT_TYPE, response.headers().firstValue(CONTENT_TYPE).orElse(APPLICATION_OCTET_STREAM))
                    .entity(response.body())
                    .build();
        } catch (IOException | InterruptedException e) {
            return Response.status(Response.Status.BAD_GATEWAY)
                    .entity("{\"error\": \"Failed to contact backend service\"}")
                    .build();
        }
    }
}
