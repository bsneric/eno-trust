package com.enotrust.gbsecurity;

import com.enotrust.gbapi.GbResponse;
import com.enotrust.gbapi.GbReturnCode;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 权限分离与访问控制扩展（连接器国标 8.2 a/b）。
 *
 * <p>启动时把配置读进 {@link GbSecurityGuard} 单例，之后所有判定都走运行态。
 * 配置项：</p>
 * <pre>
 * gb.security.roleSeparation.enabled   角色分离总开关
 * gb.security.operators                id:role:sha256(token)，逗号分隔（只存摘要）
 * gb.acl.enabled                       ACL 总开关
 * gb.acl.default                       deny|allow（未命中规则时的默认动作）
 * gb.acl.rules                         productId=id1|id2;...（管道分身份，分号分产品）
 * gb.acl.whitelist                     来源 IP 白名单，逗号分隔，支持 CIDR
 * </pre>
 *
 * <p>配置解析错误不会静默吞掉——会出现在 {@code /api/gb/security/status} 的
 * {@code configErrors} 里，因为"配错了"和"没配"必须是两种可见的结果。</p>
 */
public class GbSecurityExtension implements ServiceExtension {

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Role Separation and ACL";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        boolean roleSep = truthy(context.getSetting("gb.security.roleSeparation.enabled", "false"));
        boolean acl = truthy(context.getSetting("gb.acl.enabled", "false"));
        String operatorSpec = context.getSetting("gb.security.operators", "");
        boolean defaultDeny = !"allow".equalsIgnoreCase(
                context.getSetting("gb.acl.default", "deny").trim());
        String rules = context.getSetting("gb.acl.rules", "");
        String whitelist = context.getSetting("gb.acl.whitelist", "");

        OperatorRegistry operators = OperatorRegistry.parse(operatorSpec);
        NetworkAcl network = NetworkAcl.parse(whitelist);
        ResourceAcl resource = ResourceAcl.parse(rules, defaultDeny);

        GbSecurityGuard.shared().configure(roleSep, acl, operators, network, resource);
        webService.registerResource(new SecurityController());

        List<String> errs = new ArrayList<>(operators.configErrors());
        errs.addAll(network.invalid());
        errs.addAll(resource.invalid());

        context.getMonitor().info("GbSecurityExtension: 角色分离=" + roleSep
                + "（账号 " + operators.size() + " 个）"
                + "，ACL=" + acl + "（规则 " + resource.size() + " 条，默认"
                + (defaultDeny ? "拒绝" : "放行") + "）"
                + "，网络白名单 " + network.describe()
                + (errs.isEmpty() ? "" : "；配置错误 " + errs.size() + " 处：" + errs));
    }

    private static boolean truthy(String v) {
        return v != null && ("true".equalsIgnoreCase(v.trim()) || "1".equals(v.trim()));
    }

    /** 安全能力验收接口（非国标路径，供检查与人工取证）。 */
    @Path("/gb/security")
    @Produces(MediaType.APPLICATION_JSON)
    public static class SecurityController {

        private final ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

        /** 权限矩阵、账号、ACL 规则、计数器与最近判定。 */
        @GET
        @Path("/status")
        public Response status(@QueryParam("limit") int limit) {
            // 本接口自身不做角色校验：它只输出结构与计数，不含审计正文；
            // 但要能证明"闸门在拦人"就必须让检查工具读得到（见报告中的取舍说明）。
            return ok(GbSecurityGuard.shared().snapshot(limit <= 0 ? 20 : limit), "权限分离与 ACL 运行态");
        }

        /** 最近判定明细。 */
        @GET
        @Path("/decisions")
        public Response decisions(@QueryParam("limit") int limit) {
            Map<String, Object> snap = GbSecurityGuard.shared().snapshot(limit <= 0 ? 20 : limit);
            return ok(snap.get("recentDecisions"), "最近判定记录");
        }

        /**
         * 运行期修改 ACL 规则（ADMIN）。验收时改一条规则就能看到访问从拒绝变通过，
         * 说明规则真的参与判定，不是一张静态清单。
         */
        @POST
        @Path("/acl")
        @Consumes(MediaType.APPLICATION_JSON)
        public Response updateAcl(@HeaderParam("X-GB-Operator-Id") String operatorId,
                                  @HeaderParam("X-GB-Operator-Token") String token,
                                  @HeaderParam("X-Forwarded-For") String forwardedFor,
                                  String body) {
            Response denied = GuardGate.require(SecurityAction.ACL_WRITE, operatorId, token);
            if (denied != null) {
                return denied;
            }
            JsonNode req = parse(body);
            if (req == null) {
                return Response.status(400).entity(GbResponse.error(
                        GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
            }
            Map<String, Object> data = new LinkedHashMap<>();
            String productId = text(req, "productId");
            if (productId != null && !productId.isBlank()) {
                Set<String> ids = new LinkedHashSet<>(stringList(req.get("identities")));
                if (ids.isEmpty()) {
                    return Response.status(400).entity(GbResponse.error(
                            GbReturnCode.REQUIRED_EMPTY, "identities 不能为空")).build();
                }
                GbSecurityGuard.shared().resourceAcl().put(productId, ids);
                data.put("productId", productId);
                data.put("identities", ids);
            }
            String policy = text(req, "defaultPolicy");
            if (policy != null && !policy.isBlank()) {
                boolean denyByDefault = !"allow".equalsIgnoreCase(policy.trim());
                GbSecurityGuard.shared().resourceAcl().setDefaultDeny(denyByDefault);
                data.put("defaultPolicy", denyByDefault ? "deny" : "allow");
            }
            if (data.isEmpty()) {
                return Response.status(400).entity(GbResponse.error(GbReturnCode.REQUIRED_EMPTY,
                        "需提供 productId + identities，或 defaultPolicy")).build();
            }
            data.put("sourceIp", NetworkAcl.normalize(forwardedFor));
            data.put("ruleCount", GbSecurityGuard.shared().resourceAcl().size());
            return ok(data, "ACL 规则已更新并立即参与判定");
        }

        /** 干跑：只回判定结论，不计数、不写日志（用于核对矩阵，不构成合规证据）。 */
        @POST
        @Path("/test/decide")
        @Consumes(MediaType.APPLICATION_JSON)
        public Response decide(String body) {
            JsonNode req = parse(body);
            if (req == null) {
                return Response.status(400).entity(GbResponse.error(
                        GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
            }
            Map<String, Object> out = new LinkedHashMap<>();
            String actionCode = text(req, "action");
            if (actionCode != null && !actionCode.isBlank()) {
                SecurityAction action = SecurityAction.of(actionCode);
                if (action == null) {
                    return Response.status(400).entity(GbResponse.error(GbReturnCode.FORMAT_ERROR,
                            "未知 action：" + actionCode)).build();
                }
                GbSecurityGuard.Decision d = GbSecurityGuard.shared().evaluateOperator(
                        action, text(req, "operatorId"), text(req, "token"));
                out.put("roleDecision", decisionMap(d));
            }
            if (text(req, "productId") != null || text(req, "ip") != null) {
                String ip = text(req, "ip");
                String productId = text(req, "productId");
                // 网络层单独判：资源层判定需要 productId
                boolean netOk = GbSecurityGuard.shared().networkAllows(ip);
                out.put("networkAllowed", netOk);
                if (productId != null) {
                    ResourceAcl.Verdict v = GbSecurityGuard.shared().resourceAcl()
                            .check(productId, text(req, "consumerId"));
                    out.put("resourceVerdict", Map.of("allowed", v.allowed(), "reason", v.reason()));
                }
            }
            out.put("dryRun", true);
            out.put("note", "干跑不计数、不写审计，仅用于核对矩阵；合规判定采信真实请求产生的判定");
            return ok(out, "判定预览");
        }

        private Map<String, Object> decisionMap(GbSecurityGuard.Decision d) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("allowed", d.allowed());
            m.put("code", d.code());
            m.put("detail", d.detail());
            m.put("layer", d.layer());
            m.put("enforced", d.enforced());
            m.put("principal", d.principal());
            m.put("role", d.role());
            return m;
        }

        private Response ok(Object data, String message) {
            return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, message, data, null, null)).build();
        }

        private JsonNode parse(String body) {
            if (body == null || body.isBlank()) {
                return null;
            }
            try {
                return mapper.readTree(body);
            } catch (Exception e) {
                return null;
            }
        }

        private static String text(JsonNode req, String field) {
            JsonNode n = req.get(field);
            return n == null || n.isNull() ? null : n.asText();
        }

        private static List<String> stringList(JsonNode n) {
            List<String> out = new ArrayList<>();
            if (n != null && n.isArray()) {
                n.forEach(e -> {
                    if (e != null && !e.asText().isBlank()) {
                        out.add(e.asText().trim());
                    }
                });
            }
            return out;
        }
    }
}
