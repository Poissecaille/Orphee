package com.orphee.player.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.orphee.player.ui.LocalContainer
import com.orphee.player.ui.Nav
import com.orphee.player.ui.components.AlbumArt
import com.orphee.player.ui.components.OneLine
import com.orphee.player.ui.components.PixelIcon
import com.orphee.player.ui.components.PixelIcons
import com.orphee.player.ui.components.SectionTitle
import com.orphee.player.ui.theme.LocalPalette
import com.orphee.player.ui.theme.PixelType
import java.text.Normalizer

private fun String.norm() = Normalizer.normalize(lowercase(), Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")

@Composable
fun SearchScreen(nav: Nav) {
    val c = LocalContainer.current
    val p = LocalPalette.current
    val library by c.music.library.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }

    val q = query.trim().norm()
    val tracks = if (q.length < 2) emptyList() else library.tracks.filter {
        it.title.norm().contains(q) || it.artist.norm().contains(q) || it.album.norm().contains(q)
    }.take(100)
    val albums = if (q.length < 2) emptyList() else library.albums.filter { it.title.norm().contains(q) || it.artist.norm().contains(q) }.take(20)
    val artists = if (q.length < 2) emptyList() else library.artists.filter { it.name.norm().contains(q) }.take(20)

    Column(Modifier.fillMaxSize().background(p.background)) {
        ScreenHeader("Recherche", nav::back)
        PixelTextField(query, { query = it }, "Titre, artiste, album…", Modifier.padding(horizontal = 16.dp).focusRequester(focus))
        LazyColumn(Modifier.fillMaxSize()) {
            if (artists.isNotEmpty()) {
                item { SectionTitle("Artistes", Modifier.padding(horizontal = 16.dp)) }
                items(artists, key = { "ar" + it.name }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.collection(CollectionKind.ARTIST, a.name) }.padding(horizontal = 16.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        PixelIcon(PixelIcons.Person, size = 20.dp, tint = p.accent)
                        Spacer(Modifier.width(12.dp))
                        OneLine(a.name, PixelType.body, p.text)
                    }
                }
            }
            if (albums.isNotEmpty()) {
                item { SectionTitle("Albums", Modifier.padding(horizontal = 16.dp)) }
                items(albums, key = { "al" + it.id }) { a ->
                    Row(
                        Modifier.fillMaxWidth().clickable { nav.collection(CollectionKind.ALBUM, a.id.toString()) }.padding(horizontal = 16.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AlbumArt(a.tracks.first(), Modifier.size(44.dp), pixels = 16, border = false)
                        Spacer(Modifier.width(12.dp))
                        Column {
                            OneLine(a.title, PixelType.body, p.text)
                            OneLine(a.artist, PixelType.bodySmall, p.textDim)
                        }
                    }
                }
            }
            if (tracks.isNotEmpty()) {
                item { SectionTitle("Titres", Modifier.padding(horizontal = 16.dp)) }
                items(tracks, key = { "t" + it.id }) { t ->
                    TrackRow(t, onClick = { c.player.play(tracks, tracks.indexOf(t)) }, nav = nav)
                }
            }
            if (q.length >= 2 && tracks.isEmpty() && albums.isEmpty() && artists.isEmpty()) {
                item { EmptyState("Aucun résultat.", PixelIcons.Search, art = com.orphee.player.R.drawable.pl_empty_search) }
            }
        }
    }
}
