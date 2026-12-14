# 参与贡献 cuckoo4j

感谢你为 cuckoo4j 贡献代码。这是一个面向开发者的库：正确性、可预测行为与稳定的公共 API
比功能数量更重要。

## 开始之前

- 修改代码前先阅读本文件及相关模块的测试与文档。
- 非简单改动请先开 Issue，确认方案与范围。
- 创建新抽象前先搜索仓库中是否已有实现，优先复用或扩展。
- 禁止在库中添加模型目录、模型 ID、价格表、默认音色或提示词文本。模型、能力、成本与提示词
  都属于应用配置。
- 测试必须使用确定性 fixture 或本地 loopback 服务；禁止在测试中访问真实厂商 API，也禁止把
  mock/demo 数据放入生产源码。

## 分支

- `main` 是唯一的长期分支与发布分支。
- 从最新的 `origin/main` 创建短生命周期分支：`<type>/<name>`，例如 `feat/async-tts` 或
  `fix/subtitle-mux`。
- 一个分支只负责一个任务；提交 Pull Request 前先 rebase 到 `origin/main`。
- 禁止直接推送 `main`，禁止改写共享历史。

## 提交

- 使用单行 Conventional Commits：`<type>: <subject>`。
- subject 使用小写英文、祈使语气，不超过 72 个字符，结尾不加句号。
- 一个提交只做一件事。
- 行为变更必须同时新增或更新测试。禁止为了让改动通过而禁用测试。

示例：

```text
feat: add non-blocking image generation
fix: preserve soft subtitles during re-encoding
docs: publish bilingual readme
```

## 代码规范

- 使用 Java 25 与 Gradle Wrapper 9.9；禁止引入第二套构建工具。
- 依赖版本统一维护在 `gradle/libs.versions.toml`；Pull Request 必须说明新增依赖的用途。
- 保持依赖方向：`contract` 无第三方依赖；`core`、`foundation` 与 `provider` 依赖 `contract`；
  媒体模块依赖 `foundation`；`ai-tools` 依赖 `core` 并提供框架无关的工具支持；LangChain4j 与
  AgentScope 桥接依赖 `core` 和 `ai-tools`；Starter 聚合 `contract`、`core`、`foundation`、
  媒体模块与 LangChain4j，`provider` 仍是可选的协议适配器。`cuckoo4j-bom` 是已发布模块的
  platform；`cuckoo4j-samples` 仅参与编译检查，禁止发布。
- Provider 模块是协议适配器，不是厂商 SDK。禁止添加厂商模型目录、默认提示词或固定厂商子模块。
- 媒体命令必须使用参数列表，禁止把不可信文本拼接进 shell 命令。
- 所有 Java 包名必须以 `cn.tolim.cuckoo4j.` 开头。
- 公共 Javadoc 必须通过 `Xdoclint:all,-missing`；标签或 HTML 结构错误会导致构建失败。
- 尽量保持公共 API 二进制兼容，并在 Javadoc 与变更日志中记录变更。

## 测试与检查

提交 Pull Request 前运行：

```bash
./gradlew test
./gradlew checkPackageNames
./gradlew clean build
```

在本机运行真实 FFmpeg 集成测试：

```bash
CUCKOO4J_FFMPEG=/path/to/ffmpeg ./gradlew clean build --no-build-cache
```

任何行为变更都必须补测试。Provider 测试必须使用本地 JDK `HttpServer` 或等价的 loopback
fixture。媒体测试应同时覆盖命令构造断言，并在 FFmpeg 可用时执行真实编码/解码路径。安全与
失败路径修复必须包含回归测试。

## 发布

发布版本号统一维护在 `settings.gradle`：

```groovy
gradle.ext.cuckoo4jVersion = '0.1.1'
```

发布时修改该值，同时更新 `CHANGELOG.md` / `CHANGELOG.zh.md`，然后合并到 `main`。只有在完整构建
与包名检查通过后才能发布。发布制品必须包含 sources、Javadoc 与 `Automatic-Module-Name`
manifest 元数据，并包含 `cuckoo4j-bom` POM。

`Release` GitHub 工作流会检测 `settings.gradle` 的版本变化，执行构建与测试、签名全部制品、
把完整 Maven 仓库 bundle 上传到 Maven Central，等待 Central 校验通过后创建 `v<version>`
GitHub Release 与 tag，并将对应版本的中文变更摘要以飞书卡片发送到群。独立的
`Publish to GitHub Packages` 工作流用于按需发布当前版本。

需要配置的仓库 Secret：

| Secret | 用途 |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | Central Portal 用户令牌用户名 |
| `MAVEN_CENTRAL_PASSWORD` | Central Portal 用户令牌密码 |
| `SIGNING_KEY` | Gradle signing 使用的 ASCII-armored PGP 私钥 |
| `SIGNING_PASSWORD` | PGP 私钥口令 |
| `FEISHU_WEBHOOK_URL` | 发布成功后发送飞书群通知的自定义机器人 Webhook |

首次发布前需要在 Central Portal 验证 `cn.tolim` 命名空间。

## Pull Request

- Pull Request 保持小而聚焦，一个 PR 解决一个问题。
- 说明改了什么、影响哪些模块、如何验证，以及是否存在迁移或人工步骤。
- 标题与描述使用英文。
- 只有评审通过且所有意见处理完毕才能合并；使用 rebase and merge 保持 `main` 线性。

## 许可证

提交贡献即表示你同意该贡献按仓库的 [Apache License 2.0](LICENSE) 授权，并确认你有权以该许可证提交它。

Copyright 2026 TOLIM Technologies Pte. Ltd.
