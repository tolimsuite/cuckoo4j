# Contributing to cuckoo4j

Thank you for contributing. cuckoo4j is a developer-facing library: correctness, predictable
behaviour and a stable public API matter more than feature volume.

## Before you start

- Read this file plus the relevant module tests and docs before changing code.
- Open an issue for non-trivial changes and agree on scope first.
- Search for an existing abstraction before adding a new one.
- Never add model catalogs, model ids, price tables, default voices or prompt text to the library.
  Models, capabilities, costs and prompts are application configuration.
- Tests must use deterministic fixtures or local loopback servers. Never call a real vendor API from
  the test suite and never add mock/demo data to production sources.

## Branching

- `main` is the only long-lived branch and the release branch.
- Branch from the latest `origin/main` using `<type>/<name>`, for example `feat/async-tts` or
  `fix/subtitle-mux`.
- One branch, one task. Rebase on `origin/main` before opening a pull request.
- Do not push directly to `main` or rewrite shared history.

## Commits

- Use single-line Conventional Commits: `<type>: <subject>`.
- Keep the subject lowercase, imperative and under 72 characters, without a trailing period.
- One logical change per commit.
- Add tests for behaviour changes. Never disable a test to make a change pass.

Examples:

```text
feat: add non-blocking image generation
fix: preserve soft subtitles during re-encoding
docs: publish bilingual readme
```

## Code rules

- Java 25, Gradle Wrapper 9.9. Do not add a second build tool.
- Dependency versions live in `gradle/libs.versions.toml`; explain any new dependency in the pull
  request.
- Keep the dependency direction: `contract` is dependency-free; `core`, `foundation` and `provider`
  depend on `contract`; media modules depend on `foundation`; `ai-tools` depends on `core` and holds
  framework-neutral tool support; the LangChain4j and AgentScope bridges depend on `core` and
  `ai-tools`; the starter bundles `contract`, `core`, `foundation`, the media modules and
  LangChain4j, while `provider` remains an opt-in protocol adapter. `cuckoo4j-bom` is a published
  platform for released modules; `cuckoo4j-samples` is compile-only and must not be published.
- Provider modules are protocol adapters, not vendor SDKs. Do not add vendor-specific model
  catalogs, default prompts or fixed vendor submodules.
- Keep media commands argument-based. Never interpolate untrusted text into a shell command.
- All Java packages must start with `cn.tolim.cuckoo4j.`.
- Public Javadoc must pass `Xdoclint:all,-missing`; broken tags or HTML fail the build.
- Keep public API changes binary-compatible where possible and document them in Javadoc and the
  changelog.

## Tests and checks

Run before opening a pull request:

```bash
./gradlew test
./gradlew checkPackageNames
./gradlew clean build
```

To run real FFmpeg integration tests locally:

```bash
CUCKOO4J_FFMPEG=/path/to/ffmpeg ./gradlew clean build --no-build-cache
```

Add or update tests for every behaviour change. Provider tests must use the local JDK `HttpServer`
or an equivalent loopback fixture. Media tests should include both command-construction assertions
and, when FFmpeg is available, a real encode/decode path. Security and failure-path fixes must
include a regression test.

## Releasing

The release version lives in `settings.gradle`:

```groovy
gradle.ext.cuckoo4jVersion = '0.1.1'
```

To release, update that value, update `CHANGELOG.md` / `CHANGELOG.zh.md`, and merge to `main`.
Publish only after the full build and package-name checks pass. Release artifacts must include
sources, Javadoc, the `Automatic-Module-Name` manifest metadata, and the `cuckoo4j-bom` POM.

The `Release` GitHub workflow detects a version change in `settings.gradle`, builds and tests,
signs all publications, uploads the complete Maven repository bundle to Maven Central, waits for
Central validation, creates the `v<version>` GitHub release and tag, then sends the Chinese
changelog summary as a Feishu card. The separate `Publish to GitHub Packages` workflow publishes
the current version on demand.

Required repository secrets:

| Secret | Purpose |
| --- | --- |
| `MAVEN_CENTRAL_USERNAME` | Central Portal user-token username |
| `MAVEN_CENTRAL_PASSWORD` | Central Portal user-token password |
| `SIGNING_KEY` | ASCII-armored PGP private key used by the Gradle signing plugin |
| `SIGNING_PASSWORD` | PGP key passphrase |
| `FEISHU_WEBHOOK_URL` | Custom-bot webhook for the post-release Feishu group notification |

The `cn.tolim` namespace must be verified in the Central Portal before the first publication.

## Pull requests

- Keep pull requests small and focused on one problem.
- Describe what changed, affected modules, verification performed, and any migration or manual
  step.
- PR titles and descriptions are in English.
- A pull request is merged only after review and all comments are addressed; use rebase and merge
  to keep `main` linear.

## License

By submitting a contribution you agree that it is licensed under the repository's
[Apache License 2.0](LICENSE), and you confirm that you have the right to submit it under that
license.

Copyright 2026 TOLIM Technologies Pte. Ltd.
