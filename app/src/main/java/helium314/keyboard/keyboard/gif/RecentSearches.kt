// SPDX-License-Identifier: GPL-3.0-only
// BoltBoard: recent search terms for GIF and emoji search, stored only on the device.
package helium314.keyboard.keyboard.gif

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.edit
import helium314.keyboard.latin.R
import helium314.keyboard.latin.utils.prefs

object RecentSearches {
    const val GIF = "boltboard_recent_gif_searches"
    const val EMOJI = "boltboard_recent_emoji_searches"
    private const val MAX = 8

    fun get(context: Context, kind: String): List<String> =
        context.prefs().getString(kind, "")!!.split('\n').filter { it.isNotBlank() }

    fun add(context: Context, kind: String, term: String) {
        val t = term.trim().replace('\n', ' ')
        if (t.isEmpty()) return
        val list = listOf(t) + get(context, kind).filterNot { it.equals(t, ignoreCase = true) }
        context.prefs().edit { putString(kind, list.take(MAX).joinToString("\n")) }
    }

    fun remove(context: Context, kind: String, term: String) {
        context.prefs().edit { putString(kind, get(context, kind).filterNot { it == term }.joinToString("\n")) }
    }
}

/** Row of chips with recent searches; tap to search again, tap the x to forget it. */
@Composable
fun RecentSearchChips(
    terms: List<String>,
    chipColor: Color,
    textColor: Color,
    fontFamily: FontFamily?,
    onSelect: (String) -> Unit,
    onRemove: (String) -> Unit,
) {
    if (terms.isEmpty()) return
    LazyRow(
        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
        contentPadding = PaddingValues(horizontal = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        items(terms, key = { it }) { term ->
            Row(
                modifier = Modifier.height(32.dp).clip(RoundedCornerShape(16.dp)).background(chipColor)
                    .clickable { onSelect(term) }.padding(start = 10.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(painterResource(R.drawable.ic_emoji_recents), null, tint = textColor.copy(alpha = 0.6f),
                    modifier = Modifier.size(16.dp))
                Text(term, color = textColor, fontSize = 14.sp, fontFamily = fontFamily, maxLines = 1,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(start = 6.dp, end = 2.dp))
                Icon(painterResource(R.drawable.ic_close), "Remove", tint = textColor.copy(alpha = 0.6f),
                    modifier = Modifier.size(28.dp).clip(RoundedCornerShape(14.dp)).clickable { onRemove(term) }.padding(7.dp))
            }
        }
    }
}
