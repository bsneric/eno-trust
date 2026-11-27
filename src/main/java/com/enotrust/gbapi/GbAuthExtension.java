package com.enotrust.gbapi;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 国标统一认证扩展：读取认证等级配置，注册认证服务与本地演示凭证接口。
 *
 * <p>配置项：{@code edc.gb.auth.level}（默认 1）——0 关闭 / 1 凭证有效 / 2 挑战应答强认证。
 * 生产环境配 2；默认 1 是为了让合约+策略下发的业务授权码可用，避免演示链路全断。</p>
 *
 * <p>本地演示凭证接口 /auth/demoIssue 明确标注 LOCAL_DEMO，等级固定 1，
 * 只用于自检和联调——检查工具不得把它当真实身份认证通过。</p>
 */
public class GbAuthExtension implements ServiceExtension {

    public static final String SETTING_AUTH_LEVEL = "edc.gb.auth.level";

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Unified Authentication";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        int level = context.getSetting(SETTING_AUTH_LEVEL, 1);
        GbAuthService.shared().setMinLevel(level);
        webService.registerResource(new GbAuthDemoController());
        context.getMonitor().info("GbAuthExtension: 统一认证已启用；最低认证等级=" + level
                + "（0 关闭 / 1 凭证 / 2 挑战应答）；本地演示凭证接口 /api/auth/demoIssue");
    }

    /** 本地演示凭证签发（非国标接口，明确标注，仅供自检联调）。 */
    @Path("/")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public static class GbAuthDemoController {

        private final ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

        @POST
        @Path("/auth/demoIssue")
        public Response issue(String body) {
            JsonNode req;
            try {
                req = body == null || body.isBlank() ? mapper.createObjectNode() : mapper.readTree(body);
            } catch (Exception e) {
                return Response.status(400).entity(Map.of("status", "1", "message", "非法 JSON")).build();
            }
            String identityId = req.hasNonNull("identityId")
                    ? req.get("identityId").asText() : "consumer-connector-002";
            long ttl = 0;
            if (req.hasNonNull("ttlSeconds")) {
                try {
                    long t = Long.parseLong(req.get("ttlSeconds").asText());
                    ttl = t > 0 ? t * 1000 : 0;
                } catch (NumberFormatException ignored) {
                }
            }
            String code = "AUTH-DEMO-" + UUID.randomUUID().toString().replace("-", "");
            GbAuthService.shared().register(code, identityId, 1, "LOCAL_DEMO", ttl);
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("code", code);
            out.put("connectorProof", code);
            out.put("identityId", identityId);
            out.put("authLevel", 1);
            out.put("source", "LOCAL_DEMO");
            out.put("note", "本地演示凭证，仅用于自检联调；检查工具不得据此判定真实身份认证通过");
            return Response.ok(out).build();
        }

        /** 查询认证服务当前状态（凭证数 / 最低等级 / 已注册码，脱敏）。 */
        @POST
        @Path("/auth/status")
        public Response status() {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("minLevel", GbAuthService.shared().minLevel());
            out.put("ticketCount", GbAuthService.shared().size());
            out.put("note", "凭证值不回显；生产应由重要功能设施管理");
            return Response.ok(out).build();
        }
    }
}
