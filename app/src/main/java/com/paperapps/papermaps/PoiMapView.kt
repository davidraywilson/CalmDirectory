package com.paperapps.papermaps

import android.graphics.Bitmap
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.zIndex
import com.mapbox.geojson.Point
import com.mapbox.maps.CameraOptions
import com.mapbox.maps.EdgeInsets
import com.mapbox.maps.MapInitOptions
import com.mapbox.maps.MapView
import com.mapbox.maps.extension.style.layers.properties.generated.IconAnchor
import com.mapbox.maps.extension.style.layers.properties.generated.TextAnchor
import com.mapbox.maps.plugin.annotation.annotations
import com.mapbox.maps.plugin.annotation.generated.PointAnnotation
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationManager
import com.mapbox.maps.plugin.annotation.generated.PointAnnotationOptions
import com.mapbox.maps.plugin.annotation.generated.createPointAnnotationManager
import com.mapbox.maps.plugin.gestures.gestures
import com.mapbox.maps.plugin.gestures.addOnMapClickListener
import com.mapbox.maps.plugin.gestures.removeOnMapClickListener
import com.mapbox.maps.plugin.gestures.OnMapClickListener
import com.paperapps.paperui.theme.PureBlack
import com.paperapps.paperui.theme.PureWhite

@Composable
fun PoiMapView(
    modifier: Modifier = Modifier,
    pois: List<Poi>,
    centerLocation: Pair<Double, Double>? = null,
    enableGestures: Boolean = true,
    showZoomControls: Boolean = false,
    showNamesThreshold: Double = 13.0,
    onPoiClicked: ((Poi) -> Unit)? = null,
    onMapClicked: (() -> Unit)? = null
) {
    val context = LocalContext.current
    val markerBitmap = rememberMarkerBitmap()

    var mapView by remember { mutableStateOf<MapView?>(null) }
    var isStyleLoaded by remember { mutableStateOf(false) }
    var annotationManager by remember { mutableStateOf<PointAnnotationManager?>(null) }
    var currentZoom by remember { mutableStateOf(12.0) }

    val currentMapView = remember {
        MapView(
            context = context,
            mapInitOptions = MapInitOptions(
                context = context,
                textureView = true
            )
        )
    }

    val annotationIdToPoi = remember { mutableMapOf<String, Poi>() }
    var hasFittedCameraForPois by remember(pois) { mutableStateOf(false) }

    LaunchedEffect(enableGestures) {
        currentMapView.gestures.updateSettings {
            scrollEnabled = enableGestures
            pinchToZoomEnabled = enableGestures
            doubleTapToZoomInEnabled = enableGestures
            doubleTouchToZoomOutEnabled = enableGestures
            quickZoomEnabled = enableGestures
            pitchEnabled = false
            rotateEnabled = false
        }
    }

    DisposableEffect(currentMapView) {
        mapView = currentMapView

        currentMapView.mapboxMap.loadStyleUri(
            context.getString(R.string.mapbox_eink_style_uri)
        ) { style ->
            style.applyEinkTheme()
            isStyleLoaded = true
        }

        val cameraCancelable = currentMapView.mapboxMap.subscribeCameraChanged {
            val z = currentMapView.mapboxMap.cameraState.zoom
            if (kotlin.math.abs(z - currentZoom) >= 0.25) {
                currentZoom = z
            }
        }

        onDispose {
            cameraCancelable.cancel()
            annotationManager?.deleteAll()
            currentMapView.onDestroy()
        }
    }

    // Register Mapbox native map click listener only when gestures are enabled
    DisposableEffect(currentMapView, enableGestures, onMapClicked) {
        if (!enableGestures || onMapClicked == null) {
            return@DisposableEffect onDispose {}
        }
        val mapClickListener = OnMapClickListener {
            onMapClicked()
            false
        }
        currentMapView.gestures.addOnMapClickListener(mapClickListener)
        onDispose {
            currentMapView.gestures.removeOnMapClickListener(mapClickListener)
        }
    }

    // Camera view bounds fitting: only fits once per POI set so user dragging/zooming isn't interrupted
    LaunchedEffect(isStyleLoaded, pois, centerLocation) {
        if (!isStyleLoaded) return@LaunchedEffect
        val mv = mapView ?: return@LaunchedEffect
        val mapboxMap = mv.mapboxMap

        val validPois = pois.filter { it.lat != null && it.lng != null && (it.lat != 0.0 || it.lng != 0.0) }
        val points = validPois.map { Point.fromLngLat(it.lng!!, it.lat!!) }

        if (points.isNotEmpty()) {
            if (!hasFittedCameraForPois) {
                if (points.size == 1) {
                    mapboxMap.setCamera(
                        CameraOptions.Builder()
                            .center(points.first())
                            .zoom(14.5)
                            .build()
                    )
                } else {
                    val cameraOptions = mapboxMap.cameraForCoordinates(
                        points,
                        EdgeInsets(80.0, 60.0, 80.0, 60.0),
                        null,
                        null
                    )
                    mapboxMap.setCamera(cameraOptions)
                }
                hasFittedCameraForPois = true
            }
        } else if (!hasFittedCameraForPois && centerLocation != null && (centerLocation.first != 0.0 || centerLocation.second != 0.0)) {
            mapboxMap.setCamera(
                CameraOptions.Builder()
                    .center(Point.fromLngLat(centerLocation.second, centerLocation.first))
                    .zoom(12.0)
                    .build()
            )
            hasFittedCameraForPois = true
        }
    }

    val showNames = currentZoom >= showNamesThreshold

    // Annotation markers: updates when isStyleLoaded, pois, or showNames threshold changes
    LaunchedEffect(isStyleLoaded, pois, showNames) {
        if (!isStyleLoaded) return@LaunchedEffect
        val mv = mapView ?: return@LaunchedEffect

        val manager = annotationManager ?: mv.annotations.createPointAnnotationManager().also { newManager ->
            annotationManager = newManager
            newManager.iconAllowOverlap = true
            newManager.textAllowOverlap = false
            newManager.addClickListener { clickedAnnotation ->
                val poi = annotationIdToPoi[clickedAnnotation.id]
                if (poi != null) {
                    onPoiClicked?.invoke(poi)
                }
                true
            }
        }
        manager.deleteAll()
        annotationIdToPoi.clear()

        val validPois = pois.filter { it.lat != null && it.lng != null && (it.lat != 0.0 || it.lng != 0.0) }
        val annotationOptionsList = mutableListOf<PointAnnotationOptions>()

        for (poi in validPois) {
            val pt = Point.fromLngLat(poi.lng!!, poi.lat!!)
            if (markerBitmap != null) {
                val opt = PointAnnotationOptions()
                    .withPoint(pt)
                    .withIconImage(markerBitmap)
                    .withIconAnchor(IconAnchor.BOTTOM)

                if (showNames && poi.name.isNotBlank()) {
                    opt.withTextField(poi.name)
                        .withTextSize(12.0)
                        .withTextColor("#000000")
                        .withTextHaloColor("#FFFFFF")
                        .withTextHaloWidth(2.0)
                        .withTextOffset(listOf(0.0, 0.8))
                        .withTextAnchor(TextAnchor.TOP)
                }
                annotationOptionsList.add(opt)
            }
        }

        if (annotationOptionsList.isNotEmpty()) {
            val createdAnnotations = manager.create(annotationOptionsList)
            createdAnnotations.forEachIndexed { index, ann ->
                if (index in validPois.indices) {
                    annotationIdToPoi[ann.id] = validPois[index]
                }
            }
        }
    }

    Box(modifier = modifier) {
        AndroidView(
            factory = { currentMapView },
            modifier = Modifier.fillMaxSize()
        )

        // Overlay for preview click only when gestures are disabled (e.g. landing screen preview)
        if (!enableGestures && onMapClicked != null) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onMapClicked() }
            )
        }

        // PaperUI zoom in (+) and zoom out (-) controls
        if (showZoomControls) {
            Column(
                modifier = Modifier
                    .align(Alignment.CenterEnd)
                    .padding(end = 16.dp)
                    .border(
                        width = 1.dp,
                        color = PureBlack,
                        shape = RoundedCornerShape(4.dp)
                    )
                    .background(PureWhite, shape = RoundedCornerShape(4.dp))
                    .zIndex(1f)
            ) {
                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clickable {
                            mapView?.mapboxMap?.let { map ->
                                val z = map.cameraState.zoom
                                map.setCamera(CameraOptions.Builder().zoom(z + 1.0).build())
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Add,
                        contentDescription = "Zoom In",
                        tint = PureBlack
                    )
                }

                Box(
                    modifier = Modifier
                        .width(44.dp)
                        .height(1.dp)
                        .background(PureBlack)
                )

                Box(
                    modifier = Modifier
                        .size(44.dp)
                        .clickable {
                            mapView?.mapboxMap?.let { map ->
                                val z = map.cameraState.zoom
                                map.setCamera(CameraOptions.Builder().zoom(z - 1.0).build())
                            }
                        },
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = Icons.Filled.Remove,
                        contentDescription = "Zoom Out",
                        tint = PureBlack
                    )
                }
            }
        }
    }
}
