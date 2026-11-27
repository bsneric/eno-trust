#!/usr/bin/env bash
# 启动消费方实例（默认 29191）。与 run-provider.sh 同一套逻辑，只换配置。
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG="${EDC_CONFIG:-config/consumer-configuration.properties}"
case "$CONFIG" in
  /*|[A-Za-z]:*) : ;;
  *) CONFIG="$(pwd)/$CONFIG" ;;
esac
cd "$HERE"
if [ ! -f "$CONFIG" ]; then
  echo "找不到配置：$CONFIG" >&2
  exit 1
fi

echo "启动消费方：$CONFIG"
exec java ${JAVA_OPTS:-} -Dedc.fs.config="$CONFIG" \
  -cp "lib/*" org.eclipse.edc.boot.system.runtime.BaseRuntime "$@"
