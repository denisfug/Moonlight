package com.moonlight.android.service

import android.app.Notification
import android.app.PendingIntent
import android.content.Intent
import androidx.annotation.OptIn
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.offline.Download
import androidx.media3.exoplayer.offline.DownloadManager
import androidx.media3.exoplayer.offline.DownloadNotificationHelper
import androidx.media3.exoplayer.offline.DownloadService
import androidx.media3.exoplayer.scheduler.Scheduler
import com.moonlight.android.R
import com.moonlight.android.data.Films
import com.moonlight.android.ui.MainActivity

/** Mantém o download vivo com a tela apagada e mostra o andamento na notificação. */
@OptIn(UnstableApi::class)
class FilmService : DownloadService(77, DEFAULT_FOREGROUND_NOTIFICATION_UPDATE_INTERVAL, "filmes", R.string.films_channel, 0) {
    private val helper by lazy { DownloadNotificationHelper(this, "filmes") }

    override fun getDownloadManager(): DownloadManager = Films.manager(this)

    /** O Android 12 em diante não deixa voltar a baixar com o app fechado, então quem retoma é a abertura do app. */
    override fun getScheduler(): Scheduler? = null

    override fun getForegroundNotification(downloads: MutableList<Download>, notMetRequirements: Int): Notification {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return helper.buildProgressNotification(this, R.drawable.ic_notification, open, null, downloads, notMetRequirements)
    }
}
