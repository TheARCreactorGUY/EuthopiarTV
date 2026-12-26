package com.euthopiar

import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.os.Build
import android.view.KeyEvent
import androidx.compose.foundation.ComposeFoundationFlags
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.mutablePreferencesOf
import androidx.media3.common.util.UnstableApi
import androidx.media3.extractor.SeekMap
import androidx.media3.extractor.SeekPoint
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import coil3.request.ImageRequest
import coil3.request.allowHardware
import coil3.request.bitmapConfig
import com.euthopiar.core.BuildConfig
import com.euthopiar.core.addons.AddonCatalog
import com.euthopiar.core.addons.AddonExtraProperty
import com.euthopiar.core.addons.AddonHttpResult
import com.euthopiar.core.addons.AddonManifest
import com.euthopiar.core.addons.AddonResource
import com.euthopiar.core.addons.CatalogMetadataMediator
import com.euthopiar.core.addons.ImdbSuggestionClient
import com.euthopiar.core.addons.ManagedAddon
import com.euthopiar.core.js.JsPluginStorage
import com.euthopiar.core.js.PluginScraper
import com.euthopiar.core.js.computeCanonicalRepoId
import com.euthopiar.core.model.ContentRegionPreset
import com.euthopiar.core.model.StreamContainer
import com.euthopiar.core.network.DohDns
import com.euthopiar.core.streams.StreamParser
import com.euthopiar.core.sync.supabase.CloudPlaybackItem
import com.euthopiar.core.sync.supabase.SupabaseAuthClient
import com.euthopiar.core.sync.supabase.SupabaseRestClient
import com.euthopiar.core.sync.supabase.SupabaseSession
import com.euthopiar.core.sync.supabase.SupabaseTokenAuthenticator
import com.euthopiar.core.sync.trakt.TraktClient
import com.euthopiar.core.util.FuzzySearchMatcher
import com.euthopiar.core.util.TmdbBridge
import com.euthopiar.data.backup.ConfigurationBackupManager
import com.euthopiar.data.cache.AppCacheManager
import com.euthopiar.data.local.AppDatabase
import com.euthopiar.data.local.PlaybackHistoryEntity
import com.euthopiar.data.preferences.PreferencesRepository
import com.euthopiar.data.preferences.getFloatSafe
import com.euthopiar.data.preferences.getLongSafe
import com.euthopiar.data.repository.LibraryRepository
import com.euthopiar.data.update.AppUpdateManager
import com.euthopiar.download.DownloadEngine
import com.euthopiar.download.EuthopiarDownloadJobService
import com.euthopiar.download.EuthopiarDownloadService
import com.euthopiar.tv.ecosystem.TvEcosystemBridge
import com.euthopiar.tv.ecosystem.TvEcosystemCompanionManager
import com.euthopiar.tv.ecosystem.TvMobileCompanionServer
import com.euthopiar.tv.ecosystem.TvRemoteCommand
import com.euthopiar.ui.player.AudioDecoderMode
import com.euthopiar.ui.player.AudioDspManager
import com.euthopiar.ui.player.DialogueBoostLevel
import com.euthopiar.ui.player.PlayerExoConfigHelper
import com.euthopiar.ui.player.ResumeGuardPhase
import com.euthopiar.ui.player.SeekabilityStatus
import com.euthopiar.ui.player.SessionResumeGuard
import com.euthopiar.ui.player.SmartStreamSelection
import com.euthopiar.ui.player.VideoDecoderMode
import com.euthopiar.ui.player.VideoDecoderSelectorPolicy
import com.euthopiar.ui.player.isGenuineSeekMap
import com.euthopiar.ui.player.sniffContainer
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import okhttp3.Request
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows
import org.robolectric.annotation.Config
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReference

/**
 * Contiguous dynamic multi-API architectural verification suite covering EVERY Android API level
 * from Android 10 (API 29) through targetSdk (API 35) in Android TV form factor:
 *   29 (Android 10 Q)
 *   30 (Android 11 R)
 *   31 (Android 12 S)
 *   32 (Android 12L S_V2)
 *   33 (Android 13 Tiramisu)
 *   34 (Android 14 UpsideDownCake)
 *   35 (Android 15 VanillaIceCream, targetSdk)
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29, 30, 31, 32, 33, 34, 35], qualifiers = "w960dp-h540dp-land-television-notouch")
class Android10To15DynamicApiMatrixTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    private lateinit var app: EuthopiarApp

    @Before
    fun setUp() {
        app = ApplicationProvider.getApplicationContext()
        resetPreferencesSingleton()
        CatalogMetadataMediator.resetStateForTesting()
    }

    private fun resetPreferencesSingleton() {
        val field = PreferencesRepository::class.java.getDeclaredField("instance")
        field.isAccessible = true
        field.set(null, null)
    }

    @After
    fun tearDown() {
        TmdbBridge.clearCachesForTesting()
        TmdbBridge.configureStaticCatalog(BuildConfig.STATIC_CATALOG_BASE_URL)
        CatalogMetadataMediator.resetStateForTesting()
        TvEcosystemBridge.setCompanionSettingsVisible(false)
        TvEcosystemBridge.clearPlayerCallbacks()
    }

    // -------------------------------------------------------------------------
    // 1. App Startup, Coil 3 API 29 Hardware Guard, Trim Memory & Receiver Guard
    // -------------------------------------------------------------------------

    @OptIn(ExperimentalFoundationApi::class)
    @Test
    fun appInitCoilHardwareGuardAndDebugReceiverComplyAcrossApi29To35() {
        assertTrue("Expected API 29..35, got ${Build.VERSION.SDK_INT}", Build.VERSION.SDK_INT in 29..35)

        // Compose Foundation 1.10 ToolbarRequester crash guard
        assertFalse(
            "ComposeFoundationFlags.isNewContextMenuEnabled must be disabled on startup",
            ComposeFoundationFlags.isNewContextMenuEnabled
        )

        // Coil 3 hardware bitmap compatibility: disabled on Android 10 (API 29), enabled on API 30+
        val loader = app.newImageLoader(app)
        val request = ImageRequest.Builder(app)
            .data("https://image.tmdb.org/t/p/w500/poster.jpg")
            .defaults(loader.defaults)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            assertTrue("API ${Build.VERSION.SDK_INT} should allow hardware bitmaps", request.allowHardware)
        } else {
            assertFalse("API 29 must disable hardware bitmaps", request.allowHardware)
            assertEquals(Bitmap.Config.ARGB_8888, request.bitmapConfig)
        }

        // Static catalog CDN + TMDB disk cache directory initialized on app startup
        assertTrue(
            "TmdbBridge static catalog should be configured from BuildConfig.STATIC_CATALOG_BASE_URL",
            TmdbBridge.isStaticCatalogReady()
        )
        assertTrue(
            "TmdbBridge disk cache directory should exist under cacheDir",
            File(app.cacheDir, TmdbBridge.DISK_CACHE_DIR_NAME).exists()
        )

        // Memory pressure trim must never throw on any API level
        app.onTrimMemory(ComponentCallbacks2.TRIM_MEMORY_COMPLETE)

        // Dynamic broadcast receiver registration with API 33+ RECEIVER_EXPORTED / NOT_EXPORTED compliance
        val received = AtomicInteger(0)
        val action = "com.euthopiar.TEST_API_MATRIX_PING_${Build.VERSION.SDK_INT}"
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) {
                if (intent?.action == action) received.incrementAndGet()
            }
        }
        val filter = IntentFilter(action)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            app.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("UnspecifiedRegisterReceiverFlag")
            app.registerReceiver(receiver, filter)
        }
        try {
            app.sendBroadcast(Intent(action).setPackage(app.packageName))
            Shadows.shadowOf(app.mainLooper).idle()
            assertEquals(1, received.get())
        } finally {
            app.unregisterReceiver(receiver)
        }
    }

    // -------------------------------------------------------------------------
    // 2. Room Database (Native SQLite), Migrations, Ordering & Profile Isolation
    // -------------------------------------------------------------------------

    @Test
    fun roomDatabaseMigrationsCrudAndCrossProfileIsolationWorkAcrossApi29To35() = runBlocking {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java)
            .addMigrations(AppDatabase.MIGRATION_7_8)
            .allowMainThreadQueries()
            .build()
        try {
            val dao = db.playbackHistoryDao()
            val repo = LibraryRepository(db.watchlistDao(), dao)

            val olderSameProvider = PlaybackHistoryEntity(
                id = PlaybackHistoryEntity.buildId("tmdb", "77169", 1, 1, "default_user"),
                mediaId = "77169",
                profileId = "default_user",
                title = "Show 77169",
                episodeTitle = "S1E1",
                seasonNumber = 1,
                episodeNumber = 1,
                posterUrl = null,
                backdropUrl = null,
                currentPositionMs = 400_000L,
                durationMs = 2_400_000L,
                isCompleted = false,
                lastWatchedTimestamp = 1_000L,
                provider = "tmdb",
                mediaType = "TV_SERIES",
                clientUpdatedAtMs = 1_000L
            )
            val newerOtherProvider = PlaybackHistoryEntity(
                id = PlaybackHistoryEntity.buildId("stremio", "77169", 2, 3, "default_user"),
                mediaId = "77169",
                profileId = "default_user",
                title = "Show 77169",
                episodeTitle = "S2E3",
                seasonNumber = 2,
                episodeNumber = 3,
                posterUrl = null,
                backdropUrl = null,
                currentPositionMs = 600_000L,
                durationMs = 2_400_000L,
                isCompleted = false,
                lastWatchedTimestamp = 5_000L,
                provider = "stremio",
                mediaType = "TV_SERIES",
                clientUpdatedAtMs = 5_000L
            )
            dao.upsertBatch(listOf(olderSameProvider, newerOtherProvider))

            // Primary ordering by lastWatchedTimestamp beats provider tiebreaker
            val latest = dao.observeLatestPlaybackForMedia("77169", "tmdb", "default_user").first()
            assertEquals(2, latest?.seasonNumber)
            assertEquals(3, latest?.episodeNumber)

            // Strict cross-profile isolation
            assertNull(dao.observeLatestPlaybackForMedia("77169", "tmdb", "kids_profile").first())
            assertNull(dao.getProgressForMediaAnyProvider("77169", 2, 3, "kids_profile"))

            // Dismiss & targeted undo preserve row integrity
            val dismissedIds = repo.dismissFromContinueWatching(newerOtherProvider.id)
            assertTrue(dismissedIds.contains(newerOtherProvider.id))
            assertTrue(dao.getRawById(newerOtherProvider.id)!!.isDismissedFromContinueWatching)

            repo.undismissContinueWatchingIds(dismissedIds)
            assertFalse(dao.getRawById(newerOtherProvider.id)!!.isDismissedFromContinueWatching)
            assertEquals(5_000L, dao.getRawById(newerOtherProvider.id)!!.lastWatchedTimestamp)
        } finally {
            db.close()
        }
    }

    // -------------------------------------------------------------------------
    // 3. DataStore 1.1.7, Type-Safe Readers, Multi-Region Prefs & Backup Round-Trip
    // -------------------------------------------------------------------------

    @Test
    fun dataStore117TypeSafetyAndBackupRoundTripWorkAcrossApi29To35() = runBlocking {
        // Corrupted numeric type coercion never throws ClassCastException
        val corruptedPrefs = mutablePreferencesOf(
            intPreferencesKey("last_cache_reclaimed_bytes") to 128,
            intPreferencesKey("float_pref_as_int") to 2
        )
        assertEquals(128L, corruptedPrefs.getLongSafe(longPreferencesKey("last_cache_reclaimed_bytes"), -1L))
        assertEquals(2f, corruptedPrefs.getFloatSafe(floatPreferencesKey("float_pref_as_int"), -1f), 0.001f)

        val prefs = PreferencesRepository.getInstance(app)
        prefs.setPlayerDecoderMode(VideoDecoderMode.SOFTWARE.prefValue)
        prefs.setAudioDecoderMode(AudioDecoderMode.FFMPEG.prefValue)
        prefs.setPreferredAudioLanguage("hi")
        prefs.setPreferredSubtitleLanguage("en")
        prefs.setContentRegionPresets(listOf(ContentRegionPreset.INDIA_ALL, ContentRegionPreset.JAPAN))
        prefs.setReduceMotion(true)

        assertEquals(VideoDecoderMode.SOFTWARE.prefValue, prefs.playerDecoderMode.first())
        assertEquals(AudioDecoderMode.FFMPEG.prefValue, prefs.audioDecoderMode.first())
        assertEquals("hi", prefs.preferredAudioLanguage.first())
        assertEquals("en", prefs.preferredSubtitleLanguage.first())
        assertEquals(listOf(ContentRegionPreset.INDIA_ALL, ContentRegionPreset.JAPAN), prefs.contentRegionPresets.first())
        assertTrue(PreferencesRepository.readReduceMotionSync(app))

        // ConfigurationBackupManager export -> inspect -> apply round-trip
        val backupMgr = ConfigurationBackupManager(app)
        val exportedJson = backupMgr.exportConfigurationJson().getOrThrow()
        val inspection = backupMgr.inspectBackupJson(exportedJson)
        assertTrue("Exported backup JSON must validate cleanly: ${inspection.errorMessage}", inspection.isValid)
        assertNotNull(inspection.rootJson)

        // Mutate preferences, then restore from exported JSON
        prefs.setPlayerDecoderMode(VideoDecoderMode.AUTO.prefValue)
        prefs.setContentRegionPresets(listOf(ContentRegionPreset.GLOBAL))
        assertTrue(backupMgr.applyBackup(inspection.rootJson!!).isSuccess)
        assertEquals(VideoDecoderMode.SOFTWARE.prefValue, prefs.playerDecoderMode.first())
        assertEquals(listOf(ContentRegionPreset.INDIA_ALL, ContentRegionPreset.JAPAN), prefs.contentRegionPresets.first())

        // Restore clean defaults
        prefs.setPlayerDecoderMode(VideoDecoderMode.AUTO.prefValue)
        prefs.setAudioDecoderMode(AudioDecoderMode.AUTO.prefValue)
        prefs.setContentRegionPresets(listOf(ContentRegionPreset.GLOBAL))
        prefs.setReduceMotion(false)
    }

    // -------------------------------------------------------------------------
    // 4. Storage, Cache, Scoped Storage Probe, FGS onTimeout, UIDT Job & APK Check
    // -------------------------------------------------------------------------

    @Test
    fun storageCacheDownloadsForegroundServiceUidtJobAndApkValidatorWorkAcrossApi29To35() = runBlocking {
        // AppCacheManager symlink safety + breakdown
        val probeDir = tempFolder.newFolder("cache_api_${Build.VERSION.SDK_INT}")
        val regularFile = File(probeDir, "sample.json").apply { writeText("{}") }
        assertEquals(false, AppCacheManager.checkSymbolicLink(probeDir))
        assertEquals(false, AppCacheManager.checkSymbolicLink(regularFile))
        val breakdown = AppCacheManager.inspectBreakdown(app)
        assertTrue(breakdown.totalBytes >= 0L)

        // DownloadEngine Scoped Storage POSIX write probe + fallback on unwritable custom path
        val prefs = PreferencesRepository.getInstance(app)
        val engine = DownloadEngine(app)
        val blockedFile = tempFolder.newFile("unwritable_target_${Build.VERSION.SDK_INT}")
        prefs.setCustomDownloadDir(blockedFile.absolutePath)
        try {
            val resolved = engine.getDownloadDirectory()
            assertNotEquals(blockedFile.absolutePath, resolved.absolutePath)
            assertTrue(engine.isDirectoryWritable(resolved))
            assertTrue(engine.getAvailableWritableVolumes().isNotEmpty())
        } finally {
            prefs.setCustomDownloadDir(null)
        }

        // EuthopiarDownloadService: channel creation, FLAG_IMMUTABLE notification, FGS start, and guarded onTimeout on API 29-35
        val serviceController = Robolectric.buildService(EuthopiarDownloadService::class.java).create()
        val service = serviceController.get()
        val nm = app.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        assertNotNull(
            "Notification channel must be created on API ${Build.VERSION.SDK_INT}",
            nm.getNotificationChannel(EuthopiarDownloadService.CHANNEL_ID)
        )
        val notification = EuthopiarDownloadService.buildNotification(app, "Downloading", "50%", 50, false)
        assertNotNull(notification.contentIntent)
        val startIntent = Intent(app, EuthopiarDownloadService::class.java).apply {
            action = EuthopiarDownloadService.ACTION_START
        }
        service.onStartCommand(startIntent, 0, 1)
        // Must NEVER throw NoSuchMethodError on API 29-33, and must invoke guarded super.onTimeout on API 34/35
        service.onTimeout(1)
        service.onTimeout(1, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        serviceController.destroy()

        // EuthopiarDownloadJobService: outlined @RequiresApi(34) UIDT helper must never crash or throw VerifyError on API 29-33
        EuthopiarDownloadJobService.scheduleUidtJob(app, "dl_matrix_${Build.VERSION.SDK_INT}", 1024L * 1024L, wifiOnly = false)
        EuthopiarDownloadJobService.cancelUidtJob(app, "dl_matrix_${Build.VERSION.SDK_INT}")

        // AppUpdateManager.isValidApkArchive: exercises API 29-32 vs API 33+ PackageInfoFlags branch
        val updateManager = AppUpdateManager.getInstance(app)
        val corruptApk = tempFolder.newFile("corrupt_${Build.VERSION.SDK_INT}.apk").apply {
            writeBytes(byteArrayOf(0x00, 0x01, 0x02, 0x03))
        }
        val validator = AppUpdateManager::class.java.getDeclaredMethod("isValidApkArchive", File::class.java)
        validator.isAccessible = true
        val valid = validator.invoke(updateManager, corruptApk) as Boolean
        assertFalse("Corrupt APK must be rejected on API ${Build.VERSION.SDK_INT}", valid)
    }

    // -------------------------------------------------------------------------
    // 5. Loopback HTTP: TmdbBridge Static CDN, Disk Cache, Coalescing & 429 Backoff
    // -------------------------------------------------------------------------

    @Test
    fun loopbackHttpStaticCatalogDiskCacheQuotaBackoffAndCoalescingWorkAcrossApi29To35() = runBlocking {
        val hitCount = AtomicInteger(0)
        val bundleJson = """
            {
              "generatedAtMs": ${System.currentTimeMillis()},
              "rows": [
                {
                  "title": "Trending Movies",
                  "items": [
                    {
                      "id": "550",
                      "title": "Fight Club",
                      "url": "tmdb://550",
                      "posterUrl": "https://image.tmdb.org/t/p/w500/p.jpg",
                      "backdropUrl": "https://image.tmdb.org/t/p/w780/b.jpg",
                      "type": "MOVIE",
                      "year": 1999,
                      "rating": "8.4"
                    }
                  ],
                  "subtitle": "Static CDN"
                }
              ],
              "soapIds": ["999999"]
            }
        """.trimIndent()

        val server = LoopbackHttpServer { req ->
            if (req.path == "/home_global.json") {
                hitCount.incrementAndGet()
                Thread.sleep(80L) // widen window so concurrent callers coalesce
                LoopbackHttpResponse(200, bundleJson)
            } else {
                LoopbackHttpResponse(404, "{}")
            }
        }
        try {
            val diskRoot = tempFolder.newFolder("tmdb_disk_api_${Build.VERSION.SDK_INT}")
            TmdbBridge.clearCachesForTesting()
            TmdbBridge.initDiskCache(diskRoot)
            TmdbBridge.configureStaticCatalog("http://127.0.0.1:${server.port}")

            val client = DohDns.createOkHttpClient()
            // Fire 4 concurrent requests -> must coalesce into a single HTTP GET over loopback
            val results = (1..4).map {
                async { TmdbBridge.fetchHomeCatalog(client, ContentRegionPreset.GLOBAL) }
            }.awaitAll()

            assertEquals("Single-flight coalescing must collapse concurrent fetches to 1 HTTP call", 1, hitCount.get())
            results.forEach { rows ->
                assertEquals(1, rows.size)
                assertEquals("Fight Club", rows.first().items.first().title)
            }
            assertTrue(
                "Static home bundle must be persisted to disk cache",
                File(File(diskRoot, TmdbBridge.DISK_CACHE_DIR_NAME), "home_global.json").exists()
            )

            // 429 quota backoff guard
            assertFalse(TmdbBridge.isQuotaLimited())
            TmdbBridge.inspectResponseForQuotaLimit(
                url = "https://euthopiar-vault.sehgalvansh716.workers.dev/tmdb/3/movie/550",
                statusCode = 429,
                body = "rate limit exceeded"
            )
            assertTrue("Vault 429 must activate quota backoff", TmdbBridge.isQuotaLimited())
        } finally {
            server.close()
        }
    }

    // -------------------------------------------------------------------------
    // 6. Loopback HTTP: CatalogMediator, Circuit Breaker, IMDb, Fuzzy, Supabase, Trakt
    // -------------------------------------------------------------------------

    @Test
    fun loopbackHttpCatalogMediatorCircuitBreakerImdbFuzzyAndSyncApisWorkAcrossApi29To35() = runBlocking {
        val catalogHits = AtomicInteger(0)
        val failCatalog = AtomicInteger(0)
        val capturedSupabaseBody = AtomicReference<String>("")
        val traktAuthErrorMode = AtomicInteger(0)

        val server = LoopbackHttpServer { req ->
            when {
                req.path.startsWith("/addon/catalog/movie/") -> {
                    catalogHits.incrementAndGet()
                    if (failCatalog.get() == 1) {
                        LoopbackHttpResponse(503, """{"error":"overloaded"}""")
                    } else {
                        LoopbackHttpResponse(
                            200,
                            """{"metas":[{"id":"tt0137523","type":"movie","name":"Fight Club","poster":"https://img.example/fc.jpg","releaseInfo":"1999"}]}"""
                        )
                    }
                }
                req.path.startsWith("/addon/catalog/series/") -> {
                    catalogHits.incrementAndGet()
                    if (failCatalog.get() == 1) {
                        LoopbackHttpResponse(503, """{"error":"overloaded"}""")
                    } else {
                        LoopbackHttpResponse(
                            200,
                            """{"metas":[{"id":"tt0903747","type":"series","name":"Breaking Bad","poster":"https://img.example/bb.jpg","releaseInfo":"2008"}]}"""
                        )
                    }
                }
                req.path.startsWith("/imdb/") -> {
                    LoopbackHttpResponse(
                        200,
                        """{"d":[{"id":"tt0903747","l":"Breaking Bad","qid":"tvSeries","y":2008,"i":{"imageUrl":"https://m.media-amazon.com/images/M/test._V1_.jpg"}}]}"""
                    )
                }
                req.path == "/rest/v1/rpc/upsert_playback_history_batch" -> {
                    capturedSupabaseBody.set(req.body)
                    val parsed = Json.parseToJsonElement(req.body).jsonObject
                    val rows = parsed["p_rows"]?.jsonArray ?: JsonArray(emptyList())
                    LoopbackHttpResponse(200, rows.toString())
                }
                req.path == "/sync/watchlist" -> {
                    if (traktAuthErrorMode.get() == 1) {
                        LoopbackHttpResponse(401, """{"error":"invalid_grant"}""")
                    } else if (req.query.contains("page=1")) {
                        LoopbackHttpResponse(
                            status = 200,
                            body = """[{"id":1,"type":"movie","movie":{"title":"Inception","year":2010,"ids":{"trakt":16662,"tmdb":27205,"imdb":"tt1375666"}}}]""",
                            headers = mapOf(
                                "X-Pagination-Page-Count" to "2",
                                "X-Pagination-Limit" to "2"
                            )
                        )
                    } else {
                        LoopbackHttpResponse(
                            status = 200,
                            body = """[
                                {"id":1,"type":"movie","movie":{"title":"Inception","year":2010,"ids":{"trakt":16662,"tmdb":27205,"imdb":"tt1375666"}}},
                                {"id":2,"type":"show","show":{"title":"Severance","year":2022,"ids":{"trakt":180001,"tmdb":95396,"imdb":"tt11280740"}}}
                            ]""",
                            headers = mapOf(
                                "X-Pagination-Page-Count" to "2",
                                "X-Pagination-Limit" to "2"
                            )
                        )
                    }
                }
                else -> LoopbackHttpResponse(404, "{}")
            }
        }

        try {
            val port = server.port
            val httpClient = DohDns.createOkHttpClient()

            // A. CatalogMetadataMediator primary routing & circuit breaker over loopback HTTP
            val localAddon = ManagedAddon(
                manifestUrl = "http://127.0.0.1:$port/addon/manifest.json",
                manifest = AddonManifest(
                    id = "local.catalog",
                    name = "Local Catalog",
                    resources = listOf(
                        AddonResource("catalog", listOf("movie", "series")),
                        AddonResource("meta", listOf("movie", "series"))
                    ),
                    types = listOf("movie", "series"),
                    catalogs = listOf(
                        AddonCatalog("movie", "movies", "Movies", listOf(AddonExtraProperty("search"))),
                        AddonCatalog("series", "series", "Series", listOf(AddonExtraProperty("search")))
                    )
                ),
                enabled = true
            )
            val httpGet: suspend (String) -> AddonHttpResult = { url ->
                httpClient.newCall(Request.Builder().url(url).get().build()).execute().use { resp ->
                    AddonHttpResult(resp.code, resp.body?.string().orEmpty())
                }
            }
            val searchOk = CatalogMetadataMediator.searchPrimaryAddon("fight", listOf(localAddon), httpGet)
            assertTrue(searchOk.succeeded)
            assertEquals(2, searchOk.items.size)
            assertFalse(CatalogMetadataMediator.isPrimaryCircuitOpen())

            // Trip circuit breaker with HTTP 503 and verify short-circuit blocks extra network calls
            failCatalog.set(1)
            val failed = CatalogMetadataMediator.searchPrimaryAddon("fail_now", listOf(localAddon), httpGet)
            assertFalse(failed.succeeded)
            assertTrue("HTTP 503 must open CatalogMetadataMediator circuit breaker", CatalogMetadataMediator.isPrimaryCircuitOpen())
            val hitsWhenTripped = catalogHits.get()
            val shortCircuited = CatalogMetadataMediator.searchPrimaryAddon("blocked", listOf(localAddon), httpGet)
            assertFalse(shortCircuited.succeeded)
            assertEquals("Open circuit breaker must avoid further HTTP calls", hitsWhenTripped, catalogHits.get())

            // B. ImdbSuggestionClient + FuzzySearchMatcher over loopback HTTP
            val imdbResult = ImdbSuggestionClient.suggest("braking bad") { _ ->
                httpGet("http://127.0.0.1:$port/imdb/b/braking%20bad.json")
            }
            assertEquals(1, imdbResult.items.size)
            assertEquals("tt0903747", imdbResult.items.first().id)
            assertTrue(FuzzySearchMatcher.matches("Breaking Bad", "braking bad"))

            // C. SupabaseRestClient uniform PostgREST batch serialization + accepted set parsing
            val baseSupabaseUrl = "http://127.0.0.1:$port"
            val authClient = SupabaseAuthClient(baseSupabaseUrl, "anon-key", httpClient)
            val session = SupabaseSession(
                accessToken = "valid-access-token",
                refreshToken = "refresh-token",
                expiresIn = 3600L,
                expiresAtMs = System.currentTimeMillis() + 3_600_000L,
                userId = "u1",
                email = "tv@euthopiar.test",
                displayName = "TV User",
                avatarUrl = null
            )
            val authenticator = SupabaseTokenAuthenticator(
                authClient = authClient,
                sessionProvider = { session },
                onSessionRefreshed = {},
                onSessionExpired = {}
            )
            val restClient = SupabaseRestClient(baseSupabaseUrl, "anon-key", authenticator, httpClient)
            val rowMovie = CloudPlaybackItem(
                userId = "u1",
                profileId = "default_user",
                provider = "tmdb",
                mediaId = "550",
                title = "Fight Club",
                updatedAt = "2026-01-01T00:00:00Z"
            )
            val rowEpisode = CloudPlaybackItem(
                userId = "u1",
                profileId = "default_user",
                provider = "tmdb",
                mediaId = "1396_s1_e1",
                title = "Breaking Bad",
                episodeTitle = "Pilot",
                seasonNumber = 1,
                episodeNumber = 1,
                posterUrl = "https://img.example/bb.jpg",
                updatedAt = "2026-01-01T00:00:00Z"
            )
            val accepted = restClient.upsertPlaybackBatchWithAccepted(listOf(rowMovie, rowEpisode)).getOrThrow()
            assertEquals(setOf("default_user|tmdb|550", "default_user|tmdb|1396_s1_e1"), accepted)
            val sentPayload = Json.parseToJsonElement(capturedSupabaseBody.get()).jsonObject
            val sentRows = sentPayload["p_rows"]!!.jsonArray
            assertEquals(2, sentRows.size)
            val keys0 = (sentRows[0] as JsonObject).keys
            val keys1 = (sentRows[1] as JsonObject).keys
            assertEquals("PostgREST batch elements must share identical key sets (PGRST102 fix)", keys0, keys1)
            assertFalse("updated_at must be stripped from PostgREST write payloads", "updated_at" in keys0)

            // D. TraktClient pagination + dedup + 401 TraktHttpException short-circuit over loopback HTTP
            val traktLoopbackClient = httpClient.newBuilder()
                .addInterceptor { chain ->
                    val orig = chain.request()
                    val redirectedUrl = orig.url.newBuilder()
                        .scheme("http")
                        .host("127.0.0.1")
                        .port(port)
                        .build()
                    chain.proceed(orig.newBuilder().url(redirectedUrl).build())
                }
                .build()
            val traktClient = TraktClient(clientId = "test_client_id", httpClient = traktLoopbackClient)
            val paginated = traktClient.getWatchlistPaginated("trakt-tok", pageLimit = 2, maxPages = 5).getOrThrow()
            assertFalse(paginated.isTruncated)
            assertEquals("Duplicate item across pages must be deduplicated", 2, paginated.items.size)

            traktAuthErrorMode.set(1)
            val unauthorized = traktClient.getWatchlistPaginated("expired-tok")
            assertTrue(unauthorized.isFailure)
            val ex = unauthorized.exceptionOrNull()
            assertTrue("Expected TraktHttpException(401), got $ex", ex is TraktClient.TraktHttpException && ex.code == 401)
        } finally {
            server.close()
        }
    }

    // -------------------------------------------------------------------------
    // 7. Loopback HTTP Range Probe, JsPluginStorage Migration & StreamParser
    // -------------------------------------------------------------------------

    @Test
    fun loopbackHttpStreamSeekabilityJsPluginStorageAndStreamParserWorkAcrossApi29To35() = runBlocking {
        val server = LoopbackHttpServer { req ->
            val hasRange = req.headers.keys.any { it.equals("range", ignoreCase = true) }
            when (req.path) {
                "/seekable.mp4" -> {
                    if (hasRange) {
                        LoopbackHttpResponse(
                            status = 206,
                            body = "ok",
                            contentType = "video/mp4",
                            headers = mapOf(
                                "Accept-Ranges" to "bytes",
                                "Content-Range" to "bytes 0-1/100000"
                            )
                        )
                    } else {
                        LoopbackHttpResponse(200, "full", contentType = "video/mp4")
                    }
                }
                "/cloud.mkv" -> LoopbackHttpResponse(200, "no-range-cloud-body", contentType = "video/x-matroska")
                else -> LoopbackHttpResponse(404, "")
            }
        }
        try {
            val port = server.port
            val client = DohDns.createOkHttpClient()

            // Real HTTP Range: bytes=0-1 probe -> SEEKABLE
            val seekableReq = Request.Builder()
                .url("http://127.0.0.1:$port/seekable.mp4")
                .header("Range", "bytes=0-1")
                .get()
                .build()
            val seekableStatus = client.newCall(seekableReq).execute().use { resp ->
                SmartStreamSelection.evaluateHttpSeekability(
                    statusCode = resp.code,
                    acceptRangesHeader = resp.header("Accept-Ranges"),
                    contentRangeHeader = resp.header("Content-Range"),
                    contentTypeHeader = resp.header("Content-Type"),
                    finalUrl = resp.request.url.toString(),
                    wasRangeGet = true
                )
            }
            assertEquals(SeekabilityStatus.SEEKABLE, seekableStatus)

            // Real HTTP Range: bytes=0-1 probe returning 200 without ranges -> NON_SEEKABLE_CLOUD
            val cloudReq = Request.Builder()
                .url("http://127.0.0.1:$port/cloud.mkv")
                .header("Range", "bytes=0-1")
                .get()
                .build()
            val cloudStatus = client.newCall(cloudReq).execute().use { resp ->
                SmartStreamSelection.evaluateHttpSeekability(
                    statusCode = resp.code,
                    acceptRangesHeader = resp.header("Accept-Ranges"),
                    contentRangeHeader = resp.header("Content-Range"),
                    contentTypeHeader = resp.header("Content-Type"),
                    finalUrl = resp.request.url.toString(),
                    wasRangeGet = true
                )
            }
            assertEquals(SeekabilityStatus.NON_SEEKABLE_CLOUD, cloudStatus)

            // JsPluginStorage streaming migration keeps scrapers.json compact & strips inline JS payload
            val pluginsRoot = File(app.filesDir, "plugins").apply {
                deleteRecursively()
                mkdirs()
            }
            val repoUrl = "https://example.com/matrix-manifest.json"
            val repoId = computeCanonicalRepoId(repoUrl)
            val marker = "API_${Build.VERSION.SDK_INT}_PAYLOAD_" + "z".repeat(2048)
            val legacy = listOf(
                PluginScraper(
                    id = "$repoId:provider",
                    repositoryUrl = repoUrl,
                    repoId = repoId,
                    name = "MatrixProvider",
                    version = "1.0.0",
                    filename = "provider.js",
                    code = "function getStreams() { return '$marker'; }"
                )
            )
            val scrapersFile = File(pluginsRoot, "scrapers.json")
            scrapersFile.writeText(Json { prettyPrint = true }.encodeToString(legacy))

            val storage = JsPluginStorage(app)
            storage.initialize()
            assertTrue(storage.scrapersFlow.value.first { it.id == "$repoId:provider" }.code.contains(marker))
            assertFalse("scrapers.json must strip inline JS code", scrapersFile.readText().contains(marker))
            assertTrue(File(File(pluginsRoot, repoId), "provider.js").readText().contains(marker))

            // StreamParser structured audio, sequential flag, and delimited container tag parsing
            val parsedStreams = StreamParser.parse(
                payload = """
                    {
                      "streams": [
                        {
                          "name": "NetOut • 1080p • HLS •",
                          "title": "Dual Audio • Hindi / English",
                          "url": "https://cdn.example.com/opaque/stream",
                          "isSequential": true,
                          "audio": {
                            "isMulti": true,
                            "languages": ["hin", "eng"]
                          }
                        }
                      ]
                    }
                """.trimIndent(),
                addonName = "NetOut",
                addonId = "netout"
            )
            assertEquals(1, parsedStreams.size)
            val item = parsedStreams.first()
            assertEquals(StreamContainer.HLS, item.container)
            assertTrue(item.isMultiAudio)
            assertTrue(item.isSequential)
            assertTrue(item.audioLanguages.any { it.equals("HIN", ignoreCase = true) || it.equals("hi", ignoreCase = true) })
        } finally {
            server.close()
        }
    }

    // -------------------------------------------------------------------------
    // 8. Player Engine, AudioDSP, Extractors, TV Ecosystem & API Boundary Guards
    // -------------------------------------------------------------------------

    @androidx.annotation.OptIn(UnstableApi::class)
    @Test
    fun playerEngineDspExtractorsTvEcosystemAndApiBoundaryGuardsWorkAcrossApi29To35() = runBlocking {
        // PlayerExoConfigHelper memoryClass heap clamp & 1..8ch mixing processor
        val loadControl = PlayerExoConfigHelper.createAdaptiveLoadControl(app, bufferMb = 100)
        assertNotNull(loadControl)
        val mixer = PlayerExoConfigHelper.createChannelMixingAudioProcessor()
        assertNotNull(mixer)

        // VideoDecoderSelectorPolicy ordering
        val ordered = VideoDecoderSelectorPolicy.orderVideoCodecs(
            candidates = listOf("c2.qti.avc.decoder", "c2.android.avc.decoder"),
            mode = VideoDecoderMode.SOFTWARE,
            isSoftware = { VideoDecoderSelectorPolicy.isSoftwareCodecName(it) }
        )
        assertEquals(listOf("c2.android.avc.decoder", "c2.qti.avc.decoder"), ordered)

        // AudioDspManager lazy AudioFX init & release across API 29-35
        val dsp = AudioDspManager(app)
        dsp.setAudioSessionId(42) // DSP OFF -> lazy no-op
        dsp.updateParameters(boostLevel = DialogueBoostLevel.MEDIUM, nightModeDrc = true, volumeBoostDb = 4.0f)
        dsp.updateParameters(boostLevel = DialogueBoostLevel.OFF, nightModeDrc = false, volumeBoostDb = 0.0f)
        dsp.release()

        // SeekableExtractorsFactory sniffing & SeekMap guard + SessionResumeGuard invariants
        val tsFile = tempFolder.newFile("probe_${Build.VERSION.SDK_INT}.bin").apply {
            val bytes = ByteArray(188 * 2)
            bytes[0] = 0x47
            bytes[188] = 0x47
            writeBytes(bytes)
        }
        assertEquals(com.euthopiar.ui.player.ContainerType.TS, sniffContainer(tsFile))
        assertFalse(isGenuineSeekMap(SeekMap.Unseekable(60_000_000L), 1_000_000L))
        assertTrue(
            isGenuineSeekMap(
                object : SeekMap {
                    override fun isSeekable() = true
                    override fun getDurationUs() = 60_000_000L
                    override fun getSeekPoints(timeUs: Long) = SeekMap.SeekPoints(SeekPoint(timeUs, if (timeUs > 0) 4096L else 0L))
                },
                500_000L
            )
        )

        val guard = SessionResumeGuard()
        guard.beginSession(savedPositionMs = 25 * 60_000L, savedDurationMs = 45 * 60_000L, metadataDurationMs = 45 * 60_000L)
        guard.onSeekClampedByEngine(actualPositionMs = 3_000L)
        assertEquals(ResumeGuardPhase.BLOCKED_UNSEEKABLE, guard.phase)
        assertFalse(guard.canPersistProgress(3_000L))

        // TV Ecosystem pairing + command dispatch across API 29-35
        val companionMgr = TvEcosystemCompanionManager.getInstance(app)
        companionMgr.ensureMetadataLoaded()
        companionMgr.regeneratePin()
        val pin = companionMgr.uiState.value.pairingPin
        TvEcosystemBridge.setCompanionSettingsVisible(true)
        assertTrue(companionMgr.handlePairAttempt(pin, "Phone API ${Build.VERSION.SDK_INT}", "127.0.0.1") is TvMobileCompanionServer.PairResult.Accepted)

        val seekObserved = AtomicLong(-1L)
        val keysObserved = mutableListOf<Int>()
        val controller = Robolectric.buildActivity(MatrixRecordingActivity::class.java).setup()
        try {
            val activity = controller.get().also { it.onKey = { code -> keysObserved.add(code) } }
            TvEcosystemBridge.attachActivity(activity)
            TvEcosystemBridge.registerPlayerCallbacks(
                onPlay = {},
                onPause = {},
                onStop = {},
                onSeekRelative = {},
                onPrevEpisode = {},
                onNextEpisode = {},
                onSeekTo = { seekObserved.set(it) }
            )
            TvEcosystemBridge.dispatchRemoteCommand(app, TvRemoteCommand(command = "seek_to", valueMs = 42_000L))
            TvEcosystemBridge.dispatchRemoteCommand(app, TvRemoteCommand(command = "menu"))
            Shadows.shadowOf(app.mainLooper).idle()
            assertEquals(42_000L, seekObserved.get())
            assertTrue(KeyEvent.KEYCODE_MENU in keysObserved)
            TvEcosystemBridge.detachActivity(activity)
        } finally {
            controller.pause().stop().destroy()
        }

        // Verify Android API boundary invariants explicitly
        val expectedHardwareBlurTier = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        assertEquals(Build.VERSION.SDK_INT >= 31, expectedHardwareBlurTier)
        val expectedPostNotificationsRuntimeGate = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        assertEquals(Build.VERSION.SDK_INT >= 33, expectedPostNotificationsRuntimeGate)
    }

    // -------------------------------------------------------------------------
    // Minimal Pure-Java HTTP/1.1 Loopback Server (zero external dependencies)
    // -------------------------------------------------------------------------

    private data class LoopbackHttpRequest(
        val method: String,
        val path: String,
        val query: String,
        val headers: Map<String, String>,
        val body: String
    )

    private data class LoopbackHttpResponse(
        val status: Int,
        val body: String,
        val contentType: String = "application/json; charset=utf-8",
        val headers: Map<String, String> = emptyMap()
    )

    private class LoopbackHttpServer(
        private val handler: (LoopbackHttpRequest) -> LoopbackHttpResponse
    ) : AutoCloseable {
        private val serverSocket = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1"))
        private val running = AtomicBoolean(true)
        private val executor = Executors.newCachedThreadPool()

        val port: Int get() = serverSocket.localPort

        init {
            executor.submit {
                while (running.get() && !serverSocket.isClosed) {
                    val socket = try {
                        serverSocket.accept()
                    } catch (_: Exception) {
                        break
                    }
                    executor.submit { handleClient(socket) }
                }
            }
        }

        private fun handleClient(socket: java.net.Socket) {
            socket.use { sock ->
                sock.soTimeout = 5_000
                val input = BufferedInputStream(sock.getInputStream())
                val requestLine = readLineAscii(input) ?: return
                val parts = requestLine.split(" ")
                if (parts.size < 2) return
                val method = parts[0]
                val uri = runCatching { URI(parts[1]) }.getOrNull()
                val path = uri?.path ?: parts[1].substringBefore('?')
                val query = uri?.rawQuery ?: parts[1].substringAfter('?', "")

                val headers = LinkedHashMap<String, String>()
                while (true) {
                    val line = readLineAscii(input) ?: break
                    if (line.isEmpty()) break
                    val idx = line.indexOf(':')
                    if (idx > 0) {
                        headers[line.substring(0, idx).trim().lowercase()] = line.substring(idx + 1).trim()
                    }
                }

                val contentLength = headers["content-length"]?.toIntOrNull() ?: 0
                val bodyBytes = if (contentLength > 0) {
                    val buf = ByteArray(contentLength)
                    var read = 0
                    while (read < contentLength) {
                        val n = input.read(buf, read, contentLength - read)
                        if (n <= 0) break
                        read += n
                    }
                    buf.copyOf(read)
                } else {
                    ByteArray(0)
                }

                val resp = try {
                    handler(LoopbackHttpRequest(method, path, query, headers, String(bodyBytes, Charsets.UTF_8)))
                } catch (t: Throwable) {
                    LoopbackHttpResponse(500, t.message ?: "internal error")
                }

                val respBytes = resp.body.toByteArray(Charsets.UTF_8)
                val reason = when (resp.status) {
                    200 -> "OK"
                    206 -> "Partial Content"
                    401 -> "Unauthorized"
                    404 -> "Not Found"
                    503 -> "Service Unavailable"
                    else -> "Status"
                }
                val head = buildString {
                    append("HTTP/1.1 ${resp.status} $reason\r\n")
                    append("Content-Type: ${resp.contentType}\r\n")
                    append("Content-Length: ${respBytes.size}\r\n")
                    append("Connection: close\r\n")
                    for ((k, v) in resp.headers) {
                        append("$k: $v\r\n")
                    }
                    append("\r\n")
                }
                val out = sock.getOutputStream()
                out.write(head.toByteArray(Charsets.US_ASCII))
                out.write(respBytes)
                out.flush()
            }
        }

        private fun readLineAscii(input: BufferedInputStream): String? {
            val baos = ByteArrayOutputStream()
            var prev = -1
            while (true) {
                val b = input.read()
                if (b == -1) {
                    return if (baos.size() == 0) null else baos.toString("ISO-8859-1")
                }
                if (b == '\n'.code) {
                    val bytes = baos.toByteArray()
                    val len = if (prev == '\r'.code && bytes.isNotEmpty()) bytes.size - 1 else bytes.size
                    return String(bytes, 0, len, Charsets.ISO_8859_1)
                }
                baos.write(b)
                prev = b
            }
        }

        override fun close() {
            running.set(false)
            runCatching { serverSocket.close() }
            executor.shutdownNow()
        }
    }

    private class MatrixRecordingActivity : android.app.Activity() {
        var onKey: ((Int) -> Unit)? = null

        override fun dispatchKeyEvent(event: KeyEvent): Boolean {
            if (event.action == KeyEvent.ACTION_UP) {
                onKey?.invoke(event.keyCode)
            }
            return true
        }
    }
}
