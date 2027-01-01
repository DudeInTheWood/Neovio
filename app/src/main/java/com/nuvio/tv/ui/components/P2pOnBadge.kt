package com.nuvio.tv.ui.components

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.tv.material3.MaterialTheme
import androidx.tv.material3.Text
import com.nuvio.tv.R
import com.nuvio.tv.core.torrent.P2pSession

/** Stays on every screen while P2P is on, because other people can then see this device's IP address. */
@Composable
fun P2pOnBadge(session: P2pSession, modifier: Modifier = Modifier) {
    val enabled by session.enabled.collectAsStateWithLifecycle()
    if (!enabled) return
    Text(
        text = stringResource(R.string.p2p_on_badge),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        modifier = modifier
            .padding(12.dp)
            .background(Color(0xFFB3261E), RoundedCornerShape(6.dp))
            .padding(horizontal = 8.dp, vertical = 4.dp)
    )
}
