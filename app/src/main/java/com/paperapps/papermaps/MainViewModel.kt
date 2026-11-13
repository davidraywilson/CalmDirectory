package com.paperapps.papermaps

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import com.paperapps.papermaps.BuildConfig
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.drop
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch
import kotlinx.coroutines.async

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val _isLoading = MutableStateFlow(false)
    val isLoading: StateFlow<Boolean> = _isLoading.asStateFlow()

    val apiKey: StateFlow<String?> = MutableStateFlow(BuildConfig.HERE_API_KEY.ifEmpty { null })
    
    private val _sortOption = MutableStateFlow(SortOption.DISTANCE)
    val sortOption: StateFlow<SortOption> = _sortOption.asStateFlow()


    private val userPreferencesRepository = com.paperapps.papermaps.data.UserPreferencesRepository(application)
    private val backend: PlacesBackend = GooglePlacesApiService(userPreferencesRepository)
    private val locationService = LocationService(application)
    private val geocodingService = GoogleGeocodingService(userPreferencesRepository)

    private val _categoryResults = MutableStateFlow<Map<String, List<Poi>>>(emptyMap())
    val categoryResults: StateFlow<Map<String, List<Poi>>> = _categoryResults.asStateFlow()

    private val _categoryLoading = MutableStateFlow<Map<String, Boolean>>(emptyMap())
    val categoryLoading: StateFlow<Map<String, Boolean>> = _categoryLoading.asStateFlow()

    /** True while a foreground-triggered location refresh is in progress. */
    private val _isRefreshingLocation = MutableStateFlow(false)
    val isRefreshingLocation: StateFlow<Boolean> = _isRefreshingLocation.asStateFlow()

    /** Incremented whenever location changes so the UI can re-key LaunchedEffects
     *  and trigger a fresh category fetch. */
    private val _locationVersion = MutableStateFlow(0)
    val locationVersion: StateFlow<Int> = _locationVersion.asStateFlow()

    private val _currentLocation = MutableStateFlow<Pair<Double, Double>?>(null)
    val currentLocation: StateFlow<Pair<Double, Double>?> = _currentLocation.asStateFlow()

    private val _favoritesPois = MutableStateFlow<List<Poi>>(emptyList())
    val favoritesPois: StateFlow<List<Poi>> = _favoritesPois.asStateFlow()

    private val geocodedFavoritesCache = mutableMapOf<String, Pair<Double, Double>>()
    private var cachedDefaultLocationAddress: String? = null
    private var cachedDefaultLocationCoords: Pair<Double, Double>? = null

    // Keyed by (category, isDistanceRank) so switching between POPULARITY/RATING/NAME_AZ/NAME_ZA
    // re-sorts client-side without extra Google Places API calls.
    private val rawCategoryResults = mutableMapOf<Pair<String, Boolean>, List<Poi>>()

    private var cachedLocation: Pair<Double, Double>? = null
    private var locationDeferred: kotlinx.coroutines.Deferred<Pair<Double, Double>>? = null

    private companion object {
        const val LOCATION_CHANGE_THRESHOLD_METERS = 500f
    }

    init {
        refreshLocation(forceRefresh = false)

        viewModelScope.launch {
            userPreferencesRepository.quickLocations.collect { quickList ->
                loadFavoritesPois(quickList)
            }
        }

        viewModelScope.launch {
            kotlinx.coroutines.flow.combine(
                userPreferencesRepository.useDeviceLocation,
                userPreferencesRepository.defaultLocation,
                userPreferencesRepository.searchRadius
            ) { _, _, _ -> }.drop(1).collect {
                invalidateLocation()
            }
        }
    }

    private fun loadFavoritesPois(quickList: List<com.paperapps.papermaps.data.QuickLocation>) {
        viewModelScope.launch {
            val pois = quickList.map { loc ->
                val storedCoords = if (loc.lat != null && loc.lng != null && !(loc.lat == 0.0 && loc.lng == 0.0)) {
                    loc.lat to loc.lng
                } else {
                    null
                }
                val coords = storedCoords ?: geocodedFavoritesCache[loc.address] ?: run {
                    val fetched = geocodingService.getCoordinates(loc.address)
                    if (fetched != null && !(fetched.first == 0.0 && fetched.second == 0.0)) {
                        geocodedFavoritesCache[loc.address] = fetched
                        userPreferencesRepository.updateQuickLocationCoordinates(loc.id, fetched.first, fetched.second)
                    }
                    fetched
                }
                Poi(
                    name = loc.label,
                    address = Address(
                        street = loc.address,
                        city = "",
                        state = "",
                        zip = "",
                        country = ""
                    ),
                    hours = emptyList(),
                    phone = null,
                    description = "",
                    website = null,
                    lat = coords?.first,
                    lng = coords?.second,
                    isPlace = false
                )
            }
            _favoritesPois.value = pois
        }
    }

    private suspend fun getDefaultLocationCoords(address: String): Pair<Double, Double>? {
        if (cachedDefaultLocationAddress == address && cachedDefaultLocationCoords != null) {
            return cachedDefaultLocationCoords
        }
        val persisted = userPreferencesRepository.getCachedDefaultLocationCoords(address)
        if (persisted != null) {
            cachedDefaultLocationAddress = address
            cachedDefaultLocationCoords = persisted
            return persisted
        }
        val fetched = geocodingService.getCoordinates(address)
        if (fetched != null && !(fetched.first == 0.0 && fetched.second == 0.0)) {
            cachedDefaultLocationAddress = address
            cachedDefaultLocationCoords = fetched
            userPreferencesRepository.saveDefaultLocationCoords(address, fetched.first, fetched.second)
        }
        return fetched
    }

    private fun distanceMeters(a: Pair<Double, Double>, b: Pair<Double, Double>): Float {
        val results = FloatArray(1)
        android.location.Location.distanceBetween(a.first, a.second, b.first, b.second, results)
        return results[0]
    }

    private fun applySort(pois: List<Poi>, option: SortOption): List<Poi> {
        return when (option) {
            SortOption.RATING -> pois.sortedByDescending { it.rating ?: 0.0 }
            SortOption.NAME_AZ -> pois.sortedBy { it.name }
            SortOption.NAME_ZA -> pois.sortedByDescending { it.name }
            SortOption.DISTANCE, SortOption.POPULARITY -> pois
        }
    }

    fun setSortOption(option: SortOption) {
        if (_sortOption.value != option) {
            _sortOption.value = option
            val isDistanceRank = option == SortOption.DISTANCE
            val updated = mutableMapOf<String, List<Poi>>()
            rawCategoryResults.forEach { (key, rawList) ->
                if (key.second == isDistanceRank) {
                    updated[key.first] = applySort(rawList, option)
                }
            }
            _categoryResults.value = updated
        }
    }

    /**
     * Resolves the user's location. On launch (forceRefresh = false), it immediately checks
     * for a valid last known location, and if not immediately available or when forced,
     * it polls until a valid GPS or network fix is obtained, bumping [locationVersion]
     * so UI and category fetches reload.
     */
    fun refreshLocation(forceRefresh: Boolean = false) {
        viewModelScope.launch {
            val useDeviceLocation = userPreferencesRepository.useDeviceLocation.first()
            if (!useDeviceLocation) {
                // If we already resolved a valid default location, don't re-geocode or clear caches on foreground resume
                if (cachedLocation != null) {
                    return@launch
                }
                val defaultLocation = userPreferencesRepository.defaultLocation.first()
                if (!defaultLocation.isNullOrBlank()) {
                    val coords = getDefaultLocationCoords(defaultLocation)
                    if (coords != null && !(coords.first == 0.0 && coords.second == 0.0)) {
                        cachedLocation = coords
                        _currentLocation.value = coords
                        _locationVersion.value += 1
                    }
                }
                return@launch
            }

            _isRefreshingLocation.value = true
            try {
                val previousLocation = cachedLocation

                // Step 1: Immediately try getting best available location fix
                val immediateLocation = locationService.getBestLocationOrNull(forceRefresh = forceRefresh)
                var resolvedLocation: Pair<Double, Double>? = if (
                    immediateLocation != null && !(immediateLocation.latitude == 0.0 && immediateLocation.longitude == 0.0)
                ) {
                    immediateLocation.latitude to immediateLocation.longitude
                } else {
                    null
                }

                // Step 2: Retry loop (up to 10 attempts, 2s apart) only if we still have no location at all
                val maxAttempts = if (resolvedLocation != null || previousLocation != null) 1 else 10
                var attempt = 0

                while (attempt < maxAttempts && resolvedLocation == null) {
                    val deviceLocation = locationService.getBestLocationOrNull(forceRefresh = true)
                    val lat = deviceLocation?.latitude
                    val lon = deviceLocation?.longitude

                    if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
                        resolvedLocation = lat to lon
                        break
                    } else if (attempt < maxAttempts - 1) {
                        attempt++
                        kotlinx.coroutines.delay(2000L)
                    } else {
                        attempt++
                    }
                }

                if (resolvedLocation != null) {
                    val movedSignificantly = previousLocation == null ||
                        distanceMeters(previousLocation, resolvedLocation) >= LOCATION_CHANGE_THRESHOLD_METERS
                    if (movedSignificantly) {
                        cachedLocation = resolvedLocation
                        _currentLocation.value = resolvedLocation
                        if (previousLocation != null) {
                            rawCategoryResults.clear()
                            _categoryResults.value = emptyMap()
                            _categoryLoading.value = emptyMap()
                        }
                        _locationVersion.value += 1
                    }
                } else if (previousLocation == null) {
                    // Fall back to saved default location if device location failed completely
                    val defaultLocation = userPreferencesRepository.defaultLocation.first()
                    if (!defaultLocation.isNullOrBlank()) {
                        val coords = getDefaultLocationCoords(defaultLocation)
                        if (coords != null && !(coords.first == 0.0 && coords.second == 0.0)) {
                            cachedLocation = coords
                            _currentLocation.value = coords
                            _locationVersion.value += 1
                        }
                    }
                }
            } finally {
                _isRefreshingLocation.value = false
            }
        }
    }

    /**
     * Called when the app returns to the foreground. Refreshes the device location
     * and only clears the category cache if the user moved significantly.
     */
    fun refreshOnForeground() {
        refreshLocation(forceRefresh = true)
    }

    fun fetchCategory(category: String) {
        val currentSort = _sortOption.value
        val isDistanceRank = currentSort == SortOption.DISTANCE
        val cachedRaw = rawCategoryResults[category to isDistanceRank]
        if (cachedRaw != null) {
            if (!_categoryResults.value.containsKey(category)) {
                _categoryResults.value = _categoryResults.value + (category to applySort(cachedRaw, currentSort))
            }
            return
        }

        if (_categoryLoading.value[category] == true || _categoryResults.value.containsKey(category)) {
            return // Already loading or loaded
        }
        _categoryLoading.value = _categoryLoading.value + (category to true)
        
        viewModelScope.launch {
            try {
                val (lat, lon) = getOrFetchLocation()
                if (lat == 0.0 && lon == 0.0) {
                    // Location fix not ready yet, do not query ocean coordinates or cache empty results
                    _categoryLoading.value = _categoryLoading.value + (category to false)
                    return@launch
                }

                val searchQuery = when (category) {
                    "eat+drink" -> "category:restaurant,cafe,bar"
                    "see+do" -> "category:tourist_attraction,museum,park"
                    "shop" -> "category:shopping_mall,store"
                    "hotels" -> "category:hotel"
                    else -> category
                }
                
                // Fetch with DISTANCE or POPULARITY; client-side sort handles RATING/NAME_AZ/NAME_ZA
                // without losing the original POPULARITY order or re-querying Google Places.
                val apiSort = if (isDistanceRank) SortOption.DISTANCE else SortOption.POPULARITY
                val rawResults = backend.search(searchQuery, lat, lon, apiSort)
                rawCategoryResults[category to isDistanceRank] = rawResults
                val activeSort = _sortOption.value
                if ((activeSort == SortOption.DISTANCE) == isDistanceRank) {
                    _categoryResults.value = _categoryResults.value + (category to applySort(rawResults, activeSort))
                }
            } catch (e: Exception) {
                _categoryResults.value = _categoryResults.value + (category to emptyList())
            } finally {
                _categoryLoading.value = _categoryLoading.value + (category to false)
            }
        }
    }

    private suspend fun getOrFetchLocation(): Pair<Double, Double> {
        cachedLocation?.let {
            if (!(it.first == 0.0 && it.second == 0.0)) return it
        }

        val existing = locationDeferred
        if (existing != null && existing.isActive) {
            return existing.await()
        }

        val deferred = viewModelScope.async {
            val useDeviceLocation = userPreferencesRepository.useDeviceLocation.first()
            val location: Pair<Double, Double> = if (useDeviceLocation) {
                val deviceLocation = locationService.getBestLocationOrNull()
                val lat = deviceLocation?.latitude
                val lon = deviceLocation?.longitude

                if (lat != null && lon != null && !(lat == 0.0 && lon == 0.0)) {
                    lat to lon
                } else {
                    val defaultLocation = userPreferencesRepository.defaultLocation.first()
                    if (!defaultLocation.isNullOrBlank()) {
                        getDefaultLocationCoords(defaultLocation) ?: (0.0 to 0.0)
                    } else {
                        0.0 to 0.0
                    }
                }
            } else {
                val defaultLocation = userPreferencesRepository.defaultLocation.first()
                if (!defaultLocation.isNullOrBlank()) {
                    getDefaultLocationCoords(defaultLocation) ?: (0.0 to 0.0)
                } else {
                    0.0 to 0.0
                }
            }
            if (!(location.first == 0.0 && location.second == 0.0)) {
                cachedLocation = location
                _currentLocation.value = location
            }
            location
        }
        locationDeferred = deferred
        return deferred.await()
    }

    private fun invalidateLocation() {
        cachedLocation = null
        locationDeferred = null
        _currentLocation.value = null
        rawCategoryResults.clear()
        _categoryResults.value = emptyMap()
        _categoryLoading.value = emptyMap()
        // Bump version so any active UI LaunchedEffects re-fire and reload categories
        _locationVersion.value += 1
        refreshLocation(forceRefresh = true)
    }
}
