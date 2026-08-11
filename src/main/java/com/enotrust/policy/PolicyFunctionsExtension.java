package com.enotrust.policy;

import org.eclipse.edc.connector.controlplane.contract.spi.policy.ContractNegotiationPolicyContext;
import org.eclipse.edc.connector.policy.monitor.spi.PolicyMonitorContext;
import org.eclipse.edc.policy.engine.spi.AtomicConstraintRuleFunction;
import org.eclipse.edc.policy.engine.spi.PolicyEngine;
import org.eclipse.edc.policy.engine.spi.RuleBindingRegistry;
import org.eclipse.edc.policy.model.Duty;
import org.eclipse.edc.policy.model.Permission;
import org.eclipse.edc.policy.model.Prohibition;
import org.eclipse.edc.policy.model.Rule;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

import java.util.List;

import static org.eclipse.edc.connector.controlplane.contract.spi.policy.ContractNegotiationPolicyContext.NEGOTIATION_SCOPE;
import static org.eclipse.edc.policy.engine.spi.PolicyEngine.ALL_SCOPES;
import static org.eclipse.edc.spi.constants.CoreConstants.EDC_NAMESPACE;

/**
 * 自定义策略扩展：把 location / participant 约束绑定到协商作用域，并注册对应的评估函数。
 * <p>
 * EDC 默认不会评估任何规则或约束，必须通过 Rule Binding 显式声明"哪条规则在哪个作用域生效"，
 * 再把"如何评估某条约束"的函数注册进 PolicyEngine。本扩展完成这两件事后，
 * 提供方在合约协商阶段才会对带约束的策略执行 {@link LocationConstraintFunction} /
 * {@link ParticipantConstraintFunction} 的评估。
 * </p>
 */
public class PolicyFunctionsExtension implements ServiceExtension {

    /** location 约束的左操作数 key（EDC 命名空间下的 "location"）。 */
    private static final String LOCATION_CONSTRAINT_KEY = EDC_NAMESPACE + "location";

    /** participant 约束的左操作数 key（EDC 命名空间下的 "participant"）。 */
    private static final String PARTICIPANT_CONSTRAINT_KEY = EDC_NAMESPACE + "participant";

    /** timeLimit 约束的左操作数 key（EDC 命名空间下的 "timeLimit"），Policy Monitor 专用。 */
    private static final String TIME_LIMIT_CONSTRAINT_KEY = EDC_NAMESPACE + "timeLimit";

    /** 规则绑定注册器，负责声明"某规则/约束在哪些作用域被评估"。 */
    @Inject
    private RuleBindingRegistry ruleBindingRegistry;

    /** ODRL 动作命名空间前缀，用于拼接 use 之外的其它动作 IRI。 */
    private static final String ODRL_NS = "http://www.w3.org/ns/odrl/2/";

    /**
     * 绑定到所有作用域的动作集合。EDC 只提供 {@code ODRL_USE_ACTION_ATTRIBUTE} 一个常量，
     * 其余动作手动拼 ODRL IRI（如 distribute → http://www.w3.org/ns/odrl/2/distribute）。
     * 未绑定的动作规则会被引擎静默忽略（Permission 不生效、Prohibition 不拦截），
     * 故需全部显式绑定。
     */
    private static final List<String> ACTIONS = List.of(
            "use", "distribute", "sell", "modify", "reproduce", "anonymize", "delete", "read");

    /** 策略引擎，负责在协商等场景执行策略评估。 */
    @Inject
    private PolicyEngine policyEngine;

    /** Web 服务，用于把目录控制器注册进 management 上下文。 */
    @Inject
    private WebService webService;

    @Override
    public String name() {
        return "Sample policy functions";
    }

    @Override
    public void initialize(ServiceExtensionContext context) {
        var monitor = context.getMonitor();

        // 把动作绑定到所有作用域：任何包含这些动作的规则在所有阶段都会被评估。
        ACTIONS.forEach(action -> ruleBindingRegistry.bind(ODRL_NS + action, ALL_SCOPES));

        // 把 location / participant 约束只绑定到协商作用域：目录阶段展示报价时不拦截
        //（消费者能看到受限报价），但真正进入合约协商时才评估。若绑定到 CATALOGING_SCOPE，
        // 受限报价会在目录阶段被过滤掉。
        ruleBindingRegistry.bind(LOCATION_CONSTRAINT_KEY, NEGOTIATION_SCOPE);
        ruleBindingRegistry.bind(PARTICIPANT_CONSTRAINT_KEY, NEGOTIATION_SCOPE);

        // timeLimit 约束绑定到 Policy Monitor 作用域：传输启动后定期评估，超时自动终止
        ruleBindingRegistry.bind(TIME_LIMIT_CONSTRAINT_KEY, PolicyMonitorContext.POLICY_MONITOR_SCOPE);

        // 注册评估函数。EDC 引擎按 ruleType.isAssignableFrom(注册类型) 匹配，即注册的规则类型必须是
        // 当前规则的子类（或相同），故需为 Permission/Prohibition/Duty 三个具体类型各注册一次，
        // 函数逻辑统一接收 Rule 基类（evaluate 不区分规则类型），经 adapt 桥接泛型后复用同一实例。
        var locationFunction = new LocationConstraintFunction(monitor);
        policyEngine.registerFunction(ContractNegotiationPolicyContext.class, Permission.class, LOCATION_CONSTRAINT_KEY, adapt(locationFunction));
        policyEngine.registerFunction(ContractNegotiationPolicyContext.class, Prohibition.class, LOCATION_CONSTRAINT_KEY, adapt(locationFunction));
        policyEngine.registerFunction(ContractNegotiationPolicyContext.class, Duty.class, LOCATION_CONSTRAINT_KEY, adapt(locationFunction));

        var participantFunction = new ParticipantConstraintFunction(monitor);
        policyEngine.registerFunction(ContractNegotiationPolicyContext.class, Permission.class, PARTICIPANT_CONSTRAINT_KEY, adapt(participantFunction));
        policyEngine.registerFunction(ContractNegotiationPolicyContext.class, Prohibition.class, PARTICIPANT_CONSTRAINT_KEY, adapt(participantFunction));
        policyEngine.registerFunction(ContractNegotiationPolicyContext.class, Duty.class, PARTICIPANT_CONSTRAINT_KEY, adapt(participantFunction));

        // timeLimit 约束：Policy Monitor 专用，比较当前时间和截止时间，超期自动终止传输
        var timeWindowFunction = new TimeWindowConstraintFunction(monitor);
        policyEngine.registerFunction(PolicyMonitorContext.class, Permission.class, TIME_LIMIT_CONSTRAINT_KEY, timeWindowFunction);

        // 约束目录：向前端暴露已注册的操作数。key 为 ODRL 负载中 leftOperand 的短形式，
        // 与规则绑定的完整命名空间 key 对应；ruleTypes 如实反映操作数支持的三类规则。
        var operands = List.of(
                new PolicyCatalogApiController.ConstraintDescriptor("location", List.of(NEGOTIATION_SCOPE), List.of("Permission", "Prohibition", "Obligation")),
                new PolicyCatalogApiController.ConstraintDescriptor("participant", List.of(NEGOTIATION_SCOPE), List.of("Permission", "Prohibition", "Obligation")),
                new PolicyCatalogApiController.ConstraintDescriptor("timeLimit", List.of(PolicyMonitorContext.POLICY_MONITOR_SCOPE), List.of("Permission")));
        webService.registerResource("management", new PolicyCatalogApiController(operands));
    }

    /**
     * 把接收 Rule 基类的评估函数桥接成具体规则类型的泛型，供三种规则分别注册。
     * <p>
     * 泛型擦除后 {@code AtomicConstraintRuleFunction<Rule, C>} 与具体类型在运行时是同一接口，
     * evaluate 的参数按 Rule 接收，能安全处理 Permission/Prohibition/Duty 任一实例，故强转安全。
     * </p>
     */
    @SuppressWarnings("unchecked")
    private <R extends Rule> AtomicConstraintRuleFunction<R, ContractNegotiationPolicyContext> adapt(
            AtomicConstraintRuleFunction<Rule, ContractNegotiationPolicyContext> function) {
        return (AtomicConstraintRuleFunction<R, ContractNegotiationPolicyContext>) function;
    }
}
