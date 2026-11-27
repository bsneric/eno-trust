package com.enotrust.gbapi;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

/**
 * 运行状态定时上报（连接器国标 6.2.6）。
 *
 * <p>M5 自评时这一条是"配置项有、实现没有"——`gb.status.report.target` 配了地址也没人发。
 * 本类把它做成真的：按 {@code gb.status.report.interval.seconds} 定时 POST 状态报文，
 * 成功/失败都留痕（次数、最近一次时间、最近错误、HTTP 状态码）。</p>
 *
 * <p><b>判定口径（与 TLS 探活同一套思路）</b>：`status` 不采信"配置里写了 enabled=true"，
 * 只认送达证据——</p>
 * <ul>
 *   <li>{@code IMPLEMENTED}：enabled + 有 target + 至少成功送达过一次</li>
 *   <li>{@code FAILING}：enabled + 有 target，但最近一次失败、且从未成功过</li>
 *   <li>{@code CONFIG_ONLY}：enabled + 有 target，还没到第一次上报时间，没有送达证据</li>
 *   <li>{@code NOT_ENABLED}：未启用或没配地址</li>
 * </ul>
 * <p>失败会继续重试（固定周期），不会因为一次失败就把开关关掉——但也不会把失败记成成功。</p>
 */
public final class GbStatusReporter {

    public static final String IMPLEMENTED = "IMPLEMENTED";
    public static final String CONFIG_ONLY = "CONFIG_ONLY";
    public static final String FAILING = "FAILING";
    public static final String NOT_ENABLED = "NOT_ENABLED";

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private final HttpClient http = HttpClient.newBuilder()
            .connectTimeout(Duration.ofSeconds(5))
            .build();

    private volatile boolean enabled;
    private volatile String target = "";
    private volatile int intervalSeconds = 300;
    private volatile Supplier<Map<String, Object>> payloadSupplier = LinkedHashMap::new;

    private final AtomicInteger successCount = new AtomicInteger();
    private final AtomicInteger failureCount = new AtomicInteger();
    private volatile String lastAttemptAt = "";
    private volatile String lastSuccessAt = "";
    private volatile String lastError = "";
    private volatile int lastHttpStatus;
    private volatile int lastPayloadBytes;
    private volatile String lastPayload = "";
    /** 最近一次尝试是否成功——决定当前状态，避免"曾经成功过一次"就一直报 IMPLEMENTED。 */
    private volatile boolean lastAttemptOk;

    private ScheduledExecutorService scheduler;

    private GbStatusReporter() {
    }

    public static GbStatusReporter shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final GbStatusReporter INSTANCE = new GbStatusReporter();
    }

    /**
     * 配置上报参数并启动定时任务。
     *
     * @param payloadSupplier 状态报文构造器（由扩展注入，含连接器标识、运行时长、各模块计数）
     */
    public synchronized void configure(boolean enabled, String target, int intervalSeconds,
                                       Supplier<Map<String, Object>> payloadSupplier) {
        this.enabled = enabled;
        this.target = target == null ? "" : target.trim();
        this.intervalSeconds = intervalSeconds <= 0 ? 300 : intervalSeconds;
        if (payloadSupplier != null) {
            this.payloadSupplier = payloadSupplier;
        }
        if (this.enabled && !this.target.isBlank()) {
            startScheduler();
        } else {
            stopScheduler();
        }
    }

    private void startScheduler() {
        if (scheduler != null && !scheduler.isShutdown()) {
            return;
        }
        scheduler = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "gb-status-report");
            t.setDaemon(true);
            return t;
        });
        // 首次延迟 5 秒（等运行时起来），之后固定间隔
        scheduler.scheduleWithFixedDelay(this::safeReport, 5, intervalSeconds, TimeUnit.SECONDS);
    }

    private void stopScheduler() {
        if (scheduler != null) {
            scheduler.shutdownNow();
            scheduler = null;
        }
    }

    public synchronized void shutdown() {
        stopScheduler();
    }

    private void safeReport() {
        try {
            reportNow();
        } catch (Exception e) {
            // 定时任务里抛异常会静默终止后续调度，这里必须兜住
            lastError = "上报任务异常: " + e.getMessage();
        }
    }

    /** 立即上报一次（定时任务与手工触发共用）。 */
    public synchronized ReportResult reportNow() {
        if (target.isBlank()) {
            return ReportResult.fail(NOT_ENABLED, "未配置上报地址 gb.status.report.target");
        }
        String body;
        try {
            Map<String, Object> payload = new LinkedHashMap<>(payloadSupplier.get());
            payload.put("reportType", "connectorStatus");
            payload.put("reportedAt", Instant.now().toString());
            body = MAPPER.writeValueAsString(payload);
        } catch (Exception e) {
            failureCount.incrementAndGet();
            lastAttemptOk = false;
            lastAttemptAt = Instant.now().toString();
            lastError = "报文构造失败: " + e.getMessage();
            return ReportResult.fail(GB(), lastError);
        }

        lastAttemptAt = Instant.now().toString();
        lastPayloadBytes = body.getBytes(java.nio.charset.StandardCharsets.UTF_8).length;
        lastPayload = body;
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(target))
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", "application/json; charset=UTF-8")
                    .POST(HttpRequest.BodyPublishers.ofString(body))
                    .build();
            HttpResponse<String> resp = http.send(req, HttpResponse.BodyHandlers.ofString());
            lastHttpStatus = resp.statusCode();
            if (resp.statusCode() >= 200 && resp.statusCode() < 300) {
                successCount.incrementAndGet();
                lastSuccessAt = Instant.now().toString();
                lastError = "";
                lastAttemptOk = true;
                return ReportResult.ok("上报成功，HTTP " + resp.statusCode()
                        + "，报文 " + lastPayloadBytes + " 字节");
            }
            failureCount.incrementAndGet();
            lastAttemptOk = false;
            lastError = "对端返回 HTTP " + resp.statusCode() + "（非 2xx 视为失败）";
            return ReportResult.fail(FAILING, lastError);
        } catch (Exception e) {
            failureCount.incrementAndGet();
            lastAttemptOk = false;
            lastError = e.getClass().getSimpleName()
                    + (e.getMessage() == null ? "：无详细消息（检查地址是否可达）" : ": " + e.getMessage());
            return ReportResult.fail(FAILING, "上报失败: " + lastError);
        }
    }

    /** 供能力接口输出：状态与全部送达证据。 */
    public Map<String, Object> snapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        s.put("enabled", enabled);
        s.put("target", target);
        s.put("intervalSeconds", String.valueOf(intervalSeconds));
        s.put("status", status());
        s.put("successCount", successCount.get());
        s.put("failureCount", failureCount.get());
        s.put("lastAttemptAt", lastAttemptAt);
        s.put("lastSuccessAt", lastSuccessAt);
        s.put("lastHttpStatus", lastHttpStatus);
        s.put("lastPayloadBytes", lastPayloadBytes);
        s.put("lastError", lastError);
        s.put("schedulerRunning", scheduler != null && !scheduler.isShutdown());
        s.put("evidence", "IMPLEMENTED 只在上报真实送达（2xx）后成立；配置 enabled=true 本身不构成证据");
        return s;
    }

    private String status() {
        if (!enabled || target.isBlank()) {
            return NOT_ENABLED;
        }
        // 优先反映"当前"能不能报：最近一次失败就是 FAILING，哪怕历史上成功过
        if (!lastAttemptOk && failureCount.get() > 0) {
            return FAILING;
        }
        if (successCount.get() > 0) {
            return IMPLEMENTED;
        }
        return CONFIG_ONLY;
    }

    private static String GB() {
        return com.enotrust.gbapi.GbReturnCode.INTERFACE_UNAVAILABLE;
    }

    /** 上报结果。 */
    public record ReportResult(boolean ok, String status, String detail) {
        static ReportResult ok(String detail) {
            return new ReportResult(true, IMPLEMENTED, detail);
        }

        static ReportResult fail(String status, String detail) {
            return new ReportResult(false, status, detail);
        }
    }
}
