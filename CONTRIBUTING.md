# 参与贡献

欢迎对 eno-trust Connector 提交贡献。请先阅读 [README](README.md) 了解项目背景。

## 开发环境

- JDK 17+
- Node.js 18+（仅运行/开发管理界面时需要）
- Docker（可选，用于国产数据库与区块链的本地验证）

## 提交规范

1. 从 `main` 分支创建特性分支，命名建议 `feat/<描述>` 或 `fix/<描述>`；
2. 提交信息使用约定式提交（Conventional Commits），如 `feat(国产化): xxx`、`fix(区块链): xxx`；
3. 提交前运行 `./gradlew build`（后端）与 `npm run build`（前端）确保通过；
4. 通过 Pull Request 合入，PR 描述说明改动动机与验证结果。

## 代码约定

- Java 包按能力域组织（`com.enotrust.<domain>`），新增数据库/链适配遵循既有 SPI 分层；
- 配置项统一使用 `edc.*` 前缀并在扩展类中以常量声明；
- 不将本地运行产物（`data/`、`logs/`、`build/`、`node_modules/` 等）提交到仓库；
- 不提交任何真实密钥；开发用密钥通过配置注入，生产使用外部 Vault。

## 文档

新增能力时同步更新对应文档（见 [docs](docs/)），并补充实测结论与踩坑记录。
