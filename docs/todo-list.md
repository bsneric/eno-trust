# TODO — 待研究问题

> EDC 二次开发中的技术调研和待解决问题清单

## 架构与设计

- [X] 测试资产创建，并写一个博客，使用数据库保存资产
- [X] SeedVault扩展的作用是什么
- [X] 实现一个图形化的资产创建功能
- [X] 实现一个自定义数据源，用h2
- [X] 研究policy并写成博客

## 国产化数据库适配

- [ ] 执行计划见 [domestic-db-plan.md](domestic-db-plan.md)（openGauss / KingbaseES V9 / PolarDB-PG）
- [x] M1 方言 SPI 可插拔化（`edc.sql.dialect` + `-Pedc.config`）
- [x] M2 openGauss 跑通（零方言代码，实测通过）
- [x] M3 KingbaseES V8R6 PG 模式跑通（零方言代码，实测通过）
- [x] M4 PolarDB-PG 跑通（零方言代码，实测通过）
- [ ] M3 KingbaseES V9 跑通
- [ ] M4 PolarDB-PG 跑通
- [ ] M5 方言差异清单 + 演示文档

## 生态扩展（v0.3）

- [ ] 执行计划见 [ecosystem-extension-plan.md](ecosystem-extension-plan.md)（区块链存证 + 隐私计算）
- [x] B1 FISCO BCOS 国密单机链 + EvidenceStore 合约（GM 编译器产物）
- [x] B2 BlockchainEvidenceExtension（事件监听 + SM3 哈希上链）
- [x] B3 Evidence API + 演示（实测通过，含协商/传输事件）
- [ ] B4 传输 COMPLETED 事件验证（需替换 DevTransferProcessApiClient 为真实 signaling 客户端）
- [ ] P1 SecretFlow 单机部署 + FL/PSI demo
- [ ] P2 隐私计算数据平面扩展（HTTP 编排）
- [ ] P3 Policy 约束 + 演示

## 功能覆盖与扩展方向（2026-08-07）

> EDC 0.18 功能面与项目现状的覆盖盘点，详见 [edc-018-upgrade.md](edc-018-upgrade.md)

### 已覆盖（数据空间核心链路 ✅）

- [X] 资产管理（前后端 CRUD）
- [X] 策略管理（自定义约束 participant/location + 目录接口）
- [X] 合约定义
- [X] 目录查询（Consumer 发起协商）
- [X] 合约协商（状态机 + 详情）
- [X] 传输管理（Consumer Pull 打通，EDR 生成 + 拉取）
- [X] 合约协议（发起传输）
- [X] 项目自定义扩展：健康检查 / 资产校验 / 文件传输 / 策略扩展 / Proxy 数据平面 / 自定义 flow controller

### 模块引入未使用（待做 ⚠️）

> 这些 EDC 模块的 SQL 存储已引入 build.gradle，但前端/业务均未使用

- [ ] 联邦目录缓存（federated-catalog-cache-sql）：多连接器目录聚合，"目录的目录"，对全网互通有价值
- [ ] 策略监控（policy-monitor-store-sql）：持续义务执行（如"使用后 30 天删除""必须匿名化"），数据空间差异化能力
- [ ] 目标节点目录（target-node-directory-sql）：数据传输目标节点管理
- [ ] JTI 验证（jti-validation-store-sql）：OAuth2 令牌去重/防重放

### EDC 有但项目未引入/未验证

- [ ] 传输 Push 模式（HttpData-PUSH）验证（目前只验证了 Pull）
- [ ] 文件传输（FileTransferExtension）实际验证
- [ ] 真实 IAM（OAuth2 配置 / DID 去中心化身份），当前用 iam-mock 开发模拟
- [ ] 事件订阅（EventRouter：AssetCreated、协商/传输状态变更），运维可观测性
- [ ] 真实 Vault（生产环境密钥管理），当前用 InMemoryVault + SeedVaultExtension
- [ ] 管理 API 未覆盖端点：DataPlaneInstance 管理、传输挂起/恢复/终止、策略评估预览

### 建议优先级

1. 策略监控（数据空间"可管控数据"的差异化能力）
2. 联邦目录（多连接器互通，契合 BSN 专网产品定位）
3. Push 模式 + 文件传输（补齐传输类型）
4. 真实 IAM（生产化第一步）
5. 事件订阅/审计（运维刚需）

## 国密功能（2026-08-07）

> EDC JWT 用 Nimbus JOSE，签名由 CryptoConverter 按 key.getAlgorithm() 分发（RS/EC/EdDSA），不支持 SM2。BouncyCastle（bcprov 1.84）已引入，SM2/SM3/SM4 算法可用。详见 [gm-crypto-plan.md](gm-crypto-plan.md)（待建）

### 可接入层次

- [ ] 层次1 JWT 签名 SM2（EDR/DSP 信任链，核心）
- [ ] 层次2 密钥管理 SM2（Vault 存 SM2 密钥 + 自定义解析）
- [ ] 层次3 数据加密 SM4（数据平面传输加密）
- [ ] 层次4 TLS 国密（复杂度高，JDK 支持差，最后）

### 最小验证（全部完成 ✅）

- [X] G1 自定义 SM2JwsSigner（BC SM2withSM3，Nimbus JWSSigner）— 单测通过
- [X] G2 自定义 GmJwsSignerProvider（替换 DefaultJwsSignerProvider，PrivateKeyResolver 解析 SM2 私钥）— 单测通过
- [X] G3 Sm2PemParser 验证（BC 能解析 SM2 PEM，后改为 Security.addProvider(BC) 方案——让默认 PemParser 也能解析 SM2 曲线）
- [X] G4 验证端 Sm2TokenValidationService（Nimbus + SM2JwsVerifier 验签）
- [X] G5 GmCryptoExtension 装配（@Provider JwsSignerProvider + TokenValidationService，SeedVaultExtension 存 SM2 密钥对）
- [X] G6 端到端验证通过：协商(FINALIZED) → 传输(STARTED) → EDR JWT(alg:SM2) → 数据拉取(HTTP 200)

> 关键发现：SM2 密钥 getAlgorithm() 返回 ECDSA。CryptoConverter 按算法分发，须自定义签名器。
> PemParser 需 BC provider 才能解析 SM2 曲线（Security.addProvider(BC) 全局注册即可）。
> 验证成功：协商/传输/EDR/数据拉取全链路 SM2 加密，所有 JWT 令牌均使用 SM2 算法。

### 边界需先定

- 互通性：SM2 签名对端能否验证（两端都国密，或仅内部令牌）
- SM2 密钥格式：私钥 PKCS8、公钥 X.509 证书，用 BC 解析
