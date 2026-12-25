package app.hed.backup

import org.json.JSONObject
import java.util.concurrent.CancellationException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.locks.ReentrantLock

/** One after the other goes to its place. Whatever one of them does wrong, the others have their turn, and nothing but a stop comes out of here. */
internal class Round(private val standing: Standing, private val changed: () -> Unit = {}, private val say: (String) -> Unit = {}) {
    /** [on]: the owner did not turn it off since. [note]: something is about to leave to it. Returns what stopped each of them. */
    fun go(
        places: List<Place>, engine: Backup, settings: JSONObject?, erased: Set<String>, look: Backup.Look?, on: (Place) -> Boolean, cancelled: () -> Boolean, note: (Place, id: String, bytes: Long) -> Unit, progress: (Float) -> Unit,
    ): Map<Place, Place.Why?> {
        val said = LinkedHashMap<Place, Place.Why?>()
        // Android gives a few minutes at a time. Whoever used all of them goes last the next time.
        for ((i, p) in places.sortedBy { standing.tried(it.id) }.withIndex()) {
            if (!on(p)) continue
            standing.known(p.id)
            val how = look ?: if (standing.fresh(p.id)) Backup.Look.NOTHING else Backup.Look.SOME
            val stop = { cancelled() || !on(p) }
            val why = try {
                alone(p.id, stop) {
                    standing.turn(p.id)
                    val purge = standing.purging(p.id)
                    val done = engine.run(p, settings, erased, how, stop, standing.taking(p.id), purge, { id, bytes -> note(p, id, bytes) }) { progress((i + it) / places.size) }
                    standing.finished(p.id, done, how != Backup.Look.NOTHING, settings != null, purge)
                    say("backup ${p.id.take(6)}: ${done.recordings} recordings, ${done.sent} sent, ${done.repaired} repaired, ${done.damaged} damaged" + (if (done.gone > 0) ", ${done.gone} only there and gone" else "") + (if (done.kept.isNotEmpty()) ", ${done.kept.size} deleted here and kept there" else "") + if (done.held) ", held by another phone" else "")
                }
                null
            } catch (e: CancellationException) {
                changed()
                if (cancelled()) throw e
                continue // the owner turned this place off in the middle
            } catch (e: Place.Refused) {
                e.why
            } catch (_: Backup.Lost) {
                Place.Why.AWAY
            } catch (_: Exception) {
                Place.Why.HERE // whatever a place does wrong is one of the two before
            }
            if (why != null) {
                standing.stopped(p.id, why)
                say("backup ${p.id.take(6)}: $why")
            }
            changed()
            said[p] = why
        }
        return said
    }

    companion object {
        private val locks = ConcurrentHashMap<String, ReentrantLock>()

        /** One at a time in each place, and nobody waits for a place that is not theirs. Whoever waits can be stopped. */
        fun <T> alone(id: String, cancelled: () -> Boolean, what: () -> T): T {
            val l = locks.getOrPut(id) { ReentrantLock() }
            try { while (!l.tryLock(200, TimeUnit.MILLISECONDS)) if (cancelled()) throw CancellationException() } catch (_: InterruptedException) { throw CancellationException() }
            try {
                return what()
            } finally {
                l.unlock()
            }
        }
    }
}
