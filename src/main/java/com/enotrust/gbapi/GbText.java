package com.enotrust.gbapi;

import java.nio.charset.StandardCharsets;

/**
 * 配置文本的编码修复。
 *
 * <p>EDC 的 properties 加载器按 ISO-8859-1 读取，UTF-8 写的中文配置项读出来是乱码
 * （{@code 演示主体-请替换} 变成 {@code æ¼ç¤ºä¸»ä½"-è¯·æ¿æ¢"}）。这些值会原样出现在
 * {@code /api/gb/capabilities} 与状态上报报文里，界面上看就是坏字符。</p>
 *
 * <p>修复方式是把乱码按 ISO-8859-1 还原成原始字节再按 UTF-8 解码。只做一件事：
 * 判断该不该修。<b>只要原串里出现 U+0100 以上的字符，就说明它已经是正常的 Unicode，
 * 直接返回</b>——否则会对正常的非拉丁文本做二次破坏。纯 ASCII 也直接返回。</p>
 */
public final class GbText {

    private GbText() {
    }

    /** 修复被按 ISO-8859-1 读坏的 UTF-8 文本；无法安全判断时原样返回。 */
    public static String repair(String text) {
        if (text == null || text.isEmpty()) {
            return text;
        }
        boolean allLatin1 = true;
        boolean pureAscii = true;
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            if (c > 0xFF) {
                allLatin1 = false;
                break;
            }
            if (c >= 0x80) {
                pureAscii = false;
            }
        }
        if (!allLatin1 || pureAscii) {
            return text;
        }
        try {
            byte[] raw = text.getBytes(StandardCharsets.ISO_8859_1);
            String fixed = new String(raw, StandardCharsets.UTF_8);
            // 解出替换符说明原始字节并不是合法 UTF-8，宁可不改
            if (fixed.indexOf('\uFFFD') >= 0) {
                return text;
            }
            return fixed;
        } catch (RuntimeException e) {
            return text;
        }
    }
}
