# 国产化数据库适配计划（v0.2）

> 本文档是 v0.2「国产化适配」路线图下的数据库适配执行计划。
> 目标不是「全量适配所有国产库」，而是**用最小的成本证明 eno-trust Connector 具备国产化数据库集成能力**：在 Windows 主机上通过 Docker 部署选定的国产库，通过 EDC 的 SQL 方言 SPI 接入，跑通「资产注册 → 策略 → 合约协商 → 数据传输」全流程。

## 一、选型（按实施顺序）

| 顺序 | 数据库 | 版本 | 厂商/性质 | 选型理由 | 预期适配成本 |
| --- | --- | --- | --- | --- | --- |
| 1 | **openGauss** | 5.1.0（enmotech-lite） | 华为开源（Mulan PSL v2） | Docker Hub 官方镜像、免商务申请；与 PostgreSQL 9.2 同源，原生支持 JSONB；JDBC 在 Maven Central | ✅ 已跑通（零方言代码） |
| 2 | **KingbaseES** | V8R6C008（开发验证）/ V9（官方交付） | 人大金仓（商业，有试用） | 信创市场主流；PG 兼容模式（DB_MODE=pg）+ JSONB 原生支持 | ✅ 已跑通（PG 兼容模式） |
| 3 | **PolarDB-PG** | 15.17（官方镜像） | 阿里云开源（Apache 2.0） | 与 PostgreSQL 同源；官方 Docker 镜像；可直接复用现有 PG JDBC 驱动 | ✅ 已跑通（零方言代码） |

**备选（首轮不做）**：达梦 DM8（信创价值高，但以 Oracle 兼容为主，EDC 的 PG 方言 SQL 需要完整重写，成本高）；OceanBase / TiDB（MySQL 方言，需完整方言层）。

选型原则：
1. Windows Docker（Docker Desktop + WSL2 Linux 容器）可直接安装，镜像获取无商务阻碍或门槛低；
2. 与 EDC 默认 PostgreSQL 方言兼容度高（决定是否要写方言层）；
3. 有 Java 17 可用的 JDBC 驱动。

## 二、前置改造：方言 SPI 可插拔化

**现状问题**：[H2DialectExtension](../src/main/java/com/enotrust/database/h2/H2DialectExtension.java) 无条件注册 H2 方言的 `SqlStatements`，只要在 classpath 上就会覆盖 EDC 默认的 PostgreSQL 方言。不改造的话，任何新国产库接入后实际执行的仍是 H2 语句。

**改造方案**：新增配置项 `edc.sql.dialect`（取值 `postgres` / `h2` / `opengauss` / `kingbase` / `polardb`），由一个统一扩展按配置分发注册对应方言的 statements；H2 现有实现原样保留，改为条件注册。同时给 Gradle 的 `runProvider` / `runConsumer` 增加配置切换支持（`-Pedc.config=<properties 文件>`），便于每个库用独立配置文件验证。

**工作量**：约 0.5-1 人天（H2 层已是完整实现，只需加选择开关）。

**实施状态（2026-08-07）**：已完成。`H2DialectExtension` 改为按 `edc.sql.dialect` 条件注册（默认 `postgres`，`h2` 时启用 H2 方言）；`runProvider` / `runConsumer` 支持 `-Pedc.config=` 切换配置文件。

**代码结构（重构后）**：数据库适配代码统一放在 `com.enotrust.database` 包下，每种数据库一个子包：

```text
com.enotrust.database/
├── Dialect.java                    # 方言枚举（postgres / h2 / opengauss / kingbase / polardb）
├── DatabaseDialectExtension.java   # 方言扩展基类（按 edc.sql.dialect 条件注册）
├── h2/                             # H2 方言：11 个 SQL Store statements + 租约 + 翻译器
│   ├── H2DialectExtension.java
│   ├── H2LeaseStatements.java
│   ├── asset/ contractdefinition/ contractnegotiation/ ...
│   └── translation/
└── opengauss/                      # openGauss 方言：复用 EDC 默认 PG 方言（零自定义 statements）
    └── OpenGaussDialectExtension.java
```

后续新增 KingbaseES / PolarDB-PG 时，在 `com.enotrust.database` 下新建 `kingbase/`、`polardb/` 子包，继承 `DatabaseDialectExtension` 并实现各自的 statements 即可。

## 三、各库部署与接入

每个库的接入步骤相同：
1. Docker 部署国产库（见下）；
2. `build.gradle.kts` 增加对应 JDBC 驱动 `runtimeOnly` 依赖；
3. 新增独立配置文件（如 `provider-configuration-opengauss.properties`），不破坏现有 PG / H2 配置；
4. 建表：优先 `edc.sql.schema.autocreate=true`（复用 EDC 内嵌 PG schema，PG 系库兼容）；失败则手动执行 `src/main/resources/db/init-postgresql.sql`（该文件已是 H2/PG 兼容写法，可作为 PG 系库的兜底 DDL）；
5. 按第四节验证，并记录方言差异。

### 3.1 openGauss（首选，先跑通）

```yaml
services:
  opengauss:
    image: enmotech/opengauss-lite:latest
    container_name: enotrust-opengauss
    privileged: true
    environment:
      GS_PASSWORD: Edc@123456
    ports:
      - "55432:5432"
    volumes:
      - opengauss_data:/var/lib/opengauss

volumes:
  opengauss_data:
```

```properties
edc.datasource.default.url=jdbc:opengauss://localhost:55432/edc_provider
edc.datasource.default.user=gaussdb
edc.datasource.default.password=Edc@123456
edc.sql.schema.autocreate=true
```

要点：官方镜像需 `--privileged`；`GS_PASSWORD` 必填（需满足密码复杂度）；默认连接用户 `gaussdb`、默认库 `postgres`，先 `CREATE DATABASE edc_provider`。JDBC 依赖：`runtimeOnly("org.opengauss:opengauss-jdbc:6.0.0")`（版本以 Maven Central 最新为准）。

> 镜像说明：官方 `opengauss/opengauss:latest`（7.0.0-RC）在 Docker Desktop 上因 MOT 特性缺 `libopenblas` 无法启动（[已知问题](https://discuss.opengauss.org/t/topic/729/2)），改用社区轻量镜像 `enmotech/opengauss-lite:latest`（5.1.0，移除 MOT）。JDBC 实测版本 `org.opengauss:opengauss-jdbc:6.0.3-og`。

> 实测结论（2026-08-07）：openGauss 接入**零方言代码**——`edc.sql.dialect=postgres` 时复用 EDC 默认 PostgreSQL 方言，`edc.sql.schema.autocreate=true` 自动建表；资产创建/查询、重启持久化均通过。

### 3.2 KingbaseES V9（信创主流）

镜像需从电科金仓官网下载中心/商务渠道获取 `kingbase.tar`（x86_64），`docker load -i kingbase.tar` 后运行：

```bash
docker run -tid --name kingbase -p 55421:54321 kingbase:v1
```

```properties
edc.datasource.default.url=jdbc:kingbase8://localhost:55421/edc_provider
edc.datasource.default.user=system
edc.datasource.default.password=<安装时设置的密码>
edc.sql.schema.autocreate=true
```

要点：默认端口 54321、默认用户 `system`；**必须显式启用 PG 兼容模式**（初始化参数 `sql_compatibility=PG` 或建库时指定），否则默认 Oracle 兼容模式会导致 EDC 的 PG 方言 SQL 失败；试用授权有有效期。JDBC 依赖：`runtimeOnly("cn.com.kingbase:kingbase8:8.6.0")`（Maven Central）。

> 镜像说明（实测，2026-08-07）：官方 V9 镜像需从金仓官网/渠道获取；开发验证用社区镜像 `kuoal/kingbase:v008r006c008b0020`，通过 `DB_MODE=pg` + `ENABLE_CI=no` 以 PG 兼容模式初始化（V8R6 的 initdb 支持 `-m pg`；V8R3 无 PG 模式开关，不适合 EDC）。JDBC 实测版本 `cn.com.kingbase:kingbase8:9.0.1`。

> 实测结论（2026-08-07）：PG 兼容模式下**零方言代码**——JSON、ON CONFLICT、COMMENT、ILIKE、`CREATE UNIQUE INDEX IF NOT EXISTS` 等 EDC 依赖的 PG 语法全部通过；资产创建/查询、数据落库均验证通过。

### 3.3 PolarDB-PG（PG 同源，成本最低）

```yaml
services:
  polardb:
    image: polardb/polardb_pg_local_instance:single
    container_name: enotrust-polardb
    privileged: true
    ports:
      - "55433:5432"
```

```properties
edc.datasource.default.url=jdbc:postgresql://localhost:55433/edc_provider
edc.datasource.default.user=postgres
edc.datasource.default.password=<镜像默认密码>
edc.sql.schema.autocreate=true
```

要点：官方镜像需 `--privileged`；默认超级用户 `postgres`、默认库 `postgres`；直接复用现有 `org.postgresql:postgresql:42.7.4` 驱动，理论上零方言改动。

> 实测结论（2026-08-07）：`polardb/polardb_pg_local_instance:15`（PG 15.17 系）验证通过——零方言代码，资产创建/查询、数据落库均通过。注意：镜像默认 postgres 无密码，需先 `ALTER ROLE postgres PASSWORD ...`（或启动时设 `POLARDB_PASSWORD`）。

## 四、验证流程与验收标准

每个库按以下流程验收，通过即证明「该国产库已集成」：

1. `docker compose up`（或 `docker run`）后库健康；
2. `./gradlew runProvider -Pedc.config=provider-configuration-<db>.properties` 启动成功，日志无 SQL 异常；
3. `curl http://localhost:19191/api/health` 返回 200；
4. 通过 Management API 创建 Asset → 查询 Asset 成功（数据真实写入国产库）；
5. 重启 Connector 后数据仍在（持久化生效）；
6. 记录一份《方言差异清单》：与 PostgreSQL 的语法差异（upsert / JSON / 分页 / 引号 / 布尔等）及处理方式。

## 五、里程碑

| 里程碑 | 内容 | 预计工作量 |
| --- | --- | --- |
| M1 | 方言 SPI 可插拔化（`edc.sql.dialect` + `-Pedc.config` 切换） | ✅ 已完成 |
| M2 | openGauss 零扩展验证跑通（先证明路径可行） | ✅ 已完成（实测通过） |
| M3 | KingbaseES V9 跑通（含必要方言覆盖） | ✅ 已完成（V8R6 PG 模式实测通过） |
| M4 | PolarDB-PG 跑通 | ✅ 已完成（实测通过） |
| M5 | 输出《方言差异清单》+ 演示文档（含截图） | 0.5 人天 |

合计约 3-5 人天，即可对外证明国产化数据库集成能力（开源路线 + 信创主流路线 + PG 生态路线各一）。

## 六、风险与对策

| 风险 | 对策 |
| --- | --- |
| 商业库官方镜像需商务申请，周期不可控 | 提前联系达梦/金仓渠道；openGauss / PolarDB-PG 先行，不阻塞主路径 |
| 商业库试用 license 有有效期 | 计划阶段用试用授权即可；交付阶段客户侧提供正式授权 |
| Docker Desktop 的 WSL2 内存限制 | 本选型各库资源需求约 2-4G，无 OceanBase（≥10G）类需求；如内存不足在 `.wslconfig` 调大 |
| PG 系库存在个别语法差异 | 按 H2 层模式做增量 statements 覆盖，不追求零差异 |

## 参考来源

- openGauss 容器镜像安装：[官方文档](https://docs.opengauss.org/zh/docs/7.0.0-RC1-lite/docs/InstallationGuide/%E5%AE%B9%E5%99%A8%E9%95%9C%E5%83%8F%E5%AE%89%E8%A3%85.html)
- KingbaseES Docker 快速体验：[官方文档](https://docs.kingbase.com.cn/cn/KES-V9R4C16/quick_start/install/docker-install/)
- PolarDB-PG 单机镜像：[官方仓库](https://github.com/ApsaraDB/polardb-pg-docker-images)
- openGauss JDBC：[Maven Central `org.opengauss:opengauss-jdbc`](https://central.sonatype.com/artifact/org.opengauss/opengauss-jdbc)
- KingbaseES JDBC：[Maven Central `cn.com.kingbase:kingbase8`](https://repo1.maven.org/maven2/cn/com/kingbase/kingbase8/)
