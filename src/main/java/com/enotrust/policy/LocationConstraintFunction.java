package com.enotrust.policy;

import org.eclipse.edc.connector.controlplane.contract.spi.policy.ContractNegotiationPolicyContext;
import org.eclipse.edc.policy.engine.spi.AtomicConstraintRuleFunction;
import org.eclipse.edc.policy.model.Operator;
import org.eclipse.edc.policy.model.Rule;
import org.eclipse.edc.spi.monitor.Monitor;

import java.util.Collection;
import java.util.Collections;
import java.util.Objects;

import static java.lang.String.format;

/**
 * location 约束的评估函数。
 * <p>
 * 实现 {@link AtomicConstraintRuleFunction}，泛型参数 <Rule, ContractNegotiationPolicyContext>：
 * 规则类型用公共基类 Rule，评估逻辑不区分规则类型。EDC 引擎按
 * ruleType.isAssignableFrom(注册类型) 匹配函数，注册类型必须是具体规则类型的子类（或相同），
 * 因此由 {@link PolicyFunctionsExtension} 为 Permission / Prohibition / Duty 各注册一次，
 * 本实例经泛型桥接后复用。只在合约协商场景（NEGOTIATION_SCOPE）被评估。
 * </p>
 */
public class LocationConstraintFunction implements
        AtomicConstraintRuleFunction<Rule, ContractNegotiationPolicyContext> {
    private final Monitor monitor;

    public LocationConstraintFunction(Monitor monitor) {
        this.monitor = monitor;
    }

    /**
     * 评估一条 location 原子约束是否被满足。
     * <p>
     * 约束满足与否的判定与规则类型无关（Permission 里表示"允许满足条件者使用"，
     * Prohibition 里表示"禁止满足条件者使用"），故统一接收 Rule 基类。
     * </p>
     *
     * @param operator   约束的比较操作符（EQ/NEQ/IN 等）
     * @param rightValue 约束的期望值（rightOperand），策略 JSON 中的 rightOperand 字段
     * @param rule       包含该约束的规则节点（Permission/Prohibition/Duty）
     * @param context    评估上下文，从这里可拿到请求方（participant）的声明信息
     * @return true 表示约束满足，false 表示不满足
     */
    @Override
    public boolean evaluate(Operator operator, Object rightValue, Rule rule, ContractNegotiationPolicyContext context) {
        // 从请求方的身份声明（claims）中取 region 属性。
        // 当前用 iam-mock 开发模拟，region 由配置 edc.mock.region 注入声明；
        // 换成真实身份提供商后，claim 的名称和来源可能不同，需按实际调整。
        var region = context.participantAgent().getClaims().get("region");
        monitor.info(format("Evaluating constraint: location %s %s", operator, rightValue.toString()));

        return switch (operator) {
            // 等于：region 与期望值相同则满足
            case EQ -> Objects.equals(region, rightValue);
            // 不等于：region 与期望值不同则满足
            case NEQ -> !Objects.equals(region, rightValue);
            // 属于：期望值是一个集合，region 在该集合内则满足
            case IN -> ((Collection<?>) rightValue).contains(region);
            // 其余不支持的比较方式一律视为不满足
            default -> false;
        };
    }
}
