#!/usr/bin/env bash
# 组装可分发运行包。
#
# 产出 build/dist/eno-trust-gb-<version>/，解压即可起两个实例：
#   bin/             installDist 的运行脚本与依赖（90MB 左右）
#   config/          provider / consumer 两份配置模板（默认 H2，PG 段注释保留）
#   scripts/         证书生成、运维令牌生成、状态上报接收器
#   run-provider.sh  起提供方（19191）
#   run-consumer.sh  起消费方（29191）
#   README.md        端口表、启动步骤、验收命令
#
# 为什么配置要由脚本从仓库里的 tracked 配置生成，而不是另存一份模板：
# 手写第二份配置必然和主配置漂移，最后没人知道哪份是对的。这里只改数据源一段，
# 其余（gb.* 语义、端口、身份）保持与仓库完全一致。
set -euo pipefail

ROOT="$(cd "$(dirname "${BASH_SOURCE[0]}")/.." && pwd)"
VERSION="$(grep -m1 '^version' "$ROOT/build.gradle.kts" | sed 's/.*"\(.*\)".*/\1/' | tr -d ' ')"
NAME="eno-trust-gb"
# 产物目录可覆盖，便于在临时目录里验证组装逻辑而不动 build/dist
OUT="${OUT_DIR:-$ROOT/build/dist/$NAME}"

echo "==> 编译并安装运行目录"
cd "$ROOT"
./gradlew installDist -q

echo "==> 组装 $OUT"
# 只清理上次的运行产物；配置/脚本/README 直接覆盖写入
if [ -d "$OUT" ]; then
  rm -rf "$OUT/bin" "$OUT/lib"
fi
mkdir -p "$OUT/config" "$OUT/scripts" "$OUT/data" "$OUT/logs" "$OUT/certs"

cp -r "$ROOT/build/install/connector/bin" "$OUT/bin"
cp -r "$ROOT/build/install/connector/lib" "$OUT/lib"

# ── 配置模板：数据源换成 H2 内存库，让解压后的包不依赖数据库就能起 ──
rewrite() {
  local src="$1" dst="$2" db="$3"
  sed \
    -e "s|^edc.datasource.default.url=.*|edc.datasource.default.url=jdbc:h2:mem:${db};DB_CLOSE_DELAY=-1|" \
    -e "s|^edc.datasource.default.user=.*|edc.datasource.default.user=sa|" \
    -e "s|^edc.datasource.default.password=.*|edc.datasource.default.password=|" \
    -e "s|^# PostgreSQL 数据库.*|# 数据源：默认 H2 内存库（重启即清空，仅供联调）。生产改回 PostgreSQL：|" \
    -e "s|^# 建表由容器 initdb 脚本自动完成|#   edc.datasource.default.url=jdbc:postgresql://localhost:5433/${db}\n#   edc.datasource.default.user=edc\n#   edc.datasource.default.password=edc（并保持 edc.sql.schema.autocreate=false + initdb 建表）|" \
    "$src" > "$dst"
  printf 'edc.sql.dialect=h2\n' >> "$dst"
}

rewrite "$ROOT/provider-configuration.properties" "$OUT/config/provider-configuration.properties" "enotrust_provider"
rewrite "$ROOT/consumer-configuration.properties" "$OUT/config/consumer-configuration.properties" "enotrust_consumer"

cp "$ROOT/scripts/gen-test-keystore.sh" "$OUT/scripts/"
cp "$ROOT/scripts/gen-operator-token.sh" "$OUT/scripts/"
cp "$ROOT/scripts/status-sink.py" "$OUT/scripts/"
cp "$ROOT/packaging/run-provider.sh" "$ROOT/packaging/run-consumer.sh" "$OUT/"
cp "$ROOT/packaging/README.md" "$OUT/README.md"
chmod +x "$OUT"/run-*.sh "$OUT"/scripts/*.sh "$OUT"/bin/connector

echo "==> 自检：两份配置的端口与身份必须不同"
grep -H '^web.http.port=\|^gb.connector.sn=\|^gb.log.dir=\|^edc.datasource.default.url=' \
  "$OUT/config/"*.properties | sed 's|.*/config/||'

echo
echo "产出：$OUT  ($(du -sh "$OUT" | cut -f1))"
echo "启动：cd $OUT && ./run-provider.sh    另开一个终端 ./run-consumer.sh"
