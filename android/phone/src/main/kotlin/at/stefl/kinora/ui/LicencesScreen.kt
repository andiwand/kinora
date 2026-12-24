package at.stefl.kinora.ui

import android.content.Context
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/** A licence, and what in both apps is under it. */
private class Licence(val name: String, val text: String, val used: List<Used>)

private class Used(val name: String, val by: String)

/** The build writes the list, see phone/build.gradle.kts. */
private suspend fun licences(context: Context): List<Licence> =
    withContext(Dispatchers.IO) {
        fun read(name: String) = context.assets.open(name).bufferedReader().use { it.readText() }
        val all = JSONObject(read("licences.json"))
        val libraries = all.getJSONArray("libraries")
        val users = mutableMapOf<String, MutableList<Used>>()
        for (i in 0 until libraries.length()) {
            val library = libraries.getJSONObject(i)
            val under = library.getJSONArray("licences")
            for (j in 0 until under.length()) users.getOrPut(under.getString(j)) {
                mutableListOf()
            } += Used(library.getString("id"), library.getString("by"))
        }
        val named = all.getJSONObject("licences")
        users.entries
            .sortedByDescending { it.value.size }
            .map { (id, used) ->
                val licence = named.getJSONObject(id)
                Licence(
                    licence.getString("name"),
                    // Some are only a page on the internet.
                    licence.optString("text").ifBlank { licence.optString("url") },
                    used,
                )
            } +
            Licence(
                "SIL Open Font License 1.1",
                read("OFL.txt"),
                listOf(Used("Hanken Grotesk", "The Hanken Grotesk Project Authors")),
            )
    }

/** What others made that Kinora is built with. */
@Composable
fun LicencesScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val all by produceState(emptyList<Licence>()) { value = licences(context) }
    Page(stringResource(R.string.licences), onBack) {
        Card(Modifier.fillMaxWidth()) {
            Text("Kinora", style = Type.title)
            Quiet(stringResource(R.string.licence_own), Modifier.padding(top = 4.dp))
        }
        Card(Modifier.fillMaxWidth()) {
            Text(stringResource(R.string.licence_data), style = Type.title)
            Quiet(stringResource(R.string.licence_data_hint), Modifier.padding(top = 4.dp))
        }
        for (licence in all) LicenceCard(licence)
    }
}

@Composable
private fun LicenceCard(licence: Licence) {
    var open by rememberSaveable(licence.name) { mutableStateOf(false) }
    Card(Modifier.fillMaxWidth(), { open = !open }) {
        Text(licence.name, style = Type.title)
        Quiet(
            stringResource(if (open) R.string.licence_close else R.string.licence_open),
            Modifier.padding(top = 4.dp),
        )
        if (open) Quiet(licence.text.trim(), Modifier.padding(top = 12.dp))
        for (one in licence.used) {
            Text(one.name.substringAfter(':'), Modifier.padding(top = 10.dp))
            if (one.by.isNotEmpty()) Quiet(one.by)
        }
    }
}
