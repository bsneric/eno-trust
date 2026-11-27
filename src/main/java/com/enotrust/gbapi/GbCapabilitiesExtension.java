package com.enotrust.gbapi;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import javax.net.ssl.SSLContext;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.TrustManager;
import javax.net.ssl.X509TrustManager;
import java.net.InetSocketAddress;
import java.security.SecureRandom;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

/**
 * 连接器能力配置暴露（符合性检查工具的第二类输入契约）。
 *
 * <p>检查工具需要读配置判断 SC-03/07/08/09、SEC-02/04/10、IAM-01 等 A 类条款。
 * 这些配置原先分散在 properties 里、且部分根本没有，工具无法判定。
 * 本扩展把它们读进来，统一暴露在 {@code /api/gb/capabilities}。</p>
 *
 * <p><b>诚实原则（关键）</b>：每项带 {@code status} 字段，只有代码真实接线的才标
 * {@code IMPLEMENTED}；只是配了个值、代码没用上的标 {@code CONFIG_ONLY}。
 * 检查工具对 CONFIG_ONLY 只能判"部分"，不得判通过——否则配置本身就成了造假工具。</p>
 *
 * <p>当前实现状态：</p>
 * <ul>
 *   <li>IMPLEMENTED：认证等级（GbAuthService 真实使用）、网络接入类型（配置项存在即满足 6.2.2 的"具备配置项"要求）、
 *       TLS（对本机端口做真实握手，成功才算）、日志与状态上报（取落盘/送达运行态）、
 *       权限分离与 ACL（取判定计数，见 {@code GbSecurityGuard}）</li>
 *   <li>CONFIG_ONLY：MFA、报文签名——配置在，但代码没有对应执行逻辑</li>
 * </ul>
 */
public class GbCapabilitiesExtension implements ServiceExtension {

    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "GB/T Connector Capabilities";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        CapabilitiesProvider provider = new CapabilitiesProvider(context);
        webService.registerResource(new CapabilitiesController(provider));
        context.getMonitor().info("GbCapabilitiesExtension: 能力配置已暴露于 /api/gb/capabilities；"
                + "网络接入类型=" + context.getSetting("gb.connector.network.joinType", "未配置")
                + "；日志留存=" + context.getSetting("gb.log.retention.days", "未配置") + " 天"
                + "；TLS=" + (context.getSetting("edc.web.https.keystore.path", "").isBlank()
                        ? "未配置（HTTP）" : "已配置 keystore，访问能力接口时握手验证"));
    }

    /** 从配置读取能力，并标注每项的真实实现状态。 */
    static final class CapabilitiesProvider {

        static final String IMPLEMENTED = "IMPLEMENTED";
        static final String CONFIG_ONLY = "CONFIG_ONLY";
        static final String NOT_ENABLED = "NOT_ENABLED";
        static final String PROBE_FAILED = "PROBE_FAILED";

        private final ServiceExtensionContext context;
        private final TlsProbe tlsProbe = new TlsProbe();

        CapabilitiesProvider(ServiceExtensionContext context) {
            this.context = context;
        }

        Map<String, Object> snapshot() {
            Map<String, Object> root = new LinkedHashMap<>();
            root.put("connector", connectorIdentity());
            root.put("network", network());
            root.put("transport", transport());
            root.put("catalog", catalog());
            root.put("delivery", delivery());
            root.put("logging", logging());
            root.put("statusReport", statusReport());
            root.put("security", security());
            root.put("authentication", authentication());
            root.put("note", "status=IMPLEMENTED 表示代码真实接线；CONFIG_ONLY 表示仅配置声明、"
                    + "检查工具应判部分而非通过。本文件不用于宣称合规。");
            return root;
        }

        /**
         * IO-05 / IAM-02 / SEC-09 传输加密。
         *
         * <p>判定不靠"配置里写了 keystore"，而是对本机 web 端口做一次真实 TLS 握手：
         * 握手成功才是事实上的 HTTPS。配置了证书但握手失败（证书坏、端口没起）
         * 一律记 PROBE_FAILED 而不是通过——否则配个路径就能骗过检查。</p>
         */
        private Map<String, Object> transport() {
            Map<String, Object> t = new LinkedHashMap<>();
            int port = parseInt(setting("web.http.port"), 19191);
            String path = setting("web.http.path");
            String keystorePath = setting("edc.web.https.keystore.path");

            t.put("port", port);
            t.put("path", path);
            t.put("keystoreConfigured", !keystorePath.isBlank());
            t.put("keystoreFile", keystorePath.isBlank() ? "" : keystorePath);

            TlsProbe.Result r = tlsProbe.probe("127.0.0.1", port);
            t.put("enabled", r.handshaked());
            if (r.handshaked()) {
                t.put("protocol", r.protocol());
                t.put("cipherSuite", r.cipherSuite());
                t.put("certificateSubject", r.subject());
                t.put("probe", "TLS 握手成功：端口 " + port + " 确实以加密传输对外提供服务");
                t.put("status", IMPLEMENTED);
                t.put("boundary", "证书为自签名测试证书，只能证明链路加密，不能证明对端身份可信；"
                        + "算法为 EC P-256 / SHA256withECDSA，属 TLS 而非国密 TLCP（GM/T 0024）。"
                        + "满足 IO-05「支持 HTTPS 传输协议」，不满足国密加密传输要求。生产须换 CA 证书");
            } else if (!keystorePath.isBlank()) {
                t.put("error", r.error());
                t.put("probe", "配置了 keystore 但对端口 " + port + " 的 TLS 握手失败");
                t.put("status", PROBE_FAILED);
                t.put("boundary", "配置声明与运行事实不一致，按未启用处理");
            } else {
                t.put("probe", "端口 " + port + " 为明文 HTTP；未配置 keystore");
                t.put("status", NOT_ENABLED);
                t.put("boundary", "当前以 HTTP 提供服务，IO-05/IAM-02/SEC-09 不满足。"
                        + "若由外部反向代理终止 TLS，连接器自身仍不提供 HTTPS，本接口只采信进程内证据");
            }
            return t;
        }

        /** IAM-01 连接器身份基础信息 12 项。 */
        private Map<String, Object> connectorIdentity() {
            Map<String, Object> c = new LinkedHashMap<>();
            c.put("name", setting("gb.connector.name"));
            c.put("address", setting("gb.connector.address"));
            c.put("networkType", setting("gb.connector.networkType"));
            // properties 按 ISO-8859-1 读入，中文主体名会变成乱码；这里还原成可读文本
            c.put("subjectName", GbText.repair(setting("gb.connector.subject.name")));
            c.put("subjectId", setting("gb.connector.subject.id"));
            c.put("vendorName", GbText.repair(setting("gb.connector.vendor.name")));
            c.put("vendorUscc", setting("gb.connector.vendor.uscc"));
            c.put("sn", setting("gb.connector.sn"));
            c.put("version", setting("gb.connector.version"));
            c.put("type", setting("gb.connector.type"));
            c.put("deviceId", setting("gb.connector.deviceId"));
            String csrConfigured = setting("gb.connector.csr");
            var csr = com.enotrust.gbidentity.ConnectorCsr.shared();
            c.put("csr", csrConfigured.isBlank() ? (csr.present() ? csr.pem() : "") : csrConfigured);
            c.put("csrDetail", csr.describe());
            c.put("status", IMPLEMENTED);
            c.put("completeness", countPresent(c, 12));
            return c;
        }

        /** SC-03 多类型网络接入。配置项存在即满足"具备配置项"；实际专线链路未验证。 */
        private Map<String, Object> network() {
            Map<String, Object> n = new LinkedHashMap<>();
            String joinType = setting("gb.connector.network.joinType");
            n.put("joinType", joinType);
            n.put("joinTypeLabel", joinTypeLabel(joinType));
            n.put("dedicatedLineEnabled", setting("gb.connector.network.dedicatedLine.enabled"));
            n.put("dedicatedLineEndpoint", setting("gb.connector.network.dedicatedLine.endpoint"));
            n.put("status", IMPLEMENTED);
            n.put("boundary", "配置项齐全；专线/高速数据网的实际链路连通性未验证（需运营商环境，待举证）");
            return n;
        }

        /**
         * 7.2 目录数据源。区分"配了 edc"与"真的读到资产"：
         * 配了 edc 而 AssetIndex 不可用记 PROBE_FAILED（配置声明与运行事实不一致），
         * 接上了但资产库是空的记 CONFIG_ONLY——空目录不能证明检索可用。
         */
        private Map<String, Object> catalog() {
            Map<String, Object> c = new LinkedHashMap<>();
            var src = com.enotrust.catalog.CatalogApiExtension.sharedSource();
            if (src == null) {
                c.put("status", NOT_ENABLED);
                c.put("detail", "目录扩展未初始化");
                return c;
            }
            Map<String, Object> snap = src.snapshot();
            c.putAll(snap);
            boolean edc = "EDC_ASSET_INDEX".equals(snap.get("activeSource"));
            Object cnt = snap.get("assetCount");
            long n = cnt instanceof Number ? ((Number) cnt).longValue() : -1L;
            if (edc && n > 0) {
                c.put("status", IMPLEMENTED);
                c.put("boundary", "目录读 EDC AssetIndex，资产增删即时反映在国标检索；"
                        + "关键词与分页在内存完成，资产数超过 maxScan 需下推 QuerySpec 过滤；"
                        + "跨连接器目录（FederatedCatalog）未接入");
            } else if (edc) {
                c.put("status", CONFIG_ONLY);
                c.put("detail", "已接 AssetIndex，但资产库为空，检索结果为空");
            } else if (Boolean.TRUE.equals(snap.get("edcConfigured"))) {
                c.put("status", PROBE_FAILED);
                c.put("detail", "配置 gb.catalog.source=edc，但 AssetIndex 服务不可用；检索返回 12005");
            } else {
                c.put("status", NOT_ENABLED);
                c.put("detail", "gb.catalog.source=demo，检索读进程内演示条目");
            }
            return c;
        }

        /**
         * 7.3 交付正文数据源。
         *
         * <p>判定标准是"真的从资产数据地址取到过正文"，不是"配置写了 edc"：
         * 接了数据面但一次都没取过数记 CONFIG_ONLY；取过且最近一次失败记 PROBE_FAILED；
         * 演示模式记 NOT_ENABLED——演示数据不能拿来证明真实交付能力。</p>
         */
        private Map<String, Object> delivery() {
            Map<String, Object> d = new LinkedHashMap<>();
            var src = com.enotrust.transfercn.TransferApiExtension.sharedDeliverySource();
            var spill = com.enotrust.transfercn.TransferApiExtension.sharedSpillStore();
            if (src == null) {
                d.put("status", NOT_ENABLED);
                d.put("detail", "交付扩展未初始化");
                return d;
            }
            Map<String, Object> snap = src.snapshot();
            d.putAll(snap);
            if (spill != null) {
                d.put("spill", spill.snapshot());
            }

            String active = String.valueOf(snap.get("activeSource"));
            if ("EDC_DATA_PLANE".equals(active)) {
                long ok = num(snap.get("successCount"));
                long bad = num(snap.get("failureCount"));
                Map<?, ?> last = snap.get("lastFetch") instanceof Map<?, ?> m ? m : Map.of();
                Map<?, ?> lastOk = snap.get("lastSuccess") instanceof Map<?, ?> m ? m : Map.of();
                boolean degraded = "FAILED".equals(String.valueOf(last.get("result")));
                if (ok == 0 && degraded) {
                    d.put("status", PROBE_FAILED);
                    d.put("detail", "数据面已接线，但从未成功取到正文；最近一次失败：" + last.get("error"));
                } else if (ok == 0) {
                    d.put("status", CONFIG_ONLY);
                    d.put("detail", "已接数据面，但尚无一次成功取数记录，不能证明交付链路可用");
                } else {
                    // 有过成功取数就说明链路真的通过；最近一次失败单列 degraded，
                    // 不拿一次临时故障抹掉历史成功，也不把失败藏起来。
                    d.put("status", IMPLEMENTED);
                    d.put("degraded", degraded);
                    d.put("boundary", "交付正文按资产声明的数据地址经数据面管线取回，成功 "
                            + ok + " 次、失败 " + bad + " 次；最近一次成功取数 "
                            + lastOk.get("bytes") + " 字节（类型 " + lastOk.get("dataAddressType") + "）。"
                            + "本运行时未装配 data-plane-public-api，EDR 通道对标准 DSP 消费者不可用，"
                            + "国标交付走进程内管线，两者共用同一份资产数据地址");
                    if (degraded) {
                        d.put("detail", "最近一次取数失败（历史成功 " + ok + " 次）：" + last.get("error"));
                    }
                }
            } else if ("UNAVAILABLE".equals(active)) {
                d.put("status", PROBE_FAILED);
                d.put("detail", "配置 gb.delivery.source=edc，但 AssetIndex 或数据面管线不可用；"
                        + "交付返回 12005");
            } else {
                d.put("status", NOT_ENABLED);
                d.put("detail", "gb.delivery.source=demo，交付正文读进程内演示数据，不代表真实数据源");
            }
            return d;
        }

        private static long num(Object o) {
            return o instanceof Number n ? n.longValue() : 0L;
        }

        /** SC-07/SC-08/IAM-09/IAM-10/IAM-13 日志。状态与计数全部来自实际落盘的审计日志。 */
        private Map<String, Object> logging() {
            return new LinkedHashMap<>(com.enotrust.gbaudit.GbAuditLog.shared().snapshot());
        }

        /**
         * SC-09 运行状态上报。状态不采信配置，只认送达证据（见 {@link GbStatusReporter}）：
         * 至少成功上报过一次才是 IMPLEMENTED，否则 CONFIG_ONLY / FAILING / NOT_ENABLED。
         */
        private Map<String, Object> statusReport() {
            Map<String, Object> s = new LinkedHashMap<>(GbStatusReporter.shared().snapshot());
            // 配置里改过但进程没重启时，以运行时的实时配置为准，避免"改文件即通过"
            s.put("target", setting("gb.status.report.target"));
            s.put("intervalSeconds", setting("gb.status.report.interval.seconds"));
            return s;
        }

        /** SEC-02/04/10 安全能力。SEC-04 的开关与状态一律取运行态，不读配置字面值。 */
        private Map<String, Object> security() {
            Map<String, Object> s = new LinkedHashMap<>(
                    com.enotrust.gbsecurity.GbSecurityGuard.shared().summary());
            s.put("mfaEnabled", setting("gb.security.mfa.enabled"));
            s.put("messageSignatureEnabled", setting("gb.security.messageSignature.enabled"));
            s.put("dataEncryptionEnabled", setting("gb.security.dataEncryption.enabled"));
            s.put("boundary", s.get("boundary")
                    + " MFA 与报文签名仍仅为配置开关（标准标“可选”），未接线。");
            return s;
        }

        /** IAM-12 认证等级：这一项是真接线的。 */
        private Map<String, Object> authentication() {
            Map<String, Object> a = new LinkedHashMap<>();
            a.put("level", GbAuthService.shared().minLevel());
            a.put("levelLabel", levelLabel(GbAuthService.shared().minLevel()));
            a.put("ticketCount", GbAuthService.shared().size());
            a.put("status", IMPLEMENTED);
            a.put("boundary", "认证等级由 GbAuthService 真实执行，越级请求被 12009 拒绝（已实测）");
            return a;
        }

        private String setting(String key) {
            return context.getSetting(key, "");
        }

        /** 数"真的有值"的字段：空串/null 不算；嵌套结构（如 csrDetail）不是基础信息项，不计数。 */
        private static int countPresent(Map<String, Object> m, int expected) {
            int n = 0;
            for (Map.Entry<String, Object> e : m.entrySet()) {
                if ("status".equals(e.getKey()) || "completeness".equals(e.getKey())) continue;
                Object v = e.getValue();
                if (v instanceof Map || v instanceof Iterable) continue;
                if (v != null && !v.toString().isBlank()) n++;
            }
            return Math.min(n, expected);
        }

        private static String joinTypeLabel(String t) {
            if (t == null) return "未配置";
            return switch (t) {
                case "1" -> "互联网接入";
                case "2" -> "专线接入";
                case "3" -> "高速数据网接入";
                case "4" -> "业务节点接入";
                case "5" -> "重要功能设施接入";
                default -> "非法取值（应为 1–5）";
            };
        }

        private static String levelLabel(int level) {
            return switch (level) {
                case 0 -> "0 级：关闭认证（仅演示，不合规）";
                case 1 -> "1 级：凭证有效";
                case 2 -> "2 级：凭证 + 双向挑战应答强认证";
                default -> "非法等级";
            };
        }

        private static int parseInt(String v, int fallback) {
            try {
                return Integer.parseInt(v.trim());
            } catch (RuntimeException e) {
                return fallback;
            }
        }

        /**
         * 对本机端口做一次真实 TLS 握手，用于判定"是不是真的在跑 HTTPS"。
         *
         * <p>只握手、不发 HTTP 请求、立即关闭，避免递归调用自身接口造成线程占用。
         * 信任全部证书——目的是验证"链路确实加密"，不是验证"对方身份可信"，
         * 证书主体单独输出给调用方自行判断。</p>
         *
         * <p>结果缓存 60 秒：证书与端口状态在进程生命周期内基本不变，
         * 但保留过期时间以免启停后结论僵死。</p>
         */
        static final class TlsProbe {

            record Result(boolean handshaked, String protocol, String cipherSuite,
                          String subject, String error) {
            }

            private static final long TTL_MS = 60_000L;
            private static final int CONNECT_TIMEOUT_MS = 1500;
            private static final int READ_TIMEOUT_MS = 2000;

            private final AtomicReference<Cached> cache = new AtomicReference<>();

            private record Cached(Result result, long at) {
            }

            Result probe(String host, int port) {
                Cached c = cache.get();
                if (c != null && System.currentTimeMillis() - c.at() < TTL_MS) {
                    return c.result();
                }
                Result r = doProbe(host, port);
                cache.set(new Cached(r, System.currentTimeMillis()));
                return r;
            }

            private static Result doProbe(String host, int port) {
                try (SSLSocket socket = (SSLSocket) trustAllFactory().createSocket()) {
                    socket.connect(new InetSocketAddress(host, port), CONNECT_TIMEOUT_MS);
                    socket.setSoTimeout(READ_TIMEOUT_MS);
                    socket.startHandshake();
                    SSLSession session = socket.getSession();
                    Certificate[] chain = session.getPeerCertificates();
                    String subject = "";
                    if (chain.length > 0 && chain[0] instanceof X509Certificate x) {
                        subject = x.getSubjectX500Principal().getName();
                    }
                    return new Result(true, session.getProtocol(), session.getCipherSuite(), subject, null);
                } catch (Exception e) {
                    return new Result(false, null, null, null,
                            e.getClass().getSimpleName() + ": " + e.getMessage());
                }
            }

            private static SSLSocketFactory trustAllFactory() throws Exception {
                TrustManager[] trustAll = {new X509TrustManager() {
                    @Override
                    public void checkClientTrusted(X509Certificate[] chain, String authType) {
                        // 探活用：不校验客户端证书
                    }

                    @Override
                    public void checkServerTrusted(X509Certificate[] chain, String authType) {
                        // 探活用：接受自签名；证书主体另行输出，由调用方判断是否可信
                    }

                    @Override
                    public X509Certificate[] getAcceptedIssuers() {
                        return new X509Certificate[0];
                    }
                }};
                SSLContext ctx = SSLContext.getInstance("TLS");
                ctx.init(null, trustAll, new SecureRandom());
                return ctx.getSocketFactory();
            }
        }
    }

    /** 能力配置查询接口（非国标接口，供检查工具取证）。 */
    @Path("/")
    @Consumes(MediaType.APPLICATION_JSON)
    @Produces(MediaType.APPLICATION_JSON)
    public static class CapabilitiesController {

        private final ObjectMapper mapper = new ObjectMapper()
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, false);
        private final CapabilitiesProvider provider;

        CapabilitiesController(CapabilitiesProvider provider) {
            this.provider = provider;
        }

        @GET
        @Path("/gb/capabilities")
        public Response capabilities() {
            return Response.ok(provider.snapshot()).build();
        }

        /** 供工具快速判断是否为本适配层（避免把 EDC 原生接口误当国标接口）。 */
        @GET
        @Path("/gb/profile")
        public Response profile() {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("implementation", "eno-trust GB/T adapter");
            m.put("openapi", "/openapi/gb-connector-openapi.yaml");
            m.put("standard", "NDI—TR—2025—05 V1.0 / GB/T 连接器技术要求（征求意见稿）");
            m.put("capabilities", "/api/gb/capabilities");
            return Response.ok(m).build();
        }
    }
}
