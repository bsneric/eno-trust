package com.enotrust.gbidentity;

import com.enotrust.gbapi.GbAuthService;
import com.enotrust.gbapi.GbResponse;
import com.enotrust.gbsecurity.GuardGate;
import com.enotrust.gbsecurity.SecurityAction;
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

import java.util.ArrayList;
import java.util.List;

/**
 * 身份国标 8.2 表 1 的七类接口（identityVerify 在 {@code IdentityApiController}，
 * 因为双向挑战应答需要与本连接器的演示私钥同处一进程）。
 *
 * <p>路径采用语义化映射，与国标接口编码一一对应：</p>
 * <pre>
 * connectorRegistry      POST /identity/connector/register
 * connectorUpdate        POST /identity/connector/update
 * connectorClose         POST /identity/connector/close
 * GetIdentityProviderList GET /identity/provider/list
 * getIdentityStatus      GET  /identity/status?identityId=
 * getRegionCert          GET  /identity/region/cert?regionCode=
 * regionNodeResolution   POST /identity/region/resolve
 * </pre>
 *
 * <p>写操作（注册/更新/注销）要求连接器凭证认证；查询类接口开放读，
 * 与标准"提供方列表可被查询"的用法一致。</p>
 *
 * <p><b>诚实边界</b>：返回码是真的分类码，不是一律 10000；区域相关接口在没有区域节点配置时
 * 明确返回 12005（接口暂不可用），不用假数据换"看着像通过"。</p>
 */
@Path("/")
@Produces(MediaType.APPLICATION_JSON)
public class GbIdentityApiController {

    private final GbIdentityService service;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    public GbIdentityApiController(GbIdentityService service) {
        this.service = service;
    }

    /** connectorRegistry：接入连接器注册。 */
    @POST
    @Path("/identity/connector/register")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response register(@HeaderParam("connectorProof") String connectorProof,
                             @HeaderParam("issuerConnectorId") String issuerConnectorId,
                             @HeaderParam("X-GB-Operator-Id") String operatorId,
                             @HeaderParam("X-GB-Operator-Token") String operatorToken,
                             String body) {
        Response denied = auth(connectorProof, issuerConnectorId);
        if (denied != null) return denied;
        denied = GuardGate.require(SecurityAction.IDENTITY_REGISTER, operatorId, operatorToken);
        if (denied != null) return denied;

        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(GbResponse.error(
                    com.enotrust.gbapi.GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        var r = service.register(text(req, "connectorId"), text(req, "name"), text(req, "endpoint"),
                text(req, "regionCode"), text(req, "credentialFingerprint"), stringList(req.get("capabilities")));
        return respond(r);
    }

    /** connectorUpdate：更新注册信息。 */
    @POST
    @Path("/identity/connector/update")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response update(@HeaderParam("connectorProof") String connectorProof,
                           @HeaderParam("issuerConnectorId") String issuerConnectorId,
                           @HeaderParam("X-GB-Operator-Id") String operatorId,
                           @HeaderParam("X-GB-Operator-Token") String operatorToken,
                           String body) {
        Response denied = auth(connectorProof, issuerConnectorId);
        if (denied != null) return denied;
        denied = GuardGate.require(SecurityAction.IDENTITY_UPDATE, operatorId, operatorToken);
        if (denied != null) return denied;

        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(GbResponse.error(
                    com.enotrust.gbapi.GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        var r = service.update(text(req, "connectorId"), text(req, "name"), text(req, "endpoint"),
                text(req, "regionCode"), stringList(req.get("capabilities")));
        return respond(r);
    }

    /** connectorClose：注销连接器（7.2.2 联动吊销凭证）。 */
    @POST
    @Path("/identity/connector/close")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response close(@HeaderParam("connectorProof") String connectorProof,
                          @HeaderParam("issuerConnectorId") String issuerConnectorId,
                          @HeaderParam("X-GB-Operator-Id") String operatorId,
                          @HeaderParam("X-GB-Operator-Token") String operatorToken,
                          String body) {
        Response denied = auth(connectorProof, issuerConnectorId);
        if (denied != null) return denied;
        denied = GuardGate.require(SecurityAction.IDENTITY_CLOSE, operatorId, operatorToken);
        if (denied != null) return denied;

        JsonNode req = parse(body);
        if (req == null) {
            return Response.status(400).entity(GbResponse.error(
                    com.enotrust.gbapi.GbReturnCode.EMPTY_BODY, "请求数据包为空")).build();
        }
        return respond(service.close(text(req, "connectorId"), text(req, "reason")));
    }

    /** GetIdentityProviderList：根凭证（身份提供方）列表。 */
    @GET
    @Path("/identity/provider/list")
    public Response providers() {
        return respond(service.providers());
    }

    /** getIdentityStatus：身份状态（凭证 + 注册 + 信任锚 + 认证等级）。 */
    @GET
    @Path("/identity/status")
    public Response status(@QueryParam("identityId") String identityId) {
        return respond(service.status(identityId));
    }

    /** getRegionCert：区域证书。 */
    @GET
    @Path("/identity/region/cert")
    public Response regionCert(@QueryParam("regionCode") String regionCode) {
        return respond(service.regionCert(regionCode));
    }

    /** regionNodeResolution：区域节点解析。 */
    @POST
    @Path("/identity/region/resolve")
    @Consumes(MediaType.APPLICATION_JSON)
    public Response resolveRegion(String body) {
        JsonNode req = parse(body);
        return respond(service.resolveRegion(req == null ? null : text(req, "regionCode"),
                req == null ? null : text(req, "identityId")));
    }

    // ── helpers ────────────────────────────────────────────────────────

    private Response respond(GbIdentityService.Result r) {
        return Response.ok(GbResponse.data(r.code(), r.message(), r.data(), null, null)).build();
    }

    private Response auth(String connectorProof, String issuerConnectorId) {
        GbAuthService.AuthResult a = GbAuthService.shared().authenticate(connectorProof, issuerConnectorId);
        if (a.ok) {
            return null;
        }
        return Response.status(Response.Status.FORBIDDEN)
                .entity(GbResponse.error(a.code, a.detail)).build();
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

    private String text(JsonNode req, String field) {
        JsonNode n = req.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    private List<String> stringList(JsonNode n) {
        if (n == null || !n.isArray()) {
            return null;
        }
        List<String> out = new ArrayList<>();
        n.forEach(e -> out.add(e.asText()));
        return out;
    }
}
