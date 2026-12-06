package com.paulo.elumem.share

import android.app.Application
import android.content.Intent
import android.net.Uri
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SharedTest {
    private val resolver get() = RuntimeEnvironment.getApplication().contentResolver

    @Test fun textWithSubject() {
        val i = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Artigo")
            .putExtra(Intent.EXTRA_TEXT, "https://example.com/a")
        assertEquals(Shared("Artigo\nhttps://example.com/a", emptyList()), Shared.from(i, resolver))

        val same = Intent(Intent.ACTION_SEND).setType("text/plain")
            .putExtra(Intent.EXTRA_SUBJECT, "Artigo")
            .putExtra(Intent.EXTRA_TEXT, "Artigo: https://example.com/a")
        assertEquals("Artigo: https://example.com/a", Shared.from(same, resolver).text)
    }

    @Test fun images() {
        val a = Uri.parse("content://media/external/images/media/1")
        val b = Uri.parse("content://media/external/images/media/2")
        val one = Intent(Intent.ACTION_SEND).setType("image/jpeg").putExtra(Intent.EXTRA_STREAM, a)
        assertEquals(Shared("", listOf(a)), Shared.from(one, resolver))

        val many = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(a, b))
            .putExtra(Intent.EXTRA_TEXT, "fotos da reunião")
        assertEquals(Shared("fotos da reunião", listOf(a, b)), Shared.from(many, resolver))
    }

    @Test fun aFileUriIsNeverRead() {
        // another app could point a file:// at this app's own private files (its session, its outbox)
        val own = Uri.parse("file:///data/data/com.paulo.elumem/files/datastore/session.preferences_pb")
        val photo = Uri.parse("content://media/external/images/media/3")
        val i = Intent(Intent.ACTION_SEND_MULTIPLE).setType("image/*")
            .putParcelableArrayListExtra(Intent.EXTRA_STREAM, arrayListOf(own, photo))
        assertEquals(listOf(photo), Shared.from(i, resolver).images)
    }

    @Test fun aNonImageStreamIsNotAnImage() {
        val doc = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_STREAM, Uri.parse("file:///sdcard/n.txt"))
        assertEquals(emptyList<Uri>(), Shared.from(doc, resolver).images)
    }
}
