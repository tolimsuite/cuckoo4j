# Changelog

All notable changes to cuckoo4j are documented here.

## [Unreleased]

No changes yet.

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
