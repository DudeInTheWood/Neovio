package com.nuvio.tv.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.domain.model.MDBListRatings
import com.nuvio.tv.domain.model.MDBListSettings
import com.nuvio.tv.ui.theme.NuvioTheme
import androidx.compose.ui.unit.dp

@Composable
fun MDBListRatingsRow(
    ratings: MDBListRatings,
    modifier: Modifier = Modifier,
    maxItems: Int = Int.MAX_VALUE,
    order: List<String> = MDBListSettings.DEFAULT_RATING_ORDER
) {
    val orderedProviders = remember(ratings, maxItems, order) {
        order.filter { provider -> getRatingValue(ratings, provider) != null }
            .take(maxItems)
    }

    Row(
        modifier = modifier,
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        orderedProviders.forEach { provider ->
            val rating = getRatingValue(ratings, provider) ?: return@forEach
            RatingBadge(provider = provider, rating = rating)
        }
    }
}

@Composable
private fun RatingBadge(
    provider: String,
    rating: Double
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = ratingSourceName(provider),
            style = MaterialTheme.typography.labelMedium,
            color = NuvioTheme.extendedColors.textTertiary,
            maxLines = 1
        )
        Text(
            text = formatMDBListRating(provider, rating),
            style = MaterialTheme.typography.labelMedium,
            color = NuvioTheme.extendedColors.textSecondary
        )
    }
}

/** Short source names, as text instead of the services' logos. */
private fun ratingSourceName(provider: String): String = when (provider) {
    "trakt" -> "Trakt"
    "tmdb" -> "TMDB"
    "letterboxd" -> "Letterboxd"
    "tomatoes" -> "RT"
    "audience" -> "RT Audience"
    "metacritic" -> "Metacritic"
    "mal" -> "MAL"
    else -> provider
}

private fun getRatingValue(ratings: MDBListRatings, provider: String): Double? = when (provider) {
    "trakt" -> ratings.trakt
    "tmdb" -> ratings.tmdb
    "letterboxd" -> ratings.letterboxd
    "tomatoes" -> ratings.tomatoes
    "audience" -> ratings.audience
    "metacritic" -> ratings.metacritic
    "mal" -> ratings.mal
    else -> null
}

private fun formatMDBListRating(provider: String, rating: Double): String {
    return when (provider) {
        "tmdb", "letterboxd" -> String.format("%.1f", rating)
        else -> {
            if (rating % 1.0 == 0.0) rating.toInt().toString() else String.format("%.1f", rating)
        }
    }
}
