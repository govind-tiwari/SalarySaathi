package com.example.data.preferences

import android.content.Context
import android.content.ContextWrapper
import android.content.res.Configuration
import android.content.res.Resources
import java.util.Locale

enum class AppLanguage(
  val code: String,
  val displayName: String,
  val bcp47Tag: String,
) {
  ENGLISH("en", "English", "en"),
  HINDI("hi", "हिन्दी", "hi"),
  HINGLISH("hinglish", "Hinglish", "hi-Latn");

  fun toLocale(): Locale = Locale.forLanguageTag(bcp47Tag)

  companion object {
    fun fromCode(code: String?): AppLanguage {
      val normalized = code?.trim()?.lowercase(Locale.US).orEmpty()
      return entries.firstOrNull { it.code == normalized } ?: ENGLISH
    }

    /**
     * Returns a copy of [baseConfig] configured with [language]'s locale and layout direction.
     * All supported languages (English, Hindi, Hinglish) are LTR.
     */
    fun localizedConfiguration(baseConfig: Configuration, language: AppLanguage): Configuration {
      val locale = language.toLocale()
      return Configuration(baseConfig).apply {
        setLocale(locale)
        setLayoutDirection(locale)
      }
    }

    /**
     * Wraps [base] in a [ContextWrapper] whose [Resources] resolve strings from the selected
     * locale (`values/`, `values-hi/`, or `values-b+hi+Latn/`) immediately without app restart.
     * Preserving [ContextWrapper] around [base] ensures callers that walk `baseContext` to find
     * the hosting `Activity` (AdMob, Razorpay, permission checks) continue to work unchanged.
     */
    fun localizedContext(base: Context, language: AppLanguage): Context {
      val config = localizedConfiguration(base.resources.configuration, language)
      val localizedResources = base.createConfigurationContext(config).resources
      return object : ContextWrapper(base) {
        override fun getResources(): Resources = localizedResources
      }
    }
  }
}
