package web

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Canvas
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asSkiaBitmap
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalFontFamilyResolver
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.ui.links.MapPrint
import com.example.xcommandcenter.ui.links.MapPrintView
import com.example.xcommandcenter.ui.links.PageTurn
import com.example.xcommandcenter.ui.links.Paper
import com.example.xcommandcenter.ui.links.PdfFit
import com.example.xcommandcenter.ui.links.PrintColors
import com.example.xcommandcenter.ui.links.printColors
import com.example.xcommandcenter.webIcons
import kotlinx.coroutines.delay
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.Image
import kotlin.io.encoding.Base64
import kotlin.math.ceil

/** Pictures at this many dots per inch: sharp on paper, small enough for the browser. */
private const val DPI = 200f

/** The app's icons from their paths, for drawing on the printed pages. */
private object WebIconDrawer : MapPrint.IconDrawer {
    private val cache = HashMap<Int, Pair<Float, List<Path>>?>()

    override fun draw(scope: androidx.compose.ui.graphics.drawscope.DrawScope, id: Int, at: Offset, size: Float, color: Color) {
        val (viewport, paths) = cache.getOrPut(id) {
            webIcons[id]?.let { icon -> icon.viewport to icon.paths.map { PathParser().parsePathString(it).toPath() } }
        } ?: return
        scope.translate(at.x, at.y) { scale(size / viewport, Offset.Zero) { paths.forEach { drawPath(it, color) } } }
    }
}

/** Draws each page of [plan] as a picture and hands them to the browser's print dialog. */
private fun print(plan: MapPrint.Plan, colors: PrintColors, title: String, measurer: TextMeasurer) {
    val k = DPI / 72f
    val w = ceil(plan.pageWidth * k).toInt()
    val h = ceil(plan.pageHeight * k).toInt()
    val date = todayText()
    printStart()
    var number = 0
    for (row in 0 until plan.rows) for (col in 0 until plan.columns) {
        number++
        val bitmap = ImageBitmap(w, h)
        val canvas = Canvas(bitmap)
        CanvasDrawScope().draw(Density(1f), LayoutDirection.Ltr, canvas, Size(w.toFloat(), h.toFloat())) {
            drawRect(Color.White)
            scale(k, Offset.Zero) {
                with(MapPrint) { drawPage(plan, row, col, number, colors, title, date, measurer, WebIconDrawer) }
            }
        }
        val png = Image.makeFromBitmap(bitmap.asSkiaBitmap()).encodeToData(EncodedImageFormat.PNG)?.bytes ?: continue
        printAddPage(Base64.encode(png))
    }
    printPages(plan.pageWidth.toDouble(), plan.pageHeight.toDouble())
}

/**
 * Printing the map as it is shown (§2.81, §2.94): on one page or across pages, which paper and
 * which way it turns; then the browser's print dialog, where "Save as PDF" also works.
 */
@Composable
internal fun PrintDialog(view: MapPrintView, title: String, dark: Boolean, onDismiss: () -> Unit) {
    val fonts = LocalFontFamilyResolver.current
    val measurer = remember(fonts) { TextMeasurer(fonts, Density(1f), LayoutDirection.Ltr, cacheSize = 0) }
    var fit by remember { mutableStateOf(PdfFit.ONE_PAGE) }
    var paper by remember { mutableStateOf(Paper.A4) }
    var turn by remember { mutableStateOf(PageTurn.BEST) }
    var sheets by remember { mutableStateOf<Int?>(null) }
    var busy by remember { mutableStateOf(false) }
    val plan = remember(view, fit, paper, turn, sheets) { runCatching { MapPrint.plan(measurer, view, paper, fit, turn, if (fit == PdfFit.PAGES) sheets else null) }.getOrNull() }
    // The colours on paper are the light theme's, whatever the screen shows.
    var colors by remember { mutableStateOf<PrintColors?>(null) }
    MaterialTheme(colorScheme = lightColorScheme()) { val c = printColors(); LaunchedEffect(c) { colors = c } }
    if (busy) {
        LaunchedEffect(Unit) {
            delay(50) // let "Preparing…" show first
            val p = plan
            val c = colors
            if (p != null && c != null) print(p, c, title, measurer)
            busy = false
            onDismiss()
        }
    }
    Dialog(onDismiss) {
        Text("Print the map", style = MaterialTheme.typography.titleLarge)
        Text("As it is shown now: the same items, layout and detail.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Choice("Fit on one page", "Everything on one sheet, as large as it fits", fit == PdfFit.ONE_PAGE) { fit = PdfFit.ONE_PAGE }
        Choice("Across pages", "To join together, at a readable size or on as many pages as you choose", fit == PdfFit.PAGES) { fit = PdfFit.PAGES }
        if (fit == PdfFit.PAGES) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(start = 40.dp)) {
                OutlinedButton({ sheets = ((sheets ?: plan?.pages ?: 2) - 1).coerceAtLeast(1) }) { Text("−") }
                Text(sheets?.let { "$it pages at most" } ?: "Readable size")
                OutlinedButton({ sheets = ((sheets ?: plan?.pages ?: 0) + 1).coerceAtMost(64) }) { Text("+") }
                if (sheets != null) TextButton({ sheets = null }) { Text("Readable size") }
            }
        }
        Text("Paper", Modifier.padding(top = 12.dp), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Paper.entries.forEach { p -> FilterChip(paper == p, { paper = p }, label = { Text(p.label) }) }
        }
        Text("Turn", Modifier.padding(top = 8.dp), style = MaterialTheme.typography.labelLarge)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PageTurn.entries.forEach { t -> FilterChip(turn == t, { turn = t }, label = { Text(t.label) }) }
        }
        val p = plan
        Text(
            when {
                p == null -> "Nothing to print."
                p.pages == 1 -> "1 page, ${if (p.landscape) "landscape" else "portrait"} · titles print at ${p.titlePoints.toInt()} pt"
                else -> "${p.columns} across × ${p.rows} down = ${p.pages} pages · titles print at ${p.titlePoints.toInt()} pt"
            },
            Modifier.padding(top = 12.dp), style = MaterialTheme.typography.bodyMedium,
        )
        if (dark) Text("Printed in light colours.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) {
            TextButton(onDismiss) { Text("Cancel") }
            Button({ busy = true }, enabled = p != null && !busy) { Text(if (busy) "Preparing…" else "Print") }
        }
    }
}

@Composable
private fun Choice(label: String, detail: String, selected: Boolean, onSelect: () -> Unit) {
    Row(Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        RadioButton(selected, onSelect)
        Column { Text(label); Text(detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    }
}
