package com.enotrust.policy;

import org.eclipse.edc.connector.policy.monitor.spi.PolicyMonitorContext;
import org.eclipse.edc.policy.model.Operator;
import org.eclipse.edc.policy.model.Permission;
import org.eclipse.edc.spi.monitor.ConsoleMonitor;
import org.junit.jupiter.api.Test;

import java.time.Instant;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 验证 TimeWindowConstraintFunction 在 Policy Monitor 场景下的行为。
 */
class TimeWindowConstraintFunctionTest {

    @Test
    void pastDeadlineViolatesConstraint() {
        var func = new TimeWindowConstraintFunction(new ConsoleMonitor());
        var ctx = new PolicyMonitorContext(Instant.now(), null);

        // 当前时间 > 2020 截止日期 → 约束不满足（Policy Monitor 会终止传输）
        var result = func.evaluate(Operator.EQ, "2020-01-01T00:00:00Z", Permission.Builder.newInstance().build(), ctx);
        assertFalse(result, "过期的 timeLimit 应判定为不满足");
    }

    @Test
    void futureDeadlineSatisfiesConstraint() {
        var func = new TimeWindowConstraintFunction(new ConsoleMonitor());
        var ctx = new PolicyMonitorContext(Instant.now(), null);

        // 当前时间 <= 2099 截止日期 → 约束满足（传输继续）
        var result = func.evaluate(Operator.EQ, "2099-12-31T23:59:59Z", Permission.Builder.newInstance().build(), ctx);
        assertTrue(result, "未来的 timeLimit 应判定为满足");
    }
}
