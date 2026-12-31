package com.amesingularity.snipjpeg.ui.crop

import android.app.Application
import android.content.ContentValues
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.OutputStream

@RunWith(AndroidJUnit4::class)
class CropEditorViewModelTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val tempFiles = mutableListOf<File>()

    @After
    fun cleanup() {
        tempFiles.forEach { it.delete() }
        tempFiles.clear()
    }

    private fun tempFile(name: String, bytes: ByteArray): File {
        val dir = File(context.cacheDir, "gallery-test").apply { mkdirs() }
        val file = File(dir, name)
        file.writeBytes(bytes)
        tempFiles += file
        return file
    }

    private fun viewModel(): CropEditorViewModel =
        CropEditorViewModel(context.applicationContext as Application)

    @Test
    fun insertToGallery_returnsNullWhenPendingUpdateReturnsZero() {
        val source = tempFile("source-zero.jpg", byteArrayOf(1, 2, 3, 4))
        val store = FakeGalleryStore(updateResult = 0)

        val result = viewModel().insertToGallery(source, store, Build.VERSION_CODES.Q)

        assertNull("updateが0行でも保存成功とならない", result)
        assertEquals("updateを呼ぶ", 1, store.updateCount)
        assertEquals("失敗した中途エントリを削除する", 1, store.deleteCount)
    }

    @Test
    fun insertToGallery_returnsUriWhenPendingUpdateSucceeds() {
        val sourceBytes = byteArrayOf(1, 2, 3, 4)
        val source = tempFile("source-success.jpg", sourceBytes)
        val store = FakeGalleryStore(updateResult = 1)

        val result = viewModel().insertToGallery(source, store, Build.VERSION_CODES.Q)

        assertEquals(store.insertedUri, result)
        assertEquals(1, store.updateCount)
        assertEquals(0, store.deleteCount)
        assertTrue(store.output.toByteArray().contentEquals(sourceBytes))
    }

    @Test
    fun insertToGallery_realMediaStore_clearsPending() {
        assumeTrue(Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q)
        val sourceBytes = instrumentation.context.assets.open("baseline_64x64.jpg").use { it.readBytes() }
        val source = tempFile("real-source-${System.nanoTime()}.jpg", sourceBytes)
        val resolver = context.contentResolver
        var savedUri: Uri? = null

        try {
            savedUri = viewModel().insertToGallery(
                source,
                ContentResolverGalleryStore(resolver),
                Build.VERSION.SDK_INT,
            )
            assertNotNull("実機MediaStoreへの保存に失敗", savedUri)
            val uri = savedUri!!

            val cursor = resolver.query(
                uri,
                arrayOf(MediaStore.Images.Media.IS_PENDING),
                null,
                null,
                null,
            )
            assertNotNull("保存エントリをクエリできない", cursor)
            cursor!!.use {
                assertTrue("保存エントリが見つからない", it.moveToFirst())
                val column = it.getColumnIndexOrThrow(MediaStore.Images.Media.IS_PENDING)
                assertEquals("IS_PENDINGが解除されていない", 0, it.getInt(column))
            }

            val input = resolver.openInputStream(uri)
            assertNotNull("保存内容を読めない", input)
            input!!.use {
                assertTrue("保存内容が一致しない", it.readBytes().contentEquals(sourceBytes))
            }
        } finally {
            savedUri?.let { resolver.delete(it, null, null) }
        }
    }

    @Test
    fun load_ignoresStaleSuccess() {
        val vm = viewModel()
        val oldResult = CompletableDeferred<IntArray?>()
        val newResult = CompletableDeferred<IntArray?>()

        val oldJob = vm.load("old.jpg") { oldResult.await() }
        val newJob = vm.load("new.jpg") { newResult.await() }
        assertNotNull(oldJob)
        assertNotNull(newJob)

        newResult.complete(intArrayOf(64, 64, 8, 8, 0, 1, 1, 0))
        runBlocking { newJob!!.join() }
        assertReady(vm, "new.jpg")

        // 古い読み込みが最後に完了しても、新しい状態を上書きしてはいけない。
        oldResult.complete(intArrayOf(32, 32, 8, 8, 0, 1, 1, 0))
        runBlocking { oldJob!!.join() }
        assertReady(vm, "new.jpg")
    }

    @Test
    fun load_ignoresStaleFailure() {
        val vm = viewModel()
        val oldResult = CompletableDeferred<IntArray?>()
        val newResult = CompletableDeferred<IntArray?>()

        val oldJob = vm.load("old.jpg") { oldResult.await() }
        val newJob = vm.load("new.jpg") { newResult.await() }
        assertNotNull(oldJob)
        assertNotNull(newJob)

        newResult.complete(intArrayOf(64, 64, 8, 8, 0, 1, 1, 0))
        runBlocking { newJob!!.join() }
        assertReady(vm, "new.jpg")

        oldResult.complete(null)
        runBlocking { oldJob!!.join() }
        assertReady(vm, "new.jpg")
        assertNull("古い失敗が loadedPath を解除しない", vm.load("new.jpg") { newResult.await() })
    }

    private fun assertReady(vm: CropEditorViewModel, path: String) {
        val ready = vm.uiState.value as? CropEditorViewModel.UiState.Ready
        assertNotNull("読み込みが Ready になっていない", ready)
        assertEquals(path, ready!!.source.path)
    }

    private class FakeGalleryStore(
        private val updateResult: Int,
    ) : GalleryStore {
        val insertedUri: Uri = Uri.parse("content://test.gallery/item/1")
        val output = ByteArrayOutputStream()
        var updateCount: Int = 0
        var deleteCount: Int = 0

        override fun insert(uri: Uri, values: ContentValues): Uri? = insertedUri

        override fun openOutputStream(uri: Uri): OutputStream? = output

        override fun update(uri: Uri, values: ContentValues): Int {
            updateCount++
            return updateResult
        }

        override fun delete(uri: Uri) {
            deleteCount++
        }
    }
}
