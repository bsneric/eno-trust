# EDC 0.17 → 0.18 升级记录

## 背景

为验证非 `use` 动作（distribute 等）协商问题是否修复，将项目从 EDC 0.17.0 升级到 0.18.0。结论：**0.18 已修复该问题**（distribute 协商可正常 FINALIZED）。本文档记录升级产生的配置差异，供后续维护参考。

## 1. 依赖版本

`build.gradle.kts` 中全部 43 处 `org.eclipse.edc:*:0.17.0` 改为 `:0.18.0`。所有模块在 0.18.0 均存在（已验证 Maven Central），无模块移除。

## 2. 配置差异

### 2.1 data-plane-signaling 端口（必需）

0.18 将 **data-plane-signaling 设为默认**，signaling web context 默认监听 `8182` 端口。Provider 和 Consumer 若都不配置，会端口冲突（`BindException: Address already in use: bind`）。

- **Provider**：`provider-configuration.properties` 无改动，用默认 `8182`
- **Consumer**：`consumer-configuration.properties` 新增：
  ```properties
  web.http.signaling.port=29195
  web.http.signaling.path=/signaling
  ```

> 注意：配置 key 是 `web.http.signaling.port`（不带 `edc.` 前缀），与 `web.http.management.port` 等一致。误写成 `edc.web.http.signaling.port` 不会生效，Consumer 仍尝试绑 8182。

### 2.2 数据库 schema

0.18 的 `edc_transfer_process` 表新增 `data_address_owner` 列（存数据地址所有者）。0.17 的 initdb/init.sql 建的库缺此列，传输写入时报 `column "data_address_owner" does not exist`。

已对两个库执行：
```sql
ALTER TABLE edc_transfer_process ADD COLUMN IF NOT EXISTS data_address_owner varchar(255);
```

> 升级后应同步更新 `initdb/init.sql`，把 0.18 的完整 DDL 合并进去，避免新环境重复此坑。

## 3. 已知问题

### 3.1 Consumer Pull 传输报 `No dataplane found`（已定位）

**根因**：0.18 引入 participant context 隔离，`DataPlaneSelectorService.selectFor` 按 `participantContextId` 过滤数据平面实例。但 `DataplaneSelfRegistrationExtension` 构建 `DataPlaneInstance` 时**未调用 `participantContextId()`**，实例的 participantContextId 为空；而传输的 `participant_context_id = "consumer"`（来自 `edc.participant.id`）。两边不匹配 → 查不到 → "No dataplane found"。

**验证**：手动把 `edc_data_plane_instance` 表的 `data.participantContextId` 更新为 `"consumer"` 后，该错误消失。

**持久化修复待定**：需让 self-registration 注册实例时带上 participantContextId（EDC 内部未设置，可能需要配置或自定义扩展）。

### 3.2 Consumer Pull 数据传输报 `missing '@context'`（已定位）

修复 3.1 后，`DataPlaneSignalingClient` 向数据平面实例 url 发 `DataFlowPrepareMessage`：
- 实例 url 原为 `.../control/v1/dataflows`（ControlApiUrl 拼接 legacy 路径），signaling 客户端拼 `/prepare` 后为 `.../control/v1/dataflows/prepare`，与 signaling API 实际路径 `.../control/prepare` 不匹配 → 400 missing @context
- 把实例 url 改为 control context 根（`http://localhost:29192/control`）后，URL 正确（`/control/prepare`），但返回 404

### 3.3 signaling 消息序列化无 @type（最终根因）

通过 **Maven Central 下载 EDC 0.18 sources jar**（本环境 WebFetch 受限，但 Maven Central 可访问，是可行的 EDC 源码获取途径）精确定位：

**signaling API 实际已注册**（正确路径 `/control/v1/dataflows/prepare` 返回 400，非 404；之前用 `/control/prepare` 探测 404 是漏了 `/v1/dataflows` 类级 @Path）。400 是 `Failed to expand JsonObject: ... missing '@context'`。

**根因链**：
1. Consumer Pull 传输用核心 `DataPlaneSignalingClient`（`org.eclipse.edc.signaling.port`，由 `ClientFactory` 创建），它 `serialize()` 用 `typeManager.getMapper(JSON_LD)` 直接序列化 `DataFlowPrepareMessage`（普通 POJO）
2. `DataFlowPrepareMessage` 无 `@JsonTypeName`/`@JsonTypeInfo` 注解，`JacksonJsonLd.createObjectMapper()` 也不给 POJO 加 @type
3. 序列化结果无 `@type`/`@context`，而 signaling API 端 `TitaniumJsonLd.expand` 需要 @type 解析类型 → expand 结果为空 → `missing '@context'`

**判断**：这是 EDC 0.18 的 signaling 消息序列化问题（Client 端 POJO 序列化无 JSON-LD @type，Server 端 expand 需要），是 0.18 的 bug，与 action 无关。

**可用源码获取途径**（供后续深挖）：Maven Central 的 `-sources.jar` 可下载 EDC 0.18 任意模块源码，如 `jersey-core`、`data-plane-signaling-api`、`data-plane-signaling-core`、`data-plane-signaling-client`、`json-ld-lib`、`boot` 等。

### 3.4 解决方案：自定义 DataFlowController 绕过（已实现 ✅）

**方案 A**：自定义 `DataFlowController`（`com.enotrust.transfer.CustomPullFlowController` + `CustomFlowControllerExtension`），覆盖有缺陷的 `DataPlaneSignalingFlowController`（其 `canHandle` 恒 true 且 Client 序列化有 bug）。

实现要点：
1. **扩展覆盖**：`@Inject` 已有的 `DataFlowController` 建立依赖（确保在 `DataPlaneSignalingFlowControllerExtension` 之后初始化），`@Provider` 后注册覆盖它
2. **Consumer 端**（`type=CONSUMER`）：prepare 返回空响应，绕过有缺陷的 HTTP signaling client，让传输推进到 Provider
3. **Provider 端**（`type=PROVIDER`）：start 阶段用 `DataPlaneAuthorizationService`（它实现 `EndpointDataReferenceService`，但只按前者注册，需强转获取）生成 EDR，source 从 `AssetIndex.findById(assetId).getDataAddress()` 获取

**验证结果（2026-08-07）**：Consumer Pull 完整闭环打通：
- 传输 STARTED（绕过 400 missing @context）
- EDR 生成（endpoint = `http://localhost:19291/public`）
- 用 EDR token 请求 public 端点返回 200 + 数据（jsonplaceholder）
- distribute 协商（0.18 修复）+ Consumer Pull 传输（自定义 controller）全部可用

## 4. 升级后仍工作的部分

- 策略管理（规则编辑器、participant/location 约束、目录接口 policycatalog）
- 协商流程（use 与 distribute 动作均正常 FINALIZED）
- 0.17 存量数据（资产、策略、合约定义）在 0.18 下可正常读取
