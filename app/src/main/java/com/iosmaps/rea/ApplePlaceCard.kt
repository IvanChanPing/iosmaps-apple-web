package com.iosmaps.rea

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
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
        if (place.hours != null || place.weeklyHours.isNotEmpty()) HoursPlatter(place)
        place.availablePhotoCount?.takeIf { it > place.photoUrls.size }?.let { total ->
            Credit("${place.photoUrls.size} photos loaded · $total listed by Apple Maps",
                "https://maps.apple.com/place?coordinate=${place.lat},${place.lon}")
        }
        if (place.address.isNotBlank()) Platter { PlatterLabel("Address"); BasicText(place.address, style = platterBody()) }
        place.description?.let { AboutSection(it, place.aboutAttribution) }
        if (place.amenities.isNotEmpty()) PlaceSection("Good to Know", place.amenities.joinToString(" · "))
        place.placeActions.forEach { Credit(it.kind.name.lowercase().replaceFirstChar(Char::uppercase), it.url) }
        place.menuUrl?.let { Credit("Menu", it) }
        if (place.reviews.isNotEmpty()) ReviewCards(place.reviews)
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

/* Look of the applemaps-consumer-nav card, applied ONLY to Hours/Weekly Hours, Address, About and Reviews
 * (user 2026-12-01: "match the LOOK not the function"): 24sp bold section titles, white rounded platters, grey 14sp
 * labels, 17sp body, review cards in a sideways row. No collapse chevron, directions button or rating card.
 * Sizes: LiveTune.platter*. Verification: compile only; on-device look unverified. */
private val PlatterText = Color(0xFF1D1D1F)
private val PlatterMuted = Color(0xFF6E6E73)
private val PlatterLink = Color(0xFF007AFF)
private val PlatterOpen = Color(0xFF65C366)
private val PlatterClosed = Color(0xFFE8534E)

private fun platterBody(size: Float = LiveTune.platterBodySize, color: Color = PlatterText) =
    TextStyle(fontFamily = MapsTypography.family, fontSize = size.sp, color = color)

@Composable
private fun PlatterTitle(title: String) {
    BasicText(title, Modifier.padding(top = 10.dp, bottom = 2.dp), style = TextStyle(fontFamily = MapsTypography.family,
        fontSize = LiveTune.platterTitleSize.sp, fontWeight = FontWeight.Bold, color = PlatterText))
}

@Composable
private fun PlatterLabel(label: String) {
    BasicText(label, Modifier.padding(bottom = 2.dp), style = platterBody(LiveTune.platterLabelSize, PlatterMuted))
}

@Composable
private fun Platter(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(LiveTune.platterCorner.dp))
        .background(Color.White.copy(alpha = LiveTune.platterAlpha)).padding(LiveTune.platterPad.dp), content = content)
}

/** "10:30 AM – 8:00 PM" with AM/PM drawn smaller. */
private fun smallAmPm(text: String) = buildAnnotatedString {
    var last = 0
    for (m in Regex("\\b(AM|PM)\\b").findAll(text)) {
        append(text.substring(last, m.range.first))
        withStyle(SpanStyle(fontSize = LiveTune.platterAmPmSize.sp)) { append(m.value) }
        last = m.range.last + 1
    }
    append(text.substring(last))
}

/** Hours + Weekly Hours in one platter: today's hours, Open/Closed · next change, then every day listed. */
@Composable
private fun HoursPlatter(place: Place) {
    Platter {
        PlatterLabel("Hours")
        place.hours?.let { BasicText(smallAmPm(it), style = platterBody()) }
        if (place.open != null || place.nextTransition != null) {
            Row {
                place.open?.let { BasicText(if (it) "Open" else "Closed", style = platterBody(color = if (it) PlatterOpen else PlatterClosed)) }
                place.nextTransition?.let { BasicText((if (place.open != null) " · " else "") + it, style = platterBody()) }
            }
        }
        if (place.weeklyHours.isNotEmpty()) Spacer(Modifier.height(12.dp))
        place.weeklyHours.forEach { day ->
            Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                BasicText(day.substringBefore(": "), Modifier.width(LiveTune.platterDayWidth.dp), style = platterBody(LiveTune.platterLabelSize, PlatterMuted))
                BasicText(smallAmPm(day.substringAfter(": ", day)), Modifier.weight(1f), style = platterBody(LiveTune.platterHoursSize))
            }
        }
    }
}

@Composable
private fun AboutSection(text: String, attribution: com.example.applemaps.map.PlaceAttribution?) {
    var expanded by remember(text) { mutableStateOf(false) }
    Column {
        PlatterTitle("About")
        Platter {
            BasicText(text, style = platterBody().copy(lineHeight = LiveTune.platterAboutLineHeight.sp),
                maxLines = if (expanded) Int.MAX_VALUE else LiveTune.platterAboutLines, overflow = TextOverflow.Ellipsis)
            if (text.length > 220) {
                BasicText(if (expanded) "Less" else "More", Modifier.padding(top = 8.dp).clickable { expanded = !expanded },
                    style = platterBody(color = PlatterLink))
            }
            attribution?.let { Credit("More on ${it.text}", it.uri, Modifier.padding(top = 6.dp), LiveTune.platterCreditSize, PlatterLink) }
        }
    }
}

@Composable
private fun ReviewCards(reviews: List<com.example.applemaps.map.Review>) {
    val uri = LocalUriHandler.current
    Column {
        PlatterTitle("Ratings & Reviews")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            reviews.forEach { review ->
                Column(Modifier.width(LiveTune.reviewCardWidth.dp).height(LiveTune.reviewCardHeight.dp)
                    .clip(RoundedCornerShape(LiveTune.platterCorner.dp)).background(Color.White.copy(alpha = LiveTune.platterAlpha)).padding(16.dp)) {
                    BasicText(review.text, Modifier.weight(1f), style = platterBody(LiveTune.reviewTextSize).copy(lineHeight = 20.sp),
                        maxLines = 4, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        val link = review.authorUri?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
                        BasicText(listOfNotNull(review.author.ifBlank { null }, review.relativePublishTime).joinToString(" · "),
                            Modifier.weight(1f).then(if (link == null) Modifier else Modifier.clickable { runCatching { uri.openUri(link) } }),
                            style = platterBody(14f, if (link == null) PlatterText else PlatterLink).copy(fontWeight = FontWeight.SemiBold),
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        review.rating?.let { r ->
                            BasicText((1..5).joinToString("") { if (r >= it) "★" else "☆" },
                                style = TextStyle(color = Color(0xFFF5A623), fontSize = LiveTune.reviewStarSize.sp))
                        }
                    }
                }
            }
        }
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
private fun Credit(text: String, url: String?, modifier: Modifier = Modifier, size: Float = 14f, linkColor: Color = ChromeGlass.blue) {
    val uri = LocalUriHandler.current
    val context = LocalContext.current
    val allowed = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
    BasicText(text, modifier.fillMaxWidth().then(if (allowed == null) Modifier else Modifier.clickable {
        try { uri.openUri(allowed) } catch (_: android.content.ActivityNotFoundException) {
            android.widget.Toast.makeText(context, "No app can open this link", android.widget.Toast.LENGTH_SHORT).show()
        }
    }).padding(vertical = 6.dp), style = TextStyle(fontFamily = MapsTypography.family, fontSize = size.sp,
        color = if (allowed == null) ChromeGlass.gray else linkColor))
}
