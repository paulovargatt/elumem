package com.paulo.elumem.share

import android.content.ContentResolver
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.TextFieldLineLimits
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.IntentCompat
import coil3.compose.AsyncImage
import com.paulo.elumem.R
import com.paulo.elumem.data.Images
import com.paulo.elumem.data.Outbox
import com.paulo.elumem.data.Session
import com.paulo.elumem.ui.brand.ElumemMark
import com.paulo.elumem.ui.brand.MarkState
import com.paulo.elumem.ui.components.LumenIcons
import com.paulo.elumem.ui.components.PrimaryButton
import com.paulo.elumem.ui.components.card
import com.paulo.elumem.ui.theme.Elumem
import com.paulo.elumem.ui.theme.ElumemTheme
import com.paulo.elumem.ui.theme.Lumen
import kotlinx.coroutines.launch
import java.util.UUID

/** The share target: text and images from other apps, with an optional note, into the outbox. */
class ShareActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val shared = Shared.from(intent, contentResolver)
        val signedIn = Session.account(this).value != null
        setContent {
            ShareSheet(
                shared = shared,
                signedIn = signedIn,
                onClose = { finish() },
                onOpenApp = {
                    packageManager.getLaunchIntentForPackage(packageName)?.let { startActivity(it) }
                    finish()
                },
            )
        }
    }
}

/** What was shared: the text (subject and text joined) and the image URIs, in order. */
internal data class Shared(val text: String, val images: List<Uri>) {
    companion object {
        fun from(intent: Intent, resolver: ContentResolver): Shared {
            val subject = intent.getStringExtra(Intent.EXTRA_SUBJECT)?.trim().orEmpty()
            val body = intent.getCharSequenceExtra(Intent.EXTRA_TEXT)?.toString()?.trim().orEmpty()
            val text = if (subject.isNotEmpty() && !body.contains(subject)) listOf(subject, body).filter { it.isNotEmpty() }.joinToString("\n") else body
            val uris = LinkedHashSet<Uri>()
            when (intent.action) {
                Intent.ACTION_SEND -> IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(uris::add)
                Intent.ACTION_SEND_MULTIPLE ->
                    IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)?.let(uris::addAll)
            }
            intent.clipData?.let { clip -> for (i in 0 until clip.itemCount) clip.getItemAt(i).uri?.let(uris::add) }
            val imageShare = intent.type?.startsWith("image/") == true
            // content:// only: a file:// URI would be read with this app's own rights (its session, its outbox)
            val images = uris.filter { it.scheme == ContentResolver.SCHEME_CONTENT }.filter { uri ->
                val type = runCatching { resolver.getType(uri) }.getOrNull()
                type?.startsWith("image/") ?: imageShare
            }
            // the server takes at most Images.MAX in one message
            return Shared(text, images.take(Images.MAX))
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareSheet(shared: Shared, signedIn: Boolean, onClose: () -> Unit, onOpenApp: () -> Unit) {
    ElumemTheme {
        val ctx = LocalContext.current
        val scope = rememberCoroutineScope()
        val sheet = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val id = rememberSaveable { UUID.randomUUID().toString() } // once per sheet: a double tap never sends twice
        val note = rememberTextFieldState()
        var sending by remember { mutableStateOf(false) }
        // flips only between blank and not: a keystroke in the note doesn't recompose the sheet
        val nothing by remember(shared, note) { derivedStateOf { shared.text.isEmpty() && shared.images.isEmpty() && note.text.isBlank() } }
        val t = Elumem.type
        val hint = stringResource(R.string.share_note_hint)

        // the sheet follows the lamp (ElumemTheme reads LumenMode); its scrim is deeper on dark, where the
        // shadow can't set the sheet apart from whatever app is behind it
        ModalBottomSheet(
            onDismissRequest = onClose, sheetState = sheet, containerColor = Lumen.Ground, contentColor = Lumen.Ink,
            scrimColor = Lumen.Shadow.copy(alpha = if (Elumem.dark) .56f else .32f),
            shape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp),
            dragHandle = { Box(Modifier.padding(top = 10.dp, bottom = 6.dp).size(36.dp, 4.dp).background(Lumen.Muted.copy(alpha = .35f), CircleShape)) },
        ) {
            Column(
                Modifier.fillMaxWidth().padding(horizontal = 16.dp).padding(bottom = 16.dp).navigationBarsPadding().imePadding(),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Row(Modifier.padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) { ElumemMark(if (sending) MarkState.Thinking else MarkState.Idle, 32.dp) }
                    Text(stringResource(R.string.share_title), style = t.title.copy(fontSize = 20.sp), color = Lumen.Ink)
                }
                if (!signedIn) {
                    Text(stringResource(R.string.share_signed_out), style = t.body, color = Lumen.Ink2, modifier = Modifier.padding(horizontal = 4.dp))
                    PrimaryButton(stringResource(R.string.share_open_app), onOpenApp, Modifier.fillMaxWidth(), trailing = LumenIcons.ArrowRight)
                    return@Column
                }
                Column(
                    Modifier.fillMaxWidth().card(RoundedCornerShape(22.dp)).padding(10.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    if (shared.images.isNotEmpty()) {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(shared.images) { uri ->
                                AsyncImage(
                                    model = uri,
                                    contentDescription = stringResource(R.string.share_image_desc),
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier.size(84.dp).clip(RoundedCornerShape(16.dp)).background(Lumen.Chip),
                                )
                            }
                        }
                    }
                    if (shared.text.isNotEmpty()) {
                        Text(
                            shared.text, style = t.body.copy(fontSize = 15.sp, lineHeight = 22.sp), color = Lumen.Ink,
                            maxLines = 5, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                    if (shared.text.isEmpty() && shared.images.isEmpty()) {
                        Text(stringResource(R.string.share_nothing), style = t.body, color = Lumen.Muted, modifier = Modifier.padding(6.dp))
                    }
                }
                BasicTextField(
                    state = note,
                    enabled = !sending,
                    lineLimits = TextFieldLineLimits.MultiLine(2, 6),
                    textStyle = t.body.copy(color = Lumen.Ink),
                    cursorBrush = SolidColor(Lumen.Accent),
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences),
                    modifier = Modifier.fillMaxWidth().card(RoundedCornerShape(20.dp)).border(1.5.dp, Lumen.Accent.copy(alpha = .22f), RoundedCornerShape(20.dp))
                        .semantics { contentDescription = hint },
                    decorator = { inner ->
                        Box(Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
                            if (note.text.isEmpty()) Text(hint, style = t.body, color = Lumen.Muted)
                            inner()
                        }
                    },
                )
                PrimaryButton(
                    stringResource(if (sending) R.string.share_sending else R.string.share_send),
                    onClick = {
                        sending = true
                        scope.launch {
                            val text = listOf(note.text.toString().trim(), shared.text).filter { it.isNotEmpty() }.joinToString("\n\n")
                            runCatching { Outbox.enqueueText(ctx, text, shared.images, id) }
                                .onSuccess {
                                    Toast.makeText(ctx, R.string.share_sent, Toast.LENGTH_SHORT).show()
                                    onClose()
                                }
                                .onFailure {
                                    sending = false
                                    Toast.makeText(ctx, R.string.err_server, Toast.LENGTH_LONG).show()
                                }
                        }
                    },
                    enabled = !nothing,
                    busy = sending,
                    trailing = LumenIcons.ArrowUp,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        }
    }
}
