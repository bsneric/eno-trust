#!/usr/bin/env bash
# 生成 EDC 用的 TLS 测试 keystore（PKCS12，自签名）。
#
# 用途：本机验证 HTTPS/IO-05/SEC-09，让 /api 真的跑在 TLS 上而不是嘴上说支持。
#
# 三条边界，别越过：
#   1. 这是自签名测试证书，浏览器/客户端默认不信任，生产必须换 CA 签发证书。
#   2. 私钥不进仓库（certs/*.p12 已在 .gitignore）。密钥泄露等于身份可被冒充。
#   3. 证书算法是 EC P-256 / SHA256withECDSA，不是国密。JDK 原生不支持 TLCP
#      （GM/T 0024），国密 TLS 需要国密网关或 BouncyCastle 的 TLCP 实现。
#      所以本连接器满足的是「TLS 加密传输」，不等于「国密加密传输」。
#
# 用法：
#   scripts/gen-test-keystore.sh              # 生成到 certs/test-keystore.p12
#   KEYSTORE_PASS=xxx scripts/gen-test-keystore.sh certs
set -euo pipefail

OUT_DIR="${1:-certs}"
ALIAS="${KEYSTORE_ALIAS:-enotrust-test}"
PASS="${KEYSTORE_PASS:-changeit}"
OUT_FILE="$OUT_DIR/test-keystore.p12"

mkdir -p "$OUT_DIR"

if [ -f "$OUT_FILE" ]; then
  echo "已存在 $OUT_FILE，跳过。要重新生成请先删除该文件。"
  exit 0
fi

echo "生成自签名测试证书：$OUT_FILE"
echo "  alias=$ALIAS  type=PKCS12  keyalg=EC(P-256)  SAN=dns:localhost,ip:127.0.0.1"

keytool -genkeypair \
  -alias "$ALIAS" \
  -keyalg EC \
  -groupname secp256r1 \
  -sigalg SHA256withECDSA \
  -dname "CN=localhost, OU=Local Test Only, O=eno-trust, C=CN" \
  -ext "SAN=dns:localhost,dns:eno-trust.local,ip:127.0.0.1" \
  -validity 365 \
  -storetype PKCS12 \
  -keystore "$OUT_FILE" \
  -storepass "$PASS" \
  -keypass "$PASS" \
  -noprompt

echo
echo "生成完成。在配置中启用 TLS（四个键缺一不可）："
echo "  edc.web.https.keystore.path=$OUT_FILE"
echo "  edc.web.https.keystore.type=PKCS12"
echo "  edc.web.https.keystore.password=$PASS"
echo "  edc.web.https.keymanager.password=$PASS"
echo
echo "注意：启用后所有 web.http.*.port 都会变成 HTTPS，客户端需 --insecure 或导入该证书。"
