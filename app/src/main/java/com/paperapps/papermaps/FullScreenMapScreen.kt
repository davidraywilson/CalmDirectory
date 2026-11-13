package com.paperapps.papermaps

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.AccessTime
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Directions
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Phone
import androidx.compose.material.icons.outlined.Place
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import androidx.navigation.NavController
import com.mudita.mmd.components.bottom_sheet.ModalBottomSheetMMD
import com.mudita.mmd.components.bottom_sheet.rememberModalBottomSheetMMDState
import com.mudita.mmd.components.buttons.ButtonMMD
import com.mudita.mmd.components.progress_indicator.CircularProgressIndicatorMMD
import com.paperapps.paperui.components.AppbarAction
import com.paperapps.paperui.components.ApplicationBar
import com.paperapps.paperui.components.DashedDivider
import com.paperapps.paperui.theme.EInkDarkGrey
import com.paperapps.paperui.theme.EInkGrey
import com.paperapps.paperui.theme.PureBlack
import com.paperapps.paperui.theme.PureWhite
import com.paperapps.papermaps.data.DistanceUnit
import com.paperapps.papermaps.data.UserPreferencesRepository
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FullScreenMapScreen(
    navController: NavController,
    category: String,
    mainViewModel: MainViewModel
) {
    val context = LocalContext.current
    val userPreferencesRepository = remember { UserPreferencesRepository(context) }
    val distanceUnit by userPreferencesRepository.distanceUnit.collectAsState(initial = DistanceUnit.IMPERIAL)

    val categoryResults by mainViewModel.categoryResults.collectAsState()
    val categoryLoading by mainViewModel.categoryLoading.collectAsState()
    val favoritesPois by mainViewModel.favoritesPois.collectAsState()
    val currentLocation by mainViewModel.currentLocation.collectAsState()

    var activeCategory by remember { mutableStateOf(category) }
    var selectedPoi by remember { mutableStateOf<Poi?>(null) }

    val bottomSheetState = rememberModalBottomSheetMMDState(
        skipPartiallyExpanded = false,
        confirmValueChange = { true }
    )

    val categories = listOf("favorites", "eat+drink", "see+do", "shop", "hotels")

    LaunchedEffect(activeCategory) {
        if (activeCategory != "favorites") {
            mainViewModel.fetchCategory(activeCategory)
        }
    }

    val pois = if (activeCategory == "favorites") {
        favoritesPois
    } else {
        categoryResults[activeCategory] ?: emptyList()
    }
    val isLoading = activeCategory != "favorites" && (categoryLoading[activeCategory] == true)

    val categoryTitle = when (activeCategory) {
        "favorites" -> "Favorites"
        "eat+drink" -> "Eat + Drink"
        "see+do" -> "See + Do"
        "shop" -> "Shopping"
        "hotels" -> "Hotels"
        else -> activeCategory.replaceFirstChar { it.uppercase() }
    }

    BackHandler {
        if (selectedPoi != null) {
            selectedPoi = null
        } else {
            navController.popBackStack()
        }
    }

    Box(modifier = Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        // Full screen map with zoom controls (+ -) and dynamic POI names on zoom
        PoiMapView(
            modifier = Modifier.fillMaxSize(),
            pois = pois,
            centerLocation = currentLocation,
            enableGestures = true,
            showZoomControls = true,
            showNamesThreshold = 13.0,
            onPoiClicked = { poi ->
                selectedPoi = poi
            },
            onMapClicked = {
                selectedPoi = null
            }
        )

        // Top bar overlay with PaperUI styling
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.TopCenter)
                .zIndex(2f),
            color = PureWhite.copy(alpha = 0.96f),
            shadowElevation = 2.dp
        ) {
            Column(modifier = Modifier.fillMaxWidth().statusBarsPadding()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    IconButton(onClick = { navController.popBackStack() }) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = PureBlack
                        )
                    }

                    Spacer(modifier = Modifier.width(8.dp))

                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = categoryTitle,
                            fontSize = 18.sp,
                            fontWeight = FontWeight.Bold,
                            color = PureBlack
                        )
                        Text(
                            text = if (isLoading && pois.isEmpty()) "Loading..." else "${pois.size} places",
                            fontSize = 12.sp,
                            color = EInkDarkGrey
                        )
                    }

                    if (isLoading) {
                        CircularProgressIndicatorMMD(
                            modifier = Modifier.size(24.dp).padding(end = 8.dp)
                        )
                    }
                }

                // Category filter chips (PaperUI inverted black/white contrast)
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    items(categories) { cat ->
                        val isSelected = cat == activeCategory
                        val label = when (cat) {
                            "favorites" -> "Favorites"
                            "eat+drink" -> "Eat + Drink"
                            "see+do" -> "See + Do"
                            "shop" -> "Shop"
                            "hotels" -> "Hotels"
                            else -> cat
                        }
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(16.dp))
                                .border(
                                    width = 1.dp,
                                    color = PureBlack,
                                    shape = RoundedCornerShape(16.dp)
                                )
                                .background(if (isSelected) PureBlack else PureWhite)
                                .clickable {
                                    activeCategory = cat
                                    selectedPoi = null
                                }
                                .padding(horizontal = 12.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) PureWhite else PureBlack,
                                fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                                fontSize = 12.sp
                            )
                        }
                    }
                }

                DashedDivider(
                    color = EInkGrey,
                    thickness = 1.dp
                )
            }
        }

        // Bottom ApplicationBar (PaperUI standard)
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .align(Alignment.BottomCenter)
                .zIndex(2f)
        ) {
            val actions = mutableListOf<AppbarAction>()
            actions.add(
                AppbarAction(
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = "Back",
                    onClick = { navController.popBackStack() }
                )
            )
            ApplicationBar(actions = actions)
        }

        // POI details in Bottom Sheet when a marker is clicked
        if (selectedPoi != null) {
            ModalBottomSheetMMD(
                onDismissRequest = { selectedPoi = null },
                sheetState = bottomSheetState
            ) {
                PoiDetailsBottomSheetContent(
                    poi = selectedPoi!!,
                    userLocation = currentLocation,
                    distanceUnit = distanceUnit,
                    navController = navController,
                    onClose = { selectedPoi = null }
                )
            }
        }
    }
}

@Composable
fun PoiDetailsBottomSheetContent(
    poi: Poi,
    userLocation: Pair<Double, Double>?,
    distanceUnit: DistanceUnit,
    navController: NavController,
    onClose: () -> Unit
) {
    val context = LocalContext.current

    val distanceLabel = remember(userLocation, poi.lat, poi.lng, distanceUnit) {
        if (userLocation != null && poi.lat != null && poi.lng != null &&
            (userLocation.first != 0.0 || userLocation.second != 0.0) &&
            (poi.lat != 0.0 || poi.lng != 0.0)
        ) {
            val results = FloatArray(1)
            android.location.Location.distanceBetween(
                userLocation.first,
                userLocation.second,
                poi.lat,
                poi.lng,
                results
            )
            val d = results[0]
            if (distanceUnit == DistanceUnit.IMPERIAL) {
                val mi = d * 0.000621371
                if (mi >= 0.1) "%.1f mi away".format(mi) else "%.0f ft away".format(d * 3.28084)
            } else {
                if (d >= 1000) "%.1f km away".format(d / 1000) else "%.0f m away".format(d)
            }
        } else {
            null
        }
    }

    val addressString = remember(poi.address) {
        listOf(poi.address.street, poi.address.city, poi.address.state, poi.address.zip)
            .filter { it.isNotBlank() }
            .joinToString(", ")
            .ifBlank { poi.address.street }
    }

    val rawPhone = poi.phone?.takeIf { it.isNotBlank() && it != "NA" }
    val formattedPhone = remember(rawPhone, poi.address.country) {
        if (rawPhone != null) formatPhoneNumberForCountry(rawPhone, poi.address.country) else null
    }
    val dialNumber = remember(rawPhone, poi.address.country) {
        if (rawPhone != null) formatPhoneNumberForDial(rawPhone, poi.address.country) else null
    }

    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 12.dp)
    ) {
        // POI Name
        Text(
            text = poi.name,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = PureBlack
        )

        // Rating and Distance row
        if (poi.rating != null || distanceLabel != null) {
            Spacer(modifier = Modifier.height(4.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (poi.rating != null && poi.rating > 0.0) {
                    Icon(
                        imageVector = Icons.Filled.Star,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                        tint = PureBlack
                    )
                    Spacer(modifier = Modifier.width(4.dp))
                    Text(
                        text = "%.1f".format(poi.rating),
                        fontWeight = FontWeight.Bold,
                        fontSize = 14.sp,
                        color = PureBlack
                    )
                    if (poi.userRatingCount != null && poi.userRatingCount > 0) {
                        Text(
                            text = " (${poi.userRatingCount})",
                            fontSize = 14.sp,
                            color = EInkDarkGrey
                        )
                    }
                }

                if (poi.rating != null && distanceLabel != null) {
                    Text(
                        text = " • ",
                        fontSize = 14.sp,
                        color = EInkGrey
                    )
                }

                if (distanceLabel != null) {
                    Text(
                        text = distanceLabel,
                        fontSize = 14.sp,
                        color = EInkDarkGrey,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }

        DashedDivider(
            modifier = Modifier.padding(vertical = 12.dp),
            color = PureBlack,
            thickness = 1.dp
        )

        // Address
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                imageVector = Icons.Outlined.Place,
                contentDescription = "Address",
                tint = PureBlack,
                modifier = Modifier.size(20.dp)
            )
            Spacer(modifier = Modifier.width(12.dp))
            Text(
                text = addressString,
                fontSize = 15.sp,
                color = PureBlack,
                modifier = Modifier.weight(1f)
            )
            IconButton(
                onClick = {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = ClipData.newPlainText("address", addressString)
                    clipboard.setPrimaryClip(clip)
                },
                modifier = Modifier.size(36.dp)
            ) {
                Icon(
                    imageVector = Icons.Outlined.ContentCopy,
                    contentDescription = "Copy address",
                    tint = PureBlack,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Phone
        if (!formattedPhone.isNullOrBlank()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        if (!dialNumber.isNullOrBlank()) {
                            context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialNumber")))
                        }
                    }
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    imageVector = Icons.Outlined.Phone,
                    contentDescription = "Phone",
                    tint = PureBlack,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Text(
                    text = formattedPhone,
                    fontSize = 15.sp,
                    color = PureBlack
                )
            }
        }

        // Hours
        if (poi.hours.isNotEmpty()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 6.dp),
                verticalAlignment = Alignment.Top
            ) {
                Icon(
                    imageVector = Icons.Outlined.AccessTime,
                    contentDescription = "Hours",
                    tint = PureBlack,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(modifier = Modifier.width(12.dp))
                Column(modifier = Modifier.weight(1f)) {
                    poi.hours.take(2).forEach { hour ->
                        Text(
                            text = hour,
                            fontSize = 14.sp,
                            color = EInkDarkGrey
                        )
                    }
                    if (poi.hours.size > 2) {
                        Text(
                            text = "+${poi.hours.size - 2} more schedules",
                            fontSize = 12.sp,
                            color = EInkGrey
                        )
                    }
                }
            }
        }

        // Description
        if (poi.description.isNotBlank() && poi.description != "NA") {
            Spacer(modifier = Modifier.height(4.dp))
            Text(
                text = poi.description,
                fontSize = 14.sp,
                color = EInkDarkGrey,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Action Buttons with PaperUI / MMD standards
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            ButtonMMD(
                modifier = Modifier.weight(1f),
                onClick = {
                    onClose()
                    if (poi.lat != null && poi.lng != null) {
                        val encodedName = URLEncoder.encode(poi.name, StandardCharsets.UTF_8.toString())
                        val encodedAddress = URLEncoder.encode(addressString, StandardCharsets.UTF_8.toString())
                        navController.navigate("map?poiName=$encodedName&poiAddress=$encodedAddress&isPlace=${poi.isPlace}&lat=${poi.lat}&lng=${poi.lng}")
                    }
                }
            ) {
                Icon(
                    imageVector = Icons.Outlined.Directions,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp)
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text("Directions")
            }

            if (!dialNumber.isNullOrBlank()) {
                ButtonMMD(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_DIAL, Uri.parse("tel:$dialNumber")))
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Phone,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Call")
                }
            } else if (poi.website != null && poi.website.isNotBlank() && poi.website != "NA") {
                ButtonMMD(
                    modifier = Modifier.weight(1f),
                    onClick = {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(poi.website)))
                    }
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Language,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Website")
                }
            }
        }

        if (poi.isPlace) {
            Spacer(modifier = Modifier.height(8.dp))
            ButtonMMD(
                modifier = Modifier.fillMaxWidth(),
                onClick = {
                    onClose()
                    navigateToPoi(navController, poi)
                }
            ) {
                Text("Full Details & Reviews")
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}
