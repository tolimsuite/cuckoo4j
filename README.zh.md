<p align="center">
  <img src="assets/cuckoo4j.svg" alt="cuckoo4j" width="128">
</p>

<h1 align="center">cuckoo4j</h1>

<p align="center">
  <strong>多模态生成规划、压缩与成本控制。</strong>
</p>

<p align="center">
  一个 Java 25 库：把开发者请求的视频、音频、图片或向量翻译成可审计的生成计划，<br>
  通过协议适配器执行，并在本地完成媒体后处理 —— 不内置模型、价格或提示词。
</p>

<p align="center">
  <a href="LICENSE"><img alt="License: Apache-2.0" src="https://img.shields.io/badge/license-Apache--2.0-blue.svg"></a>
  <img alt="Java 25" src="https://img.shields.io/badge/Java-25-orange.svg">
  <img alt="Gradle 9.9" src="https://img.shields.io/badge/Gradle-9.9-02303A.svg">
  <img alt="LangChain4j 1.23" src="https://img.shields.io/badge/LangChain4j-1.23-6A5ACD.svg">
  <img alt="AgentScope 2.0.5" src="https://img.shields.io/badge/AgentScope-2.0.5-4B8BBE.svg">
  <img alt="Spring Boot 4.2" src="https://img.shields.io/badge/Spring_Boot-4.2-6DB33F.svg">
  <img alt="Version 0.1.1" src="https://img.shields.io/badge/version-0.1.1-success.svg">
</p>

<p align="center">
  <a href="README.md">English</a> · <a href="README.zh.md"><strong>简体中文</strong></a>
</p>

<p align="center">
  <a href="#安装">安装</a> ·
  <a href="#快速开始">快速开始</a> ·
  <a href="#架构">架构</a> ·
  <a href="CONTRIBUTING.zh.md">参与贡献</a> ·
  <a href="CHANGELOG.zh.md">变更日志</a> ·
  <a href="LICENSE">许可证</a>
</p>

## cuckoo4j 是什么

cuckoo4j 是一个**面向开发者的库**，不是模型服务。它不训练、不托管，也不内置任何模型目录、
模型 ID、价格表、声音列表或提示词文本。应用负责提供 `ModelCapabilities`、`CostProfile` 和
所有提示词；cuckoo4j 把这些信息翻译成确定、可检查的生成计划，再通过一个或多个 Provider
适配器执行。

它以 Java 依赖库的形式嵌入应用。核心不会启动服务器、不会暴露 HTTP 端点，也不要求 Spring。
可选的 Spring Boot Starter 只负责装配应用提供的 Bean。

## 为什么选择 cuckoo4j

- **能力由开发者定义。** 模型、能力、价格、音色、端点与提示词全部由应用提供，没有隐藏的厂商目录与默认提示词。
- **计划可审计。** 每份计划记录约束检查、选中的模型与 Provider、片段布局、提示词计划、成本估算、
  基线成本以及每一次质量降级。
- **压缩显式可控。** 时间拉伸、递归分片、提示词预算、参考素材裁剪和分辨率降级都是 opt-in 策略，
  不会静默改变请求。
- **只做通用协议适配。** `cuckoo4j-provider` 实现通用 OpenAI-compatible 协议；其他协议直接实现
  契约中的 Provider SPI，不需要新增固定厂商模块。
- **本地完成媒体处理。** FFmpeg 视频/音频处理与 ImageIO 图像处理都是一等公民，并产出确定性
  artifact、校验和与原子写入结果。
- **生产基础设施。** Secret 解析、出站 HTTP 策略、TLS/代理注入、工作区保留、执行跟踪、成本台账
  与 Spring Boot Actuator 均已提供。

## 架构

```text
                         ┌───────────────────────────────┐
  应用         ────────▶ │ cuckoo4j-core                 │
                         │ 规划 · 压缩 · 成本             │
                         │ 管线 · 执行跟踪                │
                         └───────┬───────────────┬───────┘
                                 │               │
                 ┌───────────────▼───┐       ┌───▼──────────────────────┐
                 │ cuckoo4j-provider │       │ cuckoo4j-media-*         │
                 │ OpenAI-compatible │       │ video · audio · image    │
                 │ 协议适配器         │       └───────────┬──────────────┘
                 └───────────────────┘                   │
                                                ┌────────▼────────┐
                                                │ cuckoo4j-       │
                                                │ foundation      │
                                                │ FFmpeg · 文件   │
                                                └─────────────────┘

  稳定契约与 SPI：cuckoo4j-contract
  共享 Agent 工具：cuckoo4j-ai-tools
  可选集成：        cuckoo4j-langchain4j · cuckoo4j-agentscope ·
                    cuckoo4j-spring-boot-starter
```

`cuckoo4j-core` 依赖 `cuckoo4j-contract`；媒体模块依赖 `cuckoo4j-foundation`，后者依赖
`cuckoo4j-contract`；LangChain4j 与 AgentScope 桥接模块依赖 `cuckoo4j-core` 和
`cuckoo4j-ai-tools`。共享模块提供框架无关的工具选项、成本审批策略、JSON 视图与媒体操作；
Starter 聚合 `contract`、`core`、`foundation`、三个媒体模块与 LangChain4j；
`cuckoo4j-provider` 属于协议适配器而非应用运行时，因此保持显式可选依赖。

## 仓库结构

| 模块 | 用途 |
| --- | --- |
| `cuckoo4j-contract` | 零依赖领域模型、能力、意图、计划、Provider/媒体 SPI 与异常 |
| `cuckoo4j-core` | 能力匹配、规划、提示词压缩、时序求解、成本估算、执行编排 |
| `cuckoo4j-foundation` | 共享 FFmpeg 进程执行与媒体文件工具 |
| `cuckoo4j-provider` | 通用 OpenAI-compatible 协议适配器与开发者模型/端点配置 |
| `cuckoo4j-media-video` | FFmpeg 视频后处理、音轨混合、HDR 与编码配置 |
| `cuckoo4j-media-audio` | FFmpeg 音频后处理、变调不变速、响度、真峰值与声道布局 |
| `cuckoo4j-media-image` | ImageIO/Java2D 缩放、裁切、补边、EXIF、ICC 与智能裁切 |
| `cuckoo4j-ai-tools` | 框架无关的工具选项、成本审批、JSON 视图与媒体操作，供各 Agent 桥接共享 |
| `cuckoo4j-langchain4j` | LangChain4j 工具、Assistant 工厂、媒体内容映射与媒体 ChatModel |
| `cuckoo4j-agentscope` | 原生 AgentScope 工具、Toolkit 工厂与只读工具元数据 |
| `cuckoo4j-bom` | 统一 cuckoo4j 模块与 Jackson 版本的已发布 platform |
| `cuckoo4j-samples` | 可编译的 LangChain4j 与 AgentScope 示例，不发布 |
| `cuckoo4j-spring-boot-starter` | 可选 Spring Boot 自动配置、Actuator 端点与工作区清理 |
| `cuckoo4j-media` | 聚合目录，本身不含源码 |
| `gradle/libs.versions.toml` | 依赖版本唯一来源 |
| `assets/cuckoo4j.svg` | 项目 Logo |

## 环境要求

- JDK 25
- Gradle Wrapper 9.9（仓库自带）
- 媒体后处理需要本机安装 FFmpeg；只做规划时不需要
- 使用本库不需要应用服务器或数据库

## 安装

```groovy
dependencies {
    implementation platform('cn.tolim:cuckoo4j-bom:0.1.1')
    implementation 'cn.tolim:cuckoo4j-core'
    implementation 'cn.tolim:cuckoo4j-foundation'
    implementation 'cn.tolim:cuckoo4j-provider'
    implementation 'cn.tolim:cuckoo4j-media-video'
    implementation 'cn.tolim:cuckoo4j-media-audio'
    implementation 'cn.tolim:cuckoo4j-media-image'
}
```

可选集成：

```groovy
// LangChain4j 工具与 Assistant 工厂
implementation 'cn.tolim:cuckoo4j-langchain4j'

// AgentScope 原生工具
implementation 'cn.tolim:cuckoo4j-agentscope'

// Spring Boot 4 自动配置
implementation 'cn.tolim:cuckoo4j-spring-boot-starter'
```

推荐通过 BOM 消费已发布模块。`cuckoo4j-samples` 是仓库内可构建的示例模块，有意不发布。

## 快速开始

### 1. 只做规划

```java
import cn.tolim.cuckoo4j.contract.capability.*;
import cn.tolim.cuckoo4j.contract.intent.*;
import cn.tolim.cuckoo4j.contract.plan.*;
import cn.tolim.cuckoo4j.contract.provider.MediaProvider;
import cn.tolim.cuckoo4j.core.planning.DefaultPlanningEngine;
import cn.tolim.cuckoo4j.core.registry.DefaultProviderRegistry;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;

VideoCapability capability = VideoCapability.standard(
        DurationRange.ofSeconds(4, 15),
        Set.of(AspectRatio.WIDESCREEN_16_9),
        Set.of(Resolution.HD_720, Resolution.FHD_1080),
        Set.of(VideoCapability.Feature.TEXT_TO_VIDEO,
                VideoCapability.Feature.NATIVE_AUDIO),
        2, 1, Duration.ofSeconds(5));

ModelCapabilities model = ModelCapabilities.video("demo", "video-15", capability,
        CostProfile.of("USD", Map.of(
                CostUnit.GENERATED_SECOND, new BigDecimal("0.10"),
                CostUnit.REQUEST, new BigDecimal("0.05"))));

MediaProvider provider = new MediaProvider() {
    public String providerId() { return "demo"; }
    public String displayName() { return "Demo"; }
    public List<ModelCapabilities> capabilities() { return List.of(model); }
};

DefaultProviderRegistry registry = new DefaultProviderRegistry();
registry.register(provider);
DefaultPlanningEngine planner = new DefaultPlanningEngine(registry);

VideoIntent intent = VideoIntent.of(
        "赛博朋克城市雨夜，镜头快速推进",
        30,
        VideoFormat.widescreen1080p(false));

VideoGenerationPlan plan = (VideoGenerationPlan) planner.plan(intent);

System.out.println(plan.segments().size());                  // 1
System.out.println(plan.segments().getFirst().generatedDuration()); // PT15S
System.out.println(plan.segments().getFirst().stretchFactor());      // 2.0
System.out.println(plan.cost().baseline());                  // 3.100000
System.out.println(plan.cost().actual());                    // 1.550000
System.out.println(plan.degradations());                     // 拉伸、时长调整等
```

模型无法直接生成 30 秒视频，默认策略允许 **2x 慢放**：计划请求一个 15 秒片段，再由 FFmpeg
在本地拉伸到 30 秒。计划会明确记录 `generatedDuration` 与 `stretchFactor`。成本基线按未压缩的
两段生成计算，实际成本按一段生成加本地后处理计算。

### 2. 执行与本地后处理

```java
import cn.tolim.cuckoo4j.core.Cuckoo4j;
import cn.tolim.cuckoo4j.media.FfmpegCommandExecutor;
import cn.tolim.cuckoo4j.media.video.FfmpegVideoPostProcessor;
import cn.tolim.cuckoo4j.media.audio.FfmpegAudioPostProcessor;
import cn.tolim.cuckoo4j.media.image.ImageIoPostProcessor;

Cuckoo4j cuckoo = Cuckoo4j.builder()
        .provider(provider)
        .videoPostProcessor(new FfmpegVideoPostProcessor(FfmpegCommandExecutor.create()))
        .audioPostProcessor(new FfmpegAudioPostProcessor(FfmpegCommandExecutor.create()))
        .imagePostProcessor(new ImageIoPostProcessor())
        .build();

PipelineResult result = cuckoo.execute(intent);

result.artifacts().forEach(System.out::println);
result.providerTaskIds();
result.cost();          // baseline / actual / savings
cuckoo.costReport();    // 所有已执行请求的台账
```

`Cuckoo4j` 同时暴露 `plan`、`execute(GenerationPlan)`、`assess`、`costReport` 与
`workDirectory`。生成文件默认写入临时工作目录；可通过 `workDirectory(Path)` 指定持久目录。

### 3. 配置通用 Provider

只有一个 Provider 模块。它实现通用 OpenAI-compatible 协议，不绑定任何厂商：模型列表、
providerId、baseUrl、额外 Header 与输出目录全部由应用传入。

```java
import cn.tolim.cuckoo4j.provider.OpenAiCompatibleConfig;
import cn.tolim.cuckoo4j.provider.OpenAiCompatibleProvider;
import java.nio.file.Path;

ModelCapabilities gatewayModel = ModelCapabilities.video(
        "my-gateway", "my-video-model", capability,
        CostProfile.of("USD", Map.of(CostUnit.GENERATED_SECOND, new BigDecimal("0.10"))));

OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
        OpenAiCompatibleConfig.builder()
                .apiKey(System.getenv("GATEWAY_API_KEY"))
                .providerId("my-gateway")
                .displayName("My Gateway")
                .baseUrl("https://gateway.example/v1")
                .models(List.of(gatewayModel))
                .additionalHeaders(Map.of("X-Route", "media"))
                .outputDirectory(Path.of("artifacts/gateway"))
                .build());
```

- 覆盖视频、图像、语音与 Embedding 端点。
- 请求只使用 `request.modelId()`，不存在任何内置模型目录。
- `providerOptions` 会合并到协议 payload。
- 图片尺寸按请求透传；音色必须由请求或 Provider option 显式提供。
- 其他协议直接实现 `cuckoo4j-contract` 中的 Provider SPI，不需要新增固定厂商模块。

## 核心概念

### 能力匹配

每个 `ModelCapabilities` 条目声明一种模态的能力。规划器报告三种状态：

| 状态 | 含义 |
| --- | --- |
| `EXACT` | 模型原样满足请求 |
| `ADJUSTABLE` | 通过显式策略调整后可以满足 |
| `UNSUPPORTED` | 没有任何允许的适配可以满足 |

`PlanningPreference` 在可行计划之间选择：`COST_FIRST`、`EXACT_FIRST`、`FEWEST_SEGMENTS` 或
`BALANCED`。也可注入自定义 `ModelSelector` 替换默认选择策略。

### 成本与降级

计划的 `CostEstimate` 包含基线、实际、节省比例，以及 `Degradation` 列表。成本完全来自开发者提供的
`ModelCapabilities.costProfile()`，cuckoo4j 不提供默认价格。`CostLedger` 记录执行请求，计划本身
是成本估算与降级决策的可审计依据。

### 压缩语义

`CompressionPolicy` 明确控制可妥协范围：

| 字段 | 含义 |
| --- | --- |
| `enabled` | 结构压缩总开关 |
| `promptCompression` / `promptBudgetCharacters` | 按预算裁剪开发者提供的提示词文本 |
| `temporalStretch` | 先生成较短片段，再本地拉伸 |
| `recursiveSplit` | 把请求拆成多个生成片段 |
| `maxSlowdownFactor` / `maxSpeedupFactor` | 本地最大慢放/加速倍数 |
| `maxSegments` | 最大生成片段数 |
| `assetReduction` | 超过 Provider 参考素材限制时丢弃素材 |
| `audioDrop` | 模型无原生音频时输出静音 |
| `resolutionDowngrade` | 改变分辨率/宽高比并本地完成 |
| `injectMotionCues` | 时间压缩时允许追加开发者提供的 motion cues |
| `preserveNegativePrompt` | 在提示词计划中保留开发者的 negative prompt |

预置：`exactOnly()`、`balanced()`、`costFirst()`。每一次质量妥协都会产生 `Degradation` 记录，
cuckoo4j 不会静默改变请求。

## 媒体质量操作

所有高级操作都是显式 opt-in 的 `PostProcessOperation`，规划器不会自动注入：

| 媒体 | 操作 |
| --- | --- |
| 视频 | `ToneMap`、`SetVariableFrameRate`、`BurnSubtitles`（烧录或软字幕）、`Crossfade`、`MotionInterpolation` |
| 音频 | `RubberbandRetime`、`RemoveSilence`、`TruePeakLimit`、`TruePeakLimitOversampled`、`ChannelLayout` |
| 图像 | `AutoOrient`、`ApplyIccProfile`、`SmartCrop` |

- `VideoEncodingProfile` 控制编码：`h264()` 是向后兼容的 SDR 默认值；`hevc10BitHdr()` 输出
  HEVC Main10、10-bit、BT.2020/PQ 与 `hvc1`。通过
  `new FfmpegVideoPostProcessor(ffmpeg, VideoEncodingProfile.hevc10BitHdr())` 启用。
- 软字幕延迟到最终封装 pass 再 mux（`mov_text`），后续重编码不会丢失字幕轨道；烧录字幕仍在
  滤镜链中执行。
- `RubberbandRetime` 需要 FFmpeg 编译时启用 `librubberband`。不可用时明确失败；可用
  `new FfmpegAudioPostProcessor(ffmpeg, true)` 显式允许 atempo fallback，并在 artifact 属性
  `cuckoo4j.rubberbandFallback=atempo` 中标记。
- `TruePeakLimitOversampled` 先过采样再 `alimiter` 限幅，最后回到目标输出采样率；
  `TruePeakLimit` 仍基于 `alimiter` 样本峰值。
- `SmartCrop` 内置 `center` 与 `entropy`，并可通过 `SmartCropFocus` SPI 注入自定义策略：
  `new ImageIoPostProcessor(Map.of("faces", strategy))`。

## Provider 协议扩展

单一 `cuckoo4j-provider` 模块提供以下开发者配置点，全部 opt-in：

- **路径模板。** `EndpointPaths` 可配置视频提交/查询/内容、图像生成/编辑、语音、Embedding 以及
  异步 image/TTS 的路径；`{taskId}` 占位符会按请求编码。
- **Multipart 图像编辑。** 带参考素材的图片请求使用可配置的 multipart 编辑端点，支持本地文件与
  HTTP(S) 引用。
- **素材上传。** `AssetUploader` 把本地参考素材发布成 HTTP URL；框架不内置 S3/OSS。可通过
  `.referenceUrlsField("reference_images")` 配置一次后自动上传，也可用请求级
  `providerOptions["cuckoo4j.referenceUrlsField"]` 覆盖。
- **异步图片/TTS。** `AsyncTaskSpec` 配置提交/查询路径、task id/status/result 的 JSON Pointer、
  成功/失败状态、轮询间隔与超时。`generate()` 是同步便捷入口；`generateAsync()` 返回
  `CompletableFuture`，在配置的 `asyncExecutor` 上完成提交/轮询/下载，不阻塞调用线程。
- **Negative prompt。** `.negativePromptField("negative_prompt")` 指定图像或视频请求的
  `negativePrompt` 写入字段；适配器不会猜测厂商字段名。
- **出站 HTTP 策略。** `DownloadPolicy` 对 API 控制端点、重定向目标、artifact 下载与 HTTP(S)
  引用统一应用 scheme/host 规则；`maxBytes` 限制下载大小，`maxApiResponseBytes` 限制 JSON API
  响应大小。

```java
OpenAiCompatibleProvider provider = new OpenAiCompatibleProvider(
    OpenAiCompatibleConfig.builder()
        .apiKey(key)
        .baseUrl("https://gateway.example/v1")
        .models(List.of(model))
        .endpointPaths(EndpointPaths.builder()
                .imageEditPath("/media/images/edit")
                .asyncImageSubmitPath("/tasks/image")
                .asyncImageFetchPathTemplate("/tasks/image/{taskId}")
                .build())
        .asyncImage(AsyncTaskSpec.builder()
                .resultUrlPointer("/output/url")
                .build())
        .assetUploader((localFile, contentType, providerId) -> objectStore.publish(localFile))
        .referenceUrlsField("reference_images")
        .negativePromptField("negative_prompt")
        .asyncExecutor(Executors.newVirtualThreadPerTaskExecutor())
        .build());
```

## Spring Boot Starter（可选）

```yaml
cuckoo4j:
  work-directory: ./artifacts
  provider-timeout: 15m
  poll-interval: 3s
  workspace-retention: 7d
  cleanup-on-startup: false
  workspace-cleanup-interval: 1h
  media:
    enabled: true                          # FFmpeg 视频/音频处理
    image-enabled: true                    # ImageIO 处理可独立开关
    ffmpeg-path: /usr/local/bin/ffmpeg     # 留空则查找 PATH
  langchain4j:
    system-message: ""                     # 由开发者填写；留空不发送系统提示
    tool-whitelist: []                     # 空表示暴露全部工具
    auto-approve-max-cost: 0.50            # 省略则默认只允许零成本计划
    auto-approve-currency: USD

management:
  endpoints:
    web:
      exposure:
        include: cuckoo4j                  # 只读能力矩阵 / 成本 / 运行中执行
```

Starter 自动装配：

- `DefaultProviderRegistry`、`DefaultPlanningEngine`、`InMemoryCostLedger`
- `FfmpegCommandExecutor` 与视频/音频/图像后处理器
- `DefaultMediaPipeline` 与 `Cuckoo4j` 门面
- `InMemoryPipelineExecutionTracker` 与 `WorkspaceJanitor`
- 应用提供的每个 `MediaProvider` Bean
- `CuckooMediaTools`，默认成本策略为安全的 `freeOnly()`
- 当容器中恰好有一个 LangChain4j `ChatModel` 时，可选创建 `CuckooAssistant`
- 只读 `cuckoo4j` Actuator 端点：能力矩阵、成本汇总、运行中执行

Starter 不会创建任何厂商 Provider 或模型目录。

## LangChain4j

```java
import cn.tolim.cuckoo4j.langchain4j.*;

CuckooMediaTools tools = new CuckooMediaTools(cuckoo.planner(), cuckoo);

CuckooAssistant assistant = CuckooAssistantFactory.create(
        chatModel,
        tools,
        "这里填写应用自己的系统提示词"); // cuckoo4j 不提供默认提示词

String answer = assistant.answer("帮我规划一个 30 秒的赛博朋克追车视频");
```

工具集包含：

- 规划：`planVideo` / `planVideoWithOptions`、`planAudio` / `planAudioWithOptions`、
  `planImage` / `planImageWithOptions`、`planVector`
- 评估：`assessVideo`、`assessAudio`、`assessImage`、`assessVector`
- 生成：`generateVideo` / `generateVideoWithOptions`、`generateAudio` /
  `generateAudioWithOptions`、`generateImage` / `generateImageWithOptions`
- 计划执行：`executePlan`
- 查询：`capabilities`、`costReport`

工具默认返回脱敏 JSON 摘要，包含 Provider/模型、生成时长、拉伸倍数、片段数、成本、降级项、
artifact 文件名，以及用于审计关联的 `planId`。摘要不包含完整提示词、片段明细与本地绝对路径。
可信开发者流程如需完整提示词、片段与本地路径，可在 `...WithOptions` 规划/生成工具的 options
JSON 中传入 `"detail":"detail"`。通过 options JSON 提供的引用会先经过
`ReferenceAccessPolicy` 校验，默认只接受公网 HTTP(S) URL，并拒绝本地主机名与字面量回环、
私网、链路本地、组播和保留 IP。可通过
`ReferenceAccessPolicy.remoteOnly(Set.of("cdn.example.com", "*.assets.example.com"))` 增加主机
白名单。如需允许本地 `file:` 引用，确认可达文件范围后，以第四个构造参数传入
`ReferenceAccessPolicy.allowAll()` 或自定义策略。`remoteOnly()` 不解析 DNS；高安全场景应同时
配置网络出口控制。向量工具接收文本数组，单条文本中的逗号不会再改变 embedding 输入数量。
生成工具执行前会经过 `CostApprovalPolicy`，默认只允许零成本计划。`CuckooAssistantFactory`
接受开发者提供的 ChatMemory、ChatMemoryProvider、InputGuardrail、OutputGuardrail 与工具白名单。
生成工具还接受可选 `requestKey`：同一 key 与同一参数会等待或重放第一次结果，包括可能已经
产生费用的 Provider 失败，因此同一进程内的超时重试不会重复计费；若要有意重试，请换新 key。
规划默认写入 `InMemoryPlanStore`（15 分钟 TTL、最多 1024 条）；多实例审批交接可在第五个构造
参数传入共享 `PlanStore`。收到 `approval-required` 后可调用 `executePlan(planId)`，对同一份
已存计划重新审批并执行；成功执行会消费该计划。

`CuckooMediaChatModel` 是确定性的媒体 ChatModel 适配器：把 `String -> MediaIntent` 映射函数接到
规划/执行管线，返回 `AiMessage`。它适合工具链和测试，不是通用大模型。

## AgentScope

```java
import cn.tolim.cuckoo4j.agentscope.CuckooAgentScopeToolkit;
import cn.tolim.cuckoo4j.agentscope.CuckooAgentScopeTools;
import cn.tolim.cuckoo4j.ai.CostApprovalPolicy;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.model.Model;
import io.agentscope.core.tool.Toolkit;

import java.math.BigDecimal;

CuckooAgentScopeTools tools =
        new CuckooAgentScopeTools(cuckoo.planner(), cuckoo,
                CostApprovalPolicy.upTo(new BigDecimal("0.50"), "USD"));
Toolkit toolkit = CuckooAgentScopeToolkit.create(tools);

Model chatModel = applicationModel(); // 应用提供的 AgentScope 模型
ReActAgent agent = ReActAgent.builder()
        .name("media-assistant")
        .sysPrompt(applicationSystemPrompt) // cuckoo4j 不提供默认提示词
        .model(chatModel)
        .toolkit(toolkit)
        .build();
```

`applicationModel()` 与 `applicationSystemPrompt` 是由应用提供的占位符；cuckoo4j 不提供模型客户端
或系统提示词。

桥接模块注册原生 AgentScope `@Tool` 方法，工具名采用 snake_case 并统一加前缀：

- 规划：`cuckoo4j_plan_video` / `cuckoo4j_plan_video_with_options`、
  `cuckoo4j_plan_audio` / `cuckoo4j_plan_audio_with_options`、
  `cuckoo4j_plan_image` / `cuckoo4j_plan_image_with_options`、`cuckoo4j_plan_vector`
- 评估：`cuckoo4j_assess_video`、`cuckoo4j_assess_audio`、`cuckoo4j_assess_image`、
  `cuckoo4j_assess_vector`
- 生成：`cuckoo4j_generate_video` / `cuckoo4j_generate_video_with_options`、
  `cuckoo4j_generate_audio` / `cuckoo4j_generate_audio_with_options`、
  `cuckoo4j_generate_image` / `cuckoo4j_generate_image_with_options`
- 计划执行：`cuckoo4j_execute_plan`
- 查询：`cuckoo4j_capabilities`、`cuckoo4j_cost_report`

只读工具同时声明 `readOnly = true` 与 `concurrencySafe = true`。六个生成工具均声明
`concurrencySafe = false`，避免模型在一次响应中并行发起多笔计费请求；同时声明
`timeoutManaged = true`，让已配置的 Provider 超时生效，而不是 AgentScope 的默认工具超时。
生成仍可能较慢，不要盲目重试，因为重试可能再次产生费用。

`CuckooAgentScopeToolkit.create(tools, allowedToolNames)` 先在暂存 Toolkit 中注册，再只注册允许
的工具。因此即使目标 Toolkit 禁止删除工具，白名单仍保持 fail-closed。未知、null 或空白名称
会快速失败，不会退化成暴露全部工具。

工具结果是紧凑的 JSON `ToolResultBlock`。审批拒绝设置 `ToolResultState.DENIED`；非法参数与
其他归一化后的 cuckoo4j 失败设置 `ToolResultState.ERROR`；成功结果设置 `SUCCESS`。JSON 正文
仍会返回，Agent 循环可继续处理。

生成工具在规划后、调用 Provider 前检查 `CostApprovalPolicy`。双参数构造函数默认使用
`freeOnly()`，因此计费计划会返回 `approval-required` JSON error，直到应用显式提供
`upTo(...)` 等额度策略或自定义审批策略。`allowAll()` 仅用于可信原型。计划、生成结果与
`approval-required` JSON 都包含 `planId`。审批完成后调用 `cuckoo4j_execute_plan(plan_id)` 或
`CuckooMediaOperations.executePlan(planId)`，会针对同一份已存计划重新应用当前审批策略并执行；
成功执行会消费该计划。默认计划存储是进程内 15 分钟、最多 1024 条的 `InMemoryPlanStore`；
若审批由其他进程完成，请提供共享 `PlanStore`。

生成工具接受可选 `request_key`。相同 key 与相同工具参数会等待或重放第一次结果；该
at-most-once 语义覆盖可能已经产生费用的 Provider 失败，因此 Provider 失败后的有意重试必须换
新 key。key 与结果均限于当前进程，容量有界并在 30 分钟后过期。工具输出默认脱敏，不包含提示词、
片段或本地绝对路径；可信开发者流程可通过 `options_json` 的 `"detail":"detail"` 获取完整视图，
`execute_plan` 会保留规划时选择的 detail 级别。

通过 options JSON 提供的引用默认使用 `ReferenceAccessPolicy.remoteOnly()`。只有确认 Agent 可
访问相应本地文件与主机后，才应使用四参数构造函数配合
`ReferenceAccessPolicy.remoteOnly(allowedHosts)`、`ReferenceAccessPolicy.allowAll()` 或自定义
策略。默认策略会拒绝非公网字面量 IP，但有意不解析 DNS；高安全部署应配合网络出口控制。桥接
模块在版本目录中固定为 `io.agentscope:agentscope-core:2.0.5`。

## 安全与工作区

- **SecretProvider** 在请求时解析 API Key，配置对象无需保存明文；错误信息会脱敏已解析的 secret。
- **DownloadPolicy** 对 API 控制端点、重定向目标、artifact 下载与 HTTP(S) 引用应用 scheme/host
  规则。若设置 `allowedHosts`，需同时包含 Provider 网关主机与所有下载主机。
- **ReferenceAccessPolicy** 在调用 Provider 前校验由 LLM 选择的引用。LangChain4j 与 AgentScope
  工具默认只允许公网 HTTP(S)；本地/自定义 scheme、URL 内嵌凭据与字面量非公网 IP 均会被拒绝，
  本地访问需显式使用 `allowAll()` 或自定义策略。该策略有意不解析 DNS。
- **NetworkEgressPolicy** 提供可选的 DNS 感知 Provider 出口校验。通过
  `OpenAiCompatibleConfig` 的 `.egressPolicy(NetworkEgressPolicy.publicOnly())` 拒绝解析到回环、
  私网、链路本地、组播或保留 IPv4/IPv6 地址的主机，并逐跳校验重定向。默认仍为 `allowAll()`，
  以兼容本地 OpenAI-compatible 网关。JDK `HttpClient` 在建连时会再次解析 DNS，因此这不是完整的
  DNS 重绑定防护；受控代理或防火墙仍是最终边界。
- **TLS/代理** 通过 `.httpClient(...)` 注入开发者自己的 `HttpClient`。
- **原子写入与校验和。** `WorkspaceFiles.writeAtomic` 与 `WorkspaceFiles.sha256` 可用于自定义管线；
  生成的 artifact 带 `cuckoo4j.sha256` 属性。
- **工作区保留。** `WorkspaceJanitor` 清理过期普通文件，不跟随符号链接。Spring 中可用
  `cleanup-on-startup` 与 `workspace-cleanup-interval` 控制可选调度。

## 构建与测试

```bash
./gradlew clean build              # 编译、测试、包名检查、jar
./gradlew test                     # 全部模块测试
./gradlew checkPackageNames        # 包名前缀检查
./gradlew :cuckoo4j-samples:run    # 编译并运行无外部依赖的示例
```

Javadoc 任务使用 `Xdoclint:all,-missing`，公共 Javadoc 结构错误会直接导致构建失败。无需发布即可
检查 BOM POM：

```bash
./gradlew :cuckoo4j-bom:generatePomFileForMavenJavaPublication
```

本机安装 FFmpeg 后可启用真实 FFmpeg 集成测试：

```bash
CUCKOO4J_FFMPEG=/path/to/ffmpeg ./gradlew clean build --no-build-cache
```

测试不会访问真实厂商 API；Provider 测试使用 loopback JDK `HttpServer`。所有 Java 包名必须以
`cn.tolim.cuckoo4j.` 开头。

## 已知边界

- 模型能力与价格是应用提供的规划基线。生产环境请按厂商当前文档校准 `ModelCapabilities` 与
  `CostProfile`；成本是估算，不是账单。
- 参考素材调和当前实现「优先级保留 + 超限丢弃/音频超长丢弃」；自动抽关键帧、素材降采样与
  本地裁切后再编码上传不在 0.1 范围。
- 图像适配使用高质量重采样/裁切/补边，不包含生成式超分辨率。
- 媒体后处理依赖本机 FFmpeg；未安装时规划仍可用，执行需要本地处理的计划会明确失败。
- 0.1 版本不内置持久化成本台账、任务队列或分布式调度；`CostLedger` 与 `GenerationPipeline` 是扩展点。
- 计划存储与 request-key 缓存默认是进程内组件。多实例部署应提供共享 `PlanStore`，并在网关层
  增加幂等控制；内置 request-key 缓存容量有界，30 分钟后过期。
- 高级媒体操作都是 opt-in。HDR 输出需显式使用 `VideoEncodingProfile.hevc10BitHdr()`；软字幕只在
  最终封装 pass mux，若在处理器之外再次转码仍可能丢失；Rubberband 依赖 FFmpeg 编译选项；
  `TruePeakLimit` 仍基于 `alimiter` 样本峰值；内置 SmartCrop 只有 center/entropy，人脸/语义裁切
  需要实现 `SmartCropFocus`。
- `generateAsync()` 对调用方是非阻塞 API，`generate()` 仍是同步便捷方法；`negativePrompt` 仅在
  配置 `negativePromptField` 后发送。
- `NetworkEgressPolicy.publicOnly()` 会在每次请求前校验 DNS 结果，但无法把已校验地址固定到后续
  JDK 连接。应将其视为纵深防御，不能替代受限出口代理或防火墙。
- `WorkspaceJanitor` 不会自动调度；请由应用调度 `cleanup()`，或使用上述 Spring 配置。
- AgentScope 适配面向 `io.agentscope:agentscope-core:2.0.5`。AgentScope 的工具注解与
  `ToolResultBlock` API 仍在演进，升级时需复核桥接实现。Spring Starter 不会自动装配 AgentScope
  工具；请使用应用自己的 `PlanningEngine` 与 `GenerationPipeline` 手动构造。

## 参与贡献

提交 Pull Request 前请阅读 [CONTRIBUTING.zh.md](CONTRIBUTING.zh.md)。使用短生命周期分支与
Conventional Commits，依赖版本统一维护在 [`gradle/libs.versions.toml`](gradle/libs.versions.toml)。

## 安全

请勿在公开 Issue 中披露安全漏洞。请通过 <https://github.com/tolimsuite/cuckoo4j> 的私密安全公告，
或私下联系 TOLIM Technologies Pte. Ltd.，并提供复现步骤与受影响版本。禁止提交凭据、私钥或生产数据。

## 许可证

Copyright 2026 TOLIM Technologies Pte. Ltd.

本项目按 [Apache License, Version 2.0](LICENSE) 授权。除非遵守许可证，否则不得使用本项目。
署名信息见 [NOTICE](NOTICE)。
