package com.enotrust.runtime;

import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECNamedCurveParameterSpec;
import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemWriter;

import java.io.StringWriter;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.SecureRandom;
import java.security.Security;

/**
 * 种子密钥扩展：向 Vault 注入 SM2 国密密钥对。
 * <p>未配置密钥时在启动时随机生成（仅限本地开发，重启后签名令牌会失效）；
 * 生产环境应通过 {@code edc.enotrust.vault.private-key-pem} / {@code edc.enotrust.vault.public-key-pem}
 * 注入真实密钥，或替换为外部 Vault 实现。</p>
 */
public class SeedVaultExtension implements ServiceExtension {

    public static final String SETTING_PRIVATE_KEY = "edc.enotrust.vault.private-key-pem";
    public static final String SETTING_PUBLIC_KEY = "edc.enotrust.vault.public-key-pem";

    @Inject
    private Vault vault;

    @Override
    public void initialize(ServiceExtensionContext context) {
        String privateKey = context.getSetting(SETTING_PRIVATE_KEY, null);
        String publicKey = context.getSetting(SETTING_PUBLIC_KEY, null);
        if (privateKey == null || publicKey == null) {
            context.getMonitor().warning("SeedVaultExtension: 未配置 SM2 密钥，将在启动时随机生成（仅限本地开发）。"
                    + "生产环境请设置 " + SETTING_PRIVATE_KEY + " / " + SETTING_PUBLIC_KEY);
            KeyPair keyPair = generateSm2KeyPair();
            privateKey = toPem("PRIVATE KEY", keyPair.getPrivate().getEncoded());
            publicKey = toPem("PUBLIC KEY", keyPair.getPublic().getEncoded());
        }
        vault.storeSecret("private-key", privateKey);
        vault.storeSecret("public-key", publicKey);
    }

    private static KeyPair generateSm2KeyPair() {
        try {
            Security.addProvider(new BouncyCastleProvider());
            ECNamedCurveParameterSpec spec = ECNamedCurveTable.getParameterSpec("sm2p256v1");
            KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME);
            generator.initialize(spec, new SecureRandom());
            return generator.generateKeyPair();
        } catch (Exception e) {
            throw new IllegalStateException("生成 SM2 密钥对失败", e);
        }
    }

    private static String toPem(String type, byte[] content) {
        try {
            StringWriter sw = new StringWriter();
            try (PemWriter writer = new PemWriter(sw)) {
                writer.writeObject(new PemObject(type, content));
            }
            return sw.toString();
        } catch (Exception e) {
            throw new IllegalStateException("PEM 编码失败", e);
        }
    }
}
