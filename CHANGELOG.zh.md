# 变更日志

cuckoo4j 的重要变更记录在此。

## [Unreleased]

## [0.1.1] - 2026-12-14

### 新增

- AgentScope 桥接模块（`cuckoo4j-agentscope`）：提供规划、评估、生成、能力查询与成本报告的
  原生 `@Tool` 方法；支持工具白名单过滤的 Toolkit 工厂；查询类工具声明只读与并发安全元数据；
  生成工具串行执行并自行管理超时，使 Provider 超时生效。
- 框架无关的 `cuckoo4j-ai-tools` 模块：供各 Agent 适配器共享工具选项、确定性 JSON 视图、
  成本审批策略与媒体操作。
- `ReferenceAccessPolicy` 在调用 Provider 前校验 LLM 提供的引用。工具适配器默认只允许
  公网 HTTP(S) 引用；本地/自定义 scheme 与字面量回环、私网、链路本地、组播和保留地址会被拒绝。
  可通过 `remoteOnly(Set<String>)` 增加主机白名单。
- 计划、生成结果与 `approval-required` JSON 新增 `planId`，便于审计关联。
- 新增短期 `PlanStore` 与 `executePlan(planId)`，审批与执行绑定到同一份已存计划。默认
  `InMemoryPlanStore` 最多保留 1024 条、TTL 15 分钟；成功执行会消费计划。
- 生成工具新增显式 `requestKey` / `request_key` 幂等键。相同 key 会重放第一次结果，包括可能
  已经产生费用的 Provider 失败，并通过有界、30 分钟的进程内缓存实现 at-most-once。
- 新增 `cuckoo4j-bom`，统一所有已发布模块与 `jackson-databind` 版本；新增可编译但不发布的
  `cuckoo4j-samples` application，包含 LangChain4j 与 AgentScope 示例。
- 新增 `NetworkEgressPolicy`，可选启用 DNS 感知的 Provider 出口校验、私网/保留地址拒绝与逐跳
  重定向校验。

### 变更

- LangChain4j 工具改为委托共享的 `CuckooMediaOperations`，原有
  `cn.tolim.cuckoo4j.langchain4j` 类型继续作为兼容门面保留。
- AgentScope 工具将审批拒绝映射为 `ToolResultState.DENIED`，其他 JSON 错误映射为
  `ToolResultState.ERROR`；可选参数显式标记，并只注册白名单工具，即使目标 Toolkit 禁止删除
  工具，白名单仍保持 fail-closed。
- 向量工具改为接收文本数组，句子内部的逗号不会再改变 embedding 输入数量；LangChain4j 保留
  旧的字符串重载以维持源码兼容。
- LangChain4j schema 将宽高比、分辨率、音色与 options 参数标记为可选；白名单中的空名称会快速
  失败。
- Agent 工具描述现在直接列出 `options_json` 支持字段，包括预算、压缩、引用与 Provider/模型偏好，
  模型无需再猜测策略 JSON 结构。
- Agent 工具 JSON 默认返回脱敏摘要，不包含完整提示词、片段、向量输入文本与本地绝对路径。
  可信开发者流程可通过 `"detail":"detail"` 获取完整视图；LangChain4j 与 AgentScope 适配器新增
  `executePlan` / `cuckoo4j_execute_plan`。
- Javadoc 构建启用 `Xdoclint:all,-missing`；BOM 与 samples 纳入标准构建，但 samples 不发布。
- OpenAI-compatible 异步图像/语音调用改用共享守护虚拟线程执行器，不再占用 common fork-join
  池的载体线程等待轮询；视频任务进入终态后会从 Provider 的内存元数据表中移除。
- `ProcessCommandExecutor` 默认每个 stdout/stderr 最多保留 8 MiB；超出部分继续排空但不占用
  内存，子进程不会因此阻塞，并提供可配置构造函数以收紧内存上限。
- GitHub Packages 发布前先执行 clean build 与测试。
- Release 与 GitHub Packages 工作流在验证前安装 FFmpeg；发布说明只提取对应版本的 changelog
  段落，Maven Central 认证失败会立即终止，且 GitHub Release 仅在包发布成功后创建。
- Release 工作流在创建 GitHub Release 后，将对应版本的中文变更摘要、Maven Central BOM 与
  Release 链接以飞书卡片发送到群；通过 `FEISHU_WEBHOOK_URL` 配置自定义机器人。

### 安全

- Agent 工具引用默认拒绝本地/自定义 scheme 与指向非公网字面量 IP 的地址；应用需显式传入
  `ReferenceAccessPolicy.allowAll()` 或自定义策略才能开启。`remoteOnly()` 有意不解析 DNS，
  高安全场景还应配置主机白名单与网络出口控制。
- Provider 可显式启用 `NetworkEgressPolicy.publicOnly()`，拒绝解析到回环、私网、链路本地、
  组播或保留地址的 DNS 结果，并逐跳校验重定向。JDK `HttpClient` 在建连时会再次解析 DNS，
  因此面对 DNS 重绑定仍应使用受控出口代理或防火墙。

## [0.1.0] - 2026-11-27

初始开发快照。

### 新增

- 契约优先的领域模型：视频、图像、音频、向量意图，能力、计划、Provider/媒体 SPI 与密封异常。
- 能力匹配：`EXACT` / `ADJUSTABLE` / `UNSUPPORTED` 三态、`PlanningPreference` 选择与可插拔
  `ModelSelector`。
- 规划引擎：时间压缩、递归分片、提示词预算压缩、参考素材调和、成本基线、实际估算与可审计的
  `Degradation` 记录。
- `Cuckoo4j` 门面与默认执行管线：视频提交/查询、图像生成、语音生成与 Embedding。
- 成本台账、执行跟踪、工作区清理、原子写入与 artifact SHA-256 属性。
- 单一通用 `cuckoo4j-provider` 模块：OpenAI-compatible 协议，不内置模型目录、价格、音色或提示词。
- Provider 开发者配置：`EndpointPaths`、`AsyncTaskSpec`、multipart 图像编辑、`AssetUploader`、
  `referenceUrlsField`、`negativePromptField`、`SecretProvider`、`DownloadPolicy` 与自定义
  `HttpClient`。
- 图像与语音 Provider 的非阻塞 `generateAsync()` 入口，可配置异步执行器与提交/轮询/下载流程。
- Provider 安全：请求时解析并脱敏 secret、API 端点与下载的 scheme/host 策略、有界 API 响应、
  流式下载大小限制、重定向校验与原子 artifact 写入。
- FFmpeg 视频后处理：重定时、裁剪、帧率、缩放、裁切、补边、音轨混合、响度归一化、重采样、
  ToneMap、HDR `VideoEncodingProfile`、可变帧率、烧录/软字幕、交叉淡化拼接与光流插帧。
- FFmpeg 音频后处理：atempo 与可选 rubberband 变调不变速、去静音、响度归一化、重采样、声道布局、
  样本峰值与过采样真峰值限制、拼接。
- ImageIO 图像后处理：缩放、裁切、补边、EXIF 自动旋转、ICC 配置应用与 SmartCrop；内置
  center/entropy，并提供 `SmartCropFocus` SPI。
- LangChain4j 集成：规划/评估/生成工具、类型化工具选项、成本审批策略、带 ChatMemory/Guardrail/
  工具白名单的 Assistant 工厂，以及确定性媒体 ChatModel。
- 可选 Spring Boot 4 Starter：自动配置、属性、Provider 注册、媒体处理器、管线门面、执行跟踪、
  工作区清理调度与只读 `cuckoo4j` Actuator 端点。
- 英文与中文 README、参与贡献指南、变更日志与 NOTICE。
- GitHub Actions CI、Maven Central 发布与 GitHub Packages 发布工作流。
- Apache License 2.0 与项目 Logo。

### 变更

- 图像与语音 Provider 新增非阻塞 `generateAsync()`，同时保留同步 `generate()` 便捷方法。
- `DownloadPolicy` 现在除下载与引用外，也约束 API 控制端点与重定向目标，并新增
  `maxApiResponseBytes`。
- `AssetUploader` 可通过 `referenceUrlsField` 一次配置启用；`negativePromptField` 支持可配置的
  图像/视频 negative prompt。
- `VideoEncodingProfile` 新增显式 HDR 10-bit HEVC 输出；软字幕延迟到最终封装 pass；
  `TruePeakLimitOversampled` 与 `SmartCropFocus` 扩展媒体质量能力。

### 安全

- 不内置默认模型 ID、模型目录、价格或提示词内容。
- Provider 错误信息会脱敏 secret 与敏感 Header。
- `DownloadPolicy` 应用于 API 控制端点、重定向、artifact 下载与 HTTP(S) 引用。
- 工作区写入为原子操作；生成的 artifact 暴露 SHA-256 校验和。
