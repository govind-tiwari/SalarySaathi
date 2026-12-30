package com.example

import com.example.data.preferences.AppLanguage
import com.example.data.preferences.BuiltInFontOption
import com.example.data.preferences.BuiltInThemePreset
import com.example.data.preferences.UserAppearanceConfig
import com.example.support.ContactSupportHelper
import com.example.support.FeatureCustomizationDetails
import com.example.support.SupportCategory
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.net.URLDecoder

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class LocalizationAndSupportTest {

  @Test
  fun `AppLanguage fromCode handles valid codes, casing, whitespace, and fallbacks`() {
    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("en"))
    assertEquals(AppLanguage.HINDI, AppLanguage.fromCode("hi"))
    assertEquals(AppLanguage.HINGLISH, AppLanguage.fromCode("hinglish"))

    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("  EN  "))
    assertEquals(AppLanguage.HINDI, AppLanguage.fromCode(" Hi "))
    assertEquals(AppLanguage.HINGLISH, AppLanguage.fromCode("  HiNgLiSh "))

    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode(null))
    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode(""))
    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("   "))
    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("fr"))
    assertEquals(AppLanguage.ENGLISH, AppLanguage.fromCode("invalid"))
  }

  @Test
  fun `AppLanguage toLocale produces expected BCP-47 language tags`() {
    assertEquals("en", AppLanguage.ENGLISH.toLocale().toLanguageTag())
    assertEquals("hi", AppLanguage.HINDI.toLocale().toLanguageTag())
    assertEquals("hi-Latn", AppLanguage.HINGLISH.toLocale().toLanguageTag())
  }

  @Test
  fun `UserAppearanceConfig JSON round-trip preserves selectedLanguageCode and other settings`() {
    val original = UserAppearanceConfig(
      selectedThemeId = BuiltInThemePreset.MIDNIGHT_GRAPHITE.id,
      selectedFontId = BuiltInFontOption.ROBOTO.id,
      fontScale = 1.15f,
      onboardingCompleted = true,
      selectedLanguageCode = AppLanguage.HINGLISH.code,
    )

    val restored = UserAppearanceConfig.fromJsonString(original.toJsonString())
    assertEquals(BuiltInThemePreset.MIDNIGHT_GRAPHITE.id, restored.selectedThemeId)
    assertEquals(BuiltInFontOption.ROBOTO.id, restored.selectedFontId)
    assertEquals(1.15f, restored.fontScale, 0.0001f)
    assertTrue(restored.onboardingCompleted)
    assertEquals(AppLanguage.HINGLISH.code, restored.selectedLanguageCode)
  }

  @Test
  fun `UserAppearanceConfig fromJsonString defaults missing or invalid language code to en`() {
    val missingLanguageJson = """
      {
        "selectedThemeId": "quiet_paper",
        "selectedFontId": "builtin_nunito",
        "fontScale": 1.0,
        "onboardingCompleted": true
      }
    """.trimIndent()

    val fromMissing = UserAppearanceConfig.fromJsonString(missingLanguageJson)
    assertEquals("en", fromMissing.selectedLanguageCode)
    assertEquals(BuiltInThemePreset.QUIET_PAPER.id, fromMissing.selectedThemeId)
    assertEquals(BuiltInFontOption.NUNITO.id, fromMissing.selectedFontId)
    assertTrue(fromMissing.onboardingCompleted)

    val invalidLanguageJson = """
      {
        "selectedThemeId": "field_ink",
        "selectedFontId": "builtin_jakarta",
        "fontScale": 1.0,
        "onboardingCompleted": false,
        "selectedLanguageCode": "klingon"
      }
    """.trimIndent()

    val fromInvalid = UserAppearanceConfig.fromJsonString(invalidLanguageJson)
    assertEquals("en", fromInvalid.selectedLanguageCode)
    assertFalse(fromInvalid.onboardingCompleted)
  }

  @Test
  fun `ContactSupportHelper exposes exact WhatsApp, phone, and email constants`() {
    assertEquals("+91 99343 09053", ContactSupportHelper.WHATSAPP_DISPLAY)
    assertEquals("https://wa.me/919934309053", ContactSupportHelper.WHATSAPP_BASE_URL)
    assertEquals("7903603102", ContactSupportHelper.PHONE_DISPLAY)
    assertEquals("tel:7903603102", ContactSupportHelper.PHONE_TEL_URL)
    assertEquals("support@whishpertales.store", ContactSupportHelper.SUPPORT_EMAIL)
  }

  @Test
  fun `buildWhatsAppMessage supports all 5 categories across all 3 languages`() {
    val expectedTopics = mapOf(
      AppLanguage.ENGLISH to mapOf(
        SupportCategory.FEATURE_CUSTOMISATION to "Feature customisation",
        SupportCategory.NEW_FEATURE_SUGGESTION to "New feature suggestion",
        SupportCategory.TECHNICAL_ISSUE to "Technical issue",
        SupportCategory.GENERAL_QUERY to "General query",
        SupportCategory.OTHER_ASSISTANCE to "Other assistance",
      ),
      AppLanguage.HINDI to mapOf(
        SupportCategory.FEATURE_CUSTOMISATION to "फ़ीचर कस्टमाइज़ेशन",
        SupportCategory.NEW_FEATURE_SUGGESTION to "नए फ़ीचर का सुझाव",
        SupportCategory.TECHNICAL_ISSUE to "तकनीकी समस्या",
        SupportCategory.GENERAL_QUERY to "सामान्य प्रश्न",
        SupportCategory.OTHER_ASSISTANCE to "अन्य सहायता",
      ),
      AppLanguage.HINGLISH to mapOf(
        SupportCategory.FEATURE_CUSTOMISATION to "Feature customisation",
        SupportCategory.NEW_FEATURE_SUGGESTION to "Naye feature ka suggestion",
        SupportCategory.TECHNICAL_ISSUE to "Technical problem",
        SupportCategory.GENERAL_QUERY to "General sawal",
        SupportCategory.OTHER_ASSISTANCE to "Other help",
      ),
    )

    for (language in AppLanguage.entries) {
      for (category in SupportCategory.entries) {
        val msg = ContactSupportHelper.buildWhatsAppMessage(
          language = language,
          category = category,
          userMessage = "Test note for ${category.name}",
        )
        assertTrue(
          "Expected topic for $language / $category in message:\n$msg",
          msg.contains(expectedTopics.getValue(language).getValue(category)),
        )
        if (category != SupportCategory.FEATURE_CUSTOMISATION) {
          assertTrue(msg.contains("Test note for ${category.name}"))
        }
        assertFalse(msg.contains("automatically submitted", ignoreCase = true))
        assertFalse(msg.contains("guaranteed", ignoreCase = true))
      }
    }
  }

  @Test
  fun `buildWhatsAppMessage includes structured Feature Customisation fields`() {
    val details = FeatureCustomizationDetails(
      featureName = "Monthly payroll summary",
      currentBehavior = "Shows only net pay",
      expectedBehavior = "Show overtime and advance breakdown",
      reason = "Faster reconciliation",
      additionalNotes = "Need for 2 branches",
    )

    val enMsg = ContactSupportHelper.buildWhatsAppMessage(
      language = AppLanguage.ENGLISH,
      category = SupportCategory.FEATURE_CUSTOMISATION,
      userMessage = "",
      customization = details,
    )
    assertTrue(enMsg.contains("Feature to customise: Monthly payroll summary"))
    assertTrue(enMsg.contains("Current behaviour: Shows only net pay"))
    assertTrue(enMsg.contains("Expected behaviour: Show overtime and advance breakdown"))
    assertTrue(enMsg.contains("Reason for change: Faster reconciliation"))
    assertTrue(enMsg.contains("Additional notes: Need for 2 branches"))

    val hiMsg = ContactSupportHelper.buildWhatsAppMessage(
      language = AppLanguage.HINDI,
      category = SupportCategory.FEATURE_CUSTOMISATION,
      userMessage = "",
      customization = details,
    )
    assertTrue(hiMsg.contains("कौन सा फ़ीचर बदलना है: Monthly payroll summary"))
    assertTrue(hiMsg.contains("अभी क्या होता है: Shows only net pay"))
    assertTrue(hiMsg.contains("कैसा होना चाहिए: Show overtime and advance breakdown"))

    val hlMsg = ContactSupportHelper.buildWhatsAppMessage(
      language = AppLanguage.HINGLISH,
      category = SupportCategory.FEATURE_CUSTOMISATION,
      userMessage = "",
      customization = details,
    )
    assertTrue(hlMsg.contains("Kaunsa feature customise karna hai: Monthly payroll summary"))
    assertTrue(hlMsg.contains("Abhi kya hota hai: Shows only net pay"))
    assertTrue(hlMsg.contains("Kaisa hona chahiye: Show overtime and advance breakdown"))
  }

  @Test
  fun `buildWhatsAppUrl encodes spaces, special characters, newlines, and Devanagari UTF-8`() {
    val rawMessage = "नमस्ते SalarySaathi!\nTopic: R&D? #100\nHelp me please"
    val url = ContactSupportHelper.buildWhatsAppUrl(rawMessage)

    assertTrue(url.startsWith("${ContactSupportHelper.WHATSAPP_BASE_URL}?text="))
    val encodedQuery = url.substringAfter("?text=")

    assertFalse("Spaces should be %20, not +", encodedQuery.contains("+"))
    assertFalse("Raw '&' must be encoded", encodedQuery.contains("&"))
    assertFalse("Raw '?' must be encoded", encodedQuery.contains("?"))
    assertFalse("Raw '#' must be encoded", encodedQuery.contains("#"))
    assertFalse("Raw newline must be encoded", encodedQuery.contains("\n"))
    assertTrue("Spaces should encode to %20", encodedQuery.contains("%20"))

    val decoded = URLDecoder.decode(encodedQuery, "UTF-8")
    assertEquals(rawMessage, decoded)
  }

  @Test
  fun `buildEmailSubject supports all 5 categories across all 3 languages`() {
    for (language in AppLanguage.entries) {
      for (category in SupportCategory.entries) {
        val subject = ContactSupportHelper.buildEmailSubject(language, category)
        assertTrue(subject.contains("SalarySaathi"))
        assertTrue(subject.contains(": "))
        assertTrue(subject.substringAfter(": ").isNotBlank())
      }
    }
    assertEquals(
      "SalarySaathi Support: Technical issue",
      ContactSupportHelper.buildEmailSubject(AppLanguage.ENGLISH, SupportCategory.TECHNICAL_ISSUE),
    )
    assertEquals(
      "SalarySaathi सपोर्ट: तकनीकी समस्या",
      ContactSupportHelper.buildEmailSubject(AppLanguage.HINDI, SupportCategory.TECHNICAL_ISSUE),
    )
    assertEquals(
      "SalarySaathi Support: Technical problem",
      ContactSupportHelper.buildEmailSubject(AppLanguage.HINGLISH, SupportCategory.TECHNICAL_ISSUE),
    )
  }

  @Test
  fun `buildEmailMailtoUri encodes recipient, subject, body, special chars, and Devanagari UTF-8`() {
    val rawSubject = "SalarySaathi Support: R&D? #100"
    val rawBody = "नमस्ते SalarySaathi!\nTopic: Payroll & Ledger? #1\nPlease help."
    val uri = ContactSupportHelper.buildEmailMailtoUri(rawSubject, rawBody)

    assertTrue(uri.startsWith("mailto:${ContactSupportHelper.SUPPORT_EMAIL}?subject="))
    val encodedSubject = uri.substringAfter("?subject=").substringBefore("&body=")
    val encodedBody = uri.substringAfter("&body=")

    for (part in listOf(encodedSubject, encodedBody)) {
      assertFalse("Spaces should be %20, not +", part.contains("+"))
      assertFalse("Raw '&' must be encoded", part.contains("&"))
      assertFalse("Raw '?' must be encoded", part.contains("?"))
      assertFalse("Raw '#' must be encoded", part.contains("#"))
      assertFalse("Raw newline must be encoded", part.contains("\n"))
    }
    assertTrue("Spaces should encode to %20", encodedBody.contains("%20"))
    assertEquals(rawSubject, URLDecoder.decode(encodedSubject, "UTF-8"))
    assertEquals(rawBody, URLDecoder.decode(encodedBody, "UTF-8"))
  }
}
