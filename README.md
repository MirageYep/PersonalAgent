# Cupcake

A calm, private personal AI agent for Android. Bring your own models: connect Anthropic, OpenAI, Gemini,
OpenRouter, DeepSeek, Ollama / LM Studio on your network, or any OpenAI-compatible endpoint, and switch
between them in two taps. Cupcake remembers what matters to you, and you can always see and edit what it remembers.

> **Status:** 2.1.0 (Phases 0–12 of the [project plan](docs/PLAN.md)). Chat, threads, images, memory with a Life map,
> personas, modes, encrypted backups, app lock, usage and prices, scheduled tasks, a journal, search, reading aloud,
> widgets, two panes on large screens, everyday tools (web pages, notes and reminders), web search with Claude and GPT,
> prompt caching, OpenAI's Responses API, Gemini's own API and coding with Termux work.
> Download the APK from [Releases](https://github.com/MirageYep/PersonalAgent/releases) or build it yourself, see below.

<p>
  <img src="docs/screenshots/today.png" width="19%" alt="Home: a short greeting, your chats, Notes, Memory and New chat at the top, and the message field as a capsule">
  <img src="docs/screenshots/chat.png" width="19%" alt="A chat in which the model set a reminder, saved a note and remembered something, each step on its own card">
  <img src="docs/screenshots/plus.png" width="19%" alt="The plus in the message field: a row with the newest pictures, and below it Image, File, Terminal, Persona and Incognito">
  <img src="docs/screenshots/chats.png" width="19%" alt="The chats on their page, with search, Archive and Settings at the top">
  <img src="docs/screenshots/tasks.png" width="19%" alt="Tasks, a swipe away from Home: reminders, then what each chat ran">
  <img src="docs/screenshots/notes.png" width="19%" alt="Notes: the notes you and the model saved, with search">
  <img src="docs/screenshots/memory.png" width="19%" alt="Memory: search, and every memory on its own card">
  <img src="docs/screenshots/chat_dark.png" width="19%" alt="Dark mode: before a file is changed, Cupcake shows the difference and asks">
</p>

## Principles

- **Yours.** No backend, no telemetry. Chats and memories stay on your device; API keys are encrypted with the Android Keystore.
- **Any model.** A data-driven provider catalog with connection tests, model lists, and per-message cost.
- **Transparent memory.** See what was remembered, undo it, review it, or turn it off.
- **Calm by design.** Quiet visuals, no engagement bait. English and 简体中文.

## Getting started

On the first start, choose a provider, paste your API key, and you can chat. For a model on your own computer, choose
Ollama or LM Studio and enter its address.

- **Move or back up your data:** Settings → Your data. The file holds everything except API keys. Turn on **Protect with
  a passphrase** to encrypt it, for example for a cloud folder. Cupcake does not store the passphrase and cannot reset it:
  without it the file is lost, while the data on your phone are not affected. A file without a passphrase is not
  encrypted, so keep it somewhere safe. The [plan](docs/PLAN.md) describes the file format ("The encrypted file", §9.6.2).
- **Search:** at the top of the chats page, over titles, messages and notes. All words have to be there, in any order;
  quotation marks find them side by side (`"long run"`). A word is found from its beginning. In Chinese, put a space
  between words to look for each of them. An index on your phone keeps it fast and takes about 1.5 to 4 times the space of
  your messages.
- **App lock:** Settings → App lock. Cupcake then opens only with your fingerprint, your face or your phone's screen lock.
  That keeps out somebody who holds your unlocked phone. It does not encrypt your data, and a restored backup never
  changes it. Your PIN, pattern or password always works as the second way. If you remove the phone's screen lock,
  Cupcake opens without a check and turns the app lock off.
- **Another phone, or a relay's link:** Settings → Models & providers → Export (one provider: ⋮ → Export) shows your
  providers as a QR code, a link or a file, always without API keys. On the other phone, tap Add a provider → Scan a QR
  code, or choose a screenshot of the code there. Cupcake also takes the import links that API relays offer for
  [CC Switch](https://github.com/farion1231/cc-switch) (`ccswitch://…`): paste, share or scan them. Such a link brings
  the key along, so treat it like a password, and check the address on the import page: your chats and the key go there.
  Tapping a relay's import button in the browser does nothing; copy the link instead, or add the address and key as a
  custom endpoint.
- **Camera:** only for scanning QR codes, and only while that page is open. The picture is read on your phone and
  neither stored nor sent.
- **Pictures:** **+** shows your newest pictures, and a tap adds one to your message. Cupcake asks for Android's permission
  there, and you can allow only some of them. It reads them on your phone, and only what you send leaves it. Without the
  permission, **Image** opens Android's own picker.
- **Read aloud:** ⋮ under an answer. Cupcake uses only voices that work without the internet. If your phone has none for
  the language, load one in Android's text-to-speech settings.
- **Widgets:** Settings → Today and journal → Widgets, or touch and hold an empty place on your home screen. **Write** opens
  Home, ready to type. **My day** shows today's reminders and how your tasks ended. Your home screen app draws them and can
  read them. With the app lock and "Hide details" on, My day shows only numbers and times. If your phone itself locks
  Cupcake (Android's own app lock), it removes the widgets.
- **Home:** swipe right (or tap ☰) for your chats, swipe left for Tasks (scheduled tasks, reminders and chats that use
  tools). A chat that you tap opens in Home's place, and Back brings Home again. Settings is at the top of the chats page,
  right of Archive. At the top right of Home are Notes, Memory (the brain) and a new chat (the pencil).
- **Going back:** swipe in from the left or right edge of the screen, or press Android's Back button. That closes every page.
- **The message field:** tap the capsule and it stretches. The pill in its lower left corner shows the model and how hard it
  thinks; tap it to choose both. **+** opens a panel in place of the keyboard: your newest pictures, and below them Image,
  File, Terminal (terminal mode), Persona, Incognito, Notes and Memory. On Home these are for the chat you are about to
  start.
- **Manage a chat:** touch and hold it on the chats page. You see when it began and who answers in it, and can rename,
  pin, archive, export or delete it.
- **Thinking levels:** every model has its own. Set them when you add a provider (Settings → Models & providers → Add a
  provider → Models and thinking levels), in fields or as code:

  ```json
  [
    {
      "id": "my-model",
      "name": "My model",
      "thinkingLevels": ["low", "high", "turbo"],
      "defaultLevel": "high"
    }
  ]
  ```

  Only `id` is needed. The levels are sent and shown exactly as you write them, so use the words of the provider's API.
- **Large screens:** when Cupcake has at least 840 × 480 dp, as on a tablet or an unfolded phone, your chats stand at the
  left and what you open at the right. In Settings the list stays beside each page. Back never stops at the list.
- **Modes:** a mode sets persona, model and effort together. Make them in Settings → Modes and choose one at the top of the
  sheet that opens from the pill with the model: on Home it applies to the next chat, in a chat from the next message on.
  What a mode leaves open follows your defaults, so a mode with nothing set takes you back to them.
- **Quick Settings tile:** add Cupcake's tile where you edit Android's Quick Settings. It shows the default model, and a
  tap makes your next favorite (the star on a provider's Models page) the default. That changes new chats, and open
  chats without a model of their own from the next message on. A persona's own model still comes first, so if your
  default persona has one, the tile seems to do nothing. A long press opens Settings.
- **Test all:** Settings → Models & providers → Test all reads the model list of every provider that is set up. It sends
  no prompt, so it uses no tokens. It shows that the address answers and, with most providers, that the key is accepted;
  OpenRouter gives its list to anyone. **Test** on a provider goes further and sends the model a short prompt.
- **Thinking levels:** each model offers its own levels: the values sent to its API, such as `low`, `high`, `max` or
  `auto`, or the provider's own. Set them on the model's page: Settings → Models & providers → Models, then tap the model. Thinking is at the top.
- **Your language:** set it in Settings → About you. Memories are written in it (by default, your device's language).
- **From other apps:** share text or images to Cupcake. They wait in the composer until you send them.
- **Leaving Cupcake:** a reply goes on when you open another app or lock the phone. A silent notification shows it and
  opens the chat. Android 15 and later allow 6 hours a day for this, renewed whenever you open Cupcake.
- **Hardware keyboard:** Enter sends, Ctrl+N starts a thread, Ctrl+K switches the model, Esc stops a reply.
- **OpenAI:** the OpenAI preset uses OpenAI's Responses API, which GPT-6 needs to use tools. Its reasoning comes back
  encrypted and stays on your device, and Cupcake asks OpenAI not to store replies. OpenAI caches the start of each
  chat by itself; costs count its cache reads and writes. An older OpenAI provider on api.openai.com moves to it when
  the app updates; for other OpenAI-compatible providers on api.openai.com, the provider editor offers a one-tap switch.
- **Gemini:** the Google Gemini preset uses Google's own API. The model's thoughts come back encrypted and stay on your
  device, and Cupcake asks Google not to store chats. On the free tier, Google may use what you send to improve its
  products and people may read it, so keep personal things out of it; Settings → Privacy has the details. For a
  Gemini provider made with 1.6.1 or older, the provider editor offers a one-tap switch. Google Search is not
  available: Google's terms do not fit an app that keeps and reuses results.
- **Usage and prices:** Settings → Usage shows what your calls cost, by day, model, provider and purpose, and exports
  them as CSV. The costs are calculated from list prices; your provider's bill counts. A call without a recorded cost is
  estimated at today's price, and the page says how much of the total is an estimate. What nobody knows, such as the
  cost of a model without a price, is named and never shown as $0. **Update prices** looks up list prices at
  [models.dev](https://models.dev), once per provider and only when you tap **Get prices**. models.dev sees your IP
  address and which providers you ask about, but no keys, chats or model names, and nothing is saved before you confirm
  it. Relays, local servers and OpenRouter are not looked up.
- **Prompt caching (Claude):** on Anthropic's API, Claude keeps the start of each chat (the instructions, the tools and
  the messages so far) in Anthropic's prompt cache, so later messages and tool steps cost less and start sooner. Reading
  from the cache costs a tenth of the input price or less; saving to it costs 2× the input price for 1 hour (the
  default) or 1.25× for 5 minutes. Settings → Chat → Prompt caching changes how long, or turns it off. A reply's usage
  line says how many input tokens came from the cache. A new model, a changed memory, thinking turned
  off or on, or web search turned on or off starts the cache over. Another thinking level or persona does not: with
  current Claude models, and with GPT-6 on OpenAI's API, the change goes along with your next question, and the chat
  before it is still read from the cache. Until the cache has run out, the text of the persona before stays at the start
  of the chat. For other Anthropic-compatible servers, turn caching on in the provider's Advanced section.

## Everyday tools

In every chat whose model can use tools (turn on Tools on the model's page), the model can:

- **check the time;**
- **read a web page** you mention. Cupcake downloads it itself, like a browser, so the website sees your IP address
  (no cookies or accounts are sent), and the page's text goes to the chat's provider. By default it asks first. It
  opens only public addresses unless you turn on Settings → Tools → Open local addresses, and reads up to 2 MB of HTML,
  text or JSON;
- **search, save and change notes**, which you find with the Notes button at the top of Home;
- **set reminders,** once or repeating: an exact alarm, then a notification that opens the chat and can put it off. See,
  change and cancel them on the Tasks page, where you can also make them yourself;
- **remember** something you ask it to, following your memory review setting, with Undo in the chat.

Saving runs without asking, but every step shows as a card in the reply, with Undo or Cancel where it applies; once a
chat has read a web page (also with a command such as `curl`) or searched the web, Cupcake asks before anything is
saved. One switch in Settings → Tools turns everyday tools off, and each tool can be set to ask or to stay off. They
add about 1,500 tokens to each message.

- **Web search:** Claude models on Anthropic's API and GPT models on OpenAI's API (OpenAI Responses) search the web and
  cite their sources, at most 5 searches per reply ($10 per 1,000 searches, shown in each reply's usage). The searches
  run at that provider. Other providers have no search yet; with OpenRouter you can try its web plugin by putting `{"plugins":[{"id":"web"}]}` in the provider's
  Advanced → Extra JSON body (not tested with Cupcake).
- **Notifications:** Cupcake asks for permission the first time a reminder, a task or the check-in needs it. A
  notification also tells you when a chat waits for your approval while Cupcake is in the background.
- **Reminders on time:** reminders use exact alarms and survive a restart. If they arrive late on your phone, set
  Cupcake's battery use to "Unrestricted" in Android's app settings.

## Scheduled tasks and check-ins

None of this happens until you set it up.

- **Scheduled tasks:** swipe left on Home, then **+** → New task. You write what to do and choose when: every day, Monday
  to Friday, on chosen days or once a month. At that time Cupcake sends the prompt to your model, also while it is
  closed, and a notification brings the answer. Every run is a chat of its own, where you can go on talking. When the
  next run is done, chats of the task that you did not answer go to the archive.
- **What a task may do:** nobody is there to ask while it runs, so it only reads. It can search the web with the models
  that can do that, search your notes, and open web addresses that you wrote in its prompt. It never saves, changes or
  runs anything, whatever Settings → Tools allows. Once you answer in its chat, everything works there as usual.
- **What it costs:** every run is a call to your provider. The editor says roughly what a run and a month cost, and
  Settings → Usage lists the real costs of scheduled tasks. A task runs at most once a day and for at most 20 minutes,
  and after three failed runs in a row it pauses and tells you.
- **Weekly reflection:** Settings → Check-ins and quiet hours. A task that looks back on your week with you. It sends a
  file with what you wrote in the last 7 days, your goals, new memories, reminders and note titles, which you can open
  in the chat. Incognito chats are left out, and such a task does not use the web.
- **Daily check-in:** on the same page. One short question a day from a fixed list; nothing is sent until you answer. It
  stays silent when you have already written that day.
- **Quiet hours:** from 22:00 to 7:00 unless you change them, there is no check-in and task results make no sound.
  Reminders still ring.
- **When something does not come:** tasks need Android's permission for exact alarms; Settings → Tools shows when it is
  missing. Without a network a task tries again after 10, 30 and 60 minutes. Some phones, such as those from Xiaomi,
  Huawei, Oppo and Vivo, stop apps in the background: allow autostart for Cupcake and set its battery use to
  "Unrestricted". After a force stop nothing comes until you open Cupcake again. A daily task that is more than 6 hours
  late is skipped, others after at most a day, and the Tasks page says so.

## Today and the journal

All of this is off until you turn it on in Settings → Today and journal.

- **My day:** a card on Home with today's reminders, what your tasks have found and one of your goals. It is put together
  on your phone and costs nothing.
- **A few sentences:** once a day, when you open Home, the helper model puts that card into words. It gets only what the
  card lists. The page shows about what this costs in a month with your helper model.
- **On this day:** what you wrote on this date 1, 3 or 6 months or some years ago, in a chat or a note. It is found on
  your phone, and nothing is sent. Incognito chats, chats with terminal mode and short messages do not show, and you can
  hide a date for good.
- **Journal:** one chat for all your days, opened with the book on Home. Answers to check-ins go there, and a task can
  write there instead of making a new chat each time. A task sees only its own prompt, never your entries.
- **What the journal costs:** every message sends the newest entries. Once they pass about 24,000 tokens, the helper model
  sums up the older ones, and from then on your model gets the summary in their place. The entries stay, and you can
  read, correct or empty the summary: tap its line in the chat.

## Memory in order

All of this is off until you use it, and none of it ever sends memories marked sensitive.

- **Tidy up:** the helper model gets your memories and joins those that repeat or contradict each other: at once with
  **Tidy up now** in Settings → Memory settings, or once a week after a chat. The replaced ones go to the archive, and the
  Memory page can undo it. Rules, and what you wrote, edited or pinned, change only after your review.
- **Find by meaning:** when your memories do not all fit into a chat, its first question decides which ones are sent. An
  embedding model also finds those that use other words ("cook" finds "vegetarian"). For that, your memories and the
  first question of each chat go to the provider of that model, never from incognito chats. To keep them at home, choose
  a model on your own Ollama or LM Studio server. Anthropic has no embedding models.
- **Life map:** your memories as short texts by topic, written by the helper model when you tap. It can be wrong, so every
  sentence shows the memories behind it. It is never sent with a chat and never part of a backup.

Memory settings and the Life map show what each costs with your models, and Usage what it did cost.

## Coding with Termux

Cupcake can work on small coding tasks on your phone: it reads and changes files and runs commands in
[Termux](https://termux.dev), which you install yourself. Nothing that changes a file or runs a command happens before
you allow it, and you see the exact command or diff first.

1. Install Termux from [F-Droid](https://f-droid.org/packages/com.termux/) or
   [GitHub](https://github.com/termux/termux-app/releases) (0.118 or newer; the Google Play build does not work).
2. Open it once and wait for the `$` prompt.
3. In Cupcake: Settings → Tools → Set up Termux. Allow Cupcake to run commands, copy the line shown into Termux,
   and tap Test.
4. Turn on terminal mode with **+** → **Terminal** in the message field (or start with the Coder persona), with a model that
   has the Tools capability. Files live in `~/cupcake` in Termux; each thread can use a project folder inside it. Swipe left
   on Home for **Tasks**: these chats with the commands they ran and whether they are done, waiting for you or still
   running.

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
