package io.github.mirageyep.personalagent.screenshots

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.github.takahirom.roborazzi.RoborazziOptions
import com.github.takahirom.roborazzi.captureRoboImage
import io.github.mirageyep.personalagent.R
import io.github.mirageyep.personalagent.core.designsystem.component.Choice
import io.github.mirageyep.personalagent.core.designsystem.component.ChoiceSheetContent
import io.github.mirageyep.personalagent.core.designsystem.theme.CupcakeTheme
import io.github.mirageyep.personalagent.domain.chat.HelperCost
import io.github.mirageyep.personalagent.domain.media.TextFile
import io.github.mirageyep.personalagent.domain.memory.LifeMapView
import io.github.mirageyep.personalagent.domain.memory.LifePage
import io.github.mirageyep.personalagent.domain.memory.LifeSentence
import io.github.mirageyep.personalagent.domain.memory.LifeTopic
import io.github.mirageyep.personalagent.domain.memory.MeaningTest
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier
import io.github.mirageyep.personalagent.domain.model.ApiFormat
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.AuthScheme
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.ChatMode
import io.github.mirageyep.personalagent.domain.model.CodingTools
import io.github.mirageyep.personalagent.domain.model.MemoryType
import io.github.mirageyep.personalagent.domain.model.ModelCapabilities
import io.github.mirageyep.personalagent.domain.model.PresetAuth
import io.github.mirageyep.personalagent.domain.model.PromptCacheMode
import io.github.mirageyep.personalagent.domain.model.ProviderPreset
import io.github.mirageyep.personalagent.domain.model.ReasoningEffort
import io.github.mirageyep.personalagent.domain.model.ScheduledTask
import io.github.mirageyep.personalagent.domain.model.TaskResult
import io.github.mirageyep.personalagent.domain.model.TaskRun
import io.github.mirageyep.personalagent.domain.model.ToolRunStatus
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.schedule.Recurrence
import io.github.mirageyep.personalagent.domain.schedule.TaskCost
import io.github.mirageyep.personalagent.domain.search.SearchQuery
import io.github.mirageyep.personalagent.domain.threads.Snippets
import io.github.mirageyep.personalagent.domain.threads.ThreadGroup
import io.github.mirageyep.personalagent.domain.today.DayLine
import io.github.mirageyep.personalagent.domain.today.DayList
import io.github.mirageyep.personalagent.domain.today.Moment
import io.github.mirageyep.personalagent.feature.attachments.DraftFiles
import io.github.mirageyep.personalagent.feature.attachments.FileContent
import io.github.mirageyep.personalagent.feature.attachments.SentFiles
import io.github.mirageyep.personalagent.feature.backup.DataScreen
import io.github.mirageyep.personalagent.feature.backup.PassphraseAsk
import io.github.mirageyep.personalagent.feature.backup.PassphraseContent
import io.github.mirageyep.personalagent.feature.backup.RestoreContent
import io.github.mirageyep.personalagent.feature.backup.RestorePreview
import io.github.mirageyep.personalagent.feature.chat.SummaryContent
import io.github.mirageyep.personalagent.feature.chat.SummaryUi
import io.github.mirageyep.personalagent.feature.chat.ToolState
import io.github.mirageyep.personalagent.feature.chat.ToolUi
import io.github.mirageyep.personalagent.feature.checkins.CheckInsActions
import io.github.mirageyep.personalagent.feature.checkins.CheckInsScreen
import io.github.mirageyep.personalagent.feature.checkins.CheckInsState
import io.github.mirageyep.personalagent.feature.gallery.GalleryScreen
import io.github.mirageyep.personalagent.feature.home.BriefUi
import io.github.mirageyep.personalagent.feature.home.Greeting
import io.github.mirageyep.personalagent.feature.home.TodayScreen
import io.github.mirageyep.personalagent.feature.home.TodayUiState
import io.github.mirageyep.personalagent.feature.lock.AppLockActions
import io.github.mirageyep.personalagent.feature.lock.AppLockScreen
import io.github.mirageyep.personalagent.feature.lock.LockScreen
import io.github.mirageyep.personalagent.feature.lock.LockUiState
import io.github.mirageyep.personalagent.feature.memory.LifeMapData
import io.github.mirageyep.personalagent.feature.memory.LifeMapScreen
import io.github.mirageyep.personalagent.feature.memory.MeaningOption
import io.github.mirageyep.personalagent.feature.memory.MeaningProvider
import io.github.mirageyep.personalagent.feature.memory.MeaningScreen
import io.github.mirageyep.personalagent.feature.memory.MeaningState
import io.github.mirageyep.personalagent.feature.memory.MemoryActions
import io.github.mirageyep.personalagent.feature.memory.MemoryScreen
import io.github.mirageyep.personalagent.feature.memory.MemorySettingsActions
import io.github.mirageyep.personalagent.feature.memory.MemorySettingsScreen
import io.github.mirageyep.personalagent.feature.memory.MemoryUi
import io.github.mirageyep.personalagent.feature.memory.MemoryUiState
import io.github.mirageyep.personalagent.feature.memory.ProfileScreen
import io.github.mirageyep.personalagent.feature.memory.SourcesContent
import io.github.mirageyep.personalagent.feature.memory.TidiedChangeUi
import io.github.mirageyep.personalagent.feature.memory.TidiedContent
import io.github.mirageyep.personalagent.feature.memory.TidiedUi
import io.github.mirageyep.personalagent.feature.modes.ModeEditorActions
import io.github.mirageyep.personalagent.feature.modes.ModeEditorScreen
import io.github.mirageyep.personalagent.feature.modes.ModeEditorState
import io.github.mirageyep.personalagent.feature.modes.ModeUi
import io.github.mirageyep.personalagent.feature.modes.ModesActions
import io.github.mirageyep.personalagent.feature.modes.ModesData
import io.github.mirageyep.personalagent.feature.modes.ModesScreen
import io.github.mirageyep.personalagent.feature.modes.TargetChoice
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingActions
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingScreen
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingStep
import io.github.mirageyep.personalagent.feature.onboarding.OnboardingUiState
import io.github.mirageyep.personalagent.feature.personas.ModelChoice
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorScreen
import io.github.mirageyep.personalagent.feature.personas.PersonaEditorState
import io.github.mirageyep.personalagent.feature.personas.PersonaPickerContent
import io.github.mirageyep.personalagent.feature.personas.PersonasActions
import io.github.mirageyep.personalagent.feature.personas.PersonasData
import io.github.mirageyep.personalagent.feature.personas.PersonasScreen
import io.github.mirageyep.personalagent.feature.personas.toChoice
import io.github.mirageyep.personalagent.feature.settings.AppearanceScreen
import io.github.mirageyep.personalagent.feature.settings.ChatSettingsScreen
import io.github.mirageyep.personalagent.feature.settings.LicensesScreen
import io.github.mirageyep.personalagent.feature.settings.PrivacyScreen
import io.github.mirageyep.personalagent.feature.settings.SettingsScreen
import io.github.mirageyep.personalagent.feature.settings.SettingsUiState
import io.github.mirageyep.personalagent.feature.settings.ThirdParty
import io.github.mirageyep.personalagent.feature.settings.promptCacheChoices
import io.github.mirageyep.personalagent.feature.tasks.ReminderRowUi
import io.github.mirageyep.personalagent.feature.tasks.ReminderSheetContent
import io.github.mirageyep.personalagent.feature.tasks.ScheduleDraft
import io.github.mirageyep.personalagent.feature.tasks.ScheduledUi
import io.github.mirageyep.personalagent.feature.tasks.TaskEditorActions
import io.github.mirageyep.personalagent.feature.tasks.TaskEditorScreen
import io.github.mirageyep.personalagent.feature.tasks.TaskEditorState
import io.github.mirageyep.personalagent.feature.tasks.TaskState
import io.github.mirageyep.personalagent.feature.tasks.TaskUi
import io.github.mirageyep.personalagent.feature.tasks.TasksActions
import io.github.mirageyep.personalagent.feature.tasks.TasksScreen
import io.github.mirageyep.personalagent.feature.tasks.TasksUiState
import io.github.mirageyep.personalagent.feature.threads.FoundUi
import io.github.mirageyep.personalagent.feature.threads.HitUi
import io.github.mirageyep.personalagent.feature.threads.JournalRowUi
import io.github.mirageyep.personalagent.feature.threads.NoteHitUi
import io.github.mirageyep.personalagent.feature.threads.ThreadDetailsContent
import io.github.mirageyep.personalagent.feature.threads.ThreadDetailsUi
import io.github.mirageyep.personalagent.feature.threads.ThreadRowUi
import io.github.mirageyep.personalagent.feature.threads.ThreadsActions
import io.github.mirageyep.personalagent.feature.threads.ThreadsScreen
import io.github.mirageyep.personalagent.feature.threads.ThreadsUiState
import io.github.mirageyep.personalagent.feature.today.TodaySettingsActions
import io.github.mirageyep.personalagent.feature.today.TodaySettingsScreen
import io.github.mirageyep.personalagent.feature.today.TodaySettingsState
import io.github.mirageyep.personalagent.navigation.HomeHost
import io.github.mirageyep.personalagent.navigation.SidePageState
import io.github.mirageyep.personalagent.testing.assertEverythingIsLabelled
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Roborazzi goldens in app/src/test/screenshots/. Record with `./gradlew recordRoborazziDebug`,
 * check with `./gradlew verifyRoborazziDebug`. Look at the PNGs after recording.
 */
@RunWith(AndroidJUnit4::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = PHONE)
class ScreenshotTest {
    @get:Rule
    val composeRule = createComposeRule()

    private fun snap(
        name: String,
        darkTheme: Boolean = false,
        fontScale: Float? = null,
        content: @Composable () -> Unit
    ) {
        composeRule.setContent {
            CupcakeTheme(darkTheme = darkTheme, reduceMotion = true) {
                if (fontScale == null) {
                    content()
                } else {
                    CompositionLocalProvider(
                        LocalDensity provides Density(LocalDensity.current.density, fontScale),
                        content = content
                    )
                }
            }
        }
        composeRule.assertEverythingIsLabelled(name)
        composeRule.onRoot().captureRoboImage("src/test/screenshots/$name.png", roborazziOptions = Options)
    }

    /** Home as the app shows it, in its host. */
    @Composable
    private fun Today(state: TodayUiState) = HomeHost { TodayScreen(state) }

    /** The chats as the app shows them: on their page, which covers Home. */
    @Composable
    private fun Threads(state: ThreadsUiState) = HomeHost(
        chatsState = remember { SidePageState(open = true) },
        chats = { ThreadsScreen(state, ThreadsActions(), selected = "1") }
    ) { TodayScreen(today.copy(modelName = "Claude Sonnet 5.5", needsProvider = false)) }

    /** The tasks as the app shows them: on their page, which covers Home from the other side. */
    @Composable
    private fun Tasks(state: TasksUiState) = HomeHost(
        tasksState = remember { SidePageState(open = true) },
        tasks = { TasksScreen(state, TasksActions()) }
    ) { TodayScreen(today) }

    @Composable
    private fun Memory(state: MemoryUiState) = MemoryScreen(state, MemoryActions())

    private val today = TodayUiState(greeting = Greeting.Evening)
    private val threads =
        listOf(
            ThreadRowUi("1", "Half-marathon plan", "21:40"),
            ThreadRowUi("2", "Gift ideas for Mom, who likes ceramics and long walks by the sea", "Dec 11"),
            ThreadRowUi("3", "周末计划", "Dec 9")
        )
    private val threadList =
        ThreadsUiState(
            groups =
                listOf(
                    ThreadGroup.PINNED to listOf(ThreadRowUi("0", "Packing list", "Nov 30", "Passport, charger, book")),
                    ThreadGroup.TODAY to listOf(threads[0].copy(snippet = "Sure. This keeps your rest day on Monday.")),
                    ThreadGroup.LAST_7_DAYS to
                        listOf(
                            threads[1].copy(snippet = "A small studio in Lyon makes hand-thrown mugs you could visit"),
                            threads[2].copy(snippet = "周日多云，适合跑步。")
                        )
                )
        )
    private val todaySettings =
        TodaySettingsState(
            loading = false,
            day = true,
            dayText = true,
            dayHelper = "Claude Haiku 4.5",
            dayTextCost = 0.068,
            moments = true,
            hiddenDays = 2,
            journal = true,
            helper = "Claude Haiku 4.5",
            summaryCost = 0.028
        )
    private val memories =
        MemoryUiState(
            review =
                listOf(
                    MemoryUi(
                        "r",
                        "User moved to Lyon",
                        MemoryType.FACT,
                        "Dec 13",
                        replaces = listOf("User lives in Berlin")
                    )
                ),
            shown =
                listOf(
                    MemoryUi("1", "Answer in short sentences", MemoryType.INSTRUCTION, "Dec 1", pinned = true),
                    MemoryUi(
                        "2",
                        "User trains for a half marathon in April, with long runs on Sunday",
                        MemoryType.GOAL,
                        "Dec 12",
                        sourceConversationId = "c"
                    ),
                    MemoryUi("3", "User is allergic to peanuts", MemoryType.FACT, "Dec 9", sensitive = true),
                    MemoryUi("4", "妹妹 Mia 住在里昂", MemoryType.PERSON, "Dec 2")
                ),
            total = 4,
            archivedCount = 2
        )
    private val tidied =
        TidiedUi(
            "run",
            "Dec 27, 2026",
            listOf(
                TidiedChangeUi("1", "User lives in Munich", listOf("User lives in Berlin")),
                TidiedChangeUi("2", "User has a dog called Rex", listOf("User has a dog", "User's dog is called Rex"))
            )
        )
    private val settings = SettingsUiState(appLanguage = null, canChangeLanguage = true, versionName = "0.1.0")

    @Test
    fun today_light() = snap("today_light") { Today(today) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun today_dark() = snap("today_dark", darkTheme = true) { Today(today) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun today_zh() = snap("today_zh") { Today(today) }

    @Test
    fun today_fontScale2() = snap("today_font2x", fontScale = 2f) { Today(today) }

    private val ready =
        today.copy(
            userName = "Alex",
            modelName = "Claude Sonnet 5.5",
            efforts = listOf(ReasoningEffort.LOW, ReasoningEffort.MEDIUM, ReasoningEffort.HIGH),
            effort = ReasoningEffort.HIGH,
            personaName = "Companion",
            needsProvider = false
        )

    @Test
    fun today_ready() = snap("today_ready") { Today(ready) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun today_ready_dark() = snap("today_ready_dark", darkTheme = true) { Today(ready) }

    /** A page on its way has an edge, although it has the color of the one below. */
    @Composable
    private fun Halfway() = Surface {
        HomeHost(
            chatsState = remember { SidePageState(open = false).apply { dragBy(0.45f) } },
            chats = { ThreadsScreen(threadList, ThreadsActions()) }
        ) { TodayScreen(ready) }
    }

    @Test
    fun chats_halfway() = snap("chats_halfway") { Halfway() }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun chats_halfway_dark() = snap("chats_halfway_dark", darkTheme = true) { Halfway() }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun today_ready_zh() = snap("today_ready_zh") { Today(ready.copy(userName = "小林")) }

    @Test
    fun today_busy() = snap("today_busy") {
        Today(
            ready.copy(
                personaGreeting = "How did the run go?",
                incognito = true,
                terminal = true,
                draftFiles = DraftFiles(listOf(TextFile("plan.md", "text/markdown", "# Week 12\n".repeat(40))))
            )
        )
    }

    private val dayStart = 1_798_416_000_000L

    /** 28 Dec 2026 in UTC. */
    private fun clock(hour: Int, minute: Int) = dayStart + (hour * 60 + minute) * 60_000L

    private val withDay =
        ready.copy(
            journal = true,
            day =
                DayList(
                    LocalDate.of(2026, 12, 28),
                    ZoneId.of("UTC"),
                    listOf(
                        DayLine.Due("Water the plants", clock(8, 0), missed = true),
                        DayLine.Due("Call Ana about the concert tickets", clock(19, 30), missed = false),
                        DayLine.Due("Take out the paper", clock(20, 0), missed = false),
                        DayLine.Result("Morning news", clock(7, 31), failed = false, chatId = null, messageId = null),
                        DayLine.Result("Flight prices", clock(7, 0), failed = true, chatId = null, messageId = null),
                        DayLine.Goal("User trains for a half marathon in April")
                    ),
                    more = 2,
                    until = clock(19, 30)
                ),
            moments =
                listOf(
                    Moment(
                        LocalDate.of(2025, 12, 28),
                        years = 1,
                        months = 0,
                        text = "Mia and I walked along the river until the lights came on. We should do that more."
                    )
                ),
            brief = BriefUi("Call Ana about the concert tickets at 7:30 PM, and take out the paper at 8:00 PM.")
        )

    @Test
    fun today_day() = snap("today_day") { Today(withDay) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun today_day_dark() = snap("today_day_dark", darkTheme = true) { Today(withDay) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun today_day_zh() = snap("today_day_zh") { Today(withDay.copy(userName = "小林")) }

    @Test
    fun today_day_writing() = snap("today_day_writing") { Today(withDay.copy(brief = BriefUi(writing = true))) }

    @Test
    fun today_day_fontScale2() = snap("today_day_font2x", fontScale = 2f) { Today(withDay) }

    private val tasks =
        TasksUiState(
            loading = false,
            tasks =
                listOf(
                    TaskUi(
                        "1",
                        "Fix the failing tests",
                        "~/cupcake/todo-app",
                        TaskState.WAITING,
                        steps = 6,
                        recent =
                            listOf(
                                tool("a", CodingTools.READ_FILE, "src/app.ts", ToolState.DONE, ToolRunStatus.OK),
                                tool("b", CodingTools.EDIT_FILE, "src/app.ts", ToolState.DONE, ToolRunStatus.OK),
                                tool("c", CodingTools.RUN_SHELL, "npm test", ToolState.DONE, ToolRunStatus.OK, 1),
                                tool("d", CodingTools.RUN_SHELL, "npm install --save-dev vitest", ToolState.WAITING)
                            ),
                        activeAt = 0
                    ),
                    TaskUi(
                        "2",
                        "整理照片文件夹",
                        "~/cupcake/photos",
                        TaskState.DONE,
                        steps = 3,
                        recent =
                            listOf(
                                tool("e", CodingTools.LIST_DIR, ".", ToolState.DONE, ToolRunStatus.OK),
                                tool(
                                    "f",
                                    CodingTools.RUN_SHELL,
                                    "mkdir -p 2026/12 && mv IMG_* 2026/12/",
                                    ToolState.DONE,
                                    ToolRunStatus.OK,
                                    0
                                ),
                                tool("g", CodingTools.RUN_SHELL, "rm -rf old", ToolState.DONE, ToolRunStatus.DENIED)
                            ),
                        activeAt = 0
                    ),
                    TaskUi("3", null, "~/cupcake", TaskState.IDLE, steps = 0, recent = emptyList(), activeAt = 0)
                )
        )

    private fun tool(
        id: String,
        name: String,
        target: String,
        state: ToolState,
        status: ToolRunStatus? = null,
        exit: Int? = null
    ) = ToolUi(id, name, CodingTools.kinds.getValue(name), target, state, status, exitCode = exit)

    private val withReminders =
        tasks.copy(
            reminders =
                listOf(
                    ReminderRowUi(
                        "r1",
                        "Call Mom",
                        1_766_484_000_000,
                        "Asia/Shanghai",
                        missed = false,
                        conversationId = "1"
                    ),
                    ReminderRowUi(
                        "r2",
                        "Take the cake out",
                        1_766_131_200_000,
                        "UTC",
                        missed = true,
                        conversationId = null
                    )
                ),
            notificationsOn = false
        )

    @Test
    fun tasks_reminders() = snap("tasks_reminders") { Tasks(withReminders.copy(notificationsOn = true)) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun tasks_reminders_zh() = snap("tasks_reminders_zh") { Tasks(withReminders) }

    private val withScheduled =
        withReminders.copy(
            scheduled =
                listOf(
                    ScheduledUi(
                        "s1",
                        "Morning news",
                        Recurrence.parse("weekly 1234567 07:30"),
                        next = 1_798_443_000_000,
                        zoneId = "UTC",
                        chatId = "1"
                    ),
                    ScheduledUi(
                        "s2",
                        "Prices of flights to Lisbon",
                        Recurrence.parse("weekly 25 18:00"),
                        next = 1_798_567_200_000,
                        zoneId = "UTC",
                        problem = TaskResult.REFUSED
                    ),
                    ScheduledUi(
                        "s3",
                        "Weekly reflection",
                        Recurrence.parse("weekly 7 18:00"),
                        running = true,
                        zoneId = "UTC"
                    ),
                    ScheduledUi(
                        "s4",
                        "月末总结",
                        Recurrence.parse("monthly 31 20:00"),
                        paused = true,
                        zoneId = "UTC",
                        problem = TaskResult.FAILED
                    )
                )
        )

    @Test
    fun tasks_scheduled() = snap("tasks_scheduled") { Tasks(withScheduled) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun tasks_scheduled_dark() = snap("tasks_scheduled_dark", darkTheme = true) { Tasks(withScheduled) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun tasks_scheduled_zh() = snap("tasks_scheduled_zh") { Tasks(withScheduled) }

    @Composable
    private fun TaskEditor(journal: Boolean = false) = TaskEditorScreen(
        TaskEditorState(
            loading = false,
            isNew = false,
            draft =
                ScheduledTask(
                    "s2",
                    "Prices of flights to Lisbon",
                    "Look at https://flights.example.com/lisbon and tell me what a weekend in March costs.",
                    "weekly 25 18:00",
                    createdAt = 0,
                    updatedAt = 0,
                    inJournal = journal,
                    run = TaskRun(lastCostUsd = 0.0213)
                ),
            schedule = ScheduleDraft.of(Recurrence.parse("weekly 25 18:00")),
            target = TargetChoice(personas.first().id, null, null, personas),
            journal = journal,
            cost = TaskCost(0.011, 0.11, 0.97)
        ),
        TaskEditorActions()
    )

    @Test
    @Config(qualifiers = "w411dp-h1000dp-xhdpi")
    fun task_editor() = snap("task_editor") { TaskEditor() }

    @Test
    @Config(qualifiers = "w411dp-h1000dp-xhdpi")
    fun task_editor_journal() = snap("task_editor_journal") { TaskEditor(journal = true) }

    @Test
    @Config(qualifiers = "zh-rCN-w411dp-h1000dp-xhdpi")
    fun task_editor_zh() = snap("task_editor_zh") { TaskEditor() }

    @Test
    fun task_editor_fontScale2() = snap("task_editor_font2x", fontScale = 2f) { TaskEditor() }

    private val checkIns =
        CheckInsState(
            loading = false,
            checkIn = true,
            reflection = ScheduledTask("r", "", "", "weekly 7 18:00", createdAt = 0, updatedAt = 0)
        )

    @Test
    fun checkins() = snap("checkins") { CheckInsScreen(checkIns, CheckInsActions()) }

    /** Before there is a reflection, and when no question can come. */
    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun checkins_zh() = snap("checkins_zh") {
        val late = checkIns.copy(checkInAt = LocalTime.of(22, 30), reflection = null, notificationsOn = false)
        CheckInsScreen(late, CheckInsActions())
    }

    @Test
    fun sent_file() = snap("sent_file") {
        val week =
            """
            # The user's last 7 days

            Sun, 20 Dec 2026 to Sun, 27 Dec 2026, collected by the Cupcake app.

            ## Messages by chat

            ### 跑步计划

            - Mon, 21 Dec 08:12: I ran 5 km today and my knee hurts a little when I walk down the stairs.
            - Wed, 23 Dec 19:40: 今天跑了十公里！
            """.trimIndent()
        val file = TextFile("week.md", "text/markdown", week)
        Surface {
            Column {
                SentFiles(listOf(file), onOpen = {}, Modifier.fillMaxWidth().padding(16.dp))
                FileContent(file)
            }
        }
    }

    @Test
    fun reminder_sheet() = snap("reminder_sheet") {
        Surface {
            ReminderSheetContent(
                withReminders.reminders.first().copy(repeat = Recurrence.parse("weekly 2 10:00")),
                ZoneId.of("UTC"),
                full = false,
                onSave = { _, _, _ -> },
                onOpenChat = {},
                now = { Instant.ofEpochMilli(1_766_131_200_000) }
            )
        }
    }

    @Test
    fun tasks_empty() = snap("tasks_empty") { Tasks(TasksUiState(loading = false)) }

    @Test
    fun tasks_list() = snap("tasks_list") { Tasks(tasks) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun tasks_dark() = snap("tasks_dark", darkTheme = true) { Tasks(tasks) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun tasks_zh() = snap("tasks_zh") { Tasks(tasks) }

    @Test
    fun threads_light() = snap("threads_light") { Threads(ThreadsUiState()) }

    @Test
    fun threads_journal() = snap("threads_journal") {
        val chat = ThreadRowUi("j", "Journal", "21:52", "Mia called. We will bake together on Sunday.")
        Threads(threadList.copy(journal = JournalRowUi("Journal", chat)))
    }

    private val threadDetails =
        ThreadDetailsUi(
            id = "2",
            title = "Gift ideas for Mom, who likes ceramics and long walks by the sea",
            created = "Dec 9, 2026, 8:15 PM",
            lastMessage = "Dec 11, 2026, 9:02 AM",
            model = "Claude Opus 5.6",
            effort = "xhigh",
            persona = "Coach"
        )

    @Composable
    private fun Details(details: ThreadDetailsUi) = Surface {
        ThreadDetailsContent(details, ThreadsActions(), onRename = {}, close = {})
    }

    @Test
    fun thread_details() = snap("thread_details") { Details(threadDetails) }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    fun thread_details_dark() = snap("thread_details_dark", darkTheme = true) {
        Details(threadDetails.copy(pinned = true, incognito = true))
    }

    @Test
    fun thread_details_fontScale2() = snap("thread_details_font2x", fontScale = 2f) { Details(threadDetails) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun thread_details_zh() = snap("thread_details_zh") {
        Details(
            ThreadDetailsUi(
                id = "j",
                title = "日记",
                created = "2026年12月1日 21:40",
                lastMessage = "2026年12月28日 21:52",
                model = "Claude Haiku 5.5",
                persona = "教练",
                journal = true
            )
        )
    }

    @Test
    fun journal_summary_sheet() = snap("journal_summary_sheet") {
        Surface {
            SummaryContent(
                SummaryUi(
                    "Autumn 2026\n\nUser started to run with Mia, their neighbor, on 14 Sep 2026, and found it hard " +
                        "at first.\n\nNovember 2026\n\nUser decided to change jobs and wrote to two bakeries. The " +
                        "talk on 20 Nov 2026 went well.",
                    through = 1_796_000_000_000,
                    beforeId = null
                ),
                onSave = {}
            )
        }
    }

    @Test
    fun today_settings() = snap("today_settings") { TodaySettingsScreen(todaySettings, TodaySettingsActions()) }

    @Test
    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    fun today_settings_widgets() = snap("today_settings_widgets") {
        TodaySettingsScreen(TodaySettingsState(loading = false, widgetGoals = true), TodaySettingsActions())
    }

    @Test
    @Config(qualifiers = "w360dp-h1400dp-xhdpi")
    fun today_settings_widgets_by_hand() = snap("today_settings_widgets_by_hand") {
        TodaySettingsScreen(TodaySettingsState(loading = false), TodaySettingsActions(), canAddWidgets = false)
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun today_settings_zh() = snap("today_settings_zh") { TodaySettingsScreen(todaySettings, TodaySettingsActions()) }

    @Test
    fun threads_list() = snap("threads_list") { Threads(threadList) }

    @Test
    @Config(qualifiers = "w411dp-h891dp-night-xhdpi")
    fun threads_dark() = snap("threads_dark", darkTheme = true) { Threads(threadList) }

    private fun marked(text: String, typed: String) = Snippets.around(text, SearchQuery.of(typed)!!)

    private val found =
        ThreadsUiState(
            query = "long run",
            groups = threadList.groups,
            found =
                FoundUi(
                    "long run",
                    severalWords = true,
                    threads =
                        listOf(ThreadRowUi("4", "First long run in the snow", "Dec 2", marks = listOf(6..9, 11..13))),
                    notes =
                        listOf(
                            NoteHitUi(
                                "n",
                                "Running shoes",
                                listOf(0..2),
                                marked("Good for a long run, up to 30 km. Size 43.", "long run"),
                                "Nov 30"
                            )
                        ),
                    messages =
                        listOf(
                            HitUi(
                                "1",
                                "m",
                                "Half-marathon plan",
                                marked(
                                    "Sure. This keeps your rest day and moves the **long run** to Sunday.",
                                    "long run"
                                ),
                                "21:40"
                            )
                        ),
                    more = true
                )
        )

    @Test
    fun threads_search() = snap("threads_search") { Threads(found) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun threads_search_dark() = snap("threads_search_dark", darkTheme = true) { Threads(found) }

    @Test
    fun threads_search_fontScale2() = snap("threads_search_font2x", fontScale = 2f) { Threads(found) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun threads_search_zh() = snap("threads_search_zh") {
        val hit = HitUi("1", "m", "周末去哪儿", marked("上海周六的**天气**不错，适合去公园。", "上海 天气"), "21:40")
        Threads(
            ThreadsUiState(
                query = "上海 天气",
                groups = threadList.groups,
                found = FoundUi("上海 天气", true, messages = listOf(hit))
            )
        )
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun threads_search_empty() = snap("threads_search_empty") {
        Threads(ThreadsUiState(query = "上海天气", groups = threadList.groups, found = FoundUi("上海天气", tip = true)))
    }

    @Test
    fun memory_light() = snap("memory_light") { Memory(memories) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun memory_dark() = snap("memory_dark", darkTheme = true) { Memory(memories) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun memory_empty_zh() = snap("memory_empty_zh") { Memory(MemoryUiState()) }

    @Test
    fun life_map() = snap("life_map") { Map() }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun life_map_dark() = snap("life_map_dark", darkTheme = true) { Map() }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun life_map_zh() = snap("life_map_zh") { Map() }

    @Test
    fun life_map_fontScale2() = snap("life_map_font2x", fontScale = 2f) { Map() }

    @Test
    fun life_map_sources() = snap("life_map_sources") { Surface { SourcesContent(memories.shown.take(2), {}) } }

    @Test
    fun life_map_start() = snap("life_map_start") { Map(LifeMapData(loading = false)) }

    @Test
    @Config(qualifiers = WIDE)
    fun wide_life_map() {
        val written = mutableStateOf(lifeMap)
        val text = "You have a dog called Rex."
        val from = hasText("Answer in short sentences")
        composeRule.setContent {
            CupcakeTheme(reduceMotion = true) {
                LifeMapScreen(written.value, HelperCost("Claude Haiku 5.5", 0.0185), memories.shown, MemoryActions(), {
                })
            }
        }
        composeRule.onNodeWithText("Tap a sentence to see here which memories it was made from.").assertExists()
        composeRule.onNodeWithText(text).performClick()
        composeRule.onNodeWithText(text).assertIsSelected()
        composeRule.onNode(from).assertExists()
        composeRule.assertEverythingIsLabelled("wide_life_map")
        composeRule.onRoot().captureRoboImage("src/test/screenshots/wide_life_map.png", roborazziOptions = Options)
        // A new map: what was open is not there any more.
        written.value = lifeMap.copy(view = lifeMap.view?.copy(createdAt = dayStart + 1))
        composeRule.waitForIdle()
        composeRule.onNode(from).assertDoesNotExist()
    }

    @Composable
    private fun Map(data: LifeMapData = lifeMap) =
        LifeMapScreen(data, HelperCost("Claude Haiku 5.5", 0.0185), emptyList(), MemoryActions(), {})

    private val lifeMap =
        LifeMapData(
            loading = false,
            view =
                LifeMapView(
                    listOf(
                        lifePage(
                            LifeTopic.PEOPLE,
                            "Your sister Mia lives in Lyon and visits every summer.",
                            "You have a dog called Rex."
                        ),
                        lifePage(LifeTopic.WORK, "You lead a small team of developers."),
                        lifePage(LifeTopic.PLANS, "You are training for a half marathon in April.")
                    ),
                    "Claude Haiku 5.5",
                    dayStart,
                    changed = true
                )
        )

    private fun lifePage(topic: LifeTopic, vararg texts: String) =
        LifePage(topic, texts.map { LifeSentence(it, listOf("1")) }, "Claude Haiku 5.5", dayStart)

    @Test
    fun meaning() = snap("meaning") { Meaning() }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun meaning_zh() = snap("meaning_zh") { Meaning() }

    @Composable
    private fun Meaning() = MeaningScreen(
        MeaningState(
            loading = false,
            providers =
                listOf(
                    MeaningProvider(
                        "p",
                        "OpenAI",
                        listOf(
                            MeaningOption("p", "text-embedding-3-small", "text-embedding-3-small", 0.002),
                            MeaningOption("p", "text-embedding-3-large", "text-embedding-3-large", 0.013)
                        )
                    ),
                    MeaningProvider("o", "Ollama", listOf(MeaningOption("o", "embeddinggemma", "EmbeddingGemma", 0.0)))
                ),
            chosen = "p" to "text-embedding-3-small",
            ready = 41 to 42,
            tested = "o" to "embeddinggemma",
            problem = MeaningTest.Weak
        ),
        { _, _ -> },
        {}
    )

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun memory_settings() = snap("memory_settings") {
        MemorySettingsScreen(
            AppSettings(memoryTidy = true),
            MemorySettingsActions(),
            helper = HelperCost("Claude Haiku 5.5", 0.0024),
            hasMap = true,
            tidying = MemoryTidier.State.Done(changes = 3, waiting = 1, left = 12)
        )
    }

    @Test
    fun memory_tidied() = snap("memory_tidied") {
        Memory(memories.copy(review = emptyList(), tidied = tidied, lifeMap = true))
    }

    @Test
    fun memory_tidy_sheet() = snap("memory_tidy_sheet") { Surface { TidiedContent(tidied, {}) } }

    @Test
    fun memory_review_merge() = snap("memory_review_merge") {
        val replaces = listOf("User has a dog", "User's dog is called Rex")
        Memory(memories.copy(review = listOf(MemoryUi("r", "User has a dog called Rex", replaces = replaces))))
    }

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun profile() = snap("profile") {
        ProfileScreen(
            UserProfile(preferredName = "Alex", pronouns = "they/them", location = "Berlin"),
            onChange = {},
            deviceZone = ZoneId.of("Europe/Berlin")
        )
    }

    private val personas = BuiltinPersonas.all(0)

    @Test
    fun personas_light() = snap("personas_light") {
        PersonasScreen(PersonasData(personas, personas.first().id), PersonasActions())
    }

    @Test
    @Config(qualifiers = "w411dp-h1200dp-xhdpi")
    fun persona_editor() = snap("persona_editor") {
        PersonaEditorScreen(PersonaEditorState(false, false, personas.last(), true), {}, {}, {})
    }

    @Test
    fun persona_picker() = snap("persona_picker") {
        Surface { PersonaPickerContent(personas, personas.first().id, {}, {}) }
    }

    private val modes =
        listOf(
            ModeUi("1", "Deep work", "Coder", "Claude Opus 5.5", effort = ReasoningEffort.HIGH, current = true),
            ModeUi("2", "Quick answers", model = "Claude Haiku 5.5", modelOff = true),
            ModeUi("3", "Everyday")
        )

    @Test
    fun modes() = snap("modes") { ModesScreen(ModesData(false, modes), ModesActions()) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun modes_zh() = snap("modes_zh") { ModesScreen(ModesData(false, modes), ModesActions()) }

    @Test
    fun modes_empty() = snap("modes_empty") { ModesScreen(ModesData(loading = false), ModesActions()) }

    @Composable
    private fun ModeEditor() {
        val levels =
            ModelCapabilities(
                reasoning = true,
                reasoningEfforts = listOf(ReasoningEffort.LOW, ReasoningEffort.HIGH, ReasoningEffort.MAX)
            )
        ModeEditorScreen(
            ModeEditorState(
                loading = false,
                isNew = false,
                draft =
                    ChatMode("1", "Deep work", personas.last().id, "o", ReasoningEffort.HIGH, 0, 0, 0),
                changed = true,
                personas = personas,
                models = listOf(ModelChoice("o", "Claude Opus 5.5", "Anthropic", "1M · $4/$20", levels, off = true))
            ),
            ModeEditorActions()
        )
    }

    @Test
    fun mode_editor() = snap("mode_editor") { ModeEditor() }

    @Test
    fun mode_editor_fontScale2() = snap("mode_editor_font2x", fontScale = 2f) { ModeEditor() }

    @Test
    fun settings_light() = snap("settings_light") {
        SettingsScreen(settings, onOpen = {}, gallery = true)
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun settings_zh() = snap("settings_zh") {
        SettingsScreen(settings, onOpen = {}, gallery = true)
    }

    @Test
    fun settings_fontScale2() = snap("settings_font2x", fontScale = 2f) {
        SettingsScreen(settings, onOpen = {}, gallery = true)
    }

    @Composable
    private fun Locked(state: LockUiState = LockUiState()) = Surface { LockScreen(state, {}, {}) }

    @Test
    fun lock_screen() = snap("lock_screen") { Locked() }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun lock_screen_dark() = snap("lock_screen_dark", darkTheme = true) { Locked() }

    @Test
    fun lock_screen_fontScale2() = snap("lock_screen_font2x", fontScale = 2f) {
        Locked(LockUiState(problem = "Too many attempts. Try again later."))
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun lock_screen_gone_zh() = snap("lock_screen_gone_zh") { Locked(LockUiState(gone = true)) }

    @Test
    fun lock_settings() = snap("lock_settings") {
        AppLockScreen(AppSettings(appLock = true), LockUiState(), AppLockActions(), blocksScreenshots = true)
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun lock_settings_zh() = snap("lock_settings_zh") {
        AppLockScreen(AppSettings(appLock = true, appLockAfter = 5), LockUiState(), AppLockActions())
    }

    /** Many models from several providers, as in the sheet of "Helper model". */
    private val helperChoices =
        listOf(Choice(null, "Automatic", "A small model from the provider each chat uses")) +
            listOf(
                ModelChoice("1", "Claude Sonnet 5.5", "Anthropic", "1M · $2/$10"),
                ModelChoice("2", "Claude Haiku 5.5", "Anthropic", "1M · $0.1/$0.5"),
                ModelChoice("3", "DeepSeek Flash", "DeepSeek"),
                ModelChoice("4", "DeepSeek V4 Pro", "DeepSeek"),
                ModelChoice("5", "qwen3-30b", "Home Ollama", "33K")
            ).map { it.toChoice() } +
            (6..12).map {
                ModelChoice("$it", "Vendor: A model with a rather long name $it", "OpenRouter", "262K").toChoice()
            }

    @Composable
    private fun HelperSheet() = Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        ChoiceSheetContent("Helper model", helperChoices, "2", onSelect = {}, about = "What it is for, in a sentence.")
    }

    @Test
    fun choice_sheet() = snap("choice_sheet") { HelperSheet() }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun choice_sheet_dark() = snap("choice_sheet_dark", darkTheme = true) { HelperSheet() }

    @Test
    fun choice_sheet_fontScale2() = snap("choice_sheet_font2x", fontScale = 2f) { HelperSheet() }

    @Test
    fun memory_fontScale2() = snap("memory_font2x", fontScale = 2f) { Memory(memories) }

    @Test
    fun threads_fontScale2() = snap("threads_font2x", fontScale = 2f) { Threads(threadList) }

    @Test
    fun appearance() = snap("appearance") { AppearanceScreen(AppSettings(textScale = 1.15f), {}) }

    @Test
    fun chat_settings() = snap("chat_settings") { ChatSettingsScreen(AppSettings(), {}) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun chat_settings_zh() = snap("chat_settings_zh") { ChatSettingsScreen(AppSettings(), {}) }

    @Composable
    private fun PromptCacheSheet() = Surface(color = MaterialTheme.colorScheme.surfaceContainerLow) {
        ChoiceSheetContent(
            stringResource(R.string.chat_settings_cache),
            promptCacheChoices(),
            PromptCacheMode.ONE_HOUR,
            onSelect = {},
            about = stringResource(R.string.chat_settings_cache_summary)
        )
    }

    @Test
    fun prompt_cache_sheet() = snap("prompt_cache_sheet") { PromptCacheSheet() }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun prompt_cache_sheet_zh() = snap("prompt_cache_sheet_zh") { PromptCacheSheet() }

    @Test
    fun data_light() = snap("data_light") { DataScreen(false, true, {}, true, {}, {}, {}, {}) }

    @Test
    fun passphrase_new() = snap("passphrase_new") { NewPassphrase() }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun passphrase_new_zh() = snap("passphrase_new_zh") { NewPassphrase(repeat = "four random word") }

    @Test
    fun passphrase_new_fontScale2() = snap("passphrase_new_font2x", fontScale = 2f) { NewPassphrase(repeat = "five") }

    @Composable
    private fun NewPassphrase(repeat: String = "four random words") = Surface {
        PassphraseContent(
            PassphraseAsk.NEW,
            busy = false,
            onSubmit = {},
            onCancel = {},
            initialText = "four random words",
            initialRepeat = repeat
        )
    }

    @Test
    fun passphrase_open_wrong() = snap("passphrase_open_wrong") {
        Surface {
            PassphraseContent(
                PassphraseAsk.OPEN_WRONG,
                busy = false,
                onSubmit = {},
                onCancel = {},
                initialText = "four random words"
            )
        }
    }

    private val backup =
        RestorePreview(
            exportedAt = Instant.parse("2026-12-13T18:30:00Z"),
            threads = 12,
            memories = 1,
            personas = 2,
            images = 0,
            providers = listOf("Anthropic" to "api.anthropic.com", "Ollama" to "192.168.1.20:11434"),
            replaceSettings = true
        )

    @Test
    fun restore_light() = snap("restore_light") {
        Surface { RestoreContent(backup, {}, {}, {}, zone = ZoneId.of("UTC")) }
    }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun restore_zh() = snap("restore_zh") { Surface { RestoreContent(backup, {}, {}, {}, zone = ZoneId.of("UTC")) } }

    @Test
    fun restore_fontScale2() = snap("restore_font2x", fontScale = 2f) {
        Surface { RestoreContent(backup, {}, {}, {}, zone = ZoneId.of("UTC")) }
    }

    /** The whole page: people should be able to review every section. */
    @Test
    @Config(qualifiers = "w411dp-h2200dp-xhdpi")
    fun privacy() = snap("privacy") { PrivacyScreen() }

    @Test
    fun licenses() = snap("licenses") {
        LicensesScreen(
            listOf(
                ThirdParty("AndroidX and Jetpack Compose", "Apache-2.0", "Apache-2.0.txt", emptyList()),
                ThirdParty("Inter", "OFL-1.1", "OFL-inter.txt", emptyList())
            ),
            text = null,
            onOpen = {}
        )
    }

    private fun preset(name: String, url: String, local: Boolean = false) = ProviderPreset(
        id = name,
        name = name,
        category = "",
        apiFormat = ApiFormat.OPENAI_CHAT,
        baseUrl = url,
        auth = PresetAuth(AuthScheme.BEARER),
        isLocal = local
    )

    private val connect =
        OnboardingUiState(
            step = OnboardingStep.CONNECT,
            presets =
                listOf(
                    preset("Anthropic", "https://api.anthropic.com"),
                    preset("OpenAI", "https://api.openai.com/v1"),
                    preset("Ollama (LAN)", "http://192.168.1.10:11434/v1", local = true)
                )
        )

    @Test
    fun onboarding_welcome() = snap("onboarding_welcome") { OnboardingScreen(OnboardingUiState(), OnboardingActions()) }

    @Test
    @Config(qualifiers = "zh-rCN-$PHONE")
    fun onboarding_welcome_zh() = snap("onboarding_welcome_zh") {
        OnboardingScreen(OnboardingUiState(), OnboardingActions())
    }

    @Test
    fun onboarding_welcome_fontScale2() = snap("onboarding_welcome_font2x", fontScale = 2f) {
        OnboardingScreen(OnboardingUiState(), OnboardingActions())
    }

    @Test
    fun onboarding_connect() = snap("onboarding_connect") { OnboardingScreen(connect, OnboardingActions()) }

    @Test
    @Config(qualifiers = PHONE_NIGHT)
    fun onboarding_connected_dark() = snap("onboarding_connected_dark", darkTheme = true) {
        OnboardingScreen(
            connect.copy(connected = listOf("Anthropic"), defaultModel = "Claude Sonnet 5.5"),
            OnboardingActions()
        )
    }

    @Test
    fun onboarding_about() = snap("onboarding_about") {
        OnboardingScreen(
            OnboardingUiState(step = OnboardingStep.ABOUT, profile = UserProfile(preferredName = "Alex")),
            OnboardingActions()
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    fun gallery_light() = snap("gallery_light") { GalleryScreen() }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-night-xhdpi")
    fun gallery_dark() = snap("gallery_dark", darkTheme = true) { GalleryScreen() }
}

/** Tolerate tiny anti-aliasing differences between machines (PLAN §9.1). */
private val Options =
    RoborazziOptions(compareOptions = RoborazziOptions.CompareOptions(changeThreshold = 0.01f))

/** Pixel-class phone at xhdpi, to keep goldens readable but small. */
const val PHONE = "w411dp-h891dp-xhdpi"

/** Same phone in dark mode (resource qualifier order puts night before density). */
const val PHONE_NIGHT = "w411dp-h891dp-night-xhdpi"
