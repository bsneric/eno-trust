package com.enotrust.usagecontrol.model;

import java.util.ArrayList;
import java.util.List;

/**
 * 国标使用控制的四态决策结果（使用控制技术要求 6.1.2.3 c) / 6.1.2.4）。
 *
 * <p>四态严格对齐标准原文：允许、有条件允许、拒绝、默认拒绝。
 * 这里额外保留 reason / checked / obligations / evidenceGap 字段，用于
 * 行为可解释与"待举证"标注——不做黑箱判定。</p>
 */
public class Decision {

    /** 四态枚举。code 用于 /executionFeedback 的 result 字段。 */
    public enum Verdict {
        ALLOWED("allowed", "允许"),
        CONDITIONAL("conditional", "有条件允许"),
        DENIED("denied", "拒绝"),
        DEFAULT_DENIED("denied", "默认拒绝");

        private final String code;
        private final String label;

        Verdict(String code, String label) {
            this.code = code;
            this.label = label;
        }

        public String code() {
            return code;
        }

        public String label() {
            return label;
        }
    }

    private final Verdict verdict;
    private String reason;
    private final List<String> checked = new ArrayList<>();
    private final List<String> obligations = new ArrayList<>();
    private final List<String> evidenceGap = new ArrayList<>();

    private Decision(Verdict verdict, String reason) {
        this.verdict = verdict;
        this.reason = reason;
    }

    public static Decision allowed(String reason) {
        return new Decision(Verdict.ALLOWED, reason);
    }

    public static Decision conditional(String reason) {
        return new Decision(Verdict.CONDITIONAL, reason);
    }

    public static Decision denied(String reason) {
        return new Decision(Verdict.DENIED, reason);
    }

    /** 默认拒绝：无匹配策略、解析失败、冲突未解决、无法举证。 */
    public static Decision defaultDenied(String reason) {
        return new Decision(Verdict.DEFAULT_DENIED, reason);
    }

    public Decision checked(String item) {
        if (item != null && !item.isBlank()) {
            checked.add(item);
        }
        return this;
    }

    public Decision obligation(String item) {
        if (item != null && !item.isBlank()) {
            obligations.add(item);
        }
        return this;
    }

    /** 标注无法自动判定的约束——诚实边界，绝不据此输出"允许"。 */
    public Decision gap(String item) {
        if (item != null && !item.isBlank()) {
            evidenceGap.add(item);
        }
        return this;
    }

    public Verdict verdict() {
        return verdict;
    }

    public String reason() {
        return reason;
    }

    /** 覆盖判定理由（汇总阶段用更准确的表述替换初始理由）。 */
    public Decision reason(String newReason) {
        if (newReason != null && !newReason.isBlank()) {
            this.reason = newReason;
        }
        return this;
    }

    /**
     * 汇总阶段改判：保留已累积的 checked / obligations / evidenceGap，
     * 只切换四态与理由。避免重建对象丢失诊断信息。
     */
    public Decision reclassify(Verdict verdict, String newReason) {
        // verdict 是 final，用反射不划算——改为在工厂内重新构造并复制列表。
        Decision d = new Decision(verdict, newReason);
        d.checked.addAll(this.checked);
        d.obligations.addAll(this.obligations);
        d.evidenceGap.addAll(this.evidenceGap);
        return d;
    }

    public List<String> checked() {
        return checked;
    }

    public List<String> obligations() {
        return obligations;
    }

    public List<String> evidenceGap() {
        return evidenceGap;
    }

    /** 是否有待举证项——检查工具据此判定 M 类项，不输出"通过"。 */
    public boolean hasGap() {
        return !evidenceGap.isEmpty();
    }
}
