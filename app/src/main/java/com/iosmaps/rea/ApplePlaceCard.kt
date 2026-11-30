package com.iosmaps.rea

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.applemaps.map.Place
import com.example.applemaps.ui.GalleryPhoto
import com.example.applemaps.ui.PhotoGalleryViewer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Purpose: retain the exact photo selection independently of the place card's scroll state.
 * Invocation: native thumbnail taps. Contract: metadata snapshots only; Coil owns bounded image caching.
 * Visual: donor fullscreen swipe/pinch/pan viewer with source attribution. Verification: source/syntax only. */
object PlacePhotoGallery {
    data class Request(val photos: List<GalleryPhoto>, val index: Int)
    var request by mutableStateOf<Request?>(null); private set
    const val TRANSITION_MS = 250
    fun photos(place: Place): List<GalleryPhoto> {
        val albums = place.photoAlbums.flatMap { it.photos }.map {
            GalleryPhoto(it.url, it.author ?: it.caption, it.actionUri, it.provider)
        }
        val others = place.photoUrls.mapIndexed { i, url -> GalleryPhoto(url, attributionUrl = place.photoAttributionUrls.getOrNull(i)) }
        return (albums + others).distinctBy { it.url }
    }
    fun open(photos: List<GalleryPhoto>, index: Int) {
        if (photos.isNotEmpty()) request = Request(photos.toList(), index.coerceIn(photos.indices))
    }
    fun closed(owner: Request) { if (request === owner) request = null }
}

/** Purpose/Visual: scale-and-fade opening and closing of the dark full-screen photo viewer.
 * Invocation: MainActivity hosts once; Done and Android Back share this exit.
 * Contract: explicit tween; retain content until exit completes; stale closes cannot clear newer requests.
 * Verification: syntax/static only; actual window layering, animation and gestures remain device-unverified. */
@Composable
fun PlacePhotoGalleryHost() {
    val request = PlacePhotoGallery.request ?: return
    val scope = rememberCoroutineScope()
    var shown by remember(request) { mutableStateOf(false) }
    var closing by remember(request) { mutableStateOf(false) }
    LaunchedEffect(request) { shown = true }
    val close: () -> Unit = {
        if (!closing) {
            closing = true; shown = false
            scope.launch { delay(PlacePhotoGallery.TRANSITION_MS.toLong()); PlacePhotoGallery.closed(request) }
        }
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false,
        decorFitsSystemWindows = false, dismissOnClickOutside = false)) {
        AnimatedVisibility(visible = shown,
            enter = fadeIn(tween(PlacePhotoGallery.TRANSITION_MS)) + scaleIn(tween(PlacePhotoGallery.TRANSITION_MS), initialScale = 0.92f),
            exit = fadeOut(tween(PlacePhotoGallery.TRANSITION_MS)) + scaleOut(tween(PlacePhotoGallery.TRANSITION_MS), targetScale = 0.92f)) {
            Box(Modifier.fillMaxSize()) { PhotoGalleryViewer(request.photos, request.index, close) }
        }
    }
}

/** Purpose: adapt the existing rich-data owner to the donor card without a second fetch/cache.
 * Invocation: both host card layouts. Contract: loading/failure remain explicit and place-ID scoped.
 * Visual: donor section order, rounded platters, photo and review strips; no raw metadata dump.
 * Verification: donor source/resource closure and syntax; updated Android rendering remains untested. */
private fun donorPlace(place: PlaceResult): Place =
    PlaceDetailsStore.details.takeIf { PlaceDetailsStore.forId == place.id }?.source
        ?: Place(place.name, place.type.orEmpty(), "", place.address.orEmpty(), place.lat, place.lon)

@Composable
internal fun DonorPlaceHeader(place: PlaceResult, onClose: () -> Unit) {
    LaunchedEffect(place.id) { PlaceDetailsStore.load(place.id) }
    val source = donorPlace(place)
    val context = LocalContext.current
    com.example.applemaps.ui.theme.AppleMapsTheme(darkTheme = false) {
        Column(Modifier.fillMaxWidth().background(Color(0xFFF2F2F2)).padding(top = 12.dp, bottom = 12.dp)) {
            com.example.applemaps.ui.PlaceCardHeader(
                source,
                onDirections = { Directions.open(place) },
                onMenu = {
                    source.menuUrl?.let { url ->
                        try {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url)))
                        } catch (_: android.content.ActivityNotFoundException) {
                            android.widget.Toast.makeText(context, "No app can open this menu", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                },
                onClose = onClose,
            )
        }
    }
}

@Composable
internal fun DonorPlaceBody(place: PlaceResult, userLocation: Pair<Double, Double>?) {
    LaunchedEffect(place.id) { PlaceDetailsStore.load(place.id) }
    val source = donorPlace(place)
    val state = if (PlaceDetailsStore.forId == place.id) PlaceDetailsStore.state else PlaceLoadState.Loading
    val distanceMiles = userLocation?.let { from ->
        val meters = FloatArray(1)
        android.location.Location.distanceBetween(from.first, from.second, place.lat, place.lon, meters)
        meters[0] / 1609.344
    }
    com.example.applemaps.ui.theme.AppleMapsTheme(darkTheme = false) {
        Column(Modifier.fillMaxWidth().background(Color(0xFFF2F2F2))) {
            if (state == PlaceLoadState.Failed) {
                BasicText("Details couldn't load. Retry",
                    Modifier.fillMaxWidth().clickable { PlaceDetailsStore.load(place.id, force = true) }.padding(20.dp),
                    style = TextStyle(color = ChromeGlass.blue, fontSize = 15.sp))
            } else {
                com.example.applemaps.ui.PlaceCardBody(
                    source,
                    loading = state == PlaceLoadState.Loading,
                    distanceMiles = distanceMiles,
                    onDirections = { Directions.open(place) },
                    onRelatedPlaceClick = { PlaceSearch.openPlaceId(it.id) },
                    onAirportCategoryClick = { PlaceSearch.search(it.query) },
                    onPhotoClick = { index, _ ->
                        val photos = PlacePhotoGallery.photos(source)
                        val url = source.photoUrls.getOrNull(index)
                        val galleryIndex = photos.indexOfFirst { it.url == url }.takeIf { it >= 0 } ?: index
                        PlacePhotoGallery.open(photos, galleryIndex)
                    },
                )
            }
            Spacer(Modifier.height(ChromeGlass.pillHeight + 32.dp))
        }
    }
}
