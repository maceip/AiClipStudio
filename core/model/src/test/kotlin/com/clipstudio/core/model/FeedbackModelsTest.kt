package com.clipstudio.core.model

import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class FeedbackModelsTest {

  private val json = Json { encodeDefaults = true }

  @Test
  fun bannerSeverityContainsAllFourLevelsInCanonicalOrder() {
    assertEquals(
      listOf(
        BannerSeverity.INFO,
        BannerSeverity.SUCCESS,
        BannerSeverity.WARNING,
        BannerSeverity.ERROR,
      ),
      BannerSeverity.entries,
    )
  }

  @Test
  fun feedbackBannerMessageDefaultsActionLabelNullAndNotDismissible() {
    val msg = FeedbackBannerMessage(
      text = "Saved clip project",
      severity = BannerSeverity.SUCCESS,
    )

    assertEquals("Saved clip project", msg.text)
    assertEquals(BannerSeverity.SUCCESS, msg.severity)
    assertNull(msg.actionLabel)
    assertFalse(msg.isDismissible)
  }

  @Test
  fun feedbackBannerMessageRoundTripsAllSeveritiesViaJson() {
    BannerSeverity.entries.forEach { severity ->
      val original = FeedbackBannerMessage(
        text = "Message for ${severity.name}",
        severity = severity,
        actionLabel = "Open Model Manager",
        isDismissible = true,
      )
      val encoded = json.encodeToString(original)
      val decoded = json.decodeFromString<FeedbackBannerMessage>(encoded)
      assertEquals(original, decoded)
      assertTrue(decoded.isDismissible)
    }
  }

  @Test
  fun feedbackBannerMessageDeserializesMinimalJsonWithDefaults() {
    val payload = """{"text":"Check failed","severity":"ERROR"}"""
    val decoded = json.decodeFromString<FeedbackBannerMessage>(payload)

    assertEquals("Check failed", decoded.text)
    assertEquals(BannerSeverity.ERROR, decoded.severity)
    assertNull(decoded.actionLabel)
    assertFalse(decoded.isDismissible)
  }
}
