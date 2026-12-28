package io.github.wi_wissen.goldfish.classroom

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import io.github.wi_wissen.goldfish.R
import io.github.wi_wissen.goldfish.ui.icon
import io.github.wi_wissen.goldfish.ui.text
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * What a teacher has blocked, as icons in Android's own status bar. Four fit there, those of other apps included, so there
 * are three at most: the internet, the web filter, and one for all others together. Nobody can swipe them away.
 */
class BlockNotes(private val context: Context, private val active: StateFlow<Set<Block>>) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    /** One icon and what it stands for. */
    class Note(val id: Int, val blocks: List<Block>)

    fun follow(scope: CoroutineScope) = scope.launch {
        manager.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.blocks_channel), NotificationManager.IMPORTANCE_LOW))
        active.collect(::show)
    }

    private fun show(blocks: Set<Block>) {
        val notes = notes(blocks)
        (FIRST..FIRST + 2).filter { id -> notes.none { it.id == id } }.forEach(manager::cancel)
        notes.forEach { manager.notify(it.id, build(it)) }
    }

    private fun build(note: Note): Notification {
        val names = note.blocks.map { context.getString(it.text()) }
        val text = context.getString(R.string.blocks_by)
        return Notification.Builder(context, CHANNEL)
            .setSmallIcon(note.blocks.first().icon())
            .setContentTitle(names.joinToString())
            .setContentText(text)
            .setStyle(Notification.BigTextStyle().bigText(if (names.size > 1) names.joinToString("\n") + "\n" + text else text))
            .setOngoing(true)
            .setShowWhen(false)
            .setGroup("$CHANNEL ${note.id}") // Android would make one icon of several
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .build()
    }

    companion object {
        private const val CHANNEL = "blocks"
        private const val FIRST = 20

        fun notes(blocks: Set<Block>): List<Note> = buildList {
            if (Block.INTERNET in blocks) add(Note(FIRST, listOf(Block.INTERNET)))
            if (Block.WEBFILTER in blocks) add(Note(FIRST + 1, listOf(Block.WEBFILTER)))
            val others = Block.entries.filter { it in blocks && it != Block.INTERNET && it != Block.WEBFILTER }
            if (others.isNotEmpty()) add(Note(FIRST + 2, others))
        }
    }
}
