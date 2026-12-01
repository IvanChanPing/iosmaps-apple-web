package com.iosmaps.rea

import androidx.compose.animation.*
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.text.BasicText
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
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
import com.example.applemaps.map.AirportDetails
import com.example.applemaps.map.Place
import com.example.applemaps.map.PlaceAccessPoint
import com.example.applemaps.map.PlaceActionKind
import com.example.applemaps.map.PlaceAmenity
import com.example.applemaps.map.RelatedPlace
import com.example.applemaps.ui.GalleryPhoto
import com.example.applemaps.ui.PhotoGalleryViewer
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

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

/** Purpose: the rich place sections below the photos, each drawn with the look of the same section in
 * IvanChanPing/applemaps-consumer-nav (user 2026-12-01: keep the new order, make every section resemble the original,
 * add the original's sections that were missing). Invocation: PlaceBody beneath photos; onDirections = card Directions.
 * Contract: same Place data; absent values stay absent. Visual: 24sp bold titles, white r16 platters (pad 20), 14sp grey
 * labels, 17sp body; Details (Hours + Website/Phone/Address), Good to Know icon rows, action buttons, rating summary +
 * review cards, Airport Directory chips/panels, Also at This Location cards, one small source line.
 * Verification: compile only; on-device look unverified. */
@Composable
internal fun ApplePlaceSections(place: Place, onDirections: () -> Unit = {}) {
    val hasContact = place.website != null || place.phone != null || place.address.isNotBlank()
    val hasHours = place.hours != null || place.weeklyHours.isNotEmpty()
    val hasRating = place.rating != null && (place.ratingCount ?: 0) > 0
    Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        if (hasHours || hasContact) PlatterTitle("Details")
        if (hasHours) HoursPlatter(place)
        place.availablePhotoCount?.takeIf { it > place.photoUrls.size }?.let { total ->
            Credit("${place.photoUrls.size} photos loaded · $total listed by Apple Maps",
                "https://maps.apple.com/place?coordinate=${place.lat},${place.lon}")
        }
        if (hasContact) ContactPlatter(place, onDirections)
        place.description?.let { AboutSection(it, place.aboutAttribution) }
        val amenities = place.amenityDetails.ifEmpty { place.amenities.map(::PlaceAmenity) }
        if (amenities.isNotEmpty()) Column {
            PlatterTitle("Good to Know")
            Platter { amenities.forEachIndexed { i, a -> if (i > 0) Spacer(Modifier.height(4.dp)); AmenityRow(a) } }
        }
        PlaceActionButtons(place)
        if (hasRating || place.reviews.isNotEmpty()) RatingsReviews(place, hasRating)
        if (!hasRating && place.reviews.isNotEmpty()) place.ratingSource?.let { Credit(it, null) }
        place.airportDetails?.let { AirportDirectory(it) }
        if (place.relatedPlaces.isNotEmpty()) AlsoAtThisLocation(place.relatedPlaces)
        SourceLine(place)
    }
}

private val PlatterText = Color(0xFF1D1D1F)
private val PlatterMuted = Color(0xFF6E6E73)
private val PlatterLink = Color(0xFF007AFF)
private val PlatterOpen = Color(0xFF65C366)
private val PlatterClosed = Color(0xFFE8534E)
private val PlatterLine = Color(0xFFE8E8ED)      // original borderMuted
private val PlatterCircle = Color(0xFFE5E5EA)    // original icon circles
private val PlatterStar = Color(0xFFF5A623)
private val PlatterOrange = Color(0xFFFF9500)

private fun platterBody(size: Float = LiveTune.platterBodySize, color: Color = PlatterText) =
    TextStyle(fontFamily = MapsTypography.family, fontSize = size.sp, color = color)

@Composable
private fun PlatterTitle(title: String) {
    BasicText(title, Modifier.padding(top = 10.dp, bottom = 2.dp), style = TextStyle(fontFamily = MapsTypography.family,
        fontSize = LiveTune.platterTitleSize.sp, fontWeight = FontWeight.Bold, color = PlatterText))
}

@Composable
private fun PlatterLabel(label: String) {
    BasicText(label, Modifier.padding(bottom = 3.dp), style = platterBody(LiveTune.platterLabelSize, PlatterMuted))
}

@Composable
private fun Platter(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(LiveTune.platterCorner.dp))
        .background(Color.White.copy(alpha = LiveTune.platterAlpha)).padding(LiveTune.platterPad.dp), content = content)
}

@Composable
private fun PlatterDivider(thickness: Float = 1f) {
    Box(Modifier.fillMaxWidth().height(thickness.dp).background(PlatterLine))
}

@Composable
private fun Glyph(icon: Int, size: Float, tint: Color, modifier: Modifier = Modifier) {
    Image(painterResource(icon), null, modifier.size(size.dp), colorFilter = ColorFilter.tint(tint))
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

/** Original Hours platter (grey label, today's hours, Open/Closed, down-arrow); the arrow folds the weekly list,
 * which starts open so Weekly Hours stays visible. */
@Composable
private fun HoursPlatter(place: Place) {
    var expanded by remember(place.name, place.weeklyHours) { mutableStateOf(true) }
    Platter {
        Row(Modifier.fillMaxWidth().clickable(enabled = place.weeklyHours.isNotEmpty()) { expanded = !expanded },
            verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                PlatterLabel("Hours")
                place.hours?.let { BasicText(smallAmPm(it), style = platterBody()) }
                place.open?.let { BasicText(if (it) "Open" else "Closed", style = platterBody(color = if (it) PlatterOpen else PlatterClosed)) }
            }
            if (place.weeklyHours.isNotEmpty()) Glyph(R.drawable.ic_chevron_down, 14f, PlatterMuted)
        }
        if (expanded && place.weeklyHours.isNotEmpty()) {
            Spacer(Modifier.height(12.dp))
            place.weeklyHours.forEach { day ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    BasicText(day.substringBefore(": "), Modifier.width(LiveTune.platterDayWidth.dp), style = platterBody(LiveTune.platterLabelSize, PlatterMuted))
                    BasicText(smallAmPm(day.substringAfter(": ", day)), Modifier.weight(1f), style = platterBody(LiveTune.platterHoursSize))
                }
            }
        }
    }
}

/** Original contact platter: Website (host, blue), Phone (blue), Address with a round directions button. */
@Composable
private fun ContactPlatter(place: Place, onDirections: () -> Unit) {
    val context = LocalContext.current
    fun open(intent: android.content.Intent) = try { context.startActivity(intent) } catch (_: android.content.ActivityNotFoundException) {
        android.widget.Toast.makeText(context, "No app can open this", android.widget.Toast.LENGTH_SHORT).show()
    }
    Platter {
        val rows = buildList<@Composable () -> Unit> {
            place.website?.let { w ->
                val url = if (w.startsWith("http")) w else "https://$w"
                add { ContactRow("Website", url.removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore("/")) {
                    open(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(url))) } }
            }
            place.phone?.let { p -> add { ContactRow("Phone", p) {
                open(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:" + p.filter { it.isDigit() || it == '+' }))) } } }
            if (place.address.isNotBlank()) add {
                Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        BasicText("Address", style = platterBody(LiveTune.platterLabelSize, PlatterMuted))
                        Spacer(Modifier.height(2.dp))
                        BasicText(place.address, style = platterBody())
                    }
                    Spacer(Modifier.width(12.dp))
                    Box(Modifier.size(30.dp).clip(CircleShape).background(PlatterCircle).clickable { onDirections() }, contentAlignment = Alignment.Center) {
                        Glyph(R.drawable.ic_arrow_triangle_turn_up_right_semibold, 14f, PlatterLink)
                    }
                }
            }
        }
        rows.forEachIndexed { i, row -> if (i > 0) PlatterDivider(); row() }
    }
}

@Composable
private fun ContactRow(label: String, value: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick).padding(vertical = 10.dp)) {
        BasicText(label, style = platterBody(LiveTune.platterLabelSize, PlatterMuted))
        Spacer(Modifier.height(2.dp))
        BasicText(value, style = platterBody(color = PlatterLink))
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

private fun amenityIcon(a: PlaceAmenity): Int {
    val n = listOfNotNull(a.name, a.symbolName).joinToString(" ").lowercase()
    return when {
        "reservation" in n -> R.drawable.ic_reservations
        "apple pay" in n -> R.drawable.ic_applepay
        "contactless" in n -> R.drawable.ic_nfccontactlesspayment
        "wheelchair" in n || "accessible" in n -> R.drawable.ic_accessiblewheelchair
        "curbside" in n -> R.drawable.ic_car_fill
        "cash" in n -> R.drawable.ic_cashonly
        "credit" in n || "card" in n -> R.drawable.ic_creditcard_fill
        "wi-fi" in n || "wifi" in n -> R.drawable.ic_wifi
        else -> R.drawable.ic_checkmark
    }
}

@Composable
private fun AmenityRow(a: PlaceAmenity) {
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Glyph(amenityIcon(a), 22f, PlatterText)
        Spacer(Modifier.width(14.dp))
        BasicText(a.name, style = platterBody())
    }
}

/** Menu / Reserve / Tickets / Order / Showtimes as the original's grey 52dp buttons (blue glyph + 11sp label). */
@Composable
private fun PlaceActionButtons(place: Place) {
    val uri = LocalUriHandler.current
    val items = listOfNotNull(place.menuUrl?.let { Triple(R.drawable.ic_menucard_fill, "Menu", it) }) +
        place.placeActions.map {
            when (it.kind) {
                PlaceActionKind.RESERVE -> Triple(R.drawable.ic_calendar_badge_clock, "Reserve", it.url)
                PlaceActionKind.TICKETS -> Triple(R.drawable.ic_ticket_fill, "Tickets", it.url)
                PlaceActionKind.ORDER -> Triple(R.drawable.ic_takeoutbag_and_cup_and_straw_fill, "Order", it.url)
                PlaceActionKind.SHOWTIMES -> Triple(R.drawable.ic_ticket_fill, "Showtimes", it.url)
            }
        }
    if (items.isEmpty()) return
    val scroll = items.size > 5
    Row((if (scroll) Modifier.horizontalScroll(rememberScrollState()) else Modifier).fillMaxWidth().padding(top = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items.forEach { (icon, label, url) ->
            Column((if (scroll) Modifier.width(84.dp) else Modifier.weight(1f)).height(52.dp).clip(RoundedCornerShape(10.dp))
                .background(Color(0x0F000000)).clickable { runCatching { uri.openUri(url) } },
                horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                Glyph(icon, 20f, Color(0xFF0088FA))
                Spacer(Modifier.height(3.dp))
                BasicText(label, style = platterBody(11f, Color(0xFF0088FA)).copy(fontWeight = FontWeight.SemiBold))
            }
        }
    }
}

@Composable
private fun StarRow(value: Double, size: Float) {
    BasicText((0 until 5).joinToString("") { if (value >= it + 0.5) "★" else "☆" }, style = TextStyle(color = PlatterStar, fontSize = size.sp))
}

/** Original "Ratings & Reviews": rating summary card (source, score, stars, count) then one card per review. */
@Composable
private fun RatingsReviews(place: Place, hasRating: Boolean) {
    val uri = LocalUriHandler.current
    Column {
        PlatterTitle("Ratings & Reviews")
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (hasRating) {
                val rating = place.rating ?: 0.0
                val stars5 = if (rating <= 1.0) rating * 5 else rating
                Column(Modifier.width(150.dp).height(LiveTune.reviewCardHeight.dp).clip(RoundedCornerShape(LiveTune.platterCorner.dp))
                    .background(Color.White.copy(alpha = LiveTune.platterAlpha)).padding(16.dp)) {
                    BasicText(place.ratingSource ?: "Ratings", style = platterBody(15f, PlatterMuted).copy(fontWeight = FontWeight.SemiBold))
                    Spacer(Modifier.weight(1f))
                    BasicText(String.format(java.util.Locale.US, "%.1f", stars5), style = platterBody(30f).copy(fontWeight = FontWeight.Bold))
                    Spacer(Modifier.height(4.dp))
                    StarRow(stars5, 14f)
                    Spacer(Modifier.height(4.dp))
                    BasicText("${place.ratingCount} ratings", style = platterBody(13f, PlatterMuted))
                }
            }
            place.reviews.forEach { review ->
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
                        review.rating?.let { StarRow(it.toDouble(), LiveTune.reviewStarSize) }
                    }
                }
            }
        }
    }
}

private fun airportIcon(label: String): Int = when (label.lowercase()) {
    "bag claims" -> R.drawable.ic_bag_fill
    "food", "drinks" -> R.drawable.ic_fork_knife
    "shops" -> R.drawable.ic_bag
    "restrooms" -> R.drawable.ic_restroomsfamilyrestroom
    else -> R.drawable.ic_building_2_fill
}

/** Original Airport Directory: title with code, category chips, Terminals / Airlines / Venue Information panels. */
@Composable
private fun AirportDirectory(d: AirportDetails) {
    var airlinesExpanded by remember(d) { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        PlatterTitle(listOfNotNull("Airport Directory", d.code).joinToString(" · "))
        if (d.browseCategories.isNotEmpty()) Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            d.browseCategories.forEach { c ->
                Row(Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White).clickable { PlaceSearch.search(c.query) }
                    .padding(horizontal = 14.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
                    Glyph(airportIcon(c.label), 18f, PlatterLink)
                    Spacer(Modifier.width(8.dp))
                    BasicText(c.label, style = platterBody(15f).copy(fontWeight = FontWeight.SemiBold))
                }
            }
        }
        if (d.terminals.isNotEmpty()) Column {
            PlatterTitle("Terminals")
            Platter {
                d.terminals.forEachIndexed { i, t ->
                    if (i > 0) PlatterDivider(0.5f)
                    Column(Modifier.padding(vertical = 8.dp)) {
                        BasicText(t.name, style = platterBody().copy(fontWeight = FontWeight.SemiBold))
                        if (t.levels.isNotEmpty()) BasicText(t.levels.joinToString(" · "), style = platterBody(14f, PlatterMuted).copy(lineHeight = 18.sp))
                    }
                }
            }
        }
        if (d.airlines.isNotEmpty()) Column {
            PlatterTitle("Airlines")
            Platter {
                (if (airlinesExpanded) d.airlines else d.airlines.take(5)).forEach { BasicText(it, Modifier.padding(vertical = 5.dp), style = platterBody()) }
                if (d.airlines.size > 5) BasicText(if (airlinesExpanded) "Less" else "More",
                    Modifier.clickable { airlinesExpanded = !airlinesExpanded }.padding(top = 8.dp), style = platterBody(color = PlatterLink))
            }
        }
        if (d.accessPoints.isNotEmpty() || d.elevationMeters != null) Column {
            PlatterTitle("Venue Information")
            Platter {
                val walking = d.accessPoints.count(PlaceAccessPoint::walking)
                val driving = d.accessPoints.count(PlaceAccessPoint::driving)
                if (walking > 0) BasicText("$walking walking entrances", Modifier.padding(vertical = 4.dp), style = platterBody())
                if (driving > 0) BasicText("$driving driving entrances", Modifier.padding(vertical = 4.dp), style = platterBody())
                d.elevationMeters?.let { BasicText(String.format(java.util.Locale.US, "Elevation · %.1f m", it), Modifier.padding(vertical = 4.dp), style = platterBody()) }
            }
        }
    }
}

@Composable
private fun RelatedRating(p: RelatedPlace) {
    val score = p.rating
    val max = p.ratingMaximum
    if (score != null && max != null && max > 0.0) {
        val value = if (max <= 5.0) String.format(java.util.Locale.US, "★ %.1f", score) else "👍 ${(score / max * 100).roundToInt()}%"
        BasicText(listOfNotNull(p.ratingSource, value, p.ratingCount?.let { "($it)" }).joinToString(" · "),
            style = platterBody(13f, if (max <= 5.0) PlatterOrange else PlatterMuted), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Original "Also at This Location": sideways cards (first 6); More switches to a full list with chevrons. */
@Composable
private fun AlsoAtThisLocation(places: List<RelatedPlace>) {
    var expanded by remember(places) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { PlatterTitle("Also at This Location") }
            if (places.size > 6) BasicText(if (expanded) "Less" else "More", Modifier.clickable { expanded = !expanded }.padding(8.dp),
                style = platterBody(color = PlatterLink))
        }
        Spacer(Modifier.height(8.dp))
        if (expanded) {
            Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White)) {
                places.forEachIndexed { i, p ->
                    Row(Modifier.fillMaxWidth().clickable { PlaceSearch.openPlaceId(p.id) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(36.dp).clip(CircleShape).background(PlatterCircle), contentAlignment = Alignment.Center) {
                            Glyph(R.drawable.ic_mappin_and_ellipse, 18f, PlatterMuted)
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            BasicText(p.name, style = platterBody().copy(fontWeight = FontWeight.SemiBold))
                            RelatedRating(p)
                        }
                        Glyph(R.drawable.ic_chevron_forward_semibold, 14f, PlatterMuted)
                    }
                    if (i < places.lastIndex) PlatterDivider(0.5f)
                }
            }
        } else {
            Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                places.take(6).forEach { p ->
                    Column(Modifier.width(150.dp).height(150.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
                        .clickable { PlaceSearch.openPlaceId(p.id) }.padding(16.dp)) {
                        Box(Modifier.size(34.dp).clip(CircleShape).background(PlatterCircle), contentAlignment = Alignment.Center) {
                            Glyph(R.drawable.ic_car_fill, 18f, PlatterMuted)
                        }
                        Spacer(Modifier.height(10.dp))
                        BasicText(p.name, style = platterBody(16f).copy(fontWeight = FontWeight.SemiBold), maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.weight(1f))
                        RelatedRating(p)
                    }
                }
            }
        }
    }
}

/** Original bottom line: small grey "Google Maps · source · source" (links blue), plus the Apple Maps place link. */
@Composable
private fun SourceLine(place: Place) {
    val uri = LocalUriHandler.current
    val parts = buildList {
        if (place.ratingSource == "Google") add("Google Maps" to null)
        place.dataAttributions.forEach { add(it.text to it.uri) }
        add("Apple Maps place information" to "https://maps.apple.com/place?coordinate=${place.lat},${place.lon}")
    }
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(vertical = 10.dp)) {
        parts.forEachIndexed { i, (text, url) ->
            if (i > 0) BasicText(" · ", style = platterBody(12f, PlatterMuted))
            val link = url?.takeIf { it.startsWith("https://") || it.startsWith("http://") }
            BasicText(text, if (link == null) Modifier else Modifier.clickable { runCatching { uri.openUri(link) } },
                style = platterBody(12f, if (link == null) PlatterMuted else PlatterLink))
        }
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
