package com.ardia.android.ui

import android.content.ContextWrapper
import com.ardia.android.testing.MemorySharedPreferences
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DeleteQuestionsTest {
    private val preferences = MemorySharedPreferences()
    private val context = object : ContextWrapper(null) {
        override fun getSharedPreferences(name: String?, mode: Int) = preferences
    }

    @After
    fun reset() {
        DeleteQuestions.close()
        DeleteQuestions.skip(context, false)
    }

    @Test
    fun deletingEverythingAsksEvenWhenSingleDeletesDoNot() {
        var deleted = 0
        DeleteQuestions.ask(DeleteQuestion("One") { deleted++ })
        assertNotNull(DeleteQuestions.asked)
        assertEquals(0, deleted)
        DeleteQuestions.close()

        DeleteQuestions.skip(context, true)
        DeleteQuestions.load(context)
        DeleteQuestions.ask(DeleteQuestion("One") { deleted++ })
        assertNull(DeleteQuestions.asked)
        assertEquals(1, deleted)

        DeleteQuestions.ask(DeleteQuestion("All", everything = true) { deleted++ })
        assertNotNull(DeleteQuestions.asked)
        assertEquals(1, deleted)
    }
}
