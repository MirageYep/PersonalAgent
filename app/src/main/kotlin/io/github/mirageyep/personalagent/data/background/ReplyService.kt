package io.github.mirageyep.personalagent.data.background

import android.app.Service
import android.app.ServiceStartNotAllowedException
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import android.os.PowerManager
import androidx.core.app.ServiceCompat
import dagger.hilt.android.AndroidEntryPoint
import io.github.mirageyep.personalagent.data.notify.AndroidNotifier
import javax.inject.Inject

/**
 * The foreground service of [BackgroundReplies]. It does no work itself: while it runs, Android leaves Cupcake its
 * network, and the wake lock keeps the phone from sleeping between two pieces of a reply.
 */
@AndroidEntryPoint
class ReplyService : Service() {
    @Inject lateinit var replies: BackgroundReplies

    @Inject lateinit var notifier: AndroidNotifier

    private lateinit var awake: PowerManager.WakeLock
    private var lastStartId = 0

    override fun onCreate() {
        super.onCreate()
        awake = getSystemService(PowerManager::class.java).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
        awake.acquire(MAX_MS)
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        lastStartId = startId
        // Always shown first, even when the reply has just ended: Android closes an app that skips this.
        if (show(replies.needed)) {
            replies.onStarted(this)
        } else {
            replies.onRefused()
            stopSelf()
        }
        // Nothing to come back for after the process died: its replies are marked as interrupted.
        return START_NOT_STICKY
    }

    /** False when Android refuses because today's time for this kind of service is used up. */
    fun show(needed: Needed): Boolean = try {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            if (needed.tasks.isEmpty()) notifier.replying(needed.chats) else notifier.runningTask(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
        true
    } catch (e: ServiceStartNotAllowedException) {
        false
    }

    /** Ends the service, unless Android is about to deliver a newer start. */
    fun finish() = stopSelf(lastStartId)

    /** Android 15+ allows 6 hours a day in the background; opening Cupcake renews them. */
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    override fun onDestroy() {
        replies.onEnded(this)
        if (awake.isHeld) awake.release()
        super.onDestroy()
    }

    private companion object {
        const val NOTIFICATION_ID = 1
        const val WAKE_LOCK_TAG = "Cupcake:reply"

        /** Only a safety net: the lock is released with the service. */
        const val MAX_MS = 6 * 60 * 60 * 1_000L
    }
}
