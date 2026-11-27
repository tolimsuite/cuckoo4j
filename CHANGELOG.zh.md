# 变更日志

cuckoo4j 的重要变更记录在此。

## [Unreleased]

暂无变更。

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
