package dev.bastion.app.data.offline

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import dev.bastion.app.data.CachedRead
import java.io.File

@Entity(tableName = "answers", primaryKeys = ["owner", "key"])
data class Answer(val owner: String, val key: String, val text: String, val savedAt: Long)

@Dao
interface AnswerDao {
    @Query("SELECT * FROM answers WHERE owner = :owner AND `key` = :key")
    fun find(owner: String, key: String): Answer?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    fun save(answer: Answer)

    @Query("DELETE FROM answers WHERE owner = :owner AND `key` = :key")
    fun delete(owner: String, key: String)

    @Query("DELETE FROM answers WHERE owner != :owner")
    fun deleteOthers(owner: String)

    @Query("DELETE FROM answers WHERE owner = :owner")
    fun deleteOf(owner: String)
}

@Database(entities = [Answer::class], version = 1, exportSchema = false)
abstract class AnswersDatabase : RoomDatabase() {
    abstract fun answers(): AnswerDao
}

/** The saved answers in a local database, private to the app and left out of backups. */
class RoomAnswers(context: Context) : SavedAnswers {
    private val dao = Room.databaseBuilder(
        context, AnswersDatabase::class.java,
        File(context.noBackupFilesDir, "offline/answers.db").also { it.parentFile?.mkdirs() }.path,
    )
        // A few small rows, mostly read off the main thread; sign-in may not be.
        .allowMainThreadQueries()
        // Only copies of what the server has: nothing is lost by starting again.
        .fallbackToDestructiveMigration(true)
        .build()
        .answers()

    override fun get(owner: String, key: String) =
        dao.find(owner, key)?.let { CachedRead(it.text, it.savedAt) }

    override fun put(owner: String, key: String, text: String, savedAt: Long) =
        dao.save(Answer(owner, key, text, savedAt))

    override fun remove(owner: String, key: String) = dao.delete(owner, key)
    override fun keepOnly(owner: String) = dao.deleteOthers(owner)
    override fun forget(owner: String) = dao.deleteOf(owner)
}
