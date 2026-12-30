package net.reticulum.wardrive.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
import androidx.room.Room
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import net.reticulum.wardrive.community.KeystoreTokenCipher
import net.reticulum.wardrive.community.TokenVault
import net.reticulum.wardrive.data.local.BotNodeDao
import net.reticulum.wardrive.data.local.MIGRATION_2_3
import net.reticulum.wardrive.data.local.MIGRATION_3_4
import net.reticulum.wardrive.data.local.MIGRATION_4_5
import net.reticulum.wardrive.data.local.MIGRATION_5_6
import net.reticulum.wardrive.data.local.WardriveSampleDao
import net.reticulum.wardrive.data.local.WardriveDatabase
import javax.inject.Singleton

private val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "wardrive_settings")

@Module
@InstallIn(SingletonComponent::class)
object AppModule {

    @Provides
    @Singleton
    fun provideDataStore(@ApplicationContext context: Context): DataStore<Preferences> =
        context.dataStore

    @Provides
    @Singleton
    fun provideWardriveDatabase(@ApplicationContext context: Context): WardriveDatabase =
        Room.databaseBuilder(context, WardriveDatabase::class.java, "wardrive.db")
            .addMigrations(MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)
            // Only the long-obsolete version 1 may be wiped (it held just the disposable bot
            // announce cache). From version 2 on every change needs a real migration, because the
            // database now also holds the user's wardrive samples.
            .fallbackToDestructiveMigrationFrom(true, 1)
            .build()

    @Provides
    @Singleton
    fun provideBotNodeDao(database: WardriveDatabase): BotNodeDao = database.botNodeDao()

    @Provides
    @Singleton
    fun provideWardriveSampleDao(database: WardriveDatabase): WardriveSampleDao = database.wardriveSampleDao()

    @Provides
    @Singleton
    fun provideTokenVault(): TokenVault = TokenVault(KeystoreTokenCipher())
}
