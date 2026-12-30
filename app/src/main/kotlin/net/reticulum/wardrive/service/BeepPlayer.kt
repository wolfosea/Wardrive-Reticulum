package net.reticulum.wardrive.service

import android.content.Context
import android.media.AudioAttributes
import android.media.SoundPool
import net.reticulum.wardrive.R
import net.reticulum.wardrive.data.model.BuiltInBeeps

/**
 * Plays the app's built-in beeps. A SoundPool keeps the tiny samples in memory so each beep starts at
 * once, and it follows the media volume, which is easier to reach than the ringer volume when the phone
 * is in a pocket or on a dashboard. Call [release] when finished.
 */
class BeepPlayer(context: Context) {
    private val pool = SoundPool.Builder()
        .setMaxStreams(2)
        .setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(AudioAttributes.USAGE_MEDIA)
                .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                .build(),
        )
        .build()
    private val outgoing = pool.load(context, R.raw.beep_out, 1)
    private val incoming = pool.load(context, R.raw.beep_in, 1)
    private val noReply = pool.load(context, R.raw.beep_lost, 1)

    /** Plays the built-in beep named by [uri]; returns false when [uri] is not one of ours. */
    fun play(uri: String): Boolean {
        val id = when (uri) {
            BuiltInBeeps.OUTGOING -> outgoing
            BuiltInBeeps.INCOMING -> incoming
            BuiltInBeeps.NO_REPLY -> noReply
            else -> return false
        }
        pool.play(id, 1f, 1f, 1, 0, 1f)
        return true
    }

    fun release() = pool.release()
}
