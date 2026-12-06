package app.gagachat.navigation

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.take
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OnboardingCompletionGateTest {
    @Test fun startChattingImmediatelyOpensHomeWhenCompletionIsPersisted() = runBlocking {
        // Previously the gate read first() once and never reacted to true.
        val completed = MutableStateFlow<Boolean?>(false)
        val observed = withTimeout(3_000L) {
            observeOnboardingStatus(
                status = completed,
                hasExistingProfile = { error("No backend call for known status") },
                markExistingProfileCompleted = { error("Not needed") },
            ).onEach { needsSetup ->
                if (needsSetup == true) completed.value = true
            }.take(2).toList()
        }
        assertEquals(listOf(true, false), observed)
    }

    @Test fun previouslyCompletedAccountNeverReturnsToWelcome() = runBlocking {
        val result = observeOnboardingStatus(
            status = flowOf(true),
            hasExistingProfile = { error("Completed users must not re-fetch") },
            markExistingProfileCompleted = { error("Completed users must not re-save") },
        ).toList()
        assertEquals(listOf(false), result)
    }

    @Test fun restoredExistingAccountSkipsOnboardingAndMarksCompletion() = runBlocking {
        var saved = false
        val result = observeOnboardingStatus(
            status = flowOf(null),
            hasExistingProfile = { true },
            markExistingProfileCompleted = { saved = true },
        ).toList()
        assertEquals(listOf(null, false), result)
        assertTrue(saved)
    }

    @Test fun brandNewAccountStillNeedsOnboarding() = runBlocking {
        var saved = false
        val result = observeOnboardingStatus(
            status = flowOf(null),
            hasExistingProfile = { false },
            markExistingProfileCompleted = { saved = true },
        ).toList()
        assertEquals(listOf(null, true), result)
        assertFalse(saved)
    }
}
