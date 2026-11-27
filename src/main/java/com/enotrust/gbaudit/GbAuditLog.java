package com.enotrust.gbaudit;

import com.fasterxml.jackson.databind.ObjectMapper;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 审计日志落地（连接器国标 6.2.5 a/b/c，身份国标 9.1 d，检查项 SC-07/SC-08/IAM-09/IAM-10/IAM-13）。
 *
 * <p>M5 自评时 SC-07/SC-08 停在"部分"的原因很直接：配置里有
 * {@code gb.log.categories}、{@code gb.log.retention.days}，工程里没有一行写日志的代码。
 * 配置项不是能力。本类做三件配置声明做不到的事：</p>
 *
 * <ol>
 *   <li><b>真落盘</b>：每类日志写 {@code <dir>/<category>-<yyyy-MM-dd>.jsonl}，一行一条，
 *       进程重启后仍在。{@code IMPLEMENTED} 只在"真的有非合成记录写进文件"后成立。</li>
 *   <li><b>可验篡改</b>：每类一条 SHA-256 哈希链，{@code hash = H(prevHash | 字段 | detail)}。
 *       改一个字段、删一行、插一行都会在 {@link #verify()} 里暴露（IAM-13 的链式哈希要求）。
 *       注意边界：链式哈希是<b>可检测</b>篡改，不等于不可篡改——没有 WORM 存储或外部锚定。</li>
 *   <li><b>留存可执行</b>：按天分文件，超过 {@code retentionDays} 移入 {@code archive/}（归档，
 *       审计溯源仍可查），超过 {@code archiveRetentionDays} 才删除。{@link #prune()} 记录每次
 *       清理结果；{@link #backdate} 造带旧时间戳的<b>合成</b>记录，用来在几分钟内验证
 *       180 天策略真的会执行——否则"留存 180 天"只能靠等半年，等于不可验证。</li>
 * </ol>
 *
 * <p>三条硬边界：合成记录一律带 {@code synthetic=true} 并单独计数，绝不计入真实日志量；
 * 哈希链不防"有写权限的人重算整条链"（那需要外部锚定）；日志内容不写凭证明文，只写掩码。</p>
 */
public final class GbAuditLog {

    public static final String IMPLEMENTED = "IMPLEMENTED";
    public static final String CONFIG_ONLY = "CONFIG_ONLY";
    public static final String NOT_ENABLED = "NOT_ENABLED";
    public static final String DEGRADED = "DEGRADED";

    public static final String GENESIS = "GENESIS";

    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String SEP = "\u001f";

    private final Object lock = new Object();
    private final Map<AuditCategory, Chain> chains = new EnumMap<>(AuditCategory.class);

    private volatile boolean enabled;
    private volatile Path dir;
    private volatile Path archiveDir;
    /** 被清理删掉的日文件覆盖过的序号区间。<b>没有它，合法清理会被验成"删记录"。</b> */
    private volatile Path tombstoneFile;
    private volatile int retentionDays = 180;
    private volatile int archiveRetentionDays = 365;
    private volatile String configuredCategories = "";

    private final AtomicInteger pruneRuns = new AtomicInteger();
    private final AtomicInteger archivedFiles = new AtomicInteger();
    private final AtomicInteger purgedFiles = new AtomicInteger();
    private volatile String lastPruneAt = "";
    private volatile String lastPruneDetail = "";
    private volatile String lastError = "";
    private volatile String lastWriteAt = "";
    private volatile long writtenSinceStart;

    private volatile boolean dirty = true;
    private volatile Stats cache;

    private GbAuditLog() {
    }

    public static GbAuditLog shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final GbAuditLog INSTANCE = new GbAuditLog();
    }

    /** 每类的链状态。seq/head 在启动时从文件恢复，保证重启后不断链。 */
    private static final class Chain {
        long seq;
        String head = GENESIS;
        long real;
        long synthetic;
        String lastAt = "";
    }

    // ── 配置 ────────────────────────────────────────────────────────────

    public synchronized void configure(boolean enabled, Path dir, int retentionDays,
                                       int archiveRetentionDays, String categories) {
        this.enabled = enabled;
        this.configuredCategories = categories == null ? "" : categories;
        this.retentionDays = Math.max(1, retentionDays);
        this.archiveRetentionDays = Math.max(this.retentionDays, archiveRetentionDays);
        if (dir == null) {
            this.enabled = false;
            return;
        }
        this.dir = dir.toAbsolutePath().normalize();
        this.archiveDir = this.dir.resolve("archive");
        this.tombstoneFile = this.archiveDir.resolve("deleted-seqs.jsonl");
        try {
            if (enabled) {
                Files.createDirectories(this.archiveDir);
            }
        } catch (IOException e) {
            this.enabled = false;
            this.lastError = "日志目录创建失败: " + e.getMessage();
            return;
        }
        if (enabled) {
            restoreChains();
        }
        dirty = true;
    }

    public boolean enabled() {
        return enabled;
    }

    public int retentionDays() {
        return retentionDays;
    }

    public int archiveRetentionDays() {
        return archiveRetentionDays;
    }

    /** 从已有文件的最后一条恢复每类 seq 与链头（取最大 seq，兼容回填的旧日期文件）。 */
    private void restoreChains() {
        chains.clear();
        for (AuditCategory cat : AuditCategory.values()) {
            Chain c = new Chain();
            for (Map<String, Object> rec : loadAll(cat)) {
                long seq = num(rec.get("seq"));
                if (seq >= c.seq) {
                    c.seq = seq;
                    c.head = String.valueOf(rec.get("hash"));
                }
            }
            chains.put(cat, c);
        }
    }

    // ── 写入 ────────────────────────────────────────────────────────────

    /** 记一条审计日志；未启用或写失败返回 -1（调用方不应据此改变业务结果）。 */
    public long record(AuditCategory cat, String event, AuditContext ctx,
                       String result, Map<String, Object> detail) {
        if (!enabled || cat == null) {
            return -1;
        }
        return append(cat, Instant.now().toString(), event, ctx, result, detail, false);
    }

    /**
     * 造一条带旧时间戳的合成记录，用于验证留存清理真的会执行。
     *
     * <p>合成记录 {@code synthetic=true}，单独计数，不参与"真实日志量"。</p>
     */
    public long backdate(AuditCategory cat, String event, int daysAgo,
                         Map<String, Object> detail) {
        if (!enabled) {
            return -1;
        }
        int days = Math.max(0, daysAgo);
        String ts = Instant.now().minus(days, ChronoUnit.DAYS).toString();
        Map<String, Object> d = new LinkedHashMap<>();
        if (detail != null) {
            d.putAll(detail);
        }
        d.put("synthetic", true);
        d.put("note", "留存策略自检用合成记录（时间戳回填 " + days + " 天），不代表真实业务发生");
        return append(cat, ts, event, AuditContext.of("selftest"), "SYNTHETIC", d, true);
    }

    private long append(AuditCategory cat, String ts, String event, AuditContext ctx,
                        String result, Map<String, Object> detail, boolean synthetic) {
        String line;
        long seq;
        synchronized (lock) {
            Chain c = chains.computeIfAbsent(cat, k -> new Chain());
            seq = c.seq + 1;
            String prev = c.head;
            String canonical = canonical(seq, ts, cat, event, result, ctx, synthetic, detail);
            String hash = sha256(prev + SEP + canonical);

            Map<String, Object> m = new LinkedHashMap<>();
            m.put("seq", seq);
            m.put("ts", ts);
            m.put("category", cat.code());
            m.put("event", event == null ? "" : event);
            m.put("result", result == null ? "" : result);
            m.put("identityId", ctx.identityId());
            m.put("principalId", ctx.principalId());
            m.put("executorId", ctx.executorId());
            m.put("executorType", ctx.executorType());
            m.put("executorSource", ctx.executorSource());
            m.put("channel", ctx.channel());
            m.put("purpose", ctx.purpose());
            m.put("synthetic", synthetic);
            m.put("detail", detail == null ? Map.of() : detail);
            m.put("prevHash", prev);
            m.put("hash", hash);
            try {
                line = MAPPER.writeValueAsString(m) + "\n";
            } catch (IOException e) {
                lastError = "日志序列化失败: " + e.getMessage();
                return -1;
            }

            Path file = fileFor(cat, ts, false);
            try {
                Files.createDirectories(file.getParent());
                Files.writeString(file, line, StandardCharsets.UTF_8,
                        StandardOpenOption.CREATE, StandardOpenOption.APPEND);
            } catch (IOException e) {
                lastError = "日志写入失败: " + e.getMessage();
                return -1;
            }

            c.seq = seq;
            c.head = hash;
            c.lastAt = ts;
            if (synthetic) {
                c.synthetic++;
            } else {
                c.real++;
            }
            writtenSinceStart++;
            lastWriteAt = Instant.now().toString();
            dirty = true;
            return seq;
        }
    }

    private Path fileFor(AuditCategory cat, String ts, boolean archive) {
        LocalDate day = Instant.parse(ts).atZone(ZoneId.systemDefault()).toLocalDate();
        return (archive ? archiveDir : dir).resolve(cat.code() + "-" + day + ".jsonl");
    }

    // ── 校验（IAM-13 链式哈希） ──────────────────────────────────────────

    /**
     * 校验哈希链。
     *
     * <p>三个口径分开报：{@code contentTampered} 是"某条内容与自身 hash 不符"（改字段、改 json）；
     * {@code linkBroken} 是"前后两条接不上"（删改中间一条）；{@code deletedInFile} 是
     * "序号缺失且这些序号在全部日文件（含归档）里都找不到"——只有真被删才会这样。</p>
     *
     * <p>不作为篡改计数的两类：{@code seqGaps}（跨文件缺口，归档/清理按天删文件本来就会留）、
     * {@code seqOutOfOrder}（中间序号存在、只是落在别的日文件里，例如回填旧时间戳的合成记录）。
     * 这两类如果也算篡改，报告会天天报红，久了就没人看告警了。</p>
     */
    public Map<String, Object> verify() {
        Map<String, Object> out = new LinkedHashMap<>();
        long checked = 0;
        long contentTampered = 0;
        long linkBroken = 0;
        long deletedInFile = 0;
        long seqOutOfOrder = 0;
        long seqGaps = 0;
        long unparsable = 0;
        List<Map<String, Object>> issues = new ArrayList<>();
        Map<String, List<long[]>> tombstones = loadTombstones();

        for (AuditCategory cat : AuditCategory.values()) {
            List<Map<String, Object>> recs = loadAll(cat);
            recs.sort(Comparator.comparingLong(r -> num(r.get("seq"))));
            // 该分类下所有出现过的序号（含归档文件）：用来区分"记录写进了别的日文件"
            // 和"记录被删掉了"——只看当前文件里的序号会把前者误判成篡改。
            java.util.Set<Long> present = new java.util.HashSet<>();
            for (Map<String, Object> r : recs) {
                present.add(num(r.get("seq")));
            }
            List<long[]> cleanedSeqs = tombstones.getOrDefault(cat.code(), List.of());
            long prevSeq = -1;
            String prevHash = null;
            String prevFile = null;
            for (Map<String, Object> r : recs) {
                checked++;
                long seq = num(r.get("seq"));
                String recordedPrev = str(r.get("prevHash"));
                String expected = sha256(recordedPrev + SEP + canonicalFromMap(r));
                if (!expected.equals(str(r.get("hash")))) {
                    contentTampered++;
                    if (issues.size() < 20) {
                        issues.add(issue(cat, seq, "CONTENT_MISMATCH",
                                "hash 字段与内容重算结果不符", expected, str(r.get("hash"))));
                    }
                }
                if (prevHash != null) {
                    if (seq != prevSeq + 1) {
                        long missing = 0;
                        long cleaned = 0;
                        for (long s = prevSeq + 1; s < seq; s++) {
                            if (present.contains(s)) {
                                continue;
                            }
                            if (inTombstone(cleanedSeqs, s)) {
                                // 这个序号所在的日文件是留存清理正常删掉的，不是被谁删了记录
                                cleaned++;
                            } else {
                                missing++;
                            }
                        }
                        seqGaps += cleaned;
                        if (missing == 0) {
                            if (cleaned == 0) {
                                // 中间序号确实存在，只是落在别的日文件里（回填旧时间戳的合成记录），
                                // 不是删除，单独计数不计入篡改
                                seqOutOfOrder++;
                            }
                        } else {
                            // 这些序号在全部日文件（含归档）里都找不到，且不在任何清理存根区间内
                            deletedInFile += missing;
                            if (issues.size() < 20) {
                                issues.add(issue(cat, seq, "DELETION_IN_FILE",
                                        "序号断裂 " + missing + " 条且对应序号在全部日文件中均不存在（删除记录）",
                                        String.valueOf(prevSeq + 1), String.valueOf(seq)));
                            }
                        }
                    } else if (!recordedPrev.equals(prevHash)) {
                        linkBroken++;
                        if (issues.size() < 20) {
                            issues.add(issue(cat, seq, "LINK_BROKEN",
                                    "prevHash 与上一条 hash 不一致", prevHash, recordedPrev));
                        }
                    }
                }
                prevSeq = seq;
                prevHash = str(r.get("hash"));
                prevFile = str(r.get("_file"));
            }
        }

        boolean ok = contentTampered == 0 && linkBroken == 0
                && deletedInFile == 0 && unparsable == 0;
        out.put("ok", ok);
        out.put("checked", checked);
        out.put("contentTampered", contentTampered);
        out.put("linkBroken", linkBroken);
        out.put("deletedInFile", deletedInFile);
        out.put("seqOutOfOrder", seqOutOfOrder);
        out.put("seqGaps", seqGaps);
        out.put("unparsable", unparsable);
        out.put("issues", issues);
        out.put("mechanism", "SHA-256 哈希链（hash = H(prevHash|字段|detail)）");
        out.put("boundary", "可检测篡改，不等于不可篡改：有写权限者可整链重算；"
                + "需 WORM 存储或外部锚定才谈得上防篡改");
        return out;
    }

    private static Map<String, Object> issue(AuditCategory cat, long seq, String type,
                                             String detail, String expected, String actual) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("category", cat.code());
        m.put("seq", seq);
        m.put("type", type);
        m.put("detail", detail);
        m.put("expected", expected);
        m.put("actual", actual);
        return m;
    }

    // ── 留存与归档 ──────────────────────────────────────────────────────

    /**
     * 执行一次留存清理：超 hot 窗口的日文件归档，超归档窗口的删除。
     *
     * <p>按<b>文件名日期</b>判定，不按行内时间戳——文件是留存的最小单位，
     * 这样才能整文件移动/删除而不破坏剩余记录的链内自校验。</p>
     */
    public synchronized Map<String, Object> prune() {
        Map<String, Object> out = new LinkedHashMap<>();
        if (!enabled || dir == null) {
            out.put("ok", false);
            out.put("detail", "日志未启用，未执行清理");
            return out;
        }
        LocalDate today = LocalDate.now();
        LocalDate hotCutoff = today.minusDays(retentionDays);
        LocalDate archiveCutoff = today.minusDays(archiveRetentionDays);

        List<String> archived = new ArrayList<>();
        List<String> purged = new ArrayList<>();
        List<String> failed = new ArrayList<>();

        for (Path f : listLogFiles(dir)) {
            LocalDate d = dateOf(f);
            if (d != null && d.isBefore(hotCutoff)) {
                Path target = archiveDir.resolve(f.getFileName().toString());
                try {
                    Files.createDirectories(archiveDir);
                    if (Files.exists(target)) {
                        // 同名归档文件已存在（跨实例复用目录、时钟回拨、回填同日期合成记录都会这样）。
                        // 直接 move+REPLACE 会把已归档的历史记录整份丢掉，链校验随后报"删记录"。
                        // 这里改成追加合并：行序不影响校验（verify 按 seq 排序）。
                        String content = Files.readString(f, StandardCharsets.UTF_8);
                        Files.writeString(target, content.endsWith("\n") ? content : content + "\n",
                                StandardCharsets.UTF_8,
                                StandardOpenOption.CREATE, StandardOpenOption.APPEND);
                        Files.delete(f);
                    } else {
                        Files.move(f, target, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                    }
                    archived.add(f.getFileName().toString());
                } catch (IOException e) {
                    failed.add(f.getFileName() + ": " + e.getMessage());
                }
            }
        }
        for (Path f : listLogFiles(archiveDir)) {
            LocalDate d = dateOf(f);
            if (d != null && d.isBefore(archiveCutoff)) {
                try {
                    // 删之前记下这个文件覆盖的序号区间：之后 verify 才能把
                    // "合法清理留下的缺口"与"有人删了记录"分开报。
                    recordTombstone(f);
                    Files.delete(f);
                    purged.add(f.getFileName().toString());
                } catch (IOException e) {
                    failed.add("archive/" + f.getFileName() + ": " + e.getMessage());
                }
            }
        }

        pruneRuns.incrementAndGet();
        archivedFiles.addAndGet(archived.size());
        purgedFiles.addAndGet(purged.size());
        lastPruneAt = Instant.now().toString();
        lastPruneDetail = "归档 " + archived.size() + " 个、删除 " + purged.size()
                + " 个（hot=" + retentionDays + "d，archive=" + archiveRetentionDays + "d）";
        dirty = true;

        out.put("ok", failed.isEmpty());
        out.put("hotCutoff", hotCutoff.toString());
        out.put("archiveCutoff", archiveCutoff.toString());
        out.put("archived", archived);
        out.put("purged", purged);
        out.put("failed", failed);
        out.put("detail", lastPruneDetail);
        return out;
    }

    // ── 查询（审计溯源） ────────────────────────────────────────────────

    /**
     * 按条件检索（IAM-09 "支持归档与审计溯源"）。归档目录一并检索，
     * 否则一旦归档就查不到，等于假归档。
     */
    public Map<String, Object> query(String category, String event, String identityId,
                                     String fromDate, String toDate, int limit) {
        AuditCategory cat = category == null || category.isBlank() ? null : AuditCategory.of(category);
        List<AuditCategory> cats = cat == null ? List.of(AuditCategory.values())
                : List.of(cat);
        LocalDate from = parseDate(fromDate);
        LocalDate to = parseDate(toDate);
        int cap = limit <= 0 ? 50 : Math.min(limit, 500);

        List<Map<String, Object>> hits = new ArrayList<>();
        for (AuditCategory c : cats) {
            for (Map<String, Object> r : loadAll(c)) {
                if (event != null && !event.isBlank()
                        && !event.equalsIgnoreCase(str(r.get("event")))) {
                    continue;
                }
                if (identityId != null && !identityId.isBlank()
                        && !identityId.equals(str(r.get("identityId")))) {
                    continue;
                }
                LocalDate day = dayOf(str(r.get("ts")));
                if (day == null) {
                    continue;
                }
                if (from != null && day.isBefore(from)) {
                    continue;
                }
                if (to != null && day.isAfter(to)) {
                    continue;
                }
                hits.add(r);
            }
        }
        hits.sort((a, b) -> str(b.get("ts")).compareTo(str(a.get("ts"))));
        List<Map<String, Object>> page = hits.size() > cap ? hits.subList(0, cap) : hits;

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("total", hits.size());
        out.put("returned", page.size());
        out.put("records", new ArrayList<>(page));
        out.put("scope", "活动目录 + archive/ 归档目录（归档不等于丢弃）");
        return out;
    }

    // ── 能力快照（供 /api/gb/capabilities 与检查工具） ──────────────────

    /**
     * 输出日志能力快照。status 只认落盘证据：
     * 未启用 → NOT_ENABLED；无真实记录 → CONFIG_ONLY；有记录但链校验失败 → DEGRADED；
     * 有真实记录且链完好 → IMPLEMENTED。
     */
    public Map<String, Object> snapshot() {
        Map<String, Object> s = new LinkedHashMap<>();
        Stats st = stats();

        s.put("enabled", enabled);
        s.put("dir", dir == null ? "" : dir.toString());
        s.put("categories", configuredCategories);
        s.put("categoryCount", st.categoryCounts.size());
        s.put("categoryCounts", st.categoryCounts);
        s.put("retentionDays", String.valueOf(retentionDays));
        s.put("archiveRetentionDays", String.valueOf(archiveRetentionDays));
        s.put("appendOnlyEnabled", enabled);
        s.put("tamperEvidence", "SHA-256_CHAIN");
        s.put("recordCount", st.real);
        s.put("syntheticRecordCount", st.synthetic);
        s.put("fileCount", st.files);
        s.put("archivedFileCount", st.archivedFiles);
        s.put("firstRecordAt", st.firstAt);
        s.put("lastRecordAt", st.lastAt);
        s.put("writtenSinceStart", writtenSinceStart);
        s.put("chainVerified", st.chainOk);
        s.put("chainChecked", st.checked);
        s.put("chainContentTampered", st.contentTampered);
        s.put("chainLinkBroken", st.linkBroken);
        s.put("chainDeletedInFile", st.deletedInFile);
        s.put("chainSeqGaps", st.seqGaps);
        s.put("chainHead", st.heads);
        s.put("pruneRuns", pruneRuns.get());
        s.put("archivedFiles", archivedFiles.get());
        s.put("purgedFiles", purgedFiles.get());
        s.put("lastPruneAt", lastPruneAt);
        s.put("lastPruneDetail", lastPruneDetail);
        s.put("lastWriteAt", lastWriteAt);
        s.put("lastError", lastError);
        s.put("usage", UsageMeter.shared().snapshot());
        s.put("status", status(st));
        s.put("evidence", "IMPLEMENTED 只在有非合成记录真实落盘且哈希链校验通过后成立；"
                + "配置 categories/retentionDays 本身不构成证据");
        s.put("boundary", "留存到期验证用回填时间戳的合成记录完成（synthetic=true 单独计数），"
                + "证明的是清理机制会执行，不是已真实存满 180 天；归档目录与活动目录同磁盘，"
                + "不是异地/WORM 存储");
        return s;
    }

    private String status(Stats st) {
        if (!enabled) {
            return NOT_ENABLED;
        }
        if (st.real <= 0) {
            return CONFIG_ONLY;
        }
        return st.chainOk ? IMPLEMENTED : DEGRADED;
    }

    private Stats stats() {
        if (dirty || cache == null) {
            synchronized (lock) {
                if (dirty || cache == null) {
                    cache = computeStats();
                    dirty = false;
                }
            }
        }
        return cache;
    }

    private Stats computeStats() {
        Stats st = new Stats();
        for (AuditCategory cat : AuditCategory.values()) {
            List<Map<String, Object>> recs = loadAll(cat);
            long real = 0;
            long synth = 0;
            for (Map<String, Object> r : recs) {
                if (Boolean.TRUE.equals(r.get("synthetic"))) {
                    synth++;
                } else {
                    real++;
                }
                String ts = str(r.get("ts"));
                if (!ts.isBlank()) {
                    if (st.firstAt.isBlank() || ts.compareTo(st.firstAt) < 0) {
                        st.firstAt = ts;
                    }
                    if (ts.compareTo(st.lastAt) > 0) {
                        st.lastAt = ts;
                    }
                }
            }
            st.real += real;
            st.synthetic += synth;
            st.categoryCounts.put(cat.code(), real);
            Chain c = chains.get(cat);
            st.heads.put(cat.code(), c == null ? GENESIS : c.head);
        }
        st.files = listLogFiles(dir).size();
        st.archivedFiles = listLogFiles(archiveDir).size();

        Map<String, Object> v = verify();
        st.checked = num(v.get("checked"));
        st.contentTampered = num(v.get("contentTampered"));
        st.linkBroken = num(v.get("linkBroken"));
        st.deletedInFile = num(v.get("deletedInFile"));
        st.seqGaps = num(v.get("seqGaps"));
        st.chainOk = Boolean.TRUE.equals(v.get("ok"));
        return st;
    }

    private static final class Stats {
        long real;
        long synthetic;
        int files;
        int archivedFiles;
        long checked;
        long contentTampered;
        long linkBroken;
        long deletedInFile;
        long seqGaps;
        boolean chainOk = true;
        String firstAt = "";
        String lastAt = "";
        final Map<String, Long> categoryCounts = new LinkedHashMap<>();
        final Map<String, String> heads = new LinkedHashMap<>();
    }

    // ── 文件读写工具 ────────────────────────────────────────────────────

    /**
     * 记录一个被清理掉的日文件覆盖过的序号区间。
     *
     * <p>不留这个存根，"留存期到了自动删文件"和"有人删了记录"在链校验里长得一模一样：
     * 都是序号缺失、所有文件里都找不到。每次都报篡改，运维很快就不再看了。
     * 存根写进 `archive/deleted-seqs.jsonl`，与日志同盘同权限——它能防误报，
     * 但防不住有写权限的人伪造；这一层边界和哈希链本身一样。</p>
     */
    private void recordTombstone(Path file) {
        long min = Long.MAX_VALUE;
        long max = Long.MIN_VALUE;
        try {
            for (String line : Files.readAllLines(file, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    Map<?, ?> m = MAPPER.readValue(line, Map.class);
                    Object s = m.get("seq");
                    if (s instanceof Number n) {
                        long v = n.longValue();
                        min = Math.min(min, v);
                        max = Math.max(max, v);
                    }
                } catch (Exception ignored) {
                    // 解析不了的行走正常清理流程，不因为一行坏数据卡住留存
                }
            }
        } catch (IOException e) {
            return;
        }
        if (min == Long.MAX_VALUE) {
            return;
        }
        String name = file.getFileName().toString();
        Map<String, Object> t = new LinkedHashMap<>();
        t.put("category", name.contains("-") ? name.substring(0, name.indexOf('-')) : name);
        t.put("from", min);
        t.put("to", max);
        t.put("file", name);
        t.put("at", Instant.now().toString());
        try {
            Files.createDirectories(archiveDir);
            Files.writeString(tombstoneFile, MAPPER.writeValueAsString(t) + System.lineSeparator(),
                    StandardCharsets.UTF_8,
                    StandardOpenOption.CREATE, StandardOpenOption.APPEND);
        } catch (IOException ignored) {
            // 存根写不进去只影响误报率，不影响清理本身，不阻断
        }
    }

    /** 读回清理存根：category → 若干 [from, to] 序号区间。 */
    private Map<String, List<long[]>> loadTombstones() {
        Map<String, List<long[]>> out = new LinkedHashMap<>();
        if (tombstoneFile == null || !Files.exists(tombstoneFile)) {
            return out;
        }
        try {
            for (String line : Files.readAllLines(tombstoneFile, StandardCharsets.UTF_8)) {
                if (line.isBlank()) {
                    continue;
                }
                try {
                    Map<?, ?> m = MAPPER.readValue(line, Map.class);
                    Object f = m.get("from");
                    Object t = m.get("to");
                    if (f instanceof Number a && t instanceof Number b) {
                        out.computeIfAbsent(String.valueOf(m.get("category")), k -> new ArrayList<>())
                                .add(new long[]{a.longValue(), b.longValue()});
                    }
                } catch (Exception ignored) {
                    // 坏存根行跳过：宁可多报一条删除，也不要因为存根坏了让整次校验失败
                }
            }
        } catch (IOException ignored) {
            return out;
        }
        return out;
    }

    private static boolean inTombstone(List<long[]> ranges, long seq) {
        for (long[] r : ranges) {
            if (seq >= r[0] && seq <= r[1]) {
                return true;
            }
        }
        return false;
    }

    private List<Map<String, Object>> loadAll(AuditCategory cat) {
        List<Map<String, Object>> out = new ArrayList<>();
        if (dir == null) {
            return out;
        }
        for (Path base : List.of(dir, archiveDir)) {
            for (Path f : listLogFiles(base)) {
                if (!f.getFileName().toString().startsWith(cat.code() + "-")) {
                    continue;
                }
                try {
                    for (String line : Files.readAllLines(f, StandardCharsets.UTF_8)) {
                        if (line.isBlank()) {
                            continue;
                        }
                        try {
                            @SuppressWarnings("unchecked")
                            Map<String, Object> m = MAPPER.readValue(line, Map.class);
                            m.put("_file", f.getFileName().toString());
                            out.add(m);
                        } catch (Exception ignored) {
                            // 解析不了的行不静默丢掉：用一条占位记录让 verify 记成不可解析
                            Map<String, Object> bad = new LinkedHashMap<>();
                            bad.put("seq", -1L);
                            bad.put("ts", "");
                            bad.put("category", cat.code());
                            bad.put("event", "UNPARSABLE_LINE");
                            bad.put("result", "ERROR");
                            bad.put("hash", "<unparsable>");
                            bad.put("prevHash", "");
                            bad.put("synthetic", false);
                            bad.put("detail", Map.of("file", f.getFileName().toString()));
                            bad.put("_file", f.getFileName().toString());
                            out.add(bad);
                        }
                    }
                } catch (IOException e) {
                    lastError = "日志读取失败: " + e.getMessage();
                }
            }
        }
        return out;
    }

    private static List<Path> listLogFiles(Path base) {
        List<Path> files = new ArrayList<>();
        if (base == null || !Files.isDirectory(base)) {
            return files;
        }
        try (DirectoryStream<Path> ds = Files.newDirectoryStream(base, "*.jsonl")) {
            for (Path p : ds) {
                files.add(p);
            }
        } catch (IOException ignored) {
            // 目录读不到就返回空；错误已由调用方在 lastError 体现
        }
        files.sort(Comparator.comparing(p -> p.getFileName().toString()));
        return files;
    }

    private static LocalDate dateOf(Path f) {
        String name = f.getFileName().toString();
        int dash = name.indexOf('-');
        int dot = name.lastIndexOf('.');
        if (dash < 0 || dot <= dash) {
            return null;
        }
        try {
            return LocalDate.parse(name.substring(dash + 1, dot));
        } catch (Exception e) {
            return null;
        }
    }

    private static LocalDate dayOf(String ts) {
        try {
            return Instant.parse(ts).atZone(ZoneId.systemDefault()).toLocalDate();
        } catch (Exception e) {
            try {
                return LocalDateTime.parse(ts).toLocalDate();
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    private static LocalDate parseDate(String s) {
        if (s == null || s.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(s.trim());
        } catch (Exception e) {
            return null;
        }
    }

    // ── 规范化与哈希 ────────────────────────────────────────────────────

    private static String canonical(long seq, String ts, AuditCategory cat, String event,
                                    String result, AuditContext ctx, boolean synthetic,
                                    Map<String, Object> detail) {
        return seq + SEP + ts + SEP + cat.code() + SEP + nz(event) + SEP + nz(result)
                + SEP + ctx.identityId() + SEP + ctx.principalId() + SEP + ctx.executorId()
                + SEP + ctx.executorType() + SEP + ctx.channel() + SEP + ctx.purpose()
                + SEP + synthetic + SEP + canonicalDetail(detail);
    }

    /** 从落盘记录重算规范化串——校验时字段必须与写入时逐字一致。 */
    private static String canonicalFromMap(Map<String, Object> r) {
        return num(r.get("seq")) + SEP + str(r.get("ts")) + SEP + str(r.get("category"))
                + SEP + str(r.get("event")) + SEP + str(r.get("result"))
                + SEP + str(r.get("identityId")) + SEP + str(r.get("principalId"))
                + SEP + str(r.get("executorId")) + SEP + str(r.get("executorType"))
                + SEP + str(r.get("channel")) + SEP + str(r.get("purpose"))
                + SEP + Boolean.TRUE.equals(r.get("synthetic"))
                + SEP + canonicalDetail(asMap(r.get("detail")));
    }

    @SuppressWarnings("unchecked")
    private static Map<String, Object> asMap(Object o) {
        return o instanceof Map ? (Map<String, Object>) o : Map.of();
    }

    /** detail 用有序键值拼接，避免 JSON 序列化顺序影响哈希。 */
    private static String canonicalDetail(Map<String, Object> detail) {
        if (detail == null || detail.isEmpty()) {
            return "";
        }
        TreeMap<String, String> sorted = new TreeMap<>();
        for (Map.Entry<String, Object> e : detail.entrySet()) {
            sorted.put(e.getKey(), e.getValue() == null ? "" : String.valueOf(e.getValue()));
        }
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : sorted.entrySet()) {
            if (sb.length() > 0) {
                sb.append(SEP);
            }
            sb.append(e.getKey()).append('=').append(e.getValue());
        }
        return sb.toString();
    }

    private static String sha256(String s) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(s.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte b : d) {
                sb.append(Character.forDigit((b >> 4) & 0xF, 16));
                sb.append(Character.forDigit(b & 0xF, 16));
            }
            return sb.toString();
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 不可用", e);
        }
    }

    private static long num(Object o) {
        if (o instanceof Number n) {
            return n.longValue();
        }
        try {
            return Long.parseLong(str(o));
        } catch (Exception e) {
            return 0;
        }
    }

    private static String str(Object o) {
        return o == null ? "" : String.valueOf(o);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
