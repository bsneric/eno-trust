package com.enotrust.usagecontrol.service;

import com.enotrust.contract.model.ContractStatus;
import com.enotrust.contract.model.GbContract;
import com.enotrust.contract.store.ContractStore;
import com.enotrust.usagecontrol.model.Decision;
import com.enotrust.usagecontrol.model.UsageStrategy;
import com.enotrust.usagecontrol.model.VerificationContext;
import com.enotrust.usagecontrol.store.StrategyStore;

import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.util.List;

/**
 * 四态决策引擎（使用控制技术要求 6.1.2.3 行为校验 / 6.1.2.4 操作执行）。
 *
 * <p>判定顺序（不可调换）：
 * <ol>
 *   <li>合约已终止 → 拒绝（优先，避免异常中止后被误报为"无匹配策略"）</li>
 *   <li>无匹配策略 → 默认拒绝</li>
 *   <li>策略未解析/有冲突 → 默认拒绝</li>
 *   <li>硬约束明确不满足 → 拒绝</li>
 *   <li>约束满足但有前置义务 → 有条件允许</li>
 *   <li>全满足 → 允许</li>
 *   <li>关键约束无法判定 → 默认拒绝 + 待举证</li>
 * </ol>
 * </p>
 *
 * <p><b>诚实边界</b>：无法从上下文自动判定的约束（TEE 环境、VPN、加密信道）
 * 一律标注"待举证"，绝不据此输出"允许"。</p>
 */
public class DecisionService {

    private final StrategyStore strategyStore;
    private final ContractStore contractStore;

    public DecisionService(StrategyStore strategyStore, ContractStore contractStore) {
        this.strategyStore = strategyStore;
        this.contractStore = contractStore;
    }

    public Decision decide(String contractId, String strategyId, VerificationContext ctx) {
        // 1. 合约已终止 → 拒绝（优先于策略检查：异常中止会同时停用策略，
        //    若先查策略会误报"无匹配策略"，掩盖真实原因）
        GbContract contract = contractStore.get(contractId);
        if (contract != null && contract.getStatus() == ContractStatus.TERMINATED) {
            return Decision.denied("数字合约已终止，操作无法进行");
        }

        // 2. 无匹配策略 → 默认拒绝
        UsageStrategy strategy = strategyStore.active(contractId, strategyId);
        if (strategy == null) {
            return Decision.defaultDenied("无匹配策略（contractId=" + contractId
                    + ", strategyId=" + strategyId + "），按默认拒绝处理");
        }

        // 3. 未解析或有冲突 → 默认拒绝
        if (!strategy.isParsed()) {
            return Decision.defaultDenied("策略未完成解析: " + String.join("；", strategy.parseErrors()));
        }
        if (!strategy.conflicts().isEmpty()) {
            return Decision.defaultDenied("策略存在未解决冲突: " + String.join("；", strategy.conflicts()));
        }

        Decision d = Decision.allowed("所有约束满足");
        boolean hasObligation = false;
        boolean hasGap = false;

        // 4a. time.validTimeRange / timeWindow
        String start = strategy.text("time.validTimeRange.start");
        String end = strategy.text("time.validTimeRange.end");
        if (start != null && end != null && ctx.getRequestTime() != null) {
            Instant now = parseInstant(ctx.getRequestTime());
            if (now == null) {
                d.gap("请求时间格式非法，无法校验时间范围");
                hasGap = true;
            } else if (now.isBefore(parseInstant(start)) || now.isAfter(parseInstant(end))) {
                return Decision.denied("请求时间不在策略有效期内")
                        .checked("time.validTimeRange");
            } else {
                d.checked("time.validTimeRange");
            }
        } else if (start != null || end != null) {
            d.gap("缺少请求时间 requestTime，无法校验有效期");
            hasGap = true;
        }

        List<String> days = strategy.stringList("time.timeWindow.days");
        String windowStart = strategy.text("time.timeWindow.startTime");
        String windowEnd = strategy.text("time.timeWindow.endTime");
        if (!days.isEmpty() && ctx.getRequestTime() != null) {
            Instant now = parseInstant(ctx.getRequestTime());
            if (now == null) {
                d.gap("请求时间格式非法，无法校验时间窗口");
                hasGap = true;
            } else {
                String day = now.atZone(ZoneOffset.UTC).getDayOfWeek().name();
                LocalTime t = now.atZone(ZoneOffset.UTC).toLocalTime();
                if (!days.contains(day)) {
                    return Decision.denied("请求时间不在允许的时间窗口（星期）")
                            .checked("time.timeWindow.days");
                }
                if (windowStart != null && windowEnd != null
                        && (t.isBefore(LocalTime.parse(windowStart)) || t.isAfter(LocalTime.parse(windowEnd)))) {
                    return Decision.denied("请求时间不在允许的时间窗口（时段）")
                            .checked("time.timeWindow.startTime/endTime");
                }
                d.checked("time.timeWindow");
            }
        }

        // 4b. time.usageCountLimit / frequencyLimit —— 需要运行时计数上下文
        int countLimit = strategy.intValue("time.usageCountLimit", -1);
        if (countLimit > 0) {
            if (ctx.getUsageCount() == null) {
                d.gap("缺少 usageCount，无法校验使用次数上限 " + countLimit);
                hasGap = true;
            } else if (ctx.getUsageCount() > countLimit) {
                return Decision.denied("使用次数 " + ctx.getUsageCount() + " 超过上限 " + countLimit)
                        .checked("time.usageCountLimit");
            } else {
                d.checked("time.usageCountLimit");
            }
        }

        // 4c. location.regionLimit / positionLimit / environmentRequirement
        List<String> regions = strategy.stringList("location.regionLimit");
        if (!regions.isEmpty()) {
            if (ctx.getRegion() == null) {
                d.gap("缺少 region，无法校验地域白名单");
                hasGap = true;
            } else if (!regions.contains(ctx.getRegion())) {
                return Decision.denied("地域 " + ctx.getRegion() + " 不在允许列表")
                        .checked("location.regionLimit");
            } else {
                d.checked("location.regionLimit");
            }
        }
        List<String> positions = strategy.stringList("location.positionLimit");
        if (!positions.isEmpty()) {
            if (ctx.getConnectorId() == null) {
                d.gap("缺少 connectorId，无法校验位置白名单");
                hasGap = true;
            } else if (!positions.contains(ctx.getConnectorId())) {
                return Decision.denied("连接器 " + ctx.getConnectorId() + " 不在位置白名单")
                        .checked("location.positionLimit");
            } else {
                d.checked("location.positionLimit");
            }
        }
        List<String> envs = strategy.stringList("location.environmentRequirement");
        if (!envs.isEmpty()) {
            if (ctx.getEnvironment() == null) {
                d.gap("缺少 environment 证明，无法校验运行环境要求 " + envs);
                hasGap = true;
                hasObligation = true;
                d.obligation("提供使用环境证明（" + String.join("/", envs) + "）后再校验");
            } else if (!envs.contains(ctx.getEnvironment())) {
                return Decision.denied("运行环境 " + ctx.getEnvironment() + " 不满足要求")
                        .checked("location.environmentRequirement");
            } else {
                d.checked("location.environmentRequirement");
            }
        }

        // 4d. subject.allowedUsers / usageConnectors / roleLimit
        List<String> users = strategy.stringList("subject.allowedUsers");
        if (!users.isEmpty()) {
            if (ctx.getSubjectId() == null) {
                d.gap("缺少 subjectId，无法校验主体白名单");
                hasGap = true;
            } else if (!users.contains(ctx.getSubjectId())) {
                return Decision.denied("主体 " + ctx.getSubjectId() + " 不在允许列表")
                        .checked("subject.allowedUsers");
            } else {
                d.checked("subject.allowedUsers");
            }
        }
        List<String> usageConnectors = strategy.stringList("subject.usageConnectors");
        if (!usageConnectors.isEmpty()) {
            if (ctx.getConnectorId() == null) {
                d.gap("缺少 connectorId，无法校验使用连接器白名单");
                hasGap = true;
            } else if (!usageConnectors.contains(ctx.getConnectorId())) {
                return Decision.denied("连接器不在使用白名单")
                        .checked("subject.usageConnectors");
            } else {
                d.checked("subject.usageConnectors");
            }
        }
        List<String> roles = strategy.stringList("subject.roleLimit");
        if (!roles.isEmpty()) {
            if (ctx.getSubjectRole() == null) {
                d.gap("缺少 subjectRole，无法校验角色限制");
                hasGap = true;
            } else if (!roles.contains(ctx.getSubjectRole())) {
                return Decision.denied("角色 " + ctx.getSubjectRole() + " 不在允许列表")
                        .checked("subject.roleLimit");
            } else {
                d.checked("subject.roleLimit");
            }
        }

        // 4e. behavior.allowedPurposes / allowedApplications / allowedAlgorithms / resultDownload
        List<String> purposes = strategy.stringList("behavior.allowedPurposes");
        if (!purposes.isEmpty()) {
            if (ctx.getOperation() == null) {
                d.gap("缺少 operation，无法校验用途限制");
                hasGap = true;
            } else if (!purposes.contains(ctx.getOperation())) {
                return Decision.denied("操作 " + ctx.getOperation() + " 不在允许用途列表")
                        .checked("behavior.allowedPurposes");
            } else {
                d.checked("behavior.allowedPurposes");
            }
        }
        List<String> apps = strategy.stringList("behavior.allowedApplications");
        if (!apps.isEmpty()) {
            if (ctx.getApplicationId() == null) {
                d.gap("缺少 applicationId，无法校验应用白名单");
                hasGap = true;
            } else if (!apps.contains(ctx.getApplicationId())) {
                return Decision.denied("应用不在允许列表").checked("behavior.allowedApplications");
            } else {
                d.checked("behavior.allowedApplications");
            }
        }
        List<String> algorithms = strategy.stringList("behavior.allowedAlgorithms");
        if (!algorithms.isEmpty()) {
            if (ctx.getAlgorithmId() == null) {
                d.gap("缺少 algorithmId，无法校验算法白名单");
                hasGap = true;
            } else if (!algorithms.contains(ctx.getAlgorithmId())) {
                return Decision.denied("算法不在允许列表").checked("behavior.allowedAlgorithms");
            } else {
                d.checked("behavior.allowedAlgorithms");
            }
        }
        if (strategy.hasDimension("behavior")
                && strategy.at("behavior.resultDownload") != null
                && !strategy.bool("behavior.resultDownload", true)
                && "download".equals(ctx.getOperation())) {
            return Decision.denied("策略禁止结果下载").checked("behavior.resultDownload");
        }
        if (strategy.bool("behavior.sendUsageLogs", false)) {
            d.obligation("记录并上报使用日志");
            hasObligation = true;
        }
        if (strategy.bool("behavior.notifyOnUse", false)) {
            d.obligation("使用后通知数据提供方");
            hasObligation = true;
        }
        if (strategy.bool("behavior.policyForwardingRequired", false)) {
            d.obligation("向下游传递原始策略");
            hasObligation = true;
        }

        // 4f. object.requiredState / autoDestroyAfterUse
        List<String> states = strategy.stringList("object.requiredState");
        if (!states.isEmpty()) {
            if (ctx.getDataState() == null) {
                d.gap("缺少 dataState，无法校验客体状态要求 " + states);
                hasGap = true;
            } else if (!states.contains(ctx.getDataState())) {
                return Decision.denied("数据状态 " + ctx.getDataState() + " 不满足要求")
                        .checked("object.requiredState");
            } else {
                d.checked("object.requiredState");
            }
        }
        if (strategy.bool("object.autoDestroyAfterUse", false)) {
            d.obligation("使用完成后立即销毁数据");
            hasObligation = true;
        }

        // 4g. communication（无法从连接器上下文自动证明 → 待举证，不判通过）
        if (strategy.bool("communication.requiredVPN", false)) {
            d.gap("VPN 使用状态无法自动核验，待举证");
            hasGap = true;
        }
        List<String> protocols = strategy.stringList("communication.allowedProtocols");
        if (!protocols.isEmpty()) {
            if (ctx.getProtocol() == null) {
                d.gap("缺少 protocol，无法校验传输协议");
                hasGap = true;
            } else if (!protocols.contains(ctx.getProtocol())) {
                return Decision.denied("传输协议 " + ctx.getProtocol() + " 不在允许列表")
                        .checked("communication.allowedProtocols");
            } else {
                d.checked("communication.allowedProtocols");
            }
        }
        if (strategy.at("communication.encryptedChannel") != null) {
            if (ctx.getEncryptedChannel() == null) {
                d.gap("加密信道状态无法自动核验，待举证");
                hasGap = true;
            } else if (!ctx.getEncryptedChannel()) {
                return Decision.denied("未使用加密信道").checked("communication.encryptedChannel");
            } else {
                d.checked("communication.encryptedChannel");
            }
        }

        // 4h. storage（持久化/加密要求 — 待举证，不判通过）
        if (strategy.hasDimension("storage")) {
            d.gap("存储策略（持久化/加密算法/保留期）执行效果无法自动核验，待举证");
            hasGap = true;
        }

        // 5-7. 汇总判定（保留已累积的诊断列表，只切换四态与理由）
        if (hasGap) {
            // 有待举证项：有前置义务时给"有条件允许"，否则保守默认拒绝
            if (hasObligation) {
                return d.reclassify(Decision.Verdict.CONDITIONAL,
                        "有条件允许：先执行义务并补齐举证后重新校验（待举证："
                                + String.join("；", d.evidenceGap()) + "）");
            }
            return d.reclassify(Decision.Verdict.DEFAULT_DENIED,
                    "关键约束无法自动判定，待举证：" + String.join("；", d.evidenceGap()));
        }
        if (hasObligation) {
            return d.reclassify(Decision.Verdict.CONDITIONAL,
                    "有条件允许：约束满足，但需先执行前置义务");
        }
        return d.reason("所有约束满足");
    }

    private static Instant parseInstant(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Instant.parse(value);
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
