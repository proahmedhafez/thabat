package com.ahmed.yawmiyati

import android.content.Context
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import org.osmdroid.config.Configuration
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.Marker
import org.osmdroid.views.overlay.TilesOverlay

fun pinsOn(c: Context) = prefs(c).getBoolean("map_pins", true)

fun initOsm(c: Context) {
    val cfg = Configuration.getInstance()
    cfg.userAgentValue = "Thabat/1.7.8 (" + c.packageName + ")"
    val base = java.io.File(c.cacheDir, "osm"); base.mkdirs()
    cfg.osmdroidBasePath = base; cfg.osmdroidTileCache = java.io.File(base, "tiles")
    cfg.tileFileSystemCacheMaxBytes = 300L * 1024 * 1024
    cfg.tileFileSystemCacheTrimBytes = 250L * 1024 * 1024
}

@Composable
fun MapScreen(en: Boolean, topPad: androidx.compose.ui.unit.Dp, journals: List<J>, rev: Int, onOpen: (Long) -> Unit) {
    val ctx = LocalContext.current
    fun s(ar: String, e: String) = if (en) e else ar
    val pr = remember { prefs(ctx) }
    val pins: Map<Pair<Double, Double>, List<Triple<Double, Double, E>>> = remember(rev, dataRev) {
        if (!pinsOn(ctx)) emptyMap() else store.entries(null, false).filter { !it.archived }.mapNotNull<E, Triple<Double, Double, E>> { e ->
            val v = pr.getString("pc_${e.id}", null)?.split(",") ?: return@mapNotNull null
            val la = v[0].toDoubleOrNull() ?: return@mapNotNull null; val lo = v[1].toDoubleOrNull() ?: return@mapNotNull null
            Triple(la, lo, e)
        }.groupBy { Pair(it.first, it.second) }
    }
    var sel by remember { mutableStateOf<List<E>?>(null) }
    LaunchedEffect(Unit) { initOsm(ctx) }
    Box(Modifier.fillMaxSize()) {
        if (false) {
            Box(Modifier.padding(top = topPad).fillMaxSize()) {
                Placeholder(if (!pinsOn(ctx)) s("دبابيس الخريطة مقفولة من الإعدادات", "Map pins are off in Settings") else s("مفيش مدخلات ليها مكان لسه. المكان بيتسجل مع المدخلات الجديدة، أو من قائمة + ثم الموقع.", "No entries with a place yet. New entries save a place, or use + then Location."))
            }
        } else {
            val dark = Theme.dark
            AndroidView(modifier = Modifier.fillMaxSize().padding(top = topPad).clip(RoundedCornerShape(24.dp)), factory = { c ->
                initOsm(c)
                MapView(c).apply {
                    setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true)
                    isTilesScaledToDpi = true
                    controller.setZoom(6.0)
                }
            }, update = { m ->
                if (dark) m.overlayManager.tilesOverlay.setColorFilter(TilesOverlay.INVERT_COLORS) else m.overlayManager.tilesOverlay.setColorFilter(null)
                m.overlays.clear()
                pins.forEach { (k, v) ->
                    val mk = Marker(m); mk.position = GeoPoint(k.first, k.second); mk.setAnchor(Marker.ANCHOR_CENTER, Marker.ANCHOR_BOTTOM)
                    mk.title = v.first().third.place
                    mk.setOnMarkerClickListener { _, _ -> sel = v.map { it.third }.sortedByDescending { it.created }; true }
                    m.overlays.add(mk)
                }
                val f = pins.keys.firstOrNull() ?: Pair(30.0, 31.2); if (m.tag == null) { m.controller.setCenter(GeoPoint(f.first, f.second)); m.tag = 1 }
                m.invalidate()
            }, onRelease = { it.onDetach() })
        }
        if (!pinsOn(ctx) || pins.isEmpty()) {
            GlassCard(Modifier.align(Alignment.TopCenter).padding(top = topPad + 8.dp).padding(horizontal = 16.dp), RoundedCornerShape(18.dp)) {
                T(if (!pinsOn(ctx)) s("دبابيس الخريطة مقفولة من الإعدادات", "Map pins are off in Settings") else s("مفيش دبابيس لسه. المدخلات الجديدة بتسجل مكانها، أو من + ثم الموقع.", "No pins yet. New entries save their place, or use + then Location."), 13, color = InkDim, modifier = Modifier.padding(12.dp))
            }
        }
        sel?.let { l ->
            Column(Modifier.align(Alignment.BottomCenter).padding(12.dp).navigationBarsPadding().padding(bottom = 80.dp)) {
                GlassCard(Modifier.fillMaxWidth(), RoundedCornerShape(22.dp)) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) { T(l.first().place, 15, true, modifier = Modifier.weight(1f)); androidx.compose.material3.TextButton({ sel = null }) { T(s("إغلاق", "Close"), 14, true, Accent) } }
                        l.take(4).forEach { e -> EntryCard(e, journals, en, false) { sel = null; onOpen(e.id) } }
                        if (l.size > 4) T(s("و ${arabicDigits((l.size - 4).toString())} كمان", "+${l.size - 4} more"), 12, color = InkDim)
                    }
                }
            }
        }
    }
}
