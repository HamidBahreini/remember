package io.github.hamidbahreini.remember.di

import android.os.Build
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.hamidbahreini.remember.BuildConfig
import io.github.hamidbahreini.remember.data.drive.DriveApi
import io.github.hamidbahreini.remember.data.drive.DriveAuthorizer
import io.github.hamidbahreini.remember.data.drive.DriveConfig
import io.github.hamidbahreini.remember.data.drive.DriveUploadSchedule
import io.github.hamidbahreini.remember.data.drive.PlayServicesDriveAuthorizer
import io.github.hamidbahreini.remember.data.drive.WorkManagerDriveUploadSchedule
import java.util.concurrent.TimeUnit
import javax.inject.Singleton
import okhttp3.OkHttpClient

/** Google Drive (SPEC §9.1): the only part of the app that uses the network. */
@Module
@InstallIn(SingletonComponent::class)
object DriveModule {

    @Provides
    @Singleton
    fun httpClient(): OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .writeTimeout(60, TimeUnit.SECONDS)
        .build()

    @Provides
    @Singleton
    fun driveApi(http: OkHttpClient): DriveApi = DriveApi(http)

    @Provides
    fun driveConfig(): DriveConfig = DriveConfig(BuildConfig.DRIVE_FOLDER, deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim())

    @Provides
    @Singleton
    fun driveAuthorizer(authorizer: PlayServicesDriveAuthorizer): DriveAuthorizer = authorizer

    @Provides
    @Singleton
    fun driveUploadSchedule(schedule: WorkManagerDriveUploadSchedule): DriveUploadSchedule = schedule
}
