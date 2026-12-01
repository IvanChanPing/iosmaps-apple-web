package com.iosmaps.rea

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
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

/** Purpose: expose the source-backed Apple fields omitted by the former basic card.
 * Invocation: PlaceBody, beneath photos, in its existing vertical scroll container.
 * Contract: absent values stay absent; provider attribution/links remain attached to content.
 * Visual: native Hours, About, Good to Know, reviews, actions, venue and related-place sections.
 * Verification: live-source parser contract and syntax; card scrolling/link interaction pending. */
@Composable
internal fun ApplePlaceSections(place: Place) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        place.hours?.let { PlaceSection("Hours", listOfNotNull(it, place.nextTransition).joinToString("\n")) }
        if (place.weeklyHours.isNotEmpty()) PlaceSection("Weekly Hours", place.weeklyHours.joinToString("\n"))
        place.availablePhotoCount?.takeIf { it > place.photoUrls.size }?.let { total ->
            Credit("${place.photoUrls.size} photos loaded · $total listed by Apple Maps",
                "https://maps.apple.com/place?coordinate=${place.lat},${place.lon}")
        }
        if (place.address.isNotBlank()) PlaceSection("Address", place.address)
        place.description?.let { PlaceSection("About", it) }
        place.aboutAttribution?.let { Credit(it.text, it.uri) }
        if (place.amenities.isNotEmpty()) PlaceSection("Good to Know", place.amenities.joinToString(" · "))
        place.placeActions.forEach { Credit(it.kind.name.lowercase().replaceFirstChar(Char::uppercase), it.url) }
        place.menuUrl?.let { Credit("Menu", it) }
        place.reviews.forEach { review ->
            PlaceSection(review.author.ifBlank { "Review" }, review.text)
            review.authorUri?.let { Credit("Review source", it) }
        }
        if (place.reviews.isNotEmpty()) place.ratingSource?.let { Credit(it, null) }
        place.airportDetails?.let { airport ->
            airport.code?.let { PlaceSection("Airport", it) }
            airport.terminals.forEach { PlaceSection(it.name, it.levels.joinToString(" · ")) }
            if (airport.airlines.isNotEmpty()) PlaceSection("Airlines", airport.airlines.joinToString(" · "))
            airport.elevationMeters?.let { PlaceSection("Elevation", "${it.toInt()} m") }
            airport.browseCategories.forEach { category ->
                BasicText(category.label, Modifier.fillMaxWidth().clickable { PlaceSearch.search(category.query) }.padding(vertical = 8.dp),
                    style = TextStyle(fontFamily = MapsTypography.family, color = ChromeGlass.blue, fontSize = 16.sp))
            }
        }
        if (place.relatedPlaces.isNotEmpty()) {
            PlaceSection("Also Here", "")
            place.relatedPlaces.forEach { related ->
                BasicText(related.name, Modifier.fillMaxWidth().clickable { PlaceSearch.openPlaceId(related.id) }.padding(vertical = 10.dp),
                    style = TextStyle(fontFamily = MapsTypography.family, color = ChromeGlass.blue, fontSize = 16.sp))
            }
        }
        place.dataAttributions.forEach { Credit(it.text, it.uri) }
        Credit("Apple Maps place information", "https://maps.apple.com/place?coordinate=${place.lat},${place.lon}")
    }
}

@Composable
private fun PlaceSection(title: String, text: String) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        BasicText(title, style = TextStyle(fontFamily = MapsTypography.family, fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.Black))
        if (text.isNotBlank()) BasicText(text, style = TextStyle(fontFamily = MapsTypography.family, fontSize = 16.sp, color = Color.Black))
    }
}

@Composable
private fun Credit(text: String, url: String?) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val allowed = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    BasicText(text, Modifier.fillMaxWidth().then(if (allowed == null) Modifier else Modifier.clickable {
        try { uri.openUri(allowed) } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "No app can open this link", android.widget.Toast.LENGTH_SHORT).show()
        }
    }).padding(vertical = 6.dp), style = TextStyle(fontFamily = MapsTypography.family, fontSize = 14.sp,
        color = if (allowed == null) ChromeGlass.gray else ChromeGlass.blue))
}
