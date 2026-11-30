package com.example.applemaps.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iosmaps.rea.R
import com.iosmaps.rea.DiagLog
import com.example.applemaps.map.AirportBrowseCategory
import com.example.applemaps.map.AirportDetails
import com.example.applemaps.map.Place
import com.example.applemaps.map.PlaceActionKind
import com.example.applemaps.map.PlaceAccessPoint
import com.example.applemaps.map.PlaceAmenity
import com.example.applemaps.map.RelatedPlace
import com.example.applemaps.map.RestaurantMenu
import com.example.applemaps.map.RestaurantMenuItem
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import com.example.applemaps.ui.theme.LocalAppleColors
import kotlin.math.roundToInt

/**
 * Port note: reused from applemaps-consumer-nav for the host's two native card modes.
 * Resource and diagnostics imports target the host; all source photos remain reachable and weekly hours expand.
 * Verification for this integration is source-only; donor historical checks below are not fork UI proof.
 * Place card — split into the always-visible HEADER (title/subtitle/actions + close) and the scrollable
 * DETAILS body, matching the measured maps.apple.com card (spec/layout/measure_all.json):
 * title 28sp/700 · subtitle 14sp ("Category · " + accent locality) · Directions 52dp with a white circular
 * badge/blue turn glyph · Share/Close 30dp
 * circles (bg rgba(199,199,199,0.36)) · Hours/Ratings/Accepts before media · "Details" 20sp/600 ·
 * platter cells (14sp title / 17sp content). Source-backed Menu/Reserve/Tickets/Order/Showtimes actions join
 * Call/Website when available; overflow scrolls horizontally, and Menu opens a separate sheet above this card.
 * Proven with real searches/taps for Sisters, 230 Fifth, AMC Empire 25, and The Metropolitan Museum of Art.
 */
@Composable
fun PlaceCardHeader(
    place: Place,
    onDirections: () -> Unit = {},
    onMenu: () -> Unit = {},
    onClose: () -> Unit = {},
) {
    val c = LocalAppleColors.current
    val context = LocalContext.current
    // P1 3.3: transition state (not a plain Boolean) so the More popover can play its 150ms exit before unmounting
    val moreState = remember { androidx.compose.animation.core.MutableTransitionState(false) }
    fun fire(i: android.content.Intent) { runCatching { context.startActivity(i) } }
    fun webUrl() = place.website?.let { if (it.startsWith("http")) it else "https://$it" }
    fun share() = fire(android.content.Intent.createChooser(
        android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
            .putExtra(android.content.Intent.EXTRA_TEXT, listOfNotNull(place.name, place.address.ifBlank { null }, webUrl()).joinToString("\n")), "Share"))
    Column(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 4.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(place.name, color = c.glyphDefault, fontSize = 28.sp, fontWeight = FontWeight.Bold, lineHeight = 32.sp)
                Spacer(Modifier.height(4.dp))
                // placeCategoryLocalityLine — muted category + blue locality; always one line so it cannot
                // increase the resting card height. Long localities truncate at the trailing edge.
                Text(
                    buildAnnotatedString {
                        withStyle(SpanStyle(color = c.glyphMuted)) { append(place.category) }
                        if (place.locality.isNotEmpty()) {
                            withStyle(SpanStyle(color = c.glyphMuted)) { append(" · ") }
                            withStyle(SpanStyle(color = Color(0xFF0A7BFF))) { append(place.locality) }
                        }
                    },
                    fontSize = 14.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CircleIconButton(R.drawable.ic_square_and_arrow_up, "Share") { share() }
            Spacer(Modifier.width(8.dp))
            CircleIconButton(R.drawable.ic_xmark, "Close", iconSize = 12.dp, onClick = onClose)
        }
        Spacer(Modifier.height(16.dp))
        // placeActionRow — gray 52dp rounded buttons below the subtitle; equal width through five, then scroll.
        val actionCount = 2 + listOf(place.phone, place.website, place.menuUrl).count { !it.isNullOrEmpty() } +
            place.placeActions.size
        val actionRowModifier = if (actionCount > 5) {
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState())
        } else Modifier.fillMaxWidth()
        Row(actionRowModifier, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            fun actionModifier() = if (actionCount > 5) Modifier.width(84.dp) else Modifier.weight(1f)
            ActionButton(
                R.drawable.ic_action_turn,
                "Directions",
                actionModifier(),
                primary = true,
                iconSize = 18.dp,
                iconBadge = true,
                onClick = onDirections,
            )
            if (!place.phone.isNullOrEmpty()) ActionButton(R.drawable.ic_phone_fill, "Call", actionModifier()) {
                fire(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:${place.phone}")))
            }
            if (!place.website.isNullOrEmpty()) ActionButton(R.drawable.ic_safari_fill, "Website", actionModifier()) {
                webUrl()?.let { fire(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(it))) }
            }
            if (place.menuUrl != null) ActionButton(R.drawable.ic_menucard_fill, "Menu", actionModifier(), onClick = onMenu)
            place.placeActions.forEach { action ->
                val (icon, label) = when (action.kind) {
                    PlaceActionKind.RESERVE -> R.drawable.ic_calendar_badge_clock to "Reserve"
                    PlaceActionKind.TICKETS -> R.drawable.ic_ticket_fill to "Tickets"
                    PlaceActionKind.ORDER -> R.drawable.ic_takeoutbag_and_cup_and_straw_fill to "Order"
                    PlaceActionKind.SHOWTIMES -> R.drawable.ic_ticket_fill to "Showtimes"
                }
                ActionButton(icon, label, actionModifier()) {
                    fire(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(action.url)))
                }
            }
            Box(actionModifier()) {
                ActionButton(R.drawable.ic_action_ellipsis, "More", Modifier.fillMaxWidth(), iconSize = 18.dp) {
                    moreState.targetState = true
                }
                // P1 3.3: the More menu pops with the extracted iOS overshoot (PopoverPop) instead of Material's
                // DropdownMenu motion; the Popup stays mounted until the exit finishes (currentState catches up).
                if (moreState.currentState || moreState.targetState) {
                    androidx.compose.ui.window.Popup(
                        alignment = Alignment.TopEnd,
                        properties = androidx.compose.ui.window.PopupProperties(focusable = true),
                        onDismissRequest = { moreState.targetState = false },
                    ) {
                        com.example.applemaps.ui.components.PopoverPop(moreState) {
                            // white rounded menu card with soft shadow — same rows the DropdownMenu had
                            Column(Modifier.shadow(8.dp, RoundedCornerShape(12.dp)).clip(RoundedCornerShape(12.dp)).background(Color.White)) {
                                DropdownMenuItem(text = { Text("Share…") }, onClick = { moreState.targetState = false; share() })
                                place.phone?.let { p -> DropdownMenuItem(text = { Text("Call $p") }, onClick = { moreState.targetState = false; fire(android.content.Intent(android.content.Intent.ACTION_DIAL, android.net.Uri.parse("tel:$p"))) }) }
                                webUrl()?.let { u -> DropdownMenuItem(text = { Text("Open Website") }, onClick = { moreState.targetState = false; fire(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u))) }) }
                                if (place.address.isNotEmpty()) DropdownMenuItem(text = { Text("Copy Address") }, onClick = {
                                    moreState.targetState = false
                                    (context.getSystemService(android.content.Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager)
                                        ?.setPrimaryClip(android.content.ClipData.newPlainText("address", place.address))
                                })
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ActionButton(
    icon: Int,
    label: String,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    iconSize: androidx.compose.ui.unit.Dp = 20.dp,
    iconBadge: Boolean = false,
    onClick: () -> Unit,
) {
    val c = LocalAppleColors.current
    val bg = if (primary) c.fillActionBrandAccentDefault else Color(0x0F000000)   // primary=brand fill; rest=rgba(0,0,0,0.06)
    val fg = if (primary) Color.White else Color(0xFF0088FA)                       // traced sc-unified-action-row-item color
    Column(
        modifier.height(52.dp).clip(RoundedCornerShape(10.dp)).background(bg).applePressScale(onClick),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        if (iconBadge) {
            Box(Modifier.size(iconSize).clip(CircleShape).background(Color.White), contentAlignment = Alignment.Center) {
                Image(
                    painterResource(icon),
                    label,
                    Modifier.size(12.dp),
                    colorFilter = ColorFilter.tint(Color(0xFF007AFF)),
                )
            }
        } else {
            Image(painterResource(icon), label, Modifier.size(iconSize), colorFilter = ColorFilter.tint(fg))
        }
        Spacer(Modifier.height(3.dp))
        Text(label, color = fg, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
    }
}

// Full place-card body — traced from maps.apple.com: white r16 platters (sc-platter-container, pad 20) on
// the #F2F2F2 card, each detail section under a 20sp/600 header. Photos scroll edge-to-edge. Each section
// renders only when its data is present, so a data source just needs to populate the Place fields.
private val CardGreen = Color(0xFF65C366)   // "Open" — traced sc-opening-state rgb(101,195,102)
private val CardRed = Color(0xFFE8534E)     // "Closed"
private val CardOrange = Color(0xFFFF9500)  // "Closing Soon"

// Ribbon columns are content-sized (the strip scrolls); a min width keeps them evenly spaced like Apple's.
private val RibbonColWidth = Modifier.widthIn(min = 88.dp)

/**
 * True when the place is open AND now is within ~30 min of today's closing time, parsed from the hours
 * string (e.g. "10:30 AM – 8:00 PM" → closes 20:00). Only refines an already-open place; never invents
 * open/closed. Returns false if hours can't be parsed ("Open 24 hours", empty) so we fall back to "Open".
 */
private fun closingSoon(place: Place): Boolean {
    if (place.open != true) return false
    val h = place.hours ?: return false
    val matches = Regex("(\\d{1,2})(?::(\\d{2}))?\\s*(AM|PM)", RegexOption.IGNORE_CASE).findAll(h).toList()
    val m = matches.lastOrNull() ?: return false   // last clock time = today's closing time
    var hour = m.groupValues[1].toIntOrNull() ?: return false
    val min = m.groupValues[2].toIntOrNull() ?: 0
    when (m.groupValues[3].uppercase()) {
        "PM" -> if (hour != 12) hour += 12
        "AM" -> if (hour == 12) hour = 0
    }
    var closeMin = hour * 60 + min
    val cal = java.util.Calendar.getInstance()
    val nowMin = cal.get(java.util.Calendar.HOUR_OF_DAY) * 60 + cal.get(java.util.Calendar.MINUTE)
    if (closeMin <= nowMin) closeMin += 24 * 60   // closes after midnight
    return (closeMin - nowMin) in 0..30
}

// COST value — four "$" where the first `level` are dark (glyphDefault) and the rest gray (glyphMuted).
@Composable private fun PriceLevel(level: Int) {
    val c = LocalAppleColors.current
    Text(
        buildAnnotatedString {
            repeat(4) { i -> withStyle(SpanStyle(color = if (i < level) c.glyphDefault else c.glyphMuted)) { append("$") } }
        },
        fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
}

@Composable
fun PlaceCardBody(
    place: Place,
    onPhotoClick: (Int, Rect?) -> Unit = { _, _ -> },
    onRelatedPlaceClick: (RelatedPlace) -> Unit = {},
    onAirportCategoryClick: (AirportBrowseCategory) -> Unit = {},
    onDirections: () -> Unit = {},
    loading: Boolean = false,
    distanceMiles: Double? = null,
) {
    val c = LocalAppleColors.current
    // P1 3.1: spinner → content CROSSFADES (150ms CSS ease-out, the traced .mw-card fade) instead of an instant swap
    androidx.compose.animation.Crossfade(loading,
        animationSpec = androidx.compose.animation.core.tween(150, easing = com.example.applemaps.ui.anim.AppleEasing.EaseOutStd),
        label = "cardLoad") { stillLoading ->
    if (stillLoading) {   // full data still fetching → spinner instead of blanks that fill in one by one
        Box(Modifier.fillMaxWidth().padding(vertical = 56.dp), contentAlignment = Alignment.Center) {
            androidx.compose.material3.CircularProgressIndicator(color = c.glyphMuted, strokeWidth = 3.dp)
        }
    } else {
    Column(Modifier.fillMaxWidth().padding(bottom = 24.dp)) {
        // placeSummaryRibbon — HOURS | RATINGS | ACCEPTS directly below actions, before visual media.
        RibbonStrip(place, distanceMiles)
        // Photos — edge-to-edge horizontal scroller (traced sc-photo-item 173x217 r16, 20dp start inset)
        if (place.photoUrls.isNotEmpty() || place.photoLabels.isNotEmpty()) {
            Spacer(Modifier.height(16.dp))
            PhotosRow(
                place.photoUrls,
                place.photoLabels,
                providerAttribution = "Google Maps".takeIf { place.ratingSource == "Google" },
                providerAttributions = place.photoAlbums.map { it.photos.firstOrNull()?.provider },
                onClick = onPhotoClick,
            )
        }
        // Look Around stays on the map above the sheet; AppleMapsScreen owns its thumbnail/control.
        if (!place.description.isNullOrEmpty()) AboutSection(place)
        if ((place.rating != null && (place.ratingCount ?: 0) > 0) || place.reviews.isNotEmpty()) RatingsReviews(place)
        if (place.amenities.isNotEmpty() || place.amenityDetails.isNotEmpty()) Section("Good to Know") {
            val amenities = place.amenityDetails.ifEmpty { place.amenities.map(::PlaceAmenity) }
            amenities.forEachIndexed { i, a -> if (i > 0) Spacer(Modifier.height(4.dp)); AmenityRow(a) }
        }
        if (place.relatedPlaces.isNotEmpty()) RelatedPlacesSection(place.relatedPlaces, onRelatedPlaceClick)
        else if (place.alsoHere.isNotEmpty()) Section("Also at This Location") {
            place.alsoHere.forEach { Text(it, color = c.glyphDefault, fontSize = 17.sp, modifier = Modifier.padding(vertical = 6.dp)) }
        }
        place.airportDetails?.let { AirportDirectorySection(it, onAirportCategoryClick) }
        // Details — Hours in its own platter, then a Website/Phone(blue links)/Address(+directions) platter
        SectionHeader("Details")
        if (place.hours != null || place.weeklyHours.isNotEmpty()) Platter { HoursDetail(place) }
        Platter {
            val rows = buildList<@Composable () -> Unit> {
                place.website?.let { w -> add { ContactRow("Website", hostOf(w), link = true) } }
                place.phone?.let { p -> add { ContactRow("Phone", p, link = true) } }
                if (place.address.isNotEmpty()) add { AddressRow(place, onDirections) }
            }
            rows.forEachIndexed { i, row -> if (i > 0) HorizontalDivider(color = c.borderMuted, thickness = 1.dp); row() }
        }
        if (place.ratingSource == "Google" || place.dataAttributions.isNotEmpty()) {
            val context = LocalContext.current
            Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp)) {
                if (place.ratingSource == "Google") {
                    Text("Google Maps", color = c.glyphMuted, fontSize = 12.sp)
                }
                place.dataAttributions.forEachIndexed { index, attribution ->
                    if (index > 0 || place.ratingSource == "Google") Text(" · ", color = c.glyphMuted, fontSize = 12.sp)
                    Text(
                        attribution.text,
                        color = if (attribution.uri == null) c.glyphMuted else Color(0xFF007AFF),
                        fontSize = 12.sp,
                        modifier = attribution.uri?.let { uri ->
                            Modifier.clickable {
                                runCatching {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)))
                                }
                            }
                        } ?: Modifier,
                    )
                }
            }
        }
    }
    }
    }
}

/** Header for the independent Menu sheet; closing it reveals the untouched restaurant sheet beneath. */
@Composable
fun RestaurantMenuSheetHeader(place: Place, onClose: () -> Unit) {
    val colors = LocalAppleColors.current
    Row(
        Modifier.fillMaxWidth().padding(start = 20.dp, end = 16.dp, top = 4.dp, bottom = 14.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Column(Modifier.weight(1f)) {
            Text(place.name, color = colors.glyphDefault, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(2.dp))
            Text("Menu", color = colors.glyphMuted, fontSize = 14.sp)
        }
        CircleIconButton(R.drawable.ic_xmark, "Close menu", iconSize = 12.dp, onClick = onClose)
    }
}

/** Google-style source-backed menu content rendered inside its own stacked sheet. */
@Composable
fun RestaurantMenuPage(
    sourceUrl: String,
    menu: RestaurantMenu?,
    loading: Boolean,
    unavailable: Boolean,
) {
    val colors = LocalAppleColors.current
    val context = LocalContext.current
    fun openSource() {
        runCatching {
            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(sourceUrl)))
        }
    }
    when {
        loading || (menu == null && !unavailable) -> Box(
            Modifier.fillMaxWidth().padding(vertical = 64.dp),
            contentAlignment = Alignment.Center,
        ) {
            // menuLoadingRing — centered muted progress ring while the restaurant's source page is being read.
            androidx.compose.material3.CircularProgressIndicator(color = colors.glyphMuted, strokeWidth = 3.dp)
        }
        menu == null -> Column(
            Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                "Menu couldn't load",
                color = colors.glyphDefault,
                fontSize = 20.sp,
                fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(8.dp))
            Text("Open the restaurant's menu source instead.", color = colors.glyphMuted, fontSize = 15.sp)
            Spacer(Modifier.height(18.dp))
            // openOriginalMenuPill — rounded blue source action centered in the empty/error state.
            Box(
                Modifier.clip(RoundedCornerShape(20.dp)).background(Color(0xFF007AFF))
                    .clickable { openSource() }.padding(horizontal = 20.dp, vertical = 10.dp),
            ) { Text("Open menu", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
        }
        else -> LoadedRestaurantMenu(menu, onOpenSource = ::openSource)
    }
}

@Composable
private fun LoadedRestaurantMenu(menu: RestaurantMenu, onOpenSource: () -> Unit) {
    val colors = LocalAppleColors.current
    var selectedSection by remember(menu) { mutableStateOf<String?>(null) }
    val visibleSections = selectedSection?.let { selected -> menu.sections.filter { it.name == selected } } ?: menu.sections
    if (menu.sections.size > 1) {
        // menuSectionPills — horizontally scrolling gray rounded filters; All is selected initially.
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            (listOf<String?>(null) + menu.sections.map { it.name }).forEach { section ->
                val selected = section == selectedSection
                Box(
                    Modifier.clip(RoundedCornerShape(10.dp))
                        .background(if (selected) Color(0xFFE2E2E7) else Color(0xFFF2F2F7))
                        .clickable { selectedSection = section }
                        .padding(horizontal = 16.dp, vertical = 9.dp),
                ) {
                    Text(section ?: "All", color = colors.glyphDefault, fontSize = 15.sp,
                        fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
    } else {
        Spacer(Modifier.height(16.dp))
    }
    Text("Menu", color = colors.glyphDefault, fontSize = 24.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(horizontal = 20.dp))
    visibleSections.forEach { section ->
        Text(
            section.name.uppercase(), color = colors.glyphMuted, fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
            modifier = Modifier.padding(start = 20.dp, end = 20.dp, top = 24.dp, bottom = 8.dp),
        )
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            section.items.forEachIndexed { index, item ->
                RestaurantMenuItemRow(item)
                if (index < section.items.lastIndex) HorizontalDivider(color = colors.borderMuted, thickness = 1.dp)
            }
        }
    }
    Text(
        "Menu from ${menu.sourceName}", color = Color(0xFF007AFF), fontSize = 13.sp,
        modifier = Modifier.clickable { onOpenSource() }.padding(horizontal = 20.dp, vertical = 20.dp),
    )
}

@Composable
private fun RestaurantMenuItemRow(item: RestaurantMenuItem) {
    val colors = LocalAppleColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 14.dp), verticalAlignment = Alignment.Top) {
        Column(Modifier.weight(1f)) {
            Text(item.name, color = colors.glyphDefault, fontSize = 17.sp, fontWeight = FontWeight.Medium)
            item.description?.let {
                Spacer(Modifier.height(5.dp))
                Text(it, color = colors.glyphMuted, fontSize = 15.sp, lineHeight = 20.sp)
            }
            item.price?.let {
                Spacer(Modifier.height(7.dp))
                Text(it, color = colors.glyphDefault, fontSize = 17.sp)
            }
        }
        item.imageUrl?.let { imageUrl ->
            Spacer(Modifier.width(14.dp))
            // squareDishPhoto — 92dp rounded photo aligned to the right edge of each source-backed menu row.
            coil.compose.AsyncImage(
                model = imageUrl,
                contentDescription = item.name,
                contentScale = androidx.compose.ui.layout.ContentScale.Crop,
                modifier = Modifier.size(92.dp).clip(RoundedCornerShape(12.dp)).background(Color(0xFFF2F2F7)),
            )
        }
    }
}

@Composable
private fun AboutSection(place: Place) {
    val colors = LocalAppleColors.current
    val context = LocalContext.current
    var expanded by remember(place.name, place.description) { mutableStateOf(false) }
    Section("About") {
        Text(
            place.description.orEmpty(), color = colors.glyphDefault, fontSize = 17.sp, lineHeight = 22.sp,
            maxLines = if (expanded) Int.MAX_VALUE else 5, overflow = TextOverflow.Ellipsis,
        )
        if (place.description.orEmpty().length > 220) {
            Spacer(Modifier.height(8.dp))
            Text(if (expanded) "Less" else "More", color = Color(0xFF007AFF), fontSize = 17.sp,
                modifier = Modifier.clickable { expanded = !expanded })
        }
        place.aboutAttribution?.let { attribution ->
            Spacer(Modifier.height(12.dp))
            Text(
                "More on ${attribution.text}",
                color = if (attribution.uri == null) colors.glyphMuted else Color(0xFF007AFF),
                fontSize = 15.sp,
                modifier = attribution.uri?.let { uri ->
                    Modifier.clickable {
                        runCatching {
                            context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)))
                        }
                    }
                } ?: Modifier,
            )
        }
    }
}

@Composable
private fun RelatedPlacesSection(places: List<RelatedPlace>, onPlaceClick: (RelatedPlace) -> Unit) {
    val colors = LocalAppleColors.current
    var expanded by remember(places) { mutableStateOf(false) }
    Spacer(Modifier.height(20.dp))
    Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("Also at This Location", color = colors.glyphDefault, fontSize = 24.sp,
            fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
        if (places.size > 6) Text(if (expanded) "Less" else "More", color = Color(0xFF007AFF), fontSize = 17.sp,
            modifier = Modifier.clickable { expanded = !expanded }.padding(8.dp))
    }
    Spacer(Modifier.height(8.dp))
    if (expanded) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)) {
            places.forEachIndexed { index, related ->
                RelatedPlaceRow(related, onPlaceClick)
                if (index < places.lastIndex) HorizontalDivider(color = colors.borderMuted, thickness = 0.5.dp)
            }
        }
    } else {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            places.take(6).forEach { related ->
                Column(
                    Modifier.width(150.dp).height(150.dp).clip(RoundedCornerShape(16.dp)).background(Color.White)
                        .applePressScale { onPlaceClick(related) }.padding(16.dp),
                ) {
                    Box(Modifier.size(34.dp).clip(CircleShape).background(Color(0xFFE5E5EA)), contentAlignment = Alignment.Center) {
                        Image(painterResource(R.drawable.ic_car_fill), null, Modifier.size(18.dp),
                            colorFilter = ColorFilter.tint(colors.glyphMuted))
                    }
                    Spacer(Modifier.height(10.dp))
                    Text(related.name, color = colors.glyphDefault, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.weight(1f))
                    RelatedRating(related)
                }
            }
        }
    }
}

@Composable
private fun RelatedPlaceRow(place: RelatedPlace, onClick: (RelatedPlace) -> Unit) {
    val colors = LocalAppleColors.current
    Row(Modifier.fillMaxWidth().applePressScale { onClick(place) }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(36.dp).clip(CircleShape).background(Color(0xFFE5E5EA)), contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_mappin_and_ellipse), null, Modifier.size(18.dp),
                colorFilter = ColorFilter.tint(colors.glyphMuted))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(place.name, color = colors.glyphDefault, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            RelatedRating(place)
        }
        Image(painterResource(R.drawable.ic_chevron_forward_semibold), null, Modifier.size(14.dp),
            colorFilter = ColorFilter.tint(colors.glyphMuted))
    }
}

@Composable
private fun RelatedRating(place: RelatedPlace) {
    val colors = LocalAppleColors.current
    val score = place.rating
    val maximum = place.ratingMaximum
    if (score != null && maximum != null && maximum > 0.0) {
        val value = if (maximum <= 5.0) "★ %.1f".format(score) else "👍 ${(score / maximum * 100).roundToInt()}%"
        Text(
            listOfNotNull(place.ratingSource, value, place.ratingCount?.let { "($it)" }).joinToString(" · "),
            color = if (maximum <= 5.0) Color(0xFFFF9500) else colors.glyphMuted,
            fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun AirportDirectorySection(details: AirportDetails, onCategoryClick: (AirportBrowseCategory) -> Unit) {
    val colors = LocalAppleColors.current
    var airlinesExpanded by remember(details) { mutableStateOf(false) }
    SectionHeader(listOfNotNull("Airport Directory", details.code).joinToString(" · "))
    if (details.browseCategories.isNotEmpty()) {
        Row(
            Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            details.browseCategories.forEach { category ->
                Row(
                    Modifier.clip(RoundedCornerShape(14.dp)).background(Color.White)
                        .applePressScale { onCategoryClick(category) }.padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Image(painterResource(airportCategoryIcon(category.label)), null, Modifier.size(18.dp),
                        colorFilter = ColorFilter.tint(Color(0xFF007AFF)))
                    Spacer(Modifier.width(8.dp))
                    Text(category.label, color = colors.glyphDefault, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
    if (details.terminals.isNotEmpty()) Section("Terminals") {
        details.terminals.forEachIndexed { index, terminal ->
            if (index > 0) HorizontalDivider(color = colors.borderMuted, thickness = 0.5.dp)
            Column(Modifier.padding(vertical = 8.dp)) {
                Text(terminal.name, color = colors.glyphDefault, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                if (terminal.levels.isNotEmpty()) Text(terminal.levels.joinToString(" · "), color = colors.glyphMuted,
                    fontSize = 14.sp, lineHeight = 18.sp)
            }
        }
    }
    if (details.airlines.isNotEmpty()) Section("Airlines") {
        val shown = if (airlinesExpanded) details.airlines else details.airlines.take(5)
        shown.forEach { Text(it, color = colors.glyphDefault, fontSize = 17.sp, modifier = Modifier.padding(vertical = 5.dp)) }
        if (details.airlines.size > 5) Text(if (airlinesExpanded) "Less" else "More", color = Color(0xFF007AFF),
            fontSize = 17.sp, modifier = Modifier.clickable { airlinesExpanded = !airlinesExpanded }.padding(top = 8.dp))
    }
    if (details.accessPoints.isNotEmpty() || details.elevationMeters != null) Section("Venue Information") {
        val walking = details.accessPoints.count(PlaceAccessPoint::walking)
        val driving = details.accessPoints.count(PlaceAccessPoint::driving)
        if (walking > 0) Text("$walking walking entrances", color = colors.glyphDefault, fontSize = 17.sp,
            modifier = Modifier.padding(vertical = 4.dp))
        if (driving > 0) Text("$driving driving entrances", color = colors.glyphDefault, fontSize = 17.sp,
            modifier = Modifier.padding(vertical = 4.dp))
        details.elevationMeters?.let { Text("Elevation · %.1f m".format(it), color = colors.glyphDefault,
            fontSize = 17.sp, modifier = Modifier.padding(vertical = 4.dp)) }
    }
}

private fun airportCategoryIcon(label: String): Int = when (label.lowercase()) {
    "bag claims" -> R.drawable.ic_bag_fill
    "food", "drinks" -> R.drawable.ic_fork_knife
    "shops" -> R.drawable.ic_bag
    "restrooms" -> R.drawable.ic_restroomsfamilyrestroom
    else -> R.drawable.ic_building_2_fill
}

// White r16 platter (traced sc-platter-container: bg #fff, r16, pad 20, 20dp side margin on the card).
@Composable private fun Platter(content: @Composable ColumnScope.() -> Unit) {
    Spacer(Modifier.height(12.dp))
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(20.dp), content = content)
    }
}

// Section header — 24sp bold on the gray card (iOS place-card size).
@Composable private fun SectionHeader(title: String) {
    Spacer(Modifier.height(20.dp))
    Text(title, color = LocalAppleColors.current.glyphDefault, fontSize = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 20.dp))
    Spacer(Modifier.height(8.dp))
}

// Section = header + one white platter holding the content.
@Composable private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    SectionHeader(title)
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Color.White).padding(20.dp), content = content)
    }
}

// Apple-style cards show some sources as a thumbs-up percentage; Google supplies a 0-5 star score.
private fun ratingPct(r: Double): Int = if (r <= 1.0) (r * 100).roundToInt() else (r / 5.0 * 100).roundToInt()

/** Compact source-truth status shown in the first fact column (for example, “Open · Closes 7:00 PM”). */
internal fun placeHoursStatus(place: Place): String = when {
    place.open == true -> listOfNotNull("Open", place.nextTransition).joinToString(" · ")
    place.open == false -> listOfNotNull("Closed", place.nextTransition).joinToString(" · ")
    else -> place.hours.orEmpty()
}

private fun usesStarRating(place: Place): Boolean =
    place.ratingSource?.lowercase()?.let { "yelp" in it || "booking" in it || "google" in it } == true

/**
 * "Ratings & Reviews" — a horizontally SCROLLABLE row of cards (Apple Maps style): a rating-summary card
 * (source + score + stars + count) followed by one card per review (text + author + stars). Replaces the old
 * stacked Ratings/Reviews platters.
 */
@Composable private fun RatingsReviews(place: Place) {
    val c = LocalAppleColors.current
    val context = LocalContext.current
    SectionHeader("Ratings & Reviews")
    Row(
        Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp),
        horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(12.dp),
    ) {
        if (place.rating != null && (place.ratingCount ?: 0) > 0) {
            val stars5 = if (place.rating <= 1.0) place.rating * 5 else place.rating
            Column(Modifier.width(150.dp).height(158.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(16.dp)) {
                Text(place.ratingSource ?: "Ratings", color = c.glyphMuted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Text("%.1f".format(stars5), color = c.glyphDefault, fontSize = 30.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(4.dp))
                StarRow(stars5)
                Spacer(Modifier.height(4.dp))
                Text("${place.ratingCount} ratings", color = c.glyphMuted, fontSize = 13.sp)
            }
        }
        place.reviews.forEach { rv ->
            Column(Modifier.width(240.dp).height(158.dp).clip(RoundedCornerShape(16.dp)).background(Color.White).padding(16.dp)) {
                Text(rv.text, color = c.glyphDefault, fontSize = 15.sp, lineHeight = 20.sp,
                    maxLines = 4, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        listOfNotNull(rv.author, rv.relativePublishTime).joinToString(" · "),
                        color = if (rv.authorUri == null) c.glyphDefault else Color(0xFF007AFF),
                        fontSize = 14.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).then(rv.authorUri?.let { uri ->
                            Modifier.clickable {
                                runCatching {
                                    context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, android.net.Uri.parse(uri)))
                                }
                            }
                        } ?: Modifier),
                    )
                    rv.rating?.let { StarRow(it.toDouble(), 12.sp) }
                }
            }
        }
    }
}

/** A 5-star row with nearest-half rounding (filled ★ when value ≥ position+0.5, else ☆). */
@Composable private fun StarRow(value: Double, size: androidx.compose.ui.unit.TextUnit = 14.sp) {
    Row { repeat(5) { i -> Text(if (value >= i + 0.5) "★" else "☆", color = Color(0xFFF5A623), fontSize = size) } }
}

// Ribbon strip — the 3-column HOURS | N RATINGS | ACCEPTS band on the gray card (uppercase labels, dividers).
@Composable private fun RibbonStrip(place: Place, distanceMiles: Double? = null) {
    val c = LocalAppleColors.current
    val payments = place.amenities.filter { val n = it.lowercase(); "apple pay" in n || "contactless" in n || "cash" in n || "credit" in n }
    val hasHours = place.hours != null || place.open != null
    val hasRating = place.rating != null && (place.ratingCount ?: 0) > 0   // Apple hides the ratings column when 0
    val hasAccepts = payments.isNotEmpty()
    val hasCost = place.priceLevel != null   // COST column ($$$$) only when a price level is known
    if (!hasHours && !hasRating && !hasAccepts && !hasCost && distanceMiles == null) return
    Spacer(Modifier.height(16.dp))
    HorizontalDivider(color = Color(0xFFCED0D4), thickness = 1.dp, modifier = Modifier.padding(horizontal = 20.dp))
    // Horizontally scrollable strip — Apple's ribbon scrolls when the columns overflow the screen width.
    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 14.dp)) {
        var placed = 0
        if (hasHours) {
            val soon = place.nextTransition == null && closingSoon(place)
            val primaryStatus = when {
                soon -> "Closing Soon"
                place.open == true -> "Open"
                place.open == false -> "Closed"
                else -> place.hours.orEmpty()
            }
            val transition = place.nextTransition?.takeUnless { soon }
            // hoursFactColumn — fixed width prevents a long transition from resizing the ribbon. Only the
            // primary state is emphasized; the opening/closing time stays small, muted, and on the same line.
            RibbonCol(Modifier.width(128.dp), "HOURS") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        primaryStatus,
                        color = when { soon -> CardOrange; place.open == true -> CardGreen; place.open == false -> CardRed; else -> c.glyphDefault },
                        fontSize = 17.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                    )
                    if (!transition.isNullOrBlank()) {
                        Spacer(Modifier.width(4.dp))
                        Text(
                            "· $transition",
                            modifier = Modifier.weight(1f),
                            color = c.glyphMuted,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.Normal,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }; placed++
        }
        if (hasRating) {
            if (placed > 0) RibbonDivider()
            val count = place.ratingCountFormatted ?: (place.ratingCount ?: 0).toString()
            val sourceLabel = place.ratingSource?.uppercase()?.takeIf(String::isNotBlank)
            RibbonCol(RibbonColWidth, sourceLabel?.let { "$it ($count)" } ?: "$count RATINGS") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (usesStarRating(place)) {
                        Text("★", color = Color(0xFFFF9500), fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.width(4.dp)); Text("%.1f".format(place.rating), color = Color(0xFFFF9500), fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    } else {
                        Image(painterResource(R.drawable.ic_hand_thumbsup_fill), null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(c.glyphMuted))
                        Spacer(Modifier.width(5.dp)); Text("${ratingPct(place.rating!!)}%", color = c.glyphDefault, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
            }; placed++
        }
        if (hasAccepts) {
            if (placed > 0) RibbonDivider()
            RibbonCol(RibbonColWidth, "ACCEPTS") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    payments.take(2).forEachIndexed { i, a -> if (i > 0) Spacer(Modifier.width(6.dp)); Image(painterResource(amenityIcon(PlaceAmenity(a))), null, Modifier.height(18.dp), colorFilter = ColorFilter.tint(c.glyphDefault)) }
                }
            }; placed++
        }
        if (hasCost) {   // COST — $$$$ with the first `priceLevel` dark (finally rendered; the helper was unused)
            if (placed > 0) RibbonDivider()
            RibbonCol(RibbonColWidth, "COST") { PriceLevel(place.priceLevel!!) }; placed++
        }
        if (distanceMiles != null) {   // DISTANCE — miles from the user, with Apple's route-squiggle glyph
            if (placed > 0) RibbonDivider()
            RibbonCol(RibbonColWidth, "DISTANCE") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(painterResource(R.drawable.ic_location_bottomleft_forward_to_point_topright_scurvepath_dashed), null, Modifier.size(15.dp), colorFilter = ColorFilter.tint(c.glyphMuted))
                    Spacer(Modifier.width(5.dp))
                    // Preserve the host locale/unit policy inside the donor's visual distance column.
                    Text(com.iosmaps.rea.DistanceUnits.format(distanceMiles * 1609.344),
                        color = c.glyphDefault, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                }
            }
        }
    }
    HorizontalDivider(color = Color(0xFFCED0D4), thickness = 1.dp, modifier = Modifier.padding(horizontal = 20.dp))
}

@Composable private fun RowScope.RibbonCol(modifier: Modifier, label: String, value: @Composable () -> Unit) {
    val c = LocalAppleColors.current
    Column(modifier) {
        Text(label, color = c.glyphMuted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(3.dp)); value()
    }
}

@Composable private fun RowScope.RibbonDivider() {
    Spacer(Modifier.width(8.dp))
    Box(Modifier.width(1.dp).height(38.dp).background(Color(0xFFCED0D4)).align(Alignment.CenterVertically))
    Spacer(Modifier.width(16.dp))
}

@Composable private fun RatingRow(title: String, rating: Double, count: Int?) {
    val c = LocalAppleColors.current
    Column {
        Text(title, color = c.glyphDefault, fontSize = 20.sp)
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.ic_hand_thumbsup_fill), null, Modifier.size(16.dp), colorFilter = ColorFilter.tint(c.glyphMuted))
            Spacer(Modifier.width(6.dp))
            Text("${ratingPct(rating)}%", color = c.glyphDefault, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
            count?.let { Text(" · $it ratings", color = c.glyphMuted, fontSize = 17.sp) }
        }
    }
}

@Composable private fun PhotosRow(
    urls: List<String>,
    labels: List<String>,
    providerAttribution: String? = null,
    providerAttributions: List<String?> = emptyList(),
    onClick: (Int, Rect?) -> Unit = { _, _ -> },
) {
    val n = if (urls.isNotEmpty()) urls.size else labels.size
    Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        (0 until n).forEach { i ->
            val label = labels.getOrNull(i)
            var bounds by remember(i) { mutableStateOf<Rect?>(null) }
            Box(Modifier.size(width = 173.dp, height = 217.dp)
                .onGloballyPositioned { bounds = it.boundsInWindow() }
                .clip(RoundedCornerShape(16.dp)).background(Color(0xFFF2F2F6)).clickable { onClick(i, bounds) }) {
                urls.getOrNull(i)?.let { url ->
                    // crossfade → the photo FADES IN as it loads (over the gray placeholder)
                    coil.compose.AsyncImage(
                        model = coil.request.ImageRequest.Builder(LocalContext.current).data(url).crossfade(300)
                            .listener(
                                onSuccess = { _, _ -> DiagLog.log("APPLEPHOTO", "event=imageReady", "index=$i") },
                                onError = { _, result -> DiagLog.log("APPLEPHOTO", "event=imageFailed", "index=$i", "error=${result.throwable.javaClass.simpleName}") },
                            ).build(),
                        contentDescription = label,
                        contentScale = androidx.compose.ui.layout.ContentScale.Crop, modifier = Modifier.matchParentSize())
                }
                // bottom gradient + white title (traced sc-photo-gradient-overlay 80dp, sc-photo-item-title 17px/600 white)
                val provider = providerAttributions.getOrNull(i) ?: providerAttribution
                if (label != null || provider != null) {
                    Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(80.dp)
                        .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0x66000000)))))
                    Column(Modifier.align(Alignment.BottomStart).padding(16.dp)) {
                        label?.let { Text(it, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                        provider?.let { Text(it, color = Color.White, fontSize = 12.sp) }
                    }
                }
            }
        }
    }
}

// Map an amenity label to its real glyph (traced from the "Good to Know" rows).
private fun amenityIcon(amenity: PlaceAmenity): Int {
    val n = listOfNotNull(amenity.name, amenity.symbolName).joinToString(" ").lowercase()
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

@Composable private fun AmenityRow(amenity: PlaceAmenity) {
    val c = LocalAppleColors.current
    Row(Modifier.padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(amenityIcon(amenity)), null, Modifier.size(22.dp), colorFilter = ColorFilter.tint(c.glyphDefault))
        Spacer(Modifier.width(14.dp))
        Text(amenity.name, color = c.glyphDefault, fontSize = 17.sp)
    }
}

private fun hostOf(url: String) = url.removePrefix("https://").removePrefix("http://").removePrefix("www.").substringBefore("/")

// "10:30 AM – 8:00 PM" with AM/PM rendered smaller, like the iOS card.
private fun styleAmPm(s: String) = buildAnnotatedString {
    val re = Regex("\\b(AM|PM)\\b")
    var last = 0
    for (m in re.findAll(s)) {
        append(s.substring(last, m.range.first)); withStyle(SpanStyle(fontSize = 13.sp)) { append(m.value) }; last = m.range.last + 1
    }
    append(s.substring(last))
}

/** Purpose: retain the donor compact hours platter while keeping the port's full weekly schedule reachable.
 * Invocation: Details hours card. Contract: expansion is local to this place; every supplied day is shown.
 * Visual: chevron toggles muted day labels and aligned hours within the same rounded platter.
 * Verification: source/syntax; actual expansion and large-font layout await an authorized Android build. */
@Composable private fun HoursDetail(place: Place) {
    val c = LocalAppleColors.current
    var expanded by remember(place.name, place.weeklyHours) { mutableStateOf(false) }
    Column {
        Row(Modifier.fillMaxWidth().clickable(enabled = place.weeklyHours.isNotEmpty()) { expanded = !expanded },
            verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text("Hours", color = c.glyphMuted, fontSize = 14.sp)
                Spacer(Modifier.height(3.dp))
                place.hours?.let { Text(styleAmPm(it), color = c.glyphDefault, fontSize = 17.sp) }
                place.open?.let { Text(if (it) "Open" else "Closed", color = if (it) CardGreen else CardRed, fontSize = 17.sp) }
            }
            if (place.weeklyHours.isNotEmpty()) Image(painterResource(R.drawable.ic_chevron_down),
                if (expanded) "Collapse weekly hours" else "Expand weekly hours",
                Modifier.size(14.dp), colorFilter = ColorFilter.tint(c.glyphMuted))
        }
        if (expanded) {
            Spacer(Modifier.height(12.dp))
            place.weeklyHours.forEach { day ->
                Row(Modifier.fillMaxWidth().padding(vertical = 5.dp)) {
                    Text(day.substringBefore(": "), color = c.glyphMuted, fontSize = 14.sp, modifier = Modifier.width(90.dp))
                    Text(styleAmPm(day.substringAfter(": ", day)), color = c.glyphDefault, fontSize = 15.sp,
                        modifier = Modifier.weight(1f))
                }
            }
        }
    }
}

@Composable private fun ContactRow(label: String, value: String, link: Boolean) {
    val c = LocalAppleColors.current
    Column(Modifier.fillMaxWidth().padding(vertical = 10.dp)) {
        Text(label, color = c.glyphMuted, fontSize = 14.sp)
        Spacer(Modifier.height(2.dp))
        Text(value, color = if (link) Color(0xFF007AFF) else c.glyphDefault, fontSize = 17.sp)
    }
}

@Composable private fun AddressRow(place: Place, onDirections: () -> Unit) {
    val c = LocalAppleColors.current
    Row(Modifier.fillMaxWidth().padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Address", color = c.glyphMuted, fontSize = 14.sp)
            Spacer(Modifier.height(2.dp))
            Text(place.address, color = c.glyphDefault, fontSize = 17.sp)
        }
        Spacer(Modifier.width(12.dp))
        Box(Modifier.size(30.dp).clip(CircleShape).background(Color(0xFFE5E5EA)).clickable { onDirections() }, contentAlignment = Alignment.Center) {
            Image(painterResource(R.drawable.ic_arrow_triangle_turn_up_right_semibold), "Directions", Modifier.size(14.dp), colorFilter = ColorFilter.tint(Color(0xFF007AFF)))
        }
    }
}

@Composable
private fun CircleIconButton(icon: Int, cd: String, iconSize: androidx.compose.ui.unit.Dp = 14.dp, onClick: () -> Unit) {
    val c = LocalAppleColors.current
    Box(
        Modifier.size(30.dp).clip(CircleShape).background(Color(0x5CC7C7C7)).applePressScale(onClick),
        contentAlignment = Alignment.Center,
    ) {
        Image(painterResource(icon), cd, Modifier.size(iconSize), colorFilter = ColorFilter.tint(c.glyphMuted))
    }
}
