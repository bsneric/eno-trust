package com.enotrust.policy;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 策略约束目录接口，向前端暴露连接器已注册的约束操作数。
 * <p>
 * 前端据此渲染 leftOperand 下拉，保证界面可选维度与后端实际支持的评估函数一致。
 * key 为 ODRL 负载中 leftOperand 的短形式（如 location），scopes/ruleTypes 预留，
 * 供将来升级为后端自描述元数据（方案 A）时扩展。
 * </p>
 */
@Path("/policycatalog")
public class PolicyCatalogApiController {

    public record ConstraintDescriptor(String key, List<String> scopes, List<String> ruleTypes) {
    }

    private final List<ConstraintDescriptor> operands;

    public PolicyCatalogApiController(List<ConstraintDescriptor> operands) {
        this.operands = operands;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response getCatalog() {
        var body = new LinkedHashMap<String, Object>();
        body.put("operands", operands);
        return Response.ok(body).build();
    }
}
