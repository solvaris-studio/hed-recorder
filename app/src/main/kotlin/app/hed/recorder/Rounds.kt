package app.hed.recorder

/**
 * For a job that is asked for when there is something new. To schedule it while it runs would stop it in the middle,
 * so then it is only noted, and whoever runs it asks again when it is done.
 */
internal class Rounds {
    private var running = false
    private var missed = false

    @Synchronized fun ask(schedule: () -> Unit) {
        if (running) missed = true else schedule()
    }

    @Synchronized fun begin() {
        running = true
        missed = false // this run looks at everything there is
    }

    /** It ran to its end, or was stopped. True: it was asked for while it ran. */
    @Synchronized fun end(): Boolean {
        running = false
        return missed.also { missed = false }
    }
}
