package dev.bastion.app.data.offline

import dev.bastion.app.data.CachedRead

/** Where the server's answers are kept, per owner (a person on a server). */
interface SavedAnswers {
    fun get(owner: String, key: String): CachedRead?
    fun put(owner: String, key: String, text: String, savedAt: Long)
    fun remove(owner: String, key: String)
    /** Drops what is kept for anyone but [owner]. */
    fun keepOnly(owner: String)
    fun forget(owner: String)
}

/** For tests, which have no database. The app uses [RoomAnswers]. */
class MemoryAnswers : SavedAnswers {
    private val kept = HashMap<Pair<String, String>, CachedRead>()

    override fun get(owner: String, key: String) = kept[owner to key]
    override fun put(owner: String, key: String, text: String, savedAt: Long) {
        kept[owner to key] = CachedRead(text, savedAt)
    }
    override fun remove(owner: String, key: String) { kept.remove(owner to key) }
    override fun keepOnly(owner: String) { kept.keys.removeAll { it.first != owner } }
    override fun forget(owner: String) { kept.keys.removeAll { it.first == owner } }
}
