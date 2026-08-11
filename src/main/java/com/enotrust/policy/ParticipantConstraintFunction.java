package com.enotrust.policy;

import org.eclipse.edc.connector.controlplane.contract.spi.policy.ContractNegotiationPolicyContext;
import org.eclipse.edc.policy.engine.spi.AtomicConstraintRuleFunction;
import org.eclipse.edc.policy.model.Operator;
import org.eclipse.edc.policy.model.Rule;
import org.eclipse.edc.spi.monitor.Monitor;

import java.util.Objects;

import static java.lang.String.format;

/**
 * participant 约束的评估函数：限制"哪些参与方可以使用数据"（白名单/黑名单）。
 * <p>
 * 取值用 {@link ContractNegotiationPolicyContext#participantAgent()} 的身份标识：
 * iam-mock 下等于对端连接器的 {@code edc.participant.id}（如 "consumer"），
 * 换成真实身份提供商后身份来自其令牌签发体系。
 * 规则类型用公共基类 Rule，由 {@link PolicyFunctionsExtension} 为 Permission/Prohibition/Duty 各注册一次。
 * </p>
 */
public class ParticipantConstraintFunction implements
        AtomicConstraintRuleFunction<Rule, ContractNegotiationPolicyContext> {
    private final Monitor monitor;

    public ParticipantConstraintFunction(Monitor monitor) {
        this.monitor = monitor;
    }

    @Override
    public boolean evaluate(Operator operator, Object rightValue, Rule rule, ContractNegotiationPolicyContext context) {
        var participantId = context.participantAgent().getIdentity();
        monitor.info(format("Evaluating constraint: participant %s %s", operator, rightValue));

        return switch (operator) {
            // 等于：请求方身份与期望值相同则满足
            case EQ -> Objects.equals(participantId, rightValue);
            // 不等于：请求方身份与期望值不同则满足（黑名单）
            case NEQ -> !Objects.equals(participantId, rightValue);
            // 其余（IN 等）因数组序列化缺陷暂不支持
            default -> false;
        };
    }
}
