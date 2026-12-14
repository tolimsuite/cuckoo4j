# Changelog

All notable changes to cuckoo4j are documented here.

## [Unreleased]

## [0.1.1] - 2026-12-14

### Added

- AgentScope bridge (`cuckoo4j-agentscope`) with native `@Tool` methods for planning, assessment,
  generation, capabilities and cost reporting; a toolkit factory with allowlist filtering; and
  read-only/concurrency-safe metadata for query tools. Generation tools are serialized and manage
  their own timeout so provider timeouts apply.
- Framework-neutral `cuckoo4j-ai-tools` module for tool options, deterministic JSON views, cost
  approval policy and media operations shared by agent adapters.
- `ReferenceAccessPolicy` validates LLM-supplied references before provider execution. Tool
  adapters default to public HTTP(S) references; local/custom schemes and literal loopback,
  private, link-local, multicast and reserved addresses are rejected. An optional host allowlist
  is available through `remoteOnly(Set<String>)`.
- Plan, generation and approval-required JSON now include `planId` for audit correlation.
- Short-lived `PlanStore` and `executePlan(planId)` support approval-bound execution of the exact
  stored plan. The default `InMemoryPlanStore` is capped at 1024 plans with a 15-minute TTL, and a
  successful execution consumes the plan.
- Explicit `requestKey` / `request_key` idempotency keys on generation tools. Duplicate keys replay
  the first result, including provider failures that may already have incurred a charge, using a
  bounded 30-minute process-local cache.
- `cuckoo4j-bom` platform aligning all published modules and `jackson-databind`, plus a compilable,
  unpublished `cuckoo4j-samples` application with LangChain4j and AgentScope examples.
- `NetworkEgressPolicy` for opt-in DNS-aware provider egress checks, including private/reserved
  address rejection and hop-by-hop redirect validation.

### Changed

- LangChain4j tools now delegate to the shared `CuckooMediaOperations` implementation while the
  existing `cn.tolim.cuckoo4j.langchain4j` types remain as compatibility facades.
- AgentScope tools report approval denials as `ToolResultState.DENIED` and other JSON errors as
  `ToolResultState.ERROR`; optional parameters are explicit, and filtered toolkits register only
  allowed tools, keeping allowlists fail-closed when tool deletion is disabled.
- Vector tools now accept an array of texts instead of comma-separated text, so a comma inside a
  sentence no longer changes the number of embedding inputs. The old string overload remains
  available for source compatibility in LangChain4j.
- LangChain4j tool schemas now mark aspect ratio, resolution, voice and options parameters as
  optional, and blank tool-whitelist entries fail fast.
- Agent tool descriptions now expose the supported `options_json` field names, including budget,
  compression, references and provider/model preferences, so models no longer have to guess the
  policy schema.
- Agent tool JSON now defaults to a redacted summary that omits full prompt text, segments, vector
  input text and local absolute paths. Options can request `"detail":"detail"` for trusted
  developer workflows; LangChain4j and AgentScope adapters expose `executePlan` /
  `cuckoo4j_execute_plan`.
- Javadoc builds now run with `Xdoclint:all,-missing`; the BOM and samples are included in the
  standard build, while samples remain unpublished.
- OpenAI-compatible asynchronous image/speech calls now use a shared daemon virtual-thread executor
  instead of the common fork-join pool, avoiding blocked carrier threads during polling. Terminal
  video submissions are removed from the provider's in-memory metadata map.
- `ProcessCommandExecutor` now keeps at most 8 MiB per stdout/stderr stream by default, drains the
  excess without blocking the child process and exposes a configurable constructor for tighter
  memory bounds.
- GitHub Packages publishing now runs a clean build and tests before uploading artifacts.
- Release and GitHub Packages workflows install FFmpeg before verification. Release notes are
  extracted from only the matching changelog section, Maven Central authentication failures fail
  fast, and the GitHub Release is created only after package publication succeeds.
- The release workflow now sends a Feishu card containing the Chinese changelog summary, Maven
  Central BOM link and GitHub Release link after creating the release. Configure the custom bot
  with `FEISHU_WEBHOOK_URL`.

### Security

- Agent tool references reject local/custom schemes and non-public literal IP addresses by
  default. Applications must pass `ReferenceAccessPolicy.allowAll()` or a custom policy to opt in.
  Because `remoteOnly()` deliberately does not resolve DNS, high-security deployments should also
  configure a host allowlist and network egress controls.
- Provider deployments can opt into `NetworkEgressPolicy.publicOnly()` to reject DNS results in
  loopback, private, link-local, multicast or reserved ranges and validate every redirect hop.
  JDK `HttpClient` re-resolves during connection establishment, so a controlled egress proxy or
  firewall remains necessary against DNS rebinding.

## [0.1.0] - 2026-11-27

Initial development snapshot.

### Added

- Contract-first domain model for video, image, audio and vector intents, capabilities, plans,
  provider/media SPIs and sealed exceptions.
- Capability matching with `EXACT` / `ADJUSTABLE` / `UNSUPPORTED` states, `PlanningPreference`
  selection and a pluggable `ModelSelector`.
- Planning engine with temporal compression, recursive splitting, prompt budget compression,
  reference asset harmonization, cost baselines, actual estimates and auditable
  `Degradation` records.
- `Cuckoo4j` facade and default execution pipeline for video submit/fetch, image generation,
  speech generation and embeddings.
- Cost ledger, pipeline execution tracking, workspace janitor, atomic file writes and SHA-256
  artifact attributes.
- Single generic `cuckoo4j-provider` module implementing the OpenAI-compatible protocol without
  built-in model catalogs, prices, voices or prompt text.
- Provider developer configuration: `EndpointPaths`, `AsyncTaskSpec`, multipart image editing,
  `AssetUploader`, `referenceUrlsField`, `negativePromptField`, `SecretProvider`,
  `DownloadPolicy` and caller-supplied `HttpClient`.
- Non-blocking `generateAsync()` entry points for image and speech providers, with configurable
  asynchronous executor and submit/poll/download flow.
- Provider security: request-time secret resolution and redaction, API endpoint and download
  scheme/host policy, bounded API responses, streaming download limits, redirect checks and atomic
  artifact writes.
- FFmpeg video post-processing: retime, trim, frame rate, scale, crop, pad, audio mux, loudness
  normalization, resample, tone mapping, HDR-aware `VideoEncodingProfile`, variable frame rate,
  burned-in/soft subtitles, crossfade concatenation and motion interpolation.
- FFmpeg audio post-processing: atempo and optional rubberband retiming, silence removal,
  loudness normalization, resampling, channel layout, sample-peak and oversampled true-peak
  limiting, and concatenation.
- ImageIO image post-processing: resize, crop, pad, EXIF auto-orient, ICC profile application and
  SmartCrop with built-in center/entropy plus the `SmartCropFocus` SPI.
- LangChain4j integration: planning/assessment/generation tools, typed tool options, cost approval
  policy, assistant factory with memory/guardrails/tool whitelist and deterministic media ChatModel.
- Optional Spring Boot 4 starter: auto-configuration, properties, provider registry, media
  processors, pipeline facade, execution tracker, workspace cleanup scheduler and read-only
  `cuckoo4j` Actuator endpoint.
- English and Chinese README files, contributing guides, changelog and NOTICE.
- GitHub Actions CI, Maven Central release and GitHub Packages publishing workflows.
- Apache License 2.0 and project logo.

### Changed

- Image and speech providers now expose non-blocking `generateAsync()` while retaining the
  synchronous `generate()` convenience methods.
- `DownloadPolicy` now applies to API control endpoints and redirect targets in addition to
  downloads and references, and adds `maxApiResponseBytes`.
- `AssetUploader` can be enabled once with `referenceUrlsField`; `negativePromptField` enables
  configurable image/video negative prompts.
- `VideoEncodingProfile` adds explicit HDR 10-bit HEVC output; soft subtitles are deferred to the
  final mux pass, and `TruePeakLimitOversampled` and `SmartCropFocus` extend media quality.

### Security

- No default model ids, model catalogs, prices or prompt content are shipped.
- Secret values and sensitive headers are redacted from provider errors.
- `DownloadPolicy` applies to API control endpoints, redirects, artifact downloads and HTTP(S)
  references.
- Workspace writes are atomic; generated artifacts expose a SHA-256 checksum.
