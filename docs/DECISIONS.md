# Decisions log

Deviations from [PLAN.md](PLAN.md) and other choices made during implementation. Newest last.

## DEC-001: Normalize SDK platform descriptors for AGP 9.5 (2026-12-13, Phase 0)

**Problem:** `platforms/android-37.0/package.xml`, as written by SDK command-line tools 23.0, declares its type with
the new `http://schemas.android.com/repository/android/platform/02` schema. AGP 9.5.3 (the latest stable) does not
know it, and `lintDebug` fails with `Unable to create an instance of com.android.repository.impl.generated.v2.TypeDetails`.

**Decision:** `scripts/fix-sdk-platform-xml.sh` relabels that namespace to `sdk/android/repo/repository2/04`, whose
`platformDetailsType` defines every field the file uses. It is idempotent and keeps a `.bak`. CI runs it too (a no-op
when nothing needs fixing). `platforms;android-37.2` installed by sdkmanager already uses the old schema.

**Revisit:** remove when an AGP stable release parses the new schema.

## DEC-002: compileSdk 37.2 instead of 37.0 (2026-12-13, Phase 0)

**Problem:** Compose 1.13.1 (BOM 2026.12.00) AARs require `compileSdk >= 37.1`; `checkDebugAarMetadata` fails on 37.0.

**Decision:** `compileSdk { version = release(37) { minorApiLevel = 2 } }` with `platforms;android-37.2` (latest stable
minor). `targetSdk` stays 37. CI installs `platforms;android-37.2`.

## DEC-003: Plan items verified in Phase 0 (2026-12-13)

- KGP aligns to 2.4.21 via the Compose/Serialization plugins; the `buildscript` classpath fallback is **not** needed.
- Configuration cache works with all plugins in use.
- GitHub Actions: checkout v7, setup-java v6, setup-android v4 (`packages` input), setup-gradle v6, upload-artifact v7.
- The Play Services code scanner was removed from the catalog (D2: no Play services); QR will use ZXing.
- Lint `NewerVersionAvailable`/`GradleDependency` are ignored: versions are pinned on purpose (Kotlin 2.4.x for Dagger
  metadata, Coil 3.6.x for stdlib 2.4) and upgraded deliberately here.
- Compose tests use `androidx.compose.ui.test.junit4.v2.createComposeRule` (the v1 rule is deprecated).

## DEC-004: Phase 1 API choices (2026-12-13)

- Material3 1.5 `NavigationSuiteScaffold`: the `navigationItems` + `NavigationSuiteItem` overload is used (the
  scope-based `navigationSuiteItems` overload has no `navigationSuiteType` parameter). The bar is hidden
  (`NavigationSuiteType.None`) on pushed screens such as Settings.
- `currentWindowAdaptiveInfoV2()` (v1 is deprecated), `BasicTextField(state: TextFieldState)` (value/onValueChange
  overload deprecated), and `ListItem { headline }` trailing-lambda overload (headlineContent overload deprecated).
- Material Symbols path verified: `symbols/android/<name>/materialsymbolsrounded/<name>[_fill1]_24px.xml`. The
  `android:tint` attribute is stripped so Compose `Icon` tints them. Only icons in use are committed.
- Fonts verified in google/fonts: `Newsreader[opsz,wght].ttf`, `Inter[opsz,wght].ttf`, `JetBrainsMono[wght].ttf`.
- Robolectric qualifier order: night mode comes before density (`w411dp-h891dp-night-xhdpi`).
- Roborazzi goldens use `changeThreshold = 0.01` to tolerate cross-machine anti-aliasing.
- Model chip uses the theme's `primaryContainer` while no model is set, so the next step stands out.

## DEC-005: Phase 2 persistence choices (2026-12-13)

- **Claude catalog data verified** against the Claude API reference (snapshot 2026-11-03): ids `claude-opus-5-5`,
  `claude-sonnet-5-5`, `claude-haiku-5-5`, `claude-fable-5-2`; 1M context, 128K output, efforts LOW–MAX; prices per
  MTok in/out (cache read) Opus $4/$20 ($0.20), Sonnet $2/$10 ($0.10), Haiku $0.10/$0.50 up to 100K-token prompts
  ($0.50/$2.50 beyond; the catalog stores the base tier), Fable $8/$40 ($0.20). Cache-write price is left null.
  `anthropic-version: 2026-10-21` rejects `temperature`/`top_p`/`top_k`, so `temperature` is false for every Claude
  model. Thinking can be disabled only on Haiku 5.5 (at effort high or below); Sonnet 5.5 offers `between_tools`
  instead, which Phase 3 maps.
- **Non-Anthropic model ids are unverified** plan snapshots (OpenAI, Gemini, DeepSeek). The app treats the catalog
  only as a hint; live `/models` lists win (PLAN §4.4).
- Built-in persona names and prompts are stored in English (the prompts are sent to models); the UI may localize
  their display names later. Persona ids are `builtin:<name>`.
- Enums are stored as TEXT names; list fields (reasoning efforts, memory ids used) as CSV; provider headers/options
  as JSON. Secret header values are stripped from the JSON before storage.
- `@Upsert` silently ignores a row that violates the `(provider_id, model_id)` unique index under a new id, so
  model refreshes must reuse the existing row id (`ModelRepository.findModel`). Covered by a test.
- Raw strings (`"""..."""`) for every `LIKE ... ESCAPE '\'` query: in a normal Kotlin string `'\'` collapses to `''`.
- Secrets DataStore stores Base64 ciphertext under `s:<name>`; a Keystore failure is reported as
  `SecretValue.Unavailable` and blocks writes rather than falling back to plaintext.
- Tests: Robolectric DAO tests use `@Config(application = Application::class)` so the Hilt app's startup work does
  not run; secret store tests use an in-memory Tink keyset (`KeysetProvider`).

## DEC-006: Phase 3 LLM core choices (2026-12-13)

- **Raw HTTP via Ktor, not an SDK.** One gateway serves several wire formats with shared retry, error, URL and
  LAN policies; the official SDKs are per-vendor and JVM-heavy. Anthropic request details were checked against the
  Claude API reference (2026-11-03 snapshot).
- **Anthropic thinking:**
  - adaptive models get `thinking: {type: "adaptive", display: "summarized"}`, because `display` defaults to
    `"omitted"` on current models and would stream empty thinking; `"omitted"` is sent when the user hides
    thinking;
  - models before Opus 4.7 (`claude-*-4-[0-6]`) get no `display`;
  - effort goes in `output_config.effort`, only when listed in the model's capabilities.
- **Turning thinking off:** `{type: "disabled"}` is sent only when `canDisableReasoning` (Haiku 5.5). Elsewhere
  effort NONE becomes the lowest supported effort with thinking left on: Opus 5.5 and Fable reject `disabled`.
  Sonnet 5.5's `between_tools` mode is not used in the MVP.
- **Sampling parameters:** `temperature` is sent to Anthropic only with an `anthropic-version` older than
  `2026-10-21`, a model that allows it, and thinking off.
- **Usage normalization:** `TokenUsage.inputTokens` is the total prompt, including cached tokens. Anthropic's
  `input_tokens` excludes cache reads and writes, so the adapter adds them back.
- **Haiku 5.5 tiered pricing** (higher above 100K-token prompts) is not modeled; costs use the base tier and
  under-report very long prompts.
- **Replayed history:**
  - OpenAI-compatible requests never resend thinking: Chat Completions has no field for it, and DeepSeek rejects
    `reasoning_content`.
  - Tool calls from another format or model are flattened to text, together with their results.
  - A 400 mentioning a thinking signature triggers one resend with `replayThinking = false`.
- **OpenRouter:** `reasoning: {enabled: false}` for effort NONE and `reasoning: {exclude: true}` to hide thinking
  are **unverified** (their docs were unreachable during planning); check them with a live key in Phase 4.
- **LAN checks:** the gateway checks the LAN permission before connecting, instead of waiting for a timeout.
  `ACCESS_LOCAL_NETWORK` was confirmed in the API 37 SDK; the runtime request UI comes in Phase 4.
- **Timeouts:** Ktor wraps engine timeouts in its own exception type, so `ErrorMapper` checks the cause chain.
  This was found by the real-socket integration test.
- **Lint:** `NewApi` caught `ByteArrayOutputStream.toString(Charset)` (API 33) in the SSE parser; it now uses
  `String(bytes, UTF_8)`.
- **Connection test probe:** 64 max tokens, not 16, so models that think before answering can still reply.

