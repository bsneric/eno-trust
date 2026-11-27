package com.enotrust.blockchain.evidence;

import org.bouncycastle.crypto.digests.SM3Digest;
import org.bouncycastle.util.encoders.Hex;

import java.nio.charset.StandardCharsets;

/**
 * SM3 摘要工具（国密哈希，与 FISCO 国密链全链路一致）。
 */
public final class Sm3 {

    private Sm3() {
    }

    public static String hash(String data) {
        return hash(data.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * 按原始字节求摘要。
     *
     * <p>批量流接口（附录 B.3/B.5）的报文是二进制流，先解码成字符串再求摘要会
     * 因为字符集转换改变字节序列，bodyHash 永远对不上。这里给字节入口。</p>
     */
    public static String hash(byte[] input) {
        byte[] data = input == null ? new byte[0] : input;
        SM3Digest digest = new SM3Digest();
        digest.update(data, 0, data.length);
        byte[] output = new byte[digest.getDigestSize()];
        digest.doFinal(output, 0);
        return Hex.toHexString(output);
    }
}
