package com.enotrust.gbapi;

import com.enotrust.gbidentity.ConnectorRegistryStore;
import com.enotrust.gbsecurity.GuardGate;
import com.enotrust.gbsecurity.SecurityAction;
import com.enotrust.identity.IdentityApiExtension;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.HeaderParam;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.lang.management.ManagementFactory;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 运行状态定时上报扩展（连接器国标 6.2.6）。
 *
 * <p>上报内容不是"我还活着"三个字，而是可取证的运行态：连接器标识与版本、运行时长、
 * 身份凭证数、接入连接器注册数、已签发授权码数、当前最低认证等级。周期由
 * {@code gb.status.report.interval.seconds} 控制，地址由 {@code gb.status.report.target} 指定。</p>
 *
 * <p>没有地址就不启动定时任务（不空转、不假装在报）。验收可直接
 * {@code POST /api/gb/statusReport/trigger} 立刻发一次，不必等一个周期。</p>
 */
public class GbStatusReportExtension implements ServiceExtension {

    @Inject
    private WebService webService;

    private final Instant startedAt = Instant.now();

    @Override
    public String name() {
        return "GB/T Status Report";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        boolean enabled = truthy(context.getSetting("gb.status.report.enabled", "false"));
        String target = context.getSetting("gb.status.report.target", "");
        int interval = parseInt(context.getSetting("gb.status.report.interval.seconds", "300"), 300);

        GbStatusReporter reporter = GbStatusReporter.shared();
        reporter.configure(enabled, target, interval, () -> payload(context));

        webService.registerResource(new StatusReportController(reporter));

        context.getMonitor().info("GbStatusReportExtension: 状态上报 enabled=" + enabled
                + "，target=" + (target.isBlank() ? "未配置" : target)
                + "，周期=" + interval + "s；"
                + (enabled && !target.isBlank()
                        ? "定时任务已启动，首次约 5 秒后"
                        : "未启动定时任务（缺地址或未启用）"));
    }

    @Override
    public void shutdown() {
        GbStatusReporter.shared().shutdown();
    }

    /** 状态报文：只放能核对的字段，不放"看起来很像"的编造指标。 */
    private Map<String, Object> payload(ServiceExtensionContext context) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("connectorId", context.getSetting("gb.connector.sn",
                context.getSetting("edc.participant.id", "unknown")));
        p.put("connectorName", GbText.repair(context.getSetting("gb.connector.name", "unknown")));
        p.put("connectorAddress", context.getSetting("gb.connector.address", ""));
        p.put("version", context.getSetting("gb.connector.version", ""));
        p.put("connectorType", context.getSetting("gb.connector.type", ""));
        p.put("networkType", context.getSetting("gb.connector.networkType", ""));
        p.put("status", "RUNNING");
        p.put("startedAt", startedAt.toString());
        p.put("uptimeSeconds", java.time.Duration.between(startedAt, Instant.now()).toSeconds());

        Map<String, Object> counts = new LinkedHashMap<>();
        counts.put("identityCredentials", IdentityApiExtension.sharedCredentialStore().all().size());
        counts.put("trustAnchors", IdentityApiExtension.sharedCredentialStore().roots().size());
        counts.put("registeredConnectors", ConnectorRegistryStore.shared().size());
        counts.put("authTickets", GbAuthService.shared().size());
        p.put("counts", counts);
        p.put("minAuthLevel", GbAuthService.shared().minLevel());
        p.put("jvmUptimeSeconds", ManagementFactory.getRuntimeMXBean().getUptime() / 1000);
        return p;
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

    /** 上报状态查询与手工触发（非国标接口，验收用）。 */
    @Path("/gb/statusReport")
    @Produces(MediaType.APPLICATION_JSON)
    public static class StatusReportController {

        private final GbStatusReporter reporter;

        StatusReportController(GbStatusReporter reporter) {
            this.reporter = reporter;
        }

        /** 当前状态与送达证据。 */
        @GET
        public Response state() {
            return Response.ok(GbResponse.data(GbReturnCode.SUCCESS,
                    GbReturnCode.message(GbReturnCode.SUCCESS), reporter.snapshot(), null, null)).build();
        }

        /** 立刻上报一次（不用等周期）。 */
        @POST
        @Path("/trigger")
        public Response trigger(@HeaderParam("X-GB-Operator-Id") String operatorId,
                                @HeaderParam("X-GB-Operator-Token") String token) {
            Response denied = GuardGate.require(SecurityAction.STATUS_TRIGGER, operatorId, token);
            if (denied != null) return denied;
            GbStatusReporter.ReportResult r = reporter.reportNow();
            Map<String, Object> data = new LinkedHashMap<>(reporter.snapshot());
            data.put("triggered", true);
            data.put("result", r.ok() ? "SUCCESS" : "FAILED");
            data.put("detail", r.detail());
            return Response.ok(GbResponse.data(
                    r.ok() ? GbReturnCode.SUCCESS : GbReturnCode.INTERFACE_UNAVAILABLE,
                    r.detail(), data, null, null)).build();
        }
    }
}
