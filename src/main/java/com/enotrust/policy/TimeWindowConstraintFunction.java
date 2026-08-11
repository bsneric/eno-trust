package com.enotrust.policy;

import org.eclipse.edc.connector.policy.monitor.spi.PolicyMonitorContext;
import org.eclipse.edc.policy.engine.spi.AtomicConstraintRuleFunction;
import org.eclipse.edc.policy.model.Operator;
import org.eclipse.edc.policy.model.Permission;
import org.eclipse.edc.spi.monitor.Monitor;

import java.time.Instant;

import static java.lang.String.format;

/**
 * 时间窗口约束评估函数（Policy Monitor 专用）。
 * <p>
 * 在 {@code policy.monitor} scope 下检查当前时间是否在策略指定的时间窗口内。
 * 约束满足 → 传输继续；不满足 → Policy Monitor 自动终止传输。
 * </p>
 *
 * <h3>使用示例</h3>
 * <pre>
 * "constraint": {
 *   "@type": "AtomicConstraint",
 *   "leftOperand": "timeLimit",
 *   "operator": "odrl:lteq",
 *   "rightOperand": "2026-09-06T00:00:00Z"
 * }
 * </pre>
 * 解读：合约发生效时，当前时间应 &lt;= 2026-09-06，超期则终止。
 */
public class TimeWindowConstraintFunction implements
        AtomicConstraintRuleFunction<Permission, PolicyMonitorContext> {
    private final Monitor monitor;

    public TimeWindowConstraintFunction(Monitor monitor) {
        this.monitor = monitor;
    }

    @Override
    public boolean evaluate(Operator operator, Object rightValue, Permission rule, PolicyMonitorContext context) {
        var now = context.now();
        monitor.info(format("Evaluating timeLimit: %s %s %s (now=%s)", operator, rightValue, rule.getAction(), now));

        var deadline = parseInstant(rightValue);
        if (deadline == null) {
            monitor.warning("timeLimit constraint has unsupported rightOperand: " + rightValue);
            return false;
        }

        return switch (operator) {
            // now() <= deadline → 约束满足（未超期）
            case LEQ -> !now.isAfter(deadline);
            // now() == deadline 或 now() <= deadline：EQ 用于管理 API 兼容
            case EQ -> !now.isAfter(deadline);
            // now() < deadline → 约束满足（严格在截止日期前）
            case LT -> now.isBefore(deadline);
            // now() > deadline → 约束满足（严格在截止日期后）
            case GT -> now.isAfter(deadline);
            default -> false;
        };
    }

    private Instant parseInstant(Object value) {
        if (value == null) return null;
        try {
            return Instant.parse(value.toString());
        } catch (Exception e) {
            monitor.warning("Cannot parse timeLimit value as Instant: " + value);
            return null;
        }
    }
}
