package com.example.xcommandcenter.ui.links

import android.content.Context
import android.graphics.pdf.PdfDocument
import androidx.annotation.DrawableRes
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.CanvasDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.font.createFontFamilyResolver
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.LayoutDirection
import com.example.xcommandcenter.ui.links.MapPrint.drawPage
import org.xmlpull.v1.XmlPullParser
import java.io.OutputStream
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import androidx.compose.ui.graphics.Canvas as ComposeCanvas

/**
 * The map as a vector PDF (§2.81): its boxes, lines, labels and icons drawn as shapes and text,
 * not a picture, so it prints sharp at any size. It is laid out again at print size from what the
 * screen shows, in the light theme's colours, with a title and the date at the top of each page.
 */
internal object MapPdf {
    private val density = Density(1f, 1f)

    private fun measurer(context: Context) = TextMeasurer(createFontFamilyResolver(context), density, LayoutDirection.Ltr, cacheSize = 0)

    /** [MapPrint.plan] with the phone's fonts. */
    fun plan(context: Context, view: MapPrintView, paper: Paper, fit: PdfFit, turn: PageTurn = PageTurn.BEST, pages: Int? = null): MapPrint.Plan =
        MapPrint.plan(measurer(context), view, paper, fit, turn, pages)

    /** The date as each page shows it. */
    fun dateText(date: LocalDate): String = date.format(DateTimeFormatter.ofPattern("d MMMM yyyy"))

    /** Writes [plan] as a PDF to [out]. */
    fun write(context: Context, plan: MapPrint.Plan, colors: PrintColors, title: String, out: OutputStream, date: LocalDate = LocalDate.now()) {
        val doc = PdfDocument()
        try {
            val icons = Icons(context)
            val measurer = measurer(context)
            var number = 0
            for (row in 0 until plan.rows) for (col in 0 until plan.columns) {
                number++
                val page = doc.startPage(PdfDocument.PageInfo.Builder(plan.pageWidth.toInt(), plan.pageHeight.toInt(), number).create())
                CanvasDrawScope().draw(density, LayoutDirection.Ltr, ComposeCanvas(page.canvas), Size(plan.pageWidth, plan.pageHeight)) {
                    drawPage(plan, row, col, number, colors, title, dateText(date), measurer, icons)
                }
                doc.finishPage(page)
            }
            doc.writeTo(out)
        } finally {
            doc.close()
        }
    }

    /** The app's icons as paths, read from their vector drawables, so they stay shapes in the PDF. */
    internal class Icons(private val context: Context) : MapPrint.IconDrawer {
        private class Icon(val viewport: Float, val paths: List<Path>)

        private val cache = HashMap<Int, Icon?>()

        private fun load(@DrawableRes id: Int): Icon? = cache.getOrPut(id) {
            runCatching {
                val android = "http://schemas.android.com/apk/res/android"
                val parser = context.resources.getXml(id)
                var viewport = 24f
                val paths = mutableListOf<Path>()
                while (parser.next() != XmlPullParser.END_DOCUMENT) {
                    if (parser.eventType != XmlPullParser.START_TAG) continue
                    when (parser.name) {
                        "vector" -> viewport = parser.getAttributeFloatValue(android, "viewportWidth", 24f)
                        "path" -> parser.getAttributeValue(android, "pathData")?.let { paths += PathParser().parsePathString(it).toPath() }
                    }
                }
                parser.close()
                Icon(viewport, paths)
            }.getOrNull()
        }

        /** Draws icon [id] filled with [color], [size] across, its top left at [at]. */
        override fun draw(scope: DrawScope, @DrawableRes id: Int, at: Offset, size: Float, color: Color) {
            val icon = load(id) ?: return
            scope.translate(at.x, at.y) {
                scale(size / icon.viewport, Offset.Zero) { icon.paths.forEach { drawPath(it, color) } }
            }
        }
    }

    /** "Map-<title>-<date>.pdf", with characters file systems refuse taken out. */
    fun fileName(title: String, date: LocalDate = LocalDate.now()): String {
        val safe = title.replace(Regex("[\\\\/:*?\"<>|\\s]+"), " ").trim().take(40).replace(' ', '-')
        return if (safe.isEmpty()) "Map-$date.pdf" else "Map-$safe-$date.pdf"
    }
}
