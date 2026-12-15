# PersonalAgent: Project Plan (app name "Cupcake")

Status: **FINAL (v1.0), approved 2026-12-13.** Decisions confirmed by the user are in Section 0.1. Owner: repo `git@github.com:MirageYep/PersonalAgent.git`.
Audience: an AI coding agent working from the CLI, phase by phase. Anything marked **VERIFY** was not fully confirmed during research. Check it the first time it comes up. If it fails, use the fallback given.

---

## 0. Summary of default decisions

| Topic | Decision (default, user may change) |
|---|---|
| App name / ID | Display name **"Cupcake"** (confirmed, D4). `applicationId`/`namespace` = `io.github.mirageyep.personalagent`; debug suffix `.debug` |
| Backend | **None.** On-device only, the user brings their own API keys, no telemetry |
| SDKs | `minSdk 31` (Android 12), `targetSdk 37`, `compileSdk 37` (platform `android-37.0`), build-tools 36.0.0 |
| Toolchain | JDK 21, Gradle 9.9.4 wrapper, AGP 9.5.3 (built-in Kotlin), Kotlin 2.4.21, KSP 2.3.15 |
| Modules | **Single `:app` module** with strict package layering, enforced by an architecture test |
| UI | Jetpack Compose (BOM 2026.12.00 → Compose 1.13.1, Material3 1.5.0), custom M3 theme, **Navigation 3** 1.2.2 |
| DI | **Hilt 2.61** (KSP) + androidx.hilt 1.4.0 |
| Network | **Ktor 3.6.2 client + OkHttp 5.5.1 engine**, hand-written SSE parser, kotlinx.serialization 1.13.0 |
| Persistence | **Room 2.8.5** (KSP, Kotlin codegen, suspend/Flow-only DAOs) + DataStore Preferences 1.3.0 |
| Secrets | **Tink 1.24.0** AEAD, keyset wrapped by an Android Keystore master key. Ciphertext kept in a dedicated DataStore. No EncryptedSharedPreferences |
| Background | WorkManager 2.12.0 (memory extraction, titles) via HiltWorkerFactory |
| Adapters in MVP | Anthropic Messages, plus an OpenAI-compatible Chat Completions adapter with dialects (OpenAI, OpenRouter, DeepSeek, Ollama/LM Studio LAN, Gemini via its OpenAI-compatible endpoint, custom) |
| Adapters post-MVP | OpenAI Responses API, Gemini native Interactions API |
| Testing | JUnit4 + Robolectric 4.18.1 (unit tests pinned to SDK 36, plus one SDK 37 smoke test), Turbine, Ktor MockEngine, Compose UI tests on Robolectric, Roborazzi screenshots |

### 0.1 Confirmed decisions (2026-12-13)

These override anything else in this document that conflicts with them.

| # | Decision | Effect on the plan |
|---|---|---|
| D1 | **UI ships in English + Simplified Chinese from v0.1.0** | `values/strings.xml` (en) and `values-zh-rCN/strings.xml` from Phase 1 on; per-app language setting (`LocaleManager` / `locales_config.xml`) in Settings; a unit test fails if any key is missing from either locale; Roborazzi goldens recorded for both locales on key screens. Bundled Latin fonts fall back to the system CJK font (do not bundle Noto CJK). Memory extraction and prompts must work for Chinese input (the ranker already uses CJK bigrams). |
| D2 | **Sideload distribution; public GitHub repo; Apache-2.0 license** | `LICENSE` (Apache-2.0) added in Phase 0. No Google Play services dependency: QR scanning (Phase 9) uses an open-source library such as ZXing instead of the Play Code Scanner. Release APKs attached to GitHub Releases. The release keystore lives outside the repo and is never committed. Because the repo is public, `scripts/check-secrets.sh` runs in CI as well as locally. |
| D3 | **Home = Today screen + multiple threads; agent tools (Phase 10) come right after v0.1.0** | Post-MVP order: Phase 10 (tools) → Phase 9 (provider power features) → Phase 11 (proactive companion) → Phases 12–13. |
| D4 | App name is **"Cupcake"** | `app_name` = "Cupcake" in both locales (the brand name is not translated); the launcher icon, splash and onboarding use the name. Package `io.github.mirageyep.personalagent` and the repo name stay as they are. |
| D5 | All other defaults in Section 11.2 are accepted as written | No backend, BYO keys, minSdk 31 / targetSdk 37, Auto memory with Undo, keys never exported, etc. |

---

## 1. Product vision and scope

### 1.1 Inspiration research and what we take from each

- **Dot (New Computer, 2024–2025; shut down Oct 2025).** A companion app built around long-term memory and a running narrative of the user's life ("living history"). It used a single continuous conversation, sent proactive "gifts" and check-ins, and made strong privacy promises.
  - **We take:** memory as a visible, editable, first-class feature; a warm, journal-like tone; gentle, opt-in proactivity.
  - **We avoid:** opaque memory, nagging, and the name, look or wording of the original.
- **"Duet".** Assumed to be **Claude Duet** (Anthropic, announced 22–23 Oct 2026, on iOS, Android and web).
  - Why this one: it is the most recent product of that name, it is framed as a "personal agent", and it has an Android app.
  - Other products with the name: Google's "Duet AI" (2023 Workspace assistant), a Product Hunt email/calendar assistant called "Duet", and a team-collaboration app.
  - What Claude Duet does: a daily brief; proactive messages; background tasks; approval before sensitive actions; one main thread plus "channels"; an activity view; persistent memory the user can edit.
  - **We take:** a "Today" brief card (post-MVP), Duet-style **approval cards** for tools with side effects, separation between the main thread and other threads, and transparency about what the agent did and what it remembered.
  - **We don't take:** cloud VMs, 6,000+ connectors, or purchases.
- **CC Switch (farion1231/cc-switch, desktop Tauri app).**
  - What it has: 90+ provider presets; custom providers with an "upstream format" choice (Anthropic Messages / OpenAI Chat / OpenAI Responses / Gemini native); one-click "Enable" plus tray switching; a connectivity check; a usage dashboard with per-model pricing importable from models.dev; `ccswitch://` deep-link import; backups; drag sorting; and "Projects" (saved setups).
  - **We take:** a data-driven preset catalog, an explicit API-format selector, one-tap active switching, a quick switcher surface, test buttons, pricing and cost display, deep-link/JSON/QR import, and saved "Modes" (post-MVP).
- **Naming caution.** OpenAI launched "dots" (Sep 2026). Avoid any name close to Dot, dots or Duet.

### 1.2 Target user and principles

**Target user:** one person, the owner, who uses several LLM providers and values privacy. They want two things: (a) a companion that remembers them, and (b) a fast daily assistant whose model they control.

**Principles:**
1. **Calm.** Quiet visuals and no engagement bait.
2. **Transparent.** Show what was remembered, which model ran, and what it cost.
3. **User-owned.** Local data, the user's own keys, export everything.
4. **Two taps to switch models.**
5. **Honest about cost.**

### 1.3 Core user journeys (MVP)

- **J1 First run (target under 2 minutes):** onboarding → pick a preset → paste key → Test → choose default model → optional "About you" → first chat.
- **J2 Daily chat:** open the app on Today → type → streamed reply → a subtle "Remembered: …" chip with Undo.
- **J3 Switch model:** tap the model chip → sheet → tap a model, applied to "This thread" or "Default".
- **J4 LAN model:** Add → "Ollama (LAN)" → enter IP → grant Local network permission (Android 17) → Test → Fetch models → enable → use.
- **J5 Memory review:** Memory tab → "New for review (3)" → approve, edit or delete; search; pin; forget all.
- **J6 Error recovery:** a 429/529 error shows an inline card with **Retry** and **Switch to <favorite>**.
- **J7 Move config:** export providers (keys never included) → share a file or deep link → import on another device → re-enter keys.

### 1.4 Scope

**MVP (v0.1.0), strict:**
- Provider and model management (Section 2.3).
- Chat with streaming, Markdown and code rendering, thinking display, stop/retry/regenerate/edit (variants), image attachments for vision models, and token/cost footer.
- Threads list with search, pin, archive, rename and delete.
- Memory v1: profile, automatic extraction, review/edit, injection, incognito threads.
- Personas.
- Settings, onboarding, full JSON export/import, delete-all.
- Design system and the Today home screen.

**Out of the MVP (later phases):**
- Tools and the agent loop; proactive notifications and daily brief.
- OpenAI Responses and Gemini-native adapters.
- Usage dashboard; QR codes; Quick Settings tile; Modes.
- Embeddings; FTS search; rolling summaries.
- Voice, widgets, app lock, encrypted backups, sync.
- Tablet two-pane layout. The MVP is resizable and single-pane.

---

## 2. Feature specification

### 2.1 Chat
- **Streaming:** assistant text appears progressively. UI updates are throttled to about 50 ms. DB writes are throttled to 300 ms and also happen on completion.
  - Rendering: Markdown via the mikepenz renderer (headings, lists, tables, links, quotes). Code fences get syntax highlighting, a copy button and horizontal scroll.
  - If a streaming message is longer than 8k characters, render plain text until it completes, then switch to Markdown.
- **Layout:** assistant messages are full-width "page" text with no bubble. A small glyph and model label sit above. User messages are soft bubbles aligned to the end.
- **Thinking:** a collapsible "Thinking · 6s" block. Show summarized reasoning text when the provider returns it. Default is collapsed. Settings has a toggle to hide it entirely.
- **Composer:** multiline input, image button, and a send button that turns into stop while streaming.
  - Touch keyboard: Enter inserts a newline (setting "Enter to send" is off by default).
  - Hardware keyboard: Enter sends, Shift+Enter inserts a newline.
  - The attach button is disabled with an explanation when the model lacks vision.
- **Message actions** (long-press or overflow):
  - Copy; Copy as Markdown; Share.
  - Regenerate (assistant) creates a sibling variant.
  - Edit (user) creates a branch.
  - Delete removes the message and its descendants.
  - "Remember this" opens a prefilled memory editor.
  - Details: provider, model, tokens in/out/cache/reasoning, cost, TTFT, duration, stop reason.
- **Variants:** a "‹ 2/3 ›" switcher under messages that have siblings.
- **Errors:** an inline card with a friendly message and actions: Retry, Switch model, Edit provider. Partial text is kept.
- **Usage footer** (toggle, default on): `Sonnet 5.5 · 1.2k→340 tok · $0.0061`.
- **Per-thread overrides:** model chip and persona chip in the top bar.
- **Context limit:** a sliding window that keeps as many recent messages as fit. A subtle divider marks "Earlier messages not sent to the model".
- **Interrupted streams:** if the process dies mid-stream, the message is marked "Interrupted" on next launch and a Retry is offered.

### 2.2 Threads and search
- The list is grouped as Pinned / Today / Yesterday / Previous 7 days / Older.
- Each row shows title, a snippet of the last message, relative time and the model glyph.
- Swipe actions: archive, delete (with undo snackbar). Long-press: rename, pin, persona, export thread as Markdown.
- Search covers titles and message text (case-insensitive `LIKE` in the MVP, with `%`/`_` escaped). Results show highlighted snippets and jump to the message.
- Titles are generated automatically after the first exchange by the utility model. Fallback is the first 40 characters of the first message. The user can rename.

### 2.3 Providers and models (CC Switch-style, headline feature)

**Providers screen.** One card per provider. Each card shows:
- name, API-format badge, host;
- an ACTIVE badge if it contains the global default model;
- model count;
- last test status, latency and age.

Card actions: **Use** (choose default model), Test, Models, and an overflow menu (edit, duplicate, export, move up/down, delete). An "Add" sheet lists presets with search, plus "Custom OpenAI-compatible", "Custom Anthropic-compatible" and "Import".

**Provider editor fields:**
- Preset; Name; API format; Base URL.
- Auth scheme: Bearer / x-api-key / x-goog-api-key / custom header / none.
- API key: masked, showing the last 4 characters; paste and show/hide controls.
- Custom headers (name/value, with a "secret" flag per value).
- **Advanced:**
  - chat path and models path;
  - system role (`system`/`developer`);
  - max-tokens field (`max_tokens`/`max_completion_tokens`);
  - send `stream_options.include_usage`;
  - reasoning dialect;
  - `anthropic-version`;
  - extra JSON body (merged into every request);
  - allow insecure HTTP (non-LAN hosts);
  - timeout.
- Inline validation.
- The screen uses `FLAG_SECURE` while visible.

**Test connection** returns a structured result in three stages:
1. URL policy check.
2. `GET models`, which confirms auth and records latency.
3. Optional "Send test prompt" (16 max tokens), which reports time to first token and total time.

**Fetch models** opens a picker with search and checkboxes. Enabled models get capabilities and pricing from:
- provider metadata (Anthropic capabilities; OpenRouter pricing and modalities), then
- the bundled catalog snapshot, then
- heuristics, then
- user edits.

The user can also add models by hand.

**Model editor:**
- display name;
- capabilities (vision, PDF, tools, reasoning plus effort levels, temperature allowed);
- context window and max output;
- price per 1M tokens: input / output / cache read / cache write;
- defaults: max tokens, effort, temperature, show thinking;
- favorite and enabled toggles.

**One-tap switching:**
- The model chip opens the **Model switcher sheet**: Favorites row, Recent (5), grouped providers, search, and capability tags `[V]` vision / `[R]` reasoning / `[T]` tools, plus context size and price.
- An "Apply to" toggle chooses This thread or Default.
- Effort selector (Default/Low/Medium/High/XHigh/Max, filtered by the model).
- Precedence of the model used for a turn: thread override, then persona preferred model, then global default.

**Import/export:**
- Export: JSON file through the Storage Access Framework (SAF) or the share sheet.
- Deep link: `personalagent://import?v=1&data=<base64url(gzip(json))>`.
- QR is post-MVP.
- **Keys are never exported in the MVP.**
- Imports always show a confirmation screen: hosts, headers and models. They never auto-activate.

**Cost:** computed per message and per thread (Section 4.9). Background (utility) calls are recorded as usage events, so their spend is visible.

### 2.4 Long-term memory and personal profile
- **Profile ("About you")** in DataStore: preferred name, pronouns, location/timezone (auto-detected, user can override), occupation, interests, a free-text "anything else", and response-style preferences. The user edits all of it; it is always injected unless the thread is incognito.
- **Memory items** (Room): one atomic third-person statement (≤ 200 characters), plus:
  - type: `FACT`, `PREFERENCE`, `PERSON`, `GOAL`, `EVENT`, `INSTRUCTION`;
  - importance 1–5;
  - status: `ACTIVE`, `PENDING`, `ARCHIVED`, `REJECTED`;
  - pinned, sensitive;
  - source (extracted/user/imported) with conversation and message links;
  - timestamps, last-used time and use count;
  - an audit trail in `memory_events`.
- **Extraction:** `MemoryExtractionWorker` (unique per thread, REPLACE, 90 s initial delay, requires a network connection) runs after a thread has been idle.
  1. It sends the new messages since `conversation.memory_cursor`, plus up to 40 relevant existing memories, to the **utility model**. The utility model is user-set; the default is the cheapest favorite or the preset's `utilityModelId`.
  2. The prompt is Mem0-style and returns JSON operations `ADD/UPDATE/DELETE/NOOP` (Section 4.11).
  3. A local **SensitiveContentFilter** drops secrets: API-key patterns, Luhn-valid card numbers, IBAN-like strings, and passwords.
  4. Review mode:
     - **Auto** (default): apply the operations and show "Remembered" chips with Undo in the thread.
     - **Ask**: put new and changed items into the "New for review" inbox.
- **Explicit memory:** "remember that…" (also caught by extraction), the manual "+", and "Remember this" on any message.
- **Injection (MVP, no embeddings):**
  - Always include: profile, pinned items, `INSTRUCTION` items.
  - Rank the rest with `score = 2.0·pinned + 0.6·importance/5 + 0.8·keywordOverlap + 0.4·exp(-ageDays/30) + 0.2·min(useCount,10)/10`.
    - `keywordOverlap` compares the latest user message and thread title against the memory. Tokenization: lowercase, split on non-alphanumerics, drop stopwords, use CJK character bigrams.
  - Fill up to a token budget (default 800 tokens; setting 200–3000).
  - Ties break deterministically by id.
  - The injected ids are stored on the assistant message, which shows a "Used 4 memories" link that opens the list.
- **User control:**
  - Memory tab: search, filter chips by type, inbox, edit/pin/archive/delete, "Why do you know this?" (jumps to the source message).
  - Global "Learning" switch (pause).
  - Per-thread **Incognito**: no memory read or write; the thread is still saved locally.
  - "Forget everything" with typed confirmation; export memories.
- **Post-MVP:** a weekly consolidation worker (merge duplicates, resolve contradictions); embeddings retrieval; "Life map" topic pages (our own take on a living history).

### 2.5 Personas and system prompt
- Persona fields: name, glyph (monogram or emoji), accent, system prompt, optional preferred model, optional default effort, "uses memory" flag, greeting.
- Built-in personas:
  - **Companion** (default): warm, curious, concise; at most one gentle follow-up question.
  - **Assistant**: efficient and structured.
  - **Coach**: reflective questions.
  - **Journal**: prompts reflection, summarizes the day.
- Built-ins can be duplicated or edited, and reset.
- The persona is chosen per thread; the default persona is a setting.
- The system prompt is assembled by `PromptBuilder` (Section 4.11).

### 2.6 Agent tools (post-MVP, Phase 10)
- Framework: `ToolSpec(name, description, jsonSchema)`, `ToolExecutor`, and an approval policy per tool (`ASK` / `AUTO` / `OFF`).
- Approval cards appear in the chat, Duet-style.
- The agent loop runs at most 8 steps per turn.
- Tools:
  - `web_fetch(url)`: http(s) only; 2 MB download cap; readable-text extraction capped at 20k characters; content is marked untrusted.
  - `save_note` / `search_notes`.
  - `create_reminder(text, due_at)`: uses AlarmManager; exact timing only if `canScheduleExactAlarms()`, otherwise inexact; requests `POST_NOTIFICATIONS`.
  - `remember(content, type)`: follows the memory review mode.
  - `get_time`.
- Provider-native web search toggles: Anthropic server tool, OpenAI Responses.

### 2.7 Proactive companion (post-MVP, Phase 11)
All opt-in:
- daily check-in notification at a user-chosen time, respecting quiet hours;
- a "Today" brief card generated from goals, reminders and recent memories;
- a journal thread with rolling summaries;
- weekly reflection;
- "On this day".

### 2.8 Settings
- **Appearance:** theme System/Light/Dark, wallpaper colors toggle, chat text size 85–130%, density.
- **Chat:** Enter to send, show thinking, show usage footer, default persona, default effort.
- **Models:** link to Providers, utility model.
- **Memory:** Learning on/off, review mode, budget, profile, forget all.
- **Privacy:** incognito by default, secure screen (FLAG_SECURE everywhere), clear attachments cache.
- **Data:** export all / import / delete all.
- **About:** version, open-source licenses, privacy statement.

### 2.9 Privacy and security
- Only these requests leave the device: calls to providers the user configured, plus an optional user-triggered models.dev catalog refresh (post-MVP). Onboarding states this plainly.
- No analytics or crash SDKs. Log redaction always runs: `sk-…`, `Bearer …`, `x-api-key`, `x-goog-api-key`.
- `android:allowBackup="false"`, and `dataExtractionRules` exclude everything. In-app export replaces cloud backup.
- Keys live in the SecretStore only, never in Room or exports. The UI shows only the last 4 characters.
- Image attachments are re-encoded, which strips EXIF data including GPS.

---

## 3. Architecture

### 3.1 Single module (recommended for this AI-built MVP)

Use one `:app` module. Reasons:
- AGP 9 changed a lot of DSL (built-in Kotlin, new DSL). Multi-module adds convention plugins and per-module KSP/Hilt/Room setup, each of which is a place for an agent's build to break.
- Plain JVM unit tests in `src/test` already run fast without Android.

Boundaries are kept by packages plus `ArchitectureTest`, a JUnit test that scans source files:
- `domain/**` must not import `android.`, `androidx.` (except `androidx.annotation`), `io.ktor`, or `…data`/`…feature` packages;
- `feature/**` must not import `…data.db`/`…data.llm.adapters`.

Planned extraction once build times grow: `:core:llm` as a pure JVM module, then `:core:data`.

### 3.2 Layering and conventions
- **domain/** is pure Kotlin. It holds models, LLM contracts, repository interfaces, use cases, memory ranking, and `GenerationCoordinator`. The coordinator gets an `@ApplicationScope CoroutineScope` injected.
- **data/** holds Room, DataStore, the SecretStore implementation, LLM adapters and gateway, preset catalog, transfer codecs, workers, and repository implementations.
- **feature/** has one package per screen: `XRoute` gets the ViewModel and collects state; `XScreen(state, callbacks)` is stateless, testable and previewable.
  - ViewModels expose `StateFlow<XUiState>` (immutable) plus intent functions. One-off effects go through a `Channel` collected in the Route.
- **core/** holds the design system, shared UI (Markdown, code blocks), utilities and security.
- Dispatchers are injected (`@IoDispatcher`, `@DefaultDispatcher`). `Clock` and `IdGenerator` are injected so tests are deterministic.
- IDs are UUID strings from `kotlin.uuid.Uuid.random()`. Ordering uses `created_at` plus a per-conversation `seq`.
- All user-facing strings live in `strings.xml` from day one, in English and Simplified Chinese (`values-zh-rCN`); see D1.

### 3.3 Technology choices and why
- **DI: Hilt.** The graph is validated at compile time, so an agent sees mistakes from `./gradlew build` instead of at runtime (Koin's failure mode). It has standard patterns for `@HiltViewModel` with assisted injection for Navigation 3 keys, and for `@HiltWorker`. Dagger 2.59+ supports AGP 9; Dagger 2.61 reads Kotlin metadata up to 2.4, which is one reason we stay on Kotlin 2.4.21.
- **Networking: Ktor client (OkHttp engine).**
  - Endpoints, headers and paths are user-defined at runtime, which suits Ktor's dynamic request builder better than Retrofit's static interfaces.
  - It is coroutine-native, so cancelling a coroutine closes the socket.
  - `MockEngine` gives deterministic adapter tests.
  - OkHttp provides HTTP/2, connection pooling and the platform TLS/ECH stack.
  - No ContentNegotiation plugin: requests are encoded with explicit `Json.encodeToString` and `TextContent`.
  - The SSE parser is our own (Section 4.7). The Ktor SSE plugin is not used, because we need full control over error bodies, POST streaming and comment lines.
- **Serialization:** kotlinx.serialization with two Json instances.
  - `ApiJson { ignoreUnknownKeys=true; explicitNulls=false; encodeDefaults=true }` for API DTOs.
  - `LenientJson { isLenient=true; ignoreUnknownKeys=true }` for JSON produced by the LLM.
- **Persistence:**
  - Room 2.8.5 with the default framework SQLite (no driver): Robolectric-friendly and mature.
  - **Room 3.0.3 (`androidx.room3`) is current, but we defer it.** It became stable in July 2026 and still had deadlock and regression fixes through 3.0.3. To keep the later migration mechanical: DAOs use only suspend/Flow, and there is no `SupportSQLite` or `Cursor` usage.
  - DataStore Preferences holds settings, profile and secrets ciphertext.
- **Secrets:** Tink `AndroidKeysetManager`:
  - keyset in its own SharedPreferences file `pa_secret_prefs`;
  - master key URI `android-keystore://pa_secret_master_key`;
  - template `AES256_GCM`;
  - primitive from `getPrimitive(RegistryConfiguration.get(), Aead::class.java)` (**VERIFY** the 1.24 signature).
  - Ciphertext is Base64 in DataStore file `secrets`, keyed `provider_key:<id>` and `header:<providerId>:<name>`. The associated data is the key name.
  - Any `GeneralSecurityException`, for example after Keystore invalidation, marks the secret "unavailable – re-enter".
  - `EncryptedSharedPreferences` and `MasterKey` are deprecated (security-crypto 1.1.0) and are not used.
- **Background work:** WorkManager with HiltWorkerFactory. Remove the default initializer in the manifest and have `App` implement `Configuration.Provider`.
  - Chat streaming does **not** run in WorkManager. It runs in `GenerationCoordinator`, which uses an application-scoped scope, so leaving the screen does not cancel it.
  - Post-MVP: a user-initiated data-transfer job or foreground service for long generations.
- **Navigation: Navigation 3.**
  - `@Serializable` keys implement `NavKey`; `rememberNavBackStack(TodayKey)`.
  - `NavDisplay(backStack, onBack = {…}, entryDecorators = listOf(rememberSaveableStateHolderNavEntryDecorator(), rememberViewModelStoreNavEntryDecorator()), entryProvider = entryProvider { entry<ChatKey> { key -> … } })`.
  - ViewModels per entry: `hiltViewModel<ChatViewModel, ChatViewModel.Factory>(creationCallback = { it.create(key) })`.
  - Top-level tabs (Today, Threads, Memory) use `NavigationSuiteScaffold`. Switching tab resets the stack to `[TodayKey]` or `[TodayKey, tabKey]`, so Back always returns to Today and then exits. Settings is pushed from the Today avatar.
  - Deep links are parsed in `MainActivity` and push `ImportProvidersKey`.
- **Images:** Coil 3 for local files. `ImageProcessor` uses `ImageDecoder` (API 28+), downscales to a 1568 px long edge, and writes JPEG q85 to `filesDir/attachments/`.
- **Markdown:** `com.mikepenz:multiplatform-markdown-renderer-m3` plus `-code` for syntax highlighting (**VERIFY** composable names in 0.46.0).

### 3.4 Key runtime flow: send a message (`GenerationCoordinator`)
1. Persist the user message and its parts, with parent = active leaf. Update `active_leaf_id`.
2. Resolve the target (thread override, then persona, then default), then the provider and its secret.
3. Pre-checks: key present; URL policy; LAN permission; vision support if images are attached; model enabled.
4. `PromptBuilder` produces system + memories + time, then `ContextWindowPlanner` trims history, then a `ChatRequest` is built.
5. Insert an assistant placeholder (status `STREAMING`).
6. Collect `LlmGateway.stream()`:
   - accumulate text and thinking in memory;
   - expose live overlay state (`StateFlow<Map<messageId, LiveMessage>>`);
   - write to DB at most every 300 ms.
7. On `Completed`: persist parts, usage, cost and stop reason; set status `COMPLETE`; update thread aggregates; write a `usage_event`; on the first exchange, enqueue the title job; enqueue memory extraction unless incognito or learning is paused.
8. On error: status `ERROR` with error code and message; keep partial text.
   On cancel: status `CANCELLED`.
   On app start: any `STREAMING` message becomes `INTERRUPTED`.
9. Only one generation runs per conversation: `Map<conversationId, Job>`.

### 3.5 Android 16/17 (targetSdk 37) specifics
- **Local network permission.** For apps targeting 37 on Android 17+, LAN access is blocked until `ACCESS_LOCAL_NETWORK` (NEARBY_DEVICES group) is granted. A blocked TCP connection usually shows up as a **timeout**.
  - Declare the permission in the manifest.
  - `LanAccess.needsPermission(url)` is true when `SDK_INT >= 37`, the host is LAN/private (not loopback), and the permission is not granted.
  - Request it from the provider editor's Test/Save, and from the chat error card ("Allow local network access").
  - On API < 37 nothing is requested.
  - Use `Manifest.permission.ACCESS_LOCAL_NETWORK` (**VERIFY** it exists in the 37 SDK; fallback is the string `"android.permission.ACCESS_LOCAL_NETWORK"`).
- **Edge-to-edge** is mandatory: call `enableEdgeToEdge()`, handle insets in Scaffolds, use `imePadding()` on the composer.
- **Predictive back** is on by default; Navigation 3 supports it. Do not use `onBackPressed`.
- **Large screens:** orientation/resizability restrictions are ignored at sw ≥ 600dp. Never lock orientation. Cap content width at 720dp, centered.
- **Certificate Transparency** is on by default; ECH is automatic when supported. Self-signed LAN HTTPS will fail (user CAs are not trusted). The guidance is to use `http://` on the LAN. Trusting user CAs per provider is an open question.
- `setContentCaptureEnabled(false)` no longer works. Use `FLAG_SECURE` (key editor, and the optional "secure screen" setting).
- **Cleartext:** `network_security_config` sets `cleartextTrafficPermitted="true"` on the base config, because Android's network security config cannot express IP ranges. Enforcement lives in the app's `UrlPolicy`:
  - HTTPS is required unless the host is loopback (127/8, ::1, localhost), private (10/8, 172.16/12, 192.168/16, 169.254/16, fc00::/7, fe80::/10), CGNAT/Tailscale (100.64/10), or ends in `.local`, `.lan`, `.home.arpa`, `.internal` or `.ts.net`;
  - otherwise only with the per-provider "Allow insecure HTTP" toggle, which shows a warning.
- **Backup:** `allowBackup=false` plus `dataExtractionRules` excluding all domains, for both cloud-backup and device-transfer.

---

## 4. Provider abstraction

### 4.1 Core types (domain/llm and domain/model)
```kotlin
enum class ApiFormat { ANTHROPIC_MESSAGES, OPENAI_CHAT, OPENAI_RESPONSES, GEMINI_INTERACTIONS }
enum class AuthScheme { NONE, BEARER, X_API_KEY, X_GOOG_API_KEY, CUSTOM_HEADER }
enum class ReasoningDialect { NONE, OPENAI_EFFORT /* reasoning_effort */, OPENROUTER /* reasoning:{effort} */ }
enum class ReasoningEffort { NONE, LOW, MEDIUM, HIGH, XHIGH, MAX }

@Serializable data class ProviderOptions(
    val anthropicVersion: String = "2026-10-21",   // compat endpoints: "2023-06-01"
    val chatPath: String = "/chat/completions",
    val modelsPath: String = "/models",
    val systemRole: String = "system",             // OpenAI preset: "developer"
    val maxTokensField: String = "max_tokens",     // OpenAI preset: "max_completion_tokens"
    val sendStreamUsage: Boolean = true,           // stream_options.include_usage
    val reasoningDialect: ReasoningDialect = ReasoningDialect.OPENAI_EFFORT,
    val geminiApiRevision: String = "2026-05-20",
    val allowInsecureHttp: Boolean = false,
    val streamIdleTimeoutSec: Int = 300,
)
data class HeaderSpec(val name: String, val value: String?, val secret: Boolean)
data class Provider(
    val id: String, val name: String, val presetId: String?, val apiFormat: ApiFormat,
    val baseUrl: String, val authScheme: AuthScheme, val authHeaderName: String?,
    val headers: List<HeaderSpec>, val options: ProviderOptions, val extraBody: JsonObject?,
    val enabled: Boolean, val sortOrder: Int, val hasApiKey: Boolean, val lastTest: ConnectionTestResult?,
)
data class ModelCapabilities(
    val vision: Boolean = false, val pdf: Boolean = false, val tools: Boolean = false,
    val reasoning: Boolean = false, val reasoningEfforts: List<ReasoningEffort> = emptyList(),
    val canDisableReasoning: Boolean = true, val temperature: Boolean = true, val structuredOutput: Boolean = false,
)
data class ModelPricing(val inputPerMTok: Double?, val outputPerMTok: Double?,
                        val cacheReadPerMTok: Double?, val cacheWritePerMTok: Double?)   // USD
data class GenerationDefaults(val maxOutputTokens: Int? = null, val temperature: Double? = null,
                              val reasoningEffort: ReasoningEffort? = null, val showThinking: Boolean = true)
data class ModelConfig(
    val id: String, val providerId: String, val modelId: String, val displayName: String,
    val capabilities: ModelCapabilities, val contextWindow: Int?, val maxOutputTokens: Int?,
    val pricing: ModelPricing?, val defaults: GenerationDefaults, val favorite: Boolean,
    val enabled: Boolean, val source: ModelSource /* FETCHED, MANUAL, PRESET, IMPORTED */, val sortOrder: Int,
)

// Unified request
enum class Role { USER, ASSISTANT, TOOL }
data class ProviderReplay(val apiFormat: ApiFormat, val modelId: String, val json: String) // opaque, resend verbatim
sealed interface LlmPart {
    data class Text(val text: String) : LlmPart
    data class Image(val mimeType: String, val base64: String) : LlmPart
    data class Thinking(val text: String, val signature: String?, val replay: ProviderReplay?) : LlmPart
    data class ToolCall(val id: String, val name: String, val argumentsJson: String, val replay: ProviderReplay?) : LlmPart
    data class ToolResult(val callId: String, val content: String, val isError: Boolean) : LlmPart
}
data class LlmMessage(val role: Role, val parts: List<LlmPart>)
data class ChatRequest(
    val modelId: String, val system: String?, val messages: List<LlmMessage>,
    val maxOutputTokens: Int, val temperature: Double? = null,
    val reasoningEffort: ReasoningEffort? = null, val includeThinking: Boolean = true,
    val tools: List<ToolSpec> = emptyList(), val stop: List<String> = emptyList(),
)

// Unified stream
sealed interface StreamEvent {
    data class Started(val responseId: String?, val model: String?) : StreamEvent
    data class TextDelta(val text: String) : StreamEvent
    data class ThinkingDelta(val text: String) : StreamEvent
    data class ThinkingComplete(val signature: String?, val replay: ProviderReplay?) : StreamEvent
    data class ToolCallStart(val index: Int, val id: String, val name: String) : StreamEvent
    data class ToolCallDelta(val index: Int, val argumentsDelta: String) : StreamEvent
    data class ToolCallComplete(val index: Int, val id: String, val name: String, val argumentsJson: String) : StreamEvent
    data class UsageUpdate(val usage: TokenUsage) : StreamEvent
    data class Completed(val stopReason: StopReason, val usage: TokenUsage?) : StreamEvent
}
data class TokenUsage(val inputTokens: Int? = null, val outputTokens: Int? = null, val cacheReadTokens: Int? = null,
                      val cacheWriteTokens: Int? = null, val reasoningTokens: Int? = null, val reportedCostUsd: Double? = null)
enum class StopReason { END_TURN, MAX_TOKENS, TOOL_USE, STOP_SEQUENCE, CONTENT_FILTER, REFUSAL, CANCELLED, UNKNOWN }
```
**Replay rule.** Adapters resend `Thinking`/`ToolCall` replay data only when `replay.apiFormat == adapter.format && replay.modelId == request.modelId`. Otherwise thinking is dropped and tool calls are flattened to text. This rule is what makes switching models mid-thread safe, since signatures are bound to a model.

### 4.2 Adapter and gateway
```kotlin
data class ResolvedProvider(val provider: Provider, val apiKey: String?, val secretHeaders: Map<String, String>)
data class ResolvedTarget(val provider: ResolvedProvider, val model: ModelConfig)
data class RemoteModel(val id: String, val displayName: String?, val contextWindow: Int?, val maxOutput: Int?,
                       val capabilities: ModelCapabilities?, val pricing: ModelPricing?, val deprecated: Boolean = false)

interface ChatAdapter {
    val format: ApiFormat
    fun stream(target: ResolvedTarget, request: ChatRequest): Flow<StreamEvent>   // cold; cancel = collector cancel
    suspend fun listModels(provider: ResolvedProvider): List<RemoteModel>
}
enum class CallPurpose { CHAT, TITLE, MEMORY, TEST, SUMMARY }
interface LlmGateway {
    fun stream(target: ResolvedTarget, request: ChatRequest, purpose: CallPurpose): Flow<StreamEvent>
    suspend fun complete(target: ResolvedTarget, request: ChatRequest, purpose: CallPurpose): CompletionResult
    suspend fun listModels(provider: ResolvedProvider): List<RemoteModel>
    suspend fun testConnection(provider: ResolvedProvider, probeModelId: String?): ConnectionTestResult
}
```
`LlmGatewayImpl` selects the adapter by `apiFormat`, applies `UrlPolicy` and the retry policy, maps errors, and records `usage_events` for non-CHAT purposes (CHAT usage is recorded by the coordinator).

### 4.3 Per-API mapping

**A. Anthropic Messages (`ANTHROPIC_MESSAGES`, MVP)**
- **Request:** `POST {baseUrl}/v1/messages`, base default `https://api.anthropic.com`.
  - Headers: `x-api-key`, `anthropic-version: <options.anthropicVersion>` (default `2026-10-21`), `content-type: application/json`, `accept: text/event-stream`.
  - Body: `model`, `max_tokens` (required; default `min(model.maxOutput ?: 16000, 32000)`), `system` (string), `messages`, `stream: true`.
  - Content blocks: `text`; `image {source:{type:"base64", media_type, data}}`; `tool_use`/`tool_result`; and replayed `thinking`/`redacted_thinking` blocks when the replay rule allows.
  - Effort: `output_config: {effort: "low|medium|high|xhigh|max"}`, only if set and listed in capabilities.
  - Thinking display: `thinking: {type:"adaptive", display:"summarized"}` when `includeThinking`.
  - Turning reasoning off: Effort = NONE maps to `thinking:{type:"disabled"}` only if `canDisableReasoning`. Some current models reject "disabled", for example Opus 5.5.
  - **Never send `temperature`/`top_p`/`top_k` with version `2026-10-21`.** They were removed and cause a 400. Send temperature only if the version is `2023-06-01` and the model allows it.
- **Stream mapping:**

  | Event | Maps to |
  |---|---|
  | `message_start` | `Started` + input usage |
  | `content_block_start` (text) | nothing |
  | `content_block_start` (thinking) | begin thinking |
  | `content_block_start` (tool_use) | `ToolCallStart` |
  | `content_block_start` (redacted_thinking, arrives whole) | `ThinkingComplete(replay = raw block)` |
  | `content_block_delta` `text_delta` | `TextDelta` |
  | `content_block_delta` `thinking_delta` | `ThinkingDelta` |
  | `content_block_delta` `signature_delta` | store the signature |
  | `content_block_delta` `input_json_delta` | `ToolCallDelta` |
  | `content_block_stop` | close the block: `ThinkingComplete` (signature, raw replay JSON) or `ToolCallComplete` |
  | `message_delta` | stop_reason + **cumulative** usage → `UsageUpdate` |
  | `message_stop` | `Completed` |
  | `ping` | ignore |
  | `event: error` | mapped `LlmError` (`overloaded_error` → `Overloaded`) |
  | unknown events | ignore (API versioning allows new event types) |

  Stop reasons: `end_turn`, `max_tokens`, `tool_use`, `stop_sequence`, `refusal`, `pause_turn` (→ UNKNOWN in the MVP).
- **Models:** `GET {baseUrl}/v1/models?limit=1000`. Map `display_name`, `max_input_tokens`, `max_tokens`, `capabilities.image_input/pdf_input/structured_outputs/thinking.types.disabled/effort.{low…xhigh,max}`, and `lifecycle`.

**B. OpenAI-compatible Chat Completions (`OPENAI_CHAT`, MVP)**
- **Request:** `POST {baseUrl}{chatPath}`. The base includes `/v1` (e.g. `https://api.openai.com/v1`).
  - Auth: `Authorization: Bearer` (or none).
  - Messages: `system` or `developer` first message; content parts for images `{type:"image_url", image_url:{url:"data:<mime>;base64,…"}}`.
  - `stream: true`; `stream_options: {include_usage: true}` if `sendStreamUsage`.
  - `<maxTokensField>`; `temperature` only if the capability allows it and a value is set.
  - Reasoning by dialect: `reasoning_effort: "<effort>"` (OpenAI, Gemini-compat, Ollama) or `reasoning: {effort}` (OpenRouter).
  - Then merge `extraBody`.
- **Stream:** `data:` JSON chunks, ending with `data: [DONE]`.
  - `choices[0].delta.content` → `TextDelta`.
  - Reasoning, read tolerantly: `delta.reasoning_content` (DeepSeek, vLLM, LM Studio) or `delta.reasoning` (OpenRouter, Ollama) → `ThinkingDelta`.
  - `delta.tool_calls[]` (index / id / function.name / function.arguments fragments) → `ToolCall*`.
  - `finish_reason`: stop → END_TURN, length → MAX_TOKENS, tool_calls → TOOL_USE, content_filter → CONTENT_FILTER.
  - The final chunk's `usage`: `prompt_tokens`, `completion_tokens`, `prompt_tokens_details.cached_tokens`, `completion_tokens_details.reasoning_tokens`, plus OpenRouter's `cost` → `UsageUpdate`.
  - A chunk containing `error` → `LlmError`.
- **Models:** `GET {baseUrl}{modelsPath}` → `data[].id`. OpenRouter extras:
  - `context_length`;
  - `pricing.prompt/completion/input_cache_read/input_cache_write` in USD **per token** as strings (multiply by 1e6);
  - `architecture.input_modalities` (contains "image" → vision);
  - `supported_parameters` (contains "tools" / "reasoning").
- Note: OpenAI GPT-6.x works with Chat Completions for plain chat. Tool calling on GPT-6 Astra/Sol **requires the Responses API**, which is why adapter C is needed before tools ship.

**C. OpenAI Responses (`OPENAI_RESPONSES`, Phase 9)**
- `POST {baseUrl}/responses` with `instructions`, `input` items, `store: false`, `include: ["reasoning.encrypted_content"]`, `reasoning: {effort, summary:"auto"}`, `max_output_tokens`, `stream: true`.
- Events: `response.created`, `response.output_text.delta`, `response.reasoning_summary_text.delta`, `response.output_item.added/done`, `response.function_call_arguments.delta/done`, `response.completed` (usage: `input_tokens`, `output_tokens`, `input_tokens_details.cached_tokens`, `output_tokens_details.reasoning_tokens`), `response.failed`, `error`.
- Reasoning items are kept as replay. **VERIFY** event names against the docs when implementing.

**D. Gemini native Interactions (`GEMINI_INTERACTIONS`, Phase 9)**
- Google now treats `generateContent` as legacy and the Interactions API as the default.
- `POST https://generativelanguage.googleapis.com/v1beta/interactions`, headers `x-goog-api-key`, `Api-Revision: 2026-05-20`.
- Body: `model`, `system_instruction`, `generation_config {max_output_tokens, thinking_level}`, `store: false`, `stream: true`.
  - `input` is an array of steps (stateless mode): `{type:"user_input", content:[{type:"text",text},{type:"image",data,mime_type}]}`, plus prior model steps **resent exactly as received** (they carry signatures).
- SSE events: `interaction.created` → Started; `step.start` (`thought` / `model_output` / `function_call`); `step.delta` (`text` → Text or Thinking depending on step type; `thought_signature` → store; `arguments_delta` → ToolCallDelta); `step.stop`; `interaction.completed` (usage `total_input_tokens`, `total_output_tokens`, `total_thought_tokens`, `total_cached_tokens`); `done` / `[DONE]`.
- **MVP alternative:** the Gemini preset uses adapter B against `https://generativelanguage.googleapis.com/v1beta/openai`. That endpoint supports `reasoning_effort`, which maps to thinking levels.

### 4.4 Capability resolution
Sources, in order of precedence (later wins):
1. preset suggestion;
2. bundled catalog `assets/catalog/models.json` (curated snapshot keyed by provider + model id);
3. provider metadata from the remote `/models` call;
4. user overrides (stored in the model row).

Heuristics apply only when nothing is known: ids containing `vl`, `vision`, `-v-` or `omni` → vision. Unknown context window defaults to 32k for budgeting.

### 4.5 Error normalization
```kotlin
sealed class LlmError(msg: String, cause: Throwable? = null) : Exception(msg, cause) {
    abstract val retryable: Boolean; open val httpStatus: Int? = null; open val providerCode: String? = null
    class Unauthorized(...)               // 401, 403 permission_error → "Check the API key / key lacks access"
    class NotFound(...)                    // 404 → model or path wrong; hint: base URL should include /v1 for OpenAI-compatible
    class InvalidRequest(...)              // 400/422 (unsupported parameter, etc.)
    class ContextTooLong(...)              // 400 + "prompt is too long" | code context_length_exceeded
    class RequestTooLarge(...)             // 413 (images)
    class RateLimited(val retryAfter: Duration?) // 429 (retryable)
    class InsufficientQuota(...)           // 402, 429+insufficient_quota (not retryable)
    class Overloaded(val retryAfter: Duration?)  // 529, 503 server_is_overloaded, overloaded_error (retryable)
    class ServerError(...)                 // 500/502/504 (retryable)
    class Network(val kind: NetKind)       // DNS, refused, reset; kind LAN_BLOCKED when LAN host + API≥37 + no permission
    class Timeout(...)                     // connect or idle timeout (LAN hint as above)
    class Tls(...)                         // SSLHandshakeException (hint: use http:// on LAN or a valid cert)
    class ContentFiltered(...); class Parse(...); class Cancelled; class Unknown(...)
}
```
- Every error has a localized `userMessage()` and a `rawBodySnippet` (first 2 KB, redacted).
- `Retry-After` is parsed from either seconds or an HTTP-date.

### 4.6 Retry, timeouts, cancellation
- **Retry:** up to 3 attempts for `RateLimited`, `Overloaded`, `ServerError`, `Network` (non-LAN) and `Timeout`, **only if no content event has been emitted yet** (`Started` alone does not count).
  - Backoff is 1 s then 3 s, or `Retry-After` capped at 20 s.
  - Test calls are never retried.
- **Timeouts:** connect 15 s; socket idle `streamIdleTimeoutSec` (default 300 s, since reasoning models can be silent for a long time); request timeout infinite for streams; 30 s for models and test calls.
- **Cancellation:** the Stop button cancels the Job, Ktor cancels the call, and OkHttp closes the socket. The message is saved as `CANCELLED` with its partial text.

### 4.7 SSE parser (`data/llm/sse/SseParser`)
- A pure function over a line source: `fun ByteReadChannel.sseEvents(): Flow<SseEvent(event: String?, data: String, id: String?)>`.
- Handles `\n`, `\r\n` and `\r`; strips a UTF-8 BOM; skips comment lines starting with `:` (for example OpenRouter keep-alives); joins multi-line `data:` with `\n`; dispatches on a blank line; flushes on EOF.
- `[DONE]` is handled by the adapter, not the parser.
- Fully unit-tested, including chunk boundaries that split lines.

### 4.8 Preset catalog format (`app/src/main/assets/presets/providers.json`)
```json
{
  "schemaVersion": 1,
  "catalogVersion": "2026.12.13",
  "presets": [
    {
      "id": "anthropic", "name": "Anthropic", "category": "official",
      "apiFormat": "ANTHROPIC_MESSAGES", "baseUrl": "https://api.anthropic.com",
      "auth": { "scheme": "X_API_KEY" },
      "options": { "anthropicVersion": "2026-10-21" },
      "headers": [], "extraBody": null,
      "keyHelpUrl": "https://platform.claude.com/", "docsUrl": "https://platform.claude.com/docs",
      "requiresBaseUrlEdit": false, "isLocal": false,
      "defaultModelId": "claude-sonnet-5-5", "utilityModelId": "claude-haiku-5-5",
      "suggestedModels": [
        { "modelId": "claude-sonnet-5-5", "displayName": "Claude Sonnet 5.5",
          "contextWindow": 1000000, "maxOutputTokens": 128000,
          "capabilities": { "vision": true, "pdf": true, "tools": true, "reasoning": true,
                            "reasoningEfforts": ["LOW","MEDIUM","HIGH","XHIGH","MAX"],
                            "canDisableReasoning": false, "temperature": false },
          "pricing": { "inputPerMTok": 2, "outputPerMTok": 10 } }
      ]
    }
  ]
}
```
`PresetCatalogTest` validates it: ids are unique, URLs parse, the format and auth combination is valid, and suggested models exist.

**MVP presets.** Model ids are a December 2026 snapshot (**VERIFY** them with live `/models` calls; the app relies on live fetching):

| id | Format | Base URL | Notes / suggested models |
|---|---|---|---|
| anthropic | ANTHROPIC_MESSAGES | https://api.anthropic.com | `claude-sonnet-5-5` ($2/$10), `claude-opus-5-5` ($4/$20), `claude-haiku-5-5` (utility), `claude-fable-5-2` ($8/$40) |
| openai | OPENAI_CHAT (→ RESPONSES in Phase 9) | https://api.openai.com/v1 | systemRole `developer`, maxTokensField `max_completion_tokens`; `gpt-6.2-sol` ($2/$10), `gpt-6.3-astra` ($8/$40, no temperature), `gpt-6-luna` (utility, $0.10/$0.50) |
| gemini-openai | OPENAI_CHAT, Bearer | https://generativelanguage.googleapis.com/v1beta/openai | `gemini-3.8-flash`, `gemini-4-hydrogen`, `gemini-4-carbon`, `gemini-3.5-flash-lite` (utility) |
| openrouter | OPENAI_CHAT, dialect OPENROUTER | https://openrouter.ai/api/v1 | optional headers `HTTP-Referer`, `X-Title: Cupcake`; extraBody `{"usage":{"include":true}}` (**VERIFY**: docs unreachable during research) |
| deepseek | OPENAI_CHAT | https://api.deepseek.com | `deepseek-flash`, `deepseek-v4-pro`; streams `reasoning_content` |
| ollama-lan | OPENAI_CHAT, auth NONE, isLocal | http://192.168.1.2:11434/v1 (requiresBaseUrlEdit) | models fetched from `/v1/models` |
| lmstudio-lan | OPENAI_CHAT, auth NONE, isLocal | http://192.168.1.2:1234/v1 (requiresBaseUrlEdit) | |
| custom-openai | OPENAI_CHAT | (empty) | |
| custom-anthropic | ANTHROPIC_MESSAGES | (empty) | anthropicVersion `2023-06-01` |

**Later presets:** xAI `https://api.x.ai/v1`, Mistral `https://api.mistral.ai/v1`, Groq `https://api.groq.com/openai/v1`, Moonshot `https://api.moonshot.ai/v1`, Zhipu `https://open.bigmodel.cn/api/paas/v4`, DashScope intl `https://dashscope-intl.aliyuncs.com/compatible-mode/v1`, Ollama Cloud `https://ollama.com/v1`, DeepSeek (Anthropic format) `https://api.deepseek.com/anthropic`, Gemini native.

### 4.9 Connection test, model fetch, cost
```kotlin
data class ConnectionTestResult(val status: Status /* OK, AUTH_FAILED, UNREACHABLE, LAN_PERMISSION_NEEDED, INSECURE_URL, ERROR */,
    val latencyMs: Long?, val modelsFound: Int?, val probeModel: String?, val ttftMs: Long?, val message: String, val at: Long)
```
- **Fetch merge:** remote ids are matched against local rows. New ids start disabled. Missing ids are flagged "not listed by provider" and never auto-deleted. User edits are preserved.
- **Cost:**
  `cost = (in − cacheRead − cacheWrite)·pIn + cacheRead·pCacheRead + cacheWrite·pCacheWrite + out·pOut`, all divided by 1e6.
  - Missing cache prices fall back to `pIn`.
  - Reasoning tokens are already counted inside output.
  - `reportedCostUsd` (OpenRouter) wins when present.
  - Unknown price: show tokens only.
  - Use `Double` and display rounding to 4 significant digits (amounts under $0.01 shown as `<$0.01` or with 4 decimals).

### 4.10 Import/export and deep link
```json
{ "type": "personalagent.providers", "version": 1, "exportedAt": "2026-12-13T10:00:00Z",
  "providers": [ { "name": "OpenRouter", "presetId": "openrouter", "apiFormat": "OPENAI_CHAT",
    "baseUrl": "https://openrouter.ai/api/v1", "auth": { "scheme": "BEARER" },
    "headers": [ { "name": "X-Title", "value": "Cupcake", "secret": false } ],
    "options": { }, "extraBody": null,
    "models": [ { "modelId": "openai/gpt-6.2-sol", "displayName": "GPT-6.2 Sol", "favorite": true,
                  "capabilities": { }, "pricing": { }, "contextWindow": 1050000 } ] } ] }
```
- **Deep link:** `personalagent://import?v=1&data=<base64url(gzip(json))>`.
  - Intent filter: scheme `personalagent`, host `import`.
  - Payload limit 64 KB decoded. Unknown `type`/`version` is rejected.
  - Secret header values are omitted.
  - Base URLs over `http://` on non-LAN hosts are flagged.
- **Full backup** (Phase 8) uses `type: "personalagent.backup"`: providers (no keys), models, personas, threads, messages, parts (images optional and off by default), memories, profile and settings.
- **Post-MVP:** QR encoding of the same link via zxing (fits when under about 2.5 KB), scanning via Google Code Scanner (no camera permission; requires Play services), and parsing pasted CC Switch links (**VERIFY** the `ccswitch://` schema first).

### 4.11 Prompt templates (`domain/chat/PromptBuilder`, golden-tested)
System prompt order: base + persona, then time context, then `<about_user>`, then `<memories>`, then style.
```
You are {persona.name}, {userName}'s personal AI companion in the Cupcake app.
{persona.systemPrompt}
Now: {EEE, d MMM yyyy HH:mm} ({zoneId}). Locale: {locale}.
<about_user>
{profile lines, only non-empty}
</about_user>
<memories note="Things learned about the user. Use naturally and only when relevant; do not list them unprompted. They may be outdated; if something seems changed, ask.">
- {content} [{type}, {relative date}]
</memories>
Style: concise, warm, plain language. Reply in the language the user writes in.
Format: the app renders Markdown, so use it to make replies easy to scan (headings, lists, bold, tables, fenced code with a language tag); keep short conversational replies short.
```
Built-in Companion persona prompt: "Warm, curious and grounded. Ask at most one gentle follow-up question, and only when it truly helps. Notice progress. Avoid filler and therapy-speak."

Title prompt: "Write a 2–6 word title for this conversation. No quotes or trailing punctuation. Reply with the title only."

Memory extraction prompt (system), with `existing` and `new_messages` passed as JSON in the user turn:
```
You maintain long-term memory about the user for a personal assistant.
Extract only durable, user-specific information useful in future conversations:
preferences, people in their life, goals/projects, routines, important events (with dates), and explicit
instructions about how to respond. One fact per item, third person ("User ..."), max 200 characters.
Do NOT store: small talk, the assistant's statements, general knowledge, passwords, API keys, card/bank/ID numbers,
precise home addresses. Health, religion, politics, sexuality: only if the user explicitly asked to remember.
Compare with EXISTING memories: duplicate -> NOOP; changed/contradicted -> UPDATE with its id; user asked to forget -> DELETE.
Return ONLY JSON: {"operations":[{"op":"ADD","type":"FACT|PREFERENCE|PERSON|GOAL|EVENT|INSTRUCTION","content":"...","importance":1-5,"evidence":"<message id>"},{"op":"UPDATE","id":"...","content":"...","reason":"..."},{"op":"DELETE","id":"...","reason":"..."}]}
```
- The parser strips code fences and text around the JSON, ignores invalid ops and unknown ids, and caps a run at 10 ops.
- Applying ops is idempotent: identical content is deduplicated after normalization.

---

## 5. Data model (Room 2.8.5, `AppDatabase` version 1, `exportSchema = true`)

All ids are `TEXT` UUIDs. Times are epoch milliseconds (`INTEGER`). Enums are stored as `TEXT` names.

| Table | Columns (key ones) | Relations / indices |
|---|---|---|
| `providers` | id PK, name, preset_id, api_format, base_url, auth_scheme, auth_header_name, headers_json (non-secret values; secret ones only flagged), options_json, extra_body_json, enabled, sort_order, created_at, updated_at, last_test_status, last_test_latency_ms, last_test_at, last_test_message | idx(sort_order) |
| `models` | id PK, provider_id, model_id, display_name, context_window, max_output_tokens, cap_vision, cap_pdf, cap_tools, cap_reasoning, reasoning_efforts (CSV), cap_disable_reasoning, cap_temperature, cap_structured, price_in, price_out, price_cache_read, price_cache_write, def_max_tokens, def_temperature, def_effort, def_show_thinking, favorite, enabled, source, sort_order, created_at, updated_at | FK provider_id → providers CASCADE; UNIQUE(provider_id, model_id) |
| `personas` | id PK, name, glyph, accent_argb, system_prompt, preferred_model_ref, default_effort, uses_memory, greeting, is_builtin, is_default, sort_order, created_at, updated_at | FK preferred_model_ref → models SET NULL |
| `conversations` | id PK, title, title_source (AUTO/USER), persona_id, model_override_ref, effort_override, active_leaf_id, pinned, archived, incognito, memory_cursor_message_id, created_at, updated_at, last_message_at, total_in_tokens, total_out_tokens, total_cost_usd, summary (post-MVP), summary_through_id | FK persona_id → personas SET NULL; model_override_ref → models SET NULL; idx(archived, pinned, last_message_at) |
| `messages` | id PK, conversation_id, parent_id, seq, role, status (PENDING/STREAMING/COMPLETE/CANCELLED/ERROR/INTERRUPTED), provider_id, model_ref, model_id_snapshot, provider_name_snapshot, persona_id_snapshot, created_at, completed_at, ttft_ms, duration_ms, in_tokens, out_tokens, cache_read_tokens, cache_write_tokens, reasoning_tokens, cost_usd, stop_reason, error_code, error_message, memory_ids_used (CSV) | FK conversation_id CASCADE; parent_id → messages CASCADE; provider_id/model_ref SET NULL; idx(conversation_id, seq), idx(parent_id) |
| `message_parts` | id PK, message_id, idx, type (TEXT/THINKING/IMAGE/TOOL_CALL/TOOL_RESULT), text, mime_type, local_path, width, height, tool_call_id, tool_name, tool_args_json, tool_result_json, is_error, signature, replay_format, replay_model_id, replay_json | FK message_id CASCADE; UNIQUE(message_id, idx) |
| `memories` | id PK, content, type, importance, status, pinned, sensitive, source (EXTRACTED/USER/IMPORTED), source_conversation_id, source_message_id, superseded_by_id, created_at, updated_at, last_used_at, use_count | FKs SET NULL; idx(status, type), idx(updated_at) |
| `memory_events` | id PK, memory_id, action (CREATED/UPDATED/DELETED/APPROVED/REJECTED/RESTORED), old_content, new_content, conversation_id, at | FK memory_id CASCADE |
| `usage_events` | id PK, at, purpose, provider_id, model_id_snapshot, conversation_id, in/out/cache_read/cache_write/reasoning tokens, cost_usd | idx(at) |

Post-MVP tables: `notes`, `reminders`, `memory_embeddings(memory_id, model, dims, vector BLOB)`, and FTS4 `message_fts` over part text.

**Active path:** `ThreadPath.compute(allMessages, activeLeafId)` is a pure Kotlin function that walks parent pointers from the leaf. Siblings are messages with the same parent.
- To switch variant to sibling S: descend from S by picking the most recently created child at each level until reaching a leaf, then set `active_leaf_id`.
- Deleting a message cascades to its descendants. If the active leaf was removed, the new active leaf is the deepest remaining ancestor.

**DataStore:**
- `settings` keys: activeModelRef, utilityModelRef, themeMode, dynamicColor, textScale, enterToSend, showThinking, showUsage, defaultPersonaId, defaultEffort, memoryEnabled, memoryReviewMode, memoryBudgetTokens, incognitoDefault, secureScreen, onboardingDone, schemaVersion.
- `profile`: a JSON-serialized `UserProfile`.
- `secrets`: Base64 ciphertext.

**Migration strategy:**
1. Use the `androidx.room` Gradle plugin with `room { schemaDirectory("$projectDir/schemas"); generateKotlin = true }`. Commit `app/schemas/**`.
2. DB v1 is frozen at the end of Phase 2. After the user installs any build on a real device, **every** schema change needs an `@AutoMigration` (with a spec for renames and deletes) or a manual `Migration`, plus a test using `room-testing`'s `MigrationTestHelper` under Robolectric. **VERIFY** schema asset wiring for unit tests; if needed, add `sourceSets["test"].assets.srcDir("$projectDir/schemas")`.
3. Never use `fallbackToDestructiveMigration` in release builds. In debug it is allowed only before v0.1.0.
4. DataStore keeps a `schemaVersion` key and runs migration functions on read.
5. The JSON backup format is versioned separately and works as a portable migration path.
6. The later move to Room 3 (`androidx.room3`) is its own chore phase: imports, `@ColumnTypeConverter`, `setDriver(AndroidSQLiteDriver())`, and suspend `Migration.migrate(SQLiteConnection)`.

---

## 6. Design system

### 6.1 Direction: "Quiet paper"
- Warm paper neutrals with one calm accent (sea-glass teal) and an ember highlight reserved for memory moments.
- Reading-first chat (assistant text as a page, not a bubble) and generous whitespace.
- A serif voice for greetings and titles; a crisp sans for UI.
- Tonal surfaces, no heavy shadows, little chrome. The app should be efficient: the composer is always one tap away and the model chip is always visible.
- Brand mark: a small arc/feather glyph. No dot motifs.

### 6.2 Color (Material 3 roles)

| Role | Light | Dark |
|---|---|---|
| background / surface | #FBF8F3 | #141311 |
| surfaceContainerLowest / Low | #FFFFFF / #F6F2EC | #0F0E0C / #1B1A17 |
| surfaceContainer / High / Highest | #F1ECE5 / #EBE5DD / #E5DED5 | #201E1B / #2A2825 / #35322E |
| onSurface / onSurfaceVariant | #1F1B16 / #5C554C | #ECE6DE / #CFC6BB |
| outline / outlineVariant | #8C8378 / #D9D1C6 | #988F84 / #4A453F |
| primary / onPrimary | #2E6A63 / #FFFFFF | #8FD0C6 / #003731 |
| primaryContainer / onPrimaryContainer | #CDE8E2 / #0E2F2B | #12504A / #ABECE2 |
| secondary / secondaryContainer / onSecondaryContainer | #7A5C46 / #F1DFD1 / #2E1A0C | #E2C2AA / #5E4330 / #FFDCC4 |
| tertiary (memory accent) / tertiaryContainer / onTertiaryContainer | #A4492D / #FFDBCF / #3A0B00 | #FFB59C / #7A3016 / #FFDBCF |
| error / errorContainer / onErrorContainer | #BA1A1A / #FFDAD6 / #410002 | #FFB4AB / #93000A / #FFDAD6 |

- Measured: primary on background ≈ 5.9:1 (light) and ≈ 10.5:1 (dark); onSurfaceVariant on background ≈ 6.9:1. `ColorContrastTest` enforces ≥ 4.5:1 for all on*/container text pairs.
- **Dynamic color policy:** default **off**, to keep the calm brand identity. A Settings toggle ("Use wallpaper colors") switches to `dynamicLight/DarkColorScheme` (always available with minSdk 31). Typography, shapes and the memory accent role are unchanged.

### 6.3 Typography (bundled, SIL OFL; licenses in `assets/licenses/`)
- **Newsreader** (variable) for display and headlines, **Inter** (variable) for UI and body, **JetBrains Mono** for code.
- Get them from the google/fonts repo (`ofl/newsreader`, `ofl/inter`, `ofl/jetbrainsmono`; **VERIFY** file names). Rename to `res/font/newsreader_variable.ttf`, `inter_variable.ttf`, `jetbrains_mono_variable.ttf`.
- Use `Font(resId, weight, variationSettings = FontVariation.Settings(FontVariation.weight(w)))`.

| Style | Font | Size / line height | Weight |
|---|---|---|---|
| displaySmall (greeting) | Newsreader | 36/44 | 400 |
| headlineMedium / headlineSmall | Newsreader | 28/36, 24/32 | 400 |
| titleLarge / titleMedium / titleSmall | Inter | 20/28, 16/24, 14/20 | 600 |
| bodyLarge (chat text, scales with "chat text size") | Inter | 16/26 | 400 |
| bodyMedium / bodySmall | Inter | 14/20, 12/16 | 400 |
| labelLarge / labelMedium / labelSmall | Inter | 14/20, 12/16, 11/16 | 500 |
| code | JetBrains Mono | 14/20 | 400 |

### 6.4 Shape, spacing, elevation, motion, icons
- **Shapes:** extraSmall 6, small 10, medium 16 (cards), large 24, extraLarge 32 (sheet tops). User bubble: 20dp radius with the bottom-end corner at 6dp. Chips and the model chip are pills.
- **Spacing tokens:** 2, 4, 8, 12, 16, 20, 24, 32, 48. Screen padding: 16 (compact) / 24 (medium+). Content max width 720dp.
- **Elevation:** tonal only. Dividers use outlineVariant.
- **Motion:** `MotionScheme.standard()`, durations 150/250/400 ms, decelerate easing on enter.
  - Streaming indicator: a "breathing ring" (8dp, primary, 1.2 s cycle).
  - New-message fade/slide is 8dp.
  - Read `ANIMATOR_DURATION_SCALE`; when it is 0, provide `LocalReduceMotion` and use static indicators.
- **Icons:** Material Symbols Rounded as VectorDrawables checked into `res/drawable/ic_*.xml`, copied from the google/material-design-icons repo (`symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml`; **VERIFY** path). Do **not** add `material-icons-extended`.

### 6.5 Key screens (phone; tablet uses the same layout capped at 720dp)

```
TODAY (home)                              CHAT
+----------------------------------+      +----------------------------------+
| Sat 13 Dec                  (A)  |      | <  Half-marathon plan       ...  |
|                                  |      |    [Sonnet 5.5 v]  [Companion v] |
| Good evening, Alex.              |      +----------------------------------+
| What's on your mind?             |      |              +-----------------+ |
| +------------------------------+ |      |              | Move my long run| |
| | Write or ask...      [+] [^] | |      |              | to Sunday?      | |
| +------------------------------+ |      |              +-----------------+ |
|  [Sonnet 5.5 v] [Companion v]    |      | (w) > Thinking - 6s              |
|                                  |      | Sure. Revised week 3:            |
| CONTINUE                         |      | 1. **Mon** rest                  |
| +------------------------------+ |      | +------------------------------+ |
| | Half-marathon plan       2h  | |      | | kotlin              [copy]   | |
| | "Let's adjust week 3..."     | |      | +------------------------------+ |
| +------------------------------+ |      | Sonnet 5.5 . 1.2k>340 . $0.006   |
| RECENT                           |      | < 2/2 >  [copy] [regen] [...]    |
|  Gift ideas for Mom        Thu   |      | * Remembered: prefers Sunday     |
|  Kotlin flow question      Wed   |      |   long runs            [Undo]    |
| -- Remembered today (2) -------- |      +----------------------------------+
+----------------------------------+      | [+] Message...          [^]/[#]  |
|  Today     Threads     Memory    |      +----------------------------------+
+----------------------------------+

MODEL SWITCHER (bottom sheet)             PROVIDERS
+----------------------------------+      +----------------------------------+
| Switch model             [find]  |      | <  Models & providers   [+ Add]  |
| Apply to: (o) This thread ( ) Default   | Default: Claude Sonnet 5.5       |
| Effort: [Default v]              |      | +------------------------------+ |
| FAVORITES                        |      | | Anthropic           ACTIVE   | |
| [Sonnet 5.5] [Opus 5.5] [Luna]   |      | | api.anthropic.com . Messages | |
| RECENT                           |      | | 12 models . OK 142ms . 2m    | |
|  qwen3-30b (Home Ollama) [T] 32k |      | | [Test] [Models] [Use]   ...  | |
| ANTHROPIC                        |      | +------------------------------+ |
|  Claude Opus 5.5  [V][R][T] 1M $4/$20 | | Home Ollama (LAN)            | |
|  Claude Sonnet 5.5 [V][R][T] 1M  (x)  | | 192.168.1.20:11434 . OpenAI  | |
| OPENROUTER (366)            [>]  |      | | 4 models . Unreachable       | |
| [Manage providers]               |      | +------------------------------+ |
+----------------------------------+      | [Import]  [Export]               |
                                          +----------------------------------+
PROVIDER EDITOR                           MEMORY
+----------------------------------+      +----------------------------------+
| x  Edit provider          [Save] |      | Memory               [find] [+]  |
| Preset      [OpenRouter      v]  |      | Learning: On . Review: Auto  [>] |
| Name        [OpenRouter       ]  |      | [All][People][Prefs][Goals]...   |
| API format  [OpenAI-compat.  v]  |      | NEW FOR REVIEW (3)      [Review] |
| Base URL    [https://openrouter.ai/api/v1] | ABOUT YOU                   [>]  |
| API key     [sk-or-....3fa2][paste][eye] | |  Alex . he/him . Berlin (CET)   |
| Headers     X-Title: Cupcake      [+]  |   | PINNED                           |
| > Advanced                       |      |  Prefers concise answers  Rules  |
| [ Test connection ]              |      | RECENT                           |
|   OK . 214 ms . 366 models       |      |  Training for a half marathon    |
| [ Fetch models ]                 |      |  in April            Goals . 2d  |
| Default model [openai/gpt-6.2-sol v] |  |  Sister Mia lives in Lyon        |
+----------------------------------+      |                     People . 1w  |
                                          +----------------------------------+
ONBOARDING (step 2 of 3)
+----------------------------------+
| Connect a model                  |
| Keys stay on this device and go  |
| only to the provider you pick.   |
| [Anthropic] [OpenAI] [Gemini]    |
| [OpenRouter] [DeepSeek]          |
| [Ollama (LAN)] [LM Studio (LAN)] |
| [Custom endpoint] [Import]       |
|              [Skip]   [Next >]   |
+----------------------------------+
```

Other screens are standard lists or forms using the same components:
- **Threads:** search bar, then grouped list.
- **Settings:** sectioned rows.
- **Personas:** cards, plus an editor with a multiline prompt.
- **Model editor:** a form.
- **Import confirmation:** host list, warnings, and a "Import N providers" button.

### 6.6 Accessibility
- Every icon button has a `contentDescription`. The model chip says "Model: Claude Sonnet 5.5. Double-tap to switch".
- Touch targets are at least 48dp.
- Font scaling up to 200% (non-linear) has no clipping; Roborazzi screenshots at fontScale 2.0 check this.
- Contrast ≥ 4.5:1 (tested). Color is never the only signal (status also has text or an icon).
- Live region (polite) announces "Response complete" once per message, not every token.
- Reduce-motion support (Section 6.4).
- Hardware keyboard: Enter sends; Ctrl+N new thread; Ctrl+K model switcher; Esc stops generation or closes a sheet.
- Focus order is logical. TalkBack actions on messages are exposed via `customActions` (Copy, Regenerate, Remember).

---

## 7. Build configuration and exact versions

### 7.1 Compatibility notes (verified 2026-12-13)
- **AGP 9.5.3** is the latest stable. It supports up to API 37, needs Gradle ≥ 9.6.0 and JDK ≥ 17, and defaults to **build-tools 36.0.0**, which is installed. AGP 9.6 is still alpha and needs build-tools 37.0.0 and Gradle 9.9.3, so avoid it.
- **AGP 9 built-in Kotlin:** do **not** apply `org.jetbrains.kotlin.android`. kapt is incompatible (we use KSP only). Use `kotlin { compilerOptions {} }` rather than `android.kotlinOptions`. With AGP 9.0–9.5 the default KGP is 2.2.10; declaring the Kotlin Compose and Serialization plugins at 2.4.21 in the root `plugins {}` should align KGP to 2.4.21 (**VERIFY**, Section 7.3).
- **Kotlin 2.4.21, not 2.5.0** (released 2026-12-02):
  - Dagger 2.61 reads Kotlin metadata via kotlin-metadata-jvm 2.3.21, which handles up to 2.4.
  - kotlinx.serialization 1.13.0, the Markdown renderer and Coil 3.6.3 are built with Kotlin 2.4.x.
  - AGP 9.6 will default to 2.4.20.
  - **Coil is pinned to 3.6.3**, because 3.7.0 pulls kotlin-stdlib 2.5.0.
- **Gradle 9.9.4** (2026-12-10, includes security fixes). AGP's minimum is 9.6.0 and Gradle minor releases do not remove APIs. Fallback: `9.6.0`.
- **Robolectric 4.18.1** supports SDK 37 (since 4.17). SDK 35+ needs JDK 21. Unit tests are pinned to SDK 36 via `robolectric.properties`, with one `@Config(sdk=[37])` smoke test.

### 7.2 `gradle/libs.versions.toml`
```toml
[versions]
agp = "9.5.3"
kotlin = "2.4.21"
ksp = "2.3.15"
composeBom = "2026.12.00"          # Compose 1.13.1, Material3 1.5.0
material3Adaptive = "1.3.0"
activityCompose = "1.13.0"
coreKtx = "1.19.1"
coreSplashscreen = "1.2.0"
lifecycle = "2.11.1"
navigation3 = "1.2.2"
hilt = "2.61"
androidxHilt = "1.4.0"
room = "2.8.5"
datastore = "1.3.0"
work = "2.12.0"
ktor = "3.6.2"
okhttp = "5.5.1"
kotlinxSerialization = "1.13.0"
kotlinxCoroutines = "1.11.0"
tink = "1.24.0"
coil = "3.6.3"
markdownRenderer = "0.46.0"
zxing = "3.5.4"                    # Phase 9
codeScanner = "16.1.0"             # Phase 9 (needs Google Play services)
biometric = "1.4.0"                # Phase 12
junit4 = "4.13.2"
robolectric = "4.18.1"
turbine = "1.2.1"
truth = "1.4.5"
androidxTestCore = "1.7.0"
androidxTestExtJunit = "1.3.0"
androidxTestRunner = "1.7.0"
espresso = "3.7.0"
roborazzi = "1.82.0"
spotless = "8.12.0"
ktlint = "1.8.0"

[libraries]
androidx-core-ktx = { module = "androidx.core:core-ktx", version.ref = "coreKtx" }
androidx-core-splashscreen = { module = "androidx.core:core-splashscreen", version.ref = "coreSplashscreen" }
androidx-activity-compose = { module = "androidx.activity:activity-compose", version.ref = "activityCompose" }
androidx-lifecycle-runtime-compose = { module = "androidx.lifecycle:lifecycle-runtime-compose", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-compose = { module = "androidx.lifecycle:lifecycle-viewmodel-compose", version.ref = "lifecycle" }
androidx-lifecycle-viewmodel-navigation3 = { module = "androidx.lifecycle:lifecycle-viewmodel-navigation3", version.ref = "lifecycle" }
androidx-navigation3-runtime = { module = "androidx.navigation3:navigation3-runtime", version.ref = "navigation3" }
androidx-navigation3-ui = { module = "androidx.navigation3:navigation3-ui", version.ref = "navigation3" }
androidx-compose-bom = { module = "androidx.compose:compose-bom", version.ref = "composeBom" }
androidx-compose-ui = { module = "androidx.compose.ui:ui" }
androidx-compose-ui-graphics = { module = "androidx.compose.ui:ui-graphics" }
androidx-compose-ui-tooling = { module = "androidx.compose.ui:ui-tooling" }
androidx-compose-ui-tooling-preview = { module = "androidx.compose.ui:ui-tooling-preview" }
androidx-compose-ui-test-junit4 = { module = "androidx.compose.ui:ui-test-junit4" }
androidx-compose-ui-test-manifest = { module = "androidx.compose.ui:ui-test-manifest" }
androidx-compose-material3 = { module = "androidx.compose.material3:material3" }
androidx-compose-material3-navigation-suite = { module = "androidx.compose.material3:material3-adaptive-navigation-suite" }
androidx-compose-material3-adaptive = { module = "androidx.compose.material3.adaptive:adaptive", version.ref = "material3Adaptive" }
androidx-compose-material3-adaptive-navigation3 = { module = "androidx.compose.material3.adaptive:adaptive-navigation3", version.ref = "material3Adaptive" }
hilt-android = { module = "com.google.dagger:hilt-android", version.ref = "hilt" }
hilt-android-compiler = { module = "com.google.dagger:hilt-android-compiler", version.ref = "hilt" }
androidx-hilt-lifecycle-viewmodel-compose = { module = "androidx.hilt:hilt-lifecycle-viewmodel-compose", version.ref = "androidxHilt" }
androidx-hilt-work = { module = "androidx.hilt:hilt-work", version.ref = "androidxHilt" }
androidx-hilt-compiler = { module = "androidx.hilt:hilt-compiler", version.ref = "androidxHilt" }
androidx-room-runtime = { module = "androidx.room:room-runtime", version.ref = "room" }
androidx-room-ktx = { module = "androidx.room:room-ktx", version.ref = "room" }
androidx-room-compiler = { module = "androidx.room:room-compiler", version.ref = "room" }
androidx-room-testing = { module = "androidx.room:room-testing", version.ref = "room" }
androidx-datastore-preferences = { module = "androidx.datastore:datastore-preferences", version.ref = "datastore" }
androidx-work-runtime-ktx = { module = "androidx.work:work-runtime-ktx", version.ref = "work" }
androidx-work-testing = { module = "androidx.work:work-testing", version.ref = "work" }
ktor-client-core = { module = "io.ktor:ktor-client-core", version.ref = "ktor" }
ktor-client-okhttp = { module = "io.ktor:ktor-client-okhttp", version.ref = "ktor" }
ktor-client-mock = { module = "io.ktor:ktor-client-mock", version.ref = "ktor" }
okhttp = { module = "com.squareup.okhttp3:okhttp", version.ref = "okhttp" }
kotlinx-serialization-json = { module = "org.jetbrains.kotlinx:kotlinx-serialization-json", version.ref = "kotlinxSerialization" }
kotlinx-coroutines-android = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-android", version.ref = "kotlinxCoroutines" }
kotlinx-coroutines-test = { module = "org.jetbrains.kotlinx:kotlinx-coroutines-test", version.ref = "kotlinxCoroutines" }
tink-android = { module = "com.google.crypto.tink:tink-android", version.ref = "tink" }
coil-compose = { module = "io.coil-kt.coil3:coil-compose", version.ref = "coil" }
markdown-renderer-m3 = { module = "com.mikepenz:multiplatform-markdown-renderer-m3", version.ref = "markdownRenderer" }
markdown-renderer-code = { module = "com.mikepenz:multiplatform-markdown-renderer-code", version.ref = "markdownRenderer" }
zxing-core = { module = "com.google.zxing:core", version.ref = "zxing" }
play-services-code-scanner = { module = "com.google.android.gms:play-services-code-scanner", version.ref = "codeScanner" }
androidx-biometric = { module = "androidx.biometric:biometric", version.ref = "biometric" }
junit = { module = "junit:junit", version.ref = "junit4" }
robolectric = { module = "org.robolectric:robolectric", version.ref = "robolectric" }
turbine = { module = "app.cash.turbine:turbine", version.ref = "turbine" }
truth = { module = "com.google.truth:truth", version.ref = "truth" }
androidx-test-core = { module = "androidx.test:core", version.ref = "androidxTestCore" }
androidx-test-ext-junit = { module = "androidx.test.ext:junit", version.ref = "androidxTestExtJunit" }
androidx-test-runner = { module = "androidx.test:runner", version.ref = "androidxTestRunner" }
androidx-test-espresso-core = { module = "androidx.test.espresso:espresso-core", version.ref = "espresso" }
roborazzi = { module = "io.github.takahirom.roborazzi:roborazzi", version.ref = "roborazzi" }
roborazzi-compose = { module = "io.github.takahirom.roborazzi:roborazzi-compose", version.ref = "roborazzi" }
roborazzi-junit-rule = { module = "io.github.takahirom.roborazzi:roborazzi-junit-rule", version.ref = "roborazzi" }

[plugins]
android-application = { id = "com.android.application", version.ref = "agp" }
kotlin-compose = { id = "org.jetbrains.kotlin.plugin.compose", version.ref = "kotlin" }
kotlin-serialization = { id = "org.jetbrains.kotlin.plugin.serialization", version.ref = "kotlin" }
ksp = { id = "com.google.devtools.ksp", version.ref = "ksp" }
hilt = { id = "com.google.dagger.hilt.android", version.ref = "hilt" }
room = { id = "androidx.room", version.ref = "room" }
roborazzi = { id = "io.github.takahirom.roborazzi", version.ref = "roborazzi" }
spotless = { id = "com.diffplug.spotless", version.ref = "spotless" }
```

### 7.3 Build files (key content)

**`settings.gradle.kts`:**
```kotlin
pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement {
    repositoriesMode.set(RepositoriesMode.FAIL_ON_PROJECT_REPOS)
    repositories { google(); mavenCentral() }
}
rootProject.name = "PersonalAgent"
include(":app")
```

**Root `build.gradle.kts`:** apply `false` for android-application, kotlin-compose, kotlin-serialization, ksp, hilt, room, roborazzi. Apply spotless:
```kotlin
spotless {
  kotlin { target("**/*.kt"); targetExclude("**/build/**"); ktlint(libs.versions.ktlint.get()) }
  kotlinGradle { target("**/*.gradle.kts"); ktlint(libs.versions.ktlint.get()) }
}
```

**KGP alignment check (Phase 0):** `./gradlew buildEnvironment | grep -E "kotlin-gradle-plugin[^-]|compose-compiler-gradle-plugin"` must show **2.4.21**. If `kotlin-gradle-plugin` still shows 2.2.10, add this at the top of the root build file:
```kotlin
buildscript {
    repositories { google(); mavenCentral() }
    dependencies { classpath("org.jetbrains.kotlin:kotlin-gradle-plugin:2.4.21") }
}
```

**`app/build.gradle.kts`** (essentials):
```kotlin
plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.hilt)
    alias(libs.plugins.room)
    alias(libs.plugins.roborazzi)   // from Phase 1
}
android {
    namespace = "io.github.mirageyep.personalagent"
    compileSdk { version = release(37) }   // VERIFY: if "android-37" not found, use release(37) { minorApiLevel = 0 } or compileSdk = 37
    defaultConfig {
        applicationId = "io.github.mirageyep.personalagent"
        minSdk = 31
        targetSdk = 37
        versionCode = 1
        versionName = "0.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug { applicationIdSuffix = ".debug" }
        release {
            isMinifyEnabled = true; isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
        }
    }
    compileOptions { sourceCompatibility = JavaVersion.VERSION_17; targetCompatibility = JavaVersion.VERSION_17 }
    buildFeatures { compose = true; buildConfig = true }
    testOptions { unitTests { isIncludeAndroidResources = true; isReturnDefaultValues = true } }
    lint { abortOnError = true; warningsAsErrors = false; checkDependencies = true }
    packaging { resources { excludes += setOf("/META-INF/{AL2.0,LGPL2.1}", "META-INF/INDEX.LIST") } }
}
room { schemaDirectory("$projectDir/schemas"); generateKotlin = true }
roborazzi { outputDir.set(file("src/test/screenshots")) }   // VERIFY property name
dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.core.ktx); implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose); implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    implementation(libs.androidx.navigation3.runtime); implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.compose.ui); implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview); implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.navigation.suite)
    debugImplementation(libs.androidx.compose.ui.tooling); debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.hilt.android); ksp(libs.hilt.android.compiler)
    implementation(libs.androidx.hilt.lifecycle.viewmodel.compose)
    implementation(libs.androidx.hilt.work); ksp(libs.androidx.hilt.compiler)
    implementation(libs.androidx.room.runtime); implementation(libs.androidx.room.ktx); ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences); implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.ktor.client.core); implementation(libs.ktor.client.okhttp); implementation(libs.okhttp)
    implementation(libs.kotlinx.serialization.json); implementation(libs.kotlinx.coroutines.android)
    implementation(libs.tink.android); implementation(libs.coil.compose)
    implementation(libs.markdown.renderer.m3); implementation(libs.markdown.renderer.code)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.junit); testImplementation(libs.robolectric); testImplementation(libs.truth)
    testImplementation(libs.turbine); testImplementation(libs.kotlinx.coroutines.test); testImplementation(libs.ktor.client.mock)
    testImplementation(libs.androidx.test.core); testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.androidx.compose.ui.test.junit4); testImplementation(libs.androidx.room.testing)
    testImplementation(libs.androidx.work.testing)
    testImplementation(libs.roborazzi); testImplementation(libs.roborazzi.compose); testImplementation(libs.roborazzi.junit.rule)
}
```

**`gradle.properties`:**
```
org.gradle.jvmargs=-Xmx4g -XX:MaxMetaspaceSize=1g -Dfile.encoding=UTF-8
org.gradle.parallel=true
org.gradle.caching=true
org.gradle.configuration-cache=true
kotlin.code.style=official
android.useAndroidX=true
```
If any plugin breaks the configuration cache, set `org.gradle.configuration-cache=false` and record it in `docs/DECISIONS.md`.

**Other files:**
- `gradle/wrapper/gradle-wrapper.properties`: `distributionUrl=https\://services.gradle.org/distributions/gradle-9.9.4-bin.zip`.
- `app/src/test/resources/robolectric.properties`: `sdk=36`.
- `local.properties` (gitignored): `sdk.dir=<absolute path to the Android SDK>` (no `~`; Gradle does not expand it).

### 7.4 Bootstrapping the wrapper (no global Gradle installed)
1. Download `gradle-9.9.4-bin.zip` into a scratch directory **outside the repo**.
2. Verify its SHA-256 against https://gradle.org/release-checksums/.
3. Unzip, then run `<dist>/bin/gradle wrapper --gradle-version 9.9.4 --distribution-type bin` from the repo root.
4. Commit `gradlew`, `gradlew.bat` and `gradle/wrapper/*`.
5. Run `./gradlew --version` and confirm JVM 21.

---

## 8. Package and file tree (MVP)
```
PersonalAgent/
  .github/workflows/ci.yml   .github/pull_request_template.md
  .editorconfig  .gitignore  README.md  CHANGELOG.md  CLAUDE.md (agent notes: commands, conventions, DoD)
  docs/PLAN.md  docs/DECISIONS.md  docs/PROVIDERS.md  docs/screenshots/
  scripts/check-secrets.sh   tools/fake-llm-server/server.py (dev-only SSE fixture server)
  gradle/libs.versions.toml  gradle/wrapper/...  settings.gradle.kts  build.gradle.kts  gradle.properties
  app/build.gradle.kts  app/proguard-rules.pro  app/schemas/
  app/src/main/AndroidManifest.xml
  app/src/main/assets/{presets/providers.json, catalog/models.json, licenses/}
  app/src/main/res/{font/, drawable/ic_*.xml, values/strings.xml, values/themes.xml, xml/network_security_config.xml, xml/data_extraction_rules.xml, xml/shortcuts.xml}
  app/src/main/kotlin/io/github/mirageyep/personalagent/
    App.kt  MainActivity.kt
    navigation/  NavKeys.kt  AppNavDisplay.kt  TopLevelNavigator.kt  DeepLinkParser.kt
    core/common/  Clock.kt  IdGenerator.kt  Dispatchers.kt  Redactor.kt  ApplicationScope.kt
    core/designsystem/theme/  Color.kt  Type.kt  Shape.kt  Spacing.kt  Motion.kt  Theme.kt
    core/designsystem/component/  ModelChip.kt  PersonaChip.kt  PaTopBar.kt  SectionHeader.kt  ListRow.kt
                                  EmptyState.kt  ConfirmDialog.kt  BreathingIndicator.kt  StatusPill.kt  SecureScreen.kt
    core/ui/  markdown/MarkdownMessage.kt  CodeBlock.kt  ImageViewer.kt  LanPermission.kt
    core/security/  SecretStore.kt  TinkSecretStore.kt
    domain/model/  Provider.kt  ModelConfig.kt  Conversation.kt  Message.kt  Memory.kt  Persona.kt  UserProfile.kt  Settings.kt
    domain/llm/  ApiFormat.kt  ChatRequest.kt  StreamEvent.kt  TokenUsage.kt  LlmError.kt  ChatAdapter.kt  LlmGateway.kt  ConnectionTestResult.kt
    domain/repository/  ProviderRepository.kt  ModelRepository.kt  ConversationRepository.kt  MemoryRepository.kt
                        PersonaRepository.kt  SettingsRepository.kt  ProfileRepository.kt  UsageRepository.kt
    domain/chat/  GenerationCoordinator.kt  PromptBuilder.kt  ContextWindowPlanner.kt  ThreadPath.kt  TargetResolver.kt  CostCalculator.kt
    domain/memory/  MemoryRanker.kt  Tokenizer.kt  MemoryOpsParser.kt  MemoryApplier.kt  SensitiveContentFilter.kt
    domain/usecase/  SendMessage.kt  Regenerate.kt  EditAndResend.kt  SwitchModel.kt  GenerateTitle.kt  ExtractMemories.kt
                     TestProvider.kt  FetchModels.kt  ImportProviders.kt  ExportProviders.kt  BackupData.kt
    data/db/  AppDatabase.kt  Converters.kt  entity/*.kt  dao/*.kt
    data/datastore/  SettingsDataStore.kt  ProfileDataStore.kt  SecretsDataStore.kt
    data/llm/  LlmGatewayImpl.kt  HttpClientFactory.kt  UrlPolicy.kt  ErrorMapper.kt  RetryPolicy.kt
               sse/SseParser.kt  anthropic/{AnthropicAdapter.kt, AnthropicDtos.kt}  openai/{OpenAiChatAdapter.kt, OpenAiDtos.kt}
               catalog/{PresetCatalog.kt, ModelCatalog.kt}
    data/repository/*Impl.kt   data/transfer/{TransferCodec.kt, BackupCodec.kt}   data/media/ImageProcessor.kt
    data/work/  MemoryExtractionWorker.kt  TitleWorker.kt  WorkScheduler.kt
    di/  AppModule.kt  DatabaseModule.kt  NetworkModule.kt  DataStoreModule.kt  RepositoryModule.kt  LlmModule.kt
    feature/onboarding/  feature/home/  feature/chat/{ChatRoute.kt, ChatScreen.kt, ChatViewModel.kt, components/}
    feature/threads/  feature/models/{ProvidersScreen, ProviderEditor, ModelPicker, ModelEditor, ModelSwitcherSheet, ImportProviders}
    feature/memory/  feature/personas/  feature/settings/
  app/src/test/kotlin/...  (mirrors main; fixtures in app/src/test/resources/llm/<provider>/*.sse|*.json)
  app/src/test/screenshots/  (Roborazzi goldens)
```

---

## 9. Phased roadmap
**Definition of Done (every phase):**
- `./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug` is green locally and in CI.
- New logic has tests.
- Changed UI has updated Roborazzi goldens, and the agent has looked at the PNGs.
- Docs and `CHANGELOG.md` are updated.
- No secrets committed.
- Merged as one PR per phase (or per sub-milestone).

**Phase 0: Bootstrap and CI**
- Work: git init (branch `main`); `.gitignore`; wrapper; version catalog; build files; `App` (`@HiltAndroidApp`); `MainActivity` (`@AndroidEntryPoint`, `enableEdgeToEdge`, placeholder screen); spotless and `.editorconfig` (`ktlint_code_style=android_studio`, `max_line_length=120`, `ktlint_function_naming_ignore_when_annotated_with=Composable`); `robolectric.properties`; `ArchitectureTest`; CI workflow; `scripts/check-secrets.sh`; README; `LICENSE` (Apache-2.0); `CLAUDE.md`; push to remote.
- Tests: JVM smoke test; Robolectric Compose test (placeholder text shown); SDK 37 smoke test.
- Acceptance: CI green on GitHub; `buildEnvironment` shows KGP 2.4.21; the debug APK launches on the API 36 emulator.

**Phase 1: Design system and app shell**
- Work: theme tokens; fonts; icons; core components; Navigation 3 shell with `NavigationSuiteScaffold` (Today/Threads/Memory) and Settings; placeholder screens; splash; a debug-only component gallery; Roborazzi setup.
- Tests:
  - `ColorContrastTest`;
  - `TopLevelNavigatorTest` (tab switching; Back goes to Today, then exits);
  - Roborazzi goldens: Today placeholder light/dark, component gallery, fontScale 2.0.
- Acceptance: goldens committed and reviewed; navigation tests pass.

**Phase 2: Persistence and security foundation**
- Work: Room v1 (all MVP tables), DAOs, converters, schema JSON committed; DataStores; `TinkSecretStore` behind a `KeysetProvider` interface, so tests can inject a plain in-memory `KeysetHandle` (Robolectric has no AndroidKeyStore); repositories; preset catalog plus `models.json` snapshot loader; seeding of built-in personas; `ThreadPath`.
- Tests: DAO tests under Robolectric (CRUD, cascades, unique constraints, search `LIKE` escaping); `ThreadPathTest` (variants, deletion); SettingsRepository and ProfileRepository; SecretStore round-trip and tamper detection; `PresetCatalogTest`.
- Acceptance: schema v1 committed; all green.

**Phase 3: LLM core (no UI)**
- Work: domain LLM types; `SseParser`; `HttpClientFactory` (Ktor + OkHttp, timeouts, redacting logger in debug); `UrlPolicy` and LAN detection; `ErrorMapper`; `RetryPolicy`; `AnthropicAdapter`; `OpenAiChatAdapter` with dialects; `LlmGatewayImpl` (stream, complete, listModels, testConnection); `CostCalculator`.
  - Hand-written fixtures (from the docs; fake keys only) for: Anthropic text, thinking, tool_use, error/overloaded; OpenAI text with usage; DeepSeek `reasoning_content`; OpenRouter reasoning with cost; `/models` responses.
- Tests:
  - SSE edge cases.
  - Request-body golden JSON per adapter and dialect, including: no `temperature` with anthropic-version 2026-10-21; `developer` role; `max_completion_tokens`; `stream_options` toggle; image mapping; the replay rule.
  - Event mapping; cumulative usage; finish reasons; in-band errors; unknown events ignored.
  - Error matrix (401/403/404/413/429 with Retry-After/402/500/503/529, IOException types).
  - Retry only before first content; cancellation closes the call (MockEngine with a suspended body).
  - `UrlPolicy` matrix; cost math; models parsing (Anthropic capabilities; OpenRouter per-token to per-MTok).
  - Optional live tests gated by `Assume.assumeTrue(System.getenv("PA_LIVE_ANTHROPIC_KEY") != null)`, never run in CI.
- Acceptance: all fixtures pass; `domain` stays free of Android imports (ArchitectureTest).

**Phase 4: Providers and models UI (headline)**
- Work: Providers screen; Add-preset sheet; Provider editor with Advanced section; LAN permission flow; `FLAG_SECURE`; test-connection UI; model picker (fetch and merge); model editor; global default "Use"; favorites; move up/down; `ModelSwitcherSheet`; export/import through SAF and share; deep-link intake plus the confirmation screen.
- Tests:
  - Editor ViewModel validation: URL; HTTPS policy; key required unless auth NONE; header token syntax; key saved to and removed from SecretStore.
  - Fetch-merge rules; `TransferCodec` round-trip with gzip/base64url, the 64 KB cap, version reject, and keys stripped.
  - `DeepLinkParser`.
  - Compose tests: masked key shows the last 4 characters; validation errors; test result row states.
  - Roborazzi: providers list, editor, switcher sheet.
- Acceptance: with a fake gateway, a user can add, test, fetch, set the default and switch. An export then import round-trip equals the original minus keys.

**Phase 5: Chat MVP**
- Work: `GenerationCoordinator`; `TargetResolver`; `PromptBuilder` (persona, profile, time; no memories yet); `ContextWindowPlanner` (estimate `ceil(chars/3.5)+4` per message, 1,600 per image; budget = context − maxOutput − 10%); Chat screen and components; Today composer; title generation; recovery of interrupted streams; usage persistence.
- Tests:
  - Coordinator with a fake gateway: happy path, throttled writes, cancel, error, retry, one-generation-per-thread lock, `INTERRUPTED` marking.
  - Golden prompt; planner drops the oldest messages.
  - `ChatViewModel` with Turbine (idle → streaming → complete; override switch).
  - Compose: send disabled when empty; Stop visible while streaming; error card actions.
  - Roborazzi of a chat with Markdown, code and thinking, light and dark.
- Acceptance: on the emulator, against `tools/fake-llm-server` (`http://10.0.2.2:8787/v1`) or a real key, streaming is smooth, Stop works, and killing the process mid-stream yields "Interrupted" with Retry.

**Phase 6: Threads, variants, attachments**
- Work: Threads screen (grouping, search with snippets, pin, rename, archive, delete, swipe); regenerate and edit producing variants with the switcher; delete message; copy and share; message details sheet; image attachments (photo picker, `ImageProcessor`, vision gating, thumbnails, viewer).
- Tests: variant navigation; search DAO; `ImageProcessor` (bounds, EXIF removed) under Robolectric; MockEngine shows the image as base64 in the request; Compose and Roborazzi.
- Acceptance: regenerate and edit branch correctly; search finds message text.

**Phase 7: Memory v1 and personas**
- Work: Profile; `MemoryExtractionWorker`; ops parser and applier (review modes, undo via `memory_events`); `SensitiveContentFilter`; `MemoryRanker` and injection; "Remembered" and "Used N memories" UI; Memory screens and inbox; incognito; pause learning; utility model setting; Personas list and editor; persona per thread.
- Tests: parser robustness; applier semantics and idempotency; filter (keys, Luhn, IBAN, passwords); ranker determinism, budget, CJK bigrams; worker via `TestListenableWorkerBuilder` with a fake gateway; prompt golden including memories; incognito does neither extraction nor injection; Compose and Roborazzi.
- Acceptance: a fake conversation produces memories. The next request's system prompt contains them, which the fake gateway captures and asserts.

**Phase 8: Onboarding, settings, portability, polish → v0.1.0**
- Work: onboarding (3 steps); all Settings sections; full backup export/import; delete all; launcher shortcuts (New thread, Switch model); share-to-app intake (text and image → new thread); accessibility pass; R8 release build sanity (`assembleRelease` signed with the debug key locally only); emulator screenshots into `docs/screenshots/`; README; tag `v0.1.0`.
- Tests: `BackupCodec` round-trip and version checks with keys excluded; onboarding ViewModel; content-description coverage test (all icon buttons labelled); fontScale 2.0 goldens.
- Acceptance: a fresh install reaches a first streamed reply in under 2 minutes; CI green; tag pushed.

**Post-MVP:**
- **Phase 9, provider power features:** OpenAI Responses adapter (becomes the OpenAI preset default); Gemini Interactions adapter; Anthropic prompt caching (`cache_control` on system and the latest turns); models.dev refresh (6.9 MB `api.json` parsed as a stream; **VERIFY** license); usage dashboard; QR export/import; Quick Settings tile for the active model; "Modes" (saved persona + model + effort); "ping all providers"; CC Switch link import.
- **Phase 10, agent tools:** see Section 2.6.
- **Phase 11, companion and proactivity:** see Section 2.7, plus memory consolidation, embeddings retrieval (provider embeddings or on-device) and Life map.
- **Phase 12, platform polish:** list-detail on large screens (`adaptive-navigation3`), Glance widgets, voice input/TTS, biometric app lock, passphrase-encrypted backups, FTS4 search, Room 3 migration, localization, baseline profiles. (Localization beyond en/zh-CN only; those two ship in the MVP per D1.)
- **Phase 13 (needs a decision):** sync, via user-provided WebDAV/S3 (as CC Switch does) or a self-hosted backend.

### 9.1 CI workflow (`.github/workflows/ci.yml`)
```yaml
name: CI
on:
  push: { branches: [main] }
  pull_request:
  workflow_dispatch:
permissions: { contents: read }
concurrency: { group: ci-${{ github.ref }}, cancel-in-progress: true }
jobs:
  build:
    runs-on: ubuntu-latest
    timeout-minutes: 45
    steps:
      - uses: actions/checkout@v7
      - uses: actions/setup-java@v6
        with: { distribution: temurin, java-version: '21' }
      - uses: android-actions/setup-android@v4
        with: { packages: 'platforms;android-37.0 build-tools;36.0.0 platform-tools' }   # VERIFY input name
      - uses: gradle/actions/setup-gradle@v6
      - name: Secret scan
        run: ./scripts/check-secrets.sh
      - name: Format and lint
        run: ./gradlew spotlessCheck lintDebug --stacktrace
      - name: Unit, Robolectric, screenshot tests
        run: ./gradlew testDebugUnitTest verifyRoborazziDebug --stacktrace   # add verifyRoborazziDebug from Phase 1
      - name: Assemble
        run: ./gradlew assembleDebug --stacktrace
      - if: always()
        uses: actions/upload-artifact@v7
        with:
          name: reports
          path: |
            app/build/reports/
            app/build/test-results/
            app/build/outputs/roborazzi/
          retention-days: 7
```
- `scripts/check-secrets.sh` greps tracked files (`git ls-files`) for `sk-ant-[A-Za-z0-9_-]{20,}`, `sk-proj-[A-Za-z0-9_-]{20,}`, `sk-or-v1-[0-9a-f]{40,}`, `AIza[0-9A-Za-z_-]{35}` and `-----BEGIN (RSA|EC|PRIVATE)`, allowing fixtures that use `sk-test-`. It exits 1 on any hit.
- Goldens are recorded on the Linux dev machine. Use a small `changeThreshold` if anti-aliasing differs between machines.

---

## 10. Git workflow
- **Setup:** `git init -b main`, `git remote add origin git@github.com:MirageYep/PersonalAgent.git`. The first push is Phase 0.
- **Branches:** trunk-based. `main` is always green and protected once CI exists (require the CI check). Short-lived branches: `phase/<n>-<slug>`, `feat/<slug>`, `fix/<slug>`, `chore/<slug>`. One PR per phase or milestone, squash-merged, with a PR template covering summary, screenshots, tests and checklist. Tags `v0.1.0`, and so on.
- **Commits:** Conventional Commits with scopes `build, ci, llm, chat, providers, memory, personas, threads, ui, db, security, docs, test`. Example: `feat(llm): map anthropic signature_delta to thinking replay`. Use the co-author or attribution trailer the agent environment requires.
- **`.gitignore`:** `.gradle/`, `build/`, `**/build/`, `.kotlin/`, `local.properties`, `.idea/`, `*.iml`, `.DS_Store`, `captures/`, `.cxx/`, `.externalNativeBuild/`, `*.apk`, `*.aab`, `*.jks`, `*.keystore`, `keystore.properties`, `secrets.properties`, `.env*`, `*.hprof`, `/tools/fake-llm-server/__pycache__/`. **Do commit:** `gradle/wrapper/gradle-wrapper.jar`, `app/schemas/`, `app/src/test/screenshots/`.
- **Secrets policy:**
  - No real keys anywhere in the repo, fixtures, screenshots or logs. Tests use `sk-test-…`.
  - Live tests read keys from environment variables only.
  - Release signing material lives outside the repo; later, in GitHub Actions secrets.
  - The secret scan runs in CI. If a key is ever committed, rotate it immediately; history rewriting is secondary.

---

## 11. Risks, open questions, and defaults to confirm

### 11.1 Risks and mitigations
1. **Version newness (AGP 9.5 built-in Kotlin, KGP alignment, compileSdk naming `android-37.0`, Gradle 9.9.4 with AGP 9.5).** Phase 0 has explicit verification steps and fallbacks (Sections 7.1 and 7.3). Write every deviation into `docs/DECISIONS.md`.
2. **Provider API churn.** Examples: Anthropic `2026-10-21` removed `temperature`; GPT-6 tools need Responses; Gemini moved to Interactions. Mitigations: data-driven presets, a per-provider `anthropicVersion`, tolerant parsers that ignore unknown fields and events, fixture tests, optional live tests, and the Advanced "extra body".
3. **Streaming lost when the app is backgrounded or killed.** Throttled persistence plus `INTERRUPTED` recovery. Post-MVP: a user-initiated transfer job or foreground service.
4. **Android 17 LAN blocking shows up as timeouts.** Explicit permission flow plus an error hint. The installed emulator is API 36 and cannot exercise this. Test the decision logic in unit tests, and install an API 37 system image (find it with `sdkmanager --list | grep android-37`) for manual verification.
5. **Keystore invalidation loses keys.** Detected and shown as "re-enter key". Keys are never backed up by design.
6. **Markdown re-render cost on long streams.** Throttling plus a plain-text fallback above 8k characters.
7. **Hidden spend from background utility calls.** Cheapest default utility model, `usage_events`, monthly utility cost shown in Settings, and the ability to pause learning.
8. **Memory quality, privacy and prompt injection.** Visible and editable memories, the review mode, a sensitive filter, explicit "may be outdated" framing, and incognito. Post-MVP tools treat fetched content as untrusted and require approvals.
9. **The agent's habits from older APIs** (Room/Navigation 2, kotlinOptions, kapt). This plan pins exact APIs. When a symbol is unknown, fetch the official docs.
10. **Screenshot flakiness.** Bundled fonts, Linux-recorded goldens and a threshold.

### 11.2 Defaults chosen; please confirm or change
1. ~~App name~~ **Decided:** "Cupcake"; package `io.github.mirageyep.personalagent` (D4).
2. minSdk 31; targetSdk 37 (which makes the LAN permission necessary; targeting 36 would avoid it on Android 17 for now).
3. **No backend**, the user's own keys, no telemetry, no cloud backup (`allowBackup=false`).
4. Memory review mode **Auto with visible chips and Undo** (vs Ask by default); memory budget 800 tokens.
5. Incognito threads are still saved locally but excluded from memory.
6. Gemini via its OpenAI-compatible endpoint in the MVP; native Interactions later.
7. Room 2.8.5 now, Room 3 later.
8. MVP attachments: images only (no PDFs or files).
9. Exports never include API keys (passphrase-encrypted export comes later).
10. Global cleartext allowed at the platform level, with in-app HTTPS enforcement except for LAN, CGNAT and Tailscale hosts.
11. ~~English UI only~~ → **Decided:** English + Simplified Chinese in the MVP (D1).
12. Built-in personas and the Companion tone; the brand palette, with dynamic color off by default.

### 11.3 Open questions for the user
- ~~Distribution~~ **Decided:** sideload via GitHub Releases, no Play services (D2).
- ~~Public or private repo, and which license?~~ **Decided:** public, Apache-2.0, sideload (D2).
- ~~Proactive or tools first?~~ **Decided:** tools first (D3).
- Will you need sync across devices (user-provided WebDAV/S3) at some point?
- Do you use self-signed HTTPS for local servers, which would require trusting user CAs?
- ~~Journal thread vs Today + threads?~~ **Decided:** Today + threads (D3).

---

## Appendix A: Command cheat sheet
- Build and check: `./gradlew spotlessApply`, `./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug`.
- Single test class: `./gradlew testDebugUnitTest --tests "*.SseParserTest"`.
- Screenshots: `./gradlew recordRoborazziDebug` (then open the PNGs in `app/src/test/screenshots/`), and `./gradlew verifyRoborazziDebug`.
- KGP check: `./gradlew buildEnvironment | grep kotlin-gradle-plugin`.
- Emulator (headless):
  - Check `/dev/kvm` first.
  - `~/Android/Sdk/cmdline-tools/latest/bin/avdmanager create avd -n pa36 -k "system-images;android-36;google_apis;x86_64" -d pixel_8`
  - `~/Android/Sdk/emulator/emulator -avd pa36 -no-window -no-audio -no-boot-anim -gpu swiftshader_indirect &`
  - `adb wait-for-device`, then poll `adb shell getprop sys.boot_completed` until it returns 1.
  - `./gradlew installDebug`
  - `adb shell am start -n io.github.mirageyep.personalagent.debug/io.github.mirageyep.personalagent.MainActivity`
  - `adb exec-out screencap -p > <scratch>/screen.png`
- Fake LLM server: `python3 tools/fake-llm-server/server.py --port 8787`. It serves `/v1/models` and SSE `/v1/chat/completions` from fixtures. On the emulator, set the base URL to `http://10.0.2.2:8787/v1`.

## Appendix B: Sources consulted (2026-12-13)
- Claude Duet: techcrunch.com/2026/10/22/claude-duet-app-is-anthropics-bet-on-agents; claude.com/product/claude-duet; androidcentral.com (Claude Duet article).
- Dot: freethink.com/robots-ai/ai-companion; alternativeto listing (shutdown Oct 2025).
- OpenAI dots: openai.com/index/introducing-dots.
- CC Switch: github.com/farion1231/cc-switch (README).
- Android build: developer.android.com/build/releases/gradle-plugin (AGP 9.5), agp-9-0-0-release-notes, agp-9-6-0-release-notes, migrate-to-built-in-kotlin.
- Kotlin: github.com/JetBrains/kotlin/releases.
- Google Maven metadata (Compose BOM 2026.12.00 → Compose 1.13.1 / M3 1.5.0, and the other androidx artifacts); Maven Central metadata (Ktor, OkHttp, Hilt, KSP, Tink, Robolectric, Coil, Markdown renderer).
- Room and Room 3 release notes; Navigation 3 release notes and get-started guide.
- Android 17 behavior changes; local network permission documentation.
- Anthropic docs: streaming, API versioning, models overview, effort, list models.
- OpenAI docs: models, responses-vs-chat-completions, changelog.
- Gemini docs: aistudio.google.com/docs/models; text-generation and streaming (Interactions API); OpenAI compatibility.
- api-docs.deepseek.com; docs.ollama.com (OpenAI compatibility); openrouter.ai/api/v1/models; models.dev/api.json.
- Releases: tink-java, dagger, ksp, kotlinx.serialization, robolectric, ktor; GitHub API for the latest action versions.
- Not fetchable during research, so treated as assumptions to verify: OpenRouter usage-accounting documentation; Fast Company's Dot coverage; ai.google.dev pages (used through their `.md.txt` versions instead).

### Critical files for implementation
- gradle/libs.versions.toml
- app/build.gradle.kts
- app/src/main/kotlin/io/github/mirageyep/personalagent/domain/llm/ChatAdapter.kt (plus ChatRequest.kt, StreamEvent.kt)
- app/src/main/kotlin/io/github/mirageyep/personalagent/domain/chat/GenerationCoordinator.kt
- app/src/main/assets/presets/providers.json
