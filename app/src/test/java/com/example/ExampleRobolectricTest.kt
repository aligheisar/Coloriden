package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.core.app.ApplicationProvider
import com.example.analysis.CenterColorExtractor
import com.example.analysis.ColorNamingEngine
import com.example.analysis.ImageCropper
import com.example.analysis.PerceptualSimilarityEngine
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.DetectedRegionItem
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

  @Test
  fun `app name matches Color Iden`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("Color Iden", appName)
  }

  @Test
  fun `color naming and hex conversion are deterministic`() {
    val cobalt = Color.rgb(42, 92, 242)
    assertEquals("#2A5CF2", ColorNamingEngine.toHex(cobalt))
    assertEquals("Cobalt Blue", ColorNamingEngine.nameColor(cobalt))
    assertEquals("COOL", ColorNamingEngine.classifyColorFamily(cobalt))
  }

  @Test
  fun `normalized box crop and palette extraction capture object colors`() = runTest {
    val bitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
    val coral = Color.rgb(255, 102, 82)
    for (y in 0 until 200) {
      for (x in 0 until 200) {
        val color = if (x in 50 until 150 && y in 50 until 150) coral else Color.BLACK
        bitmap.setPixel(x, y, color)
      }
    }

    val cropped = ImageCropper.cropNormalizedRect(bitmap, 0.25f, 0.25f, 0.75f, 0.75f)
    assertEquals(100, cropped.width)
    assertEquals(100, cropped.height)

    val swatches = CenterColorExtractor.extractPalette(cropped, maxColors = 3)
    assertTrue(swatches.isNotEmpty())
    assertEquals("Coral Pop", swatches.first().name)
    assertTrue(
      ColorNamingEngine.perceptualDistance(
        Color.rgb(255, 102, 82),
        swatches.first().argb
      ) < 25.0
    )
  }

  @Test
  fun `perceptual dHash detects matching scenes and groups similar shots`() {
    val gradientA = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val gradientB = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)
    val gradientInverse = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888)

    for (y in 0 until 64) {
      for (x in 0 until 64) {
        val v = (x * 4).coerceIn(0, 255)
        gradientA.setPixel(x, y, Color.rgb(v, v / 2, 40))
        gradientB.setPixel(x, y, Color.rgb((v + 6).coerceAtMost(255), v / 2, 42))
        val inv = 255 - v
        gradientInverse.setPixel(x, y, Color.rgb(inv, 40, v))
      }
    }

    val hashA = PerceptualSimilarityEngine.computeDHash(gradientA)
    val hashB = PerceptualSimilarityEngine.computeDHash(gradientB)
    val hashInv = PerceptualSimilarityEngine.computeDHash(gradientInverse)

    assertTrue(PerceptualSimilarityEngine.hammingDistance(hashA, hashB) <= 6)
    assertTrue(PerceptualSimilarityEngine.hammingDistance(hashA, hashInv) > 20)

    val blue = Color.rgb(42, 92, 242)
    val red = Color.rgb(220, 45, 50)
    val item1 = sampleScene(id = 1L, hash = hashA, argb = blue, label = "Blue Desk")
    val item2 = sampleScene(id = 2L, hash = hashB, argb = blue, label = "Blue Desk")
    val item3 = sampleScene(id = 3L, hash = hashInv, argb = red, label = "Red Chair")

    val grouped = PerceptualSimilarityEngine.groupSimilarShots(listOf(item1, item2, item3))
    assertEquals(1, grouped.clusters.size)
    assertEquals(2, grouped.clusters.first().size)
    assertEquals(1, grouped.uniqueItems.size)
    assertEquals(3L, grouped.uniqueItems.first().id)
  }

  private fun sampleScene(
    id: Long,
    hash: Long,
    argb: Int,
    label: String
  ): CapturedPaletteItem = CapturedPaletteItem(
    id = id,
    objectLabel = label,
    secondaryLabels = emptyList(),
    confidencePercent = 90,
    swatches = emptyList(),
    regions = listOf(
      DetectedRegionItem(
        regionId = "r_$id",
        left = 0.2f,
        top = 0.2f,
        right = 0.8f,
        bottom = 0.8f,
        label = label,
        dominantArgb = argb
      )
    ),
    dominantArgb = argb,
    colorFamily = "COOL",
    perceptualHash = hash,
    imagePath = "/tmp/scene_$id.jpg",
    createdAtMillis = 1_700_000_000_000L + id
  )
}
