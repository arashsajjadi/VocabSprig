package com.arashsajjadi.vocabsprig.sync.share

import android.content.ComponentName
import android.content.Intent
import android.net.Uri
import androidx.test.core.app.ApplicationProvider
import com.arashsajjadi.vocabsprig.MainActivity
import com.arashsajjadi.vocabsprig.VocabSprigApp
import com.arashsajjadi.vocabsprig.sync.TestClock
import com.arashsajjadi.vocabsprig.sync.forgetFileProviderPaths
import com.arashsajjadi.vocabsprig.sync.format.TransferKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
class ShareAndReceiveTest {
    private val app: VocabSprigApp = ApplicationProvider.getApplicationContext()
    private val clock = TestClock(ZoneId.of("UTC")).apply { at(1) }
    private val files = TransferFiles(app, clock)

    @Before
    fun setUp() = forgetFileProviderPaths()

    @Test
    fun titlesBecomeSafeFileNames() {
        assertEquals("My phone 3 May", TransferFiles.safeName("  My phone, 3 May!  "))
        assertEquals("etc passwd", TransferFiles.safeName("../../etc/passwd"))
        assertEquals("تلفن من", TransferFiles.safeName("تلفن من"))
        assertEquals("VocabSprig", TransferFiles.safeName("///"))
        assertTrue(TransferFiles.safeName("x".repeat(500)).length <= 60)
    }

    @Test
    fun sharingGrantsOneReadOnlyContentUri() {
        val file = files.create("Progress", TransferKind.SYNC).apply { writeText("encrypted") }
        val chooser = files.shareIntent(file, TransferKind.SYNC)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        @Suppress("DEPRECATION")
        val send = chooser.getParcelableExtra<Intent>(Intent.EXTRA_INTENT)!!
        @Suppress("DEPRECATION")
        val uri = send.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)!!
        assertEquals("content", uri.scheme)
        assertEquals("${app.packageName}.transfers", uri.authority)
        assertEquals("application/vnd.vocabsprig.lexsync", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        assertEquals(0, send.flags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        @Suppress("DEPRECATION")
        val excluded = chooser.getParcelableArrayExtra(Intent.EXTRA_EXCLUDE_COMPONENTS)!!
        assertEquals(IncomingFileActivity::class.java.name, (excluded.single() as ComponentName).className)
        assertEquals("encrypted", app.contentResolver.openInputStream(uri)!!.use { it.reader().readText() })

        clock.at(3)
        files.cleanUp()
        assertFalse(file.exists())
    }

    @Test
    fun onlyContentAddressesAreAccepted() {
        fun receive(uri: Uri) = Robolectric.buildActivity(
            IncomingFileActivity::class.java,
            Intent(Intent.ACTION_SEND).setType("application/octet-stream").putExtra(Intent.EXTRA_STREAM, uri),
        ).create().get()

        val privateFile = receive(Uri.parse("file:///data/data/${app.packageName}/databases/learner.db"))
        assertTrue(privateFile.isFinishing)
        assertNull(app.graph.sync.incoming.pending.value)
        assertNull(shadowOf(privateFile).nextStartedActivity)

        val shared = Uri.parse("content://other.app/files/7")
        val accepted = receive(shared)
        assertEquals(shared, app.graph.sync.incoming.take())
        assertNull(app.graph.sync.incoming.pending.value)
        val next = shadowOf(accepted).nextStartedActivity
        assertNotNull(next)
        assertEquals(MainActivity::class.java.name, next.component!!.className)
        assertTrue(next.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
    }

    @Test
    fun aFileManagerCanOpenAFileWithTheApp() {
        val opened = Uri.parse("content://files.app/downloads/phone.lexsync")
        val view = Intent(Intent.ACTION_VIEW).addCategory(Intent.CATEGORY_DEFAULT)
            .setDataAndType(opened, "application/octet-stream").setPackage(app.packageName)
        val target = app.packageManager.resolveActivity(view, 0)!!
        assertEquals(IncomingFileActivity::class.java.name, target.activityInfo.name)

        Robolectric.buildActivity(IncomingFileActivity::class.java, view).create()
        assertEquals(opened, app.graph.sync.incoming.take())
    }
}
