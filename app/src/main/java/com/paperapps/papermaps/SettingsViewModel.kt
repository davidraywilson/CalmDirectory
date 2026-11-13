package com.paperapps.papermaps

import android.Manifest
import android.app.Application
import android.content.pm.PackageManager
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.paperapps.papermaps.data.UserPreferencesRepository
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class SettingsViewModel(application: Application) : AndroidViewModel(application) {

    private val locationService = LocationService(application)
    private val userPreferencesRepository = UserPreferencesRepository(application)
    private val geocodingService = GoogleGeocodingService(userPreferencesRepository)
    private val backend: PlacesBackend = GooglePlacesApiService(userPreferencesRepository)

    private val _currentLocation = MutableStateFlow("Fetching location...")
    val currentLocation: StateFlow<String> = _currentLocation

    private val _isRefreshingLocation = MutableStateFlow(false)
    val isRefreshingLocation: StateFlow<Boolean> = _isRefreshingLocation

    private val _locationSuggestions = MutableStateFlow<List<String>>(emptyList())
    val locationSuggestions: StateFlow<List<String>> = _locationSuggestions

    private var autocompleteJob: Job? = null

    val useDeviceLocation = userPreferencesRepository.useDeviceLocation
    val defaultLocation = userPreferencesRepository.defaultLocation

    init {
        refreshLocation()
    }

    fun refreshLocation() {
        viewModelScope.launch {
            if (userPreferencesRepository.useDeviceLocation.first()) {
                _currentLocation.value = "Fetching location..."
                _isRefreshingLocation.value = true

                try {
                    if (ContextCompat.checkSelfPermission(
                            getApplication(),
                            Manifest.permission.ACCESS_FINE_LOCATION
                        ) == PackageManager.PERMISSION_GRANTED
                    ) {
                        val location = locationService.getBestLocationOrNull(forceRefresh = true)
                        if (location != null) {
                            val address = geocodingService.getAddress(location.latitude, location.longitude)
                            _currentLocation.value = address ?: "Address not found"
                        } else {
                            _currentLocation.value = "Location not available"
                        }
                    } else {
                        _currentLocation.value = "Location permission not granted"
                    }
                } finally {
                    _isRefreshingLocation.value = false
                }
            } else {
                _currentLocation.value = userPreferencesRepository.defaultLocation.first() ?: "No default location set"
            }
        }
    }

    fun setUseDeviceLocation(useDeviceLocation: Boolean) {
        viewModelScope.launch {
            userPreferencesRepository.saveUseDeviceLocation(useDeviceLocation)
            refreshLocation()
        }
    }

    fun setDefaultLocation(defaultLocation: String) {
        viewModelScope.launch {
            userPreferencesRepository.saveDefaultLocation(defaultLocation)
            if (!userPreferencesRepository.useDeviceLocation.first()) {
                _currentLocation.value = defaultLocation
            }
        }
    }

    fun onDefaultLocationChange(query: String) {
        autocompleteJob?.cancel()
        if (query.isEmpty()) {
            _locationSuggestions.value = emptyList()
            return
        }
        autocompleteJob = viewModelScope.launch {
            delay(300L)
            _locationSuggestions.value = backend.autocomplete(query)
        }
    }
}