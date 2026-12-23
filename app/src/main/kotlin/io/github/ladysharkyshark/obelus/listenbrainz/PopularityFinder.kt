package io.github.ladysharkyshark.obelus.listenbrainz

import io.github.ladysharkyshark.obelus.library.Popularity
import io.github.ladysharkyshark.obelus.library.PopularityDao
import io.github.ladysharkyshark.obelus.musicbrainz.isId
import java.io.IOException
import kotlin.time.Duration.Companion.days
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first

/** The order of an artist's songs changes slowly. */
private val FRESH = 30.days

/** Looks up how popular the songs of the library are. [isAllowed] is asked before each request. */
class PopularityFinder(
    private val dao: PopularityDao,
    private val listenBrainz: ListenBrainz,
    private val isAllowed: Flow<Boolean>,
) {
    /**
     * Asks about new songs, and about those whose answer is old. Throws an [IOException] if
     * ListenBrainz can't be reached, and a [RefusedException] if it doesn't want to answer. What it
     * said so far is kept.
     */
    suspend fun update(now: Long = System.currentTimeMillis()) {
        val ids = dao.toLookUp(before = now - FRESH.inWholeMilliseconds).filter { isId(it) }
        for (group in ids.chunked(ListenBrainz.MAX_IDS)) {
            if (!isAllowed.first()) return
            val listens =
                listenBrainz.listenCounts(group).associate { it.recordingId to it.listens }
            dao.store(group.map { Popularity(it, listens[it] ?: 0, now) })
        }
    }
}
