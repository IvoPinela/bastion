package dev.bastion.app.offline

import dev.bastion.app.data.offline.RoomAnswers
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomAnswersTest {
    @Test fun keepsAnswersPerOwnerAndForgetsThem() {
        val answers = RoomAnswers(RuntimeEnvironment.getApplication())
        answers.put("me", "houses", "[]", 42L)
        answers.put("me", "houses", "[1]", 43L)
        answers.put("other", "houses", "[2]", 44L)
        assertEquals("[1]", answers.get("me", "houses")!!.text)
        assertEquals(43L, answers.get("me", "houses")!!.savedAt)

        answers.keepOnly("me")
        assertNull(answers.get("other", "houses"))
        answers.forget("me")
        assertNull(answers.get("me", "houses"))
    }
}
