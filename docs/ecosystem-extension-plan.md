# 生态扩展适配计划（v0.3）：区块链可信存证 + 隐私计算

> 与 [国产化数据库适配计划](domestic-db-plan.md) 同一逻辑：**用最小成本证明 eno-trust Connector 具备生态扩展能力**。每个方向只选一个最容易跑通的开源实现，通过 EDC 标准 SPI 接入，跑通可演示的闭环。

## 方向一：区块链扩展（可信存证）

### 1.1 选型：FISCO BCOS v3.x

**为什么选它：**

- **已有复用基础（决定性因素）**：eno-chain 已在 Windows Docker Desktop 上跑通 `fiscoorg/fiscobcos:v3.12.1` 真实链，证书生成、合约部署、国密（SM2/SM3）、TLS 全链路实测过（见 [eno-chain deploy/fisco README](../../../eno-chain/deploy/fisco/README.md)）。无需从零验证链本身。
- 国产开源联盟链（微众银行牵头），原生支持国密，信创友好。
- Java SDK 成熟（`fisco-bcos-java-sdk`），Docker 单机多节点部署简单，文档中文。
- 与 BSN 生态同源（BSN 支持 FISCO BCOS 底层），契合项目长期目标。

**备选**：长安链 ChainMaker（政务/监管场景主流，国密 + Java SDK + Docker 镜像可用），但与现有代码零复用，留作后续。

### 1.2 区块链加进来后能做什么

- **可信存证 / 审计（核心作用）**：把合约协商、传输流程的关键事件（资产 ID、策略 ID、参与方、时间戳、数据指纹哈希）写入链上存证合约，形成防篡改、跨机构可验证的证据链。发生纠纷时，任何一方都能通过链上记录回溯「谁在什么时间、按什么策略、传了什么数据」。
- **防抵赖**：传输数据的内容哈希（指纹）上链，验证数据在传输后未被篡改。
- **监管审计**：满足数据要素流通「来源可溯、过程可查、责任可究」的监管要求——这是数据空间相比传统点对点传输的核心增量。
- **可选延伸**：身份/凭证上链、策略版本公证（与 Agent DID 方向衔接）。

### 1.3 通过 SPI 怎么接

EDC 0.18 已提供事件监听 SPI（本机 jar 确认）：

- `org.eclipse.edc.connector.controlplane.transfer.spi.observe.TransferProcessObservable` / `TransferProcessListener`
- `org.eclipse.edc.connector.controlplane.contract.spi.negotiation.observe.ContractNegotiationObservable` / `ContractNegotiationListener`

实现方式：

- 新增 `BlockchainEvidenceExtension implements ServiceExtension`（ServiceLoader 自动加载），注入上述 Observable，注册 Listener；
- 新增 `EvidenceService`：封装 FISCO Java SDK，调用存证合约（`store(hash, meta)` / `verify(hash)`）；
- 新增 `EvidenceApiController`：查询/验证链上证据（复用现有 Health API 的 JAX-RS 模式）；
- 存证合约和节点产物直接复用 eno-chain 已验证的 FISCO v3.12.1 部署流程。

### 1.4 里程碑

| 里程碑 | 内容 | 预计工作量 |
| --- | --- | --- |
| B1 | FISCO BCOS 单机链 + 存证合约（复用 eno-chain 产物） | ✅ 已完成（国密链 + EvidenceStore 合约部署） |
| B2 | `BlockchainEvidenceExtension`（事件监听 + 上链） | ✅ 已完成（TransferProcess / ContractNegotiation 监听 + FISCO SDK 上链 + SM3 哈希） |
| B3 | Evidence API + 演示（一次传输完成后可查到链上证据） | ✅ 已完成（/api/evidence 查询/验证，实测通过） |

**实测结论（2026-08-08）**：Provider/Consumer 完成一次合约协商（FINALIZED）与一次传输执行（STARTED，EDR 签发、数据拉取 200）后，双方各自将 `CONTRACT_AGREED` / `TRANSFER_STARTED` 事件（SM3 摘要 + 元数据）写入 FISCO 国密链；`TRANSFER_TERMINATED` 亦实测。链上存证计数、按哈希查询、存在性验证全部通过：

```text
PROVIDER EVIDENCE COUNT: 3
GET /api/evidence/{hash} → {meta, submitter, timestamp, blockNumber, ...}
exists=True
```

**踩坑记录（后续维护必读）**：

1. **国密链合约必须用 GM 编译器**：普通 solc（keccak 方法选择器）编译的合约在国密链上调用全部 revert（code=16）——SDK 在 SM 链上用 SM3 计算方法选择器，与 keccak 不匹配。必须用 FISCO 官方 GM 编译器（`solc-gm` / `soljson-gm.js`，产物在 `src/main/resources/fisco/sm/`）。
2. **SDK Channel 端口 = 节点 `[rpc].listen_port`**（容器内 8545，宿主 18745），不是 eno-chain 模型里的 channelPort 映射（20200 未监听）。
3. **SM 模式 SDK 需要 `sm_ensdk.crt/key`**（加密证书），eno-chain 只生成了 `sm_sdk`，需用 `scripts/fisco/GenSdkCerts.java` 补签（SM2 + keyAgreement EKU，由 sm_ca 签发）。
4. **连接器自身状态存储用 PostgreSQL**：H2 方言在目录查询路径存在 JSON 反序列化问题（存量方言 bug，与区块链无关），FISCO 演示配置使用本机 postgres 实例的独立库。
5. **传输停在 STARTED（已知限制）**：开发态 `DevTransferProcessApiClient` 为空操作桩，完成信号不回传，`TRANSFER_COMPLETED` 需生产 signaling 客户端；已补 `started` 锚定并实测。

完整设计与开发笔记见 [blockchain-evidence-integration.md](blockchain-evidence-integration.md)。

## 方向二：隐私计算扩展（可用不可见）

### 2.1 选型：SecretFlow 隐语（蚂蚁集团开源）

**为什么选它：**

- **最容易实现**：官方 Docker 镜像 + `pip install secretflow`，单机即可跑通联邦学习/PSI demo；EDC 侧只做 HTTP 编排，不引入 Python 进 connector 进程。
- **技术路线全覆盖**：一个框架覆盖联邦学习、多方安全计算（SPU）、隐私求交（PSI）、同态加密（HEU）、可信执行环境（TEE），「可用不可见」叙事完整。
- 社区活跃、中文文档完善、PSI 性能好。

**备选**：FATE（微众银行，联邦学习老牌，FATE-Flow 提供 HTTP API 便于对接，但部署组件多）；Primihub（轻量但生态较小）。

### 2.2 隐私计算加进来后能做什么

- **核心作用：把「传数据」升级为「算数据」**。原始数据不出域，Consumer 拿到的是联合统计、联邦模型或 PSI 求交结果，满足「数据不出域、可用不可见」的合规要求——这正是国内数据要素市场对数据流通的核心诉求。
- **典型场景**：政务跨部门联合分析（数据不出部门）、金融反欺诈联合建模、医疗数据隐私求交、匿踪查询。
- **配合策略约束**：新增 Policy Function（如「仅允许联邦计算，禁止原始数据下载」），把隐私计算能力纳入 EDC 的策略体系。

### 2.3 通过 SPI 怎么接

EDC 0.18 数据平面 SPI（本机 jar 确认，与现有 File 传输同一套接口）：

- `org.eclipse.edc.connector.dataplane.spi.pipeline.DataSourceFactory` / `DataSinkFactory`
- `org.eclipse.edc.connector.dataplane.spi.pipeline.TransferService` / `TransferServiceRegistry`

实现方式：

- 新增 `PrivacyComputingDataPlaneExtension`，实现 `TransferService`（或复用 DataSource/DataSink 工厂模式）：传输请求到达后不搬运原始数据，而是提交隐私计算任务到 SecretFlow（HTTP API），轮询任务状态，返回计算结果引用/凭证；
- 控制平面新增 Policy Function（Policy SPI）：限制「该资产只允许通过隐私计算类型传输」；
- 演示流程：Provider 提供数据 → Consumer 发起「联合统计」传输 → 双方 SecretFlow 节点完成计算 → Consumer 拿到结果，原始数据全程未出域。

### 2.4 里程碑

| 里程碑 | 内容 | 预计工作量 |
| --- | --- | --- |
| P1 | SecretFlow 单机 Docker 部署 + 一个 FL/PSI demo | 0.5-1 人天 |
| P2 | 隐私计算数据平面扩展（HTTP 编排 SecretFlow） | 1-2 人天 |
| P3 | Policy 约束 + 演示（策略只允许联邦计算） | 0.5-1 人天 |

## 三、里程碑汇总

| 阶段 | 内容 | 预计工作量 |
| --- | --- | --- |
| v0.2 | 国产化数据库适配（openGauss / KingbaseES / PolarDB-PG） | 3-5 人天 |
| v0.3-B | 区块链可信存证（FISCO BCOS） | 2-4 人天 |
| v0.3-P | 隐私计算（SecretFlow） | 2-4 人天 |

两条生态方向合计约 4-8 人天，即可对外证明：**连接器不仅能换数据库，还能通过 SPI 挂上区块链存证与隐私计算，形成「数据库国产化 + 可信存证 + 可用不可见」的完整数据空间能力**。

## 四、风险与对策

| 风险 | 对策 |
| --- | --- |
| FISCO BCOS 证书/合约复杂度高 | 复用 eno-chain 已验证的 v3.12.1 部署产物，不重复验证链本身 |
| SecretFlow 是 Python 生态 | EDC 侧只做 HTTP 编排（提交任务/轮询/取结果），不把 Python 运行时引入 connector 进程 |
| 两方隐私计算需要多节点 | 演示用本地多容器模拟多方（每方一个 SecretFlow 容器） |
| 商用引擎客户指定（FATE 等） | 数据平面按 HTTP 编排抽象，换引擎只改适配器 |

## 参考来源

- FISCO BCOS 官方文档（Java SDK / Docker 部署 / 国密支持）：https://fisco-bcos-doc.readthedocs.io/
- eno-chain FISCO 容器化实测结论：`C:\devspace\eno-chain\deploy\fisco\README.md`
- SecretFlow 官方安装文档（Docker / pip）：http://secret-flow.antgroup.com/docs/secretflow/zh_CN/getting_started/installation.html
- FATE 官方文档（FATE-Flow HTTP API / 单机 Docker）：https://fate.readthedocs.io/
