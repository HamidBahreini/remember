package io.github.hamidbahreini.remember.ui

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The view models a test made. A view model can still be working when its test ends (showing the next
 * card, storing the goal of the day); if the database closes under it, its failure lands in the next test.
 * So [finish] stops them and waits until they are done, before the database is closed.
 */
class TestViewModels {
    private val models = ArrayList<ViewModel>()

    fun <T : ViewModel> track(model: T): T = model.also { models += it }

    fun finish() = runBlocking {
        for (model in models) withTimeoutOrNull(10_000) { model.viewModelScope.coroutineContext.job.cancelAndJoin() }
        models.clear()
    }
}
