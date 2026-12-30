package net.reticulum.wardrive.heatmap

import net.reticulum.wardrive.data.local.WardriveSampleEntity

/**
 * Which sessions the signal overlay leaves out. A session is identified by its id and where it came
 * from, the same pair the Sessions list and Delete use, so an imported session that happens to share
 * an id with a recorded one is hidden on its own.
 */
object SessionVisibility {
    fun key(session: Int, source: Int): String = "$session:$source"

    /** The samples the overlay should draw: everything except the sessions in [hidden]. */
    fun visible(samples: List<WardriveSampleEntity>, hidden: Set<String>): List<WardriveSampleEntity> =
        if (hidden.isEmpty()) samples else samples.filter { key(it.session, it.source) !in hidden }
}
