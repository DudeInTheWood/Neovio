package com.nuvio.tv.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.TextStyle
import androidx.tv.material3.Text
import com.nuvio.tv.R

/** Plain star in front of a 0-10 rating. It names no source, because the rating can come from several. */
@Composable
fun RatingStarLabel(
    textStyle: TextStyle,
    textColor: Color,
    modifier: Modifier = Modifier
) {
    val label = stringResource(R.string.cd_rating)
    Text(
        text = "★",
        modifier = modifier.clearAndSetSemantics { contentDescription = label },
        style = textStyle,
        color = textColor,
        maxLines = 1
    )
}
