package com.enotrust.gbaudit;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 调用次数/使用时长/使用量统计（连接器国标 6.2.5 b："可按用户自定义规则记录"）。
 *
 * <p>规则由 {@code gb.log.usage.rules} 配置，是维度名列表，例如
 * {@code identityId,productId} 表示按"谁用了哪个数据产品"聚合。维度值取自
 * 审计上下文与记录 detail，缺值记 {@code ?}，不猜。</p>
 *
 * <p><b>口径说明</b>：单次调用的次数/时长/字节数已经写进业务日志（持久、可追溯），
 * 本类只是内存里的实时聚合视图，<b>重启清零</b>。要长期用量台账，应以日志为准重算——
 * 这里不假装自己是一张持久账本。</p>
 */
public final class UsageMeter {

    private final Map<String, Counter> groups = new ConcurrentHashMap<>();
    private final AtomicLong samples = new AtomicLong();
    private volatile List<String> rules = List.of("identityId");

    private UsageMeter() {
    }

    public static UsageMeter shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final UsageMeter INSTANCE = new UsageMeter();
    }

    private static final class Counter {
        final AtomicLong count = new AtomicLong();
        final AtomicLong durationMs = new AtomicLong();
        final AtomicLong bytes = new AtomicLong();
        volatile String lastAt = "";
    }

    /** 配置聚合维度；非法或空值退回 identityId。 */
    public void configure(String rulesCsv) {
        if (rulesCsv == null || rulesCsv.isBlank()) {
            return;
        }
        List<String> parsed = new ArrayList<>();
        for (String s : rulesCsv.split(",")) {
            String t = s.trim();
            if (!t.isEmpty()) {
                parsed.add(t);
            }
        }
        if (!parsed.isEmpty()) {
            this.rules = List.copyOf(parsed);
        }
    }

    public List<String> rules() {
        return rules;
    }

    /** 记一次调用。durationMs/bytes 由调用方实测，不要传估算值。 */
    public void record(Map<String, String> dims, long durationMs, long bytes) {
        StringBuilder key = new StringBuilder();
        for (String r : rules) {
            if (key.length() > 0) {
                key.append('/');
            }
            String v = dims == null ? null : dims.get(r);
            key.append(v == null || v.isBlank() ? "?" : v);
        }
        Counter c = groups.computeIfAbsent(key.toString(), k -> new Counter());
        c.count.incrementAndGet();
        c.durationMs.addAndGet(Math.max(0, durationMs));
        c.bytes.addAndGet(Math.max(0, bytes));
        c.lastAt = Instant.now().toString();
        samples.incrementAndGet();
    }

    /** 聚合视图。rows 按调用次数降序，最多 20 行。 */
    public Map<String, Object> snapshot() {
        Map<String, Object> out = new LinkedHashMap<>();
        out.put("rules", rules);
        out.put("ruleText", String.join(",", rules));
        out.put("samples", samples.get());
        out.put("groupCount", groups.size());

        long totalCount = 0;
        long totalDuration = 0;
        long totalBytes = 0;
        List<Map<String, Object>> rows = new ArrayList<>();
        for (Map.Entry<String, Counter> e : groups.entrySet()) {
            Counter c = e.getValue();
            long n = c.count.get();
            long d = c.durationMs.get();
            totalCount += n;
            totalDuration += d;
            totalBytes += c.bytes.get();
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("key", e.getKey());
            row.put("count", n);
            row.put("durationMs", d);
            row.put("avgDurationMs", n == 0 ? 0 : d / n);
            row.put("bytes", c.bytes.get());
            row.put("lastAt", c.lastAt);
            rows.add(row);
        }
        rows.sort(Comparator.comparingLong(r -> -((Number) r.get("count")).longValue()));
        out.put("rows", rows.size() > 20 ? rows.subList(0, 20) : rows);

        Map<String, Object> totals = new LinkedHashMap<>();
        totals.put("count", totalCount);
        totals.put("durationMs", totalDuration);
        totals.put("bytes", totalBytes);
        out.put("totals", totals);
        out.put("note", "内存聚合视图，重启清零；单次调用的次数/时长/字节已写业务日志，"
                + "长期台账应以日志为准重算");
        return out;
    }
}
