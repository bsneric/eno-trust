package com.enotrust.identity;

import com.enotrust.identity.model.IdentityCredential;
import com.enotrust.identity.service.ChallengeService;
import com.enotrust.identity.service.CredentialService;
import com.enotrust.identity.service.CredentialVerifier;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECNamedCurveParameterSpec;

/**
 * 国标可信身份凭证接口（身份国标 7.2 / 8.2 / 附录 B）。
 *
 * <p>挂载 default web context（/api）。凭证用标准 X.509，subject CN = 身份标识码。
 * 本地演示用自签凭证（来源标 LOCAL_SELF_SIGNED），不伪装成重要功能设施签发。</p>
 */
@Path("/")
@Consumes(MediaType.APPLICATION_JSON)
@Produces(MediaType.APPLICATION_JSON)
public class IdentityApiController {

    private final CredentialService credentialService;
    private final ChallengeService challengeService;
    private final CredentialVerifier verifier;
    private final ObjectMapper mapper = new ObjectMapper()
            .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);

    /** 本地演示密钥对：挑战应答需要 A/B 各自私钥，留在服务端内存，不对外暴露。 */
    private final Map<String, KeyPair> demoKeys = new ConcurrentHashMap<>();

    public IdentityApiController(CredentialService credentialService, ChallengeService challengeService,
                                 CredentialVerifier verifier) {
        this.credentialService = credentialService;
        this.challengeService = challengeService;
        this.verifier = verifier;
    }

    /** 演示：生成一对本地自签凭证（A 或 B），签发根凭证一次。 */
    @POST
    @Path("/identity/demo/credential")
    public Response demoCredential(String body) {
        JsonNode req = parse(body);
        String identityId = text(req, "identityId");
        if (identityId == null || identityId.isBlank()) {
            identityId = "connector-" + UUID.randomUUID().toString().substring(0, 8);
        }
        try {
            KeyPair keyPair = generateSm2KeyPair();
            IdentityCredential credential = credentialService.selfSign(identityId, keyPair, 365);
            demoKeys.put(identityId, keyPair);
            // 自签凭证即根凭证（本地演示信任锚）
            credentialService.importRoot(credential.pem(), identityId);
            auditCredential("CREDENTIAL_ISSUE", identityId, "SUCCESS",
                    Map.of("source", credential.source().label(),
                            "subject", credential.subject(),
                            "fingerprint", credential.sha256Fingerprint()));
            return Response.ok(Map.of(
                    "status", "0",
                    "identityId", identityId,
                    "credentialPem", credential.pem(),
                    "subject", credential.subject(),
                    "issuer", credential.issuer(),
                    "source", credential.source().label(),
                    "note", "本地自签凭证，仅用于闭环演示；生产须由重要功能设施经底座签发")).build();
        } catch (Exception e) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(Map.of("status", "1", "message", e.getMessage())).build();
        }
    }

    /** 导入外部凭证（重要功能设施签发）。 */
    @POST
    @Path("/identity/credential/import")
    public Response importCredential(String body) {
        JsonNode req = parse(body);
        String pem = text(req, "credentialPem");
        if (pem == null || pem.isBlank()) {
            return badRequest("credentialPem 为必填");
        }
        try {
            IdentityCredential c = credentialService.importCredential(pem, text(req, "identityId"));
            auditCredential("CREDENTIAL_IMPORT", c.identityId(), "SUCCESS",
                    Map.of("source", c.source().label(),
                            "issuer", c.issuer(),
                            "fingerprint", c.sha256Fingerprint()));
            return Response.ok(Map.of(
                    "status", "0",
                    "identityId", c.identityId(),
                    "subject", c.subject(),
                    "issuer", c.issuer(),
                    "signatureAlgorithm", c.signatureAlgorithm(),
                    "source", c.source().label(),
                    "fingerprint", c.sha256Fingerprint())).build();
        } catch (Exception e) {
            return badRequest(e.getMessage());
        }
    }

    /** 导入根凭证（信任锚）。 */
    @POST
    @Path("/identity/root/import")
    public Response importRoot(String body) {
        JsonNode req = parse(body);
        String pem = text(req, "credentialPem");
        if (pem == null || pem.isBlank()) {
            return badRequest("credentialPem 为必填");
        }
        try {
            IdentityCredential root = credentialService.importRoot(pem, text(req, "identityId"));
            return Response.ok(Map.of("status", "0", "identityId", root.identityId(),
                    "subject", root.subject(), "note", "根凭证已加入本地信任锚列表")).build();
        } catch (Exception e) {
            return badRequest(e.getMessage());
        }
    }

    /** 演示：用本地演示私钥对 payload 做 SM3withSM2 签名，供 verify-signature 正向验证。 */
    @POST
    @Path("/identity/demo/sign")
    public Response demoSign(String body) {
        JsonNode req = parse(body);
        String identityId = text(req, "identityId");
        String payload = text(req, "payload");
        if (identityId == null || payload == null) {
            return badRequest("identityId 与 payload 为必填");
        }
        KeyPair keyPair = demoKeys.get(identityId);
        if (keyPair == null) {
            return badRequest("本地演示私钥不存在（凭证不是本会话生成的）: " + identityId);
        }
        try {
            java.security.Signature signer = java.security.Signature.getInstance(
                    "SM3withSM2", BouncyCastleProvider.PROVIDER_NAME);
            signer.initSign(keyPair.getPrivate());
            signer.update(payload.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            return Response.ok(Map.of("status", "0", "identityId", identityId,
                    "signature", java.util.Base64.getEncoder().encodeToString(signer.sign()),
                    "note", "本地演示签名；验签须用凭证公钥")).build();
        } catch (Exception e) {
            return badRequest("签名失败: " + e.getMessage());
        }
    }

    /** 查询凭证。 */
    @GET
    @Path("/identity/credential/{identityId}")
    public Response getCredential(@PathParam("identityId") String identityId) {
        IdentityCredential c = credentialService.store().get(identityId);
        if (c == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("status", "1", "message", "凭证不存在")).build();
        }
        return Response.ok(Map.of(
                "identityId", c.identityId(),
                "subject", c.subject(),
                "issuer", c.issuer(),
                "serialNumber", c.serialNumber(),
                "signatureAlgorithm", c.signatureAlgorithm(),
                "notBefore", c.notBefore(),
                "notAfter", c.notAfter(),
                "status", c.status().label(),
                "source", c.source().label(),
                "fingerprint", c.sha256Fingerprint())).build();
    }

    /** 吊销凭证（7.2.2）。 */
    @POST
    @Path("/identity/credential/{identityId}/revoke")
    public Response revoke(@PathParam("identityId") String identityId, String body) {
        JsonNode req = parse(body);
        String reason = text(req, "reason");
        IdentityCredential c = credentialService.revoke(identityId,
                reason == null ? "本地演示吊销" : reason);
        if (c == null) {
            return Response.status(Response.Status.NOT_FOUND)
                    .entity(Map.of("status", "1", "message", "凭证不存在")).build();
        }
        auditCredential("CREDENTIAL_REVOKE", identityId, "SUCCESS",
                Map.of("reason", c.revocationReason() == null ? "" : c.revocationReason()));
        return Response.ok(Map.of("status", "0", "identityId", identityId,
                "statusLabel", c.status().label(), "reason", c.revocationReason(),
                "note", "本地已吊销；同步至底座/失效身份库待举证（需真实重要功能设施）")).build();
    }

    /** 发起双向挑战（7.2.3.2 b~f）。 */
    @POST
    @Path("/identity/challenge")
    public Response challenge(String body) {
        JsonNode req = parse(body);
        String a = text(req, "challengerId");
        String b = text(req, "responderId");
        if (a == null || b == null) {
            return badRequest("challengerId 与 responderId 为必填");
        }
        KeyPair bKeys = demoKeys.get(b);
        var result = challengeService.challenge(a, b, bKeys == null ? null : bKeys.getPrivate());
        if (!result.ok()) {
            return badRequest(result.detail());
        }
        return Response.ok(Map.of(
                "status", "0",
                "sessionId", result.sessionId(),
                "challengerNonce", result.aNonce() == null ? "" : result.aNonce(),
                "detail", result.detail())).build();
    }

    /** 应答挑战并返回授权码（7.2.3.2 g~k）。 */
    @POST
    @Path("/identity/challenge/respond")
    public Response respond(String body) {
        JsonNode req = parse(body);
        String sessionId = text(req, "sessionId");
        if (sessionId == null) {
            return badRequest("sessionId 为必填");
        }
        // A 私钥从会话中的 challengerId 取（不暴露给调用方）
        var session = challengeService.session(sessionId);
        KeyPair aKeys = session == null ? null : demoKeys.get(session.challengerId());
        var result = challengeService.respond(sessionId, aKeys == null ? null : aKeys.getPrivate());
        if (!result.ok()) {
            return badRequest(result.detail());
        }
        return Response.ok(Map.of(
                "status", "0",
                "sessionId", result.sessionId(),
                "authorizationCode", result.authorizationCode() == null ? "" : result.authorizationCode(),
                "detail", result.detail())).build();
    }

    /**
     * identityVerify（身份国标 8.2 表 1）：一次调用完成双向挑战应答，返回授权码。
     *
     * <p>标准里这是对端调用本连接器的认证入口。单进程演示时 A/B 两端都在本连接器，
     * 所以一步走完；跨连接器场景下对端应改用 {@code /identity/challenge} +
     * {@code /identity/challenge/respond} 两步（本接口会在私钥不在本地时明确说明）。</p>
     */
    @POST
    @Path("/identity/verify")
    public Response identityVerify(String body) {
        JsonNode req = parse(body);
        String challenger = text(req, "challengerId");
        String responder = text(req, "responderId");
        if (challenger == null || responder == null) {
            return Response.status(Response.Status.BAD_REQUEST)
                    .entity(com.enotrust.gbapi.GbResponse.error(
                            com.enotrust.gbapi.GbReturnCode.REQUIRED_EMPTY,
                            "必填参数为空: challengerId, responderId")).build();
        }
        KeyPair aKeys = demoKeys.get(challenger);
        KeyPair bKeys = demoKeys.get(responder);
        if (aKeys == null || bKeys == null) {
            return Response.ok(com.enotrust.gbapi.GbResponse.error(
                    com.enotrust.gbapi.GbReturnCode.INTERFACE_UNAVAILABLE,
                    "本接口要求双方私钥都在本连接器（单进程演示）；"
                            + "跨连接器认证请由对端调用 /identity/challenge + /identity/challenge/respond")).build();
        }
        var step1 = challengeService.challenge(challenger, responder, bKeys.getPrivate());
        if (!step1.ok()) {
            return Response.ok(com.enotrust.gbapi.GbResponse.error(
                    com.enotrust.gbapi.GbReturnCode.CERT_INVALID, step1.detail())).build();
        }
        var step2 = challengeService.respond(step1.sessionId(), aKeys.getPrivate());
        if (!step2.ok()) {
            return Response.ok(com.enotrust.gbapi.GbResponse.error(
                    com.enotrust.gbapi.GbReturnCode.CERT_INVALID, step2.detail())).build();
        }
        java.util.Map<String, Object> data = new java.util.LinkedHashMap<>();
        data.put("sessionId", step2.sessionId());
        data.put("challengerId", challenger);
        data.put("responderId", responder);
        data.put("verified", true);
        data.put("authorizationCode", step2.authorizationCode() == null ? "" : step2.authorizationCode());
        data.put("authLevel", 2);
        data.put("steps", java.util.List.of(
                "A 提交凭证与随机码", "B 校验 A 凭证并回送 B 签名", "A 验 B 签名并回送 A 签名",
                "B 验 A 签名后签发授权码（2 级）"));
        data.put("note", "双向 SM3withSM2 真验签；授权码已登记为 2 级 CHALLENGE 凭证");
        return Response.ok(com.enotrust.gbapi.GbResponse.data(
                com.enotrust.gbapi.GbReturnCode.SUCCESS,
                com.enotrust.gbapi.GbReturnCode.message(com.enotrust.gbapi.GbReturnCode.SUCCESS),
                data, null, null)).build();
    }

    /** 用指定凭证公钥验签——cn-contract / cn-policy 复用的真验签入口。 */
    @POST
    @Path("/identity/verify-signature")
    public Response verifySignature(String body) {
        JsonNode req = parse(body);
        String identityId = text(req, "identityId");
        String payload = text(req, "signedPayload");
        String signature = text(req, "signature");
        if (identityId == null || payload == null || signature == null) {
            return badRequest("identityId / signedPayload / signature 为必填");
        }
        var result = verifier.verify(credentialService.publicKeyOf(identityId), payload, signature);
        return Response.ok(Map.of(
                "identityId", identityId,
                "structurallyValid", result.structurallyValid(),
                "cryptoVerified", result.cryptoVerified(),
                "detail", result.detail(),
                "note", result.cryptoVerified() ? "真验签通过"
                        : "未通过；检查工具不得输出合规通过")).build();
    }

    // ── helpers ────────────────────────────────────────────────────────
    private JsonNode parse(String body) {
        try {
            JsonNode n = body == null || body.isBlank() ? null : mapper.readTree(body);
            return n == null ? mapper.createObjectNode() : n;
        } catch (Exception e) {
            return mapper.createObjectNode();
        }
    }

    private String text(JsonNode req, String field) {
        JsonNode n = req.get(field);
        return n == null || n.isNull() ? null : n.asText();
    }

    private Response badRequest(String message) {
        return Response.status(Response.Status.BAD_REQUEST)
                .entity(Map.of("status", "1", "message", message)).build();
    }

    /** 凭证签发/导入/吊销入操作日志（IAM-09 d 明确要求"凭证签发"留痕）。 */
    private void auditCredential(String event, String identityId, String result,
                                 Map<String, Object> detail) {
        if (!com.enotrust.gbaudit.GbAuditLog.shared().enabled()) {
            return;
        }
        com.enotrust.gbaudit.GbAuditLog.shared().record(
                com.enotrust.gbaudit.AuditCategory.OPERATION, event,
                com.enotrust.gbaudit.AuditContext.of(identityId), result, detail);
    }

    private static KeyPair generateSm2KeyPair() throws Exception {
        if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
            Security.addProvider(new BouncyCastleProvider());
        }
        ECNamedCurveParameterSpec spec = ECNamedCurveTable.getParameterSpec("sm2p256v1");
        KeyPairGenerator gen = KeyPairGenerator.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME);
        gen.initialize(spec, new SecureRandom());
        return gen.generateKeyPair();
    }
}
