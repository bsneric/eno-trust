# eno-trust Connector — Eclipse EDC 二次开发

## 项目定位

本项目基于 **Eclipse EDC (Eclipse Dataspace Connector)** 框架进行二次开发，构建企业级数据空间连接器。目标与 BSN 区块链专网能力融合，支持多底层框架适配、全网互通、国密安全等场景。

## 项目当前状态

```
connector/
├── build.gradle.kts              # Gradle 构建脚本（Java 17, EDC 0.17.0 + SQL 持久化）
├── settings.gradle.kts           # rootProject.name = "connector"
├── gradlew / gradlew.bat         # Gradle Wrapper (v9.2.1)
├── gradle/wrapper/               # Wrapper 配置
├── docker-compose.yml            # PostgreSQL 16 容器
├── initdb/                       # 数据库初始化 DDL
│   └── init.sql                  # EDC 7 个存储模块的建表脚本
├── config.properties             # 通用配置（含 PostgreSQL 数据源）
├── provider-configuration.properties  # Provider 配置
├── consumer-configuration.properties  # Consumer 配置
├── src/
│   ├── main/java/                # (空) — 待添加 EDC 扩展代码
│   ├── main/resources/           # (空) — 待添加 SPI 注册文件、配置文件
│   ├── test/java/                # (空) — 待添加测试
│   └── test/resources/           # (空)
└── .gitignore
```

> **当前项目骨架已搭建**，包含 EDC 0.17.0 依赖、PostgreSQL 持久化配置、Provider/Consumer 启动配置。下一步是添加自定义扩展代码。

## EDC 基础架构

### 核心概念

| 概念 | 说明 |
|------|------|
| **Connector** | 数据空间中的基本参与节点，包含控制平面和数据平面 |
| **Control Plane (CP)** | 管理面 — 处理资产注册、策略定义、合约协商、传输流程编排 |
| **Data Plane (DP)** | 数据面 — 实际数据传输（HTTP Push/Pull, 文件等） |
| **Extension** | EDC 的插件机制，所有功能模块均通过 SPI 注册 |
| **Asset** | 数据资产，描述可提供的数据资源 |
| **Policy** | 使用策略 (ODRL 格式)，定义谁可以访问、如何使用 |
| **Contract Definition** | 合约定义 — 将 Asset + Policy 关联起来 |
| **Contract Negotiation** | 合约协商 — Provider 与 Consumer 之间的自动化流程 |
| **Transfer Process** | 传输流程 — 实际数据传输的生命周期管理 |
| **DSP** | Dataspace Protocol — 连接器间通信协议 |
| **EDR** | Endpoint Data Reference — 消费者拉取模式中的令牌机制 |

### 架构层次（插件式扩展）

```
BaseRuntime (main 入口)
  ├── Boot Extensions (SPI 扫描、配置加载、Vault 初始化)
  ├── Core Extensions (事件总线、监控、类型管理器)
  ├── Control Plane Extensions
  │   ├── Asset Management API
  │   ├── Policy Definition API
  │   ├── Contract Negotiation API
  │   ├── Transfer Process API
  │   └── Catalog API
  ├── Data Plane Extensions
  │   ├── Data Plane Framework (DPF)
  │   ├── Data Plane Signaling
  │   └── Data Plane HTTP
  └── Custom Extensions ← 【二次开发的位置】
      ├── 健康检查、事件订阅
      ├── 国密算法集成
      ├── BSN 专网互通适配
      └── 合规监管扩展
```

## 构建配置参考

### 基础 build.gradle.kts 模板

```kotlin
plugins {
    `java-library`
    id("application")
    id("com.gradleup.shadow") version "9.6.0"
}

group = "com.enotrust"
version = "1.0-SNAPSHOT"

repositories {
    mavenCentral()
}

dependencies {
    // EDC 控制平面 BOM
    runtimeOnly("org.eclipse.edc:controlplane-base-bom:0.17.0")

    // Mock IAM (开发阶段)
    runtimeOnly("org.eclipse.edc:iam-mock:0.17.0")

    // EDC SPI 依赖
    implementation("org.eclipse.edc:asset-spi:0.17.0")
    implementation("org.eclipse.edc:web-spi:0.17.0")
    implementation("org.eclipse.edc:core-spi:0.17.0")

    // JAX-RS API (REST Controller)
    implementation("jakarta.ws.rs:jakarta.ws.rs-api:4.0.0")

    // Logback
    runtimeOnly("ch.qos.logback:logback-classic:1.5.12")

    // 数据平面依赖（按需添加）
    implementation("org.eclipse.edc:transfer-data-plane-signaling:0.17.0")
    implementation("org.eclipse.edc:data-plane-core:0.17.0")
    implementation("org.eclipse.edc:data-plane-http:0.17.0")
    implementation("org.eclipse.edc:data-plane-iam:0.17.0")
    implementation("org.eclipse.edc:data-plane-signaling-api:0.17.0")
    implementation("org.eclipse.edc:data-plane-signaling-client:0.17.0")
    implementation("org.eclipse.edc:data-plane-self-registration:0.17.0")

    // EDR 缓存存储
    implementation("org.eclipse.edc:edr-cache-api:0.17.0")
    implementation("org.eclipse.edc:edr-store-core:0.17.0")
    implementation("org.eclipse.edc:edr-store-receiver:0.17.0")

    // 测试
    testImplementation(platform("org.junit:junit-bom:6.0.0"))
    testImplementation("org.junit.jupiter:junit-jupiter")
    testRuntimeOnly("org.junit.platform:junit-platform-launcher")
}

application {
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
}

// Provider/Consumer 启动任务
tasks.register<JavaExec>("runProvider") {
    group = "application"
    description = "启动 EDC 连接器（Provider 配置）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
    jvmArgs = listOf("-Dedc.fs.config=${projectDir}/provider-configuration.properties")
}

tasks.register<JavaExec>("runConsumer") {
    group = "application"
    description = "启动 EDC 连接器（Consumer 配置）"
    classpath = sourceSets["main"].runtimeClasspath
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
    jvmArgs = listOf("-Dedc.fs.config=${projectDir}/consumer-configuration.properties")
}

tasks.shadowJar {
    mergeServiceFiles()
    archiveFileName.set("enotrust-connector.jar")
    duplicatesStrategy = DuplicatesStrategy.INCLUDE
}
```

### 配置文件模板

**config.properties** (通用配置):
```properties
edc.participant.id=eno-connector
edc.dsp.callback.address=http://localhost:39294/protocol
web.http.port=39291
web.http.path=/api
web.http.control.port=39292
web.http.control.path=/control
web.http.management.port=39293
web.http.management.path=/management
web.http.protocol.port=39294
web.http.protocol.path=/protocol
web.http.public.port=39295
web.http.public.path=/public
edc.transfer.proxy.token.signer.privatekey.alias=private-key
edc.transfer.proxy.token.verifier.publickey.alias=public-key
```

**API 端口映射**:

| Context | Port | Path | 用途 |
|---------|------|------|------|
| default | 39291 | /api | 默认 API（健康检查等） |
| control | 39292 | /control | 控制 API |
| management | 39293 | /management | 管理 API（资产/策略/合约 CRUD） |
| protocol | 39294 | /protocol | DSP 协议（连接器间通信） |
| public | 39295 | /public | 公共接口（数据平面 Consumer Pull） |

> Provider 和 Consumer 使用不同端口组：
> - Provider: 19191~19291
> - Consumer: 29191~29291

## 持久化存储 (PostgreSQL)

### 架构说明

项目使用 **PostgreSQL 作为持久化存储**，替代默认的进程内内存存储。所有存储共用一个数据库（edc_connector），各模块使用独立的表：

| 存储模块 | 表名 | 用途 |
|---------|------|------|
| `asset-index-sql` | `edc_asset` | 资产元数据 |
| `policy-definition-store-sql` | `edc_policydefinitions` | 策略定义 |
| `contract-definition-store-sql` | `edc_contract_definitions` | 合约定义 |
| `contract-negotiation-store-sql` | `edc_contract_negotiation` + `edc_contract_agreement` | 合约协商 + 协议 |
| `transfer-process-store-sql` | `edc_transfer_process` + `edc_lease` | 传输流程 + 租约锁 |
| `edr-index-sql` | `edc_edr_entry` | EDR 令牌缓存 |
| `data-plane-instance-store-sql` | `edc_data_plane_instance` | 数据平面实例 |
| `federated-catalog-cache-sql` | `edc_federated_catalog` | 联邦目录缓存 |

### 启动顺序

```bash
# 1. 启动 PostgreSQL（自动执行 init.sql 建表）
docker compose up -d

# 2. 编译项目
./gradlew build

# 3. 启动连接器（任意配置文件中已含 edc.datasource.* 配置）
./gradlew runProvider
```

### 配置文件中的数据源配置

所有配置文件（`config.properties`、`provider-configuration.properties`、`consumer-configuration.properties`）均包含：

```properties
# PostgreSQL 数据源（所有存储共享一个数据库）
edc.datasource.default.url=jdbc:postgresql://localhost:5433/edc_connector
edc.datasource.default.user=edc
edc.datasource.default.password=edc
edc.datasource.default.pool.connections.max-total=10
edc.datasource.default.pool.connection.test.on-borrow=true
edc.datasource.default.pool.connection.test.query=SELECT 1
```

### 验证持久化

```bash
# 创建资产后检查数据库
psql -h localhost -U edc -d edc_connector -c "SELECT asset_id, created_at, properties->>'name' AS name FROM edc_asset;"

# 重启连接器后确认数据保留
./gradlew runConsumer   # 先停掉之前的进程
# 再查询数据库，数据应仍然存在
```

### build.gradle.kts 中 SQL 相关依赖

```kotlin
// SQL 持久化 BOM（引入所有控制平面 SQL 存储）
runtimeOnly("org.eclipse.edc:controlplane-feature-sql-bom:0.17.0")

// 连接池服务
runtimeOnly("org.eclipse.edc:sql-pool-apache-commons:0.17.0")

// PostgreSQL JDBC 驱动
runtimeOnly("org.postgresql:postgresql:42.7.4")
```

### 相关文件

| 文件 | 说明 |
|------|------|
| `docker-compose.yml` | PostgreSQL 16 容器定义 |
| `initdb/init.sql` | DDL 建表脚本（从 EDC JAR 中提取的 schema.sql 合并而成） |

## 扩展开发模式

### 1. 基本扩展结构

每个 EDC 功能模块需创建三个组件：
1. **Extension 类** — 实现 `ServiceExtension`，负责初始化和注册
2. **Controller 类** — JAX-RS REST 控制器（提供 API 时）
3. **SPI 注册文件** — `META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`

### 2. 生命周期钩子

| 方法 | 时机 | 用途 |
|------|------|------|
| `initialize()` | SPI 加载后、依赖注入完成后 | 注册服务、Controller、事件监听 |
| `start()` | 所有 Extension 初始化完成后 | 启动后台任务、连接外部系统 |
| `shutdown()` | 连接器关闭时 | 清理资源 |

### 3. 依赖注入注解

```java
@Inject private WebService webService;           // 注入 Web 服务
@Inject private Vault vault;                     // 注入密钥库
@Inject private EventRouter eventRouter;         // 注入事件路由器
@Inject private Monitor monitor;                 // 注入日志器
@Inject private TypeManager typeManager;         // 注入 JSON 类型管理器
@Inject private DataPlaneAuthorizationService authorizationService; // 数据面授权
@Setting(key = "...", description = "...")       // 配置注入
@Configuration                                    // 配置组注入
```

### 4. 完整示例：健康检查扩展

**文件结构:**
```
src/main/java/com/enotrust/health/
├── HealthEndpointExtension.java
└── HealthApiController.java
src/main/resources/META-INF/services/
└── org.eclipse.edc.spi.system.ServiceExtension
```

**HealthEndpointExtension.java:**
```java
package com.enotrust.health;

import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;
import org.eclipse.edc.web.spi.WebService;

public class HealthEndpointExtension implements ServiceExtension {
    @Inject
    private WebService webService;

    @Override
    public void initialize(ServiceExtensionContext context) {
        webService.registerResource(new HealthApiController(context.getMonitor()));
    }
}
```

**HealthApiController.java:**
```java
package com.enotrust.health;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;
import org.eclipse.edc.spi.monitor.Monitor;

@Path("/health")
public class HealthApiController {
    private final Monitor monitor;

    public HealthApiController(Monitor monitor) {
        this.monitor = monitor;
    }

    @GET
    @Produces(MediaType.APPLICATION_JSON)
    public Response checkHealth() {
        monitor.info("Health check requested");
        return Response.ok("{\"status\": \"UP\"}").build();
    }
}
```

**SPI 注册文件 (META-INF/services/org.eclipse.edc.spi.system.ServiceExtension):**
```
com.enotrust.health.HealthEndpointExtension
```

### 5. 扩展：事件订阅

```java
package com.enotrust.extension;

import org.eclipse.edc.connector.controlplane.asset.spi.event.AssetCreated;
import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.event.EventRouter;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

public class EventSubscriberExtension implements ServiceExtension {
    @Inject
    private EventRouter eventRouter;

    @Override
    public void initialize(ServiceExtensionContext context) {
        eventRouter.register(AssetCreated.class, 
            new AssetCreatedSubscriber(context.getMonitor()));
    }
}
```

### 6. 扩展：Vault 密钥注入

```java
package com.enotrust.runtime;

import org.eclipse.edc.runtime.metamodel.annotation.Inject;
import org.eclipse.edc.spi.security.Vault;
import org.eclipse.edc.spi.system.ServiceExtension;
import org.eclipse.edc.spi.system.ServiceExtensionContext;

public class SeedVaultExtension implements ServiceExtension {
    @Inject
    private Vault vault;

    @Override
    public void initialize(ServiceExtensionContext context) {
        vault.storeSecret("public-key", "-----BEGIN CERTIFICATE-----\n...");
        vault.storeSecret("private-key", "-----BEGIN PRIVATE KEY-----\n...");
    }
}
```

## 推荐模块结构

随着项目增长，建议按功能拆分模块：

```
connector/
├── build.gradle.kts                    # 根构建文件
├── settings.gradle.kts                 # 模块声明
├── extensions/
│   ├── asset-management/               # 资产管理扩展
│   ├── policy-management/              # 策略管理扩展
│   ├── contract-management/            # 合约管理扩展
│   ├── transfer-management/            # 传输管理扩展
│   ├── data-plane/                     # 数据平面扩展
│   ├── bsn-adapter/                    # BSN 专网适配层
│   ├── gm-crypto/                      # 国密算法集成
│   └── compliance/                     # 合规监管扩展
├── launchers/
│   ├── eno-provider/                   # Provider 启动器
│   └── eno-consumer/                   # Consumer 启动器
└── resources/
    ├── api-requests/                   # HTTP API 请求示例
    └── config/                         # 配置文件
```

每个子模块的 `build.gradle.kts`:
```kotlin
plugins { `java-library` }

dependencies {
    implementation("org.eclipse.edc:core-spi:0.17.0")
    implementation("org.eclipse.edc:web-spi:0.17.0")
    // 模块特定依赖
}
```

## 标准数据流程

### Provider Push 模式（提供者主动推送）

```
1. Provider 注册 Asset → POST /management/v3/assets
2. Provider 创建 Policy → POST /management/v3/policydefinitions  
3. Provider 创建 Contract Definition → POST /management/v3/contractdefinitions
4. Consumer 查询目录 → POST /management/v3/catalog/request
5. Consumer 协商合约 → POST /management/v3/contractnegotiations
6. Consumer 发起传输 → POST /management/v3/transferprocesses
7. Provider 推送数据 → 数据传输完成
```

### Consumer Pull 模式（消费者主动拉取）

```
1-5. 同上（Asset → Policy → Contract Definition → Catalog → Negotiation）
6. Consumer 发起传输 (transferType = "HttpData-PULL")
7. Consumer 获取 EDR (Endpoint Data Reference)
8. Consumer 使用 EDR 令牌请求数据 → Provider Public API
9. Provider 验证令牌 → 返回数据
```

## 参考资源

### 本机 EDC 参考项目

| 项目 | 路径 | 用途 |
|------|------|------|
| MyConnector | `C:\devspace\EDC-Research\MyConnector\` | 完整可运行的 EDC 0.17.0 连接器，含 Provider/Consumer 配置和自定义扩展 |
| EDC Samples | `C:\devspace\EDC-Research\Samples\` | 官方示例（basic/transfer/policy/federated-catalog） |
| EDC 中文文档 | `C:\Users\Eric\edc-docs\` | 数据空间概念、数据平面架构、身份中心等中文翻译文档 |

### EDC 文档检索指南

开发时遇到问题优先参考：
1. `C:\devspace\EDC-Research\Samples\` — 官方示例（最权威的用法参考）
2. `C:\devspace\EDC-Research\MyConnector\docs\` — 中文实战指南
3. `C:\devspace\EDC-Research\MyConnector\` — 自定义扩展代码（直接复用模式）
4. [Eclipse EDC GitHub](https://github.com/eclipse-edc/Connector)

### API 请求模板位置

MyConnector 项目 `src/main/resources/` 下有完整的 JSON 请求模板：
- `create-asset.json` / `create-policy.json` / `create-contract-definition.json`
- `fetch-catalog.json` / `negotiate-contract.json` / `start-transfer.json`

## 开发注意事项

1. **EDC 版本锁定**：当前使用 0.17.0，升级需同步检查所有依赖版本兼容性
2. **SPI 注册文件**：每个 Extension 必须注册到 `META-INF/services/org.eclipse.edc.spi.system.ServiceExtension`
3. **Shadow JAR 打包**：必须配置 `mergeServiceFiles()`，否则 SPI 文件被覆盖导致扩展不加载
4. **UTF-8 编码**：编译选项需指定 UTF-8，防止 Windows 环境下中文注释报错
5. **Provider/Consumer 配置**：使用不同端口组以避免冲突
6. **国密集成**：需在 SM2/SM3/SM4 算法层面适配 EDC 的 Vault 和签名接口
7. **BSN 互通**：需实现 BSN 专网的网络层适配，与 EDC 的 DSP 协议对接
