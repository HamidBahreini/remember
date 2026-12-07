package io.github.hamidbahreini.remember.di

import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import io.github.hamidbahreini.remember.ai.AiClients
import io.github.hamidbahreini.remember.ai.GeminiClient
import javax.inject.Singleton
import okhttp3.OkHttpClient

/** The AI providers (SPEC §6.1): Gemini for now; Claude can be added here later. */
@Module
@InstallIn(SingletonComponent::class)
object AiModule {

    @Provides
    @Singleton
    fun gemini(http: OkHttpClient): GeminiClient = GeminiClient(http)

    @Provides
    @Singleton
    fun clients(gemini: GeminiClient): AiClients = AiClients(listOf(gemini))
}
