package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.analysis.CenterColorExtractor
import com.example.analysis.ColorNamingEngine
import com.example.analysis.ImageCropper
import com.example.analysis.LetterboxTransform
import com.example.analysis.LiveDetectionBox
import com.example.analysis.LiveDetectionTracker
import com.example.analysis.PerceptualSimilarityEngine
import com.example.data.model.ColorSwatchItem
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.DetectedRegionItem
import com.example.ui.components.ColorReadoutFormat
import com.example.ui.detail.PaletteDetailScreen
import com.example.ui.theme.ColorIdenTheme
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class ExampleRobolectricTest {

  @get:Rule
  val composeTestRule = createComposeRule()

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
  fun `masked palette excludes colors outside the object mask`() = runTest {
    val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
    val objectColor = Color.rgb(40, 180, 90)
    val backgroundColor = Color.rgb(220, 40, 170)
    val mask = ByteArray(100 * 100)
    for (y in 0 until 100) {
      for (x in 0 until 100) {
        val isObject = x in 25 until 75 && y in 25 until 75
        bitmap.setPixel(x, y, if (isObject) objectColor else backgroundColor)
        if (isObject) mask[y * 100 + x] = 1
      }
    }

    val swatches = CenterColorExtractor.extractPalette(bitmap, maxColors = 3, mask = mask)
    assertTrue(swatches.isNotEmpty())
    assertTrue(
      ColorNamingEngine.perceptualDistance(objectColor, swatches.first().argb) < 25.0
    )
    assertTrue(
      swatches.none {
        ColorNamingEngine.perceptualDistance(backgroundColor, it.argb) < 25.0
      }
    )
    assertTrue(swatches.none { ColorNamingEngine.perceptualDistance(Color.BLACK, it.argb) < 25.0 })
    assertEquals(100, swatches.sumOf { it.populationPercent })
  }

  @Test
  fun `live detections retain track identity across small shifts and brief gaps`() {
    val tracker = LiveDetectionTracker()
    fun box(left: Float) = LiveDetectionBox(
      trackingId = -1,
      left = left,
      top = 0.2f,
      right = left + 0.25f,
      bottom = 0.6f,
      label = "cup",
      confidencePercent = 87,
      dominantArgb = Color.GREEN
    )

    val initial = tracker.update(listOf(box(0.1f)), nowMs = 1000L).single()
    tracker.update(emptyList(), nowMs = 1200L)
    val shifted = tracker.update(listOf(box(0.12f)), nowMs = 1300L).single()

    assertEquals(initial.trackingId, shifted.trackingId)
  }

  @Test
  fun `letterbox transform preserves aspect ratio and maps source bounds`() {
    val portrait = LetterboxTransform.create(sourceWidth = 720, sourceHeight = 1280)
    assertEquals(360, portrait.resizedWidth)
    assertEquals(640, portrait.resizedHeight)
    assertEquals(140, portrait.padLeft)
    assertEquals(0f, portrait.sourceX(140f), 0.001f)
    assertEquals(720f, portrait.sourceX(500f), 0.001f)

    val landscape = LetterboxTransform.create(sourceWidth = 1280, sourceHeight = 720)
    assertEquals(640, landscape.resizedWidth)
    assertEquals(360, landscape.resizedHeight)
    assertEquals(140, landscape.padTop)
    assertEquals(0f, landscape.sourceY(140f), 0.001f)
    assertEquals(720f, landscape.sourceY(500f), 0.001f)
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

  @Test
  fun `navigating to settings tab renders options and toggles capture preview without crash`() {
    composeTestRule.setContent {
      ColorIdenApp()
    }

    composeTestRule.onNodeWithTag("nav_settings_tab").assertIsDisplayed().performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("show_preview_switch").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("show_preview_switch").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("nav_history_tab").performClick()
    composeTestRule.waitForIdle()

    composeTestRule.onNodeWithTag("nav_capture_tab").performClick()
    composeTestRule.waitForIdle()
  }

  @Test
  fun `detail screen renders back button and multi-object selector pills cleanly`() {
    val scene = CapturedPaletteItem(
      id = 42L,
      objectLabel = "Ceramic Mug",
      secondaryLabels = listOf("Cup", "Tableware"),
      confidencePercent = 92,
      swatches = listOf(ColorSwatchItem("#2A5CF2", Color.rgb(42, 92, 242), "Cobalt Blue", "Dominant", 60)),
      regions = listOf(
        DetectedRegionItem(
          regionId = "r1",
          left = 0.1f,
          top = 0.2f,
          right = 0.5f,
          bottom = 0.7f,
          label = "Ceramic Mug",
          dominantArgb = Color.rgb(42, 92, 242),
          swatches = listOf(ColorSwatchItem("#2A5CF2", Color.rgb(42, 92, 242), "Cobalt Blue", "Dominant", 60))
        ),
        DetectedRegionItem(
          regionId = "r2",
          left = 0.55f,
          top = 0.2f,
          right = 0.9f,
          bottom = 0.8f,
          label = "Flowerpot",
          dominantArgb = Color.rgb(25, 181, 140),
          swatches = listOf(ColorSwatchItem("#19B58C", Color.rgb(25, 181, 140), "Emerald", "Dominant", 70))
        )
      ),
      dominantArgb = Color.rgb(42, 92, 242),
      colorFamily = "COOL",
      perceptualHash = 0L,
      imagePath = "/tmp/nonexistent.jpg",
      createdAtMillis = 1_700_000_000_000L
    )

    composeTestRule.setContent {
      ColorIdenTheme(darkTheme = true, dynamicColor = false) {
        PaletteDetailScreen(
          item = scene,
          defaultColorFormat = ColorReadoutFormat.HEX,
          hapticsEnabled = false,
          onBack = {},
          onRenameRegion = { _, _ -> },
          onReanalyzeRegion = { _, _, _, _, _, _ -> null },
          onSaveRegions = {},
          onDelete = {}
        )
      }
    }

    composeTestRule.onNodeWithTag("detail_back_button").assertIsDisplayed()
    composeTestRule.onNodeWithTag("detail_region_chip_0").assertIsDisplayed()
    composeTestRule.onNodeWithTag("detail_region_chip_1").assertIsDisplayed().performClick()
  }

  @Test
  fun `rapid switching across all tabs works smoothly without crash`() {
    composeTestRule.setContent {
      ColorIdenApp()
    }

    composeTestRule.onNodeWithTag("nav_history_tab").performClick()
    composeTestRule.onNodeWithTag("nav_settings_tab").performClick()
    composeTestRule.onNodeWithTag("nav_capture_tab").performClick()
    composeTestRule.onNodeWithTag("nav_settings_tab").performClick()
    composeTestRule.onNodeWithTag("nav_history_tab").performClick()
    composeTestRule.onNodeWithTag("nav_capture_tab").performClick()
    composeTestRule.waitForIdle()
    composeTestRule.onNodeWithTag("nav_capture_tab").assertIsDisplayed()
  }

  @Test
  fun `capture pending state activates immediately and rejects duplicate presses`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val db = com.example.data.local.ColorIdenDatabase.getInstance(context)
    val repo = com.example.data.repository.PaletteHistoryRepository(context, db.capturedPaletteDao())
    val settings = com.example.data.preferences.SettingsRepository(context)
    val vm = com.example.ui.capture.CaptureViewModel(repo, settings, context)

    assertTrue(vm.beginCapturePending())
    assertTrue(vm.uiState.value.isAnalyzing)
    assertTrue(!vm.beginCapturePending())

    vm.cancelCapturePending()
    assertTrue(!vm.uiState.value.isAnalyzing)
    assertTrue(vm.beginCapturePending())
    vm.cancelCapturePending()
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
