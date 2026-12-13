// The phone's painterResource(R.drawable.x), for the shared code: the icon's paths as a vector.
package androidx.compose.ui.res

import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.unit.dp
import com.example.xcommandcenter.webIcons

@Composable
fun painterResource(id: Int): Painter {
    val image = remember(id) {
        val icon = webIcons[id]
        val size = icon?.viewport ?: 24f
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = size, viewportHeight = size).apply {
            icon?.paths?.forEach { addPath(PathParser().parsePathString(it).toNodes(), fill = SolidColor(Color.Black)) }
        }.build()
    }
    return rememberVectorPainter(image)
}
