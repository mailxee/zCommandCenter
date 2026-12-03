package com.example.xcommandcenter.data.prefs

import android.content.Context
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringSetPreferencesKey
import com.example.xcommandcenter.domain.GraphLayout
import com.example.xcommandcenter.domain.ItemRef
import com.example.xcommandcenter.domain.ItemType
import com.example.xcommandcenter.domain.MapPositions
import com.example.xcommandcenter.domain.AppMode
import com.example.xcommandcenter.domain.MapStyle
import com.example.xcommandcenter.domain.MapStyles
import com.example.xcommandcenter.domain.LineStyle
import com.example.xcommandcenter.domain.LineWidth
import com.example.xcommandcenter.domain.MapFilter
import com.example.xcommandcenter.domain.MapViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** The map's Show panel (tabs and kinds of link left out, each kind of link's line style and width), dragged offsets and chosen layouts. */
class MapPrefsRepository(
    private val context: Context,
    /** Writes that must finish after the map is left (where it was looked at). */
    private val scope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) {
    private val typesKey = TYPES_KEY
    private val linksKey = LINKS_KEY
    private val stylesKey = STYLES_KEY
    private val widthsKey = WIDTHS_KEY
    private val positionsKey = POSITIONS_KEY
    private val mapStylesKey = LAYOUTS_KEY

    /** Forgets what is kept for a deleted label, so it can't carry over to another. */
    suspend fun forgetLabel(id: Long) {
        context.settingsStore.edit { prefs ->
            val key = MapFilter.label(id)
            prefs[linksKey] = prefs[linksKey].orEmpty() - key
            prefs[stylesKey] = MapFilter.encodeStyles(MapFilter.parseStyles(prefs[stylesKey]) - key)
            prefs[widthsKey] = MapFilter.encodeWidths(MapFilter.parseWidths(prefs[widthsKey]) - key)
        }
    }

    /** Layouts chosen on the map, per mode (see [MapStyles]). */
    val styles: Flow<Map<AppMode, Map<ItemRef?, MapStyle>>> = context.settingsStore.data.map { prefs -> MapStyles.parse(prefs[mapStylesKey]) }

    suspend fun setMapStyle(mode: AppMode, ref: ItemRef?, style: MapStyle?) {
        context.settingsStore.edit { prefs -> prefs[mapStylesKey] = MapStyles.set(prefs[mapStylesKey], mode, ref, style) }
    }


    /** How far items were dragged, per view (see [MapPositions]). */
    val positions: Flow<Map<String, Map<ItemRef, GraphLayout.Point>>> =
        context.settingsStore.data.map { prefs -> MapPositions.parse(prefs[positionsKey]) }

    /** Keeps [ref]'s offset in [view] for [style], each layout keeping its own (§2.88). */
    suspend fun move(view: String, style: MapStyle, ref: ItemRef, point: GraphLayout.Point) {
        withContext(Dispatchers.IO) {
            context.settingsStore.edit { prefs -> prefs[positionsKey] = MapPositions.moveStyled(prefs[positionsKey], view, style, ref, point) }
        }
    }

    /** Before a branch changes layout: offsets kept from before layouts kept their own stay with the layout they were made in. */
    suspend fun pin(views: List<String>, styleOf: (ItemRef) -> MapStyle?) {
        withContext(Dispatchers.IO) {
            context.settingsStore.edit { prefs -> views.forEach { v -> prefs[positionsKey] = MapPositions.pin(prefs[positionsKey], v, styleOf) } }
        }
    }

    /** [refs] back to their layouts' places in [view], for the layouts they have now. */
    suspend fun resetPositions(view: String, refs: Collection<ItemRef>, styleOf: (ItemRef) -> MapStyle) {
        withContext(Dispatchers.IO) {
            context.settingsStore.edit { prefs -> prefs[positionsKey] = MapPositions.forgetStyled(prefs[positionsKey], view, refs, styleOf) }
        }
    }

    suspend fun move(view: String, ref: ItemRef, point: GraphLayout.Point) {
        context.settingsStore.edit { prefs -> prefs[positionsKey] = MapPositions.move(prefs[positionsKey], view, ref, point) }
    }


    /** How each view was left (see [MapViews]). */
    val views: Flow<Map<String, MapViews.View>> = context.settingsStore.data.map { prefs -> MapViews.parse(prefs[VIEWS_KEY]) }

    /** Changes [view]'s entry; [change] is given null when the view was never kept. */
    suspend fun updateView(view: String, change: (MapViews.View?) -> MapViews.View) {
        // Off the main thread: the store runs the change where it was asked from.
        withContext(Dispatchers.IO) { context.settingsStore.edit { prefs -> prefs[VIEWS_KEY] = MapViews.update(prefs[VIEWS_KEY], view, change) } }
    }

    /** Keeps where [view] was looked at; finishes even if the map is closed meanwhile. */
    fun saveCamera(view: String, camera: MapViews.Camera) {
        scope.launch { updateView(view) { (it ?: MapViews.View()).copy(camera = camera) } }
    }

    /** The maps (by their normal view's key) last left in their detailed view. */
    val detailed: Flow<Set<String>> = context.settingsStore.data.map { prefs -> prefs[DETAILED_KEY].orEmpty() }

    suspend fun setDetailed(view: String, on: Boolean) {
        withContext(Dispatchers.IO) { context.settingsStore.edit { prefs -> prefs[DETAILED_KEY] = prefs[DETAILED_KEY].orEmpty().let { if (on) it + view else it - view } } }
    }

    val filter: Flow<MapFilter> = context.settingsStore.data.map { prefs ->
        MapFilter(
            hiddenTypes = MapFilter.parseTypes(prefs[typesKey]),
            hiddenLinks = prefs[linksKey].orEmpty(),
            styles = MapFilter.parseStyles(prefs[stylesKey]),
            widths = MapFilter.parseWidths(prefs[widthsKey]),
        )
    }

    suspend fun setTypeShown(type: ItemType, shown: Boolean) {
        context.settingsStore.edit { prefs ->
            val now = prefs[typesKey].orEmpty()
            prefs[typesKey] = if (shown) now - type.name else now + type.name
        }
    }

    suspend fun setLinkShown(kind: String, shown: Boolean) {
        context.settingsStore.edit { prefs ->
            val now = prefs[linksKey].orEmpty()
            prefs[linksKey] = if (shown) now - kind else now + kind
        }
    }

    suspend fun setStyle(kind: String, style: LineStyle) {
        context.settingsStore.edit { prefs ->
            prefs[stylesKey] = MapFilter.encodeStyles(MapFilter.parseStyles(prefs[stylesKey]) + (kind to style))
        }
    }

    suspend fun setWidth(kind: String, width: LineWidth) {
        context.settingsStore.edit { prefs ->
            prefs[widthsKey] = MapFilter.encodeWidths(MapFilter.parseWidths(prefs[widthsKey]) + (kind to width))
        }
    }

    /** Every kind of link back to its usual style and width; what is hidden stays. */
    suspend fun resetLines() {
        context.settingsStore.edit { prefs ->
            prefs.remove(stylesKey)
            prefs.remove(widthsKey)
        }
    }

    /** Shows everything again; line styles stay. */
    suspend fun showAll() {
        context.settingsStore.edit { prefs ->
            prefs.remove(typesKey)
            prefs.remove(linksKey)
        }
    }

    companion object {
        private val TYPES_KEY = stringSetPreferencesKey("map_hidden_types")
        private val LINKS_KEY = stringSetPreferencesKey("map_hidden_links")
        private val STYLES_KEY = stringSetPreferencesKey("map_line_styles")
        private val WIDTHS_KEY = stringSetPreferencesKey("map_line_widths")
        private val POSITIONS_KEY = stringSetPreferencesKey("map_positions")
        private val LAYOUTS_KEY = stringSetPreferencesKey("map_layouts")
        private val VIEWS_KEY = stringSetPreferencesKey("map_views")
        private val DETAILED_KEY = stringSetPreferencesKey("map_detailed")

        /** See [forgetIds][com.example.xcommandcenter.data.prefs.forgetIds]: what names labels or items goes. */
        fun forgetIds(prefs: MutablePreferences) {
            prefs[LINKS_KEY] = MapFilter.withoutLabels(prefs[LINKS_KEY].orEmpty())
            prefs[STYLES_KEY] = MapFilter.encodeStyles(MapFilter.parseStyles(prefs[STYLES_KEY]).filterKeys { !MapFilter.isLabel(it) })
            prefs[WIDTHS_KEY] = MapFilter.encodeWidths(MapFilter.parseWidths(prefs[WIDTHS_KEY]).filterKeys { !MapFilter.isLabel(it) })
            prefs.remove(POSITIONS_KEY)
            prefs.remove(VIEWS_KEY)
            prefs.remove(DETAILED_KEY)
            prefs[LAYOUTS_KEY] = MapStyles.wholeMapsOnly(prefs[LAYOUTS_KEY])
        }
    }
}
