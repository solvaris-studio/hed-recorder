package app.hed.recorder

import app.hed.hear.Pack
import app.hed.text.Took
import org.junit.Assert.assertEquals
import org.junit.Test

class JobsTest {
    @Test fun `the window of a job names the model that is brought`() {
        assertEquals(R.string.job_model_live, Jobs.name(Job.SpeechModel(null, Pack.LIVE)))
        assertEquals(R.string.job_model_meaning, Jobs.name(Job.SpeechModel(null, Pack.MEANING)))
        assertEquals(R.string.job_model, Jobs.name(Job.SpeechModel(null)))
    }

    @Test fun `an upload that was stopped on the phone is not called unreadable`() {
        assertEquals(Took.STOPPED, unanswered(null)) // the owner cancelled it
        assertEquals(Took.STOPPED, unanswered(Outcome.Stopped))
        assertEquals(Took.FULL, unanswered(Outcome.NoSpace))
        assertEquals(Took.UNREADABLE, unanswered(Outcome.Failed))
    }
}
