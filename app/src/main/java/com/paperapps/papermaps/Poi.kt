package com.paperapps.papermaps

data class Poi(
    val placeId: String? = null,
    val name: String,
    val address: Address,
    val hours: List<String>,
    val phone: String?,
    val description: String,
    val website: String?,
    val lat: Double?,
    val lng: Double?,
    val rating: Double? = null,
    val userRatingCount: Int? = null,
    val isOutsideSearchRadius: Boolean = false,
    val isPlace: Boolean = true
)

data class Address(
    val street: String,
    val city: String,
    val state: String,
    val zip: String,
    val country: String
)

data class Review(
    val authorName: String,
    val rating: Int,
    val text: String,
    val relativeTime: String
)

fun navigateToPoi(navController: androidx.navigation.NavController, poi: Poi) {
    if (poi.isPlace) {
        val encodedName = java.net.URLEncoder.encode(poi.name, java.nio.charset.StandardCharsets.UTF_8.toString()).replace("/", "%2F")
        val addressString = "${poi.address.street}, ${poi.address.city}, ${poi.address.state} ${poi.address.zip}, ${poi.address.country}"
        val encodedAddress = java.net.URLEncoder.encode(addressString, java.nio.charset.StandardCharsets.UTF_8.toString()).replace("/", "%2F")
        val country = poi.address.country
        val encodedCountry = java.net.URLEncoder.encode(country, java.nio.charset.StandardCharsets.UTF_8.toString()).replace("/", "%2F")
        val rawPhone = poi.phone?.takeIf { it.isNotBlank() } ?: "NA"
        val encodedPhone = java.net.URLEncoder.encode(rawPhone, java.nio.charset.StandardCharsets.UTF_8.toString()).replace("/", "%2F")
        val encodedDescription = java.net.URLEncoder.encode(poi.description ?: "NA", java.nio.charset.StandardCharsets.UTF_8.toString()).replace("/", "%2F")
        val encodedHours = java.net.URLEncoder.encode(if (poi.hours.isEmpty()) "NA" else poi.hours.joinToString(","), java.nio.charset.StandardCharsets.UTF_8.toString()).replace("/", "%2F")

        var route = "details/$encodedName/$encodedAddress/$encodedCountry/$encodedPhone/$encodedDescription/$encodedHours"
        val websiteParam = poi.website?.let { java.net.URLEncoder.encode(it, java.nio.charset.StandardCharsets.UTF_8.toString()) } ?: ""
        route += "?poiWebsite=$websiteParam"
        if (poi.lat != null && poi.lng != null) {
            route += "&lat=${poi.lat}&lng=${poi.lng}"
        } else {
            route += "&lat=0.0&lng=0.0"
        }
        if (poi.placeId != null) {
            route += "&placeId=${java.net.URLEncoder.encode(poi.placeId, java.nio.charset.StandardCharsets.UTF_8.toString())}"
        }
        if (poi.rating != null) {
            route += "&rating=${poi.rating}"
        }
        if (poi.userRatingCount != null) {
            route += "&userRatingCount=${poi.userRatingCount}"
        }
        navController.navigate(route)
    } else if (poi.lat != null && poi.lng != null) {
        val encodedName = java.net.URLEncoder.encode(poi.name, java.nio.charset.StandardCharsets.UTF_8.toString())
        val addressString = "${poi.address.street}, ${poi.address.city}, ${poi.address.state} ${poi.address.zip}, ${poi.address.country}"
        val encodedAddress = java.net.URLEncoder.encode(addressString, java.nio.charset.StandardCharsets.UTF_8.toString())
        navController.navigate("map?poiName=$encodedName&poiAddress=$encodedAddress&isPlace=false&lat=${poi.lat}&lng=${poi.lng}")
    }
}