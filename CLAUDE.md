# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

# Cupcake (PersonalAgent): agent notes

Android personal AI agent app. The source of truth for scope, architecture and roadmap is `docs/PLAN.md`; confirmed
user decisions are in its Section 0.1 (D1–D13) and override the rest. Record any deviation in `docs/DECISIONS.md`.
Release notes go in `CHANGELOG.md`; the PR template asks for it, for goldens of UI changes and for the full check.

## Architecture at a glance
Sources are under `app/src/main/kotlin/io/github/mirageyep/personalagent/` (tests mirror it in `app/src/test`).
- Sending a message: `feature/chat` calls `domain/chat/GenerationCoordinator` (PLAN §3.4), which resolves the target
  (`TargetResolver`: thread override, then persona, then default), builds the prompt (`PromptBuilder`,
  `ContextWindowPlanner`), streams through `domain/llm/LlmGateway`, runs the tool loop and writes to Room.
- `data/llm/LlmGatewayImpl` picks a `ChatAdapter` by `Provider.apiFormat` (`ApiFormat`: Anthropic Messages, OpenAI Chat
  Completions, OpenAI Responses and Gemini Interactions), applies `UrlPolicy`, retries
  and error mapping (`ErrorMapper` → `LlmError`); streams go through our own `data/llm/sse/SseParser`. HTTP is Ktor
  with the OkHttp engine, no ContentNegotiation (explicit `Json.encodeToString`).
- Providers are data-driven: presets in `assets/presets/providers.json`, model metadata in `assets/catalog/models.json`.
- Navigation 3: keys in `navigation/NavKeys.kt`, shell in `CupcakeApp`/`HomeHost`. Hilt modules are in `di/`.
- Background work: WorkManager with `HiltWorkerFactory` (`data/work`); chat streaming never runs in WorkManager. When
  the user leaves during a reply, `data/background` keeps it going with a foreground service (DEC-023).

## Commands
- Full check (Definition of Done): `./gradlew spotlessCheck lintDebug testDebugUnitTest assembleDebug`
- Auto-format: `./gradlew spotlessApply`
- One test class: `./gradlew testDebugUnitTest --tests "*.ArchitectureTest"` (one method: `"*.ArchitectureTest.methodName"`)
- CI (`.github/workflows/ci.yml`) runs the secret scan, `spotlessCheck lintDebug`, `testDebugUnitTest
  verifyRoborazziDebug`, then `assembleDebug`; reports are uploaded as the `reports` artifact.
- Screenshots: `./gradlew recordRoborazziDebug` (then look at `app/src/test/screenshots/*.png`),
  `./gradlew verifyRoborazziDebug` (also runs in CI)
- Minified release for local tries: `./gradlew assembleRelease -PlocalRelease` (debug key; never publish it)
- After changing dependencies: `./scripts/update-licenses.py`
- Secret scan: `./scripts/check-secrets.sh`
- Optional live API test (never in CI): `PA_LIVE_ANTHROPIC_KEY=... ./gradlew testDebugUnitTest --tests "*AnthropicLiveTest"`
- SDK descriptor workaround (if lint can't parse the SDK): `./scripts/fix-sdk-platform-xml.sh`
- Fake LLM for manual tests: `python3 tools/fake-llm-server/server.py` (emulator base URL `http://10.0.2.2:8787/v1`)
- Emulator: reuse the existing `api36` AVD (disk is tight; do not create new AVDs):
  `emulator -avd api36 -no-window -no-audio -no-boot-anim -no-snapshot -gpu swiftshader_indirect -partition-size 4096`.
  Run `./gradlew --stop` first and build nothing while it runs (it freezes). Change the time zone with
  `adb shell cmd alarm set-timezone <Olson id>` (`cmd time_zone_detector` is refused on API 36), and the time with
  `adb shell settings put global auto_time 0`, then `adb shell cmd alarm set-time <ms>`. A jump of months freezes it:
  start it with `-qemu -rtc base=<UTC>` instead. After `adb reboot`, connect Wi-Fi again (see below).

## Conventions
- Single `:app` module; packages `core/ domain/ data/ feature/ di/ navigation/`. `domain` is pure Kotlin.
  `ArchitectureTest` enforces the layering.
- KSP only (no kapt). AGP 9 built-in Kotlin: do not apply `org.jetbrains.kotlin.android`.
- Every user-facing string goes in both `values/strings.xml` and `values-zh-rCN/strings.xml` (parity test enforced).
  The brand name "Cupcake" is `translatable="false"`.
- No Google Play services dependencies (sideloaded, public repo).
- **Nothing casts a shadow** (DEC-044). What lies over a page (menus, the composer, the jump button) is `colorScheme.paper`
  with a `hairline()`, a short message (`PaSnackbarHost`, never `SnackbarHost`) is inverse, and a page that slides over
  another has a `slidingEdge`. A mark or a press highlight has round corners (`Modifier.marked`, `clip`). Goldens do not
  show elevation, so look at the emulator.
- UI: use `CupcakeTheme` tokens (`MaterialTheme.colorScheme/typography/shapes`, `Spacing`, `Durations`), components in
  `core/designsystem/component`, icons as `res/drawable/ic_<name>.xml` (Material Symbols Rounded, tint stripped).
  Screens are `XRoute` (state) + stateless `XScreen(state, callbacks)`; add Roborazzi goldens for new screens.
- Times on screen and in notifications come from `core/ui/Formats.kt` (`clockTime`, `weekdayTime`, `dateTime`), which
  follow Android's choice of 12 or 24 hours. Never format one with `java.time` alone.
- Pages: `PageColumn` for scrolling content and `PageList` for long lists (both scroll behind the navigation bar),
  `RowGroup` with `ListRow`/`SwitchRow`/`ChoiceRow` for settings, `SearchField`, `CupcakeSheet` (close it with its
  `close`), `ActionMenu` for actions only (a setting is a `ChoiceRow`).
- No navigation bar (DEC-041): Home lives in `HomeHost` between two full-screen neighbors (`SidePageState`), the chats
  (swipe toward the end, ☰) and the tasks (reminders and tool chats; swipe toward the start). Settings opens from the icon
  right of Archive on the chats page, Notes (`NotesKey`) and Memory (`MemoryKey`) from Home's top bar and from the panel of
  the composer. Home, chats and tasks goldens are recorded inside `HomeHost`. Transitions are in `theme/Slides.kt`.
- No page has an arrow (DEC-044): Android's back gesture closes it. `PaTopBar` has a `start` only for ☰. What has to happen
  before a page closes, such as the question about unsaved changes, is a `BackHandler`.
- A chat opens in Home's place: `openChat` → `TopLevelNavigator.showChat` (`ChatKey.inHome`), shown by `HomeScene` and
  closed by `HomeHost`'s own `BackHandler`. Only what is opened from another page, such as a memory's source, is a page of
  its own. A chat has no menu: what manages it as a whole (Rename, Pin, Archive, Export, Delete) belongs in
  `ThreadDetailsSheet` (long press), what changes how it goes on in the composer.
- What scrolls sideways inside a page of Home uses `Modifier.sidewaysScroll`: what fits must not take the swipe. Android's
  back gesture begins as a swipe too and then cancels the touch, which Compose shows as a consumed up: such a drag has to
  end where it began (`swipeToNeighbor`).
- What scrolls because the layout changed compares values (`stayAtEnd`) and never waits for a new `layoutInfo`: that is a new
  object after every pass, and a list without room for its end then scrolls without a pause and hangs the app. Look at new
  screens with the phone on its side and the keyboard open, too.
- Home is never closed, so its saved state and view models outlive everything. After "Delete everything" `CupcakeApp`
  gives it a new content key (`home`); what lives above it, such as `ThreadsViewModel`, needs a `reset()` there.
- Thinking levels are per model (`ModelCapabilities.reasoningEfforts`), edited at the top of the model's page
  (`ModelEditorKey`, `ModelDraft`) and in the provider's form (`ModelsSection`), there also as code (`ModelsCode`, strict
  JSON; DEC-042). The form never deletes a saved model. `ReasoningEffort` is a value class holding the exact value sent to
  the API: `of` takes what was typed as it is, `stored` and `ofStored` are for anything that is stored or exported (older
  versions stored enum names in capitals).
  `TargetSelection.pickEffort` takes the first of thread, persona, Settings and the model's own default that the model
  `accepts`. The composer's pill names what is sent (`defaultEffort` when nothing is chosen), and "Default" only when
  nothing is. It gives the level a capital first letter ("Haiku 5.5 Max"); the sheet and Settings show the exact value.
  Wherever a level is chosen, offer `List<ModelChoice>.levelsFor`, not only `COMMON`.
- Composer (DEC-044): Home and the chats use `feature/composer/MessageComposer`, which puts the pill, `ModelSheetContent` and
  `PlusPanel` into the design system's `Composer`. `ComposerPanelState.turn` alone drives the plus and the panel, so they
  are always equally far. The composer keeps clear of the keyboard and the navigation bar by itself and has to stand at
  the lower edge of the window: no `imePadding` around it. Switches in the panel leave it open, what leads elsewhere closes
  it. A short note right above it is a `ComposerNote`. In a low window (`lowWindow()`, a phone on its side) the page's bar
  goes while somebody writes (`topBarMakesRoom`).
- Pictures: `RecentPhotos` (`data/media`) reads the newest ones and only after the user allowed it in the panel. A list
  with keys keeps its first item where it is, so with a newer picture the row gets a new state (`key`). Its order is one
  SQL string, because Android applies a direction only to the last of several sort columns. A picture that may be
  unreadable is a `Picture`. Tests use `FakeRecentPhotos`. Popup and sheet goldens use `captureScreenRoboImage`.
- Respect `LocalReduceMotion` for any looping animation.
- Persistence: Room schema JSON in `app/schemas` is committed; once a version ships, every entity change needs a
  migration (`data/db/Migrations.kt`) and a test (`MigrationTest` builds old databases from those files). `LIKE`
  queries use raw strings with `ESCAPE '\'` and `likeContains()`. Secrets only via `SecretStore` (never Room, logs or
  exports). Robolectric data tests use `@Config(application = Application::class)`.
- LLM: adapters in `data/llm/<format>/` build bodies with pure `buildBody()` functions covered by JSON goldens in
  `app/src/test/resources/llm/golden/` (a missing golden is written and the test fails, so review it). Stream
  fixtures are hand-written from the docs. Respect the replay rule (`ProviderReplay.matches`).
- Compose tests: `androidx.compose.ui.test.junit4.v2.createComposeRule`; Robolectric default SDK 36.
  Screens that use `hiltViewModel()` (and `CupcakeApp`) run as `@HiltAndroidTest` with
  `@Config(application = HiltTestApplication::class)` and `createAndroidComposeRule<HiltTestActivity>()`;
  `testing/TestModules.kt` swaps in an in-memory DB, temp DataStores, `FakeSecretStore` and `FakeLlmGateway`.
- ViewModels with arguments use Hilt assisted injection (`@HiltViewModel(assistedFactory = …)`), with stateless
  screens taking plain lambdas. A model ref is the `ModelConfig` row id.
- `ksp.incremental=false` is deliberate (DEC-008). If KSP still reports "Number of loaded files in snapshots differs",
  run `./gradlew clean`.
- Chat: `GenerationCoordinator` owns every generation (app scope, one per thread); UI state is Room plus its `live`
  overlay. Keep the system prompt stable within a thread; per-turn data goes into the user turn.
- Memory: `ChatMemory` picks what a chat is sent, `MemoryExtractor` learns (run by `MemoryExtractionWorker`),
  `MemoryManager` makes every change and logs it. Everything stored or sent for extraction passes
  `SensitiveContentFilter`. `testing/ChatWorld` wires chat and memory on in-memory storage for tests.
- Tools: framework in `domain/tools` (pure Kotlin), Termux bridge in `data/termux` (RUN_COMMAND intent). Every file tool
  is an op of `src/main/resources/termux/cupcake.sh`, which `TermuxScriptTest` runs with real bash; confinement to the
  workspace happens there. Tests use `FakeShellRunner` (`testing/ShellRunners.kt`). Tools never touch `SecretStore`
  (`ArchitectureTest`). One reply is one message whose parts hold every step's calls and results; every call gets
  exactly one result (`ToolTranscript`). Keep the `<workspace>` block and the tool list stable within a thread.
- Everyday tools (`domain/tools/everyday`) run in every chat with a Tools model unless `AppSettings.everydayTools` is
  off; incognito drops notes and `remember`. `ToolBox` wraps the coding and everyday executors, `ToolCatalog` has each
  tool's kind and default policy, `ToolScope` is per request, and `ToolPolicies.gate()` adds ask reasons (web content,
  looks secret, new address) that override Allow and allow once only. `web_fetch` uses its own guarded client in
  `data/web` (never the LLM client): addresses are checked as written, on every DNS answer and at connect; it keeps no
  idle connections (API 36 cuts a background app's sockets).
- Web search (Anthropic `web_search_20250305`): server parts and cited TEXT parts keep their raw blocks, replayed only
  to the same Anthropic model with search offered; any other request gets `ServerToolText`. Open server calls are
  dropped from history, `PAUSED` resumes up to 5 times, Anthropic gets only the current turn's thinking, and
  `Message.text()` joins adjacent TEXT parts directly.
- Alarms: an `AlarmHandler` per kind behind `AlarmScheduler` (`reminder`, `task`, `checkin`; bound in
  `AlarmHandlersModule`), rescheduled at app start, boot, update and time, zone or exact-alarm changes. `Notifier` has
  the channels `reminders`, `tasks`, `checkins` and `approvals`; ask for `POST_NOTIFICATIONS` only in context
  (`rememberNotificationPermissionRequest`); notifications open Cupcake through `AppIntents`. Each notification has a
  group of its own (`AndroidNotifier.builder`): without one Android 16 silences all but the first. The fake server also
  serves `/v1/messages` (Anthropic, search scripts and replay checks) and `/pages/*`.
- Things that come back (PLAN §9.5.2, DEC-029): `Recurrence` holds days and a time of the user's clock, stored as text
  that backups contain (`weekly 135 07:30`), so a form never changes. `RemindersManager` keeps a repeating reminder
  PENDING and moves `dueAt`.
- Scheduled tasks: only an alarm starts a run, because after a restart Android refuses the service that keeps the
  network. So `TaskManager.rescheduleAll` only sets alarms. A run is stored before it starts (`TaskRun`) and its alarm
  is a lease, so no date runs twice. `TaskRunner` sends nothing before `BackgroundWork.keep` has the network. `RunLimits`
  makes a reply unattended: `Unattended` decides which tools it gets, a call that would ask is `NOT_RUN`, nothing waits
  for an approval. A run with `WeekDigest`'s file has no web. In backups `UsagePurpose.TASK` is written as `CHAT` with
  `"kind":"TASK"`, because older versions stop at an unknown purpose; a later purpose must do the same.
- Rows that point to a persona or a model (chats, personas, modes, tasks) are saved with the DAO's `save` (`TargetDao`),
  which puts null for one that is gone; a plain upsert would break the foreign key and close the app.
- Messages of tasks (PLAN §9.5.3, DEC-030): `messages.task_id` says that a task sent a prompt. Never tell it by the place
  in the chat: a run can write in the journal (`GenerationCoordinator.sendTask`), where it gets only its own prompt.
- Journal: `AppSettings.journalId` names the chat, and `Journal` opens it. `prepare()` works with the whole visible path and
  with the part that is sent; only the second is cut by the summary (`SummaryCut`). Only the coordinator folds and saves a
  summary, and it goes before the first user turn, never into the system prompt. Memories are learned after a pause.
- Memory in order (PLAN §9.5.4, DEC-031): only `MemoryManager` merges memories and undoes it. An ACTIVE memory with a
  `supersededById` has a proposal waiting. `MemoryEvent.runId` ties the changes of one run together; what was taken back
  is not proposed again. Rules and what the user wrote, edited or pinned change only through a review. `maySend` decides
  what may leave the phone for `MemoryTidier`, `MemoryVectors` and `LifeMapWriter`. Texts of models are checked with
  `JsonAnswer` and `Faithful`.
- Embeddings: `LlmGateway.embed` tries once. A vector counts only with the current `MeaningModel.space` and the hash of the
  memory's text. `MemoryVectors.meaning` returns null whenever words have to decide, after 1.5 s at the latest, and is asked
  only for a first question that has to choose. `EmbeddingWire.texts` writes the task into the text where a model wants it.
- The Life map (`LifeMap`, `LifeMapWriter`) is a view of the memories and never a source: no prompt, search or backup has
  it. `MemoryDao.delete` also deletes the sentences that cite the memory.
- My day (`domain/today`): `DayList` is pure and needs no model. `BriefWriter` sends only its lines, and
  `BriefWriter.isTrue` hides a text once a line it was made from is gone. A new kind of line must be in `DayList.holds`
  too. `dayText` is off after a restore. `Moments` reads only the dates it needs (`longestBetween`, `visibleOf`).
- `CheckIns` sends nothing: an intent brings the number of a question in `R.array.check_in_questions`, never its text.
  Quiet hours are `AppSettings.quietHours`. Only `AndroidNotifier` and `BackgroundReplies` know whether a screen shows.
- Emulator: after a cold boot Wi-Fi may be on but not connected; run
  `adb shell cmd wifi connect-network AndroidWifi open` before using `10.0.2.2`. `input swipe` waits for the app after
  every point, so a quick one right after a cold start stops short; that is not a bug in the app (DEC-025).
- Prompt caching (PLAN §9.4): the coordinator sets `ChatRequest.cache` for chat replies only
  (`PromptCacheSupport.spec`); `AnthropicCache.mark` places at most three marks (the system prompt, the previous
  question and the last user turn; 5 minutes on tool results) and never touches assistant blocks. Anything that changes
  the tools, the system prompt or an earlier message costs a cache miss. Costs use `CostCalculator.cost(…, rule)`;
  Anthropic-format providers use `CachePriceRule.ANTHROPIC`. A new `ProviderOptions` field must also be copied in
  `ProviderValidator.toProvider`, or saving resets it.
- Settings in a chat (PLAN §9.6.7, DEC-037): a new level or persona is said at the question where it begins, so the cache
  keeps what came before. `MidChat` decides which models take it: decide there for every new Claude or GPT-6 model.
  Settings belong to the answer. `ChatOpenings` remembers how a chat began, in memory only and without any text; what
  cannot be said begins anew, with the same bytes as ever. Copy an `LlmMessage`, never make a new one from its parts, or
  its `settings` are lost. In the fake server `settings` answers with what is in force (`--refuse-changes`).
- Usage (PLAN §9.4.22): every model call writes one `UsageEvent`, also when no token counts came (a stopped reply). No
  counts or no price means unknown, never $0 (`UsageAmount.unknown`). SQL adds up (`UsageDao.observeSums`), Kotlin
  prices the groups (`UsageSummary`, `CostCalculator.cost` on `TokenSums`). Recorded costs never change, estimates are
  never stored. Days are those of the profile's zone: `UsageDays` cuts a range into `UsageStretch`es of one UTC offset.
  `LongPromptPrice` (in `ModelPricing`) multiplies a whole request above its limit, and cache prices follow the input
  price. `ModelConfig.pricingUpdatedAt` marks a price saved from models.dev; editing the price clears it.
- Prices from models.dev: `data/catalog/ModelsDevClient` has its own HTTP client (`di/PricesModule`) and asks only after
  **Get prices**. `PriceHosts` knows a vendor by the exact host of the address; `PricePlan` knows a model by its exact
  id and never preselects a price the user may have typed. `ModelsDevParser` is pure; its fixtures in
  `app/src/test/resources/modelsdev` are cut down from real files. Tests get `FakePriceLists`. Optional live test, worth
  a run before each release: `PA_LIVE_MODELS_DEV=1 ./gradlew testDebugUnitTest --tests "*ModelsDevLiveTest"`.
- `ToolSupport.toolsNeedResponses` hides tools from every GPT-6 model on OpenAI's Chat Completions (they need
  Responses). The fake server simulates the cache (`--cache-seconds`, `--refuse-cache-control`).
- OpenAI Responses (`data/llm/openai/OpenAiResponsesAdapter`, PLAN §9.4.20) is stateless (`store: false`); the system
  prompt is the first `developer` input message, never `instructions`. `ResponsesInput` applies the replay rule: output
  items go back raw only to the same model with thinking replayed, otherwise the history is flat; a reasoning item goes
  only with its `encrypted_content` and its raw follower, and an item without its reasoning loses its id. OpenAI search
  parts: the call item holds the result (the result part has no replay); answers carry their own Markdown links, so
  `withCitations` skips linked addresses; the planner uses at most 128K tokens while it is offered
  (`WebSearchSupport.contextWindow`). OpenAI's API uses `CachePriceRule.OPENAI`. The gateway's `summaryRefused` drops
  reasoning summaries after a 400 about them. The fake server serves `/v1/responses` (`--refuse-reasoning-summary`).
  Optional live test: `PA_LIVE_OPENAI_KEY=... ./gradlew testDebugUnitTest --tests "*OpenAiLiveTest"`.
- Gemini Interactions (`data/llm/gemini`, PLAN §9.4.21) is stateless (`store: false`), like Responses, but Google wants
  every thought back: `replayThinking` is on in every Gemini chat, also without tools, and a thought needs no raw
  follower. No event carries a finished step, so `StreamState` builds it from `step.start` and the deltas and keeps
  unknown fields. After any 400 to a request with raw thoughts, the gateway resends it once with a flat history.
  Google's error codes are mapped first (`ErrorMapper.googleError`). Never send `google_search`: Google's terms do not
  allow storing and reusing results. `ProviderDraft.withFormat` moves the address, key header and preset when the format
  changes; a preset with `hidden` is kept for saved providers and not offered. Google's API uses `CachePriceRule.GEMINI`
  in either format. The fake server serves `/v1beta/interactions` and `/v1beta/models` (`--refuse-thoughts`). Optional
  live test: `PA_LIVE_GEMINI_KEY=... ./gradlew testDebugUnitTest --tests "*GeminiLiveTest"`.
- Modes (`ChatMode`, PLAN §9.4.23) set persona, model and level in one step. Null means the default, never "leave as it
  is". On Home a mode lives only in `TodayViewModel.Choice`, in a chat it is one `ThreadActions.setTarget`; it changes
  no setting and its name is never sent. Its check mark is derived, not stored: `ModeCatalog` compares
  `TargetSelection.next` (what answers next, after every fallback) of the mode with that of the chat or of Home.
- Quick Settings tile (`data/tile`): an active tile, so Android asks for its look only when `ModelTile.watch`, which
  runs with the app's process, says that it changed. `ModelTileService` only draws and takes taps. `FavoriteModels`
  orders the favorites for the model bubble and the tile. A model picked on Home counts only while it is still the
  default.
- `ProvidersViewModel.testAll` never sends a prompt: `testConnection(provider, null)` only reads the model list, and a
  404 is `NO_MODEL_LIST`. The card's own Test does send one.
- Importing providers (PLAN §9.4.24): every imported text goes through `AppViewModel.receive`, which puts it into
  `ImportInbox` (memory only, read once); the page's `ImportKey` holds just a random id. A link can contain an API key,
  and a `NavKey` ends up in the saved state, so keys never go into one. `ImportReader` takes our own JSON and links and
  `ccswitch://` links (`CcSwitchLink`, `TomlStrings`). A key travels as `ImportedKey`, apart from the provider, and goes
  to `SecretStore` only after Import. No intent filter for `ccswitch`.
- QR codes: ZXing only in `core/qr`, CameraX only in `feature/providers` (`ArchitectureTest`). `QrCodes.read` reads
  camera pictures in three ways in turn, because ZXing misses some large codes in every identical picture. Emulator:
  `-camera-back imagefile:<png>` puts a picture before the camera; it shows only the left 56 % of a landscape picture
  and reads the file again only after the camera was closed.
- A text field whose text lives in a view model uses `rememberLinkedTextFieldState`; with `value`/`onValueChange` the
  text can come back late and undo fast typing (DEC-040). Limits belong in the field (`cutAt`, `keepOnly`), and a change
  is a function of the newest state (`(T) -> T`), never a copy of what the screen shows. `FastTypingTest` holds the echo
  back; add new editors there.
- Background replies: `BackgroundReplies` alone starts and ends `ReplyService`, while `GenerationCoordinator.working` is
  not empty and no screen shows. `GenerationCoordinator.finishedParts` decides what **Continue** goes on from; a step
  that broke off is dropped and written again.
- Output limit: `ContextWindowPlanner.maxOutputTokens` gives the model's own, at most a quarter of the window in use. A
  provider that refuses it gets the same request once with 16,000 (`LlmError.mayAcceptLessOutput`).
- Web guards: `KnownUrls` decides what `web_fetch` may open without asking. The model's own words never count, also when
  a tool repeats them, and only the answers of `ToolKind.READ` tools are looked at. `CommandRisks.readsWeb` makes a
  command such as `curl` count as web content.
- Regexes: Android's engine (ICU) rejects patterns the JVM accepts, such as an unescaped `}`, and unit tests do not catch
  it. Escape `{` and `}`.
- Text files sent with a message are `PartType.FILE` parts (`fileName`, contents in `text`); `Message.text()` excludes
  them. Memories are written in `UserProfile.language` (`MemoryExtractor.language`).
- Backups (`domain/backup`) store the domain classes as they are. Renaming or removing a serialized field breaks files
  people already have: `BackupTest` guards version 1. New settings and columns need a default value.
- App lock (PLAN §9.6.2, DEC-032): `AppLock` decides in `AppVisibility`'s listener when Cupcake comes back, by `LockRule` and
  `ElapsedTime`. In `CupcakeApp` everything that has to survive the lock stands above the `if (locked)`, first of all
  `rememberDecoratedNavEntries`; below it, locking clears the view models. While locked, no screen is composed, so the
  result of a picker is handled in a view model (`PendingText`, `rememberTextExport`), never in a composition's scope.
  New lock settings are `@Transient` and must be kept in `BackupManager.restore`.
- Notifications ask `AndroidNotifier.hidesDetails()` before they name anything.
- Masked fields (`SecureTextField`) never go into the saved state. A callback that a text field keeps, such as `onDone`,
  reads state when it runs: references to a local function compare as equal, so Compose may keep an old one.
- Encrypted backups: `CipherHeader` and `TinkBackupCipher` are a file format (PLAN §9.6.2). `backup/v1.cupcake` is never
  written again; a change needs a new container version that still reads the old one. A `Passphrase` is never stored,
  logged or put into a state or an event.
- Search (PLAN §9.6.3, DEC-033): `SearchText` and `SearchQuery` decide for the chats, Notes, Memory and `search_notes` what a
  word is and what is found. The index (`MessageIndex`) lives in `search.db`, never in `cupcake.db`: Android deletes a
  damaged database. It only proposes, `SearchRepositoryImpl` compares the texts, and what is in `missing` is read from the
  chats. Whoever writes, deletes or restores messages tells `MessageWatcher`, which never waits or throws. A change of
  `SearchText` raises `SearchDatabase.VERSION`; there is no migration. `integrity-check` only in tests.
- Reading aloud (PLAN §9.6.4, DEC-034): `android.speech` only in `data/speech`. Losing the audio focus ends it. Home stays
  composed under the chats and the tasks: `LocalPageCovered` tells. Cupcake has no voice input and asks for no microphone:
  the user did not want it (DEC-044).
- Widgets (PLAN §9.6.5, DEC-035): `DayLists` is the one source for the card and for "My day". `Widgets.draw()` reads
  everything anew; signals only say that something changed. `android.appwidget` only in `data/widget`. Texts come from code
  (the home screen app would take the system's language), colors from resources (they follow its dark theme); their values
  are those of `Color.kt`. `xml/widget_*` and `xml-v36/widget_*` differ only in `not_keyguard`. Never rename `WriteWidget`
  or `DayWidget`. `AlarmScheduler.scheduleQuietly` is for what need not wake the phone.
- Two panes (PLAN §9.6.6, DEC-036): `wideWindow()` (840 × 480 dp) decides, and a page asks it itself. Scenes only in
  `navigation/Panes.kt`. Every new key decides its `paneRole` (`PaneRoleTest`): what holds input is `INPUT` and takes the
  whole window. From a list, open with `openFrom` or `openChat`, never with `navigate`. In a wide window the chats stand
  beside `HomeHost`, which then has no chats page. A page beside a list tells its title (`LocalInPane`). Unsent text is
  in `ChatDrafts`, in memory only.
- Every screenshot test also checks that all controls have a label (`assertEverythingIsLabelled`).
- `res/xml/shortcuts.xml` exists in `src/main` and `src/debug`; change both.
- A text field in an `AlertDialog` never goes idle under Robolectric; test the stateless content instead.
- Compose tests that depend on line wrapping need `@GraphicsMode(NATIVE)`. `waitUntil` does not deliver state written
  by the test; call `waitForIdle()` first. It does not run the main looper either: before waiting for something that is
  not on the screen, wait for what is.
- Conventional Commits (`feat(llm): ...`, scopes in PLAN.md §10). Branches `phase/<n>-<slug>`; one PR per phase.
- Never commit real API keys; test fixtures use `sk-test-...`.
