package com.muratkirazkaya.meiro.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Shader
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.dp
import com.muratkirazkaya.meiro.ui.compare.checkScreen
import com.muratkirazkaya.meiro.ui.compare.stressScreen
import com.muratkirazkaya.meiro.ui.components.SampleMini
import com.muratkirazkaya.meiro.ui.components.Tab
import com.muratkirazkaya.meiro.ui.screens.FeedbackActions
import com.muratkirazkaya.meiro.ui.screens.FeedbackScreen
import com.muratkirazkaya.meiro.ui.screens.FeedbackUi
import com.muratkirazkaya.meiro.ui.screens.MeiroShell
import com.muratkirazkaya.meiro.ui.screens.SystemBars
import com.muratkirazkaya.meiro.ui.theme.MeiroTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** The mock's three screenshots (its thumbnails' gradients) as files, as the page gets them. */
private val shots: List<File> by lazy {
    listOf(260f, 200f, 24f).mapIndexed { i, hue ->
        val b = Bitmap.createBitmap(176, 240, Bitmap.Config.ARGB_8888)
        Canvas(b).drawPaint(Paint().apply {
            shader = LinearGradient(0f, 0f, 176f, 240f, Color.HSVToColor(floatArrayOf(hue, 0.4f, 0.6f)), Color.HSVToColor(floatArrayOf(hue, 0.5f, 0.25f)), Shader.TileMode.CLAMP)
        })
        File.createTempFile("shot$i", ".jpg").also { f -> f.deleteOnExit(); f.outputStream().use { b.compress(Bitmap.CompressFormat.JPEG, 90, it) } }
    }
}
private const val TEXT = "Sıraya eklediğim şarkı listenin sonuna gidiyor, hemen sonra çalmasını istiyordum."
val MockFeedbackFull get() = FeedbackUi(TEXT, shots, canSend = true)
val MockFeedbackFailed get() = FeedbackUi(TEXT, shots.take(1), canSend = true, error = com.muratkirazkaya.meiro.feedback.FeedbackError.UNREACHABLE)

private val Bars = SystemBars(36.dp, 16.dp)

/** Mock screens `feedback` (empty), `feedback-full`, `feedback-sending`, `feedback-failed`, `feedback-signin`. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(qualifiers = "w370dp-h824dp-mdpi")
class FeedbackScreenTest {
    @get:Rule val rule = createComposeRule()

    private fun check(screen: String, theme: String, ui: FeedbackUi, focus: Boolean = false) = checkScreen(
        rule, screen, theme,
        beforeCapture = { if (focus) rule.onNodeWithTag("fb.text", useUnmergedTree = true).performSemanticsAction(androidx.compose.ui.semantics.SemanticsActions.RequestFocus); Thread.sleep(300) },
    ) { MeiroShell(Tab.Downloads, {}, Bars, SampleMini) { FeedbackScreen(ui) } }

    @Test fun emptyLight() = check("feedback", "light", FeedbackUi())
    @Test fun emptyDark() = check("feedback", "dark", FeedbackUi())
    @Test fun fullLight() = check("feedback-full", "light", MockFeedbackFull, focus = true)
    @Test fun fullDark() = check("feedback-full", "dark", MockFeedbackFull, focus = true)
    @Test fun sendingLight() = check("feedback-sending", "light", MockFeedbackFull.copy(sending = true, canSend = false))
    @Test fun sendingDark() = check("feedback-sending", "dark", MockFeedbackFull.copy(sending = true, canSend = false))
    @Test fun failedLight() = check("feedback-failed", "light", MockFeedbackFailed, focus = true)
    @Test fun failedDark() = check("feedback-failed", "dark", MockFeedbackFailed, focus = true)
    @Test fun signInLight() = check("feedback-signin", "light", FeedbackUi(signedIn = false))
    @Test fun signInDark() = check("feedback-signin", "dark", FeedbackUi(signedIn = false))

    private fun show(ui: FeedbackUi, calls: MutableList<String>) = rule.setContent {
        MeiroTheme {
            FeedbackScreen(ui, FeedbackActions(
                onBack = { calls += "back" }, onText = { calls += "text $it" }, onAdd = { calls += "add" }, onRemove = { calls += "remove $it" },
                onSend = { calls += "send" }, onSignIn = { calls += "signin" },
            ))
        }
    }
    private fun tap(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).performClick()
    private fun count(tag: String) = rule.onAllNodesWithTag(tag, useUnmergedTree = true).fetchSemanticsNodes().size
    private fun label(tag: String) = rule.onNodeWithTag(tag, useUnmergedTree = true).fetchSemanticsNode().config.getOrNull(SemanticsProperties.Text)!!.joinToString { it.text }

    @Test fun withNothingWrittenItCannotBeSent() {
        val calls = mutableListOf<String>()
        show(FeedbackUi(), calls)
        tap("fb.send"); tap("fb.add")
        rule.onNodeWithTag("fb.text", useUnmergedTree = true).performTextInput("a")
        assertEquals(listOf("add", "text a"), calls)
        assertEquals("Gönder", label("fb.send.label")); assertEquals("0/3", label("fb.count"))
    }

    @Test fun threePicturesLeaveNoPlaceAndEachCanBeRemoved() {
        val calls = mutableListOf<String>()
        show(MockFeedbackFull, calls)
        assertEquals(0, count("fb.add")); assertEquals("3/3", label("fb.count"))
        for (i in 1..3) rule.onNodeWithContentDescription("$i. görseli kaldır").performClick()
        tap("fb.send")
        assertEquals(listOf("remove 0", "remove 1", "remove 2", "send"), calls)
    }

    @Test fun whileSendingNothingCanBeTouched() {
        val calls = mutableListOf<String>()
        show(MockFeedbackFailed.copy(error = null, sending = true, canSend = false), calls)
        tap("fb.send"); tap("fb.add")
        assertEquals(0, count("fb.rm1")); assertEquals("Gönderiliyor…", label("fb.send.label"))
        assertEquals(emptyList<String>(), calls)
    }

    @Test fun aFailureOffersTheRetryAndAnEndedSessionTheSignIn() {
        val calls = mutableListOf<String>()
        val ui = androidx.compose.runtime.mutableStateOf(MockFeedbackFailed)
        rule.setContent { MeiroTheme { FeedbackScreen(ui.value, FeedbackActions(onSend = { calls += "send" }, onSignIn = { calls += "signin" })) } }
        assertEquals("Yeniden dene", label("fb.send.label")); tap("fb.send")
        rule.runOnIdle { ui.value = MockFeedbackFailed.copy(errorNeedsSignIn = true) }
        assertEquals("Giriş yap", label("fb.send.label")); tap("fb.send")
        assertEquals(listOf("send", "signin"), calls)
    }

    @Test fun signedOutThePageLeadsToTheSignIn() {
        val calls = mutableListOf<String>()
        show(FeedbackUi(signedIn = false), calls)
        assertEquals(0, count("fb.text")); tap("empty.button")
        assertEquals(listOf("signin"), calls)
    }

    private fun stress(name: String, keys: String, theme: String, width: Int, font: Float, ui: FeedbackUi) {
        val fails = stressScreen(rule, "$name-${width}dp-$font", keys, theme, width, font) { MeiroShell(Tab.Home, {}, Bars, SampleMini) { FeedbackScreen(ui) } }
        assertTrue(fails.joinToString("\n"), fails.isEmpty())
    }
    @Test fun emptyDark320Font13() = stress("feedback", "feedback", "dark", 320, 1.3f, FeedbackUi())
    @Test fun fullLight320Font13() = stress("feedback-full", "feedback-full", "light", 320, 1.3f, MockFeedbackFull)
    @Test fun failedLongDark320Font13() = stress("feedback-failed", "feedback-failed", "dark", 320, 1.3f, MockFeedbackFailed.copy(text = (1..4).joinToString("\n") { TEXT }, error = "Bugün çok fazla geri bildirim gönderdin. 24 saat sonra yeniden dene, yazdıkların duruyor."))
    @Test fun addingLight320() = stress("feedback-adding", "feedback-failed", "light", 320, 1f, MockFeedbackFailed.copy(adding = true))
    @Test fun signInDark320Font13() = stress("feedback-signin", "feedback-signin", "dark", 320, 1.3f, FeedbackUi(signedIn = false))
}
