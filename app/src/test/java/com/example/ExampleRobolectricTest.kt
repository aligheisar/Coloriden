package com.example

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.RectF
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.analysis.CenterColorExtractor
import com.example.analysis.ColorNamingEngine
import com.example.analysis.DeviceCapabilityChecker
import com.example.analysis.EfficientDetLite0Detector
import com.example.analysis.ImageCropper
import com.example.analysis.LetterboxPreprocessor
import com.example.analysis.LiveObjectTracker
import com.example.analysis.PerceptualSimilarityEngine
import com.example.analysis.PostCaptureSegmenter
import com.example.analysis.RawLiveDetection
import com.example.data.model.ColorSwatchItem
import com.example.data.model.CapturedPaletteItem
import com.example.data.model.DetectedRegionItem
import com.example.ui.components.ColorReadoutFormat
import com.example.ui.detail.PaletteDetailScreen
import com.example.ui.theme.ColorIdenTheme
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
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

    composeTestRule.onNodeWithTag("live_detection_switch").performScrollTo().assertIsDisplayed()
    composeTestRule.onNodeWithTag("live_detection_switch").performClick()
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
    val vm = com.example.ui.capture.CaptureViewModel(repo, settings)

    assertTrue(vm.beginCapturePending())
    assertTrue(vm.uiState.value.isAnalyzing)
    assertTrue(!vm.beginCapturePending())

    vm.cancelCapturePending()
    assertTrue(!vm.uiState.value.isAnalyzing)
    assertTrue(vm.beginCapturePending())
    vm.cancelCapturePending()
  }

  @Test
  fun `letterbox preprocessing preserves aspect ratio and maps back to preview accurately`() {
    val landscape = LetterboxPreprocessor.computeTransform(1920, 1080, 320)
    assertEquals(320, landscape.scaledWidth)
    assertEquals(180, landscape.scaledHeight)
    assertEquals(0, landscape.padX)
    assertEquals(70, landscape.padY)

    val unletterboxed = LetterboxPreprocessor.unletterboxNormalizedRect(
      ymin = (70f + 45f) / 320f,
      xmin = 0.25f,
      ymax = (70f + 135f) / 320f,
      xmax = 0.75f,
      transform = landscape
    )
    assertEquals(0.25f, unletterboxed.left, 1e-3f)
    assertEquals(0.25f, unletterboxed.top, 1e-3f)
    assertEquals(0.75f, unletterboxed.right, 1e-3f)
    assertEquals(0.75f, unletterboxed.bottom, 1e-3f)

    // Portrait 4:3 frame (480x640) displayed on 9:16 preview (1080x1920) with FILL_CENTER
    val previewMapped = LetterboxPreprocessor.mapFrameToPreviewNorm(
      frameRect = RectF(0.5f, 0.25f, 0.75f, 0.75f),
      srcWidth = 480,
      srcHeight = 640,
      previewWidth = 1080,
      previewHeight = 1920,
      isFrontCamera = false
    )
    assertEquals(0.5f, previewMapped.left, 1e-3f)
    assertEquals(0.8333f, previewMapped.right, 1e-3f)
    assertEquals(0.25f, previewMapped.top, 1e-3f)
    assertEquals(0.75f, previewMapped.bottom, 1e-3f)

    val mirrored = LetterboxPreprocessor.mapFrameToPreviewNorm(
      frameRect = RectF(0.5f, 0.25f, 0.75f, 0.75f),
      srcWidth = 480,
      srcHeight = 640,
      previewWidth = 1080,
      previewHeight = 1920,
      isFrontCamera = true
    )
    assertEquals(0.1667f, mirrored.left, 1e-3f)
    assertEquals(0.5f, mirrored.right, 1e-3f)
  }

  @Test
  fun `live object tracker keeps stable ids, smooths boxes, and resists label flicker`() {
    val tracker = LiveObjectTracker()
    val first = tracker.update(
      detections = listOf(RawLiveDetection(0.20f, 0.20f, 0.40f, 0.40f, "Cup", 0.78f, Color.BLUE)),
      maxObjects = 4,
      nowMs = 1000L
    )
    assertEquals(1, first.size)
    val trackId = first.first().trackingId
    assertEquals("Cup", first.first().label)

    // Micro-jitter inside deadband keeps exact coordinates and ID
    val jitter = tracker.update(
      detections = listOf(RawLiveDetection(0.202f, 0.201f, 0.402f, 0.399f, "Cup", 0.80f, Color.BLUE)),
      maxObjects = 4,
      nowMs = 1120L
    )
    assertEquals(trackId, jitter.first().trackingId)
    assertEquals(0.20f, jitter.first().left, 1e-5f)

    // Single transient frame with lower-confidence new label should not immediately flip label
    val transientFlip = tracker.update(
      detections = listOf(RawLiveDetection(0.24f, 0.22f, 0.44f, 0.42f, "Bowl", 0.62f, Color.BLUE)),
      maxObjects = 4,
      nowMs = 1240L
    )
    assertEquals(trackId, transientFlip.first().trackingId)
    assertEquals("Cup", transientFlip.first().label)
    assertTrue(transientFlip.first().left in 0.205f..0.235f)

    // Second consecutive frame confirms label switch
    val confirmedFlip = tracker.update(
      detections = listOf(RawLiveDetection(0.24f, 0.22f, 0.44f, 0.42f, "Bowl", 0.65f, Color.BLUE)),
      maxObjects = 4,
      nowMs = 1360L
    )
    assertEquals(trackId, confirmedFlip.first().trackingId)
    assertEquals("Bowl", confirmedFlip.first().label)

    // Transient 1-frame miss keeps track held briefly without flicker
    val held = tracker.update(detections = emptyList(), maxObjects = 4, nowMs = 1480L)
    assertEquals(1, held.size)

    // Expired track is pruned cleanly
    val pruned = tracker.update(detections = emptyList(), maxObjects = 4, nowMs = 2200L)
    assertTrue(pruned.isEmpty())
  }

  @Test
  fun `bundled LiteRT model assets and device capability profile are available`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val profile = DeviceCapabilityChecker.assess(context)
    assertTrue(profile.totalRamMb > 0L)
    assertTrue(profile.cpuCores >= 1)
    assertFalse(profile.reason.isBlank())

    context.assets.open("efficientdet_lite0_int8.tflite").use { assertTrue(it.available() > 1_000_000) }
    context.assets.open("magic_touch.tflite").use { assertTrue(it.available() > 1_000_000) }
    val labels = context.assets.open("coco_labels.txt").bufferedReader().readLines()
    assertTrue(labels.size >= 80)
    assertTrue(PostCaptureSegmenter.evaluation.selectedModel.contains("MagicTouch"))
  }

  @Test
  fun `efficientdet anchor decode and NMS map raw scores and box deltas accurately`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val labels = context.assets.open("coco_labels.txt").bufferedReader().readLines()

    val scores = FloatArray(EfficientDetLite0Detector.ANCHOR_COUNT * EfficientDetLite0Detector.NUM_CLASSES)
    val rawBoxes = FloatArray(EfficientDetLite0Detector.ANCHOR_COUNT * 4)

    // Pick a mid-level anchor near the center of the 320x320 letterboxed frame (grid=5, cell (2,2))
    // Offset = 40*40*9 + 20*20*9 + 10*10*9 + (2*5 + 2)*9 = 14400 + 3600 + 900 + 108 = 19008
    val anchorA = 19008
    scores[anchorA * EfficientDetLite0Detector.NUM_CLASSES + 46] = 0.88f // "cup"
    // Overlapping duplicate anchor with slightly lower confidence should be suppressed by NMS
    val anchorDup = 19009
    scores[anchorDup * EfficientDetLite0Detector.NUM_CLASSES + 46] = 0.72f
    // Separate distant anchor (top-left of 10x10 grid)
    val anchorB = 14400 + 3600
    scores[anchorB * EfficientDetLite0Detector.NUM_CLASSES + 62] = 0.81f // "couch"

    val transform = LetterboxPreprocessor.computeTransform(640, 480, 320)
    val results = EfficientDetLite0Detector.decodeRawOutputs(
      scores = scores,
      rawBoxes = rawBoxes,
      labels = labels,
      rgbBytes = null,
      transform = transform,
      scoreThreshold = 0.45f,
      maxResults = 5
    )

    assertEquals(2, results.size)
    assertEquals("Cup", results[0].label)
    assertEquals(0.88f, results[0].confidence, 1e-4f)
    assertEquals("Couch", results[1].label)
    assertTrue(results[0].left in 0.1f..0.6f)
    assertTrue(results[0].right in 0.4f..0.9f)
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
