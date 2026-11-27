package com.enotrust.gbaudit;

import com.enotrust.gbapi.GbResponse;
import com.enotrust.gbapi.GbReturnCode;
import com.enotrust.gbsecurity.GuardGate;
import com.enotrust.gbsecurity.SecurityAction;
import com.fasterxml.jackson.databind.ObjectMapper;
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

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 审计日志扩展（连接器国标 6.2.5，身份国标 9.1 d）。
 *
 * <p>启动即写一条 {@code SYSTEM / CONNECTOR_START}，证明日志链路真的通——不是
 * "配了目录就算有日志"。之后由各业务/操作点调用 {@link GbAuditLog#record} 写入。</p>
 *
 * <p>清理任务每日执行一次，首次延迟 2 分钟（避开启动期）；也可
 * {@code POST /api/gb/audit/prune} 手工触发。日志目录 {@code gb.log.dir} 默认
 * {@code logs/gb-audit}，已在 .gitignore 中。</p>
 */
public class GbAuditExtension implements ServiceExtension {

    @Inject
    private WebService webService;

    private ScheduledExecutorService scheduler;

    @Override
    public String name() {
        return "GB/T Audit Log";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        boolean enabled = truthy(context.getSetting("gb.log.enabled", "true"));
        String dirText = context.getSetting("gb.log.dir", "logs/gb-audit");
        String cats = context.getSetting("gb.log.categories", "system,operation,business");
        int retention = parseInt(context.getSetting("gb.log.retention.days", "180"), 180);
        int archiveRetention = parseInt(
                context.getSetting("gb.log.archive.retention.days", "365"), 365);
        String usageRules = context.getSetting("gb.log.usage.rules", "identityId,productId");

        GbAuditLog.shared().configure(enabled, java.nio.file.Path.of(dirText),
                retention, archiveRetention, cats);
        UsageMeter.shared().configure(usageRules);

        webService.registerResource(new AuditController());

        if (enabled) {
            Map<String, Object> d = new LinkedHashMap<>();
            d.put("connectorId", context.getSetting("gb.connector.sn",
                    context.getSetting("edc.participant.id", "unknown")));
            d.put("version", context.getSetting("gb.connector.version", ""));
            d.put("dir", dirText);
            d.put("categories", cats);
            d.put("retentionDays", retention);
            d.put("archiveRetentionDays", archiveRetention);
            d.put("usageRules", usageRules);
            GbAuditLog.shared().record(AuditCategory.SYSTEM, "CONNECTOR_START",
                    AuditContext.of("system"), "SUCCESS", d);
            startScheduler();
        }

        context.getMonitor().info("GbAuditExtension: 日志 enabled=" + enabled
                + "，dir=" + dirText + "，三类=" + cats
                + "，留存=" + retention + "d/归档=" + archiveRetention + "d"
                + "，用量规则=" + usageRules
                + (enabled ? "；清理任务已排程（首次 2 分钟后）" : "；未启用"));
    }

    private void startScheduler() {
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "gb-audit-prune");
            t.setDaemon(true);
            return t;
        });
        scheduler.scheduleWithFixedDelay(this::safePrune, 120, 24 * 3600, TimeUnit.SECONDS);
    }

    private void safePrune() {
        try {
            Map<String, Object> r = GbAuditLog.shared().prune();
            GbAuditLog.shared().record(AuditCategory.SYSTEM, "LOG_PRUNE",
                    AuditContext.of("system"), Boolean.TRUE.equals(r.get("ok")) ? "SUCCESS" : "PARTIAL",
                    new LinkedHashMap<>(r));
        } catch (Exception e) {
            // 定时任务里未捕获异常会静默终止后续调度
            GbAuditLog.shared().record(AuditCategory.SYSTEM, "LOG_PRUNE_ERROR",
                    AuditContext.of("system"), "FAILED",
                    Map.of("error", e.getClass().getSimpleName() + ": " + e.getMessage()));
        }
    }

    @Override
    public void shutdown() {
        if (scheduler != null) {
            scheduler.shutdownNow();
        }
        GbAuditLog.shared().record(AuditCategory.SYSTEM, "CONNECTOR_STOP",
                AuditContext.of("system"), "SUCCESS", Map.of("reason", "进程退出"));
    }

    private static boolean truthy(String v) {
        return v != null && ("true".equalsIgnoreCase(v.trim()) || "1".equals(v.trim()));
    }

    private static int parseInt(String v, int def) {
        try {
            return Integer.parseInt(v.trim());
        } catch (Exception e) {
            return def;
        }
    }

    /** 审计日志验收接口（非国标路径，供检查与人工取证）。 */
    @Path("/gb/audit")
    @Produces(MediaType.APPLICATION_JSON)
    public static class AuditController {

        private final ObjectMapper mapper = new ObjectMapper();

        /** 日志能力快照：各分类条数、链状态、留存执行情况、用量聚合。 */
        @GET
        @Path("/stats")
        public Response stats(@HeaderParam("X-GB-Operator-Id") String operatorId,
                              @HeaderParam("X-GB-Operator-Token") String token) {
            Response denied = GuardGate.require(SecurityAction.AUDIT_READ, operatorId, token);
            if (denied != null) return denied;
            return ok(GbAuditLog.shared().snapshot(), "日志能力快照");
        }

        /** 哈希链校验：改一个字段、删一行都会在这里暴露。 */
        @GET
        @Path("/verify")
        public Response verify(@HeaderParam("X-GB-Operator-Id") String operatorId,
                               @HeaderParam("X-GB-Operator-Token") String token) {
            Response denied = GuardGate.require(SecurityAction.AUDIT_READ, operatorId, token);
            if (denied != null) return denied;
            Map<String, Object> v = GbAuditLog.shared().verify();
            return ok(v, Boolean.TRUE.equals(v.get("ok")) ? "哈希链校验通过" : "哈希链校验发现问题");
        }

        /** 立即执行一次留存清理（归档/删除）。 */
        @POST
        @Path("/prune")
        public Response prune(@HeaderParam("X-GB-Operator-Id") String operatorId,
                              @HeaderParam("X-GB-Operator-Token") String token) {
            Response denied = GuardGate.require(SecurityAction.AUDIT_PRUNE, operatorId, token);
            if (denied != null) return denied;
            Map<String, Object> r = GbAuditLog.shared().prune();
            GbAuditLog.shared().record(AuditCategory.SYSTEM, "LOG_PRUNE_MANUAL",
                    AuditContext.of("system"), Boolean.TRUE.equals(r.get("ok")) ? "SUCCESS" : "PARTIAL",
                    new LinkedHashMap<>(r));
            return ok(r, String.valueOf(r.get("detail")));
        }

        /**
         * 留存策略自检：造 N 条时间戳回填的<b>合成</b>记录，再调 /prune 就能看到
         * 它们被归档或删除。合成记录带 synthetic=true，不计入真实日志量。
         */
        @POST
        @Path("/test/backdate")
        public Response backdate(@HeaderParam("X-GB-Operator-Id") String operatorId,
                                 @HeaderParam("X-GB-Operator-Token") String token,
                                 String body) {
            Response denied = GuardGate.require(SecurityAction.AUDIT_BACKDATE, operatorId, token);
            if (denied != null) return denied;
            Map<String, Object> req = parse(body);
            int daysAgo = (int) longOf(req.get("daysAgo"), 200);
            int count = (int) longOf(req.get("count"), 1);
            String catText = String.valueOf(req.getOrDefault("category", "system"));
            AuditCategory cat = AuditCategory.of(catText);
            if (cat == null) {
                return Response.status(400).entity(GbResponse.validationError(
                        GbReturnCode.FORMAT_ERROR, "category 只接受 system/operation/business")).build();
            }
            java.util.List<Long> seqs = new java.util.ArrayList<>();
            for (int i = 0; i < Math.min(Math.max(count, 1), 20); i++) {
                long seq = GbAuditLog.shared().backdate(cat, "RETENTION_SELFTEST", daysAgo,
                        Map.of("purpose", "验证留存清理会按天数执行"));
                seqs.add(seq);
            }
            Map<String, Object> data = new LinkedHashMap<>();
            data.put("written", seqs.size());
            data.put("category", cat.code());
            data.put("daysAgo", daysAgo);
            data.put("seqs", seqs);
            data.put("synthetic", true);
            data.put("note", "合成记录，仅用于验证清理机制；真实日志量与合规判定不采信这批数据");
            return ok(data, "已写入 " + seqs.size() + " 条回填记录（daysAgo=" + daysAgo + "）");
        }

        /** 审计溯源：活动目录与归档目录一起查。 */
        @GET
        @Path("/query")
        public Response query(@HeaderParam("X-GB-Operator-Id") String operatorId,
                              @HeaderParam("X-GB-Operator-Token") String token,
                              @QueryParam("category") String category,
                              @QueryParam("event") String event,
                              @QueryParam("identityId") String identityId,
                              @QueryParam("from") String from,
                              @QueryParam("to") String to,
                              @QueryParam("limit") int limit) {
            Response denied = GuardGate.require(SecurityAction.AUDIT_READ, operatorId, token);
            if (denied != null) return denied;
            return ok(GbAuditLog.shared().query(category, event, identityId, from, to, limit),
                    "审计检索结果");
        }

        /** 调用次数/时长/用量聚合（规则可配）。 */
        @GET
        @Path("/usage")
        public Response usage(@HeaderParam("X-GB-Operator-Id") String operatorId,
                              @HeaderParam("X-GB-Operator-Token") String token) {
            Response denied = GuardGate.require(SecurityAction.USAGE_READ, operatorId, token);
            if (denied != null) return denied;
            return ok(UsageMeter.shared().snapshot(), "用量聚合");
        }

        private Response ok(Object data, String message) {
            return Response.ok(GbResponse.data(GbReturnCode.SUCCESS, message, data, null, null)).build();
        }

        @SuppressWarnings("unchecked")
        private Map<String, Object> parse(String body) {
            if (body == null || body.isBlank()) {
                return new LinkedHashMap<>();
            }
            try {
                return mapper.readValue(body, Map.class);
            } catch (Exception e) {
                return new LinkedHashMap<>();
            }
        }

        private static long longOf(Object o, long def) {
            if (o instanceof Number n) {
                return n.longValue();
            }
            try {
                return Long.parseLong(String.valueOf(o));
            } catch (Exception e) {
                return def;
            }
        }
    }
}
