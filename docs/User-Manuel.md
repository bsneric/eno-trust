# eno-trust Connector 用户手册

## 关于本文档

本文档是 eno-trust Connector 的用户手册，涵盖安装部署、功能说明、API使用等内容。随项目开发进展持续更新。

---

## 一、安装部署

### 1.1 项目概述

eno-trust Connector 是基于 **Eclipse EDC (Eclipse Dataspace Connector) 0.17.0** 框架进行二次开发的企业级数据空间连接器。支持多种底层框架适配和全网互通，提供标准化的数据资产注册、策略管理、合约协商和数据传输能力。

组件 | 说明
--- | ---
控制平面 (Control Plane) | 资产管理、策略定义、合约协商、传输流程编排
数据平面 (Data Plane) | 实际数据传输（HTTP Push/Pull、文件传输）
H2 方言层 | 实现 11 个 SQL Store 的 H2 兼容方言，开发测试无需外部数据库
PostgreSQL 持久化 | 生产环境使用的关系型数据库

### 1.2 环境要求

#### 操作系统

| 系统 | 支持情况 |
|------|---------|
| Windows 10/11 | ✅ 已测试 |
| Linux (CentOS 7+, Ubuntu 20.04+) | ✅ 支持 |
| macOS | ✅ 支持 |

#### 软件依赖

| 组件 | 版本要求 | 说明 |
|------|---------|------|
| JDK | 17 或更高 | 推荐 Eclipse Temurin 或 Oracle JDK 17 |
| Gradle | 9.2.1 (wrapper 自带) | 无需预装，项目自带 gradlew |
| Docker | 24+ | 仅 PostgreSQL 模式需要，H2 模式不需要 |
| PostgreSQL | 16 | 仅生产环境需要，开发测试使用 H2 |

#### 数据库支持

**H2 嵌入式文件模式（开发/测试推荐）**

无需安装数据库，启动后自动在 `./data/` 目录生成数据库文件。

```properties
# H2 连接示例
edc.datasource.default.url=jdbc:h2:file:./data/enotrust-provider;MODE=PostgreSQL;AUTO_SERVER=TRUE
edc.datasource.default.user=sa
edc.datasource.default.password=
```

**PostgreSQL 模式（生产推荐）**

```properties
# PostgreSQL 连接示例
edc.datasource.default.url=jdbc:postgresql://localhost:5433/edc_connector
edc.datasource.default.user=edc
edc.datasource.default.password=edc
```

### 1.3 获取项目

```bash
git clone <repository-url>
cd connector
```

### 1.4 项目结构

```
connector/
├── build.gradle.kts                    # Gradle 构建脚本
├── settings.gradle.kts                 # 项目模块配置
├── gradlew / gradlew.bat               # Gradle Wrapper
├── config.properties                    # 通用配置
├── provider-configuration.properties   # Provider 启动配置
├── consumer-configuration.properties   # Consumer 启动配置
├── docker-compose.yml                  # PostgreSQL 容器（可选）
├── api-test/
│   └── edc-api-test.http               # IDEA HTTP Client API 测试文件
├── docs/
│   └── User-Manuel.md                  # 用户手册
├── src/
│   ├── main/java/com/enotrust/
│   │   ├── h2/                         # H2 数据库方言实现（11 个 Store）
│   │   │   ├── asset/                  # 资产索引方言
│   │   │   ├── policy/                 # 策略定义 + 策略监控方言
│   │   │   ├── contractdefinition/     # 合约定义方言
│   │   │   ├── contractnegotiation/    # 合约协商方言
│   │   │   ├── transferprocess/        # 传输流程方言
│   │   │   ├── dpi/                    # 数据平面实例方言
│   │   │   ├── edr/                    # EDR 索引方言
│   │   │   ├── fcc/                    # 联邦目录缓存方言
│   │   │   ├── jti/                    # JTI 验证方言
│   │   │   ├── targetnode/             # 目标节点目录方言
│   │   │   └── translation/            # H2 JSON 翻译器
│   │   ├── health/                     # 健康检查端点
│   │   ├── file/                       # 文件传输扩展
│   │   ├── validation/                 # 资产验证规则
│   │   └── runtime/                    # 运行时扩展
│   ├── main/resources/
│   │   ├── db/
│   │   │   ├── init-h2.sql             # H2 建表脚本（自动执行）
│   │   │   └── init-postgresql.sql     # PostgreSQL 建表脚本（参考）
│   │   └── META-INF/services/          # EDC SPI 注册文件
│   └── test/                           # 测试代码
└── data/                               # H2 数据库文件（运行时自动生成）
```

### 1.5 构建项目

```bash
# 编译打包（含单元测试）
./gradlew build

# 编译（跳过测试）
./gradlew build -x test

# 打包 Uber JAR
./gradlew shadowJar
```

构建成功后在 `build/libs/` 目录生成 `enotrust-connector.jar`。

### 1.6 数据库配置

#### H2 嵌入式模式（默认，推荐开发测试）

无需启动外部数据库，配置文件中已预设：

```properties
# provider-configuration.properties
edc.datasource.default.url=jdbc:h2:file:./data/enotrust-provider;MODE=PostgreSQL;AUTO_SERVER=TRUE
edc.datasource.default.user=sa
edc.datasource.default.password=
edc.datasource.default.pool.connections.max-total=5
edc.sql.schema.autocreate=false
```

`edc.sql.schema.autocreate=false` 禁用 EDC 内置的 PostgreSQL DDL 自动执行。
建表由 `H2DialectExtension` 在启动时自动完成（读取 `src/main/resources/db/init-h2.sql`）。

#### PostgreSQL 模式（生产环境）

启动 PostgreSQL 容器：

```bash
docker compose up -d
```

修改配置文件，将数据源指向 PostgreSQL：

```properties
edc.datasource.default.url=jdbc:postgresql://localhost:5433/edc_connector
edc.datasource.default.user=edc
edc.datasource.default.password=edc
edc.datasource.default.pool.connections.max-total=10
edc.datasource.default.pool.connection.test.on-borrow=true
edc.datasource.default.pool.connection.test.query=SELECT 1
```

> **注意**：PostgreSQL 模式需要先建表。Docker Compose 启动时自动执行 `src/main/resources/db/init-postgresql.sql`，手动部署需手动执行该脚本。

### 1.7 端口说明

连接器使用 5 个 HTTP 上下文端口，各端口职责不同：

| 上下文 | Provider 端口 | Consumer 端口 | 路径 | 用途 |
|--------|-------------|-------------|------|------|
| default | 19191 | 29191 | `/api` | 默认 API（健康检查等） |
| control | 19192 | 29192 | `/control` | 控制 API |
| management | 19193 | 29193 | `/management` | 管理 API（资产/策略/合约 CRUD） |
| protocol | 19194 | 29194 | `/protocol` | DSP 协议（连接器间通信） |
| public | 19291 | 29291 | `/public` | 公共接口（数据平面 Consumer Pull） |

### 1.8 启动连接器

#### 启动 Provider

```bash
# H2 模式（默认，会自动建表）
./gradlew runProvider

# 使用 PostgreSQL 模式（需先启动 Docker 数据库）
# 修改 provider-configuration.properties 配置后运行
./gradlew runProvider -Dedc.fs.config=provider-configuration.properties
```

#### 启动 Consumer

```bash
# H2 模式
./gradlew runConsumer
```

启动成功的日志关键输出：

```
INFO Booting EDC runtime
INFO H2DialectExtension: Registering H2 dialect implementations for all SQL stores.
INFO HTTP listening on port 19191 (default)
INFO HTTP listening on port 19193 (management)
INFO HTTP listening on port 19194 (protocol)
```

### 1.9 验证部署

#### 健康检查

```bash
curl http://localhost:19191/api/health
```

预期响应：

```json
{"status": "UP"}
```

#### 创建资产

```bash
curl -X POST http://localhost:19193/management/v3/assets \
  -H "Content-Type: application/json" \
  -d '{
    "@context": { "@vocab": "https://w3id.org/edc/v0.0.1/ns/" },
    "@id": "test-asset-1",
    "properties": {
      "name": "测试资产",
      "contenttype": "application/json"
    }
  }'
```

预期响应（包含资产 ID 和创建时间戳）：

```json
{
  "@type": "IdResponse",
  "@id": "test-asset-1",
  "createdAt": 1785392952043,
  "@context": [...]
}
```

#### 查询资产

```bash
curl -X POST http://localhost:19193/management/v3/assets \
  -H "Content-Type: application/json" \
  -d '{"@context": {"@vocab": "https://w3id.org/edc/v0.0.1/ns/"}}'
```

### 1.10 IDEA HTTP Client 测试

项目提供 IDEA HTTP Client 测试文件 `api-test/edc-api-test.http`，在 IDEA 中打开可直接发送 API 请求测试完整的 Provider/Consumer 交互流程，包括：

- 资产注册、策略定义、合约定义
- 目录查询、合约协商
- 数据传输（Pull/Push 模式）

使用方式：打开 `api-test/edc-api-test.http`，点击每条请求前的绿色三角按钮运行。

### 1.11 停止连接器

按 `Ctrl+C` 停止运行中的连接器进程。H2 数据库文件自动保存到 `./data/` 目录，重启后数据保留。

### 1.12 IDEA 数据库工具连接 H2

在 IntelliJ IDEA 的 Database 工具窗口中配置：

1. `View` → `Tool Windows` → `Database`
2. `+` → `Data Source` → `H2`
3. 填写连接信息：

| 字段 | 值 |
|------|-----|
| URL | `jdbc:h2:file:C:\devspace\eno-trust\connector\data\enotrust-provider;MODE=PostgreSQL;AUTO_SERVER=TRUE` |
| User | `sa` |
| Password | （留空） |

4. 点击 `Test Connection` 验证

> 必须加 `MODE=PostgreSQL` 参数，否则 H2 默认模式处理 SQL 的方式与 EDC 不一致。
> Provider 需要至少启动过一次，数据库文件存在后才能连接。

### 1.13 常见问题

**Q: 启动报错 "AUTO_SERVER=TRUE && DB_CLOSE_ON_EXIT=FALSE"**

A: 这两个参数不能同时使用。请确保连接 URL 中不包含 `DB_CLOSE_ON_EXIT=FALSE`。

**Q: 启动后创建资产返回 500，日志提示 "Table not found"**

A: 数据库表未初始化。H2 模式下 `H2DialectExtension` 应在启动时自动建表。检查是否误删了 `src/main/resources/db/init-h2.sql`，或配置中 `edc.sql.schema.autocreate` 的值。

**Q: 启动后报 ClassCastException: String cannot be cast to Map**

A: H2 的 `JSON` 列类型通过 JDBC 返回 String，EDC 代码做 `(Map) resultSet.getObject()` 会报错。H2 建表脚本已全部使用 `TEXT` 类型替代 `JSON`，确保在 `init-h2.sql` 中使用 `TEXT`。

**Q: 启动时数据平面模块报 SQL 语法错误**

A: 所有 11 个 SQL Store 模块都已实现 H2 方言，包括 `data-plane-instance-store-sql`。确保 H2 方言注册正确（日志中应看到 `H2DialectExtension: Registering H2 dialect implementations`）。

**Q: 重启后数据库文件还在吗？**

A: H2 文件模式下数据写入 `./data/*.mv.db` 文件，重启后自动保留。如需重置，删除 `./data/` 目录重启即可。

---

*本文档持续更新中。*
