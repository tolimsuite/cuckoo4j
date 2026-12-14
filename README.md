<p align="center">
  <img src="assets/cuckoo4j.svg" alt="cuckoo4j" width="128">
</p>

<h1 align="center">cuckoo4j</h1>

<p align="center">
  <strong>Multimodal generation planning, compression and cost control.</strong>
</p>

<p align="center">
  A Java 25 library that turns a requested video, audio clip, image or embedding into an auditable<br>
  generation plan, executes it through protocol adapters and finishes the result locally — without<br>
  bundling models, prices or prompt text.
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
  <a href="README.md"><strong>English</strong></a> · <a href="README.zh.md">简体中文</a>
</p>

<p align="center">
  <a href="#installation">Installation</a> ·
  <a href="#quick-start">Quick start</a> ·
  <a href="#architecture">Architecture</a> ·
  <a href="CONTRIBUTING.md">Contributing</a> ·
  <a href="CHANGELOG.md">Changelog</a> ·
  <a href="LICENSE">License</a>
</p>

## What is cuckoo4j?

cuckoo4j is a **library for developers**, not a model service. It does not train, host or ship any
model catalog, model id, price table, voice list or prompt text. Applications provide
`ModelCapabilities`, `CostProfile` and all prompts; cuckoo4j turns them into a deterministic,
inspectable plan and executes that plan through one or more provider adapters.

It is meant to be embedded in a Java application. The core does not start a server, does not expose
HTTP endpoints and does not require Spring. The optional Spring Boot starter only wires application
beans together.

## Why cuckoo4j

- **Developer-owned capabilities.** Models, capabilities, prices, voices, endpoints and prompts are
  supplied by the application. There is no hidden vendor catalog and no default prompt.
- **Auditable planning.** Every plan records capability findings, selected model, provider, segment
  layout, prompt plan, estimated cost, baseline cost and each quality degradation.
- **Explicit compression.** Temporal stretch, recursive splitting, prompt budgeting, reference
  reduction and resolution downgrade are opt-in policy switches, never silent surprises.
- **One provider protocol adapter, not a vendor SDK.** `cuckoo4j-provider` implements the generic
  OpenAI-compatible shape; other protocols implement the contract SPIs directly.
- **Local finishing.** FFmpeg video/audio processing and ImageIO image processing are first-class
  post-processing steps with deterministic artifacts, checksums and atomic writes.
- **Production plumbing.** Secret resolution, outbound HTTP policy, TLS/proxy injection, workspace
  retention, execution tracking, cost ledger and Spring Boot Actuator support are built in.

## Architecture

```text
                         ┌───────────────────────────────┐
  Application ─────────▶ │ cuckoo4j-core                 │
                         │ planning · compression · cost  │
                         │ pipeline · execution tracking  │
                         └───────┬───────────────┬───────┘
                                 │               │
                 ┌───────────────▼───┐       ┌───▼──────────────────────┐
                 │ cuckoo4j-provider │       │ cuckoo4j-media-*         │
                 │ OpenAI-compatible │       │ video · audio · image    │
                 │ protocol adapter  │       └───────────┬──────────────┘
                 └───────────────────┘                   │
                                                ┌────────▼────────┐
                                                │ cuckoo4j-       │
                                                │ foundation      │
                                                │ FFmpeg · files  │
                                                └─────────────────┘

  Stable vocabulary and SPIs: cuckoo4j-contract
  Shared agent tool support:  cuckoo4j-ai-tools
  Optional integrations:      cuckoo4j-langchain4j · cuckoo4j-agentscope ·
                              cuckoo4j-spring-boot-starter
```

`cuckoo4j-core` depends on `cuckoo4j-contract`. Media modules depend on
`cuckoo4j-foundation`, which depends on `cuckoo4j-contract`. The LangChain4j and AgentScope bridges
depend on `cuckoo4j-core` and `cuckoo4j-ai-tools`, which holds the framework-neutral tool options,
cost approval policy, JSON views and media operations. The starter bundles `contract`, `core`,
`foundation`, the three media modules and LangChain4j; `cuckoo4j-provider` remains an explicit
opt-in because it is a protocol adapter rather than an application runtime.

## Repository layout

| Module | Purpose |
| --- | --- |
| `cuckoo4j-contract` | Dependency-free domain model, capabilities, intents, plans, provider/media SPIs and exceptions |
| `cuckoo4j-core` | Capability matching, planning, prompt compression, temporal solving, cost estimation, pipeline orchestration |
| `cuckoo4j-foundation` | Shared FFmpeg process execution and media file utilities |
| `cuckoo4j-provider` | Generic OpenAI-compatible protocol adapter and developer model/endpoint configuration |
| `cuckoo4j-media-video` | FFmpeg video post-processing, audio muxing, HDR and encoding profiles |
| `cuckoo4j-media-audio` | FFmpeg audio post-processing, retiming, loudness, true peak and channel layout |
| `cuckoo4j-media-image` | ImageIO/Java2D resize, crop, pad, EXIF, ICC and smart crop |
| `cuckoo4j-ai-tools` | Framework-neutral tool options, cost approval, JSON views and media operations shared by agent bridges |
| `cuckoo4j-langchain4j` | LangChain4j tools, assistant factory, media content mapper and media ChatModel |
| `cuckoo4j-agentscope` | Native AgentScope tools, toolkit factory and read-only tool metadata |
| `cuckoo4j-bom` | Published platform that aligns cuckoo4j module and Jackson versions |
| `cuckoo4j-samples` | Compile-only LangChain4j and AgentScope examples; not published |
| `cuckoo4j-spring-boot-starter` | Optional Spring Boot auto-configuration, Actuator endpoint and workspace cleanup |
| `cuckoo4j-media` | Aggregator directory; contains no source of its own |
| `gradle/libs.versions.toml` | Single source of dependency versions |
| `assets/cuckoo4j.svg` | Project logo |

## Requirements

- JDK 25
- Gradle Wrapper 9.9 (included)
- FFmpeg installed locally for media post-processing; planning works without it
- No application server or database is required to use the library

## Installation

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

Optional integrations:

```groovy
// LangChain4j tools and assistant factory
implementation 'cn.tolim:cuckoo4j-langchain4j'

// AgentScope native tools
implementation 'cn.tolim:cuckoo4j-agentscope'

// Spring Boot 4 auto-configuration
implementation 'cn.tolim:cuckoo4j-spring-boot-starter'
```

The BOM is the recommended way to consume released modules. `cuckoo4j-samples` is a buildable
example module in this repository and is intentionally not published.

## Quick start

### 1. Plan without executing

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
        "cyberpunk city in the rain, camera pushes forward",
        30,
        VideoFormat.widescreen1080p(false));

VideoGenerationPlan plan = (VideoGenerationPlan) planner.plan(intent);

System.out.println(plan.segments().size());                  // 1
System.out.println(plan.segments().getFirst().generatedDuration()); // PT15S
System.out.println(plan.segments().getFirst().stretchFactor());      // 2.0
System.out.println(plan.cost().baseline());                  // 3.100000
System.out.println(plan.cost().actual());                    // 1.550000
System.out.println(plan.degradations());                     // stretch, duration adjustment, ...
```

The model cannot generate 30 seconds directly. The default policy allows a **2x slowdown**, so the
plan requests one 15-second segment and stretches it locally. The plan records both the generated
duration and the stretch factor. The baseline is the cost of an uncompressed two-segment request;
the actual cost reflects one generated segment plus local post-processing.

### 2. Execute and post-process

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
cuckoo.costReport();    // ledger for all executed requests
```

`Cuckoo4j` also exposes `plan`, `execute(GenerationPlan)`, `assess`, `costReport` and
`workDirectory`. Generated files go to a temporary workspace by default; pass
`workDirectory(Path)` for a persistent directory.

### 3. Configure a generic provider

There is one provider module. It implements the generic OpenAI-compatible protocol and binds to no
vendor: model list, provider id, base URL, headers and output directory are all supplied by the
application.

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

- The adapter covers video, image, speech and embedding endpoints.
- Requests use only `request.modelId()`; there is no built-in model catalog.
- `providerOptions` entries are merged into the protocol payload.
- Image sizes are passed through; voice ids must come from the request or provider options.
- Other protocols implement the provider SPIs in `cuckoo4j-contract`; no vendor submodule is
  required.

## Core concepts

### Capability matching

Every `ModelCapabilities` entry declares a modality-specific capability. The planner reports:

| State | Meaning |
| --- | --- |
| `EXACT` | The model satisfies the request as-is |
| `ADJUSTABLE` | The request can be fitted by an explicit policy change |
| `UNSUPPORTED` | No permitted adaptation can satisfy the request |

`PlanningPreference` selects among feasible plans: `COST_FIRST`, `EXACT_FIRST`, `FEWEST_SEGMENTS`
or `BALANCED`. A custom `ModelSelector` can replace the default selection policy.

### Cost and degradation

A plan carries a `CostEstimate` with baseline, actual and savings, and a list of `Degradation`
records. Cost comes entirely from the developer-supplied `ModelCapabilities.costProfile()`;
cuckoo4j never supplies a default price. The `CostLedger` records executed requests, while the
plan remains the auditable source of truth for estimation.

### Compression semantics

`CompressionPolicy` makes every compromise explicit:

| Field | Meaning |
| --- | --- |
| `enabled` | Master switch for structural compression |
| `promptCompression` / `promptBudgetCharacters` | Trim developer-provided prompt text to a budget |
| `temporalStretch` | Generate a shorter clip and stretch it locally |
| `recursiveSplit` | Split a request into multiple generation segments |
| `maxSlowdownFactor` / `maxSpeedupFactor` | Maximum local retiming factors |
| `maxSegments` | Maximum number of generation segments |
| `assetReduction` | Drop references when a provider reference limit is exceeded |
| `audioDrop` | Emit silence when a model has no native audio |
| `resolutionDowngrade` | Change resolution/aspect ratio and finish locally |
| `injectMotionCues` | Allow developer-supplied motion cues during temporal compression |
| `preserveNegativePrompt` | Carry the developer's negative prompt through prompt planning |

Presets: `exactOnly()`, `balanced()` and `costFirst()`. A degradation is recorded for every
compromise; cuckoo4j never silently changes a request.

## Media quality operations

All advanced operations are explicit opt-in `PostProcessOperation` records. They are never injected
by the planner automatically.

| Media | Operations |
| --- | --- |
| Video | `ToneMap`, `SetVariableFrameRate`, `BurnSubtitles` (burn-in or soft), `Crossfade`, `MotionInterpolation` |
| Audio | `RubberbandRetime`, `RemoveSilence`, `TruePeakLimit`, `TruePeakLimitOversampled`, `ChannelLayout` |
| Image | `AutoOrient`, `ApplyIccProfile`, `SmartCrop` |

- `VideoEncodingProfile` selects the encoder: `h264()` is the backward-compatible SDR default;
  `hevc10BitHdr()` produces HEVC Main10, 10-bit, BT.2020/PQ output with `hvc1`.
  Enable it with `new FfmpegVideoPostProcessor(ffmpeg, VideoEncodingProfile.hevc10BitHdr())`.
- Soft subtitles are deferred to the final mux pass (`mov_text`), so later re-encoding steps do not
  lose the subtitle track. Burn-in subtitles remain part of the filter chain.
- `RubberbandRetime` needs an FFmpeg build with `librubberband`. It fails clearly when unavailable;
  `new FfmpegAudioPostProcessor(ffmpeg, true)` explicitly allows an atempo fallback and marks the
  artifact with `cuckoo4j.rubberbandFallback=atempo`.
- `TruePeakLimitOversampled` oversamples before `alimiter`, then returns to the requested output
  sample rate. `TruePeakLimit` remains the sample-peak based limiter.
- `SmartCrop` provides `center` and `entropy`, and accepts developer strategies through the
  `SmartCropFocus` SPI: `new ImageIoPostProcessor(Map.of("faces", strategy))`.

## Provider protocol extensions

The single `cuckoo4j-provider` module exposes these opt-in developer configuration points:

- **Endpoint paths.** `EndpointPaths` configures video submit/fetch/content, image generation/edit,
  speech, embeddings and asynchronous image/TTS templates. The `{taskId}` placeholder is encoded
  per request.
- **Multipart image editing.** Image requests carrying references use the configured multipart edit
  endpoint; local files and HTTP(S) references are supported.
- **Asset upload.** `AssetUploader` publishes a local reference as an HTTP URL. The library ships no
  S3/OSS client. Configure `.referenceUrlsField("reference_images")` once to upload automatically,
  or override per request with `providerOptions["cuckoo4j.referenceUrlsField"]`.
- **Asynchronous image/TTS.** `AsyncTaskSpec` configures submit/fetch paths, task id/status/result
  JSON Pointers, success/failure statuses, poll interval and timeout. `generate()` is the synchronous
  convenience path; `generateAsync()` returns a `CompletableFuture` and runs submit/poll/download on
  the configured `asyncExecutor` without blocking the caller.
- **Negative prompts.** `.negativePromptField("negative_prompt")` names the protocol field that
  receives an image or video request's `negativePrompt`. The adapter never guesses a vendor field.
- **Outbound HTTP policy.** `DownloadPolicy` applies allowed schemes and hosts to API control
  endpoints, redirect targets, artifact downloads and HTTP(S) references. `maxBytes` bounds
  downloads and `maxApiResponseBytes` bounds JSON API responses.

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

## Spring Boot starter (optional)

```yaml
cuckoo4j:
  work-directory: ./artifacts
  provider-timeout: 15m
  poll-interval: 3s
  workspace-retention: 7d
  cleanup-on-startup: false
  workspace-cleanup-interval: 1h
  media:
    enabled: true                          # FFmpeg video/audio processing
    image-enabled: true                    # ImageIO processing can be toggled separately
    ffmpeg-path: /usr/local/bin/ffmpeg     # blank means search PATH
  langchain4j:
    system-message: ""                     # developer-provided; blank sends no system message
    tool-whitelist: []                     # empty exposes all tools
    auto-approve-max-cost: 0.50            # omitted means only zero-cost plans are allowed
    auto-approve-currency: USD

management:
  endpoints:
    web:
      exposure:
        include: cuckoo4j                  # read-only capabilities / cost / active executions
```

The starter registers:

- `DefaultProviderRegistry`, `DefaultPlanningEngine`, `InMemoryCostLedger`
- `FfmpegCommandExecutor` plus video, audio and image post-processors
- `DefaultMediaPipeline` and the `Cuckoo4j` facade
- `InMemoryPipelineExecutionTracker` and `WorkspaceJanitor`
- every application-provided `MediaProvider` bean
- `CuckooMediaTools` with a safe `freeOnly()` cost approval default
- an optional `CuckooAssistant` when exactly one LangChain4j `ChatModel` bean is present
- a read-only `cuckoo4j` Actuator endpoint for capabilities, cost and active executions

The starter never creates a vendor provider or a model catalog.

## LangChain4j

```java
import cn.tolim.cuckoo4j.langchain4j.*;

CuckooMediaTools tools = new CuckooMediaTools(cuckoo.planner(), cuckoo);

CuckooAssistant assistant = CuckooAssistantFactory.create(
        chatModel,
        tools,
        "Your application-specific system prompt"); // cuckoo4j supplies no default prompt

String answer = assistant.answer("Plan a 30-second cyberpunk chase video");
```

The toolset includes:

- Planning: `planVideo` / `planVideoWithOptions`, `planAudio` / `planAudioWithOptions`,
  `planImage` / `planImageWithOptions`, `planVector`
- Assessment: `assessVideo`, `assessAudio`, `assessImage`, `assessVector`
- Generation: `generateVideo` / `generateVideoWithOptions`, `generateAudio` /
  `generateAudioWithOptions`, `generateImage` / `generateImageWithOptions`
- Plan execution: `executePlan`
- Queries: `capabilities`, `costReport`

Tool responses default to a redacted summary with provider/model, generated duration, stretch
factor, segment count, cost, degradations, artifact file names and a `planId` for audit
correlation. The summary omits full prompt text, prompt segments and local absolute paths. Pass
`"detail":"detail"` in options JSON to the `...WithOptions` planning/generation tools when a
trusted developer workflow needs the complete prompt, segments and local paths. References supplied
through options JSON are validated by `ReferenceAccessPolicy`; the default accepts only public
HTTP(S) URLs and rejects local host names plus literal loopback, private, link-local, multicast
and reserved IP addresses. An optional host allowlist is available through
`ReferenceAccessPolicy.remoteOnly(Set.of("cdn.example.com", "*.assets.example.com"))`. To allow
local `file:` references, pass `ReferenceAccessPolicy.allowAll()` or a custom policy as the fourth
constructor argument after validating the reachable files. `remoteOnly()` does not resolve DNS;
for stronger SSRF protection combine the allowlist with network egress controls. Vector tools
accept a text array, so commas inside an individual text never change the embedding input count.
Generation tools pass through `CostApprovalPolicy`; the default allows only zero-cost plans.
They also accept an optional `requestKey`: the same key and arguments replay the first result,
including a provider failure that may already have charged, so an ambiguous timeout cannot bill
twice inside the same process. Use a new key for an intentional retry. Planning stores the plan in
an `InMemoryPlanStore` by default (15-minute TTL, 1024 entries); pass a custom `PlanStore` as the
constructor's fifth argument for shared approval handoff. After an `approval-required` response,
call `executePlan(planId)` to re-check approval against that exact stored plan. Successful
execution consumes the plan.
`CuckooAssistantFactory` accepts developer-provided ChatMemory, ChatMemoryProvider,
InputGuardrail, OutputGuardrail and a tool whitelist.

`CuckooMediaChatModel` is a deterministic media ChatModel adapter that maps a `String -> MediaIntent`
function onto the planning/execution pipeline. It is intended for tool chains and tests, not as a
general-purpose LLM.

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

Model chatModel = applicationModel(); // developer-supplied AgentScope model
ReActAgent agent = ReActAgent.builder()
        .name("media-assistant")
        .sysPrompt(applicationSystemPrompt) // cuckoo4j supplies no default prompt
        .model(chatModel)
        .toolkit(toolkit)
        .build();
```

`applicationModel()` and `applicationSystemPrompt` are application-owned placeholders; cuckoo4j
does not supply a model client or system prompt.

The bridge registers native AgentScope `@Tool` methods with snake_case, prefixed names:

- Planning: `cuckoo4j_plan_video` / `cuckoo4j_plan_video_with_options`,
  `cuckoo4j_plan_audio` / `cuckoo4j_plan_audio_with_options`,
  `cuckoo4j_plan_image` / `cuckoo4j_plan_image_with_options`, `cuckoo4j_plan_vector`
- Assessment: `cuckoo4j_assess_video`, `cuckoo4j_assess_audio`, `cuckoo4j_assess_image`,
  `cuckoo4j_assess_vector`
- Generation: `cuckoo4j_generate_video` / `cuckoo4j_generate_video_with_options`,
  `cuckoo4j_generate_audio` / `cuckoo4j_generate_audio_with_options`,
  `cuckoo4j_generate_image` / `cuckoo4j_generate_image_with_options`
- Plan execution: `cuckoo4j_execute_plan`
- Queries: `cuckoo4j_capabilities`, `cuckoo4j_cost_report`

Read-only tools declare both `readOnly = true` and `concurrencySafe = true`. All six generation
tools declare `concurrencySafe = false`, so one model response cannot start parallel billable
requests, and `timeoutManaged = true`, so the configured provider timeout governs instead of
AgentScope's default tool timeout. Generation can still be slow; do not retry blindly because a
retry may incur another provider charge.

`CuckooAgentScopeToolkit.create(tools, allowedToolNames)` builds a staging toolkit and registers
only allowed tools. The allowlist therefore stays fail-closed even when the destination toolkit
disables tool removal. Unknown, null or blank names fail fast instead of broadening the toolset.

Tool results are compact JSON `ToolResultBlock`s. Approval denials set `ToolResultState.DENIED`;
invalid arguments and other normalized cuckoo4j failures set `ToolResultState.ERROR`; successful
calls set `SUCCESS`. The JSON body remains available so the agent loop can recover.

Generation tools consult `CostApprovalPolicy` after planning and before provider execution. The
two-argument constructor defaults to `freeOnly()`, so a billable plan returns an
`approval-required` JSON error until the application supplies a ceiling such as `upTo(...)` or a
custom approval policy. Reserve `allowAll()` for trusted prototypes. Plan, generation and
approval-required JSON include a `planId`. After approval, call `cuckoo4j_execute_plan(plan_id)` or
`CuckooMediaOperations.executePlan(planId)` to run exactly that stored plan; the current approval
policy is re-applied and a successful execution consumes the plan. Plans default to a process-local
15-minute, 1024-entry `InMemoryPlanStore`; provide a shared `PlanStore` when approval is handled by
another process.

Generation tools accept an optional `request_key`. A duplicate key with identical tool arguments
waits for or replays the first result. The at-most-once guarantee covers provider failures that may
already have incurred a charge, so an intentional retry after a provider failure must use a new key.
Keys and results are process-local, bounded and expire after 30 minutes. Tool output defaults to a
summary without prompt text, segments or absolute local paths; `options_json` can request
`"detail":"detail"` for trusted developer workflows, and `execute_plan` preserves the detail level
chosen when the plan was created.

References supplied through options JSON use `ReferenceAccessPolicy.remoteOnly()` by default. Use
the four-argument constructor with `ReferenceAccessPolicy.remoteOnly(allowedHosts)`,
`ReferenceAccessPolicy.allowAll()` or a custom policy when the agent needs a narrower or broader
reach. The default rejects non-public literal IP addresses but deliberately does not resolve DNS;
combine it with network egress controls for high-security deployments. The bridge is pinned to
`io.agentscope:agentscope-core:2.0.5` in the version catalog.

## Security and workspace

- **SecretProvider** resolves the API key at request time; no plaintext key needs to live in the
  config object. Error messages redact resolved secrets.
- **DownloadPolicy** applies scheme/host rules to API control endpoints, redirect targets, artifact
  downloads and HTTP(S) references. If `allowedHosts` is set, include both the provider gateway host
  and every download host.
- **ReferenceAccessPolicy** validates references chosen by an LLM before provider execution.
  LangChain4j and AgentScope tools default to public HTTP(S) references. Local/custom schemes,
  credentials in URLs and literal non-public IP addresses are rejected; local access requires an
  explicit `allowAll()` or custom policy. It intentionally does not resolve DNS.
- **NetworkEgressPolicy** adds opt-in DNS-aware provider egress checks. Use
  `.egressPolicy(NetworkEgressPolicy.publicOnly())` on `OpenAiCompatibleConfig` to reject hosts that
  resolve to loopback, private, link-local, multicast or reserved IPv4/IPv6 addresses and to
  validate every redirect hop. The default remains `allowAll()` for local OpenAI-compatible
  gateways. JDK `HttpClient` resolves again when connecting, so this is not a complete DNS-rebinding
  defense; a controlled proxy or firewall remains the strongest boundary.
- **TLS/proxy** use a caller-supplied `HttpClient` via `.httpClient(...)`.
- **Atomic writes and checksums.** `WorkspaceFiles.writeAtomic` and `WorkspaceFiles.sha256` are
  available to custom pipelines; generated artifacts carry a `cuckoo4j.sha256` attribute.
- **Workspace retention.** `WorkspaceJanitor` removes expired regular files without following
  symlinks. In Spring, `cleanup-on-startup` and `workspace-cleanup-interval` control optional
  scheduling.

## Build and test

```bash
./gradlew clean build              # compile, tests, package-name check, jars
./gradlew test                     # all module tests
./gradlew checkPackageNames        # package prefix gate
./gradlew :cuckoo4j-samples:run    # compile and run the dependency-free samples
```

Javadoc tasks run with `Xdoclint:all,-missing`, so malformed public Javadoc fails the build. The
BOM POM can be checked without publishing:

```bash
./gradlew :cuckoo4j-bom:generatePomFileForMavenJavaPublication
```

Real FFmpeg integration tests are enabled when FFmpeg is available:

```bash
CUCKOO4J_FFMPEG=/path/to/ffmpeg ./gradlew clean build --no-build-cache
```

Tests never call a real vendor API; provider tests use a loopback JDK `HttpServer`. All Java packages
must start with `cn.tolim.cuckoo4j.`.

## Known boundaries

- Model capabilities and prices are a planning baseline supplied by the application. Calibrate
  `ModelCapabilities` and `CostProfile` against the provider's current documentation; cost is an
  estimate, not a bill.
- Reference harmonization keeps priority references and drops excess assets/audio; automatic
  keyframe extraction, reference downscaling and pre-encoding upload are outside 0.1.
- Image adaptation uses high-quality resampling/cropping/padding; it is not generative
  super-resolution.
- Media post-processing requires a local FFmpeg. Planning still works without FFmpeg; executing a
  plan that needs local processing fails explicitly.
- The 0.1 line does not include a persistent cost ledger, task queue or distributed scheduler;
  `CostLedger` and `GenerationPipeline` are extension points.
- Plan stores and request-key caches are process-local by default. Use a shared `PlanStore` and an
  external gateway idempotency layer for multi-instance deployments; the built-in request-key
  cache is bounded and expires after 30 minutes.
- Advanced media operations are opt-in. HDR output requires `VideoEncodingProfile.hevc10BitHdr()`;
  soft subtitles are muxed at the final pass but can still be lost if a caller transcodes outside the
  processor; Rubberband depends on FFmpeg build options; `TruePeakLimit` remains
  `alimiter`-based; built-in SmartCrop strategies are center/entropy, while face/semantic cropping
  requires a `SmartCropFocus` implementation.
- `generateAsync()` is non-blocking for callers, while `generate()` remains a synchronous
  convenience method. `negativePrompt` is sent only when `negativePromptField` is configured.
- `NetworkEgressPolicy.publicOnly()` validates the DNS result immediately before each request but
  cannot pin that address to the subsequent JDK connection. Treat it as defense in depth, not as a
  replacement for a restricted egress proxy or firewall.
- `WorkspaceJanitor` does not schedule itself; schedule `cleanup()` from the application or use the
  Spring properties above.
- AgentScope support targets `io.agentscope:agentscope-core:2.0.5`. Review the bridge when
  upgrading because AgentScope tool annotations and `ToolResultBlock` APIs are still evolving.
  The Spring starter does not auto-configure AgentScope tools; construct them from the
  application's `PlanningEngine` and `GenerationPipeline`.

## Contributing

Read [CONTRIBUTING.md](CONTRIBUTING.md) before opening a pull request. Use short-lived branches,
Conventional Commits, and keep dependency versions in [`gradle/libs.versions.toml`](gradle/libs.versions.toml).

## Security

Please do not disclose vulnerabilities in public issues. Use GitHub's private security advisory on
<https://github.com/tolimsuite/cuckoo4j> or contact TOLIM Technologies Pte. Ltd. privately with a
reproduction and affected versions. Never commit credentials, private keys or production data.

## License

Copyright 2026 TOLIM Technologies Pte. Ltd.

Licensed under the [Apache License, Version 2.0](LICENSE). You may not use this project except in
compliance with the License. See [NOTICE](NOTICE) for attribution.
