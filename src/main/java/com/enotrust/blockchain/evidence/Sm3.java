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
        byte[] input = data.getBytes(StandardCharsets.UTF_8);
        SM3Digest digest = new SM3Digest();
        digest.update(input, 0, input.length);
        byte[] output = new byte[digest.getDigestSize()];
        digest.doFinal(output, 0);
        return Hex.toHexString(output);
    }
}
