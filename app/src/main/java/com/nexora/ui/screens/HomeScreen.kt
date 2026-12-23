package com.nexora.ui.screens

import android.content.Context
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.nexora.NexoraApplication
import java.text.DateFormat
import java.util.Date
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject

data class Post(val text: String, val createdAt: Long)

private val Context.postData by preferencesDataStore(name = "nexsorex_posts")
private val postsKey = stringPreferencesKey("posts")

/** Posts saved on this phone only, newest first. */
object PostStore {
    private fun parse(json: String?): List<Post> {
        val array = JSONArray(json ?: "[]")
        return List(array.length()) {
            val item = array.getJSONObject(it)
            Post(item.getString("text"), item.getLong("at"))
        }
    }

    fun observe(context: Context) = context.postData.data.map { parse(it[postsKey]) }

    private suspend fun change(context: Context, update: (List<Post>) -> List<Post>) {
        context.postData.edit { prefs ->
            val array = JSONArray()
            update(parse(prefs[postsKey])).forEach {
                array.put(JSONObject().put("text", it.text).put("at", it.createdAt))
            }
            prefs[postsKey] = array.toString()
        }
    }

    suspend fun add(context: Context, text: String) =
        change(context) { listOf(Post(text, System.currentTimeMillis())) + it }

    suspend fun delete(context: Context, post: Post) = change(context) { it - post }

    suspend fun clear(context: Context) = change(context) { emptyList() }
}

@Composable
fun HomeScreen(app: NexoraApplication, author: String, modifier: Modifier = Modifier) {
    val context = LocalContext.current.applicationContext
    val posts by remember { PostStore.observe(context) }
        .collectAsStateWithLifecycle(initialValue = emptyList())
    var draft by rememberSaveable { mutableStateOf("") }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it.take(500) },
                label = { Text("What’s on your mind?") },
                modifier = Modifier.fillMaxWidth()
            )
            Button(
                onClick = {
                    val text = draft.trim()
                    draft = ""
                    app.scope.launch { PostStore.add(context, text) }
                },
                enabled = draft.isNotBlank(),
                modifier = Modifier.padding(top = 8.dp)
            ) { Text("Post") }
            Text("Posts are saved on this phone only.", style = MaterialTheme.typography.bodySmall)
        }
        if (posts.isEmpty()) item { Text("No posts yet.") }
        items(posts) { post ->
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(start = 16.dp, top = 16.dp, end = 16.dp)) {
                    Text(author.ifBlank { "You" }, style = MaterialTheme.typography.titleMedium)
                    Text(
                        DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                            .format(Date(post.createdAt)),
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(post.text, Modifier.padding(top = 8.dp))
                    TextButton(onClick = { app.scope.launch { PostStore.delete(context, post) } }) {
                        Text("Delete")
                    }
                }
            }
        }
    }
}
