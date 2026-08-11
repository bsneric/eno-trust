import org.bouncycastle.asn1.pkcs.PrivateKeyInfo;
import org.bouncycastle.asn1.x500.X500Name;
import org.bouncycastle.asn1.x509.BasicConstraints;
import org.bouncycastle.asn1.x509.Extension;
import org.bouncycastle.asn1.x509.KeyUsage;
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter;
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder;
import org.bouncycastle.jce.ECNamedCurveTable;
import org.bouncycastle.jce.provider.BouncyCastleProvider;
import org.bouncycastle.jce.spec.ECNamedCurveParameterSpec;
import org.bouncycastle.operator.ContentSigner;
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder;
import org.bouncycastle.util.io.pem.PemObject;
import org.bouncycastle.util.io.pem.PemWriter;

import java.io.StringWriter;
import java.math.BigInteger;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Security;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Date;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 生成 FISCO 国密 SDK 加密证书（sm_ensdk.crt / sm_ensdk.key），由现有 sm_ca 签发。
 * 用法：javac -cp <bcprov.jar>;<bcpkix.jar> GenSdkCerts.java
 *       java -cp .;<bcprov.jar>;<bcpkix.jar> GenSdkCerts <conf目录>
 */
public class GenSdkCerts {

    private static final String SM2_CURVE_NAME = "sm2p256v1";
    private static final String SM2_SIGN_ALGORITHM = "SM3withSM2";

    public static void main(String[] args) throws Exception {
        Security.addProvider(new BouncyCastleProvider());
        Path conf = Path.of(args.length > 0 ? args[0] : ".fisco/chain20/conf");

        X500Name caSubject = new X500Name(
                Files.readString(conf.resolve("sm_ca.subject"), StandardCharsets.US_ASCII).trim());
        PrivateKey caPrivateKey = readPrivateKey(conf.resolve("sm_ca.key"));

        KeyPair enSdkKeyPair = generateSm2KeyPair();
        X509Certificate enSdkCert = createSmNodeCertificate(
                caSubject,
                new X500Name("CN=FISCO-BCOS-SDK-ENSDK,O=fisco-bcos,OU=ensdk"),
                enSdkKeyPair.getPublic(),
                caPrivateKey,
                new KeyUsage(KeyUsage.keyAgreement | KeyUsage.keyEncipherment | KeyUsage.dataEncipherment));

        writePem(conf.resolve("sm_ensdk.crt"), "CERTIFICATE", enSdkCert.getEncoded());
        writePem(conf.resolve("sm_ensdk.key"), "PRIVATE KEY", enSdkKeyPair.getPrivate().getEncoded());
        System.out.println("generated sm_ensdk.crt / sm_ensdk.key in " + conf.toAbsolutePath());
    }

    private static X509Certificate createSmNodeCertificate(
            X500Name issuer, X500Name subject, PublicKey nodePublicKey, PrivateKey caPrivateKey, KeyUsage keyUsage)
            throws Exception {
        Date notBefore = new Date(System.currentTimeMillis() - 86_400_000L);
        Date notAfter = new Date(System.currentTimeMillis() + 365L * 86_400_000L);
        JcaX509v3CertificateBuilder builder = new JcaX509v3CertificateBuilder(
                issuer, randomSerial(), notBefore, notAfter, subject, nodePublicKey);
        builder.addExtension(Extension.basicConstraints, true, new BasicConstraints(false));
        builder.addExtension(Extension.keyUsage, true, keyUsage);

        ContentSigner signer = new JcaContentSignerBuilder(SM2_SIGN_ALGORITHM)
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .build(caPrivateKey);
        return new JcaX509CertificateConverter()
                .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                .getCertificate(builder.build(signer));
    }

    private static KeyPair generateSm2KeyPair() throws Exception {
        ECNamedCurveParameterSpec spec = ECNamedCurveTable.getParameterSpec(SM2_CURVE_NAME);
        KeyPairGenerator generator = KeyPairGenerator.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME);
        generator.initialize(spec, new SecureRandom());
        return generator.generateKeyPair();
    }

    private static PrivateKey readPrivateKey(Path path) throws Exception {
        String pem = Files.readString(path, StandardCharsets.US_ASCII);
        String base64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] pkcs8 = Base64.getDecoder().decode(base64);
        KeyFactory factory = KeyFactory.getInstance("EC", BouncyCastleProvider.PROVIDER_NAME);
        return factory.generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    }

    private static BigInteger randomSerial() {
        return BigInteger.valueOf(System.currentTimeMillis()).shiftLeft(20)
                .add(BigInteger.valueOf(ThreadLocalRandom.current().nextInt(1_000_000)));
    }

    private static void writePem(Path path, String type, byte[] content) throws Exception {
        StringWriter sw = new StringWriter();
        try (PemWriter writer = new PemWriter(sw)) {
            writer.writeObject(new PemObject(type, content));
        }
        Files.writeString(path, sw.toString(), StandardCharsets.US_ASCII);
    }
}
