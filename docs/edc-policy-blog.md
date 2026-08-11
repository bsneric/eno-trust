# 数据空间里的"门禁"：EDC Policy 是怎么管住数据怎么用的

## 一、故事的开始：一份数据，两种命运

假设你是某省的数据局，手里有一份企业纳税评级数据。有两家机构来申请，都想要这份数据。

A 机构是本省的合作单位，资质齐全，签过数据安全协议。B 机构是外省的，跟你们没有任何合作基础。

你说："数据都能给，但 A 能用，B 不能。"

为什么？因为你们签过协议。这份协议规定了：A 机构只能把这些数据用在风控模型里，不能转售，且调用要有记录。B 机构什么都没签，凭什么给它？

这个"凭什么能用、怎么用"的规则，在 EDC 里就是 **Policy（策略）**。

上篇博客讲了 Asset 是数据的"名片"，告诉连接器你有什么数据。这篇讲的是另一个问题：**这些数据在什么条件下才能被别人用**。

---

## 二、Policy 到底是什么：一张规则单

Policy 不是 EDC 发明的概念，它用的是 W3C 的一个标准叫 **ODRL（开放数字权利语言）**。可以把它理解成一张"规则单"，上面写了三类内容：

| 类型 | 含义 | 举例 |
|------|------|------|
| **Permission（许可）** | 允许做什么 | 允许使用数据 |
| **Prohibition（禁止）** | 禁止做什么 | 禁止转售数据 |
| **Obligation（义务）** | 必须做什么 | 使用数据前必须匿名化 |

而每条规则可以带上 **Constraint（约束）**，进一步限定条件。比如"允许使用数据，**但前提是请求方位于欧盟**"。这里的"位于欧盟"就是一个约束。

我们用 ODRL 的 JSON 格式写出来，就是下面这样：

```json
{
  "@context": "http://www.w3.org/ns/odrl.jsonld",
  "@type": "Set",
  "permission": [
    {
      "action": "use",
      "constraint": {
        "@type": "AtomicConstraint",
        "leftOperand": "location",
        "operator": { "@id": "odrl:eq" },
        "rightOperand": "eu"
      }
    }
  ],
  "prohibition": [],
  "obligation": []
}
```

读起来就是："允许 `use`（使用），约束条件是 `location` 等于 `eu`"。

`leftOperand`（左操作数）是约束的对象，`operator` 是比较方式（等于、不等于、属于等），`rightOperand`（右操作数）是期望值。

---

## 三、关键问题：EDC 凭什么叫停"门禁"

策略定义好之后，真正的考验来了：EDC 得在合适的时间点，检查请求方是否满足这些约束。

但这里有个微妙的地方。一条策略会被用到好几个环节：

- **目录阶段**：Consumer 来查目录，Provider 把报价展示出去
- **协商阶段**：Consumer 想签这份合约，Provider 决定批不批准
- **传输阶段**：真正要拉数据了，再验证一次

如果所有规则在**所有阶段**都强制评估，会出问题。举个例子：一条规则说"数据必须匿名化"，这在协商阶段评估毫无意义，因为那时候还没传数据。所以 EDC 用了 **Policy Scope（策略作用域）** 的概念，把评估按场景划分开。

在 EDC 的代码里，有几个内建的作用域常量：

```java
// 目录阶段
CatalogPolicyContext.CATALOGING_SCOPE
// 合约协商阶段
ContractNegotiationPolicyContext.NEGOTIATION_SCOPE
// 传输阶段
TransferPolicyContext.TRANSFER_SCOPE
```

**Scope 和 PolicyContext 是一一对应的**。一条约束绑定在哪个作用域，就只在那个阶段被评估。

这就是为什么在上篇的故事里，Consumer 能先看到"带约束的报价"，但真正签合同时才被拦下来。因为目录阶段不评估位置约束（Cataloging Scope 没绑定），协商阶段才评估（Negotiation Scope 绑定了）。Provider 的策略逻辑是：报价随便看，但签约要满足条件。

---

## 四、Rule Binding：告诉 EDC"这条规则在哪评估"

作用域定义好了，EDC 默认还是不会自动评估任何规则。**你必须显式告诉它：某条规则/约束，在哪个作用域里生效**。这一步叫 **Rule Binding（规则绑定）**。

用代码来说，就是调用 `RuleBindingRegistry`：

```java
public class PolicyFunctionsExtension implements ServiceExtension {
    private static final String LOCATION_CONSTRAINT_KEY = EDC_NAMESPACE + "location";

    @Inject
    private RuleBindingRegistry ruleBindingRegistry;

    @Inject
    private PolicyEngine policyEngine;

    @Override
    public void initialize(ServiceExtensionContext context) {
        var monitor = context.getMonitor();

        // 把 "use" 动作绑定到所有作用域
        ruleBindingRegistry.bind(ODRL_USE_ACTION_ATTRIBUTE, ALL_SCOPES);
        // 把 location 约束绑定到协商作用域
        ruleBindingRegistry.bind(LOCATION_CONSTRAINT_KEY, NEGOTIATION_SCOPE);

        // 把评估函数注册进 PolicyEngine
        policyEngine.registerFunction(
                ContractNegotiationPolicyContext.class,
                Permission.class,
                LOCATION_CONSTRAINT_KEY,
                new LocationConstraintFunction(monitor));
    }
}
```

这里的 `LOCATION_CONSTRAINT_KEY` 是 `https://w3id.org/edc/v0.0.1/ns/location`，它必须和策略里 `leftOperand` 完全一致。EDC 根据左操作数找到对应的评估函数。

---

## 五、自己写评估函数：AtomicConstraintRuleFunction

绑定了规则，EDC 知道"location 约束要在协商时评估"，但它还不知道**怎么评估**。评估逻辑要你自己写。

EDC 提供了两个接口：

- **`AtomicConstraintRuleFunction`**：评估一条原子约束（单个 leftOperand + operator + rightOperand）
- **`PolicyRuleFunction`**：评估整条规则节点（可能带多个约束和义务）

我们这里是单条位置约束，所以用前者。先看接口签名：

```java
public interface AtomicConstraintRuleFunction<R extends Rule, C extends PolicyContext> {
    boolean evaluate(Operator operator, Object rightValue, R rule, C context);
}
```

四个参数：比较操作符、约束的期望值（rightOperand）、所属的规则节点、评估上下文。返回 true 表示约束满足，false 表示不满足。

我们的 `LocationConstraintFunction` 实现如下：

```java
public class LocationConstraintFunction implements
        AtomicConstraintRuleFunction<Permission, ContractNegotiationPolicyContext> {

    private final Monitor monitor;

    public LocationConstraintFunction(Monitor monitor) {
        this.monitor = monitor;
    }

    @Override
    public boolean evaluate(Operator operator, Object rightValue,
                            Permission rule, ContractNegotiationPolicyContext context) {

        var region = context.participantAgent().getClaims().get("region");
        monitor.info(format("Evaluating constraint: location %s %s", operator, rightValue));

        return switch (operator) {
            case EQ -> Objects.equals(region, rightValue);
            case NEQ -> !Objects.equals(region, rightValue);
            case IN -> ((Collection<?>) rightValue).contains(region);
            default -> false;
        };
    }
}
```

逻辑很直白：从 `context.participantAgent()`（请求方代理）的声明里取出 `region` 这个 claim，跟约束期望值比一比。等于、不等于、或者"属于某个集合"，各对应一个比较分支。

这里有个前提要说明：**为什么能从 claims 里拿到 `region`？** 因为项目用了 `iam-mock` 这个开发用的身份模拟扩展，它在签发令牌时会带上一个 `region` 的 claim，值来自配置 `edc.mock.region`。换成真实身份提供商（比如 OAuth2），claim 的来源和名字可能都不一样，评估函数要相应调整。

---

## 六、函数怎么注册进去：三个要素

最后一步，把写好的函数注册到 `PolicyEngine`，让它在评估时能被找到：

```java
policyEngine.registerFunction(
        ContractNegotiationPolicyContext.class,  // ① 作用域对应的上下文类
        Permission.class,                        // ② 规则类型
        LOCATION_CONSTRAINT_KEY,                 // ③ 左操作数 key
        new LocationConstraintFunction(monitor)  // ④ 函数实例
);
```

四个参数分别回答四个问题：

1. **在哪个场景评估？** 传 `ContractNegotiationPolicyContext`，和前面绑定的 `NEGOTIATION_SCOPE` 对应
2. **作用在哪种规则上？** 同一约束在 Permission、Prohibition、Obligation 里的含义可能不同，所以要指定规则类型
3. **什么约束触发？** 传左操作数 key（`location`），评估时按左操作数匹配
4. **用什么函数评估？** 函数实例

另外，扩展类要写进 SPI 注册文件 `META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`，EDC 启动时才会加载：

```
com.enotrust.runtime.SeedVaultExtension
com.enotrust.runtime.DevTransferProcessApiExtension
com.enotrust.health.HealthEndpointExtension
com.enotrust.validation.AssetValidationExtension
com.enotrust.file.FileTransferExtension
com.enotrust.policy.PolicyFunctionsExtension
```

---

## 七、验证：门禁到底有没有生效

理论讲完，来跑一遍真实的流程。搭两个连接器（Provider 和 Consumer），Provider 提供一份带位置约束的数据，Consumer 来协商。

Provider 端的准备，三步：

1. **建 Asset**：一个 `test-document` 资产，类型设成 `test`（不实际传数据，专注策略测试）
2. **建 Policy**：`eu-policy`，含"location 等于 eu"的约束
3. **建 Contract Definition**：把资产和策略绑起来，设成访问策略和合约策略

然后 Consumer 发协商请求。Consumer 的身份是模拟的，它的 `region` 来自配置文件 `edc.mock.region`。

### 第一次：region = us（不在欧盟）

Consumer 配置 `edc.mock.region=us`，发起协商。

Provider 日志里出现：

```
INFO Evaluating constraint: location EQ eu
```

说明评估函数被调用了。Consumer 端查询协商状态：

```json
{
  "state": "TERMINATED",
  "errorDetail": "Contract offer is not valid: Policy in scope contract.negotiation not fulfilled: [Permission constraints: [Constraint 'https://w3id.org/edc/v0.0.1/ns/location' EQ 'eu']]"
}
```

**被拒了**。请求方在美国，不满足"位于欧盟"的约束，协商直接终止。这就是门禁起作用了。

### 第二次：region = eu（在欧盟）

把 Consumer 配置改成 `edc.mock.region=eu`，重新发起协商。

再查状态：

```json
{
  "state": "FINALIZED",
  "contractAgreementId": "aec0abac-fd6f-4ed2-9b9c-b86e7625540b"
}
```

**通过了**。请求方在欧盟，约束满足，协商达成，还拿到了一个合约协议 ID。

同一个资产、同一个策略，就因为请求方的 `region` 不同，一个被拒、一个放行。**Policy 的评估完全由我们写的那个函数决定**，而函数拿到的 region 来自请求方的身份声明。这就是"条件式共享"的核心。

---

## 八、踩过的两个坑

这次验证过程不是一帆风顺的，有两次卡住值得记录。

### 坑一：No configuration found for participant context

第一次跑协商，Consumer 端直接报错：

```
Failed to request contract to provider: No configuration found for participant context consumer
```

一度以为是我们写的 Policy 代码有问题。追下去才发现，问题出在 EDC 0.17 新引入的 participant context 机制上。

EDC 0.17 里，`MockIdentityService` 生成身份令牌时，要从 `ParticipantContextConfigStore` 里读当前参与者的配置（比如 `edc.mock.region`）。这个 store 的正确实现叫 `SingleParticipantContextConfigStore`，由 `participant-context-connector-classic-core` 这个模块提供。

但我们的项目只引了 `controlplane-base-bom` 和 `iam-mock`。BOM 只声明版本、不传递依赖，所以这个模块没进 classpath，EDC 就装配了一个空的 InMemory store，查谁都不存在。

**解决办法**：在 `build.gradle.kts` 里显式加一行依赖：

```kotlin
runtimeOnly("org.eclipse.edc:participant-context-connector-classic-core:0.17.0")
```

这是 EDC 0.17 的一个典型的"BOM 不传依赖"坑。官方示例的代码你可能照抄了，但依赖不一定带全，启动后遇到这种莫名其妙的错误，先检查缺失的模块。

### 坑二：协商卡在 REQUESTED 不动

第二个坑更隐蔽。region=eu 时协商既不成功也不失败，一直停在 REQUESTED。

查了数据库才发现端倪：Provider 和 Consumer 的配置里，数据源地址**完全一样**，都指向 `jdbc:postgresql://localhost:5433/edc_connector`。也就是说两个连接器共用了同一个数据库。

EDC 0.17 的 SQL 存储是按"单连接器单库"设计的。协商管理器扫描待处理记录时，只按 `type`（CONSUMER/PROVIDER）过滤，不按 participant_context_id 过滤。结果 Provider 进程的协商管理器扫到了 Consumer 创建的记录，试图去处理，又因为拿不到 Consumer 的 participant context 配置而失败，把协商搅黄了。

**临时办法**：清空共享库里的协商残留数据，重新跑。两个场景都能验证通过。

**长期建议**：两个连接器各用各的数据库（或 schema）。项目提交时的原设计其实是 Provider 和 Consumer 各用一个独立的 H2 文件库，天然隔离，后面改配置时被并成一个 PG 库，才引入了这个问题。如果你用 PostgreSQL，也应该拆成 `edc_provider` 和 `edc_consumer` 两个库，而不是共用一个。

---

## 九、总结：Policy 引擎的设计思路

回过头看，EDC 的 Policy 机制有几个值得记住的设计点。

### 1. 评估是"可插拔"的

EDC 核心本身不带任何业务策略，它只搭好了一个框架：作用域、规则绑定、函数注册。具体某个约束怎么评估，完全由使用者实现。想要位置约束就写个位置函数，想要"数据只允许转发一次"就再写一个函数，注册进去就行。**框架和业务规则彻底解耦**。

### 2. 评估是按需分场景的

不是所有规则在所有阶段都强制。通过 Rule Binding，你可以决定"这条约束只在协商时看，目录阶段不拦"。这在真实场景里很实用，因为不同阶段能获取到的上下文信息是不一样的。

### 3. 对二次开发者的启示

如果你要做数据空间连接器，Policy 一定是绕不开的定制点。你的客户关心的往往不是"数据能不能传"，而是"什么条件下能传、传出去能干什么"。这些规则最终都会落到 `AtomicConstraintRuleFunction` 的实现里。

下次客户提"我们要求只有通过等保三级评估的机构才能拉数据"，你就知道怎么落地了：写一个约束函数，从请求方的声明里取出"是否通过等保"这个属性，跟策略里的期望值比较，注册进协商作用域，完事。

数据能共享，共享有条件，条件可以按业务自由定义。这大概就是数据空间和"裸 API"之间最本质的区别。
