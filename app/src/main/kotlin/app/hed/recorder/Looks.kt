package app.hed.recorder

import android.app.Activity
import android.app.UiModeManager
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.os.SystemClock
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import app.hed.design.Look
import app.hed.design.Night
import app.hed.design.Wave
import kotlinx.coroutines.flow.MutableStateFlow
import org.json.JSONObject

/** What a sideways swipe does to a recording in the list. */
enum class Swipe { NONE, TRASH, FAVORITE, SHARE, TRANSCRIBE }
data class Swipes(val right: Swipe = Swipe.FAVORITE, val left: Swipe = Swipe.TRASH)

/** The buttons of the recording screen that can be put away. Pause and stop are always there. */
data class Buttons(val marker: Boolean = true, val note: Boolean = true, val name: Boolean = true, val live: Boolean = true, val microphone: Boolean = true) {
    fun toJson(): JSONObject = JSONObject().put("marker", marker).put("note", note).put("name", name).put("live", live).put("microphone", microphone)

    companion object {
        fun parse(o: JSONObject) = Buttons(o.optBoolean("marker", true), o.optBoolean("note", true), o.optBoolean("name", true), o.optBoolean("live", true), o.optBoolean("microphone", true))
    }
}

private inline fun <reified T : Enum<T>> JSONObject.pick(name: String, other: T): T = enumValues<T>().firstOrNull { it.name == optString(name) } ?: other

/** How the owner wants the app to look and behave. Kept as text, so that the backup and the settings file take it as it is. */
object Looks {
    val SIZES = listOf(0.9f, 1f, 1.15f, 1.3f)
    val look = MutableStateFlow(Look())
    val swipes = MutableStateFlow(Swipes())
    val buttons = MutableStateFlow(Buttons())

    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    private fun json(ctx: Context, name: String) = runCatching { JSONObject(prefs(ctx).getString(name, null) ?: "{}") }.getOrDefault(JSONObject())

    fun load(ctx: Context) {
        val o = json(ctx, "look")
        val text = o.optDouble("text", 1.0).toFloat()
        look.value = Look(o.pick("night", Night.SYSTEM), o.optBoolean("black"), o.optBoolean("wallpaper"), o.optBoolean("dense"), SIZES.minBy { kotlin.math.abs(it - text) }, o.pick("wave", Wave.BARS))
        val l = json(ctx, "list")
        swipes.value = Swipes(l.pick("right", Swipe.FAVORITE), l.pick("left", Swipe.TRASH))
        buttons.value = Buttons.parse(json(ctx, "record"))
    }

    fun save(ctx: Context, l: Look) {
        val o = JSONObject().put("night", l.night.name).put("black", l.black).put("wallpaper", l.wallpaper).put("dense", l.dense).put("text", l.text.toDouble()).put("wave", l.wave.name)
        prefs(ctx).edit().putString("look", o.toString()).apply()
        val before = look.value
        look.value = l
        if (before.night != l.night) night(ctx)
    }

    fun save(ctx: Context, s: Swipes) {
        prefs(ctx).edit().putString("list", JSONObject().put("right", s.right.name).put("left", s.left.name).toString()).apply()
        swipes.value = s
    }

    fun save(ctx: Context, b: Buttons) {
        prefs(ctx).edit().putString("record", b.toJson().toString()).apply()
        buttons.value = b
    }

    /** Android remembers it, and uses it for the first moment of the app too. */
    fun night(ctx: Context) = ctx.getSystemService(UiModeManager::class.java).setApplicationNightMode(
        when (look.value.night) {
            Night.SYSTEM -> UiModeManager.MODE_NIGHT_AUTO
            Night.LIGHT -> UiModeManager.MODE_NIGHT_NO
            Night.DARK -> UiModeManager.MODE_NIGHT_YES
        },
    )

    /** For every window of [a], sheets and menus included. Together with the size of the phone it stops at 200%, as far as the screens were checked. */
    fun scale(a: Activity, base: Context) {
        load(base)
        val phone = base.resources.configuration.fontScale
        val all = (phone * look.value.text).coerceAtMost(maxOf(2f, phone))
        if (all != phone) a.applyOverrideConfiguration(Configuration().apply { fontScale = all })
    }
}

/** What opens only with the fingerprint, the face or the code of the phone. It closes a minute after the app was left. */
object Guard {
    /** The whole app, when the owner asked for that. */
    var app by mutableStateOf(false)
    /** The locked recordings. */
    var recordings by mutableStateOf(false)
    private var leftAt = 0L
    /** Nobody looks at the app now. */
    var away = true
        private set

    private const val KINDS = BiometricManager.Authenticators.BIOMETRIC_WEAK or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    private fun prefs(ctx: Context) = ctx.getSharedPreferences("app", Context.MODE_PRIVATE)
    fun wanted(ctx: Context) = prefs(ctx).getBoolean("appLock", false)
    fun want(ctx: Context, on: Boolean) = prefs(ctx).edit().putBoolean("appLock", on).apply()

    /** Whether the phone has a lock at all. */
    fun able(ctx: Context) = ctx.getSystemService(BiometricManager::class.java).canAuthenticate(KINDS) == BiometricManager.BIOMETRIC_SUCCESS

    /** Returns what closes the question. */
    fun ask(a: Activity, title: String, then: () -> Unit): CancellationSignal = CancellationSignal().also { stop -> BiometricPrompt.Builder(a).setTitle(title).setAllowedAuthenticators(KINDS).build().authenticate(
        stop, a.mainExecutor,
        object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) = then()
            // Too many attempts, or a sensor that does not work. Closing it without opening is not a problem.
            override fun onAuthenticationError(code: Int, why: CharSequence?) {
                if (code != BiometricPrompt.BIOMETRIC_ERROR_USER_CANCELED && code != BiometricPrompt.BIOMETRIC_ERROR_CANCELED && !why.isNullOrEmpty()) Toast.makeText(a, why, Toast.LENGTH_LONG).show()
            }
        },
    ) }

    fun phoneSettings(ctx: Context) = ctx.startActivity(Intent(android.provider.Settings.ACTION_SECURITY_SETTINGS))

    fun left() {
        leftAt = SystemClock.elapsedRealtime()
        away = true
    }

    fun back() {
        if (leftAt > 0 && SystemClock.elapsedRealtime() - leftAt > 60_000) {
            app = false
            recordings = false
        }
        leftAt = 0
        away = false
    }
}
