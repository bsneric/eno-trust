package com.enotrust.delivery;

import com.enotrust.blockchain.evidence.Sm3;
import org.eclipse.edc.spi.monitor.Monitor;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 批量流推（附录 B.3/B.4）的正文落地。
 *
 * <p>此前推送正文直接写进进程内 map：重启即丢、无法核对完整性，而且和"数据落到了哪里"
 * 这个基本问题没有答案。现在改成写文件，并给出摘要与路径——至少能回答
 * "推来的字节还在不在、是不是原样"。</p>
 *
 * <p><b>诚实边界</b>：落地不等于入库。落盘的文件没有被登记成资产，因此
 * {@code /batchPull} 不会自动看到它；要让推送的数据可被拉取，仍需由数据提供方
 * 在资产管理面登记指向该文件的资产。这里不偷偷改资产库，避免"推送一次就多一个产品"
 * 这种副作用。</p>
 */
public final class SpillStore {

    private final Path root;
    private final boolean enabled;
    private final Monitor monitor;
    private final AtomicLong written = new AtomicLong();
    private final AtomicLong bytesWritten = new AtomicLong();

    public SpillStore(String dir, boolean enabled, Monitor monitor) {
        this.root = dir == null || dir.isBlank() ? null : Path.of(dir);
        this.enabled = enabled && this.root != null;
        this.monitor = monitor;
        if (this.enabled) {
            try {
                Files.createDirectories(this.root);
            } catch (IOException e) {
                monitor.severe("SpillStore: 无法创建落地目录 " + this.root + "：" + e.getMessage());
            }
        }
    }

    /** 一次落地的结果。摘要算法与全链一致，用国密 SM3。 */
    public record Spilled(Path path, long bytes, String digest) { }

    public boolean enabled() {
        return enabled;
    }

    /**
     * 把推送正文写到落地目录。
     *
     * @param productId  数据产品标识，用于分目录
     * @param sequenceNum 请求流水号，用于文件名去重
     * @param body       原始字节，不做字符集转换
     */
    public Spilled spill(String productId, String sequenceNum, byte[] body) throws IOException {
        if (!enabled) {
            throw new IOException("未启用落地：gb.delivery.spill.enabled=false 或目录未配置");
        }
        byte[] data = body == null ? new byte[0] : body;
        Path dir = root.resolve(safe(productId));
        Files.createDirectories(dir);
        String name = safe(sequenceNum) + "-" + System.currentTimeMillis() + ".bin";
        Path file = dir.resolve(name);
        Files.write(file, data, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE);
        written.incrementAndGet();
        bytesWritten.addAndGet(data.length);
        String digest = Sm3.hash(data);
        monitor.info("SpillStore: 批量推已落地 " + file + "（" + data.length + " 字节，SM3=" + digest + "）");
        return new Spilled(file, data.length, digest);
    }

    public Map<String, Object> snapshot() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("enabled", enabled);
        m.put("dir", root == null ? "" : root.toString());
        m.put("files", written.get());
        m.put("bytes", bytesWritten.get());
        return m;
    }

    /** 目录与文件名只保留安全字符，避免产品标识里的分隔符穿出落地目录。 */
    private static String safe(String raw) {
        String s = raw == null || raw.isBlank() ? "unknown" : raw.trim();
        StringBuilder sb = new StringBuilder(s.length());
        for (char c : s.toCharArray()) {
            boolean ok = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '-' || c == '_' || c == '.';
            sb.append(ok ? c : '_');
        }
        String out = sb.toString();
        return out.length() > 80 ? out.substring(0, 80) : out.toLowerCase(Locale.ROOT);
    }
}
