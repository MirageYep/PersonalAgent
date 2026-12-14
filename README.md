# Cupcake

A calm, private personal AI agent for Android. Bring your own models: connect Anthropic, OpenAI, Gemini,
OpenRouter, DeepSeek, Ollama / LM Studio on your network, or any OpenAI-compatible endpoint, and switch
between them in two taps. Cupcake remembers what matters to you, and you can always see and edit what it remembers.

> **Status:** early development (Phase 7 of the [project plan](docs/PLAN.md)). Chat, threads, images, memory and
> personas work; tools are not built yet.

## Principles

- **Yours.** No backend, no telemetry. Chats and memories stay on your device; API keys are encrypted with the Android Keystore.
- **Any model.** A data-driven provider catalog with connection tests, model lists, and per-message cost.
- **Transparent memory.** See what was remembered, undo it, review it, or turn it off.
- **Calm by design.** Quiet visuals, no engagement bait. English and 简体中文.

## Build

Requirements: JDK 21 and the Android SDK with `platforms;android-37.2` and `build-tools;36.0.0`.

```bash
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug
./gradlew installDebug            # with a device or emulator attached
```

If lint fails with `Unable to create an instance of ...TypeDetails`, run `./scripts/fix-sdk-platform-xml.sh`
(see [DEC-001](docs/DECISIONS.md)).

## Documentation

- [Project plan](docs/PLAN.md): product scope, architecture, design system, roadmap
- [Decisions log](docs/DECISIONS.md): deviations from the plan and why
- [Changelog](CHANGELOG.md)

## License

[Apache License 2.0](LICENSE)
