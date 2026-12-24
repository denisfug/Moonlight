package com.moonlight.android.data

import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

class LibraryAndUpdateTest {
    private class FakeDao : LibraryDao {
        val rows = linkedMapOf<Long, LibraryItem>()
        override fun favorites(): Flow<List<LibraryItem>> = flowOf(emptyList())
        override fun continueWatching(max: Int): Flow<List<LibraryItem>> = flowOf(emptyList())
        override fun history(max: Int): Flow<List<LibraryItem>> = flowOf(emptyList())
        override suspend fun findFavorite(id: String) = rows.values.firstOrNull { it.id == id && it.isFavorite }
        override suspend fun findProgress(id: String, videoId: String) = rows.values.firstOrNull { it.id == id && it.videoId == videoId }
        override suspend fun upsert(item: LibraryItem) { val k = if (item.rowId == 0L) (rows.keys.maxOrNull() ?: 0) + 1 else item.rowId; rows[k] = item.copy(rowId = k) }
        override suspend fun removeFavorite(id: String) {}
        override suspend fun dropCopies() {}
        override suspend fun all() = rows.values.toList()
    }

    @Test fun `assistir salva sempre na mesma linha e nao apaga o favorito`() = runBlocking {
        val dao = FakeDao(); val repo = LibraryRepository(dao)
        repo.toggleFavorite(LibraryItem(id = "tt1", type = "movie"), 1)
        for (t in 2L..6L) repo.updateProgress(LibraryItem(id = "tt1", type = "movie", positionMs = t * 1000, durationMs = 90_000), t)
        assertEquals(1, dao.rows.size)
        assertEquals(6000, dao.rows.values.first().positionMs)
        assertTrue(dao.rows.values.first().isFavorite)
    }

    @Test fun `acha a versao nova certa`() {
        assertTrue(AppUpdate.isNewer("01.91", "01.90")); assertTrue(AppUpdate.isNewer("02.00", "01.99")); assertFalse(AppUpdate.isNewer("01.90", "01.90"))
        val r = AppUpdate.newest("""[
            {"tag_name":"v09.99","draft":false,"prerelease":true,"assets":[{"name":"x.apk","browser_download_url":"p"}]},
            {"tag_name":"v03.00","draft":false,"prerelease":false,"assets":[{"name":"Moonlight.pkg","browser_download_url":"ps4"}]},
            {"tag_name":"v01.90","draft":false,"prerelease":false,"body":"a","assets":[{"name":"Moonlight.apk","browser_download_url":"u1"}]},
            {"tag_name":"v01.92","draft":false,"prerelease":false,"body":"b","assets":[{"name":"Moonlight.apk","browser_download_url":"u2","digest":null},{"name":"Moonlight-31.dm","browser_download_url":"d"}]}]""")!!
        assertEquals("01.92", r.version); assertEquals("u2", r.url); assertNull(r.sha256); assertEquals(mapOf(31 to "d"), r.profiles)
    }
}
