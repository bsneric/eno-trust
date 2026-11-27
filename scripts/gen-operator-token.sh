#!/usr/bin/env bash
# 生成运维令牌及其 SHA-256 摘要（SEC-04 权限分离用）。
#
# 用法：
#   ./scripts/gen-operator-token.sh                 # 随机生成高熵令牌
#   ./scripts/gen-operator-token.sh my-token        # 指定令牌（仅限本地演示）
#
# 输出可直接粘进 provider-configuration.properties 的 gb.security.operators：
#   gb.security.operators=ops-admin:admin:<摘要>,...
#
# 工程只存摘要，不存明文令牌；明文只应交给持令牌的人。
set -euo pipefail

token="${1:-}"
if [ -z "$token" ]; then
  # 32 字节随机 → 64 位十六进制
  if command -v openssl >/dev/null 2>&1; then
    token="$(openssl rand -hex 32)"
  else
    token="$(head -c 32 /dev/urandom | od -An -tx1 | tr -d ' \n')"
  fi
fi

digest="$(printf '%s' "$token" | sha256sum | awk '{print $1}')"

echo "token      : $token"
echo "sha256     : $digest"
echo "configline : <operatorId>:<admin|operator|auditor>:$digest"
