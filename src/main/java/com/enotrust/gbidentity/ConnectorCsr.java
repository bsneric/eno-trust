package com.enotrust.gbidentity;

import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.Extensions;
import org.bouncycastle.asn1.x509.GeneralName;
import org.bouncycastle.asn1.x509.GeneralNames;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.pkcs.PKCS10CertificationRequest;
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequestBuilder;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 连接器身份基础信息第 12 项：证书签名请求（CSR）。
 *
 * <p>CSR 由申请方本地生成（私钥留在自己手里），CA 只负责签发——所以"没有 CA"并不能成为
 * 缺这一项的理由。本类在配置允许时于启动阶段生成一把 RSA-2048 密钥和一份 PKCS#10 请求，
 * 私钥落 {@code certs/connector-csr.key}（已在 .gitignore 中），请求落
 * {@code certs/connector-csr.pem}，之后每次启动复用同一份，不重复生成。</p>
 *
 * <p><b>边界（写进报告，不藏着）</b>：这份 CSR <b>未提交</b>任何注册机构，也没有签发回执。
 * 它证明"本连接器具备持钥与生成签名请求的能力、身份信息项齐备"，
 * 不证明"身份已被登记/凭证已签发"。后者需要真实 CA 流程，属于待举证项。</p>
 */
public final class ConnectorCsr {

    private static final String KEY_FILE = "certs/connector-csr.key";
    private static final String CSR_FILE = "certs/connector-csr.pem";

    private volatile String pem = "";
    private volatile String subject = "";
    private volatile String fingerprint = "";
    private volatile String keyFile = "";
    private volatile String error = "";
    private volatile boolean generated;

    /**
     * 落盘位置。默认仍是 {@code certs/connector-csr.*}，可用
     * {@code gb.connector.csr.file} / {@code gb.connector.csr.keyFile} 覆盖。
     *
     * <p>为什么必须能改：provider 与 consumer 通常在同一工作目录启动，
     * 路径写死会让两个连接器读到同一份 CSR 和同一把私钥——它们就成了同一个身份，
     * 注册表里也分不出来。分实例各占一份路径，是双实例部署的前提。</p>
     */
    private volatile String csrFile = CSR_FILE;
    private volatile String keyFilePath = KEY_FILE;

    /** 配置 CSR 与私钥的落盘路径（在 {@link #ensure} 之前调用）。 */
    public void configurePaths(String csrFile, String keyFile) {
        if (csrFile != null && !csrFile.isBlank()) {
            this.csrFile = csrFile.trim();
        }
        if (keyFile != null && !keyFile.isBlank()) {
            this.keyFilePath = keyFile.trim();
        }
    }

    /** 当前 CSR 路径，供状态接口与日志显示真实位置。 */
    public String csrFile() {
        return csrFile;
    }

    private ConnectorCsr() {
    }

    public static ConnectorCsr shared() {
        return Holder.INSTANCE;
    }

    private static final class Holder {
        private static final ConnectorCsr INSTANCE = new ConnectorCsr();
    }

    /**
     * 确保 CSR 存在：已有文件则读取，没有且允许生成则生成。
     *
     * @param subjectId 主体标识（CN）
     * @param org       主体名称（O）
     * @param address   连接器地址，用于提取 SAN 的 DNS 名
     * @param allowGen  {@code gb.connector.csr.generate=true} 时才生成
     */
    public synchronized void ensure(String subjectId, String org, String address, boolean allowGen) {
        try {
            Path csrPath = Path.of(csrFile);
            if (Files.exists(csrPath)) {
                load(Files.readString(csrPath, StandardCharsets.UTF_8));
                // 复用时也报出真实私钥位置，否则状态接口会让人以为这把钥匙不在手上
                if (Files.exists(Path.of(keyFilePath))) {
                    this.keyFile = keyFilePath;
                }
                return;
            }
            if (!allowGen) {
                error = "未配置 gb.connector.csr，且未开启 gb.connector.csr.generate";
                return;
            }
            generate(subjectId, org, address);
        } catch (Exception e) {
            error = e.getClass().getSimpleName() + ": " + e.getMessage();
        }
    }

    /** 直接用配置里的 CSR 文本（有人手工签好请求时用这条）。 */
    public synchronized void useConfigured(String csrText) {
        if (csrText == null || csrText.isBlank()) {
            return;
        }
        load(csrText.trim());
    }

    private void load(String text) {
        this.pem = text.endsWith("\n") ? text : text + "\n";
        try {
            PKCS10CertificationRequest req = new PKCS10CertificationRequest(pemToDer(pem));
            this.subject = req.getSubject().toString();
            this.fingerprint = sha256Hex(req.getEncoded());
            this.error = "";
        } catch (Exception e) {
            // 保留了原文但解析不了：如实标出，不假装是合法 CSR
            this.subject = "";
            this.fingerprint = "";
            this.error = "CSR 解析失败：" + e.getClass().getSimpleName();
        }
    }

    private void generate(String subjectId, String org, String address) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("RSA");
        kpg.initialize(2048);
        KeyPair kp = kpg.generateKeyPair();

        String cn = subjectId == null || subjectId.isBlank() ? "DEMO-SUBJECT" : subjectId;
        String o = org == null || org.isBlank() ? "eno-trust" : org;
        X500Name x500 = new X500Name("CN=" + cn + ",O=" + o + ",C=CN");

        JcaPKCS10CertificationRequestBuilder builder =
                new JcaPKCS10CertificationRequestBuilder(x500, kp.getPublic());
        String host = hostOf(address);
        if (!host.isBlank()) {
            GeneralNames san = new GeneralNames(new GeneralName(GeneralName.dNSName, host));
            builder.addAttribute(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest,
                    new Extensions(new Extension(Extension.subjectAlternativeName, false,
                            san.getEncoded())));
        }
        ContentSigner signer = new JcaContentSignerBuilder("SHA256withRSA").build(kp.getPrivate());
        PKCS10CertificationRequest req = builder.build(signer);

        byte[] der = req.getEncoded();
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'}).encodeToString(der);
        String text = "-----BEGIN CERTIFICATE REQUEST-----\n" + body
                + "\n-----END CERTIFICATE REQUEST-----\n";

        writeKey(kp.getPrivate());
        Path csrPath = Path.of(csrFile);
        Files.createDirectories(csrPath.getParent());
        Files.writeString(csrPath, text, StandardCharsets.UTF_8);

        this.pem = text;
        this.subject = req.getSubject().toString();
        this.fingerprint = sha256Hex(der);
        this.keyFile = keyFilePath;
        this.generated = true;
        this.error = "";
    }

    private void writeKey(PrivateKey key) throws Exception {
        String body = Base64.getMimeEncoder(64, new byte[]{'\n'})
                .encodeToString(key.getEncoded());
        Path keyPath = Path.of(keyFilePath);
        Files.createDirectories(keyPath.getParent());
        Files.writeString(keyPath, "-----BEGIN PRIVATE KEY-----\n" + body
                + "\n-----END PRIVATE KEY-----\n", StandardCharsets.UTF_8);
    }

    public boolean present() {
        return pem != null && !pem.isBlank();
    }

    public String pem() {
        return pem;
    }

    public Map<String, Object> describe() {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("subject", subject);
        m.put("sha256", fingerprint);
        m.put("keyBits", 2048);
        m.put("algorithm", "SHA256withRSA");
        m.put("csrFile", csrFile);
        m.put("privateKeyFile", keyFile.isEmpty() ? "" : keyFile);
        m.put("generatedOnStartup", generated);
        m.put("note", "本地生成的 PKCS#10 请求，未提交任何注册机构、无签发回执；"
                + "只证明该项身份信息齐备与持钥能力，不证明身份已登记");
        if (!error.isBlank()) {
            m.put("error", error);
        }
        return m;
    }

    private static String hostOf(String address) {
        if (address == null || address.isBlank()) {
            return "";
        }
        try {
            String h = java.net.URI.create(address).getHost();
            return h == null ? "" : h;
        } catch (Exception e) {
            return "";
        }
    }

    private static byte[] pemToDer(String pem) {
        String body = pem.replace("-----BEGIN CERTIFICATE REQUEST-----", "")
                .replace("-----END CERTIFICATE REQUEST-----", "")
                .replaceAll("\\s", "");
        return Base64.getDecoder().decode(body);
    }

    private static String sha256Hex(byte[] data) throws Exception {
        byte[] d = MessageDigest.getInstance("SHA-256").digest(data);
        StringBuilder sb = new StringBuilder(d.length * 2);
        for (byte b : d) {
            sb.append(Character.forDigit((b >> 4) & 0xF, 16));
            sb.append(Character.forDigit(b & 0xF, 16));
        }
        return sb.toString();
    }
}
