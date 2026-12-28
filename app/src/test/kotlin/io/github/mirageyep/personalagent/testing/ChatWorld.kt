package io.github.mirageyep.personalagent.testing

import io.github.mirageyep.personalagent.core.common.Clock
import io.github.mirageyep.personalagent.core.common.IdGenerator
import io.github.mirageyep.personalagent.domain.chat.GenerationCoordinator
import io.github.mirageyep.personalagent.domain.chat.HelperCosts
import io.github.mirageyep.personalagent.domain.chat.StartupGate
import io.github.mirageyep.personalagent.domain.chat.TargetResolver
import io.github.mirageyep.personalagent.domain.chat.ThreadSummarizer
import io.github.mirageyep.personalagent.domain.chat.TitleGenerator
import io.github.mirageyep.personalagent.domain.chat.UtilityModel
import io.github.mirageyep.personalagent.domain.journal.Journal
import io.github.mirageyep.personalagent.domain.memory.ChatMemory
import io.github.mirageyep.personalagent.domain.memory.LifeMapWriter
import io.github.mirageyep.personalagent.domain.memory.MemoryExtractor
import io.github.mirageyep.personalagent.domain.memory.MemoryManager
import io.github.mirageyep.personalagent.domain.memory.MemoryScheduler
import io.github.mirageyep.personalagent.domain.memory.MemoryTidier
import io.github.mirageyep.personalagent.domain.memory.MemoryVectors
import io.github.mirageyep.personalagent.domain.model.AppSettings
import io.github.mirageyep.personalagent.domain.model.BuiltinPersonas
import io.github.mirageyep.personalagent.domain.model.UserProfile
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.schedule.BackgroundWork
import io.github.mirageyep.personalagent.domain.schedule.CheckIns
import io.github.mirageyep.personalagent.domain.schedule.TaskManager
import io.github.mirageyep.personalagent.domain.schedule.TaskRunner
import io.github.mirageyep.personalagent.domain.schedule.WeekDigest
import io.github.mirageyep.personalagent.domain.threads.ThreadActions
import io.github.mirageyep.personalagent.domain.today.BriefWriter
import io.github.mirageyep.personalagent.domain.today.Moments
import kotlinx.coroutines.CoroutineScope

/** Remembers what was asked for; tests run the extractor themselves. */
class FakeMemoryScheduler : MemoryScheduler {
    val scheduled = mutableListOf<String>()
    var cancelled = 0
    var tidying = 0

    override fun schedule(conversationId: String) {
        scheduled += conversationId
    }

    override fun scheduleTidy() {
        tidying++
    }

    override fun cancelAll() {
        cancelled++
        scheduled.clear()
    }
}

/** Keeps the network unless [allowed] says otherwise. */
class FakeBackgroundWork : BackgroundWork {
    var allowed = true

    /** The ids it is kept for right now. */
    val kept = mutableListOf<String>()

    override suspend fun keep(id: String, block: suspend () -> Unit): Boolean {
        if (!allowed) return false
        kept += id
        try {
            block()
        } finally {
            kept -= id
        }
        return true
    }
}

/** The whole chat and memory core on in-memory storage, with a fake gateway. */
class ChatWorld(scope: CoroutineScope, settings: AppSettings = AppSettings(activeModelRef = "m1"), now: () -> Long) {
    val conversations = MemConversations()
    val memories = MemMemories()
    val notes = MemNotes()
    val settings = MemSettings(settings)
    val profile = MemProfile(UserProfile(timeZoneId = "UTC"))
    val usage = MemUsage()
    val providers = MemProviders(testProvider())
    val models = MemModels(testModel())
    val personas = MemPersonas(BuiltinPersonas.all(0))
    val modes = MemModes()
    val gateway = FakeLlmGateway()
    val store = FakeAttachmentStore()
    val scheduler = FakeMemoryScheduler()
    val shell = FakeShellRunner()
    val web = FakeWebPageFetcher()
    val reminderRows = MemReminders()
    val taskRows = MemTasks()
    val alarms = FakeAlarmScheduler()
    val notifier = FakeNotifier()
    val work = FakeBackgroundWork()
    val startup = StartupGate().apply { open() }
    private var next = 0
    private val ids = IdGenerator { "id${next++}" }
    private val clock = Clock { now() }
    private val resolver = TargetResolver(providers, models, personas, this.settings)
    private val catalog = MemCatalog()
    private val utility = UtilityModel(providers, models, this.settings, catalog)
    val costs = HelperCosts(resolver, utility)
    val vectorRows = MemVectors(memories)
    val vectors = MemoryVectors(vectorRows, memories, this.settings, providers, catalog, gateway, ids, scope)
    val manager = MemoryManager(memories, conversations, scheduler, clock, ids)
    val reminders = RemindersManager(reminderRows, alarms, notifier, conversations, profile, clock, ids)
    val extractor =
        MemoryExtractor(
            conversations,
            memories,
            personas,
            this.settings,
            profile,
            resolver,
            utility,
            gateway,
            manager,
            clock
        )
    val tidier =
        MemoryTidier(
            memories,
            this.settings,
            profile,
            resolver,
            utility,
            gateway,
            manager,
            work,
            scheduler,
            vectors,
            clock,
            ids,
            scope
        )
    val lifePages = MemLifeMap()
    val lifeMap =
        LifeMapWriter(
            lifePages,
            memories,
            this.settings,
            profile,
            resolver,
            utility,
            gateway,
            work,
            clock,
            scope
        )
    val coordinator =
        GenerationCoordinator(
            conversations,
            this.settings,
            profile,
            usage,
            resolver,
            gateway,
            TitleGenerator(gateway, conversations, utility),
            ThreadSummarizer(gateway, utility, profile),
            store,
            ChatMemory(memories, conversations, personas, this.settings, scheduler, vectors, clock),
            testToolBox(shell, ids, clock, notes, manager, web, reminders),
            notifier,
            startup,
            clock,
            ids,
            scope
        )
    val briefs = MemBriefs()
    val writer = BriefWriter(briefs, this.settings, profile, resolver, utility, gateway, clock, scope)
    val moments = Moments(conversations, notes)
    val threads = ThreadActions(conversations, coordinator, store, scope)
    val journal = Journal(this.settings, conversations, threads, clock, ids)
    val week = WeekDigest(conversations, memories, reminderRows, notes, profile, clock)
    private val runner = TaskRunner(work, startup, coordinator, conversations, week, journal)
    val tasks = TaskManager(taskRows, alarms, { runner }, notifier, conversations, profile, this.settings, clock, scope)
    val checkIns = CheckIns(this.settings, conversations, profile, alarms, notifier, clock)
}
