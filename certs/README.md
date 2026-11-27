# certs/ — 本机 TLS 测试证书目录

本目录用于放置 **仅供本机验证** 的自签名 keystore，不进入版本库。

## 生成

```bash
scripts/gen-test-keystore.sh
```

产物 `test-keystore.p12` 已被 `.gitignore` 排除。**私钥泄露等于连接器身份可被冒充**，不要提交、不要用于任何对外环境。

## 启用

`provider-configuration.properties` 中的四个键必须同时配置：

```properties
edc.web.https.keystore.path=certs/test-keystore.p12
edc.web.https.keystore.type=PKCS12
edc.web.https.keystore.password=changeit
edc.web.https.keymanager.password=changeit
```

启用后 `web.http.*.port` 声明的所有端口都改为 HTTPS 监听（EDC `JettyService` 的行为，不是本适配层加的）。客户端需 `curl -k` 或先导入证书。

## 三条边界

1. **自签名 ≠ 可信**。生产环境必须换 CA 签发的证书；自签只能证明链路加密，证明不了对端身份可信。
2. **TLS ≠ 国密 TLS**。本证书为 EC P-256 + SHA256withECDSA。国标要求的国密加密传输（GM/T 0024 / TLCP）JDK 原生不支持，需要国密网关或 BouncyCastle TLCP 实现。检查清单里 IO-05/SEC-09 判的是「HTTPS 传输协议」这一层，判通过**不代表**满足国密加密要求。
3. **证书有效期 365 天**，过期后 HTTPS 握手失败，注意续签。

## 反向代理方案（另一种部署形态）

若生产放置于 Nginx/Caddy 之后由代理终止 TLS，连接器自身仍跑 HTTP。这种部署同样能对外提供 HTTPS，但检查工具看到的 `/gb/capabilities.transport` 会是 `NOT_ENABLED`——**这是刻意的**：工具只采信连接器进程自身的证据，不替外部组件的配置背书。
