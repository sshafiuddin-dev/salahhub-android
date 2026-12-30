package app.iqamahub.widget

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class WidgetLayoutsTest {
    // The launcher inflates a widget with RemoteViews, which only knows these elements. Any other (a plain View, a ScrollView)
    // makes the launcher answer "Couldn't add widget", and the build still passes, so this is checked here.
    private val allowed = setOf("FrameLayout", "LinearLayout", "RelativeLayout", "GridLayout", "AbsoluteLayout", "AnalogClock", "Button", "Chronometer",
        "ImageButton", "ImageView", "ProgressBar", "TextClock", "TextView", "ViewFlipper", "AdapterViewFlipper", "GridView", "ListView", "StackView", "ViewStub")

    @Test fun widgetLayoutsUseOnlyWhatRemoteViewsCanInflate() {
        val dir = listOf(File("src/main/res/layout"), File("app/src/main/res/layout")).first { it.isDirectory }
        val files = dir.listFiles { f -> f.name.startsWith("widget_") && f.name.endsWith(".xml") }!!
        assertTrue(files.size > 20)
        for (f in files) {
            val xml = f.readText().replace(Regex("<!--.*?-->", RegexOption.DOT_MATCHES_ALL), "")
            val bad = Regex("<([A-Za-z][\\w.]*)").findAll(xml).map { it.groupValues[1] }.filter { it !in allowed }.toSet()
            assertTrue("${f.name} uses ${bad}, which RemoteViews cannot inflate", bad.isEmpty())
        }
    }
}
