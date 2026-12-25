package app.hed.recorder

import android.content.Context
import android.content.res.Configuration
import java.util.Locale

/** The languages of the app, as in res/xml/locales.xml. */
val LANGUAGES = listOf("en", "he", "es", "ar", "ru", "fr", "de", "pt")

/** This context in [language], whatever the screen speaks. */
fun Context.speaking(language: String): Context = createConfigurationContext(Configuration(resources.configuration).apply { setLocale(Locale.forLanguageTag(language)) })

/** One text of the app in every language it speaks: what was written in one is still known after the language was changed. */
fun Context.inEveryLanguage(id: Int, vararg args: Any): List<String> = LANGUAGES.map { tag ->
    val there = speaking(tag)
    if (args.isEmpty()) there.getString(id) else there.getString(id, *args)
}.distinct()
