# FISCO 国密链可信存证集成：设计开发笔记

> 本文档记录 eno-trust Connector 区块链可信存证能力（v0.3-B）的完整设计与开发过程，供后续回顾、维护与扩展参考。
> 状态：已实现并全流程实测通过（2026-08-08）。

## 一、背景与目标

数据空间（Dataspace）中，连接器之间通过 DSP 协议完成目录发现、合约协商与数据交换。这些过程发生在两个或多个互不信任的机构之间，缺乏**可被第三方验证的共享证据**。本项目在 EDC 连接器上增加区块链可信存证能力：

1. 将数据交换的关键生命周期事件（合约达成、传输执行等）以 **SM3 摘要 + 元数据** 的形式写入 FISCO BCOS 国密联盟链；
2. 提供查询/验证 API，任何一方都能按哈希回溯「谁、何时、按什么协议、交换了什么数据」；
3. 全链路国密（SM2/SM3），与 EDC 侧国密改造（Claude 并行进行）构成完整信创叙事。

**设计原则**：只提供必要功能（存证适配层），链能力由 BSN/外部链提供；通过 SPI 抽象保留换链能力（后续可接 BSN 链、长安链）。

## 二、总体架构

```text
┌───────────────────────────── eno-trust Connector（控制平面） ─────────────────────────────┐
│                                                                                              │
│  TransferProcessObservable ──┐                                                              │
│                               ├──► BlockchainEvidenceExtension                               │
│  ContractNegotiationObservable┘        │  监听生命周期事件                                    │
│                                        ▼                                                     │
│                          EvidenceRecord（eventType + subjectId + 时间戳 + 详情 JSON）         │
│                                        │  SM3 摘要 = 上链哈希                                 │
│                                        ▼                                                     │
│                          EvidenceService（SPI）──► FiscoEvidenceService（FISCO Java SDK 3.8） │
│                                        │                    │ Channel（SM SSL，端口 8545/18745）│
│                          EvidenceApiController             ▼                                 │
│                          /api/evidence/*            FISCO BCOS 国密链（group0，chain 20）      │
└─────────────────────────────────────────────────────┴───────────────────────────────────────┘
                                                     EvidenceStore 合约（GM 编译器产物）
```

关键分层：

| 层 | 组件 | 职责 |
| --- | --- | --- |
| 事件层 | `TransferProcessListener` / `ContractNegotiationListener` | 监听 EDC 生命周期事件 |
| 证据模型 | `EvidenceRecord` | 确定性 JSON 元数据 + SM3 哈希 |
| 服务抽象 | `EvidenceService`（SPI） | 存证/查询/验证接口，屏蔽链差异 |
| 链实现 | `FiscoEvidenceService` | FISCO SDK：Channel 连接、SM2 账户、合约调用 |
| 查询 API | `EvidenceApiController` | `/api/evidence/{hash}`、`/exists`、`/count` |
| 链上 | `EvidenceStore.sol`（GM 编译） | `store` / `getEvidence` / `existsEvidence` / `count` |

## 三、核心设计决策

### 3.1 为什么选 FISCO BCOS 国密版

- **全链路国密**：EDC 侧国密（SM2 TLS/JWT）与链侧国密（SM2 交易签名、SM3 哈希、SM 落盘）配套，审计链密码学基础一致；
- **复用验证资产**：eno-chain 已实测 FISCO v3.12.1 国密模式（证书、合约、双模式切换），风险已排除；
- **与 BSN 生态同源**：BSN 支持 FISCO BCOS 底层，符合项目长期目标。

### 3.2 只做「必要功能」

连接器只做「存证适配层」（事件监听 + 哈希 + 合约调用 + 查询 API），不做节点管理、多链、浏览器等完整链服务——那些是 BSN 平台的职责。`EvidenceService` SPI 是扩展边界：换链只换实现类。

### 3.3 证据哈希 = SM3(确定性元数据 JSON)

```text
hash = SM3(metaJson)
metaJson = {"eventType":"TRANSFER_STARTED","subjectId":"...","counterPartyId":"...","timestamp":...,
            "details":{assetId, contractId, type, ...}}
```

- 哈希与链上存储内容一一对应，查询时可直接重算验证；
- 时间戳取毫秒，保证事件唯一性；
- 使用 BouncyCastle `SM3Digest`，与链侧 SM3 一致。

### 3.4 合约必须用 FISCO GM 编译器

**这是本次集成最大的坑（详见踩坑记录）**：国密链上 SDK 用 SM3 计算方法选择器，普通 solc（keccak）编译的合约选择器不匹配，调用全部 revert。必须用 `solc-gm`（或 `soljson-gm.js`）编译，产物在 `src/main/resources/fisco/sm/`。

## 四、代码结构

```text
src/main/java/com/enotrust/blockchain/
├── BlockchainEvidenceExtension.java        # 扩展入口：配置驱动、注册服务/API/监听器
├── evidence/
│   ├── Sm3.java                            # SM3 摘要工具
│   ├── EvidenceRecord.java                 # 证据模型 + 确定性 JSON + 哈希
│   ├── EvidenceResult.java                 # 链上查询结果（hash/meta/submitter/block/tx）
│   ├── EvidenceService.java                # 存证 SPI
│   └── EvidenceApiController.java          # JAX-RS 查询 API
└── fisco/
    ├── FiscoEvidenceService.java           # FISCO SDK 实现（Channel + SM SSL + 合约调用）
    └── EvidenceContractDeployer.java       # 部署/冒烟工具（Gradle 任务）

scripts/fisco/
├── EvidenceStore.sol                       # 存证合约源码
└── GenSdkCerts.java                        # 补签 sm_ensdk 加密证书（SM2 + keyAgreement EKU）

src/main/resources/fisco/
├── EvidenceStore.abi / .bin                # 普通 solc 产物（非国密链备用）
└── sm/EvidenceStore.abi / .bin             # GM solc 产物（国密链实际使用）
```

## 五、配置项

| 配置 | 默认 | 说明 |
| --- | --- | --- |
| `edc.blockchain.evidence.enabled` | false | 开关 |
| `edc.blockchain.evidence.channel-endpoint` | 127.0.0.1:20200 | SDK Channel 地址（国密链为节点 `[rpc].listen_port` 映射） |
| `edc.blockchain.evidence.cert-path` | .fisco/chain20/conf | SDK 证书目录（sm_ca/sm_sdk/sm_ensdk） |
| `edc.blockchain.evidence.group-id` | group0 | 链组 |
| `edc.blockchain.evidence.chain-id` | 1 | 与创世配置一致（本演示链为 20220） |
| `edc.blockchain.evidence.contract-address` | 无 | EvidenceStore 合约地址（先部署） |

事件锚定规则：合约协商 `agreed` / `terminated` → `CONTRACT_AGREED` / `CONTRACT_TERMINATED`；传输 `started` / `completed` / `terminated` → `TRANSFER_STARTED` / `TRANSFER_COMPLETED` / `TRANSFER_TERMINATED`。

## 六、部署与复现指南

### 6.1 建链（国密）

演示链由 eno-chain 后端建链 API 创建（`POST /api/chains`，`cryptoMode=SM`，1 节点），返回端口：本演示链 20：jsonrpc 18745、channel 20400（实际 Channel 走 18745）、p2p 30500、web3 28745。

### 6.2 准备 SDK 证书

从节点容器拷贝到 `.fisco/chain20/conf/`：`sm_ca.crt`、`sm_ca.key`、`sm_ca.subject`、`sm_sdk.crt`、`sm_sdk.key`。SM 模式 SDK 还需要**加密证书**（eno-chain 未生成）：

```bash
cd scripts/fisco
javac -cp <bcprov.jar>;<bcpkix.jar>;<bcutil.jar> GenSdkCerts.java
java -cp .;<bcprov.jar>;<bcpkix.jar>;<bcutil.jar> GenSdkCerts ../../.fisco/chain20/conf
```

### 6.3 编译合约（GM 编译器）

```bash
# 下载 FISCO 官方 GM solc（0.8.11）：https://github.com/FISCO-BCOS/solidity/releases/download/v0.8.11/solc-win-gm.tar.gz
solc-gm --optimize --evm-version istanbul --bin --abi -o src/main/resources/fisco/sm scripts/fisco/EvidenceStore.sol
```

### 6.4 部署合约

```bash
./gradlew deployEvidenceContract -Pfisco.config=provider-configuration-fisco.properties
# 输出 CONTRACT_ADDRESS，填入配置的 edc.blockchain.evidence.contract-address
# 冒烟测试：./gradlew deployEvidenceContract -Pfisco.config=... --args="<配置> smoke"
```

### 6.5 启动与验证

```bash
./gradlew runProvider -Pedc.config=provider-configuration-fisco.properties
./gradlew runConsumer -Pedc.config=consumer-configuration-fisco.properties
# 完整流程（见 api-test/edc-api-test.http）：资产 → 策略 → 合约定义 → 目录 → 协商 → 传输
# 验证：
curl http://localhost:19191/api/evidence/count
curl http://localhost:19191/api/evidence/{hash}
```

## 七、实测结果（2026-08-08）

| 验证项 | 结果 |
| --- | --- |
| 合约部署 | ✅ 区块 9，地址 `0x435407f2be59a102edc42077027b92093349d4c7` |
| 合约冒烟（store/exists/get/count） | ✅ 全部 code=0 |
| 合约协商 FINALIZED | ✅ 双方各锚定 `CONTRACT_AGREED`（count=3） |
| 传输到达 STARTED（EDR 签发） | ✅ 双方各锚定 `TRANSFER_STARTED`（count=9，区块 17） |
| 传输 TERMINATED | ✅ 锚定 `TRANSFER_TERMINATED` |
| EDR 数据拉取 | ✅ GET public 端点 200，5645 字节 |
| Evidence API | ✅ 按哈希查询返回完整证据（meta/submitter/blockNumber），exists=True |

示例证据（TRANSFER_STARTED，Provider 侧）：

```json
{"eventType":"TRANSFER_STARTED","subjectId":"5541e076-...","counterPartyId":"http://localhost:29694/protocol/2025-1",
 "timestamp":1786180141701,"details":{"assetId":"fisco-asset-t","contractId":"73ff29da-...","type":"PROVIDER"}}
```

## 八、踩坑记录（维护必读）

### 8.1 国密链合约选择器（最重要）

**现象**：合约部署成功，但所有调用（含只读视图调用）返回 `code=16 Revert instruction`。
**根因**：FISCO 国密链 EVM 将 KECCAK256 替换为 SM3；SDK 在 SM 链上用 SM3 计算方法选择器，而普通 solc 编译的合约内嵌 keccak 选择器，二者不匹配。
**解决**：使用 FISCO 官方 GM 编译器（`solc-gm` / `soljson-gm.js`）编译，`--evm-version istanbul`（禁 PUSH0）。

### 8.2 SDK Channel 端口

**现象**：连接 `127.0.0.1:20400`（eno-chain 模型 channelPort 映射）握手失败。
**根因**：FISCO v3 节点 Channel 端口就是 `[rpc].listen_port`（容器内 8545，宿主映射 18745）；20400→20200 是空端口。
**解决**：`edc.blockchain.evidence.channel-endpoint=127.0.0.1:18745`。

### 8.3 SM 模式 SDK 加密证书

**现象**：SDK 初始化报 `File not found: sm_ensdk.crt`。
**根因**：SM 模式 Channel 双证书（认证 + 加密），SDK 需要 `sm_ensdk.crt/key`，eno-chain 只生成了 `sm_sdk`。
**解决**：`GenSdkCerts.java` 用 SM2 + keyAgreement EKU、由 sm_ca 签发补签。

### 8.4 连接器自身存储用 PostgreSQL

**现象**：H2 模式下目录查询 500（`Criterion` JSON 反序列化失败）。
**根因**：H2 方言在合约定义 assets_selector JSON 读取路径的存量 bug（与区块链无关）。
**解决**：FISCO 演示配置使用本机 postgres 实例独立库（`edc_fisco` / `edc_fisco_consumer`）。

### 8.5 传输停在 STARTED（已知限制）

**现象**：Pull 传输到达 STARTED、EDR 签发、数据可拉取，但不进入 COMPLETED。
**根因**：开发态 `DevTransferProcessApiClient` 是空操作桩，数据平面完成信号不回传控制平面（代码注释已注明生产需替换为完整 signaling 客户端）；`CustomPullFlowController` 为绕开 0.18 signaling 缺陷而绕过该路径。
**影响**：`TRANSFER_COMPLETED` 事件在当前开发架构下不触发；`TRANSFER_STARTED` / `TRANSFER_TERMINATED` 已实测。生产接入完整 signaling 后 `completed` 监听器即生效。

## 九、后续扩展点

1. 换链：实现新的 `EvidenceService`（如 BSN 链），复用证据模型与 API；
2. 传输完成：替换 `DevTransferProcessApiClient` 为真实 signaling 客户端，验证 `TRANSFER_COMPLETED`；
3. 证据详情页：把 `/api/evidence/{hash}` 接入管理 UI；
4. 密钥管理：当前使用 SDK 随机 SM2 账户，生产应使用托管密钥/HSM；
5. 批量/压缩存证：高频事件可先聚合再上链，降低链上开销。
