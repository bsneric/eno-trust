#!/usr/bin/env bash
# 启动提供方实例（默认 19191）。
#
# 两个细节是踩出来的，别改回去：
#   1. 先 cd 到包目录再用相对 classpath。Git Bash 下把 /c/... 形式的路径塞给
#      java -cp 有时不会被转换成 Windows 路径，结果是 ClassNotFoundException。
#   2. 不用 bin/connector。Gradle 生成的启动脚本用 xargs 拆 JVM 参数，
#      部分 Git Bash 环境里 xargs 不可用，-Dedc.fs.config 会被静默丢掉，
#      表现为"配置没生效、EDC 报必填配置缺失"。
set -euo pipefail
HERE="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
CONFIG="${EDC_CONFIG:-config/provider-configuration.properties}"
case "$CONFIG" in
  /*|[A-Za-z]:*) : ;;                 # 已是绝对路径
  *) CONFIG="$(pwd)/$CONFIG" ;;      # 相对路径按调用者的当前目录解析
esac
cd "$HERE"
if [ ! -f "$CONFIG" ]; then
  echo "找不到配置：$CONFIG" >&2
  exit 1
fi

echo "启动提供方：$CONFIG"
exec java ${JAVA_OPTS:-} -Dedc.fs.config="$CONFIG" \
  -cp "lib/*" org.eclipse.edc.boot.system.runtime.BaseRuntime "$@"
