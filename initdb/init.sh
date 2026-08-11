#!/bin/bash
set -e

# 建 edc_consumer 库（edc_provider 由 POSTGRES_DB 自动创建，表由 init-postgresql.sql 执行）
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname postgres \
  -c "CREATE DATABASE edc_consumer;"

# 在 edc_consumer 库执行建表（与 edc_provider 相同的 13 张表）
psql -v ON_ERROR_STOP=1 --username "$POSTGRES_USER" --dbname edc_consumer \
  -f /docker-entrypoint-initdb.d/init-postgresql.sql
