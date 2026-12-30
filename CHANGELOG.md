# Changelog

All notable changes are documented here. The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/).

## [Unreleased]

## [2.2.0] - 2026-12-30

### Added
- **Your newest pictures, one tap away:** the **+** in the message field opens a panel with a row of them, and a tap adds
  one. Cupcake asks for Android's permission there, all pictures or only some. Without it, **Image** opens Android's own
  picker as before.
- **Notes and Memory** open from the same panel, also in the middle of a chat.

### Changed
- **A new message field.** It is a small capsule with **+** and Send. Tap it and it stretches to the full width, and a pill
  with the model and its thinking level, such as "Haiku 5.5 Max", comes into its lower left corner.
- **Model and thinking level are chosen in one sheet,** which opens when you tap that pill. Your modes are at its top.
- **The plus turns into a cross** while its panel rises, in place of the keyboard. Below the pictures are Image, File,
  Terminal, Persona, Incognito, Notes and Memory; both rows scroll sideways.
- **No more arrows.** Android's back gesture (or its Back button) closes every page.
- **A chat has a bar like Home:** ☰ for your chats at the left, the title in the middle and a new chat at the right. The
  menu that was there is gone. Incognito and Terminal are in the panel of the plus, and the summary opens from its line in
  the chat.
- **No shadows.** Messages at the lower edge, menus and the button to the newest message are flat, and what is marked or
  pressed in a list has round corners. A page that slides over another one shows where it begins.
- Long lists, such as your chats, notes and memories, scroll behind the gesture bar and are no longer cut off above it.

### Removed
- **Speaking instead of typing,** with its settings and the permission for the microphone. The microphone key of your
  keyboard works as in any other app. Reading answers aloud stays.

### Fixed
- **Cupcake no longer hangs** when you write in a chat with the phone on its side. The message field also has enough room
  there now, because the bar at the top makes way for it.

## [2.1.0] - 2026-12-29

### Added
- **Your own thinking levels when you add a provider** (Settings → Models & providers → Add a provider): the form has a
  section for the provider's models, each with its levels and its default level. Tap them together, or switch to **Code**
  and write or paste them as JSON. A mistake in the code is named with its place, and nothing is saved until it is fixed.
  Models that are saved already can be changed there too, but are deleted only in the model list.
- **Details of a chat:** touch and hold a chat on the chats page to see when it began, when it was last used, and which
  model, thinking level and persona answer next.
- **Claude Opus 5.6 and Sonnet 5.6** come with their prices, limits and thinking levels, also when you add them by their
  ID. New Anthropic providers still start with Sonnet 5.5.

### Changed
- **Your chats have the whole screen.** A swipe to the right on Home (or ☰) opens them on a full page instead of a drawer
  over three quarters of the screen. Settings is now at its top, right of Archive.
- **A chat opens in Home's place,** not on a page above it: tap one and you are in it, swipe right for the others. Back
  brings Home again, with what you had typed there.
- **Chats are managed in one place:** Rename, Pin, Archive, Export and Delete are in a chat's details on the chats page.
  A chat's own ⋮ menu keeps what belongs to the conversation: Incognito, Terminal, Ask again and the summary.
- **The thinking level in the message field is the one that is sent,** in the provider's own words. Before, it only said
  "Default" when a persona, Settings or the model's own default decided.
- Levels that only your models have can be chosen for personas, modes, tasks and in Settings → Chat as well.
- When a provider cannot be saved or tested, its form goes to the first mistake, also when that is under Advanced. Before,
  nothing seemed to happen.

### Fixed
- **Android's back gesture** from the right edge of Home only goes back. It could open your tasks as well.
- **Thinking levels in capitals** stay as you typed them. "HIGH" became "high", which some APIs do not accept.
- A block of code or a table that fits the screen no longer takes the swipe that opens your chats or tasks.
- **Delete everything** also empties Home. A message that you had typed there but not sent stayed in the field, and the
  chats kept their search.
- **Fast typing** no longer loses letters in the editors for personas, providers and models, in About you and in the
  first steps after installing.

## [2.0.0] - 2026-12-28

### Added
- **QR codes for your providers:** an export (Settings → Models & providers → Export) can be shown as a QR code, so a
  provider with its models moves to another phone without typing. The code never contains API keys.
- **Scan a QR code** (Add a provider → Import): with the camera or from a picture, also a screenshot. You see what would
  be added before anything is saved. The camera is used only while that page is open, its picture is read on your phone,
  and without the permission pictures still work.
- **Import links of CC Switch:** paste, share or scan the import link (`ccswitch://`) of an API relay, and Cupcake adds
  the provider with its address, models and key. The page shows where your chats and the key would go, and a switch
  decides whether the key is saved. Links for MCP servers, prompts and skills are not imported. The import button on a
  relay's site does nothing on the phone: copy, share or scan the link instead.
- **Scheduled tasks** (Tasks → **+** → New task): a prompt that Cupcake sends by itself, every day, Monday to Friday, on
  days you choose or once a month, also while it is closed. A notification brings the answer, and every run is a chat of
  its own. Nobody is there to ask while a task runs, so it only reads: it can search the web and your notes and open
  addresses that you wrote in its prompt, but it never saves, changes or runs anything. The editor says roughly what a
  run costs, and Usage lists scheduled tasks on their own.
- **Weekly reflection** (Settings → Check-ins and quiet hours): a task that looks back on your week with you. With **Add
  my week** a task sends a file with what you wrote in the last 7 days, your goals, new memories, reminders and note
  titles. You can open the file in the chat. Incognito chats are left out, and a task with your week does not use the
  web.
- **Daily check-in:** one short question a day from a fixed list, if you turn it on. A tap puts it into the message
  field, and nothing is sent until you answer. It stays silent when you have already written that day, and after three
  days without an answer.
- **Quiet hours,** 22:00 to 7:00 unless you change them: no check-ins, and task results come without a sound. Reminders
  still ring.
- **Reminders that repeat:** every day, Monday to Friday, every week, month or year. Ask for one in a chat or make it
  yourself on the Tasks page. The notification can put a reminder off for 10 minutes or an hour.
- Backups contain your tasks (database version 11). After a restore they are paused, and the check-in is off.
- **My day** (Settings → Today and journal): a card on Home with today's reminders, what your tasks have found and one of
  your goals. It is put together on your phone and costs nothing. A tap closes it until tomorrow.
- **A few sentences about your day,** if you want them: once a day the helper model puts the card into words. It gets only
  what the card lists, and the page says about what that costs in a month.
- **On this day:** what you wrote on this date months or years ago, in a chat or a note. It is found on your phone, and
  nothing is sent. You can hide a date for good, and incognito chats never show.
- **Journal:** one chat for all your days, with a button on Home. Answers to check-ins go there, and tasks can write
  there. When it gets long, the helper model sums up its older entries, so that it stays quick and cheap. The entries
  stay, and you can read and correct the summary.
- Backups contain the journal's summary (database version 12). After a restore the sentences are off.
- **Tidy up memories** (Settings → Memory settings): the helper model finds memories that repeat or contradict each other,
  and Cupcake makes one of them. Tap **Tidy up now**, or let it run once a week after a chat. The Memory page shows what
  was changed, and you can undo one change or all of them. Rules, and what you wrote, edited or pinned, change only after
  your review. The helper model never gets sensitive memories.
- **Find by meaning** (Memory settings): when your memories do not all fit into a chat, an embedding model finds those
  that fit its first question but use other words. It runs at OpenAI, Google, OpenRouter or on your own server, and is
  tested before it is used. Without an answer within 1.5 seconds, words decide as before.
- **Life map** (Memory page, from 10 memories on): your memories as short texts about people, work, places, everyday life,
  plans and milestones. A tap on a sentence shows the memories behind it, to correct or delete them. A sentence whose
  memory has changed is hidden until the map is written again.
- All three are off until you use them, and after a restore too. Usage lists each of them (database version 13).
- **App lock** (Settings → App lock): Cupcake opens only with your fingerprint, your face or your phone's screen lock, at
  once or 1, 5 or 15 minutes after you left it. Replies, tasks and reminders go on while it is locked, and Recents shows
  no picture of it. The lock keeps out somebody who holds your unlocked phone. It does not encrypt your data.
- **Hide details in notifications:** with the app lock on, reminders, tasks and approvals only say that there is something
  for you. You can turn this off.
- **Backups with a passphrase** (Settings → Your data → Protect with a passphrase): the file is encrypted on your phone.
  Cupcake does not store the passphrase, so a file whose passphrase is lost cannot be opened by anybody. Older versions
  of Cupcake cannot read such a file. Files without a passphrase work as before.
- **Search for several words:** type them in any order, or put them in quotation marks to find them side by side. Case,
  accents and full-width letters do not matter, Chinese is found without spaces, and every found word is marked.
- **Notes in the search:** the search in the chats drawer finds your notes too, and a tap opens them.
- An index makes the search fast when you have many messages. It fills itself in the background after the update, stays
  on your phone, is in no backup, and takes about 1.5 to 4 times the space of your messages.
- **Speak instead of typing** (**+** → Speak, or Settings → Chat): tap the microphone and your phone writes down what you
  say. The text goes into the message field, and you send it yourself. Before the first time a sheet says who listens:
  your phone alone, or its speech app, which may send the recording to its servers. Cupcake gets only the text.
- **Read aloud** (⋮ under an answer): your phone reads the answer, only with a voice that works without the internet. It
  stops when you leave Cupcake or unplug the headphones.
- A new permission for the microphone. Android asks for it only after you turned speaking on.
- **Two widgets for the home screen** (Settings → Today and journal → Widgets, or your home screen's own list): **Write**
  opens Home, ready to type. **My day** shows today's reminders and how your tasks ended, and one of your goals if you turn
  that on. It is made on your phone, and nothing is sent. With the app lock and "Hide details" it shows only numbers and
  times. From Android 16 on, neither is offered for lock screens.
- **Hide details** in Settings → App lock now covers widgets, too.
- **Two panes on large screens,** such as a tablet or an unfolded phone: your chats stand beside the open chat, Settings
  beside the page you chose, and the Life map beside the memories a sentence was made from. Editors and imports keep the
  whole window, so a tap on the list never loses what you typed. On phones nothing looks different.
- **A message you began stays with its chat** when you leave the chat and come back. Cupcake keeps it only while it runs
  and writes it nowhere.

### Changed
- In messages, a word is now found from its beginning: `book` finds "books", and "notebook" only if nothing begins with
  it. Titles, notes and memories still find the middle of words.
- An import link that you share with Cupcake opens the import page. Before, it went to the message field.
- Cupcake asks for the camera permission the first time you scan.
- A tap on a reminder on the Tasks page now changes it. Its chat opens from there.
- A tap on a text file that you sent shows what is in it.
- What a scheduled task sent shows as a small card in its chat, and search no longer finds it.
- Deleting a memory also deletes the archived ones it replaced. **Undo** brings all of them back.
- **Another thinking level or persona in the middle of a chat** no longer makes the provider process the whole chat again:
  with current Claude models on Anthropic's API and with GPT-6 on OpenAI's, the change goes along with your next question,
  and the chat before it is read from the prompt cache. Turning thinking off or on still starts the cache over.

### Fixed
- An API key that you had typed but not saved was part of the state that Android saves for the app. It is kept in memory
  only now.
- Importing a backup with its settings could turn off **Hide screen contents**. It can only turn it on now.
- A backup file that was cut off is called damaged. Before, Cupcake said that it could not read the file.
- After the phone was rotated, or the theme or language changed, Cupcake no longer believes that it is still on screen
  when you leave it. Until it was started anew, replies could break off in the background, and notifications that wait
  for your approval did not show. This was so since 1.4.0.
- After **Use again** on an archived memory, a later change could delete the memory that had replaced it for good.
- Deleting a chat of more than about 1,000 messages no longer closes Cupcake, and neither does **Delete everything** when
  there is such a chat.
- Text that you import is kept in memory only. Before, it was also part of the state that Android saves for the app,
  including whatever was on the clipboard when you tapped **Paste a link or JSON**.
- Every reminder makes a sound on Android 16. Before, it came in silence while an older notification of Cupcake was still
  there.
- Times follow Android's choice of 12 or 24 hours, not only the language.
- Saving a mode or a persona whose model had been deleted meanwhile no longer closes Cupcake. The default takes its
  place.
- An export goes on when you leave its page. Before, it stopped without a word and left a file that was cut off.
- Typing in the search no longer stutters with many results, and old results are no longer marked with the new words.
- A search that was left open in the closed chats drawer no longer takes the first Back on Home.

## [1.9.0] - 2026-12-23

### Added
- **Usage** (Settings → Usage): what your calls cost this month, in the last 30 days and over all time, with a bar per
  day and lists by model, provider, purpose and day. A call without a known cost is counted and named, never shown as
  $0. A cost that was not recorded is estimated at today's price, and the page says how much of the total that is.
- **Export as CSV:** the calls of the chosen time, one per line, with time, purpose, provider, model, tokens and cost,
  and nothing from the chats.
- **Update prices:** gets list prices for your providers from models.dev, a public price list, when you tap **Get
  prices**. You see what would change, and only what you confirm is saved; a price you may have typed yourself is never
  selected for you. models.dev sees your IP address and which providers you ask about, but no keys, chats or model
  names.
- Backups contain your usage: the newest 50,000 calls, without the chats they came from.
- **Modes** (Settings → Modes): save a persona, a model and an effort that you often use together, and choose all three
  with one tap under **+**. On Home a mode applies to the next chat, in a chat from the next message on. What it leaves
  open follows your defaults, and a check mark shows the modes that match what answers next.
- **Quick Settings tile:** shows the default model, and a tap makes your next favorite the default without opening
  Cupcake. Add it where you edit Android's Quick Settings. On a locked phone it asks you to unlock first.
- **Test all** (Settings → Models & providers): checks all your providers by reading their model lists. It sends no
  prompt, so it uses no tokens.
- Backups contain your modes (database version 10).

### Changed
- Long prompts cost what the provider charges for them: 5 times as much on Claude Haiku 5.5 above 100,000 input tokens,
  and on GPT-6 above 272,000 twice as much for input and 1.5 times for output. **Such calls show a higher cost than
  before.** Costs that are already recorded stay as they are.
- Calls that end without token counts, such as a stopped reply with some providers, are recorded too, with an unknown
  cost (database version 9). Those from before this version cannot be added.
- A provider without a model list says "No model list" instead of "Error" when there is no model to test it with.

### Fixed
- After you change the default model in Settings, Home uses it for the next chat, also when another one had been picked
  on Home before.
- In a chat whose persona was deleted, the model list marks the model that really answers.
- Cupcake no longer closes when you send from Home after the persona or the model chosen there was deleted.
- The model list and the **+** bubble open at the top, not where they had been scrolled to the last time.

## [1.7.1] - 2026-12-22

### Fixed
- A thinking level shown next to the composer is always one the model gets. Home and open chats could show a level
  chosen for another model, such as `max`, although the current one does not offer it and never received it.
- When a model does not offer the level chosen last, the default level on its own page applies. It used to be skipped.
- An open chat no longer shows the thinking button for a model whose reasoning is switched off.

## [1.7.0] - 2026-12-22

### Added
- **Gemini's own API:** a new API format for Google's Interactions API. The thinking block shows Google's summaries of
  the model's thoughts. The thoughts themselves come back encrypted and go back to the same model with every later
  message, as Google asks, so tool work keeps its train of thought. Requests ask Google not to store chats
  (`store: false`).
- The provider editor offers **Switch to Gemini** for an OpenAI-compatible provider on Google's address: one tap
  changes the format, the address and the key header, and the format list changes them back.
- The privacy page has a section on Google Gemini, including what Google does with chats on its free tier.

### Changed
- The Google Gemini preset uses Google's own API, with Gemini Helium, Neon, Carbon and 3.5 Flash-Lite. Providers you
  already have keep working as before until you tap the switch.
- When the app updates, saved Gemini models without limits or prices get them (database version 8); what you typed
  stays. Their replies no longer stop at 8,192 tokens and long chats keep more of their history, **so a long chat can
  cost more**: a message that fills the whole window costs about $1.30 on Helium and $3.50 on Carbon, less when Google
  reads it from its cache. A smaller context window on the model's page limits that.
- Costs count Google's cache reads at Google's prices; they used to be priced in full.

## [1.6.1] - 2026-12-21

### Added
- **Replies go on in the background:** leaving Cupcake or locking the phone no longer cuts a reply off after a few
  seconds. While one is being written, a silent notification says so and opens the chat. Android 15 and later allow
  6 hours a day for this, renewed whenever you open Cupcake.
- **Continue** on a reply that failed after some of its tools had run: it goes on from the last finished step. Retry
  still starts over and runs the tools again.
- The model's page explains the context window and the output limit.

### Changed
- A reply may be as long as the model allows (Max output on the model's page), up to a quarter of its context window.
  Every reply used to stop at 16,000 tokens, thinking included, whatever the page said. If a provider refuses, for
  example because your credit does not cover the longest possible reply, Cupcake asks again with 16,000.
- Once a command such as `curl` has read a web page, Cupcake asks before any tool saves or changes something, as it does
  after Read web page and web search.

### Fixed
- With Read web page set to Allow, an address the model made up could be opened without asking when another tool had
  repeated it. Such an address now asks, and so do addresses printed by commands.
- When a connection breaks off in the middle of a reply, the message says so instead of "Could not reach the provider".

## [1.6.0] - 2026-12-21

### Added
- **OpenAI Responses:** a new API format for OpenAI's own API. GPT-6 models get their tools back, their reasoning comes
  back encrypted and is sent back only to the same model, and the thinking block shows OpenAI's reasoning summaries.
  Requests ask OpenAI not to store replies (`store: false`).
- **Web search with GPT:** GPT models on OpenAI's API search the web, with the search card, sources and the model's own
  inline links ($10 per 1,000 searches, counted in the reply's usage). Provider editor → Advanced → Web search (OpenAI).
- The provider editor offers **Switch to OpenAI Responses** for an OpenAI-compatible provider on api.openai.com.
- The privacy page has a section on OpenAI.

### Changed
- The OpenAI preset uses OpenAI Responses, and existing providers made from it on api.openai.com move to it when the
  app updates (database version 7). Other OpenAI-compatible providers keep their format.
- Costs count OpenAI's cache reads and writes on OpenAI's API (reads 0.1×, writes 1.25× the input price, or the model's
  own cache prices); cache reads there used to be priced in full.
- GPT-6 models in the presets and catalog have their thinking levels (up to `max`), 1M-token context and exact cache
  prices; the catalog has the whole GPT-6 family.
- Settings → Tools → Web search covers Claude and GPT. The API format in the provider editor is a dropdown.

### Fixed
- No GPT-6 model on OpenAI's API is offered tools over Chat Completions any more (it used to apply to Astra and 6.1+
  Sol only); use OpenAI Responses for tools.

## [1.5.0] - 2026-12-20

### Added
- **Prompt caching for Claude:** on Anthropic's API, each chat's start (instructions, tools and messages so far) is
  read from Anthropic's prompt cache, so later messages and every tool step cost less and start sooner. Settings →
  Chat → Prompt caching keeps it for 1 hour (default) or 5 minutes, or turns it off; tool steps always use 5 minutes.
- Provider editor → Advanced → Prompt caching, for Anthropic-format providers (Automatic: on for api.anthropic.com).
- Cache read and cache write prices on each model's page.
- The usage line under a reply shows how many input tokens came from the cache; the details sheet shows writes kept
  for an hour.
- The privacy page has a section on prompt caching.

### Changed
- Costs count cache writes and reads at Anthropic's prices for Claude (reads 0.1×, 5-minute writes 1.25×, one-hour
  writes 2× the input price, or the model's own cache prices), and every Claude model in the catalog has exact cache
  prices.

### Fixed
- Chats with OpenAI's GPT-6 Astra and GPT-6.1+ Sol on OpenAI's API no longer offer tools, which those models accept
  only through the Responses API (coming in a later release); plain chat works.

## [1.4.0] - 2026-12-19

### Added
- **Everyday tools** in every chat whose model can use tools, with or without Terminal mode: Check the time, Read web
  page, Search notes, Save note, Set reminder and Remember. Each step shows as a card in the reply. Settings → Tools
  turns them off or changes what each may do without asking.
- **Read web page:** ask about a page and Cupcake downloads it itself and gives the model its text. It asks first by
  default, opens only public addresses unless you allow local ones, and reads up to 2 MB of HTML, text or JSON.
- **Web search with Claude:** Claude models on Anthropic's API search the web and cite their sources, at most 5
  searches per reply ($10 per 1,000 searches, counted in the reply's usage). The search card lists the sources, and
  each opens in the browser.
- **Notes:** the model saves and finds notes for you, and the Notes button at the top of Home lists, searches and edits
  them.
- **Reminders:** "remind me at 6 to call Mom" sets an exact reminder that survives a restart; its notification opens
  the chat. Upcoming and missed reminders are on the Tasks page.
- **Remember:** ask the model to remember something and it saves a memory at once, following your memory review
  setting, with Undo in the chat.
- **Approval notifications:** when a chat waits for your approval while Cupcake is in the background, a notification
  says so. It offers only Deny; to allow, open the chat.
- Provider editor → Advanced → Web search (Claude), for Anthropic-format providers.

### Changed
- The terminal tasks page is now **Tasks**: reminders first, then chats in Terminal mode and any chat that waits for
  you.
- **Settings → Tools** (formerly Coding tools) holds everyday tools, web, notifications and the coding tools.
- The privacy page has new sections on web pages and search, and on notes and reminders.

### Fixed
- Claude models with preserved thinking no longer fail with "bound to a different conversation" in long chats: only
  the current turn's thinking is sent back.
- On the Memory page, the "deleted" message no longer hides behind the keyboard, so Undo stays in reach.

## [1.3.1] - 2026-12-18

### Changed
- **Each model has its own page** (tap it in Settings → Models & providers → Models). Thinking comes first and is
  always there: with Reasoning off the page says so next to the switch that turns it on; with Reasoning on it lists
  the levels sent to the provider and the default level. Details and capabilities follow. It replaces the edit dialog.
- Every model in the list shows a thinking line: its levels, "Thinking: not set", or "not set · Reasoning off".

## [1.3.0] - 2026-12-18

### Changed
- **Thinking levels are the values sent to the provider.** On a model's page (Settings → Models & providers → a
  provider's models → edit) pick from `none`, `minimal`, `low`, `medium`, `high`, `xhigh`, `max`, `auto`, or type the
  provider's own value; the composer offers exactly those and sends them as they are. Each model's levels show in its
  row of the models list.
- The text and buttons in the composer keep more room from its round corners.

## [1.2.0] - 2026-12-18

### Added
- **Thinking levels per model:** a model's page (Settings → Models & providers → a provider's models → edit) lists the
  levels its API takes by their API names (`none`, `minimal`, `low`, `medium`, `high`, `xhigh`, `max`). Pick the ones
  the model accepts and its default level; the thinking bubble in the composer offers exactly those, by the same
  names. New level `minimal`.
- **About you** is in Settings → You, next to Memory.

### Changed
- **No navigation bar.** Home fills the screen: swipe toward the right for the chats drawer, toward the left for the
  terminal tasks, which cover the whole screen (Back, the arrow or a swipe the other way closes them).
- **Memory** opens from the brain button at the top right of Home, next to New chat. The page has only the search field
  and the memories, each on its own card; archived memories are at the end of the list. Learning, review and the
  memory budget are in Settings → Memory.
- Home shows only a short greeting with your name (a persona's own greeting replaces it), and the composer sits a
  little lower.

## [1.1.0] - 2026-12-15

### Added
- **Tasks tab** (replaces Threads in the navigation bar): every chat with terminal mode on, whether it is done, needs
  your approval, still runs or stopped, and its latest commands. Tap one to go back to it.
- **Text files in messages:** **+** → File attaches code, notes or data (up to 5 files, 200 KB each). The model gets
  their contents; the chat shows their names. Database version 4.
- **Terminal mode from Home:** **+** → Terminal mode starts the next chat with coding tools on.
- **Your language** in About you. Memories are written in it, by default in the device's language, so they are easy to
  read and manage.
- Settings → Default model.

### Changed
- **Home is calmer:** a greeting (with your name) in the middle, and a taller composer right above the navigation bar:
  text on top; the model, how hard it thinks, **+** and Send below. Recent threads and "remembered today" moved to the
  drawer and the Memory tab.
- **Chats are in a drawer** that slides in from the left over three quarters of the screen (☰ or a swipe on Home). Long
  press a chat to pin, rename, archive, export or delete it. Settings is in the drawer's bottom corner.
- The button at the top right of Home starts a new chat. The navigation bar hides while the keyboard is up.
- Choosing a model or effort is a small bubble in the composer instead of a full sheet; adding providers and models
  stays in Settings. In a chat, the bubbles change that chat only.
- In a chat, the model and the persona moved from below the title into the composer and its **+**.

## [1.0.0] - 2026-12-15

### Added
- **Coding with Termux.** In a thread with coding tools on, the model can list, read and search files in a project
  folder in Termux, change them, and run commands there, in several steps per reply. Reading needs no approval; changing
  files and running commands show the exact command or diff and wait for Allow or Deny, with "don't ask again in this
  thread". Stop ends a running command. A reply pauses after 12 steps (setting) and Continue goes on.
- Settings → Coding tools: Termux status, workspace folder (default `~/cupcake`), a policy per tool, steps per reply
  and command time limit. Set up Termux walks through installing, allowing and testing it.
- A built-in Coder persona that starts threads with tools on, and a Coding tools switch for every persona.
- In chat: a tools indicator, a menu item to turn tools on or off, and a sheet for the thread's project folder.
- Provider option "Send reasoning back with tools" (automatic for DeepSeek, which requires it).
- Replies are asked to use Markdown, so headings, lists, tables and code show up formatted.

### Changed
- Screens slide instead of fading: tabs move left and right in the order of the navigation bar. Other screens slide in
  from the side, and follow the finger on the back gesture.
- Settings is always in the top right corner of Today, Threads and Memory, and stays there while the pages move. Memory
  settings are now on the Memory page, with a line that says whether the app is learning.
- The message field and all search fields are lower. Model, persona and incognito fit on one line on Today.
- "Helper model" and the model and effort of a persona open a sheet instead of a long menu: grouped by provider, with
  search, context size and price, and the current choice marked.
- Settings pages group related rows on cards, with icons and texts lined up. Theme is one tap.
- Chat shows more of the conversation: a lower header, and actions and usage on one line below a reply.
- Tabs keep their place when you leave and come back.
- Tapping a model in a provider's list opens its settings.
- Sheets slide away after a choice instead of disappearing, and never cover the status bar. The model switcher opens fully
  on Today too.

### Fixed
- Images can be sent to DeepSeek Flash. Models that are already saved are corrected by the update. DeepSeek V4 Pro reads
  only text.
- The message for models without images says how to change that, and offers to switch the model in a chat.
- The menu of a provider opens next to its button, not at the other side of the card.

## [0.1.0] - 2026-12-14

### Added
- Phase 8 first run, settings, backups and polish:
  - First-run steps: welcome and privacy, connect a model, about you. Each can be skipped, and a backup can be restored
    right there.
  - "Your data": export everything to one file (optionally with images), import a backup, and delete everything. API
    keys are never exported. An import shows what is in the file first, adds what is missing and deletes nothing.
  - Settings for theme, wallpaper colors, chat text size, Enter to send, thinking, usage and default effort.
  - "Hide screen contents" blocks screenshots and hides the app in the recents list.
  - Privacy statement and open-source licenses.
  - Launcher shortcuts "New thread" and "Switch model".
  - Text and images shared from other apps wait in the composer on Today. Nothing is sent by itself.
  - Keyboard shortcuts: Ctrl+N, Ctrl+K, and Esc to stop a reply.
  - The first model added becomes the default, so a local or custom provider can be used right away.
  - Screen readers now name the message field and the model switches.
  - `./gradlew assembleRelease -PlocalRelease` builds an installable minified app; `scripts/update-licenses.py` lists
    the licenses of what it ships.
- Tests: backup format with a stored version 1 file, merging, damaged and oversized files, real database round trip,
  first-run steps, share and shortcut intents, a label check on every screenshot, and 17 new goldens.
- Phase 7 memory and personas:
  - Cupcake learns lasting facts from chats. About 90 seconds after a chat goes quiet, the helper model looks for things
    worth remembering. Passwords, keys, card numbers and IBANs are removed before anything is sent or stored.
  - Chats use the memories that matter for the question. "Used N memories" under a reply shows which.
  - "Remembered: ..." under the reply, with Undo. With "Ask before remembering" on, changes wait for Keep or Discard.
  - Memory tab: review, search, filter by kind, add, edit, pin, archive, delete with Undo, and "Why do you know this?",
    which opens the message a memory came from.
  - "About you" profile, sent with every chat that is not incognito.
  - Incognito chats neither use nor add memories. Learning can be paused without losing existing memories.
  - Memory settings: size limit per chat, JSON export, and "Forget everything".
  - Personas: choose one per chat, set the default, edit, duplicate, create and delete them, with their own greeting,
    model, effort and memory switch.
  - "Helper model" setting for titles and memory. Automatic stays with the chat's provider.
  - "Remember this" in the message menu, and "Remembered N things today" on Today.
  - `tools/fake-llm-server` answers memory requests and can show the prompt it received.
- Tests: operation parser, secret filter, ranking and budget, learning and review flows, worker, memory queries, view
  models, an end-to-end memory flow, and 8 new goldens.
- Phase 6 threads and images:
  - Threads screen grouped by date, with pinned threads first, a preview line, and an archive.
  - Search over titles and message text. A result opens the thread at that message, on the right version.
  - Swipe right to archive and left to delete, both with Undo. A long press offers rename, pin, archive, export and
    delete.
  - Regenerate any reply or edit any question. Earlier versions are kept, with a "2/3" switcher.
  - Message menu: copy, copy as Markdown, share, delete, and a details sheet (model, tokens, cost, timing).
  - Images from the system photo picker, up to 8 per message, with thumbnails and a full-screen viewer. They are
    scaled down and lose their metadata, including location, before they are stored.
  - Models without vision say so instead of failing.
  - Export a thread as Markdown.
- Tests: branching, deletion with undo, image processing (size, metadata, transparency), message search, Markdown to
  text, the Threads screen, and 4 new goldens.
- Phase 5 chat:
  - Sending from Today starts a thread and opens it. Replies stream in as Markdown, with tables, highlighted code
    (copy button) and links.
  - Collapsible thinking ("Thought for 6 seconds"), and token counts and cost under each reply.
  - Stop, Retry, and error cards with the fix that fits: edit the provider, switch model, or allow local network
    access. Partial text is always kept.
  - A reply cut off by a killed process is marked "Interrupted" and can be retried.
  - Following the newest text stops when you scroll up; "Jump to latest" resumes it.
  - The model switcher in a chat applies to that thread or to the default, including effort.
  - Generated titles, oldest messages left out when a thread outgrows the model's context (with a divider), usage
    records, and Enter or Shift+Enter on hardware keyboards.
  - Recent threads on Today and a simple Threads list. Grouping, search and row actions come in Phase 6.
  - `tools/fake-llm-server`: a local test server with slow, failing, dropped and empty replies.
- Tests: coordinator in virtual time, golden prompt, context planning, `ChatViewModel` with Turbine, chat screen
  behavior, an end-to-end chat flow, and 9 new goldens.
- Phase 4 providers UI ("Models & providers", from Settings and from Today): provider cards showing the format,
  host, active badge, model count and the last test result (status, latency, age), with Use, Test, Models, Edit,
  Duplicate, Export, Move up/down and Delete.
- Add-provider sheet: searchable presets, custom OpenAI- and Anthropic-compatible endpoints, import from a file or
  the clipboard.
- Provider editor:
  - fields: name, format, base URL, authentication, API key (masked to its last four characters, with paste and
    show/hide), extra headers with encrypted secret values, and an Advanced section (paths, system role, max-tokens
    field, reasoning parameter, stream usage, `anthropic-version`, extra JSON body, plain-http opt-in, timeout);
  - inline validation and a "Test connection" that runs on the unsaved draft;
  - the screen is hidden from screenshots and recents (`FLAG_SECURE`);
  - presets add their suggested models, and the first provider sets the default model.
- Android 17 local-network permission request when a test reaches a LAN host.
- Models screen:
  - fetch-and-merge picker: new ids start unselected, saved rows keep user edits, ids the provider stopped listing
    are flagged but never deleted;
  - add by ID, model editor (name, context, output limit, prices, capabilities), favorites, enable/disable,
    "Use as default", reorder.
- Model switcher sheet from Today's model chip: favorites, five recent models, models grouped by provider with
  [V]/[R]/[T] tags, context and price, search, and an effort selector. Applying to a single thread arrives with
  threads in Phase 5.
- Export and import (`personalagent.providers` v1): save to a file, share, or copy a
  `personalagent://import?v=1&data=…` link (gzip and base64url, 64 KB cap, zip-bomb guard). Keys and secret header
  values are never exported, and incoming ones are dropped. Every import goes through a confirmation screen that
  flags plain http, LAN hosts, missing keys and invalid URLs.
- Tests:
  - validation rules, fetch-merge and capability precedence, transfer codec and deep links;
  - ViewModels against Room/DataStore with an in-memory SecretStore;
  - an end-to-end Compose test (add → test → fetch → set default → switch) with a fake gateway;
  - an export→import round-trip that equals the original minus keys;
  - editor UI states;
  - 17 new Roborazzi goldens.
- Phase 3 LLM core (no UI): unified request/stream types, an SSE parser, Anthropic Messages and
  OpenAI-compatible Chat Completions adapters (OpenAI, Gemini, OpenRouter, DeepSeek, Ollama, LM Studio, custom),
  and an `LlmGateway` with streaming, one-shot completion, model listing and connection tests.
- Error normalization (HTTP status, provider error bodies, in-band stream errors, network/TLS/timeouts) with
  redacted details; retries with backoff and `Retry-After` only before any content arrives; one automatic retry
  without replayed thinking when a thinking signature is rejected.
- URL policy (HTTPS required for public hosts, LAN/loopback allowed), Android 17 local-network permission check
  (`ACCESS_LOCAL_NETWORK`), network security config, cost calculation and formatting, usage recording for
  background calls.
- Tests: SSE edge cases, request-body goldens per adapter and dialect, stream mapping from hand-written fixtures,
  error and retry matrices, URL policy, cost math, model-list parsing, cancellation, and a real-socket OkHttp
  integration test. An optional live Anthropic test runs only with `PA_LIVE_ANTHROPIC_KEY`.
- Phase 2 persistence: Room schema v1 (providers, models, personas, conversations, messages, message parts, memories,
  memory events, usage events) with exported schema, foreign-key cascades and literal (escaped) search.
- DataStores for settings and the "About you" profile; API keys and secret headers encrypted with Tink AES-256-GCM
  under an Android Keystore master key (the secret name is bound as associated data; unreadable secrets surface as
  "re-enter key" instead of crashing).
- Repositories behind domain interfaces, Hilt wiring, branching-thread logic (`ThreadPath`), four built-in personas
  seeded at startup (user edits kept), and interrupted-reply recovery after process death.
- Bundled provider presets (Anthropic, OpenAI, Gemini, OpenRouter, DeepSeek, Ollama/LM Studio on LAN, custom
  OpenAI- and Anthropic-compatible) and a model catalog snapshot.
- Tests: thread branching, DAO/repository behavior under Robolectric, DataStore defaults and validation, secret store
  round-trip and tamper detection, catalog consistency.
- Phase 1 design system "Quiet paper": light/dark palettes (WCAG AA verified by test), Newsreader/Inter/JetBrains Mono
  variable fonts, shapes, spacing and motion tokens with reduce-motion support, Material Symbols Rounded icons.
- Components: top bar, section header, list row, empty state, model and persona chips, status pill, breathing
  streaming indicator, confirm dialog, message composer.
- App shell: adaptive navigation bar/rail (Today, Threads, Memory) on Navigation 3, Settings (language, version),
  splash screen, debug-only component gallery. All text in English and Simplified Chinese.
- Tests: color contrast, tab back-stack rules, greeting boundaries, shell UI tests (en, zh-CN, SDK 37), and
  Roborazzi screenshot goldens (light, dark, zh-CN, 200% font) verified in CI.
- Phase 0 project scaffolding: Gradle 9.9.4 wrapper, version catalog, single `:app` module (Kotlin 2.4.21, AGP 9.5.3,
  Compose BOM 2026.12.00, Hilt), placeholder screen in English and Simplified Chinese.
- Tests: JVM smoke test, Robolectric Compose tests (en, zh-CN, SDK 37), package-layering `ArchitectureTest`,
  en/zh-CN string parity test.
- Tooling: Spotless + ktlint, Android lint, secret scan, GitHub Actions CI.
