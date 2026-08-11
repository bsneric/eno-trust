package com.enotrust.blockchain.evidence;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 链上证据查询/验证 API（挂载在默认 web context /api 下，实际路径 /api/evidence）。
 */
@Path("/evidence")
@Produces(MediaType.APPLICATION_JSON)
public class EvidenceApiController {

    private final EvidenceService evidenceService;

    public EvidenceApiController(EvidenceService evidenceService) {
        this.evidenceService = evidenceService;
    }

    @GET
    @Path("/{hash}")
    public Response getEvidence(@PathParam("hash") String hash) {
        try {
            EvidenceResult result = evidenceService.get(normalize(hash));
            if (result == null) {
                return Response.status(Response.Status.NOT_FOUND)
                        .entity(Map.of("hash", hash, "found", false)).build();
            }
            return Response.ok(toMap(result)).build();
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", String.valueOf(e.getMessage()))).build();
        }
    }

    @GET
    @Path("/exists/{hash}")
    public Response exists(@PathParam("hash") String hash) {
        try {
            return Response.ok(Map.of("hash", hash, "exists", evidenceService.exists(normalize(hash)))).build();
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", String.valueOf(e.getMessage()))).build();
        }
    }

    @GET
    @Path("/count")
    public Response count() {
        try {
            return Response.ok(Map.of("count", evidenceService.count())).build();
        } catch (Exception e) {
            return Response.status(Response.Status.INTERNAL_SERVER_ERROR)
                    .entity(Map.of("error", String.valueOf(e.getMessage()))).build();
        }
    }

    private static Map<String, Object> toMap(EvidenceResult result) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("hash", result.hash());
        map.put("meta", result.meta());
        map.put("submitter", result.submitter());
        map.put("timestamp", result.timestamp());
        map.put("blockNumber", result.blockNumber());
        map.put("txHash", result.txHash());
        return map;
    }

    private static String normalize(String hash) {
        return hash == null ? "" : hash.toLowerCase();
    }
}
