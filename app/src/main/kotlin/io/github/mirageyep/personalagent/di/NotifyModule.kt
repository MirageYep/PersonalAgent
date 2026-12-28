package io.github.mirageyep.personalagent.di

import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import io.github.mirageyep.personalagent.data.alarm.AndroidAlarmScheduler
import io.github.mirageyep.personalagent.data.background.BackgroundReplies
import io.github.mirageyep.personalagent.data.notify.AndroidNotifier
import io.github.mirageyep.personalagent.data.widget.Widgets
import io.github.mirageyep.personalagent.domain.notify.Notifier
import io.github.mirageyep.personalagent.domain.reminders.AlarmHandler
import io.github.mirageyep.personalagent.domain.reminders.AlarmScheduler
import io.github.mirageyep.personalagent.domain.reminders.RemindersManager
import io.github.mirageyep.personalagent.domain.schedule.BackgroundWork
import io.github.mirageyep.personalagent.domain.schedule.CheckIns
import io.github.mirageyep.personalagent.domain.schedule.TaskManager
import javax.inject.Singleton

/** Notifications and alarms; replaced in tests by fakes (`testing/TestModules.kt`). */
@Module
@InstallIn(SingletonComponent::class)
abstract class NotifyModule {
    @Binds @Singleton
    abstract fun notifier(impl: AndroidNotifier): Notifier

    @Binds
    abstract fun alarms(impl: AndroidAlarmScheduler): AlarmScheduler
}

/** What keeps work going while no screen shows. */
@Module
@InstallIn(SingletonComponent::class)
abstract class BackgroundModule {
    @Binds
    abstract fun work(impl: BackgroundReplies): BackgroundWork
}

/** One handler per alarm kind. */
@Module
@InstallIn(SingletonComponent::class)
abstract class AlarmHandlersModule {
    @Binds @IntoSet
    abstract fun reminders(impl: RemindersManager): AlarmHandler

    @Binds @IntoSet
    abstract fun tasks(impl: TaskManager): AlarmHandler

    @Binds @IntoSet
    abstract fun checkIns(impl: CheckIns): AlarmHandler

    @Binds @IntoSet
    abstract fun widgets(impl: Widgets): AlarmHandler
}
