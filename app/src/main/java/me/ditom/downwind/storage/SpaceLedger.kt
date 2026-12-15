package me.ditom.downwind.storage

/** What a job needs free, in bytes: in the private cache and in the public Downloads storage. */
internal data class SpaceDemand(val cache: Long, val external: Long)

/**
 * The free space now. [sameVolume] says whether the cache and Downloads storage are one volume: true, false, or null
 * when Android would not say (then both are checked, which is never less strict).
 */
internal data class SpaceReading(val cacheFree: Long, val externalFree: Long, val sameVolume: Boolean?)

/**
 * Space promised to the downloads that are running, so that two of them cannot both pass a check against the same free
 * bytes. Reading the free space, comparing it with the job's demand plus every other job's demand, and recording the
 * reservation are one step under one lock.
 *
 * Deliberately conservative: another job's whole demand is subtracted although it has already used part of it, so a
 * second large download may be refused early, never admitted into space it would not have. A refusal is the ordinary
 * storage failure: the job keeps its data and can be resumed. The ledger lives in memory only; a new process starts
 * with nothing promised.
 *
 * The cache demand of a job covers its inputs, the merged file and the pending copy, so on one volume it is also the
 * whole demand there and the smaller external demand adds nothing; on two volumes each is checked on its own.
 */
internal class SpaceLedger(private val read: () -> SpaceReading?) {
    private val reserved = HashMap<String, SpaceDemand>()

    /** True and recorded when [demand] fits beside every other reservation; false when it does not or space is unknown. */
    @Synchronized
    fun reserve(id: String, demand: SpaceDemand): Boolean {
        val reading = read() ?: return false
        val others = reserved.filterKeys { it != id }.values
        val cacheOthers = others.sumOf { it.cache }
        val externalOthers = others.sumOf { it.external }
        val cacheFits = fits(reading.cacheFree, demand.cache, cacheOthers)
        val externalFits = fits(reading.externalFree, demand.external, externalOthers)
        val fits = if (reading.sameVolume == true) {
            // One volume, one figure: the stricter of the two readings against the whole cache-side demand.
            fits(minOf(reading.cacheFree, reading.externalFree), demand.cache, cacheOthers)
        } else cacheFits && externalFits
        if (fits) reserved[id] = demand
        return fits
    }

    /** Called when the job reports, whatever its outcome. Unknown ids are ignored. */
    @Synchronized
    fun release(id: String) {
        reserved.remove(id)
    }

    @Synchronized
    fun reservations(): Int = reserved.size

    private fun fits(free: Long, own: Long, others: Long) = own >= 0 && others >= 0 && free - others >= own
}
