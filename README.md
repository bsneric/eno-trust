# eno-trust Connector

> 面向中国数据要素市场的 [Eclipse EDC](https://github.com/eclipse-edc)（Eclipse Dataspace Connector）二次开发连接器：在开源 EDC 之上补齐国产化数据库、国密算法、区块链可信存证等中国场景能力。

![EDC](https://img.shields.io/badge/Eclipse%20EDC-0.18.0-blue)
![Java](https://img.shields.io/badge/Java-17%2B-orange)
![License](https://img.shields.io/badge/License-Apache%202.0-green)
![CI](https://github.com/your-org/eno-trust-connector/workflows/CI/badge.svg)

---

## 项目简介

Eclipse Dataspace Connector 是 Eclipse 基金会旗下主流的开源数据空间连接器，但默认只支持 PostgreSQL，对中国开发者并不友好。本项目在保留 EDC 完整能力（资产注册、策略、合约协商、数据传输）的基础上，补齐中国场景能力：

- **国产化数据库适配**：openGauss / KingbaseES / PolarDB-PG 等 PG 系国产库，零方言代码直接接入；
- **全链路国密（SM2/SM3/SM4）**：签名、证书、密钥体系国密化；
- **区块链可信存证**：将合约协商与传输生命周期事件（SM3 摘要 + 元数据）写入 FISCO BCOS 国密链，提供可查询、可验证的链上证据；
- **管理界面**：Vite + Vue 3 的可视化管理 UI。

## 核心特性

| 特性 | 说明 |
| --- | --- |
| 数据库适配 | H2（开箱即用）/ PostgreSQL（生产）；openGauss、KingbaseES、PolarDB-PG 零方言代码接入（方言 SPI：`edc.sql.dialect`） |
| 国密算法 | SM2/SM3/SM4 证书、签名与密钥体系（BouncyCastle） |
| 区块链可信存证 | FISCO BCOS 国密链：`TRANSFER_*` / `CONTRACT_*` 生命周期事件上链，Evidence API 查询/验证 |
| 管理界面 | 资产、策略、合约定义、协商、传输全生命周期可视化（Vue 3 + Vite） |
| 扩展机制 | 全部能力通过 EDC 标准 SPI 扩展实现，可插拔 |

## 架构

```mermaid
flowchart LR
    UI[管理界面<br/>Vite + Vue 3] --> CP[控制平面 Control Plane]
    CP --> DB[(SQL Store<br/>H2 / PostgreSQL / 国产库)]
    CP --> DP[数据平面 Data Plane]
    DP --> FILE[File / HTTP 传输]
    CP --> BC[区块链可信存证<br/>FISCO BCOS 国密链]
    EXT[自定义扩展<br/>国密 / 策略 / 校验 / 文件传输] --> CP
```

## 快速开始

### 后端（H2 模式，无外部依赖，约 5 分钟）

环境要求：JDK 17+、Node.js 18+（仅管理界面需要）。

```bash
# 终端 1：启动 Provider（管理 API 端口 19193）
./gradlew runProvider

# 终端 2：启动 Consumer（管理 API 端口 29193）
./gradlew runConsumer
```

健康检查：`curl http://localhost:19191/api/health`

> H2 模式需在配置中设置 `edc.sql.dialect=h2`（见各配置文件示例）。

### 管理界面

```bash
cd ui
npm install
npm run dev
```

Vite 已配置代理：`/api/provider` → `localhost:19193`（Provider Management API）、`/api/consumer` → `localhost:29193`（Consumer Management API）。

### PostgreSQL 模式

```bash
docker compose up -d
# 使用 provider-configuration.properties（默认指向 localhost:5433/edc_provider）
```

### 国产化数据库与区块链

见 [文档索引](#文档) 中的适配计划与集成笔记。

## 目录结构

```text
connector/
├── src/main/java/com/enotrust/
│   ├── blockchain/     # 区块链可信存证（EvidenceService SPI + FISCO 实现 + 查询 API）
│   ├── database/       # 数据库方言 SPI（h2 / opengauss / kingbase / polardb 子包）
│   ├── gm/             # 国密算法（SM2 签名/验签、SM3、国密令牌校验）
│   ├── file/           # File 数据源/数据目标（文件传输）
│   ├── policy/         # 自定义策略约束（区域、参与者、时间窗口等）
│   ├── proxy/          # Proxy 数据平面
│   ├── runtime/        # 开发辅助（SeedVault、Dev API）
│   ├── health/         # 健康检查 API
│   └── validation/     # 资产校验规则
├── ui/                 # 管理界面（Vite + Vue 3）
├── scripts/fisco/      # FISCO 国密链工具（合约源码、SDK 证书生成）
├── docs/               # 设计与开发文档
├── api-test/           # Management API 测试用例（HTTP 文件）
└── docker-compose*.yml # 数据库与链的本地部署编排
```

## 文档

| 文档 | 内容 |
| --- | --- |
| [国产化数据库适配计划](docs/domestic-db-plan.md) | 数据库选型、方言 SPI、三库实测结论 |
| [生态扩展适配计划](docs/ecosystem-extension-plan.md) | 区块链可信存证 + 隐私计算路线 |
| [区块链可信存证集成笔记](docs/blockchain-evidence-integration.md) | FISCO 国密链集成设计、实测、踩坑记录 |
| [用户手册](docs/User-Manuel.md) | 管理与操作说明 |

## 测试

```bash
./gradlew test
```

## 安全说明

- 仓库内配置中的密码均为**本地开发默认值**，仅用于开箱即用演示；生产环境必须通过环境变量或外部配置覆盖；
- 开发用密钥在启动时随机生成（重启失效）或通过配置注入，生产请使用外部 Vault；
- 详细说明见 [SECURITY.md](SECURITY.md)。

## License

[Apache License 2.0](LICENSE)

Copyright (c) 2026 刘国栋
