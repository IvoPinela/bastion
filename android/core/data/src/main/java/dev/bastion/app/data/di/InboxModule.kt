package dev.bastion.app.data.di

import android.content.Context
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import dev.bastion.app.data.SharedInbox
import dev.bastion.app.data.statement.StatementInbox
import dev.bastion.app.data.statement.StatementScheduler
import java.io.File
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object InboxModule {
    @Provides
    @Singleton
    fun shared(@ApplicationContext context: Context) =
        SharedInbox(File(context.noBackupFilesDir, "shared"))

    @Provides
    @Singleton
    fun statements(@ApplicationContext context: Context, scheduler: StatementScheduler) =
        StatementInbox(File(context.noBackupFilesDir, "statement"), scheduler)
}
