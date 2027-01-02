package dev.bastion.app.data.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.bastion.app.data.offline.OfflineStore
import dev.bastion.app.data.offline.RoomAnswers
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object OfflineModule {
    // noBackupFilesDir: private to the app and never part of an Android backup.
    @Provides
    @Singleton
    fun store(@ApplicationContext context: Context): OfflineStore =
        OfflineStore(File(context.noBackupFilesDir, "offline"), answers = RoomAnswers(context))
            .also { dropOldCopies(File(context.noBackupFilesDir, "offline")) }

    /** Answers that an earlier version kept as files; the database has them now. */
    private fun dropOldCopies(root: File) {
        root.listFiles { file -> file.isDirectory }
            ?.forEach { File(it, "reads").deleteRecursively() }
    }
}
