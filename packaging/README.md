# eno-trust 国标连接器运行包

解压即用。包里是两个可独立启动的连接器实例：一个提供方、一个消费方，
各自带完整的国标接口（目录 / 交付 / 审计 / 权限 / 身份）。

## 目录

```
bin/ lib/       运行脚本与依赖（Gradle installDist 产物）
config/         provider / consumer 两份配置（默认 H2 内存库）
scripts/        自签证书、运维令牌、状态上报接收器
run-provider.sh 起提供方
run-consumer.sh 起消费方
data/ logs/ certs/  运行期落盘（首次启动自动生成内容）
```

## 启动

需要 JDK 17+。

```bash
./run-provider.sh        # 终端 1
./run-consumer.sh        # 终端 2
```

默认数据源是 H2 内存库，**重启即清空**；要持久化就把 `config/*.properties` 里的
`edc.datasource.default.url` 改回 PostgreSQL（文件里保留了注释好的示例），
并保证库已按 `initdb/` 建表、`edc.sql.schema.autocreate=false` 不变。

自定义配置：`EDC_CONFIG=/path/to/x.properties ./run-provider.sh`。

> Windows 上请用 `bin/connector.bat` 或 WSL/Git Bash 跑 `run-*.sh`。
> 不要用 `bin/connector`：该脚本依赖 xargs 拆参数，在某些 Git Bash 环境里
> 会把 `-Dedc.fs.config` 静默丢掉，表现为"配置没生效、EDC 报必填项缺失"。

## 端口

| 用途 | 提供方 | 消费方 |
|---|---|---|
| 业务 API（国标接口都在 `/api` 下） | 19191 | 29191 |
| 控制面 control | 19192 | 29192 |
| 管理面 management | 19193 | 29193 |
| DSP 协议 | 19194 | 29194 |
| 数据面 public | 19291 | 29291 |
| data-plane signaling | 19195 | 29195 |

## 两个实例必须互相隔离的三处

配置里已经分开了，但换环境重新生成配置时容易踩：

1. **审计日志目录**：`gb.log.dir` 各一个。写同一个目录会让两条 SHA-256 哈希链互相打断，
   `/api/gb/audit/verify` 会把正常写入报成断链。
2. **CSR / 私钥路径**：`gb.connector.csr.file` / `.keyFile` 各一份。写死同一个路径时，
   两个实例会读到同一份 CSR 和同一把私钥——身份就重合了，注册表里也分不出谁是谁。
3. **连接器标识**：`gb.connector.sn` 与 `gb.connector.address` 必须不同。

## 五分钟验收

```bash
# 1. 两个实例都在服务，且身份不同
curl -s localhost:19191/api/gb/capabilities | python -m json.tool | head -20
curl -s localhost:29191/api/gb/capabilities | python -m json.tool | head -20

# 2. 目录检索（五必填头 + 本地演示凭证）
PROOF=$(curl -s -X POST localhost:19191/api/auth/demoIssue \
  -H 'Content-Type: application/json' \
  -d '{"identityId":"consumer-connector-002","ttlSeconds":"3600"}' \
  | python -c 'import sys,json;print(json.load(sys.stdin)["connectorProof"])')

curl -s -X POST localhost:19191/api/catalogSearch \
  -H 'Content-Type: application/json' \
  -H 'sequenceNum: 5f3a9c1e7b2d4806a1c3e5f7902b8d64' \
  -H 'productId: PRODUCT-DEMO-0001' \
  -H 'ctrlInstructiontId: CTRL20261128000000000000000001' \
  -H 'targetConnectorId: provider-connector-001' \
  -H 'issuerConnectorId: consumer-connector-002' \
  -H "connectorProof: $PROOF" \
  -d '{"keywords":"","offset":"0","limit":"10"}'

# 3. 审计链
curl -s localhost:19191/api/gb/audit/verify \
  -H 'X-GB-Operator-Id: ops-auditor' \
  -H 'X-GB-Operator-Token: auditor-token-demo'

# 4. 权限与 ACL 运行态
curl -s localhost:19191/api/gb/security/status | python -m json.tool | head -30
```

演示令牌（**只能用于本地联调，上线必须换掉**）：

| 实例 | 角色 | operatorId | token |
|---|---|---|---|
| 提供方 | 管理员 | ops-admin | admin-token-demo |
| 提供方 | 运营员 | ops-operator | operator-token-demo |
| 提供方 | 审计员 | ops-auditor | auditor-token-demo |
| 消费方 | 管理员 | consumer-admin | consumer-admin-token-demo |
| 消费方 | 运营员 | consumer-operator | consumer-operator-token-demo |
| 消费方 | 审计员 | consumer-auditor | consumer-auditor-token-demo |

工程只存令牌的 SHA-256 摘要（`gb.security.operators`），明文不在配置里。
换令牌：`scripts/gen-operator-token.sh` 生成新令牌与摘要，摘要填进配置、明文交给持令牌的人。

## 可选：TLS

```bash
scripts/gen-test-keystore.sh        # 生成 certs/test-keystore.p12（自签名）
```

然后取消配置里 `edc.web.https.keystore.*` 四行的注释，并把**所有** `http://` 改成 `https://`
（含 `edc.dsp.callback.address`、`edc.dataplane.*`、`gb.connector.address`）——Jetty 会把
`web.http.*.port` 声明的端口整体改成 HTTPS，只改一半会出现"回调地址连不上"。

边界：这是 TLS（EC P-256 / SHA256withECDSA），不是国密 TLCP（GM/T 0024）。
满足"HTTPS 传输协议"，不等于"国密加密传输"。

## 边界（别把演示当成交付能力）

- 默认 `gb.catalog.source=demo`、`gb.delivery.source=demo`：目录与交付读进程内演示数据。
  要接真实资产库，改成 `edc`，并按 `api-test/` 里的脚本建资产。
- 默认 `gb.connector.*` 的主体名、统一社会信用代码是占位值，部署必须替换。
- 区域证书（`edc.gb.identity.region.*`）留空即"未接入区域节点"，相关接口返回 12005，不是假的成功。
- 本地生成的 CSR 未提交任何注册机构，只证明身份信息齐备与持钥能力，不证明已登记。
