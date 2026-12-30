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

## DEC-007: Phase 4 providers UI choices (2026-12-13)

- **Model ref:** `AppSettings.activeModelRef` (and later `Conversation.modelRef`) is the `ModelConfig` row id, a
  stable UUID that survives renames and refetches. `AppSettings.recentModelRefs` (newest first, at most 5) is a new
  DataStore key, `recentModelRefs`, stored comma-separated. It is additive, so no migration is needed.
- **Capability precedence:** for each field, provider metadata wins over the bundled catalog, which wins over the
  preset suggestion. Heuristics (only "vision" from `vl`/`vision`/`omni` in the id) apply only when nothing else is
  known. Saved rows are never overwritten by a fetch, so user edits always win. Within the catalog, entries for the
  provider's own preset win.
- **Fetch-merge:** a successful fetch flags saved ids the provider no longer lists ("Not listed by provider"). They
  stay enabled until the user acts. A failed fetch still opens the picker with saved and suggested models, plus the
  error.
- **Presets seed models:** a new provider from a preset gets the preset's suggested models, enabled. If no default
  is set, the preset's `defaultModelId` becomes the default, so the first provider is usable straight away.
- **Testing unsaved drafts:** "Test connection" in the editor builds the provider from the draft and uses stored
  secrets for empty secret fields. The result is recorded only for saved providers.
- **Formats offered in the editor:** only Anthropic Messages and OpenAI-compatible Chat Completions, the two
  adapters that exist. Presets in other formats are hidden from the add sheet.
- **Export:** the plan's single "Export" became a dialog with Save to file (SAF `CreateDocument`), Share (plain
  JSON via `ACTION_SEND`) and Copy import link.
  - Paste-import reads the clipboard only on an explicit tap.
  - Opened files are read with a 64 KB cap.
  - Deep links over 96 K characters are truncated, and the import screen reports them as too large.
- **Imported providers are always added as new rows.** Nothing is merged into or overwrites existing providers.
  They arrive without keys ("Needs a key"), and no default model is set from an import.
- **`FLAG_SECURE`** is set while the provider editor is open and cleared when it closes; the global "secure screen"
  setting (Phase 8) will need to keep it set app-wide. Verified on the emulator: screenshots of the editor are black.
- **"Apply to this thread"** in the switcher is hidden until threads exist (Phase 5). The effort selector writes
  `AppSettings.defaultEffort`, and its choices are the active model's `reasoningEfforts`.
- **Hilt in tests:**
  - `hilt-android-testing`, plus a debug-only `HiltTestActivity` (in `src/debug`, so absent from release builds).
  - `@TestInstallIn` modules replace the database (in-memory), the DataStores (a fresh temp file per component), the
    SecretStore (in memory) and the gateway (a scriptable fake).
  - `CupcakeAppTest` now runs as a `@HiltAndroidTest`.
- **API updates (Material3 1.5 / Compose 1.13):**
  - `rememberModalBottomSheetState` → `rememberBottomSheetState(Hidden, {Hidden, Expanded})`, wrapped as
    `rememberFullSheetState()`;
  - `ListItem` uses its trailing content-lambda overload;
  - password fields use `OutlinedSecureTextField`, behind a value/onValueChange adapter (`SecureTextField`);
  - `ExposedDropdownMenu` is now a top-level extension and needs an explicit import.
- **Build note:** KSP sometimes fails with "Number of loaded files in snapshots differs" after dependency changes;
  `./gradlew clean` fixes it.
- **Still unverified from DEC-006:** OpenRouter's `reasoning` toggles and the non-Anthropic model ids. Both need a
  live key, which this phase did not use (the fake gateway covers the UI flow).

## DEC-008: Phase 5 chat choices (2026-12-14)

- **No clock in the system prompt** (PLAN §4.11 has a "Now: …" line). The system prompt stays the same for a whole
  thread, and each user turn carries `<sent_at>…</sent_at>` from its `createdAt`. A changing system prompt would
  defeat provider prompt caches. Phase 7 memories should follow the same rule.
- **Thinking is not replayed** in plain chat; signatures are still stored. Revisit for tool loops (Phase 10), where
  providers need it back.
- **Failures become replies.** A missing key, no model or a network error is stored on the assistant message and
  shown as an error card. Retry replaces a failed reply that has no text; one with partial text is kept next to the
  new one. Retry is offered on the last message only until variants arrive in Phase 6.
- **New error code `connection_lost`** for a connection that drops during a reply; `network` means it never connected.
- **Titles** are generated in the app scope, not WorkManager. The model is the utility model from settings, then the
  same provider's small model, then the chat model. The plan's "cheapest favorite" could have sent the text to another
  provider without the user choosing that.
- **Token estimate:** 3.5 characters per token, CJK characters one token each. Unknown context is taken as 32,768.
  The "not sent" divider is in memory only and is lost when the app restarts.
- **Markdown:** the library's incremental streaming parser replaces the plan's plain-text fallback above 8k
  characters.
  - Its default size animation is off: it clipped the newest line while streaming (`MarkdownMessageTest`).
  - Remote images are never loaded, since a reply could leak chat content through an image URL. Links open only for
    http, https and mailto.
- **Follow scrolling** reacts to list layout, not to state, because parsing finishes after the state changes.
- **Interrupted replies:** only messages created before this process started are marked, so a reply sent during launch
  is safe.
- **Persona chip** hidden on Today until personas can be chosen (Phase 7).
- **`ksp.incremental=false`:** replaces the `clean` workaround from DEC-007. The snapshot error came back several times
  a day.
- **Emulator check** (`api36`, fake server): streaming, Stop, Retry, HTTP 529, a dropped connection, a killed process
  and the per-thread model all worked. Frame times while streaming (median about 70 ms) match scrolling finished text
  (65 ms) on this software-rendered debug setup, so smoothness still has to be judged on a real phone.
- **Not verified:** any real provider. That needs a live key.

## DEC-009: Phase 6 threads and image choices (2026-12-14)

- **Deleting a thread** hides it at once and deletes it when the Undo snackbar is over (10 seconds, or longer when the
  accessibility settings ask for it). If the app dies first, the thread comes back rather than being lost. Deleting
  from inside a chat asks first and has no Undo.
- **Variants** are sibling messages. Regenerate works on any reply; editing a question reuses its images. Branches
  cannot change while a reply is streaming.
- **Deleting a message** deletes what follows it in that version, then shows another version if there is one. An image
  file is deleted only when no message uses it, and unused files older than a day are swept at startup.
- **Sending into an archived thread** moves it back to Threads.
- **Images** are stored as JPEG (quality 85, long edge at most 1,568 px) from fresh pixels, so no metadata survives.
  At most 8 per message and the 20 newest per request. If a model has no vision or a file is gone, the message says
  "[1 image not included]" instead.
- **Search** uses `LIKE`, not FTS: FTS tokenizers do not split Chinese text. No schema change. (Replaced by DEC-033.)
- **Not done here:** the model glyph in thread rows (providers have no glyphs), and "Remember this" and the persona per
  thread, which come with Phase 7.
- **Rename dialog has no UI test.** Robolectric measures any text field in an `AlertDialog` forever. On the emulator
  the dialog draws no frames at rest, so this is the test environment and not the app.
- **Emulator check** (`api36`, fake server): picker, sending an image, regenerate, edit, versions, delete, details,
  rename, swipe with Undo, archive, pin, search and export. No crashes. Real providers are still unverified.

## DEC-010: Phase 7 memory and persona choices (2026-12-14)

- **Where memories go in the prompt:** the first question of a thread picks the memories for the system prompt, and they
  stay there, so the prompt remains a stable prefix (DEC-008). Later turns add only newly relevant ones inside that
  user turn (at most a quarter of the budget per turn, twice the budget in total). Everything is rebuilt from the
  memory ids stored on each reply. Edited memories are sent in their current form; deleted ones disappear.
- **Dates** next to memories are absolute, because relative ones would change the prompt from day to day.
- **The prompt says whether the app learns from this chat**, so the model does not promise to remember when it will not.
- **"Learn from chats" off** stops learning only. Existing memories are still used. Incognito, or a persona with memory
  off, does neither; incognito also leaves out the profile.
- **What may be learned** is tracked per thread by message position. Messages sent while learning was not allowed are
  marked as read, so turning incognito off never exposes them.
- **A request to forget** archives the memory (it can be undone), also in review mode, because the user asked for it.
  Discarded, undone and archived statements are not learned again.
- **A change in review mode** waits as a proposal next to the old statement. Approving it archives the old one.
- **Background work** has no network constraint: WorkManager counts only validated internet access, which a phone using
  a model on the local network may not have. Failures retry with growing delays, at most 4 times.
- **The helper model** defaults to the chat's provider, so text never reaches another provider unless the user picks
  one. The setting says so.
- **Kept small:** at most 40 known memories, 30 messages and 10 changes per run. No embeddings. No schema change.
- **Not done:** persona accent colors (stored, not used). Built-in persona names and instructions are English only.
- **No UI test for dialogs and sheets with a text field** (DEC-009); their contents and the logic are tested instead.
- **Emulator check** (`api36`, fake server): learning through WorkManager, also after the emulator was restarted; undo,
  update, forget, review, source link, pin, delete with Undo, adding, profile, incognito, personas, helper model list
  and "Forget everything". No crashes. The emulator froze once while memory on the computer was low; after a restart the
  same steps worked. What a real model extracts is still unverified.
- **Known noise:** a full test run prints one empty "Exception in thread" line. It comes from Robolectric's image decoder
  in the `ImageProcessorTest` case with a deliberately unreadable picture, and is harmless.

## DEC-011: Phase 8 backup, first-run and settings choices (2026-12-14)

- **Backup format:** `personalagent.backup` version 1, as JSON. With images it is a ZIP holding the same JSON as
  `backup.json` plus `images/<name>`. The domain classes are serialized as they are; a stored version 1 file in the
  tests fails when a change would make old files unreadable.
- **In the file:** providers, models, personas, threads (incognito ones too), messages, memories, profile, settings.
  **Not in it:** API keys, secret header values, connection test results, usage statistics and the memory change log.
- **Not encrypted.** The export row says so. A password option is a candidate for later.
- **Importing merges.** Items whose id exists on the device are kept, whole threads included, so importing the same file
  twice changes nothing. Settings and profile are replaced only with the switch, which is on by default only when the
  app is empty. Built-in personas are replaced only if they were not edited here.
- **A file can be damaged or manipulated,** so unknown references are cleared, image names are reduced to safe names,
  memories pass the secret filter, sizes are limited, and the hosts chats would go to are shown before importing.
  The database part is all or nothing.
- **"Delete everything"** needs a typed word, stops running replies and memory work, and returns to the first-run steps.
- **First-run steps** show only when nothing is set up. Skipping counts as done.
- **Theme** also goes to `UiModeManager.setApplicationNightMode`, so the splash screen and system bars match.
- **Shortcuts:** `targetPackage` must be literal, so debug builds have their own `shortcuts.xml`; a test compares them.
- **Shared images** are taken only from `content://` addresses. A shared file path could name the app's own files.
- **Not done from PLAN §2.8:** "density" (the font size setting and Android's display size cover it) and "clear
  attachments cache" (unused files are already removed at every start). The default persona is set under Personas.
- **`v0.1.0`** is tagged on `main`, after the phase branches were merged in one pull request. No APK is published with it.
- **Emulator check** (`api36`, minified release build, fake server): a fresh install reached the first streamed reply in
  83 seconds, driven by a script. Also: sharing from Photos, launcher shortcut intents, export with an image, delete
  everything, restore, keyboard shortcuts, hidden screen, dark theme, text size, licenses, and learning in the
  background. No crashes. Real providers, a real phone and TalkBack itself are still unverified.

## DEC-012: Interface pass after 0.1.0, and images with DeepSeek (2026-12-14)

- **Screens slide** (400 ms) instead of Navigation 3's default 700 ms cross-fade. Tabs move sideways in the order of the
  bar; pushed screens cover the whole window, bar included, and Back (also the gesture) uncovers what was below.
- **The tabs are one screen** for Navigation 3 (`TabsKey`, `TabHost`). The saved back stack is unchanged
  (`[Today, tab, pushed…]`); `TopLevelNavigator.screens` derives what is shown. Tabs now keep their scroll position,
  search and loaded data, because they share one ViewModel store.
- **The top right corner of every tab is Settings.** The button belongs to `TabHost`, not to the pages, so it cannot move.
  Page actions go left of it (`TabTopBar` leaves the space). Memory settings moved from that corner into the Memory page,
  as in the wireframe in PLAN §6.5.
- **No swiping between tabs with a finger.** Swiping a thread archives or deletes it, so the same movement would mean two
  things on one screen.
- **One-line input is 48 dp high** (composer 56 → 48, search 57 → 48). That is the smallest touch target in PLAN §6.6, so
  it should not get lower.
- **Settings with a list open a searchable sheet** (`ChoiceRow`), grouped by provider for models. Menus are only for
  actions (`ActionMenu`). Short choices such as the theme are visible at once (`SegmentedChoice`).
- **`bodyLarge` is 16/24 now;** chat messages keep 16/26 as `MessageTextStyle`. The larger line height made every row and
  text field taller.
- **The incognito chip is only an icon,** so model, persona and incognito fit on one line. Text below says when it is on.
- **DeepSeek:** `deepseek-flash` reads images and `deepseek-v4-pro` does not, according to
  [the vision guide](https://api-docs.deepseek.com/guides/vision/) (read 2026-12-14). The bundled data said neither
  does, and the app offers images only to models with Vision. Three corrections:
  - the bundled data;
  - model lists that only name input types (`input_modalities` next to the id) now change only that capability;
  - saved models are never overwritten by a fetch (DEC-007), so database version 2 turns Vision on once for DeepSeek Flash.
    Same tables, no schema change.
- **Not covered:** a backup or provider file from 0.1.0 still has the old value. The message on the image button says
  where to turn on Vision.
- **Emulator check** (`api36`): upgrade from 0.1.0 with data, tab and back gestures in slow motion, landscape, Chinese,
  keyboard, and a photo sent to a local stand-in that applies DeepSeek's documented rules for images. DeepSeek itself is
  still unverified, because that needs a key.

## DEC-013: Ask models for Markdown (2026-12-14)

- **Problem:** replies came back as plain prose, although the chat renders Markdown (headings, lists, tables, code). The
  system prompt said "plain language; Markdown only when it helps", and most models read that as "no Markdown".
- **Change:** the prompt now says the app renders Markdown and names what to use it for (headings for longer answers,
  lists for steps and options, bold for key points, tables for comparisons, fenced code with a language tag). The voice
  stays concise and warm, and short conversational replies stay a sentence or two.
- Existing threads get the new prompt on their next message. That changes the system prompt once inside those threads,
  which costs one prompt-cache miss; it is not repeated.

## DEC-014: Phase 10a coding tools choices (2026-12-15)

**Checked on the `api36` emulator** with Termux 0.118.3 (GitHub x86_64 build, SHA-256 checked against the release's
sums) and the fake LLM server:
- The system dialog appears for `com.termux.permission.RUN_COMMAND` ("Allow Cupcake to execute arbitrary commands
  within Termux environment and access files?"). Revoking it shows the chat banner, which leads to setup.
- Before `allow-external-apps` is set, Termux answers with an error naming it; setup points to step 4. After it is set
  and Termux restarted, the probe answers in 0.1–0.3 s.
- `demo coding` lists without asking, writes `hello.sh` and runs it after approval; the file is on disk and the model
  quotes "Hello from Termux". `bash -lc` adds nothing to the output.
- Stop during `sleep 60` ends `timeout`, `bash` and `sleep` in Termux; the card says Stopped and Continue is offered.
- Deny on `rm -rf x` shows "Deletes files", runs nothing and tells the model not to retry.
- **Starting commands from the background works:** with Cupcake behind the launcher, `loop` ran 12 steps (11 started in
  the background), all OK; Continue resumed the same reply to 24. Termux targets SDK 28, so Android's background
  foreground-service limit does not apply.
- The fake server's pairing check (400 on an unanswered call) never fired in 38 requests, including after Deny, Stop and
  Continue.
- Upgrading an emulator that had 0.1.x data (database 2) to 3 kept everything; the Coder persona was seeded.
- The minified release build (`-PlocalRelease`) contains `termux/cupcake.sh` and reaches Termux, so R8 keeps the script
  and the result receiver.
- The emulator image had Wi-Fi on but not connected after a cold boot; `cmd wifi connect-network AndroidWifi open`
  fixes it. Useful for later emulator checks.

**Not checked (no keys):** a real provider's tool loop. In particular Anthropic thinking replay across steps, DeepSeek
accepting `reasoning_content: ""` on turns without thinking, Gemini's thought signature location in its OpenAI endpoint,
and whether OpenAI's GPT-6 needs the Responses API for tools. GPT-6 models therefore keep the Tools capability they
have; if they reject tools, the error card shows it.

**Changes from the plan:**
- **Files are capped at 128 KB, not 192 KB.** A write's content travels base64 on stdin inside the intent, and Android
  parcels strings as UTF-16: 192 KB would be over 500 KB in one binder transaction.
- **`ToolKind` and the tool names live in `domain/model`** (`CodingTools`), next to `ToolPolicy`, because settings,
  backups and the UI need them without the tool framework.
- **Termux's result receiver uses one shared bus,** not Hilt: the system creates the receiver, and a Hilt receiver
  cannot be tested under the plain test application.
- **Thinking is replayed in tool threads (revisits DEC-008).** Plain chat is unchanged. Replayed thinking now counts
  toward the context budget.
- **DeepSeek's `reasoning_content` is sent back with tools (revisits DEC-006).** Its thinking-mode guide requires it
  in requests with tools; without tools it is still never sent. Provider option "Send reasoning back with tools":
  Automatic (DeepSeek's preset and host), On, Off.
- **Turning tools on or off, or changing the project folder or a policy, changes the system prompt and tool list once**
  in that thread (one prompt-cache miss), like a persona change.
- **History with tool parts is sent as plain text when tools are not offered** (model without Tools, Termux not ready,
  tools off): providers reject tool blocks in a request without tools.
- **Notifications for approvals that wait in the background** and a foreground service for long loops stay out of 10a,
  as planned. A loop keeps running in the app scope; if Android kills Cupcake, the reply is Interrupted and Continue
  goes on.

## DEC-015: Version 1.0.0 and release signing (2026-12-15)

- **The first published release is 1.0.0** (versionCode 2), not 0.2.0 as §9.2 proposed: the user's choice. It contains
  Phases 0–8 and 10a. 0.1.0 was tagged but never published as an APK.
- **Release signing:** an RSA 4096 key in a PKCS12 keystore (alias `cupcake`, certificate `CN=Cupcake, O=Cupcake`,
  valid until 2126), kept outside the repo in `~/.config/cupcake/` with its passwords in `keystore.properties` (both
  mode 600). Every later release must be signed with this key, or installs cannot update; back both files up.
  Certificate SHA-256: `4A:75:C2:21:08:91:EE:28:13:9A:83:59:8E:2C:2E:A8:B7:1D:92:15:5B:CF:79:0F:04:0C:91:CA:3F:E7:D7:16`.
- The build signs release APKs only when that file exists (or `-PcupcakeKeystore=` names another); CI builds stay
  unsigned. Moving the key into GitHub Actions secrets (PLAN §10) is left for later.
- Releases go to GitHub Releases with the APK and its SHA-256.

## DEC-016: Home redesign, drawer, Tasks tab and text files (2026-12-15)

Asked for by the user after 1.0.0; it changes the shell described in PLAN §6 (D3 "Home = Today screen" stays).

- **Navigation:** the bar is Today · Tasks · Memory. Threads moved into a modal drawer on Home (¾ of the width, at most
  360 dp), opened by ☰ or a swipe on Home; it holds search, the archive and, in its bottom corner, Settings. The
  top-right button of Home starts a new chat. The fixed Settings button of the tab host is gone. Rows in the drawer
  have no swipe actions: a swipe there closes the drawer, so archive and delete are in the long-press menu (and in the
  accessibility actions). Material3 moves focus into an opening drawer; the drawer's title takes it, so search does
  not bring up the keyboard. A closed drawer is hidden from screen readers.
- **Tasks** is a view over threads with tools on (newest 30, not archived): state from the active branch's last reply
  and the coordinator's live reply and tool activity; the latest four calls. No new storage.
- **Composer:** two halves (text; model, effort, +, Send). The navigation bar hides while the keyboard is up, so the
  composer sits on the keyboard. **+** is a bubble with Image, File, Terminal mode, and on Home also Persona and
  Incognito; a switch closes it and the composer shows what is on as chips.
- **Model and effort are bubbles** (`BubbleMenu`) instead of the switcher sheet, which is removed. On Home a choice
  applies to the next chat (thread override) and also becomes the default, as the last choice usually is; in a chat it
  applies to that chat only. Settings gets "Default model".
- **Text files** are a new part type `FILE` with a `file_name` column (schema 4, `MIGRATION_3_4`). Only UTF-8 text,
  at most 5 files of 200 KB; contents go before the user's text as `<file name="…">` blocks. `Message.text()` leaves
  them out, so titles, memory extraction and search use only what the user wrote. Backups carry them as they are.
- **Language:** `UserProfile.language` ("About you"). The memory extractor writes and updates memories in it, or in the
  device language (its English name) when empty; chats get it as "Native language" in the profile lines.

**Released in 1.1.0** (versionCode 3, 2026-12-15), signed with the DEC-015 key.

## DEC-017: Home without a navigation bar, Memory page, thinking levels per model (2026-12-18)

Asked for by the user after 1.1.0; it revises DEC-016's navigation (D3 "Home = Today screen" stays).

- **No navigation bar.** Home is the root and fills the screen. A swipe toward the end opens the chats drawer as before
  (¾ of the width); a swipe toward the start pulls in the terminal tasks on a page that covers the whole screen
  (`HomeHost`, `SidePageState`). Back, the page's arrow or a swipe the other way closes it. Material's drawer takes any
  horizontal drag on Home, so the tasks swipe looks at the touch first (the Initial pass) and takes only a drag toward
  the start, leaving the rest to the drawer and to scrolling. Screen readers open the tasks with a custom action on
  Home; covered, Home is hidden from them. `TasksKey` is gone; the page's state lives in `CupcakeApp`, so it stays open
  under a chat opened from it. The navigation-suite dependency is removed.
- **Memory is a pushed screen** (`MemoryKey`), opened from a button at the top end of Home before New chat, and from a
  chat's memories. It keeps only the search field and the memories, each on its own card (kind, pin, date on a quiet
  line), with memories waiting for review first. The kind filter chips and the paused banner are gone; the archive is a
  link at the end of the list. "About you" moved to Settings → You; learning, review, budget, export and forgetting
  were already in Settings → Memory.
- **Home's greeting** is one line: the time-of-day greeting with the name from About you, or a persona's own greeting.
  The date and "What's on your mind?" are gone. The composer's gap above the system bar is 4 dp instead of 8 dp (Home
  and chat).
- **Thinking levels per model.** Providers name their levels differently and models take different ones, so a model's
  editor lists every level by its API name (`ReasoningEffort.code`: none, minimal, low, medium, high, xhigh, max) to
  pick from, and a default level (`GenerationDefaults.reasoningEffort`, or the provider's default). The composer's
  bubble offers exactly the picked levels, by those names, with the app's word below. `MINIMAL` is a new level
  (OpenAI's `minimal`); enums are stored by name, so old data reads unchanged. `NONE` is listed in
  `reasoningEfforts` only when the user offers it, which also marks the API as taking it (`canDisableReasoning`); a
  fetch never lists it. Adapters send `code`. Levels stay a fixed set rather than free text: settings, personas,
  threads and backups store the enum.

**Released in 1.2.0** (versionCode 4, 2026-12-18), signed with the DEC-015 key.

## DEC-018: Thinking levels are free values (2026-12-18)

Asked for by the user after 1.2.0; it revises DEC-017's fixed set of levels.

- `ReasoningEffort` is a value class around the exact string sent to the provider (`reasoning_effort`,
  `output_config.effort`, OpenRouter's `reasoning.effort`), not an enum. Common values (`COMMON`: none, minimal, low,
  medium, high, xhigh, max, auto) are quick picks on a model's page; any token of letters, digits and `_ . : -` up to 32
  characters can be added (no commas: the model row keeps levels comma-separated). Values are sent unchanged; only
  `none` keeps its meaning of thinking off.
- Storage stays TEXT: a Room `TypeConverter` for the conversation, persona and model columns, the DataStore key and a
  serializer for backups and the catalog. Enum names written by older versions ("HIGH") read as today's values
  ("high"); no schema change. Known levels sort by strength, others after them in the order added.
- Settings and personas still offer only the common values as a default; a model's own values are picked per model or
  per chat. A default that the model does not list is not sent (as before).
- The composer's text field is inset 20 dp from the sides and 16 dp from the top, and its bottom row 12 dp/8 dp, so
  nothing sits close to the 32 dp corners; Send sits concentric in its corner.

**Released in 1.3.0** (versionCode 5, 2026-12-18), signed with the DEC-015 key.

## DEC-019: A page per model (2026-12-18)

Asked for by the user after 1.3.0: the thinking levels were hard to find in the edit dialog, under a Reasoning switch
that was often off.

- **The model editor is a pushed page** (`ModelEditorKey`, `ModelEditorRoute`/`ModelEditorScreen`, `ModelDraft`), opened
  by tapping a model's row or ⋮ → Edit. Its first section, Thinking, is always shown: the Reasoning switch, then either a
  notice that nothing is sent and the composer shows no thinking button, or the levels editor (with a notice while no
  level is picked). Details (name, context, max output, prices) and capabilities (vision, tools) follow. Save sits in the
  top bar; leaving with changes asks first. The dialog is removed.
- **Every row in the models list has a thinking line:** the levels, "Thinking: not set" (Reasoning on, nothing picked)
  or "Thinking: not set · Reasoning off", the last two in the accent color.

**Released in 1.3.1** (versionCode 6, 2026-12-18), signed with the DEC-015 key.

## DEC-020: Phase 10b everyday tools choices (2026-12-19)

Phase 10b as planned in PLAN §9.3, with the owner's defaults for its open questions (§9.3.21): everyday tools on in
every chat whose model can use tools, with one switch; Save note, Set reminder and Remember run without asking while
Read web page asks; `USE_EXACT_ALARM`; Claude web search on, at most 5 searches per reply. Approval notifications offer
only Deny, Home gets a Notes button, and the side page is renamed. Nothing was cut.

**Choices**
- **Default policies** are those of the §2.6 table. Unlike the coding tools, everyday writes run without asking: they
  change only Cupcake's own data, and each shows in the chat with Undo or Cancel. A write still asks, allowed once
  only and without "Don't ask again", when the chat holds web content or a note looks like a secret; `web_fetch` also
  asks for an address that does not appear in the chat. Imports never loosen a policy or allow local addresses.
- **Web search version `web_search_20250305`:** the same behavior on every model that has search, with no
  `allowed_callers`, code execution blocks or container ids to carry, and eligible for zero data retention.
- **Current-turn thinking on Anthropic** (revisits DEC-014): only the thinking after the last user message is sent back.
  Models with preserved thinking check each replayed block against everything before it and answered 400 "bound to a
  different conversation" once anything in between changed. The gateway's resend without thinking also catches that
  error. DeepSeek still gets every turn's `reasoning_content` when tools are offered.
- **`Message.text()`** joins adjacent TEXT parts directly, without a separator: a cited answer arrives as several text
  blocks that make one paragraph.
- **Tasks:** the side page is called Tasks and lists reminders first, then chats in Terminal mode and any chat whose
  tool call waits or runs.
- **`USE_EXACT_ALARM`:** granted at install, so reminders need no permission step (Cupcake is sideloaded, D2).
  `SCHEDULE_EXACT_ALARM` remains for Android 12 (maxSdk 32). Without exact alarms, reminders fall back to inexact ones
  (up to about an hour late) and the Tools page links to the system setting. This must change before any Google Play
  listing.
- **No HTML library:** `HtmlText` is a small pure-Kotlin tokenizer and renderer (headings, lists, tables and links as
  Markdown; script, style, nav, footer and comments dropped). jsoup was not needed.
- **D9 exception:** a search card lists its sources as links that open in the browser, and a cited answer carries `[n]`
  links. Other tool output stays plain monospace text.
- **One prompt change in existing chats:** from their next message they get the `<everyday_tools>` block in the system
  prompt, once; after that it stays stable within the thread.

**VERIFY outcomes**
- Robolectric 4.18.1 has `ShadowAlarmManager.setCanScheduleExactAlarms`.
- The eight icon names exist in Material Symbols Rounded (`sticky_note_2`, `travel_explore`, `public`, `alarm`,
  `schedule`, `notifications`, `open_in_new`, `build`). Whether `ic_stat_cupcake` reads well at 24 dp was not judged on
  a device.
- On API 36, `adb shell cmd time_zone_detector suggest_manual_time_zone` is refused: the shell lacks
  `SUGGEST_MANUAL_TIME_AND_ZONE`. `adb shell cmd alarm set-timezone <Olson id>` works.
- Not verified, for lack of keys: whether citations always arrive as `citations_delta` (a `citations` array on the
  block's start is read too); whether another Claude model, or a request without the tool, accepts raw search blocks
  (they go only to the same model with search offered, flat text otherwise); the wording of the disabled-search error
  (matched on "web search" with "not enabled" or "disabled", otherwise the generic invalid-request card); pause
  continuations on models that reject prefill; the "bound to a different conversation" matcher; DeepSeek's `""`
  reasoning (DEC-014); the OpenRouter web plugin tip in the README.

**Emulator acceptance** (`api36`, fake server, PLAN §9.3.16)
- Steps 2–15 pass:
  - an upgrade over 1.3.0's database (version 4) keeps every row;
  - the everyday cards, and the notification permission asked from the reminder card;
  - an exact `RTC_WAKEUP` alarm (`exactAllowReason=policy_permission`) that fires on time, in forced Doze, and after a
    reboot without the app being opened (`RescheduleReceiver` ran 24 s after boot);
  - a zone change keeps the instant, and Tasks shows both zones; cancel from the card and from Tasks; "Missed" with
    notifications revoked;
  - `web_fetch`: a local address refused, or asked with its chips once allowed; HTML as text; GBK; offsets; PDF
    refused; the 2 MB note; redirects;
  - asking after web content; approval notifications (Allow from the chat, Deny from the shade, a killed process);
  - Notes; `remember` with Undo and with review; incognito chats without notes or `remember`;
  - the fake Claude search scripts (replay, a model switch, pause, mixed, search turned off), with no 400 from the
    server's checks.
  These runs also stand in for the receiver tests that were left out (alarm, reschedule and approval receivers).
- Step 16 (backup and "Delete everything") was not run on the device, because it would have wiped the emulator's data;
  `BackupManagerTest` now covers alarms after a restore and after "Delete everything". Step 17 (zh-CN, dark theme, font
  scale 2) is covered by the goldens. Step 18 (live keys) was not run.
- Found and fixed:
  - API 36 blocks the network of apps in the background (the `APP_BACKGROUND` firewall chain) and cuts their sockets.
    After an approval waited in the background, the next `web_fetch` reused a dead pooled connection and, with retries
    off, failed. The web client now keeps no idle connections.
  - On Notes, and on Memory since 10e, closing an editor sheet over a focused search field brought the keyboard back
    over the "deleted" snackbar, hiding Undo. Both pages clear focus before a sheet opens and lift the snackbar above
    the keyboard.
- Open: the same firewall chain means a reply still streaming when Cupcake leaves the screen can lose its connection
  (not tested). A notification action gives a short allowance, so Deny from the shade completes. A foreground service
  for long replies stays out of scope (§9.3). Tested and fixed in DEC-023.

**Released in 1.4.0** (versionCode 7, 2026-12-19), signed with the DEC-015 key.

## DEC-021: Phase 9a prompt caching choices (2026-12-20)

Phase 9 is split into six releases (PLAN §9.4.1); 9a is Anthropic prompt caching, honest cache costs and a stopgap
for GPT-6 tools, as planned in PLAN §9.4.2–§9.4.19. The owner chose the defaults for its open questions: 1 hour by
default with 5 minutes for tool steps, on by default only for Anthropic's API, the GPT-6 stopgap in 1.5.0 (no 1.4.1),
and caching before the Responses adapter. Nothing was cut.

**Choices**
- **Order within Phase 9:** caching comes before the OpenAI Responses adapter, although §9 used to say Responses would
  come first. Caching is smaller and pays off at once for the default provider, whose chats carry about 1,500 tokens of
  tool definitions since 10b. GPT-6 Astra and Sol get no tools over Chat Completions until 9b (see below).
- **Explicit marks, not the top-level `cache_control`:** at most three, on the system prompt (or the last tool without
  one), the previous question and the last user turn. The positions are tested by goldens, gateways that refuse the
  top-level field are not hit, and the previous-question mark still finds the last write after a long cited answer or
  a tool turn, where the automatic mark's 20-block look-back would miss. Marks never go on assistant blocks, so
  replayed blocks go back exactly as received.
- **Lifetimes:** the setting's lifetime (1 hour by default) for the system prompt and questions; 5 minutes on tool
  results, which also keeps every one-hour mark ahead of the 5-minute ones.
- **Price rule per format:** `CachePriceRule.ANTHROPIC` fills in missing cache prices with Anthropic's multipliers
  (reads 0.1×, 5-minute writes 1.25×, one-hour writes 2×); other formats keep the input price. Rows saved by 1.4.0 have
  no write price and fetches never overwrite saved rows (DEC-007), so the rule prices them right without a data
  migration. Every Anthropic model in the presets and the catalog also gets exact cache prices (catalog 2026.12.20).
- **Schema 6** adds `cache_write_1h_tokens` to `messages` and `usage_events`. The backup format stays version 1.
- **Refused marks:** a 400 naming `cache_control` makes the gateway resend once without marks; that provider gets none
  until the app restarts. Nothing had streamed, so nothing is paid twice.
- **Thinking replay unchanged** (current turn only, DEC-020). After a tool turn, the next turn writes that turn's steps
  to the cache once more.
- **GPT-6 stopgap:** OpenAI's guides (read 2026-12-20) say GPT-6 Astra and GPT-6.1 Sol need the Responses API for tool
  calling. On OpenAI's API (preset `openai` or host `api.openai.com`) over Chat Completions, `gpt-6(.N)-astra` and
  `gpt-6.N-sol` (N ≥ 1) are offered no tools, and Terminal mode shows the "model can't use tools" banner. 9b replaces it.
- **Deferred beyond Phase 9:** Anthropic dynamic filtering (`web_search_20260318`) and the server-side web fetch.
- **Settings → Chat summary** now reads "Enter key, thinking, effort, caching" (zh: 回车键、思考过程与强度、用量、缓存),
  so the new row is found; the English line drops "usage" to fit on one line.

**VERIFY outcomes** (no Anthropic or OpenAI key was available)
- Not verified: whether `message_delta.usage` repeats `cache_creation` (a later event without it keeps the earlier
  count, tested); whether `thinking.display` invalidates the cache; the wording of a real refusal (the matcher needs only
  "cache_control"); which GPT-6 models really reject tools on Chat Completions; real cache reads and one-hour writes.
  `AnthropicLiveTest` has a case for the last one.

**Emulator acceptance** (`api36`, fake server, PLAN §9.4.14)
- Step 2: the debug app's database at version 5 (23 threads, 103 messages, 156 usage events) upgraded to 6 with every
  row kept.
- Step 3: a custom Anthropic provider at `10.0.2.2:8787` on Automatic sent no marks.
- Step 4: with the provider option On (saved through the editor), the first message sent `marks=1h,1h` and wrote 1,549
  tokens; the second read 1,549 and wrote 133, and the usage line said "1.5K cached".
- Step 5: `demo everyday` ran five steps with `marks=1h,1h,5m` and growing reads, with no 400; the next message read up
  to the previous question.
- Step 6 (with `--cache-seconds 5`): after the entries expired, the read was 0 and a new write followed.
- Step 7: "Keep for 5 minutes" sent only `5m` marks; Off sent none.
- Step 8: with `--refuse-cache-control`, one 400, then the same request without marks, and the next message without
  marks at once.
- Not run on the device: step 9 (cost by hand; `GenerationCoordinatorCacheTest` checks the same numbers) and step 10
  (GPT-6 through the OpenAI preset; `ToolSupportTest` and `GenerationCoordinatorEverydayTest` cover it, the Terminal
  mode banner only by reading the code). Step 11 is covered by the en and zh goldens; dark and font scale 2 were not
  recorded for the new rows. Step 12 needs keys.

**Released in 1.5.0** (versionCode 8, 2026-12-20), signed with the DEC-015 key.

## DEC-022: Phase 9b OpenAI Responses choices (2026-12-21)

9b is the OpenAI Responses adapter, OpenAI web search and OpenAI cache prices, as planned in PLAN §9.4.20. Its open
questions were not put to the owner; the work follows every default, which the owner can change in review: schema 7
plus a one-tap switch, every turn's reasoning replayed, OpenAI search on by default for OpenAI's API, OpenAI's own
caching left as it is, a 128K window while search is offered, inline links without `[n]` markers, the widened stopgap
in 1.6.0 (no 1.5.1), no GPT-6.1 Terra in the preset, release 1.6.0. Nothing was cut.

**Choices**
- **Stateless:** `store: false`, no `previous_response_id`; every request carries the whole window, as for the other
  formats.
- **The system prompt is the first `developer` message, not `instructions`:** from GPT-6.2 on, `instructions` are
  placed after the input and billed uncached on every request, while a leading developer message is cached.
- **Raw or flat:** every output item is stored as received (`response.output_item.done`) and goes back raw only to the
  same format and model with thinking replayed; otherwise the history is flat. A reasoning item goes back only with its
  `encrypted_content` and with the raw item that followed it; an item whose reasoning was left out loses its id (a
  function call) or goes as text (a message or search item), because the API is reported to reject an id without its
  reasoning. With thinking not replayed, calls of the same model go back as id-less `function_call` items.
- **Every turn's reasoning** goes back, as OpenAI documents for stateless use; `reasoning.context` is not sent. A
  changed prefix fails nothing: the API drops the reasoning after it (`input_transformations`).
- **`strict: false`** on function tools: left out, Responses now tries to make the schema strict.
- **No `prompt_cache_key` or `prompt_cache_options`:** a key would stop new chats from sharing the cached system prompt
  and tools, and GPT-6 does not need it for routing. OpenAI's implicit caching stays at its 30-minute default.
- **`CachePriceRule.OPENAI`** (reads 0.1×, 30-minute writes 1.25×, 12-hour writes 2.5×) for OpenAI's API (preset
  `openai` or host `api.openai.com`) in either OpenAI format; usage there used to price cache reads at the full input
  price. Every GPT-6 entry in the presets and catalog has exact cache prices (catalog 2026.12.21).
- **OpenAI web search** is offered like Claude's: Settings → Tools → Web search, the Tools capability and the provider's
  web search option (Automatic: on for OpenAI's API). Location is the time zone only; `max_tool_calls` is the
  searches-per-reply setting; $0.01 per `search` action (failed calls and page actions are not counted). The search
  result lives in the call item, so its result part has no replay. While search is offered, the planner uses at most
  128K tokens.
- **Inline links:** OpenAI's answers carry Markdown links to their sources, so `withCitations` adds `[n]` only for
  cited addresses the text does not already link. Untitled sources take a citation's title.
- **Widened stopgap:** every GPT-6 model on OpenAI's API gets no tools over Chat Completions (`^gpt-6(\.\d+)?-`):
  OpenAI's guides (2026-12-21) list 6.1 Terra and the 6.2 models as needing Responses too, and GPT-6 Sol and Luna call
  functions there only with effort `none`.
- **Two gateway recoveries:** a 400 naming reasoning summaries resends once without them (`summaryRefused`, until the
  app restarts); a 400 about reasoning items or encrypted content resends once with a flat history (the existing
  thinking resend). Nothing is resent after content.
- **Schema 7, data only:** providers made from the `openai` preset on `https://api.openai.com/…` move to OpenAI
  Responses, and their three preset GPT-6 rows get cache prices (where the 1.5.0 input price is unchanged), 1,050,000 /
  128,000 limits (where none is saved) and no effort `none` for Sol and Astra (unless the user offered it). Relays,
  custom, imported and restored providers keep their format; the editor offers **Switch to OpenAI Responses** for an
  OpenAI-compatible provider on api.openai.com. The backup format stays version 1.
- **Editor:** the API format is a dropdown (three long labels do not fit side by side at large font sizes); Advanced
  for OpenAI Responses has the models path and web search, and keeps the Chat-only options stored for a switch back.

**VERIFY outcomes** (no OpenAI key was available)
- Not verified: the wording of the pairing errors and of the summary refusal (matchers are tolerant, and the fake
  server uses the community-reported wordings); the levels of GPT-6.2 Sol and Astra (`xhigh`, `max`); whether the 128K
  search limit covers the whole request; whether failed searches are billed; whether replayed search items add tokens;
  real cache numbers. `OpenAiLiveTest` (`PA_LIVE_OPENAI_KEY`) covers the replay round trip, a search and `max` on Sol.

**Emulator acceptance** (`api36`, fake server with `--cache-seconds 30`, PLAN §9.4.20)
- Upgrade: the signed release installed over 1.5.0 (database 6, seeded with an OpenAI preset provider on
  api.openai.com and one at `10.0.2.2:8787/v1`). The database became version 7 with every thread, message and part
  kept; only the api.openai.com provider moved to Responses, and its Sol and Luna rows got cache prices, 1,050,000 /
  128,000 and (Sol) no effort `none`. The other providers kept their format.
- Switch: the editor's dropdown moved the `10.0.2.2` provider to OpenAI Responses; Advanced showed the models path and
  Web search (OpenAI), set to On and saved.
- Chat: a thinking reply streamed with its summary, the system prompt as a developer message and `store=false`;
  GPT-6.2 Sol got its six everyday tools back.
- Tools: `demo everyday` ran five steps with every reasoning item replayed and no 400; cache reads grew each step.
- Search: one search card with two sources, the model's inline link and no marker, "1 search" and $0.01125 (OpenAI's
  rule for the row without cache prices, plus $0.01).
- Model switch: `fake-claude` got the search as flat text; back on GPT-6.2 Sol the earlier items went raw, no 400.
- Summary refusal (`--refuse-reasoning-summary`): one 400, the same request without a summary, and the next message
  without one at once.
- Not run on the device: Web search turned off, a 1.5.0 thread with GPT tool calls continuing on Responses (no such
  thread existed; `OpenAiResponsesAdapterTest` covers the flattening), and dark or font scale 2 (the en and zh goldens
  cover the new screens).

**Released in 1.6.0** (versionCode 9, 2026-12-21), signed with the DEC-015 key.

## DEC-023: Replies that finish, and stricter web checks (2026-12-21)

A review of 1.6.0 found four problems, and the owner asked to have them fixed before the next phase.

**Replies in the background** (closes the open point of DEC-020 and question 6 of PLAN §9.2.14)
- On 1.6.0 (`api36`, fake server) a streaming reply was cut 7.5 s after Home and 6.8 s after locking the phone, and the
  error told people to check their connection.
- `ReplyService` is a foreground service (type `dataSync`) that does no work itself: while it runs, Android leaves
  Cupcake its network, and a partial wake lock keeps the phone awake between two pieces of a reply.
- `BackgroundReplies` runs it only while a reply streams or a tool runs (`GenerationCoordinator.working`) and no screen
  of Cupcake shows. A chat that waits for an approval does not need it.
- It starts the moment the user leaves, or after Deny in an approval notification; Android allows both. If Android
  refuses, the reply goes on for as long as the network lasts, as before.
- The notification is silent, names no chat and opens the chat. Android usually holds it back for 10 seconds, so short
  replies show nothing. The service also runs without the notification permission.
- **Limit:** Android 15 and later allow 6 hours a day in the background, renewed when the user opens Cupcake. After that
  a reply can be cut as before, and Continue goes on.
- A user-initiated data transfer job was the alternative. It needs Android 14, so Android 12 and 13 would need the
  service anyway.
- A connection that breaks off mid-reply is now always `connection_lost`; Android's cut used to be reported as "Could
  not reach the provider".

**Continue after an error**
- A failed reply that finished at least one tool step offers Continue before Retry. It goes on after the last tool
  result. The step that broke off is dropped and written again, and so are calls without a result, whose arguments may
  be cut off.
- After Stop, or when Android closed Cupcake, Continue is now also offered when the next step had already begun.
- Retry still starts over, and nothing continues by itself.

**Output limit** (replaces the default in PLAN §4.3)
- A reply may write as much as the model allows, thinking included, up to a quarter of the context window in use. For
  Claude and GPT models with 1M tokens that is 128,000 (32,000 while OpenAI's web search is offered). It was 16,000 for
  every model, whatever its page said.
- A longer reply leaves less room for history. That matters only for smaller windows: with 200,000 tokens and a limit
  of 64,000, about 130,000 tokens of history instead of 164,000. Max output on the model's page lowers it.
- Some providers hold back credit (OpenRouter, relays) or tokens per minute (OpenAI) for the longest possible reply. A
  refusal is answered once with the same request at 16,000 (`LlmError.mayAcceptLessOutput`), for that request only, so
  the full limit is back as soon as it fits. Nothing had streamed, so nothing is paid twice.
- **Open:** the catalog has no limits for Gemini and DeepSeek, so their replies still stop at 8,192 tokens unless the
  model's page is filled in. Adding them would also send much longer histories, which cost more: the owner's choice.

**Addresses `web_fetch` opens without asking** (narrows PLAN §9.3.4 and §9.3.11)
- With Read web page set to Allow, only addresses from outside the model should open without asking, so that a page
  cannot steer the model into sending private data in an address. But `search_notes` and `get_time` repeat what they were
  given, and that made any address known.
- What counts now: the user's text and files, opened pages, search results and citations, notes and files.
- What does not: anything the model wrote in a call, compared by letters and digits only, because tools shorten and
  quote; what tools that save or run something answer; a page OpenAI's search opened at an address the model chose; and
  files once the model has changed one in that chat, because it could put an address together there in several edits.
- An address that was found first stays known when the model repeats it.
- The price: an address printed by a command, or read from a file after an edit, asks once more. The card therefore says
  that the model may have made up the address, no longer that it does not appear in the chat.

**Web text from commands**
- A command that reads a page (curl, wget, lynx, w3m, links, HTTPie) now counts as web content, so tools that save or
  change something ask from then on, as after `web_fetch`. Servers on this phone (`localhost`, `127.*`) do not count,
  and neither do git and package managers.
- Not recognized: scripts that fetch by themselves, for example in Python. Approving the command is the protection there.

**VERIFY outcomes** (no keys)
- Not verified: real refusals of the output limit by OpenAI, OpenRouter and relays (the matcher uses documented and
  reported wordings); the 6-hour limit (only that the service stops in time, in a unit test); phones whose makers close
  background apps on their own.

**Emulator acceptance** (`api36`, fake server)
- Home during the one-minute `slow` reply: the service and the wake lock were on within 4 s, the notification came after
  about 17 s, and the reply finished about a minute after leaving. Then service, lock and notification were gone. The
  same on the lock screen with deep Doze forced. Nothing showed while Cupcake was open.
- Deny in the notification shade while Cupcake was in the background: Android allowed the service, and the reply went on.
- A tap on "Cupcake is still replying" opened the chat and ended the service.
- `demo drop` (new in the fake server: two tools, then the connection breaks once): Continue finished the reply with one
  request, and its note was saved once.
- The new patterns gave the same results on Android's regex engine as in the unit tests (31 commands).
- Release check with the signed, minified 1.6.1 installed over 1.6.0: every row was kept. A 35-second reply finished
  after Home, with service, wake lock and notification as above; Continue after `demo drop`, the drawer swipe and a
  slow drag to Tasks worked too.
- The same build with real Termux: file writes were allowed for the thread and ran without asking. After `curl` had
  read a page, the next one asked again because of text from the web, and nothing was written after Deny.

**Released in 1.6.1** (versionCode 10, 2026-12-21), signed with the DEC-015 key.

## DEC-024: Phase 9c Gemini Interactions choices (2026-12-21)

9c is the adapter for Google's Interactions API, the native **Google Gemini** preset and data for Gemini's models, as
planned in PLAN §9.4.21. Its open questions were not put to the owner; the work follows every default, which the owner
can change in review: limits and prices also for saved models, existing providers moved only by a tap, thoughts only to
the model that wrote them, no Google Search, the old preset hidden, Helium as the default and Flash-Lite as the helper,
3.8 Flash at its January price, Google's cache writes left on, release 1.7.0. Nothing was cut.

**Choices**
- **Stateless:** `store: false` and the whole window every time, as for the other formats.
- **Every finished step is kept raw.** No event carries one, so the adapter builds it from `step.start` and the deltas
  and keeps fields it does not know. A step goes back raw only to the same format and model; otherwise the history is
  flat, without thoughts.
- **Thoughts go back in every Gemini chat,** those of earlier turns and of chats without tools too: Gemini 3 and 4
  think on every reply, and Google asks for every thought. Other providers keep DEC-008's rule. A thought needs no raw
  follower; that rule is OpenAI's.
- **One flat resend after any 400** to a request with raw thoughts, because Google does not document how it words a
  refused thought. It comes after the other recoveries, so a refusal with a known reason keeps the thoughts.
- **Errors are mapped by Google's `code`** (`ErrorMapper.googleError`) before the rules that read the message.
- **No Google Search.** Google's terms want its suggestions shown as HTML next to every result, which Cupcake cannot do.
  They also forbid keeping results for good, sending them to other models and opening their links by a program, which
  Cupcake does.
- **Saved providers stay on the compatible format.** The editor offers **Switch to Gemini**, which changes format,
  address, key header and preset at once; the format list changes them back, and the saved key stays.
- **`gemini-openai` is hidden, not removed:** saved providers need it, and a second "Google Gemini" would confuse.
- **Schema 8, data only:** six known models on Google's address, in either format, get their limits (1,048,576 /
  65,536) and prices where none are saved, and lose effort `none` unless the user offers it.
- **`CachePriceRule.GEMINI`** (reads 0.1×, writes 1.25×) for Google's API in either format; the catalog has the exact
  prices. Google starts charging for cache writes on Gemini 4 on 2027-01-12 and documents no field that reports them,
  so costs may then be shown up to a quarter of the input price of new tokens too low.

**Differences from the first plan**
- The planner counts a Gemini thought by its encrypted step when it goes back to the model that wrote it. Its summary
  is much shorter than what is sent.
- The signature is kept once, in the raw step, like OpenAI's encrypted reasoning.
- Steps still open at `interaction.completed` are closed there: the docs do not say whether a step that ran into the
  output limit gets its `step.stop`.
- A 400 saying that the key is not valid counts as a wrong key; Google's older API answers that way. Overflow wordings
  are also recognized under Google's other codes for invalid requests.
- A used-up Google quota causes one extra request with 16,000 output tokens (`mayAcceptLessOutput`), refused as well.

**What it costs** (closes the open point of DEC-023 for Gemini; DeepSeek's limits stay open)
- Gemini replies may now use 65,536 tokens, thinking included, instead of 8,192, and long chats send more history. The
  input of a message that fills the window costs $1.32 on Helium and $3.51 on Carbon when nothing is cached. A smaller
  context window on the model's page is the brake.

**For the owner to know** (Google's terms, 2026-12-21)
- The API is "for professional or business purposes, not for consumer use", from age 18. That already held for the old
  preset.
- An app offered to users in the EEA, Switzerland or the UK may use only the paid tier.
- On the free tier Google uses chats to improve its products, and people may read them. The editor and the privacy
  page say so.

**VERIFY outcomes** (no Google key was available)
- Not verified: how Google words a refused thought, a wrong key or an overflow; whether it accepts old thoughts after
  the persona or the tools changed; whether summary deltas are items or pieces of one; the method name in the model
  list; the prefix of new keys (`AQ.`); real cache numbers. `GeminiLiveTest` (`PA_LIVE_GEMINI_KEY`) covers a tool round
  trip with thoughts, the same without them, a second turn and the model list. It should run before the release: if
  Google refused the replay, every message would need a second request and lose its reasoning, with no sign of it in
  the app.

**Emulator acceptance** (`api36`, debug build, fake server)
- Upgrades: over 1.4.0 (schema 6), and with a copy of a 1.6.1 database (schema 7) that had a Gemini provider. Every row
  was kept. All four of its models lost effort `none`. Three got limits and prices; the one with its own window and
  price kept both and got only the output limit.
- Editor: **Google Gemini** at `http://10.0.2.2:8787/v1beta` connected and listed one chat model, without the embedding
  model. The switch to Gemini and the way back were saved without typing the key again.
- Chat: `think` showed its summary, 40 thinking tokens and $0.0033, as calculated by hand. The next message sent the
  first thought back, also with everyday tools off. The level Low went out as `low`.
- Tools: `demo coding` with real Termux and two approvals, `demo everyday`, `parallel`, `badargs` and `think tool` in
  one chat, with up to 25 thoughts sent back and no 400.
- `demo drop`, then Continue: one request, and the note was saved once. A one-minute `slow` reply finished after Home.
- Cache: 4,191 of 6,241 tokens read from it, $0.0044, as calculated.
- `incomplete`, `blocked`, `fail` and `error 429` each showed the right message.
- `--refuse-thoughts`: one 400 per message, then the flat request, and the reply arrived.
- Changed to Claude and back in one chat: flat text for Claude, then the raw thoughts again for Gemini.
- Found on the way: every run of the fake server numbered its ids from 1. In a chat that had used two of them, one
  server took the other's thought for a changed copy of its own and answered 400. The app resent flat, as it should. Ids
  now have a prefix per run, and the same chat ran without a 400.
- Not run on the device: images, a wrong key, dark theme and font scale 2 (unit tests and goldens cover them). The
  editor blocks screenshots, so its look is checked by goldens only.

**Release check** (`api36`, the signed, minified 1.7.0 over the published 1.6.1, fake server)
- Every row was kept (schema 7 to 8). The four models of a Gemini provider made in 1.6.1 got their limits and prices.
- That provider took the one-tap switch and was saved without typing its key again. `think`, `demo everyday` and one
  more message sent up to six thoughts back without a 400, and the costs were as calculated.
- A 35-second reply finished after Home, with service, wake lock and notification. Continue after `demo drop` took one
  request, and the note was saved once. A slow drag opened Tasks.
- The first quick swipe after a cold start often did not open the drawer: it did 2 of 5 times, and 1 of 6 times in 1.6.1
  with the same script. Only 2 or 3 of its movements reached the app. Every later swipe opened it in both versions (11
  of 11 each). The cause was the test tool, not the app (DEC-025).
- Found, also in 1.6.1: the level on Home is the last one chosen, even when the model does not offer it. The request
  leaves it out, so the model uses its own default. Left for a later version (DEC-025).
- `GeminiLiveTest` has not run. The release notes say that Google's API was not tried.

**Released in 1.7.0** (versionCode 11, 2026-12-22), signed with the DEC-015 key.

## DEC-025: The level shown is the level sent (2026-12-22)

The release check of 1.7.0 (DEC-024) had noted two problems, and the owner asked to have both fixed.

**Thinking level**
- A request carries the first level the model takes, in this order: thread, persona, Settings, the model's own default
  (`TargetSelection.pickEffort`). It used to look only at the first one that was set and to send nothing when the model
  did not take it, so a default set on the model's page was skipped.
- The button next to the composer shows a level only if the model takes it: on Home the one chosen there, the persona's
  or the one in Settings, in a chat the chat's own. Otherwise it says Default, which stands for the rest of that order.
- A chosen level is kept when the model changes, and shows again with a model that takes it.
- `ModelCapabilities.accepts` and `offeredEfforts` are the only places that decide this. With them, a chat hides the
  button while reasoning is off, as Home and the model's page already said.
- Not done: replacing a missing level with the nearest one, such as `max` with `xhigh`. Levels are exact values that
  differ between providers, and a guess could cost more than the user chose.
- Emulator (`api36`, debug build, fake server): with `minimal` chosen for Helium, Home on Carbon showed Default and sent
  no level, and `low` once Carbon had it as its own default. A chat moved to Helium showed and sent `xhigh`; back on
  Carbon it showed Default and sent `low`.

**The first quick swipe for the drawer: nothing to fix in the app**
- `adb shell input swipe` waits until the app has handled a point before it sends the next. The first time the drawer
  appears, the slow emulator needs about 0.3 s to draw it. By then the swipe's time was over, so the tool lifted the
  finger without sending the rest: the app got points at 200, 536 and 611 of 950 pixels, which is just short of half
  way and without speed.
- A touchscreen does not wait: Android bundles the points, and Compose reads all of them. With the same swipe sent at
  120 points a second, after a cold start each time, the published 1.7.0 opened the drawer 4 of 4 times, against 1 of 4
  with `input swipe` in the same session. Short flicks (250 pixels in 90 ms), very fast swipes and swipes right after
  the first picture worked as well (8 of 8, without one attempt in which the emulator froze), and so did the tasks page
  (4 of 4).
- `HomeHostTest` now flicks both ways with all points in one move. Not tried on a real phone.

**Release check** (`api36`, the signed, minified 1.7.1 over 1.7.0 and over 1.6.1, fake server)
- Every row was kept both ways (schema 8 stayed, 7 became 8).
- With the same saved data, Home in 1.7.0 showed `deep_think` for a GPT model that does not offer it; 1.7.1 shows
  Default.
- The requests matched the button: with Default no level, and `low` once Carbon had it as its own default; with `xhigh`
  on Helium, `xhigh`.
- As the first touch after a cold start, at a touchscreen's pace, the drawer opened 3 of 3 times and the tasks page 2 of
  2. A slow drag opened Tasks as well.
- A 35-second reply finished after Home. Continue after `demo drop` took one request, and the note was saved once.
- No crash and no refused request. Not tried: a real phone and real providers.

**Released in 1.7.1** (versionCode 12, 2026-12-22), signed with the DEC-015 key.

## DEC-026: Phase 9d usage page and prices choices (2026-12-22)

9d is the usage page, the price of long prompts and price updates from models.dev, as planned in PLAN §9.4.22. The owner
asked for the plan to be followed as written, without a separate approval of each step. The eight open questions
therefore have their defaults, which the owner can change in review: estimates count in the total and are named, long
prompts are priced now, DeepSeek's limits come only through the switch, its normal price is stored with a note, no
fallback to `api.json`, no prices for OpenRouter, usage in backups without chat ids, release 1.8.0. Nothing was cut.

**Choices**
- **Recorded costs never change.** Estimates are computed for display and never stored.
- **A call with tokens but no recorded cost is estimated** at today's saved price. It counts in the total, the bars and
  the lists, and a line says how much of the total that is and for how many calls.
- **What stays unknown is named next to the total:** calls of models without a price, and calls without token counts.
- **Days and months are those of the profile's time zone.** A changed zone regroups old calls; no row changes.
- **SQL adds up, Kotlin prices.** Cost is linear, so the price of the sums is the sum of the prices. No new index.
- **Long prompts are a limit and two factors** (`LongPromptPrice`); cache prices follow the input price.
- **Only models.dev's v2 files.** Their address is called experimental. If it goes away, saved prices stay, and the next
  release brings a new catalog.
- **A match needs the vendor's own address and the exact model id.** No preset, no similar name, no date cut off: a
  wrong price is worse than none.
- **A price the user may have typed is never preselected** (DEC-007). `price_updated_at` marks one that came from
  models.dev, so that the next update recognizes it.
- **The normal price is stored,** not a temporary or hourly one. The row says when another one applies.
- **Limits only on request, and only into empty fields.**
- **Its own HTTP client,** neither that of the providers nor that of `web_fetch`.

**What it closes**
- DEC-006's "not modeled": Haiku 5.5 now costs 5 times as much above 100,000 tokens, and the eight GPT-6 models of the
  catalog cost 2 and 1.5 times as much above 272,000. Schema 9 fills this in for saved models at the vendor's address
  whose prices are still the catalog's.
- DEC-023's open point on DeepSeek: **Update prices** offers its limits (1,048,576 and 393,216 tokens) through the
  switch. Without it, replies still stop at 8,192 tokens.

**Differences from the plan**
- The welcome page said that a website is contacted only when a chat reads one of its pages. With **Update prices** that
  would no longer be true, so both languages now add "or you update prices".
- The golden `privacy` shows the whole page. A phone's height ended above the new section.
- The CSV file of the running month is named up to today, not up to the month's last day.

**VERIFY outcomes** (2026-12-22)
- DeepSeek's pricing page confirms the double price from Monday to Friday, 01:00-04:00 and 06:00-10:00 UTC, except on
  Chinese public holidays. Its prices and limits are those of models.dev.
- Anthropic's pricing page says that the limit counts all input tokens, cache reads and writes included, and that the
  whole request pays the higher price.
- Not verified, because it needs a bill: how a provider counts what its own web search reads.
- `ModelsDevLiveTest` ran against the real lists: all seven could be read, and they agree with all 26 priced models of
  the catalog. Google's list has no price for cache writes yet, so the saved one stays.

**Emulator acceptance** (`api36`, debug build, fake server, and models.dev for the updates)
- Upgrade, with a copy of a database that the published 1.7.1 had written and with the debug app's own data (both schema
  8): every row was kept. Haiku 5.5 and GPT-6.2 Sol at their vendors' addresses got the price for long prompts; GPT-6
  Luna with a typed price and a relay did not. Updating the signed app in place is left to the release check.
- Chats in all four formats: the total and the lists by model, provider, purpose and day were the same as numbers
  calculated separately from the rows.
- `slow` over Chat Completions, then Stop: one more call without token counts and the same total. `error 429`: none.
- DeepSeek: calls without a price, then one real update. One request, after the tap; both models preselected at
  $0.15/$0.60 and $0.66/$1.98. After Save the calls counted as an estimate and recorded costs were unchanged.
- A typed price was listed, not selected, and stayed. With the switch on, a typed context window stayed and only the
  empty output limit was filled.
- With three known hosts: three requests, one after the other. In airplane mode the page said so and nothing changed.
  The first try right after reconnecting failed as well, the next one worked.
- Shanghai as the time zone moved the calls near midnight to other days; New York moved them back.
- CSV of this month and of all time: 257 lines, whose two cost columns add up to the page's total. A provider name with
  a leading `=`, a comma and quotes was escaped. No text of a chat.
- Backup, Delete everything, restore: the same total. A second restore changed nothing.
- 100,000 more calls over three years: the page opened and changed ranges. The longest work on the main thread was
  0.23 s, when it opened, against 0.12 s with 257 calls.
- Chinese with the dark theme, English with font scale 2. TalkBack focused the chart, and a swipe moved it by one bar.
- The minified build got prices, used them for a new call, and exported the CSV file and a backup.
- Three small changes came after this run and were tried on the final debug build: a period without calls and its CSV
  file, which has only the header; an estimate of $0; the sentence on the welcome page.
- No crash and no refused request. Not tried: a real phone and real providers.

## DEC-027: Phase 9e modes, tile and test all choices (2026-12-23)

9e adds modes, a Quick Settings tile for the default model and **Test all** on the providers page, as planned in PLAN
§9.4.23. The owner asked for the plan to be followed as written, without a separate approval of each step. The eleven
open questions therefore have their defaults, which the owner can change in review: a tap on the tile takes the next
favorite, an empty field of a mode means the default, a mode on Home leaves the default model alone, no Terminal mode or
incognito in a mode, no sign of the current mode outside the bubble, no hint without modes, no offer to add the tile,
the model's name on the lock screen, a status of its own for a missing model list, no second request for OpenRouter's
key, release 1.9.0. Nothing was cut.

**Choices**
- **A mode always sets persona, model and level.** An empty field means the default, so the result never depends on what
  was chosen before. A mode with nothing set means "back to my defaults".
- **A mode changes the chat, not the settings:** not the default model, the default level or the recent models.
- **In an open chat it is one write,** also when the mode has its check mark already, so that the chat keeps the three
  when a default changes later. A running reply keeps what it started with, through all its tool steps.
- **Terminal mode, incognito, title and allowed tools stay.** Only on Home does Terminal mode follow the new persona,
  unless it was switched there.
- **The current mode is derived, never stored.** A mode has a check mark when choosing it would not change the next
  reply, so several can have one.
- **A mode's name is never sent.** A switch costs at most one cache miss, like a change of persona or model.
- **A tap on the tile makes the next favorite the default.** Android advises against tiles that only open the app.
- **Whoever changed the default last wins.** Home drops a picked model when the default changes elsewhere. A model that
  came with a mode stays.
- **An active tile, and a watcher in the app's process,** where every change of the default happens.
- **The label is the model's name,** because a vendor may hide the subtitle. The state is always inactive: the tile is
  no switch, and an unavailable tile takes no taps.
- **On a locked phone a tap first asks to unlock.** It decides who gets the next chat and what that costs.
- **Test all never sends a prompt.** The card's own Test does, and proves more.
- **A server without a model list is not an error.** `NO_MODEL_LIST` keeps a working relay from turning from "Connected"
  to "Error" with Test all.

**Differences from the plan**
- In English, the summary of Modes in Settings is "Persona, model and effort together". The planned "… in one choice"
  was the only summary there that needed a second line.
- The mode editor drops a level that the model no longer takes when it opens, and always lists the level that is set, so
  that it shows what is sent. A second tap on Save does nothing; it would have closed the page below as well.
- `ModeCatalog` works out rows and check marks for Home, chats and the modes page together. `TargetResolver` and
  `TodayViewModel` share `defaultFor` for the default persona.
- Sending from Home waits for a mode or model whose choice is still being saved.
- Two things the emulator run found. The name field of a mode lost letters that were typed very fast, because the text
  came back late from the view model; it now keeps its own text, like the search field (`rememberLinkedTextFieldState`).
  And a bubble opened where it had been scrolled to the last time, so with many modes **Image** and **File** were out of
  sight; `BubbleMenu` now always opens at the top, which also helps the model bubble.
- The persona editor loses letters in the same way. By their code, the provider and model editors and About you can too.
  That is older than this phase and was left as it is.
- Some tests are elsewhere: check marks in `ModeCatalogTest`, a mode chosen during a reply in
  `GenerationCoordinatorToolsTest`, Test all in `TestAllTest`. `ModelTileServiceTest` has its own shadow of
  `TileService`, so the locked tap and opening Cupcake are unit tests too.

**VERIFY outcomes** (2026-12-23)
- None of the providers' pages we found says that reading the model list is free, and none names a price for it.
  OpenRouter's list needs no key at all. The app therefore says only that no tokens were used.
- TalkBack says "Cupcake, default model: aspen Chat, Button" and no "Off". After a double tap it says the new model.

**Emulator acceptance** (`api36`, debug build unless noted, fake server)
- Upgrade, with the debug app's own data and with a copy of the data of the published 1.7.1 by way of the 9d build (both
  schema 8): every row was kept. Without modes the **+** bubble is as before.
- Three modes on Home: persona, model, level and Terminal mode followed, and `prompt` returned the persona's text. The
  default model, the default level and the recent models stayed.
- A mode chosen during `slow`, and one chosen while a tool waited for approval: the running reply kept its model to the
  end, the next one used the mode's.
- Prompt cache: the first request after a change of persona read nothing from it, the next one read all 1,917 tokens.
- Deleting a mode's persona, turning its model off and deleting that: its line changed each time and the chats went on.
- Sending from Home after the persona chosen there was deleted: the chat starts with the default one. **The published
  1.7.1 crashes there** (foreign key), and also when the model picked on Home is deleted after the default had been
  changed in Settings. Both were tried on 1.7.1 and on this build.
- Ten modes: the bubble scrolls, opens at the top again and marks the right one. Both languages, dark theme, font scale
  2. TalkBack reads each row with "Selected" or "Not selected".
- Backup, Delete everything, restore from the welcome page: all ten modes point at the restored personas and models. A
  second restore added nothing, and a backup from the published 1.7.1 added its nine chats.
- Tile: the favorites went round in the bubble's order, and Home showed the same model. It was right after a change on
  Home, with **Use** and in Settings, without a running process, and after a restart of the phone. Without another
  favorite the model bubble opened, without a provider it offered to add one. With a PIN a tap asked for it first, and
  cancelling changed nothing. A long press opened Settings. The server's log stayed empty.
- **Test all**: four formats connected, "Key rejected", "No model list" and "Unreachable" where expected, and the one
  without a key was skipped. Only GETs, no new call in Usage. **Stop** left the last result of the provider that had not
  answered yet.
- The minified build: modes, tile, Test all, and the two paths that crash 1.7.1.
- The two fixes from this run came after most of these steps. On the final builds, 36 letters sent at once arrived 8 of
  8 times, and the bubble opened at the top.
- No crash. Not tried: opening Cupcake from the tile on API 31–33, API 37's question about the local network, a real
  phone, and real providers.

**Release check** (`api36`, the signed, minified 1.9.0 over the published 1.7.1 and over 1.6.1, fake server)
- Every row was kept both ways (schemas 8 and 7 became 10), and the files with the settings and the keys were unchanged.
- A mode answered with its persona and model, and the tile went through the three favorites. **Test all** sent three
  GETs for model lists, one to each provider with a key, and skipped the one without.
- The usage page showed the calls that 1.7.1 had recorded. **Update prices** asked the real models.dev about OpenAI:
  all prices were up to date. `ModelsDevLiveTest` passed on the same day.
- After the persona chosen on Home was deleted, sending started a chat. The published 1.7.1 crashes there.
- A one-minute reply finished whole (120 of 120 sentences) while the launcher was in front.
- No crash. Not tried: a real phone and real providers.

**Released in 1.9.0** (versionCode 14, 2026-12-23) together with Phase 9d (DEC-026), signed with the DEC-015 key. The
planned 1.8.0 was skipped, because the owner released both phases at once.

## DEC-028: Phase 9f QR codes and CC Switch links (2026-12-27)

9f shows a provider export as a QR code, reads such codes with the camera or from a picture, and takes in the provider
links of CC Switch together with their key, as planned in PLAN §9.4.24. The owner asked for the rest of the plan to be
completed without a separate approval of each step. The nine open questions therefore have their defaults, which the
owner can change in review: no intent filter for `ccswitch://`, a key from a link is saved unless the user turns that
off, codes up to version 30, no shorter link, Gemini links of relays become OpenAI-compatible providers, one import code
per picture, the screen keeps its brightness, an import sets no default model, release 1.10.0. Nothing was cut.

**Choices**
- **The code holds exactly the link of "Copy import link".** One format, and it never contains a key.
- **Error correction L and at most version 30** (1,732 characters). A screen has no dirt, so larger modules help more
  than redundancy. A longer export has no code, and the dialog says why. It does not leave anything out silently.
- **Scanning adds nothing by itself.** Camera and picture lead to the import page. What another code contains is neither
  shown nor opened.
- **CameraX and ZXing, no Google Play services** (D2). ZXing was eight days old, but our tests cover what we use of it.
- **Imported text stays in memory.** The back stack holds a random id (`ImportInbox`). Before, a password that happened
  to be on the clipboard could end up in the saved state. When the process ended meanwhile, the page says that nothing
  is left to import.
- **Only a CC Switch link can bring a key, and the key travels apart from the provider.** The user decides with a
  switch, and it goes to `SecretStore` only after Import. If it cannot be stored, nothing is added. In our own format
  secrets are still dropped.
- **An import changes no default model and sends no request.**
- **A small TOML reader** for the links of Codex and Grok Build instead of a library: tables, names and texts.
- **Unknown settings in a link are ignored.** Cupcake reads address, key, models and format, and fetches or runs nothing
  from a link.
- **No intent filter for `ccswitch://`.** The scheme belongs to another product, and Android would keep the address with
  its key in its own records. The price: the import button of a relay site does nothing on the phone. Users paste, share
  or scan the link.
- **Shared text that is nothing but an import link opens the import page.** A text around it stays a message.

**Differences from the plan**
- **The camera reads its pictures in three ways in turn:** as they are, smoothed, and at three quarters of their size.
  ZXing misses some large codes, and in a picture that stays the same it misses them every time. The emulator run found
  this with our own Anthropic preset. In `QrCodesTest` about one in eight still pictures is read only by the other two.
- Pictures are tried with a longest edge of 2,048, 1,600 and 1,024 pixels. With the planned two sizes, one of 144 clean
  screenshots stayed unread.
- The code is up to 400 dp wide instead of 360, so that it lines up with the text and its modules are larger.
- `/v1` is added to an address of CC Switch only if it has no path and nothing was cut from it. The rule in the plan
  would have made `/v1/chat/completions` out of `/chat/completions`.
- A link with `configUrl` is refused also when it has a `config`, and so is an address with a user name or password.
- The import runs to its end when the user leaves the page meanwhile.
- Android does not tell an app that the user chose "Ask every time" in the settings. After a visit there the page
  therefore offers **Allow camera** again instead of the settings. If Android does not ask, its answer comes at once.
- A camera that failed gets a **Retry** button, and is tried again when the user returns. The last choice, after the
  back and the front camera, is one that is plugged in.
- The line about another code goes away 4 seconds after that code was last seen. A code that is found while the page is
  closing is ignored.
- Names: `ScanCamera` is the state, the camera itself is `QrCamera`. `ImportedKey` has the last four characters; the
  page writes the dots. One golden more: `scan_landscape`, with the picture beside the text.
- `camera-core` contains libyuv (BSD-3-Clause), and Guava brings the Checker Framework's annotations (MIT). Both are on
  the page Open-source licenses.

**VERIFY outcomes** (2026-12-27)
- Three pixels per module are enough, upright or tilted by up to about 10 degrees, in any quarter turn. "At any angle"
  does not hold: at 45 degrees most codes fail below six pixels.
- Share of single frames read, drawn with noise, versions 6 to 30, up to 9 degrees of tilt, at 3.1 / 3.7 / 4.4 / 5.3
  pixels per module: as they are 58 / 75 / 78 / 92 %, one of three ways 95 / 98 / 100 / 99 %. With poor contrast it is
  0 / 2 / 27 / 59 % and 20 / 83 / 96 / 100 %.
- CameraX needs `-dontwarn com.google.j2objc.annotations.**` for R8. It can go with CameraX 1.8.
- The minified APK has 8.9 MB; 1.9.0 had 7.6 MB.
- The emulator shows `-camera-back imagefile:<png>` also with `-no-window`. It shows only the left 56 % of a landscape
  picture, and reads the file again only after the camera was closed.
- Not checked: whether relays that offer Gemini CLI also serve Chat Completions under `/v1`.

**Emulator acceptance** (`api36`, signed minified build, fake server, pictures as the back camera)
- Updates from the published 1.6.1 by way of 1.9.0, and from 1.6.1 directly: schema 10, every row kept.
- An export of the Anthropic preset with four models as a code in light, dark and font scale 2. The camera read a
  screenshot of each within two seconds; as pictures they were read in full and in half size.
- A web address and a Wi-Fi code gave the hint, an inverted import code opened the import page, and Back led to the
  providers. A page without a code, a damaged file, two codes in one picture and a tilted one behaved as planned.
- Camera refused once and twice, "Ask every time", allowed, revoked meanwhile, switched off for all apps in Android, and
  taken away while the page was open: no crash, and pictures worked each time.
- Home, locking and the import page close the camera, returning opens it. The picture is upright both ways round.
- Scanned links for `claude`, `codex` with TOML, `grokbuild`, `opencode` and `gemini`: **Test** connected, a chat worked,
  and the server saw the right paths. The default model stayed. A shared and a pasted link were added the same way.
- A link without models: **Fetch** used the stored key. Without a key, or with the switch off: "Needs a key".
- The page with a key is black in screenshots. After `am kill` nothing was left to import. No test key was in the app's
  files, the log or `dumpsys activity`.
- Chinese, dark theme and font scale 2. TalkBack reads the page from top to bottom and says a hint by itself.
- Found there and fixed: large codes in a picture that stays the same, the dead end after "Ask every time", the missing
  **Retry**, and TalkBack reading the camera picture last. The steps these fixes touch were run again on the final
  build.
- Not tried: a real camera with glare or a flickering screen, the light, zoom, a video as the camera, real relays, a
  real phone.

## DEC-029: Phase 11a things that happen at a time (2026-12-27)

11a lets Cupcake do something at a time: scheduled tasks, a weekly reflection, a daily check-in, quiet hours, and
reminders that repeat and can be put off, as planned in PLAN §9.5.2. As for 9f, the owner asked for the rest of the plan
without a separate approval of each step. The twelve open questions therefore have their defaults, which the owner can
change in review: no one-time or hourly tasks, a task saves nothing even when a tool is on Allow, a new chat per run, at
most 6 hours late for daily tasks and 24 for others, check-in questions from a fixed list, quiet hours from 22:00 to
07:00 from the start, reminders ring in them, no tool for the model to create tasks, restored tasks are paused, no
spending limit, nothing is learned from a task's prompt or reply, release 1.11.0. Nothing was cut.

**Choices**
- **A task is a prompt and a schedule,** with an optional persona, model and level. It runs at most once a day, and at
  most 20 are allowed. Times are the user's wall clock: 07:30 stays 07:30 after a flight or when the clocks change.
- **Late is fine, much later is not.** Only the newest missed run is made up for. A skipped one shows on the Tasks page
  and brings no notification.
- **Every run is a new chat.** One growing chat would cost more each time. After a good run the task's older chats that
  the user never answered go to the archive.
- **A run reads and reports.** It gets no tool that writes, whatever Settings allow, and never waits for an approval. So
  a web page cannot make Cupcake save, change or run anything.
- **An exact alarm starts the foreground service, and nothing is sent before it runs.** Not WorkManager, whose expedited
  jobs have a quota and can be put off.
- **The weekly reflection is a task** with the user's week attached. A run never has the week and the web together.
- **Check-ins are ten fixed questions.** They send nothing, cost nothing, and put nothing private into a notification.
- **Quiet hours hold back what Cupcake says by itself.** What the user set for a time still rings.
- **A repeating reminder is one row that moves on,** and snooze lives in its notification.
- **A second phone does not start spending by itself:** restored tasks are paused, and check-ins are off.
- **Costs are shown, not capped,** and three failed runs in a row pause a task.

**Differences from the plan**
- Phases go into `main` with a merge commit, not squashed (§10). Every phase before did.
- `Recurrence` came with commit 2 instead of 3, because backups read schedules.
- `Repeat` holds the five usual repeats that `create_reminder` and the screens offer. Chosen days have none.
- A repeating reminder keeps its time of day in a new zone. One that a wrong clock had moved further than its next two
  dates comes back.
- The snoozed copy of a repeating reminder always has the same id, so two taps make one copy.
- The card in a chat shows the reminder as it is now, not as it was made.
- Restored tasks without a name are left out, like those without a prompt.
- Only the date of the newest run is guarded. A clock set back by several days can run an older date again.

**How runs work** (`Recurrence.slot`, `TaskManager`, `TaskRunner`)
- `TaskRun.attempt` is the number of the *next* attempt from the moment a run is claimed: a claim saves 2, and `retryAt`
  30 minutes ahead as the lease. So a process that dies in every attempt still ends after four.
- A claim empties what the last run left. When a run ends without an answer, `lastChatId` = null means that it never
  started (REFUSED); otherwise it FAILED. A skipped date is no run and leaves the last chat.
- `TaskManager` keeps the runs that are going on in memory: started by hand or not, and detached once their task was
  edited or paused. A detached run saves its result, but never `attempt` or `retryAt`.
- One function sets alarms, 30 seconds ahead for a task that is due. Only `onAlarm` starts a run.
- The end of a run is saved inside `BackgroundWork.keep`, before the service goes and Android may freeze the process.
- An attempt goes on only from a reply with the status ERROR or INTERRUPTED. A complete one came just before the process
  died and is the answer of the run. Anything else means that the user went on, and the run is STOPPED.
- A run that Android refused to the end also shows "could not run": the user waits for its result. A tap opens Tasks.
- The notification quotes what the reply says after its last tool. Before that it only says what it is going to do.
- The cost of a run is that of its whole chat, so it contains attempts that failed.
- Editing, pausing and resuming start the count of failures anew.
- **Run now** while a date waits for another attempt: a good run settles that date, any other leaves it alone. A failed
  run by hand does not count towards the pause after three.
- REFUSED, SKIPPED and STOPPED neither count towards that pause nor end the row; only DONE does.

**Screens** (`feature/tasks`, `TaskCost`)
- The editor offers Every day, Monday to Friday, Chosen days and Every month. "Every week" is Chosen days with one day.
- `TargetRows` (persona, model, effort) is one component for the mode editor and the task editor.
- The schedule and the next run are two lines of a task's row, so a time never wraps away from its date.
- The cost counts web pages and searches only when a run can use them: web search is on for this model, or the prompt
  contains an address and **Read web page** may open it. Free models show no cost. Guesses are shown with two digits.
- The first task and a reminder saved by hand ask for the notification permission, but never open Android's settings:
  only the banner's button does.
- The sheet of a repeating reminder shows "Next: …", because the chosen date may not be one of its days. The days of an
  existing one stay until its date or its kind of repeat changes: the 28th of February may stand for the 31st.
- `RemindersManager.update` also accepts a reminder that came while its sheet was open. It would be lost otherwise.
- Strings that the plan did not have: `action_ok`, `task_no_tools`, `reminder_past`, `reminder_limit`.

**Weekly reflection** (`WeekDigest`, `feature/checkins`)
- The file is limited to 6,000 tokens by our own estimate, not to 24,000 characters. A Chinese character is about one
  token, so 24,000 of them would cost far more than the editor says. In English both limits are about the same.
- It takes up to ten messages of a chat **and day**. Ten of a chat would show only the last day of one long chat. When
  the week was full, every chat keeps its longest message of each day before any gets a second one, so no day is lost.
- Only the visible branch of a chat counts, and secrets are removed before a text is cut: half a secret is not
  recognized.
- The words in the file are English, like those of the system prompt.
- The reflection has a fixed id (`ScheduledTask.REFLECTION_ID`), so `TaskEditorKey` needs no second field, there is
  never more than one, and its row in Settings finds it after any change. A deleted one is proposed anew.
- With the week the editor says what a run may do in other words (`task_tools_about_week`), because the usual ones
  promise the web.
- A sent file opens line by line (`FileContent`), exactly as the model gets it. This works for every file in a chat.

**Daily check-in and quiet hours** (`CheckIns`, `QuietHours`)
- The question belongs to the day of its time, so one at 23:30 that comes after midnight is still that of the day
  before.
- "Not twice a day" is a gap of 12 hours instead of a look at the date, which changes with the zone. The gap also covers
  a clock that was set back. A last question that lies in the future came while the clock was wrong and does not count.
- `lastWrittenAt` looks only up to the present. One message from a wrong year would silence the check-in until then.
- Turning it on again or choosing another time starts over: a new time can bring a question on the same day, and after
  three without an answer.
- What became of the last questions is `@Transient` in `AppSettings`, so it is in no backup, like `ScheduledTask.run`.
- The channel has normal importance: a question makes a sound and does not cover what is on screen.
- On Home a question takes the place of an earlier one without an answer. Text and files that wait there stay. If there
  are none, Home starts over, so the answer goes to the default persona and not to one that was chosen hours ago.
- A run that was started by hand in quiet hours is silent too.
- Texts: `quiet_about` also says how to have no quiet hours, because nobody would guess it. The page shows when
  notifications are off. `settings_checkins_summary` is one word shorter in English and fits on one line.

**Found in the emulator run and fixed**
- **A reminder came in silence while another notification of Cupcake was still there.** Android 16 collects the
  notifications of an app that have no group and marks all but the first as silent. A small program without Cupcake
  showed the same. Now every notification has a group of its own (`AndroidNotifier.builder`), and each one sounds, also
  after Android has bundled them. The published versions post without a group, too.
- **Cupcake closed when a task was saved whose persona or model was gone.** An import link can open on top of an open
  editor, the provider is deleted there, and Save then names a model that does not exist. A run that waits for its turn
  can name one, too, when it makes its chat. The default takes its place now, in the same transaction (`TargetDao` and
  the `save` functions of tasks, modes, chats and personas). 1.9.0 saves modes and personas the old way.
- **Times follow Android's choice of 12 or 24 hours** (`clockTime`, `weekdayTime`, `dateTime` in `core/ui/Formats.kt`).
  The clock that picks a time always did, but the text next to it followed only the language, and the card of a reminder
  always showed 24 hours.
- TalkBack called the repeats of a reminder check boxes, although only one can be chosen. A `ChoiceChip` is a radio
  button now, unless `several` can be chosen.
- A task that asked for the network again right after Android had refused it got no service: under its old name nothing
  seemed to have changed. Every call of `BackgroundReplies.keep` has a name of its own now. A unit test found this; in
  the app attempts are ten minutes apart.

**VERIFY outcomes** (2026-12-27)
- The alarm's exemption is enough for a cold start: 0.3 s after the alarm had started the process, the service ran.
- An alarm 30 s after a boot may start the service.
- The alarm's wake lock was enough in forced deep Doze, so `AlarmReceiver` takes none of its own.
- `setSilent(true)` also stops the heads-up.
- `cmd alarm set-time` works for the shell once `auto_time` is 0, for hours and days. A jump of three months froze the
  emulator; for a far date it starts with `-qemu -rtc base=<UTC>`.
- The guesses in `TaskCost` were not compared with a real provider.

**Emulator acceptance** (`api36`, signed minified build, fake server)
- Updates from the published 1.6.1 by way of 1.9.0, and from 1.6.1 directly: schema 11, every row kept. A reminder set in
  1.9.0 kept its alarm through the update and came although Cupcake had not been opened.
- Locked and in forced deep Doze the service ran in the second of the alarm, and a reply of 66 s finished. The lock
  screen said only "A scheduled task has finished". A killed app was started by its alarm and answered after 2 s.
- A process that was killed during a run: the next attempt, 30 minutes after the claim, went on in the same chat and
  brought one notification.
- Berlin, Auckland, Los Angeles, New York: the next run moved, and no date ran twice. 2 hours late it ran, 10 hours late
  it was skipped, a clock set back started nothing. A task at 02:30 on 2027-03-28 in Berlin ran once, at 03:30.
- A restart with a task due: it ran about 90 s after the boot. After a force stop nothing came until Cupcake was opened.
- Server off: attempts after 10, 30 and 60 minutes in the same chat, one notification at the end. A refused key (401)
  failed at once, and the third day in a row paused the task.
- With Android's time limit at 60 s the service ended without a crash. The next start was refused and nothing was sent;
  after Cupcake had been opened once it worked.
- With every tool on Allow, eight tasks that asked for notes, reminders and memories saved nothing. They were offered
  only `get_time` and `search_notes`, and opened an address from their prompt although web pages were on Ask. After an
  answer in the chat all tools were back.
- The reflection's file held the ordinary chat and not the incognito one, and a tap showed the same text.
- The check-in was silent on a day with a message, in quiet hours, and after three without an answer. Its tap opened
  Home with the question, and the server's log stayed empty.
- Reminders from a chat and by hand, changed, put off both ways, over a restart, and one within quiet hours.
- Notifications off: the task ran, and the page said why nothing popped up. A chat and a task that were deleted during a
  run ended it.
- The persona and the provider of a task were deleted while its reply was written: the reply finished, and the next run
  used the defaults. A provider deleted under an open task editor by way of an import link: Save kept the task.
- Three reminders and a task within 32 seconds each made their own sound. The task's time follows the 12/24-hour choice.
- The steps these fixes touch, and the update from 1.6.1 by way of 1.9.0, were run on the final build; the others ran on
  the build before the fixes.
- Everything deleted: no alarm, no notification and no row was left. The backup brought back paused tasks, no check-in,
  and reminders that ring. 1.9.0 opened the same file.
- Chinese, dark theme, font scale 2 and TalkBack; the phone was turned while a reminder was edited.
- Not tried: Android 12 without exact alarms, the battery savers of other makers, a whole night, real providers, a real
  phone.

**Found on the way**
- `StateRestorationTester` does not reach into sheets and dialogs, because they are windows of their own. Tests of what
  a sheet keeps use its content (`ReminderSheetContent`).
- `verifyRoborazziDebug` lets changes below 1 % of the pixels pass (`changeThreshold = 0.01f`), and one changed line of
  text is less. The new text of **Export everything** went through that way. So the goldens of every screen whose texts
  change are recorded again on purpose, also when the check calls them unchanged.

## DEC-030: Phase 11b today and journal choices (2026-12-28)

11b adds "My day" on Home, "On this day" and a journal that tasks can write in, as planned in PLAN §9.5.3. As for 9f and
11a, the owner asked for the rest of the plan without a separate approval of each step. The nine open questions therefore
have their defaults, which the owner can change in review: summaries only for the journal and of a fixed size, a run
does not read the journal, the sentences may come before the first message of the day but not for a goal alone, no
pictures in "On this day" but archived chats, a tap hides the whole date, answers to check-ins go into the journal while
it is on, a saved reflection stays where it is, the sentences are off after a restore, release 1.12.0.

**Choices:** the ten decisions of PLAN §9.5.3. In short: a setting holds the journal's id, every message says which task
sent it, a run in the journal sees only its own prompt, the entries stay when they are summed up, the card needs no
model, and everything is off until the user turns it on.

**Differences from the plan**
- `Journal` has `state` and `open(): String?` instead of `observe()` and `open(): String`, because "off" and "its chat was
  deleted" must be told apart.
- The migration fills `last_message_id` only for tasks that wait for another attempt. Nothing reads it for others.
- The spec's `ThreadSummarizerTest` is part of `JournalSummaryTest`, which runs a fold from the message to the request.
- The three tries a day for the sentences are counted in memory. A new process may try three times again, but once a
  text of today is saved, none does.
- `Moments` finds the 20 longest texts of a date first and then asks which of them are on a visible branch. If all 20
  belong to versions that were edited away, the date stays empty.
- `DayList.holds` was added: everything that is true today, also reminders that have come. Without it a text about a
  reminder would disappear the moment that reminder rings.

**How it works**
- *Runs in the journal* (`GenerationCoordinator.sendTask`): a run waits while a reply is written, up to 2 minutes and three
  times. A new attempt sends its prompt anew at the end of the chat, so it never hides what was written meanwhile.
- *Folding* (`SummaryCut`, `ThreadSummarizer`): from 24,000 tokens on, all but about the newest 8,000 go to the helper
  model together with the old summary. The summary goes out in front of the first user turn that is sent. A fold that
  failed is tried again after an hour. Deleting the last message that a summary covers empties the summary.
- *The sentences* (`BriefWriter`): the model gets the lines of the card and the date. An answer with a number that is
  not in them, a web address or more than 500 characters is thrown away. The text shows only while every line it was
  made from is still true.

**Found on the emulator**
- Deleting a journal of 3,000 messages closed the app, and so did deleting any chat of more than about 1,000 messages in
  every older version. `messages.parent_id` deletes in a cascade, and SQLite stops at 1,000 levels. Now the messages are
  unlinked first, in the same transaction, so the schema stays as it is.
- With 3,000 messages the journal opens in about a second, and typing while a reply is written takes as long as in an
  empty chat. So all messages are loaded, and the plan's limit of 500 was not needed.

## DEC-031: Phase 11c memory choices (2026-12-28)

11c puts memories in order, finds them by meaning and shows them as a Life map, as planned in PLAN §9.5.4. As for the phases
before it, the owner asked for the rest of the plan without a separate approval of each step, so the open questions have
their defaults, which the owner can change in review: the weekly run follows a chat, it changes memories without a review
unless reviews are on or the memory is protected, past events stay, only first questions are compared by meaning (also
those of tasks), there is no topic for health, the archived memories go with the one that replaced them, neither vectors
nor the map are in backups, release 1.13.0.

**Choices:** the ten decisions of PLAN §9.5.4. In short: one operation joins memories, every change belongs to a run that can
be undone, protected memories wait for a review, words always work, an embedding model is measured when it is chosen, and
everything is off until the user turns it on.

**Differences from the plan**
- `TidyGroups.next` gives one call at a time instead of a list of calls, so that each sees what the one before changed.
- A map from an answer that was cut off is kept if at least three of its sentences are good. Otherwise somebody with many
  memories might never get one.
- The Life map keeps the model's name instead of its id, because the page shows it.
- The line of a run on the Memory page shows for seven days.

**Checked against the docs, not against the services**
- The wire formats of OpenAI and Gemini come from their documentation, and the answers in the tests are hand-written. No
  real embedding model was called, because the project has no keys. So the distance of 0.05 that a model needs in the test,
  the cosines of real models and the real costs are estimates.
- Gemini's page shows no token counts for `batchEmbedContents`. Without them Usage says that the cost is unknown.

**On the emulator** (`api36`, a minified build with the fake server)
- An update from 1.6.1 through a build of 11b to 11c kept every memory and marked the edited one as the user's.
- A question without a common word found its memory with an embedding model, and did not without one. With a model that
  needs 5 seconds the first answer came about 1.3 seconds later than before (one try each).
- 300 memories took two runs: three calls each, and the second found the pair that was newest. The scroll times say
  nothing, because this emulator draws in software.
- The weekly run followed the learning on a locked phone, joined a pair and wrote the Life map again. For that the time of
  the last run was set back by 8 days in the settings file, since changing the clock freezes the emulator.
- Not tried there: a restart during a run, a wrong key, a backup and its restore (unit tests cover it), TalkBack.

**Known from 11b:** a tap on Send in the very moment a scheduled run begins in the journal can hit Stop, which then stands
in the same place. The run stops, and the text stays in the field.

## DEC-032: Phase 12a app lock and encrypted backups (2026-12-28)

12a adds an app lock, notifications without details and backups with a passphrase, as planned in PLAN §9.6.2. As for the
phases before it, the owner asked for the rest of the plan without a separate approval of each step, so the open questions
have their defaults, which the owner can change in review: a lock of our own, face unlock of the weaker class counts, no
PIN of Cupcake's own, one minute, details hidden from the start, the tile stays outside the lock, no API keys in encrypted
backups either, at least 12 characters, no suggested passphrase, encryption off until it is chosen, release 1.14.0.

**Choices:** the fourteen decisions of PLAN §9.6.2. In short: the lock is a door and not a safe, Android checks and
Cupcake learns only the result, the screens go while their state stays, what comes from outside waits, a restored backup
never makes the phone less safe, the encrypted container is new while the backup in it is not, and a forgotten passphrase
is a lost file.

**Differences from the plan**
- The result of a file dialog is held in the view model `PendingText` instead of the activity's `lifecycleScope`. That
  also survives a rotation while the dialog is open.
- **Unlock** has no focus in touch mode, because Android gives a button none there.
- With a passphrase, "Include images" says that the file can get large. The text about a ZIP file would be wrong.
- "The two are not the same" shows once the second text cannot become the first any more, or after Enter, and not at the
  first letter.

**Found by the tests:** Enter in the passphrase field did nothing at first. References to a local function compare as
equal, so Compose kept the first one, which still saw an empty field.

**The file format** was read again with a program of about 20 lines in Python that uses nothing of Tink. It opened
`v1.cupcake` and two files from the emulator, byte by byte the same.

**On the emulator** (`api36`, a minified build with the fake server)
- An update from 1.6.1 through 1.9.0 and a build of 11c kept every row, and the lock is off.
- PIN and fingerprint open Cupcake, a wrong finger does not. It asks after the set time, after a force stop and after
  Android ended it in the background. After three rotations and a change of theme, a reply of 120 sentences still
  arrived whole while Cupcake was away.
- A shared text, an import link, the Tasks page, a draft and a picked file were there after the check. Six pictures in a
  row while coming back with slow animations showed no old page, and Recents shows an empty one. The plan's way out, an
  invisible view, was not needed.
- The key alone takes 1.4 s, and about 3.7 s until the page answers. SHA-512 with 220,000 iterations took 2.1 s, so
  SHA-256 stays. No real phone was measured.
- `v1.cupcake` opens with its Chinese passphrase. `CreateDocument` keeps the ending `.cupcake`. Cut off or changed files
  import nothing. When Cupcake was ended behind the file dialog, no empty file stayed.
- 1.9.0 calls an encrypted file "not a Cupcake backup".
- Not tried there: a reboot, TalkBack, scanning or attaching a photo with the lock "at once", keyboard shortcuts while
  locked, "Hide screen contents" and a restore (unit tests cover the last two).

## DEC-033: Phase 12b search (2026-12-28)

12b makes the search understand several words, finds notes too and gives the messages an index, as planned in PLAN
§9.6.3. The open questions have their defaults, which the owner can change in review: an index of up to four times the
size of the messages, words from their beginning first, notes in the drawer but no memories, no tool that searches old
chats, simplified and traditional characters are not the same, release 1.15.0.

**Choices:** the eleven decisions of PLAN §9.6.3. In short: one rule for every search, all words in any order, the index
proposes and Kotlin decides, the index has a file of its own, and it may fail while a search may not.

**Measured before the index was built** (`api36`, debug build, 500 chats, 20,000 messages, 16.7 MB of text): a frequent word
310 to 430 ms, a rare one about 190 ms, a missing one 100 to 260 ms. All are over the 50 ms of the plan. `LIKE` alone
takes 146 ms there, far more than the 9 to 13 ms on a PC, and a different query did not help. So the index was built.

**With the index** (same phone and data): a rare word 3 to 45 ms, a frequent one 130 to 220 ms, of which SQLite needs 12
and comparing the texts the rest. A missing word still takes about 200 ms, because then the middle of words is looked
for with `LIKE`. Filling takes 47 s, and `search.db` gets 58 MB, 3.4 times the text. Made-up words are the worst case.

**Differences from the plan**
- A row of the index also has the size of the text and the message's number in the chat. The size shows a continued reply
  whose new text the index never heard of, because Android ended Cupcake. The number keeps the order of equal times.
- Commits 2 and 3 are one, and so are 4 and 5.
- `MessageWatcher` also has `clear()`, and `deleted()` is called `changed()`: interrupted replies report there too.

**Found by the tests and on the emulator**
- `eather` (the middle of "weather") took 6.5 s: every candidate was compared, although the index had already ruled out
  the beginning of a word. Now 0.34 s.
- The write-ahead log kept 56 MB after filling. It is emptied now.
- "Delete everything" waited until the index was full. The comparison now works in short steps and stops when it is
  outdated. Before that, a backup that came in while the index filled would have been missed for a while.
- An export ended without a word when its page was left, and the file was cut off. This was so before.
- A search in the closed drawer took the first Back on Home. This was so before.

**On the emulator** (minified build, except for the first two)
- Ended while filling: the next start goes on. With 35 MB of the file overwritten, all chats were there, the search found
  the word without the index, and the next start made a new one.
- Upgrade from 1.6.1 through 1.9.0 and a build of 12a: every row kept, no network call, found at once.
- The rows of the plan's table that can be typed with `adb`; Chinese queries only in unit tests and goldens.
- A reply is found while it is written, and after its process was killed. Delete, Undo and deleting for good. The app
  lock over an open search. `search_notes`. After "Delete everything" while filling, a frequent word was in none of the
  four files.
- Not tried there: TalkBack, landscape, a real phone.

## DEC-034: Phase 12c speaking and reading aloud (2026-12-28)

12c writes down what the user says and reads answers aloud, both with what the phone has, as planned in PLAN §9.6.4. The
open questions have their defaults, which the owner can change in review: a microphone of our own, the phone's speech app
only after a sheet has named it, no microphone before speaking is turned on, nothing is sent by itself, listening ends at
a pause, only voices that work without the internet, reading only after a tap, release 1.16.0.

**Choices:** the fourteen decisions of PLAN §9.6.4. In short: the phone itself listens before any app, the consent
belongs to the app that was named, the text goes into the field and no further, and nothing makes a sound or changes its
name while the microphone is open.

**Differences from the plan**
- The microphone takes the place of Send while there is nothing to send, at every width. With three buttons the model's
  name was unreadable at 360 dp. This is the plan's fallback.
- Listening also ends when the drawer or the Tasks page covers Home, and with a tap on the button before it is ready.
- The lines about a problem have a button to close them, and one about a language that loads has **Retry**.
- Turning speaking off also takes back the consent.
- A short sound of another app, such as a notification, does not end reading. Pieces in a language without a voice are
  left out; only the main language decides whether there is a voice.
- The tests are in fewer files: `SpeechLogicTest`, `VoiceScreenTest`.

**Found on the emulator**
- The list of languages closed when the recognizer finished, and the text in the wrong language went into the field. What
  ends while the list is open now waits for the choice.
- Android calls the phone's own recognition available even if the user has disabled the app behind it. Every try then
  failed as "in use", and the speech app was never offered. `AndroidSpeechInput.phoneListens` looks at the app itself.
- **Download** did nothing with a service that cannot report its progress: Android's own class only answers with an error
  and does not begin. Such a service is asked again without a listener.
- Real recognizers write Chinese as `cmn-Hans-CN`, which gave "Chinese (Simplified Han,China)".

**What `api36` has:** recognition of its own (English; Chinese can be downloaded), Google's speech app, and Google's voices:
one for English that works without the internet, none for Chinese.

**On the emulator** (debug build with the test service, minified build with the real ones): the thirteen points of the plan.
The upgrade began at 1.6.1 and went through a build of 12b; every row was kept. 360 dp is only in the goldens. The
emulator has no sound, so no real speech was written down.

**Before the release, on a real phone:** the list in PLAN §9.6.4 ("On a real phone"), first of all TalkBack while Cupcake
listens.

## DEC-035: Phase 12d widgets (2026-12-28)

The twelve decisions and the defaults of the nine open questions in PLAN §9.6.5 are taken as they are. `RemoteViews`
instead of Glance: when the app lock is turned on, the words have to be gone at once, and Glance draws in a job that
Android may delay.

**Changed from the plan**
- "Write" and "My day" are one commit. They share `Widgets`, the board and the group in Settings.
- `Widgets` has no `again()`: `App.onConfigurationChanged` calls `draw()` when the language or the font size changed.
- A row is as high as its two lines at the phone's font size, each scaled by itself. Since Android 14 large text grows less
  than small text, so one sum of 36 sp was too low at font scale 2. A test found it.

**What the plan wanted to be verified**
- With `not_keyguard` both widgets stay in the picker of the home screen (`widgetCategory=9` on API 36).

**Checked on the emulator** (API 36, §9.6.5): upgrade 1.6.1 → 12c → 12d with every row kept and no new alarm; adding from
Settings; every tap with Cupcake closed, open and on another page; a reminder after `am kill`; a task that ends and one that
fails; app lock with and without "Hide details", and taps behind the lock; a goal, and the same one marked sensitive; full
height, font scale 2, dark theme, wallpaper colors, Chinese; force stop, restart, "Delete everything", restore; one quiet
alarm at midnight with a window of ten minutes, gone with the widget; every target at least 48 dp; the minified build.

**Not checked:** a home screen app other than the Pixel Launcher, a phone on its side, a widget on a lock screen (only the
version with numbers in a test), TalkBack itself (only the order of the texts), and adding from the home screen's own list.

## DEC-036: Phase 12e two panes (2026-12-28)

The fourteen decisions and the defaults of the eight open questions in PLAN §9.6.6 are taken as they are. A small
`SceneStrategy` of our own instead of Material's `ListDetailSceneStrategy`: that one is experimental, and it stops at the
first page that is not marked for it.

**Changed from the plan**
- An unsent message is kept while it is typed, not when its page goes. Opening a found message in the chat that is open
  makes the new page before the old one is gone.
- Settings opened from the chats go on top of what is open (`navigate`), so that Back returns to the chat.
- The open sentence of the Life map is saved as a hash of the map's date and its text, not as a position. A position would
  point to another sentence after a memory was deleted.
- An open chat now follows `ThreadActions.observeChat`. It used to look only once whether it was being deleted, so a chat
  deleted in the list beside it stayed open for the 12 seconds of Undo. A test found it.
- What was heard when a chat is left while Cupcake listens now goes into that chat's draft (`VoiceViewModel.onLeft`). The
  page stops before it can take the words, so they were lost, on a phone after Back too. Found on the emulator.

**Checked on the emulator** (API 36, 1280 × 800 dp, §9.6.6): upgrade from 12d with chats and settings kept, a draft on the
phone's size after Back and after the change to two panes; several chats and one Back; the arrows of Home, chat, Memory,
Settings and its pages; a slow answer that ended whole while another chat was open; delete, Undo, rename, archive and
search at the left; the provider editor over the whole window, which asks before it drops changes; draft, search and
position through 640 × 400, 853 × 533 and 487 × 304 dp and back; the app lock over both panes; text shared while Settings
was open; listening and reading aloud, which end with the chat; the Life map with its memories, editing one, dark theme and
font scale 2; Chinese; the minified build over 12d. No crash.

**Not checked:** a real tablet or foldable, split screen, TalkBack and a keyboard's Tab key (only the order, the marks and
the titles in tests), an export while another setting is tapped, a widget or a notification while Settings is open (only a
request from outside in a test), wallpaper colors. Changing the picture's size while the emulator runs froze it twice, so
the size was set at its start and only the density was changed.

## DEC-037: Phase 12f settings in a chat (2026-12-28)

The thirteen decisions and the defaults of the eight open questions in PLAN §9.6.7 are taken as they are. In short: a new
level or persona is said at the question where it begins, only on Anthropic's and OpenAI's own APIs and only for models
that the documentation names; settings belong to the answer; how a chat began is kept in memory without any text; what
cannot be said begins anew, with the bytes of before; a refusal costs one more try.

**The models** are those of the documentation of 2026-12-28 (`MidChat`). Claude Sonnet 5.6 gets no persona, because
Anthropic warns that instructions right after a question can spoil a calculation there. Claude Fable 5, Mythos 5 and
Opus 4.8 get no level.

**This changes DEC-021:** the persona and the level leave the list of what costs a cache miss, where they can be said.
"Show thinking" never cost one (documented).

**Changed from the plan**
- Commits 4 and 5 (Claude and GPT-6) are one, because their tests share a file.
- The head of a chat also covers what the model can do (`ModelCapabilities`). A level taken off the model's page would
  otherwise vanish from the top of the request without anybody noticing.
- A clock set back ends the record, like a cache that has run out.

**Not proven: the real APIs.** Nobody had a key, so the step is built from the documentation and tried with the fake
server, which checks the documented rules. Open are: which GPT-6 models take `configuration_update`, whether one works
without a level at the top, whether the real caches hit, and whether a model follows the new persona while the old text
stands above it. `AnthropicLiveTest` and `OpenAiLiveTest` answer all of it for a few cents. If a provider refuses, the
answer still comes, after one more try.

**Checked on the emulator** (API 36, §9.6.7), with the fake server's cache log: Claude Opus 5.5 and GPT-6.2 Sol with a new
level, back to Default, another persona and every step of a tool loop, each reading the whole chat so far from the cache;
an answer written again, and both of its versions; another model and back; Off and on; a killed process (one miss); an
edited persona, whose old text is not sent again; Continue after a lost connection, with the same and with another level;
`--refuse-changes` (one refusal, then none); a relay without the preset, which gets nothing new; the minified build over
1.9.0 and 12e with every row kept. No crash.

**Not checked on the emulator, only in tests where there is one:** a mode, a deleted persona, "About you", a tool turned
off, the end of the cache's lifetime, a scheduled task in the journal, an incognito chat, the app lock, Chinese.

## DEC-038: Phase 12g a faster start: recorded, measured, not merged (2026-12-28)

The ten decisions and the defaults in PLAN §9.6.8 are taken as they are. Decision 7 says that a file has to earn its place.
Neither did, so both stay out, nothing in the app changes, and 1.20.0 falls away.

**Recorded** on `api36` with 20 made-up chats, in the ways of the plan: 25,483 rules for the start, 46,136 for everything.
After R8 23,593 are left, compiled 19 KB. The files hold only names of classes and methods.

**Measured** on `api36` (API 36, 4 cores, drawing in software, 480 × 960 so that drawing costs less). 30 cold starts per build
and state, in two blocks in the order A B C C B A, over the data of an older version. Median, change against 12f, and in
brackets the range of that change with 95 % certainty (bootstrap):

| Build | Size | Right after installing | After the night |
|---|---|---|---|
| 12f | 10,063 KB | 1,854 ms | 2,001 ms |
| Baseline profile alone | the same | 1,822 ms, -1.7 % (-11.9 to +7.3) | 2,156 ms, +7.8 % (+2.0 to +17.2) |
| Both files | +426 KB | 1,926 ms, +3.9 % (-5.5 to +12.3) | 2,129 ms, +6.4 % (-1.7 to +14.6) |

- **Baseline profile:** needed 10 % less after the night, got 7.8 % more.
- **Startup profile:** needed 5 % less right after installing and at most 300 KB, got 3.9 % more and 426 KB.
- In the build with both, the main thread computed 12.9 % less after the night (-19.7 to -1.8). That was not the measure
  agreed on beforehand, so it decides nothing, but it is a reason to measure on a phone.

**How far these numbers go.** Not far. The emulator spends more than half of a start on drawing in software, and Android's own
Settings needs 1.4 to 2.5 s there. The state "after the night" came out slower than "right after installing" for every
build, which no phone would show. Five starts of the baseline build right after installing reported no time and are left out.
In one of the two "after the night" blocks of 12f Android had not compiled anything (`verify`). A first run, 15 starts per
block at full size, was as unclear. So this does not say that profiles do not help Cupcake, only that nothing here shows it.

**Starts of 10 s and more** came up now and then, also with 12f. One was caught: the main thread waited for Android's window
manager, and `adb shell pidof` took 51 s at the same time. The emulator stood still, not Cupcake.

**VERIFY outcomes**
- The startup profile reaches R8 without Google's plugin: yes, the start gets a `classes.dex` of its own.
- `pm dump-profiles` and `adb pull` work on `api36`: yes, tried with `adb root` only.
- Numbers from `api36` are good enough: no. Two blocks of the same build differed by up to 8 %, also with 30 starts.
- R8 accepts names that it has removed: yes.
- Recorded as text the files are 5.6 and 2.8 MB, more than the 4 MB of the plan's test.

**If the owner wants to go on:** the build, the script, the test and both files are on the branch `phase/12g-profiles`, on the
computer where they were recorded and not on GitHub. A real phone decides, with 12f and the new build in both states. The
script measures only on `api36` so far, and the full check was not run on that branch.

## DEC-039: Release 2.0.0 (2026-12-28)

The owner releases Phases 9f, 11a to 11c and 12a to 12f at once as 2.0.0 (versionCode 25). The planned 1.10.0 to 1.19.0 are
skipped, as 1.8.0 was before. It is signed with the DEC-015 key.

**Release check** (`api36`, the signed, minified 2.0.0 over the published 1.9.0, fake server)
- Every row was kept (schema 10 became 13), and the files with the settings and the keys were unchanged.
- The drawer and the Tasks page opened with a quick swipe, a slow one and a drag in steps. The first quick swipe right after
  a cold start did not open the drawer, as in every version (DEC-025).
- Installed straight over 1.6.1 it answered in a chat with the test server and ran a tool loop (time, reminder, note, search in
  notes). Without a network it said that it could not reach the provider.
- Search, notes, Memory and the pages Models & providers, Usage, App lock, Today and journal, Check-ins and Your data opened.
  No crash.
- What each phase tried on `api36` before, and what not, is in DEC-028 to DEC-037.

**Not tried:** a real phone, a real tablet or foldable, and the real APIs of Anthropic and OpenAI with a level or persona
changed in the middle of a chat (DEC-034, DEC-036, DEC-037).

## DEC-040: After 2.0.0: a fresh Home, fast typing, Claude 5.6 (2026-12-29)

The plan is done except for Phase 13 (sync), which waits for the owner's decision. These three small points were open
from earlier entries and reviews. They share a branch but not a commit, so each of them can be left out.

**"Delete everything" left Home as it was.** Home is never closed, so its field kept a message that was not sent, and the
drawer kept its search. `CupcakeApp` now counts up a number in Home's content key: the old page goes, with its saved state
and its view models. The number is saved too, or drafts would be lost when Android ends the process. The view model of the
chats lives above Home and gets a `reset()`.

**Fast typing lost letters** in the editors for personas, providers and models, in About you and in the first steps. The
text came back late from the view model and replaced what had been typed since. They now use
`rememberLinkedTextFieldState`, like the newer pages.
- The helper had two flaws of its own. A letter that was typed and deleted before it came back was never deleted for the
  view model. And what never came back was remembered for good, so that a later change to the same text was ignored. Now it
  is forgotten after a quiet second.
- An edit is a function of the newest state, because what the screen shows may be older than the last letter.
- Limits (12 characters for an icon, digits for numbers) are in the field itself, so it shows what is saved.
- Nothing typed in the provider editor goes into the saved state: an address or a header can contain a key.

**Claude Opus 5.6 and Sonnet 5.6** are in the catalog, with limits, levels and prices from Anthropic's pages of 2026-12-29;
models.dev lists the same. The presets stay as they are: a new Anthropic provider starts with Sonnet 5.5, and changing that
is the owner's decision. Two differences from 5.5 need no change in Cupcake: a summary of the thinking comes only when the
thinking has ended (until then "Thinking…" stands there), and thinking that no longer fits its history is refused, for
which the gateway already tries once more without it.

**Checked on the emulator** (`api36`, debug build, fake server)
- 36 letters sent at once arrived in About you, a new persona, the provider editor and the first steps.
- After "Delete everything" with a draft on Home and a search in the drawer, both were empty. A new draft survived the end
  of the process.
- Both models, added by their ID, showed their prices and levels. A chat with Opus 5.6, thinking and a tool call went on
  with Sonnet 5.6, and the costs shown agree with the prices.

**Not tried:** the real API with the two models, a real phone, TalkBack or Chinese in the changed fields, and the model
editor on the emulator (it has a test).

**Found and left as it is:** a masked field gives its text to accessibility services, marked as a password. That is how
Compose's own password field works (foundation 1.13.1).

## DEC-041: The chats on a full page, and a chat in Home's place (2026-12-29)

Asked for by the user after 2.0.0 (D10). It replaces the drawer of DEC-016 and DEC-017; D3 "Home = Today screen" stays.

- **Two neighbors of the same kind.** A swipe toward the end on Home pulls in the chats, a swipe toward the start the
  tasks. Both cover the whole screen, follow the finger and close with Back, the arrow or a swipe the other way
  (`HomeHost`, one `SidePageState` each). Material's drawer is gone: it is made for a part of the screen and takes every
  horizontal drag.
- **A chat opens in Home's place.** A tapped chat, a new one, a found message, the journal and what a notification opens
  are shown in the main view instead of on a page of their own (`ChatKey.inHome`, `TopLevelNavigator.showChat`). Home and
  its chat are one scene (`HomeScene`), so nothing slides over anything: the two change in place. Both neighbors can be
  reached from the chat as well. There is one chat at a time, and Home keeps what was typed there.
- **Back** closes the search or the archive, then the page, then the chat, then the app. `HomeHost` closes the chat itself
  with a `BackHandler`: the display would show the page below as soon as the gesture begins, and here both share a place.
- **What is opened from another page stays a page** with an arrow, such as the chat behind a memory or a note, or one on
  the Tasks page. Back has to lead to where it was opened.
- **Chats are managed on their page.** A long press opens the chat's details: when it began and was last used, who answers
  next after every fallback (`ThreadDetailsReader`: model, level, persona), then Rename, Pin, Archive, Export and Delete.
  The long-press menu is gone, and the chat's own menu lost these actions: Incognito, Terminal, Ask again and the summary
  belong to the conversation and stay there.
- **Settings** is an icon directly right of Archive. It was in the bottom corner.
- **Wide windows** (DEC-036) keep the chats at the left. A chat in Home's place has no arrow there: the way back is the list.

**Found on the way and fixed**
- The list kept its place when a chat came in above it, so a new or renamed chat could stay out of sight. At its top it
  now stays at its top.
- A block of code, a table or a tool's output took the swipe even when it fitted (`Modifier.sidewaysScroll`).
- **Android's back gesture opened a page.** It begins as a swipe, so the page took its first pixels. Then Android cancelled
  the touch, and the page went by their speed, as after a flick. Now a touch that is taken away leaves everything as it
  was. 2.0.0 did the same with the tasks, from the right edge.
- **A swipe could be taken for one in the other direction** when its points came in a burst, almost all at the same time,
  as in a busy emulator. Compose fits a curve through the points and that curve can turn back; `Pace` in `HomeHost` adds up
  the movement instead.

**Checked on the emulator** (`api36`, debug build, fake server)
- 700 px in 180 ms opened the chats 8 of 8 times and the tasks 8 of 8 times, although the emulator stopped for up to 157 ms
  on the way; before the last fix above, 0 of 4 with such stops. 300 px in 90 ms: 4 of 6; in the other two it stopped for half
  of the gesture.
- The back gesture from the left and from the right edge: over the chats and the tasks it closes that page, over the chats
  above a chat only the page, in a chat the chat, and on Home it leaves the app. What had been typed on Home was still there.
- Details, rename, pin, unpin, delete with Undo, and Settings from the chats page; Back from there leads to the chats. The
  keyboard of Home goes when the chats open.

**Not tried:** a real phone, TalkBack, and a wide window on the emulator (tests and goldens cover it).

## DEC-042: A provider's models and their thinking levels in its form (2026-12-29)

Asked for by the user after 2.0.0 (D11). It goes on from DEC-018, where a level became any value a provider takes.

- **In the form, as fields or as code.** "Models and thinking levels" stands below the API key when a provider is added or
  edited. The fields are the rows of the models, each opening the same editor as the model's page. The code is a JSON list
  with `id`, `name`, `thinkingLevels` and `defaultLevel` (`ModelsCode`). Both are views of the same models.
- **Reading the code is strict.** An unknown field, a level that is no token, or a default that is not in the list is an
  error with its place. Otherwise a mistyped `levels` would be ignored, and the levels would be missing without a word.
- **Saving deletes nothing.** Chats, personas, modes and tasks point to a model, so a saved model that the code leaves out
  stays as it is, and the page says so. Deleting is in the model list. One that was switched off there comes back as it was
  when its ID is added.
- **Exactly as written.** What the field holds is what is sent and what Home and the chats show. That was not true for
  capitals: `ReasoningEffort.of` read "HIGH" as "high", because versions before 1.3 stored enum names. Now `of` changes
  nothing, and only `ofStored` knows the old names. A typed "HIGH" is stored as ":HIGH", so the two cannot be mixed up.
  There is no migration, and older versions read such a backup too, with the colon as a part of the level.
- **The chip names the level that is sent.** With nothing chosen it said "Default", also when a persona, Settings or the
  model's own default decided. Now it says "Default" only when nothing is sent and the provider decides.
- **A level of one's own can be chosen everywhere:** for personas, modes and tasks, and in Settings. Only the common levels
  stood there, so Settings showed "Default" for a level that had been picked on Home.
- **A mistake is in sight.** The message stands above the code, because the keyboard covers what is below the field. With
  its models the form is longer than the screen, and a refused Save changed nothing that could be seen: now the form
  scrolls to the first mistake and opens Advanced for it.

**Not changed:** with "Reasoning parameter: Not sent" (Advanced) nothing is sent, whatever the chip says; that option exists
for servers that refuse the parameter. `MidChat` says no level of one's own in the middle of a chat, so changing to one begins
the cache anew.

**Checked on the emulator** (`api36`, debug build, fake server that writes down each request)
- An OpenAI-compatible provider with `["high","turbo","HIGH"]` and the default `turbo`, written as code. The fields showed the
  same. Home and the chat said `turbo`, and `"reasoning_effort": "turbo"` arrived. Then the same with `HIGH`, also after the
  app had been closed. The chat's details and Settings → Chat agreed, and a persona offers the levels too.
- A mistake in the code was in sight above the keyboard. Save went to an empty name while the focus was in the code, to the
  code from the end of a long form, and to a timeout under a closed Advanced.

**Not tried:** a real API with a level of one's own, and TalkBack in the form.

## DEC-043: Release 2.1.0 (2026-12-29)

The owner releases what was merged since 2.0.0 (DEC-040 to DEC-042) as 2.1.0 (versionCode 26), signed with the DEC-015 key.
The database schema (13), the permissions and the dependencies are those of 2.0.0.

**Release check** (`api36`, the signed, minified 2.1.0, fake server that writes down each request)
- Updated from the published 2.0.0 and straight from 1.6.1. Every row was kept, and the files with the settings and the keys
  were unchanged.
- Quick and slow swipes and a drag in steps opened the chats, quick ones the tasks (11 of 11), and so did the first quick one
  after a cold start. Android's back gesture closed only the page it was made on, from both edges.
- Settings stands right of Archive. Touch and hold showed the details with Rename, Pin, Archive, Export and Delete. A tap showed
  the chat in Home's place, and Back brought Home with its draft.
- `high`, `turbo` and `HIGH`, written as code, stood the same in the form, the model list and the chip. The requests had
  `turbo`, and then `HIGH`, also after the app had been closed. A wrong field was named, and Save without a key went to the
  field for the key.
- A tool loop (time, reminder, note, search in notes) ran, and its reminder rang. Without a network the chat said that it could
  not reach the provider, and Retry brought the answer later.
- Search, Notes, Memory and nine pages of Settings opened. No crash.
- The catalog's prices are those of models.dev (live test).

**A test that failed once.** With the same content that had passed on its branch, CI failed on `main` after PR #44:
`ProviderViewModelsTest` runs on real threads and read the count of refused saves one step before the view model had published
it. Now it waits until the save is done. With a pause between the two steps the old test failed every time. The app was not
affected.

**Not tried:** a real phone, a real tablet or foldable, a real provider with a level of one's own, and TalkBack on the new
pages.

## DEC-044: Android's back gesture, a message field as a capsule, no voice input (2026-12-29)

Asked for by the user after 2.1.0 (D12). The old design was "too ugly", in the user's words. This replaces the bubbles of
DEC-017 and DEC-018, the arrows and the chat's menu of DEC-041, the chip of DEC-042 and the speaking of DEC-034.

- **No arrows.** Every page closes with Android's back gesture or button. Questions such as the one about unsaved changes
  were `BackHandler`s already, so nothing else had to change. A page beside a list still tells its title to screen readers.
- **A chat's bar is Home's bar:** ☰ for the chats at the left, the title in the middle, a new chat at the right. There was no
  room for the chat's menu, and the user named only these three. Its entries moved to where they act: Incognito and
  Terminal are switches in the panel, "Ask again" (what was allowed for this chat) is behind the Terminal mark in the
  message field, and the summary opens from its line in the chat.
- **One composer for Home and the chats** (`MessageComposer`). Before, each had its own row of chips. At rest it is a capsule
  that is narrower than the screen; it stretches when it is tapped and stays so while something is written, attached or
  chosen.
- **The pill writes the level with a capital first letter,** "Haiku 5.5 Max", as in the user's example. D11 wants the value
  exactly as it is sent: the sheet shows it so, and so do the form and Settings. A model without levels shows only its
  name.
- **One sheet for model and level.** It stays open after a choice, because there are two to make. The levels stand at its
  lower edge, always in reach. It opens at the model in use, and the search stays above a long list. Modes are at its top:
  they set exactly these two things and the persona, and the panel has the seven entries that the user listed.
- **One value moves the plus and the panel** (`ComposerPanelState.turn`), so they cannot drift apart. With the keyboard open
  the panel takes its place at the same height, and closing it brings the keyboard back. The switches leave the panel open;
  what leads elsewhere closes it.
- **The pictures need a permission,** the first one for the user's files. It is asked for only in the panel, after a tap, and
  Android's "only some pictures" is offered as "Choose more". `READ_EXTERNAL_STORAGE` is for Android 12 only. Without the
  permission nothing is lost: **Image** opens Android's picker as before. The pictures are read on the phone and shown as
  Android's own small versions; a tap copies one like every attachment.
- **No voice input.** The settings, the microphone permission, the consent for speech apps and the debug recognizer are gone.
  A backup never had these settings. Reading aloud stays: it is output, and nothing was said against it.
- **Nothing casts a shadow.** The plan had said so since the beginning (§6.4), but Material's own components brought theirs:
  the short messages, the menus, the round button to the newest message and the dropdowns. They have a hairline or are
  inverse now. Marks and press highlights had hard corners in some places and are round. A page that slides over another
  one has the same color, so the two ran into each other; it has a hairline at its edge now.
- **Lists end behind the gesture bar,** as the other pages did. The chats, Notes, Memory, Tasks and the lists of providers and
  models were cut off above it, in the middle of a line.

**Found on the emulator, not by the tests**
- The row of pictures began with the oldest. Android puts the direction only on the last of several sort columns
  (`date_added, _id DESC`), so the first was sorted upward. Now the order is one SQL string.
- A picture that could not be read filled its place with a huge icon. It is a small one now (`Picture`).
- With a phone on its side, the bar at the top left the message field so little room above the keyboard that it was cut
  off at both ends. In a low window (under 480 dp) the bar now goes while somebody writes or the panel is open
  (`topBarMakesRoom`), and what still has no room is cut off above the text.
- Cupcake hung when somebody wrote in a chat with the phone on its side; the released 2.1.0 does too. The list has almost
  no height there and can never show its end, but the loop that keeps a chat at its end reacted to `layoutInfo`, a new
  object after every pass: it scrolled without a pause. `stayAtEnd` compares what decides whether there is more below.
- There the panel also left a strip of the greeting's letters in sight. The greeting now fades before its first line would
  be cut. The golden had not shown it, because it had no status bar; now it has Android's bars.
- The model's sheet scrolled to a model that was in sight anyway, because it measured the list while the keyboard was still
  going. It looks again at every height until it has come up.

**Found by reading it again**
- A picture that was just taken came in out of sight. The row shows the old pictures until the new list is there, and a
  list with keys keeps its first item where it is. With a newer picture the row now begins anew.
- The pictures were read only when the panel opened. Now also when somebody comes back to the open panel, from the camera or
  from Android's settings, where they may just have been allowed.
- In a window under about 200 dp the field at rest got a negative width, and Compose closes the app for that.

**Checked on the emulator** (`api36`, debug build, fake server)
- The capsule stretches with the keyboard. The plus turns in step with the panel, also 30 times slower, and keyboard and
  panel take each other's place in both directions without the text dipping.
- Pictures: the permission with all and with only some pictures, "Choose more", the note for a model that cannot see, a
  picture added with one tap and sent. Android's pickers for pictures and files open from the second row.
- The pill showed "Fake Thinker High" after `high` was chosen in the sheet. A model far down a long list was in sight when
  the sheet opened again.
- Terminal and Incognito show as marks in the capsule at rest. The persona sheet, Notes and Memory open from the panel.
- The back gesture from both edges: in a chat it closes the panel first, and it closed Settings, Notes and a provider's
  models.
- Light and dark, large text (1.8 and 2.0), and a tablet's window with two panes.
- On its side: writing and the panel on Home and in a chat, the model's sheet, and writing while a slow reply comes in. At
  rest Cupcake uses no processor time. In portrait a chat still follows a reply, stays where somebody scrolled to, and goes
  back to its end with the button.

**Not tried:** a real phone, TalkBack, and Android 12 and 13, where the permission for pictures is a different one (a test
covers what Cupcake may see with that of Android 12).

## DEC-045: Release 2.2.0 (2026-12-30)

The owner releases DEC-044 as 2.2.0 (versionCode 27), signed with the DEC-015 key: the message field as a capsule, the back
gesture instead of arrows, no speaking instead of typing, and the end of a hang that 2.1.0 has. The database schema (13) and
the dependencies are those of 2.1.0. The permission for the microphone is gone; those for pictures are new.

**Release check** (`api36`, the signed, minified 2.2.0, fake server that writes down each request)
- Updated from the published 2.1.0 and straight from 1.6.1. Every row was kept, and the files with the settings and the keys
  were unchanged. In 2.1.0 speaking was turned on and its microphone was in the message field: 2.2.0 ignores those
  settings, and the permission is gone.
- The capsule stretched, `high` was chosen in the sheet and sent, and a chat went on with another model and the same level.
- The panel asked for Android's permission, showed the pictures, and one tap added one. It was still there after a look at
  the chats, and it was sent.
- In a chat with the phone on its side, a message was written and answered. At rest Cupcake took 4 % of a processor with
  text in the field and nothing with the panel open, where 2.1.0 hung with 114 %.
- Quick and slow swipes opened the chats and the tasks (12 of 12), and so did the first quick one after a cold start. The
  back gesture closed Notes, Memory, the panel and the pages of Settings, from both edges.
- Terminal mode, turned on in the panel, listed a folder, wrote a file and ran it in Termux after it had asked. Incognito
  showed its mark. A tool loop (time, reminder, note, search in notes) ran, and its reminder rang.
- Without a network the chat said that it could not reach the provider, and Retry brought the answer later. An answer was
  read aloud. The details of a chat and fourteen pages of Settings opened. No crash, no hang.
- The catalog's prices are those of models.dev (live test).

**Not tried:** a real phone, a real tablet or foldable, TalkBack, and the permission for pictures on Android 12 and 13.

## DEC-046: No sync, and the plan is complete (2026-12-30)

Phase 13 (sync between devices) was the last open phase and waited for the owner. The owner does not need it, so it is
dropped (D13), and so are the automatic backups to one's own storage that were proposed as its first step. A backup stays a
file that is made by hand (Settings → Your data).

All other phases are built and released with 2.2.0. The faster start of Phase 12g was measured and left out (DEC-038).
What was never tried stays as recorded: real providers with a real key, a real phone or tablet, and TalkBack.
