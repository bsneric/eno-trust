package com.enotrust.usagecontrol.service;

import com.enotrust.usagecontrol.model.UsageStrategy;

import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 策略解析（使用控制技术要求 6.1.2.2）：
 * 完整性校验 → 语法解析 → 语义解析 → 冲突检测 → 可执行格式。
 *
 * <p>解析失败的策略不进入决策引擎——按默认拒绝处理，不猜。</p>
 */
public class StrategyParser {

    /** 策略维度，对应附录 B usageControlStrategy 的一级字段。 */
    private static final List<String> DIMENSIONS = List.of(
            "time", "location", "subject", "behavior", "object", "communication", "storage", "custom");

    /**
     * 解析策略，返回是否可用。诊断信息写入 strategy.parseErrors() / conflicts()。
     * strict 控制完整性校验是否要求真实密码学验签——当前对端公钥未就绪，
     * 严格模式会标注"待举证"而不是硬失败。
     */
    public boolean parse(UsageStrategy strategy, boolean strict) {
        strategy.parseErrors().clear();
        strategy.conflicts().clear();

        // a) 完整性校验：签名存在且可 Base64 解码。严格模式下密码学验签待 cn-identity 支持。
        String sig = strategy.signature();
        if (sig == null || sig.isBlank()) {
            strategy.parseErrors().add("完整性校验失败：缺少平台签名 signature");
        } else if (!isBase64(sig)) {
            strategy.parseErrors().add("完整性校验失败：signature 不是合法 Base64");
        } else if (strict) {
            strategy.conflicts().add("签名密码学验签待举证：需 cn-identity 提供平台 X.509 凭证");
        }

        // b) 语法解析：至少一个已知维度，且结构为对象。
        int known = 0;
        for (String d : DIMENSIONS) {
            if (strategy.hasDimension(d)) {
                known++;
            }
        }
        if (known == 0) {
            strategy.parseErrors().add("语法解析失败：usageControlStrategy 未包含任何已知维度");
        }
        if (!validIso8601(strategy.issuedAt())) {
            strategy.parseErrors().add("语法解析失败：issuedAt 不是 ISO8601 时间戳");
        }

        // c) 语义解析：时间范围、次数、频率的取值合理性。
        String start = strategy.text("time.validTimeRange.start");
        String end = strategy.text("time.validTimeRange.end");
        if (start != null && end != null) {
            if (!validIso8601(start) || !validIso8601(end)) {
                strategy.parseErrors().add("语义解析失败：validTimeRange 时间戳非法");
            } else if (Instant.parse(start).isAfter(Instant.parse(end))) {
                strategy.conflicts().add("条件约束矛盾：validTimeRange 起始晚于结束");
            }
        }
        int countLimit = strategy.intValue("time.usageCountLimit", -1);
        if (countLimit == 0) {
            strategy.conflicts().add("条件约束矛盾：usageCountLimit=0，任何使用请求都将被拒绝");
        }
        checkNonNegative(strategy, "time.frequencyLimit.perMinute", strategy.parseErrors());
        checkNonNegative(strategy, "time.frequencyLimit.perHour", strategy.parseErrors());
        checkNonNegative(strategy, "time.frequencyLimit.perDay", strategy.parseErrors());
        checkNonNegative(strategy, "object.maxAccessVolume", strategy.parseErrors());

        // d) 冲突检测：行为/存储/通信维度的互斥声明。
        if (!strategy.bool("behavior.resultDownload", true) && strategy.bool("storage.persistenceAllowed", true)) {
            strategy.conflicts().add("范围不一致：禁止结果下载但允许持久化存储");
        }
        if (strategy.bool("object.autoDestroyAfterUse", false) && strategy.bool("storage.persistenceAllowed", true)) {
            strategy.conflicts().add("条件约束矛盾：要求用后销毁但允许持久化存储");
        }
        if (!strategy.stringList("communication.allowedProtocols").isEmpty()
                && !strategy.stringList("communication.allowedProtocols").contains("HTTPS")
                && strategy.bool("communication.encryptedChannel", false)) {
            strategy.conflicts().add("范围不一致：要求加密信道但允许协议列表不含 HTTPS");
        }

        // e) 可执行格式：已保存原始 JSON 树；f) 策略存储：交由 StrategyStore。
        strategy.markParsed();
        return strategy.parseErrors().isEmpty() && strategy.conflicts().isEmpty();
    }

    private void checkNonNegative(UsageStrategy s, String path, List<String> errors) {
        int value = s.intValue(path, Integer.MIN_VALUE);
        if (value != Integer.MIN_VALUE && value < 0) {
            errors.add("语义解析失败：" + path + " 不能为负数");
        }
    }

    private static boolean validIso8601(String value) {
        if (value == null || value.isBlank()) {
            return false;
        }
        try {
            Instant.parse(value);
            return true;
        } catch (DateTimeParseException e) {
            return false;
        }
    }

    private static boolean isBase64(String value) {
        try {
            java.util.Base64.getDecoder().decode(value);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }
}
