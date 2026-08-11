# EDC 数据资产创建：从一张"身份证"到完整的数据共享

## 一、场景引入：银行的数据之困

想象这样一个场景：**某银行**积累了大量的企业信用评估数据，其中包括企业工商信息、纳税记录、供应链交易流水等。一家**金融科技公司**想接入这些数据，用于完善自身的风控模型。

传统做法是什么？开发一个 API 接口，写一份对接文档，把 API Key 发给对方。然后就没有然后了。没有访问控制、没有使用审计、没有合约约束，数据一旦出去就完全失控。

银行说："数据可以给，但我们得签一份正式的**数据使用协议**，约束对方只能用在自己的风控模型里，不能转售给第三方，而且每笔调用都要有记录。"

这就引出了 EDC（Eclipse Dataspace Connector）要解决的核心问题：**如何在保护数据主权的前提下，实现可控的数据共享？**

而一切的起点，就是**数据资产（Asset）** 的创建。

---

## 二、什么是 Asset？为什么需要它？

在 EDC 中，**Asset（数据资产）** 是对一份可共享数据资源的**元数据描述**。它不像数据库那样存储实际数据行，而是记录了三类信息：

| 维度 | 内容 | 举例 |
|------|------|------|
| **身份标识** | 资产的唯一 ID | `bank-credit-score-v1` |
| **业务属性** | 名称、描述、类型等元数据 | 名称="企业信用评分", content-type=application/json |
| **物理地址** | 数据实际在哪里 | baseUrl=https://内部API/credit/score |

为什么要抽象出 Asset 这一层？用商场购物来类比：

- **货架上的商品 = Asset**，你知道这是什么、多少钱、在哪里拿
- **收银台结账 = Policy**，检查你有没有付钱、有没有会员折扣
- **购物小票 = Contract Agreement**，证明你合法拥有了这件商品
- **把商品带回家 = Transfer**，实际数据传输

没有 Asset，商场就不知道卖什么。没有 Asset，EDC 就不知道你有什么数据可以共享。**Asset 是整个数据共享流程的数据基础**。策略定义管"谁能看"，合约管"签了什么协议"，传输管"数据怎么给"，所有的前提都是 Asset 必须先存在。

---

## 三、创建后的 Asset 保存在哪里？

Asset 创建后，需要存储在某个地方供后续查询使用。EDC 提供了**多种存储后端**，可以灵活切换：

| 存储方式 | 实现类 | 适用场景 | 特点 |
|----------|--------|----------|------|
| **内存（InMemory）** | `InMemoryAssetIndex` | 开发测试、快速验证 | 进程重启即丢失，无需任何配置 |
| **关系数据库（SQL）** | `SqlAssetIndex` | 生产环境 | 数据持久化，重启不丢，支持事务 |
| **自定义实现** | 实现 `AssetIndex` SPI | 对接已有存储系统 | 写入自己的数据库或缓存 |

EDC 这里设计得比较巧妙。**`AssetIndex` 是一个 SPI 接口**，所有存储实现都遵循相同的契约，上层 API 层完全不感知底层存储是内存还是数据库。切换存储方式只需要增减依赖和配置，**一行代码都不需要改**。

---

## 四、默认的内存存储：开箱即用

启动一个最简的 EDC 连接器（仅引入 `controlplane-base-bom`），不添加任何额外存储依赖，EDC 会自动装配 `InMemoryAssetIndex`。**所有的资产数据保存在 JVM 堆内存中**。

### 4.1 背后的 SPI 接口

AssetIndex 的 SPI 定义大致如下（简化版）：

```java
// EDC 核心 SPI，所有存储实现都必须实现这个接口
public interface AssetIndex {
    void create(Asset asset);
    Asset findById(String assetId);
    Stream<Asset> query(QuerySpec query);
    void delete(String assetId);
}
```

而 EDC 默认装配的 `InMemoryAssetIndex`，本质上就是一个线程安全的 `ConcurrentHashMap`：

```java
// 简化后的 InMemoryAssetIndex
public class InMemoryAssetIndex implements AssetIndex {
    private final Map<String, Asset> cache = new ConcurrentHashMap<>();

    @Override
    public void create(Asset asset) {
        cache.put(asset.getId(), asset);
    }

    @Override
    public Asset findById(String assetId) {
        return cache.get(assetId);
    }

    @Override
    public Stream<Asset> query(QuerySpec query) {
        return cache.values().stream()
                .filter(query.toPredicate())
                .skip(query.offset())
                .limit(query.limit());
    }

    @Override
    public void delete(String assetId) {
        cache.remove(assetId);
    }
}
```

### 4.2 发送请求创建资产

不管底层用什么存储，发起请求的方式**完全一样**：

```bash
curl -X POST http://localhost:19193/management/v3/assets \
  -H 'content-type: application/json' \
  -d '{
    "@context": { "@vocab": "https://w3id.org/edc/v0.0.1/ns/" },
    "@id": "bank-credit-score-v1",
    "properties": {
      "name": "企业信用评分数据",
      "description": "包含企业工商信息、纳税记录的综合信用评分",
      "contenttype": "application/json"
    },
    "dataAddress": {
      "type": "HttpData",
      "baseUrl": "https://内部API/v1/credit/score",
      "proxyPath": "true"
    }
  }'
```

成功响应：

```json
{ "@type": "IdResponse", "@id": "bank-credit-score-v1", "createdAt": 1784880193891 }
```

> 但这里有个问题：**重启连接器后，这个资产就不见了**。所有数据都保存在内存中的 `ConcurrentHashMap` 里，进程一结束就全部丢失。生产环境显然不能接受这种情况。

---

## 五、生产环境：用数据库永久保存

### 5.1 架构原理

EDC 的 SQL 持久化通过插件替换来实现：

```
控制平面启动
  ├─ 扫描 classpath 上的存储实现
  ├─ 如果找到 SqlAssetIndex（有 SQL 依赖），使用 SQL 版本
  └─ 如果没找到（无 SQL 依赖），回退到 InMemoryAssetIndex
```

这符合 EDC 的扩展优先理念：核心框架不绑定任何存储实现，所有功能通过插件加载。你只需要把 SQL 存储的 JAR 放到 classpath 上，EDC 就会自动用 `SqlAssetIndex` 替换掉 `InMemoryAssetIndex`。

### 5.2 项目搭建

下面从零开始搭建一个支持数据库持久化的 EDC 连接器项目。

#### 步骤 1：创建 build.gradle.kts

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
    // 核心依赖
    // 控制平面 BOM：引入所有控制平面组件
    runtimeOnly("org.eclipse.edc:controlplane-base-bom:0.17.0")

    // Mock IAM（开发阶段使用）
    runtimeOnly("org.eclipse.edc:iam-mock:0.17.0")

    // SQL 持久化（关键！这就是从内存切换到数据库的开关）
    // SQL BOM：引入所有控制平面的 SQL 存储模块
    runtimeOnly("org.eclipse.edc:controlplane-feature-sql-bom:0.17.0")
    // 连接池服务
    runtimeOnly("org.eclipse.edc:sql-pool-apache-commons:0.17.0")
    // PostgreSQL JDBC 驱动
    runtimeOnly("org.postgresql:postgresql:42.7.4")

    // 编写自定义扩展所需
    implementation("org.eclipse.edc:web-spi:0.17.0")
    implementation("jakarta.ws.rs:jakarta.ws.rs-api:4.0.0")
}

application {
    mainClass.set("org.eclipse.edc.boot.system.runtime.BaseRuntime")
}
```

`controlplane-feature-sql-bom` 这一行就是"开关"。它引入了 `asset-index-sql`、`policy-definition-store-sql`、`contract-definition-store-sql` 等所有 SQL 存储模块。每个模块都自带 SPI 注册文件，EDC 在启动时自动发现并装配。

#### 步骤 2：配置数据源

在 `config.properties` 中配置 PostgreSQL 连接：

```properties
edc.participant.id=eno-connector
edc.dsp.callback.address=http://localhost:39294/protocol
web.http.port=39291
web.http.management.port=39293
web.http.management.path=/management
web.http.protocol.port=39294
web.http.protocol.path=/protocol

# PostgreSQL 数据源
edc.datasource.default.url=jdbc:postgresql://localhost:5433/edc_connector
edc.datasource.default.user=edc
edc.datasource.default.password=edc
edc.datasource.default.pool.connections.max-total=10
```

#### 步骤 3：数据库表初始化

Asset 数据存储在 `edc_asset` 表中，DDL 如下：

```sql
CREATE TABLE IF NOT EXISTS edc_asset (
    asset_id                VARCHAR PRIMARY KEY,
    created_at              BIGINT  NOT NULL,
    properties              JSON    DEFAULT '{}',
    private_properties      JSON    DEFAULT '{}',
    data_address            JSON    DEFAULT '{}',
    participant_context_id  VARCHAR NOT NULL,
    dataplane_metadata      JSON
);
```

表结构说明：

| 字段 | 类型 | 说明 |
|------|------|------|
| `asset_id` | VARCHAR PK | 资产唯一 ID，对应请求中的 `@id` |
| `created_at` | BIGINT | 创建时间戳（毫秒） |
| `properties` | JSON | 业务属性，对应请求中的 `properties` 字段 |
| `data_address` | JSON | 数据地址信息，对应请求中的 `dataAddress` 字段 |
| `private_properties` | JSON | 私有属性（Consumer 不可见） |
| `participant_context_id` | VARCHAR | 参与者上下文 ID |

> 除了 `edc_asset`，还有其他 10 张表（策略定义、合约定义、合约协商、传输流程等）都需要提前建好。建议把它们合并到一个 `init.sql` 文件中，通过 Docker 容器的 `docker-entrypoint-initdb.d` 目录自动执行。

#### 步骤 4：启动 PostgreSQL

使用 Docker Compose：

```yaml
version: "3.9"
services:
  postgresql:
    image: postgres:16-alpine
    container_name: enotrust-edc-db
    environment:
      POSTGRES_DB: edc_connector
      POSTGRES_USER: edc
      POSTGRES_PASSWORD: edc
    ports:
      - "5433:5432"
    volumes:
      - postgres_data:/var/lib/postgresql/data
      - ./initdb/init.sql:/docker-entrypoint-initdb.d/01-init.sql:ro

volumes:
  postgres_data:
```

### 5.3 验证持久化效果

启动顺序：

```bash
# 1. 启动数据库（自动执行建表脚本）
docker compose up -d

# 2. 启动连接器
./gradlew runProvider
```

创建资产后，直接查询数据库确认：

```bash
psql -h localhost -U edc -d edc_connector \
  -c "SELECT asset_id, created_at, properties->>'name' AS name FROM edc_asset;"
```

输出示例：

```
     asset_id      |   created_at    |        name
-------------------+-----------------+---------------------
 bank-credit-score | 1784880193891   | 企业信用评分数据
```

**关键的验证步骤**：关掉连接器（Ctrl+C），重新启动，再查询数据库。数据仍然存在。这就是持久化带来的质变。

```bash
# 重启后查询
./gradlew runProvider       # 另开一个终端
psql -h localhost -U edc -d edc_connector \
  -c "SELECT count(*) FROM edc_asset;"
```

```
 count
-------
     1   ← 数据还在！
```

---

## 六、总结

梳理一下 EDC 的资产创建机制，有几个值得关注的设计点。

### 1. 存储可插拔

从内存到数据库的切换**不需要修改任何业务代码**。只需要在 `build.gradle.kts` 中增加 SQL 依赖，配置数据源，准备好数据库表。EDC 的 SPI 机制自动完成存储实现的热替换。这对二次开发来说灵活性很大：开发阶段用内存存储（零配置、秒启动），部署到生产环境切换到数据库（重启不丢数据），不用改一行业务逻辑。

### 2. 资产是"数据名片"

Asset 不存储实际数据，它是一张"数据名片"：描述数据是什么（元数据）、在哪里（物理地址）。策略和合约通过这张名片来控制谁来访问、怎么访问。这种"描述与内容分离"的设计，使得 EDC 可以统一管理各种类型的数据源（REST API、文件、消息队列等等），而对上层策略引擎来说，它们都是 Asset。

### 3. 一次创建，全程复用

Asset 一旦创建，可以在多个合约定义中被引用，不需要重复注册。在银行场景中，某份数据资产可以被多个合作方引用，每个合作方有独立的策略和合约约束，"同一个数据+不同的规则"。

### 附：完整项目文件清单

```
connector/
├── build.gradle.kts               # 构建配置（含 SQL 依赖）
├── docker-compose.yml              # PostgreSQL 16
├── initdb/init.sql                 # 所有 EDC 存储表 DDL
├── provider-configuration.properties  # Provider 配置（含数据源）
├── consumer-configuration.properties  # Consumer 配置（含数据源）
└── src/
    ├── main/java/                  # 自定义扩展代码
    └── main/resources/META-INF/services/
        └── org.eclipse.edc.spi.system.ServiceExtension
```

---

回到开头的场景：银行想共享企业信用评分数据给金融科技公司。通过 EDC 的 Asset 机制，银行只需注册一个 Asset（描述数据和地址）、绑定一个策略（约束使用范围）、创建一个合约定义（关联资产和策略），就完成了数据上架。后续的合约协商、数据传输，那就是另一个话题了。
