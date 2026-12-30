package com.example.support

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.net.Uri
import com.example.data.preferences.AppLanguage
import java.net.URLEncoder

enum class SupportCategory {
  FEATURE_CUSTOMISATION,
  NEW_FEATURE_SUGGESTION,
  TECHNICAL_ISSUE,
  GENERAL_QUERY,
  OTHER_ASSISTANCE,
}

data class FeatureCustomizationDetails(
  val featureName: String = "",
  val currentBehavior: String = "",
  val expectedBehavior: String = "",
  val reason: String = "",
  val additionalNotes: String = "",
)

object ContactSupportHelper {
  const val WHATSAPP_DISPLAY = "+91 99343 09053"
  const val WHATSAPP_NUMBER = "919934309053"
  const val WHATSAPP_BASE_URL = "https://wa.me/919934309053"
  const val PHONE_DISPLAY = "7903603102"
  const val PHONE_TEL_URL = "tel:7903603102"
  const val SUPPORT_EMAIL = "support@whishpertales.store"

  fun buildWhatsAppMessage(
    language: AppLanguage,
    category: SupportCategory,
    userMessage: String,
    customization: FeatureCustomizationDetails? = null,
  ): String {
    val cleanMessage = userMessage.trim()
    val lines = mutableListOf<String>()

    when (language) {
      AppLanguage.ENGLISH -> {
        lines.add("Hello SalarySaathi Support,")
        lines.add("Topic: ${categoryLabelEnglish(category)}")
        if (category == SupportCategory.FEATURE_CUSTOMISATION && customization != null) {
          appendIfPresent(lines, "Feature to customise", customization.featureName)
          appendIfPresent(lines, "Current behaviour", customization.currentBehavior)
          appendIfPresent(lines, "Expected behaviour", customization.expectedBehavior)
          appendIfPresent(lines, "Reason for change", customization.reason)
          appendIfPresent(lines, "Additional notes", customization.additionalNotes)
        } else if (cleanMessage.isNotEmpty()) {
          lines.add("")
          lines.add("Message: $cleanMessage")
        }
        lines.add("")
        lines.add("Please let me know how I can proceed.")
      }

      AppLanguage.HINDI -> {
        lines.add("नमस्ते SalarySaathi सपोर्ट टीम,")
        lines.add("विषय: ${categoryLabelHindi(category)}")
        if (category == SupportCategory.FEATURE_CUSTOMISATION && customization != null) {
          appendIfPresent(lines, "कौन सा फ़ीचर बदलना है", customization.featureName)
          appendIfPresent(lines, "अभी क्या होता है", customization.currentBehavior)
          appendIfPresent(lines, "कैसा होना चाहिए", customization.expectedBehavior)
          appendIfPresent(lines, "इस बदलाव की ज़रूरत क्यों है", customization.reason)
          appendIfPresent(lines, "अतिरिक्त जानकारी", customization.additionalNotes)
        } else if (cleanMessage.isNotEmpty()) {
          lines.add("")
          lines.add("संदेश: $cleanMessage")
        }
        lines.add("")
        lines.add("कृपया बताएं कि आगे कैसे मदद हो सकती है।")
      }

      AppLanguage.HINGLISH -> {
        lines.add("Hello SalarySaathi Support,")
        lines.add("Topic: ${categoryLabelHinglish(category)}")
        if (category == SupportCategory.FEATURE_CUSTOMISATION && customization != null) {
          appendIfPresent(lines, "Kaunsa feature customise karna hai", customization.featureName)
          appendIfPresent(lines, "Abhi kya hota hai", customization.currentBehavior)
          appendIfPresent(lines, "Kaisa hona chahiye", customization.expectedBehavior)
          appendIfPresent(lines, "Yeh change kyun chahiye", customization.reason)
          appendIfPresent(lines, "Extra details", customization.additionalNotes)
        } else if (cleanMessage.isNotEmpty()) {
          lines.add("")
          lines.add("Message: $cleanMessage")
        }
        lines.add("")
        lines.add("Please batayein ki aage kaise proceed kar sakte hain.")
      }
    }

    return lines.joinToString("\n")
  }

  fun buildWhatsAppUrl(message: String): String {
    val encoded = URLEncoder.encode(message, "UTF-8").replace("+", "%20")
    return "$WHATSAPP_BASE_URL?text=$encoded"
  }

  fun openWhatsApp(context: Context, message: String): Boolean {
    return try {
      val intent = Intent(Intent.ACTION_VIEW, Uri.parse(buildWhatsAppUrl(message))).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
      true
    } catch (_: ActivityNotFoundException) {
      false
    } catch (_: Exception) {
      false
    }
  }

  fun openDialer(context: Context): Boolean {
    return try {
      val intent = Intent(Intent.ACTION_DIAL, Uri.parse(PHONE_TEL_URL)).apply {
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
      true
    } catch (_: Exception) {
      false
    }
  }

  fun buildEmailSubject(language: AppLanguage, category: SupportCategory): String = when (language) {
    AppLanguage.ENGLISH -> "SalarySaathi Support: ${categoryLabelEnglish(category)}"
    AppLanguage.HINDI -> "SalarySaathi सपोर्ट: ${categoryLabelHindi(category)}"
    AppLanguage.HINGLISH -> "SalarySaathi Support: ${categoryLabelHinglish(category)}"
  }

  fun buildEmailMailtoUri(subject: String, body: String): String {
    val encodedSubject = URLEncoder.encode(subject, "UTF-8").replace("+", "%20")
    val encodedBody = URLEncoder.encode(body, "UTF-8").replace("+", "%20")
    return "mailto:$SUPPORT_EMAIL?subject=$encodedSubject&body=$encodedBody"
  }

  fun openEmail(context: Context, subject: String, body: String): Boolean {
    return try {
      val intent = Intent(Intent.ACTION_SENDTO, Uri.parse("mailto:")).apply {
        putExtra(Intent.EXTRA_EMAIL, arrayOf(SUPPORT_EMAIL))
        putExtra(Intent.EXTRA_SUBJECT, subject)
        putExtra(Intent.EXTRA_TEXT, body)
        if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
      }
      context.startActivity(intent)
      true
    } catch (_: Exception) {
      try {
        val fallbackIntent = Intent(Intent.ACTION_SENDTO, Uri.parse(buildEmailMailtoUri(subject, body))).apply {
          if (context !is Activity) addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(fallbackIntent)
        true
      } catch (_: Exception) {
        false
      }
    }
  }

  private fun appendIfPresent(lines: MutableList<String>, label: String, value: String) {
    val trimmed = value.trim()
    if (trimmed.isNotEmpty()) {
      lines.add("$label: $trimmed")
    }
  }

  private fun categoryLabelEnglish(category: SupportCategory): String = when (category) {
    SupportCategory.FEATURE_CUSTOMISATION -> "Feature customisation"
    SupportCategory.NEW_FEATURE_SUGGESTION -> "New feature suggestion"
    SupportCategory.TECHNICAL_ISSUE -> "Technical issue"
    SupportCategory.GENERAL_QUERY -> "General query"
    SupportCategory.OTHER_ASSISTANCE -> "Other assistance"
  }

  private fun categoryLabelHindi(category: SupportCategory): String = when (category) {
    SupportCategory.FEATURE_CUSTOMISATION -> "फ़ीचर कस्टमाइज़ेशन"
    SupportCategory.NEW_FEATURE_SUGGESTION -> "नए फ़ीचर का सुझाव"
    SupportCategory.TECHNICAL_ISSUE -> "तकनीकी समस्या"
    SupportCategory.GENERAL_QUERY -> "सामान्य प्रश्न"
    SupportCategory.OTHER_ASSISTANCE -> "अन्य सहायता"
  }

  private fun categoryLabelHinglish(category: SupportCategory): String = when (category) {
    SupportCategory.FEATURE_CUSTOMISATION -> "Feature customisation"
    SupportCategory.NEW_FEATURE_SUGGESTION -> "Naye feature ka suggestion"
    SupportCategory.TECHNICAL_ISSUE -> "Technical problem"
    SupportCategory.GENERAL_QUERY -> "General sawal"
    SupportCategory.OTHER_ASSISTANCE -> "Other help"
  }
}
