# Cupcake

A calm, private personal AI agent for Android. Bring your own models: connect Anthropic, OpenAI, Gemini,
OpenRouter, DeepSeek, Ollama / LM Studio on your network, or any OpenAI-compatible endpoint, and switch
between them in two taps. Cupcake remembers what matters to you, and you can always see and edit what it remembers.

> **Status:** 1.3.0 (Phases 0–8, 10a and 10c–10e of the [project plan](docs/PLAN.md)). Chat, threads, images, memory, personas,
> backups and coding with Termux work. Download the APK from [Releases](https://github.com/MirageYep/PersonalAgent/releases)
> or build it yourself, see below.

<p>
  <img src="docs/screenshots/today.png" width="19%" alt="Home: a short greeting, Memory and New chat at the top, and the composer">
  <img src="docs/screenshots/chat.png" width="19%" alt="A chat with a table and the memories that were used">
  <img src="docs/screenshots/chats.png" width="19%" alt="The chats in the drawer, with Settings in the corner">
  <img src="docs/screenshots/tasks.png" width="19%" alt="Terminal tasks, a swipe away from Home: what each chat ran">
  <img src="docs/screenshots/memory.png" width="19%" alt="Memory: search, and every memory on its own card">
  <img src="docs/screenshots/chat_dark.png" width="19%" alt="The same chat in dark mode">
</p>

## Principles

- **Yours.** No backend, no telemetry. Chats and memories stay on your device; API keys are encrypted with the Android Keystore.
- **Any model.** A data-driven provider catalog with connection tests, model lists, and per-message cost.
- **Transparent memory.** See what was remembered, undo it, review it, or turn it off.
- **Calm by design.** Quiet visuals, no engagement bait. English and 简体中文.

## Getting started

On the first start, choose a provider, paste your API key, and you can chat. For a model on your own computer, choose
Ollama or LM Studio and enter its address.

- **Move or back up your data:** Settings → Your data. The file holds everything except API keys, and it is not
  encrypted, so keep it somewhere safe.
- **Home:** swipe right (or tap ☰) for your chats, with Settings in the drawer's bottom corner; swipe left for the
  terminal tasks. At the top right, the brain opens Memory and the pencil starts over. Choose the model and how hard it
  thinks right in the composer; **+** adds an image or a text file, and turns on terminal mode, a persona or incognito
  for the next chat.
- **Thinking levels:** each model offers its own levels: the values sent to its API, such as `low`, `high`, `max` or
  `auto`, or the provider's own. Set them on the model's page: Settings → Models & providers → Models, then tap the model. Thinking is at the top.
- **Your language:** set it in Settings → About you. Memories are written in it (by default, your device's language).
- **From other apps:** share text or images to Cupcake. They wait in the composer until you send them.
- **Hardware keyboard:** Enter sends, Ctrl+N starts a thread, Ctrl+K switches the model, Esc stops a reply.

## Coding with Termux

Cupcake can work on small coding tasks on your phone: it reads and changes files and runs commands in
[Termux](https://termux.dev), which you install yourself. Nothing that changes a file or runs a command happens before
you allow it, and you see the exact command or diff first.

1. Install Termux from [F-Droid](https://f-droid.org/packages/com.termux/) or
   [GitHub](https://github.com/termux/termux-app/releases) (0.118 or newer; the Google Play build does not work).
2. Open it once and wait for the `$` prompt.
3. In Cupcake: Settings → Coding tools → Set up Termux. Allow Cupcake to run commands, copy the line shown into Termux,
   and tap Test.
4. Turn on **Terminal mode** with **+** in the composer (or start with the Coder persona), with a model that has the
   Tools capability. Files live in `~/cupcake` in Termux; each thread can use a project folder inside it. Swipe left
   on Home for the **terminal tasks**: these chats with the commands they ran and whether they are done, waiting for
   you or still running.

Install the tools you want the model to use in Termux, for example `pkg install -y python git nodejs`. File contents the
model reads and command output are sent to the chat's provider.

## Build

Requirements: JDK 21 and the Android SDK with `platforms;android-37.2` and `build-tools;36.0.0`.

```bash
echo "sdk.dir=$HOME/Android/Sdk" > local.properties
./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug
./gradlew installDebug            # with a device or emulator attached
```

Release APKs are signed with a key that is not in the repo; the build reads it from
`~/.config/cupcake/keystore.properties` when present (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). To try
the minified release build on your own device without it, sign it with the local debug key. Do not publish that APK.

```bash
./gradlew assembleRelease -PlocalRelease   # app/build/outputs/apk/release/app-release.apk
```

If lint fails with `Unable to create an instance of ...TypeDetails`, run `./scripts/fix-sdk-platform-xml.sh`
(see [DEC-001](docs/DECISIONS.md)).

## Documentation

- [Project plan](docs/PLAN.md): product scope, architecture, design system, roadmap
- [Decisions log](docs/DECISIONS.md): deviations from the plan and why
- [Changelog](CHANGELOG.md)

## License

[Apache License 2.0](LICENSE)
