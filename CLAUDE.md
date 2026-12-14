# Cupcake (PersonalAgent): agent notes

Android personal AI agent app. The source of truth for scope, architecture and roadmap is `docs/PLAN.md`; confirmed
user decisions are in its Section 0.1 (D1–D5) and override the rest. Record any deviation in `docs/DECISIONS.md`.

## Commands
- Full check (Definition of Done): `./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug`
- Auto-format: `./gradlew spotlessApply`
- One test class: `./gradlew testDebugUnitTest --tests "*.ArchitectureTest"`
- Secret scan: `./scripts/check-secrets.sh`
- SDK descriptor workaround (if lint can't parse the SDK): `./scripts/fix-sdk-platform-xml.sh`
- Emulator: reuse the existing `api36` AVD (disk is tight; do not create new AVDs):
  `emulator -avd api36 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -partition-size 4096`

## Conventions
- Single `:app` module; packages `core/ domain/ data/ feature/ di/ navigation/`. `domain` is pure Kotlin.
  `ArchitectureTest` enforces the layering.
- KSP only (no kapt). AGP 9 built-in Kotlin: do not apply `org.jetbrains.kotlin.android`.
- Every user-facing string goes in both `values/strings.xml` and `values-zh-rCN/strings.xml` (parity test enforced).
  The brand name "Cupcake" is `translatable="false"`.
- No Google Play services dependencies (sideloaded, public repo).
- Compose tests: `androidx.compose.ui.test.junit4.v2.createComposeRule`; Robolectric default SDK 36.
- Conventional Commits (`feat(llm): ...`, scopes in PLAN.md §10). Branches `phase/<n>-<slug>`; one PR per phase.
- Never commit real API keys; test fixtures use `sk-test-...`.
