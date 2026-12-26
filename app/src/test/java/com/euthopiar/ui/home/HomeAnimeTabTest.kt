package com.euthopiar.ui.home

import com.euthopiar.core.model.CatalogRow
import com.euthopiar.core.model.MediaItem
import com.euthopiar.core.model.MediaType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeAnimeTabTest {

    @Test
    fun computeHomeTabs_alwaysIncludesAnimeAfterTvShows() {
        val movieRow = CatalogRow(
            title = "Trending Movies",
            items = listOf(MediaItem(id = "1", title = "Dune", url = "tmdb://1", posterUrl = null, type = MediaType.MOVIE))
        )
        val tvRow = CatalogRow(
            title = "Popular TV Shows",
            items = listOf(MediaItem(id = "2", title = "Severance", url = "tmdb://2", posterUrl = null, type = MediaType.TV_SERIES))
        )

        val tabs = computeHomeTabs(listOf(movieRow, tvRow))

        assertEquals(
            listOf(
                HomeFilterTab.ALL,
                HomeFilterTab.MOVIES,
                HomeFilterTab.TV_SHOWS,
                HomeFilterTab.ANIME,
                HomeFilterTab.TRENDING
            ),
            tabs
        )
        assertTrue(HomeFilterTab.ANIME in tabs)
    }

    @Test
    fun classifyCatalogItem_placesAnimeMoviesInAnimeAndRegularMoviesInMovies() {
        val animeSeries = MediaItem(id = "10", title = "Frieren", url = "tmdb://10", posterUrl = null, type = MediaType.ANIME)
        val animeFilm = MediaItem(id = "11", title = "Spirited Away", url = "tmdb://11", posterUrl = null, type = MediaType.MOVIE)
        val regularFilm = MediaItem(id = "12", title = "Oppenheimer", url = "tmdb://12", posterUrl = null, type = MediaType.MOVIE)

        assertEquals(HomeFilterTab.ANIME, classifyCatalogItem(animeSeries, "Trending Anime Series"))
        assertEquals(HomeFilterTab.ANIME, classifyCatalogItem(animeFilm, "Popular Anime Movies"))
        assertEquals(HomeFilterTab.MOVIES, classifyCatalogItem(regularFilm, "Popular Movies"))
    }

    @Test
    fun isHeroEligible_blocksOver100EpisodeSeriesAndSoapsAcrossAllRegions() {
        val over100 = MediaItem(
            id = "301", title = "Long Serial", url = "tmdb://301", posterUrl = "p", backdropUrl = "b",
            type = MediaType.TV_SERIES, episodeCount = 101
        )
        val hugeSerial = MediaItem(
            id = "302", title = "Mega Soap", url = "tmdb://302", posterUrl = "p", backdropUrl = "b",
            type = MediaType.TV_SERIES, episodeCount = 500
        )
        val exact100 = MediaItem(
            id = "303", title = "Limit Series", url = "tmdb://303", posterUrl = "p", backdropUrl = "b",
            type = MediaType.TV_SERIES, episodeCount = 100
        )
        val limited24 = MediaItem(
            id = "304", title = "Prestige Mini", url = "tmdb://304", posterUrl = "p", backdropUrl = "b",
            type = MediaType.TV_SERIES, episodeCount = 24
        )
        val soapGenre = MediaItem(
            id = "305", title = "Daily Drama", url = "tmdb://305", posterUrl = "p", backdropUrl = "b",
            type = MediaType.TV_SERIES, genres = listOf("Drama", "Soap")
        )
        val soapFlagged = MediaItem(
            id = "306", title = "Flagged Serial", url = "tmdb://306", posterUrl = "p", backdropUrl = "b",
            type = MediaType.TV_SERIES
        )

        assertFalse(isHeroEligible(over100, isSoapCheck = { false }))
        assertFalse(isHeroEligible(hugeSerial, isSoapCheck = { false }))
        assertTrue(isHeroEligible(exact100, isSoapCheck = { false }))
        assertTrue(isHeroEligible(limited24, isSoapCheck = { false }))
        assertFalse(isHeroEligible(soapGenre, isSoapCheck = { false }))
        assertFalse(isHeroEligible(soapFlagged, isSoapCheck = { it.id == "306" }))
    }

    @Test
    fun buildHeroItemsForTab_producesDedicatedCategoryHeroesForAllFiveTabs() {
        val m1 = MediaItem(id = "1", title = "Movie One", url = "tmdb://1", posterUrl = "p1", backdropUrl = "b1", type = MediaType.MOVIE, logoUrl = "l1")
        val m2 = MediaItem(id = "2", title = "Movie Two", url = "tmdb://2", posterUrl = "p2", backdropUrl = "b2", type = MediaType.MOVIE, logoUrl = "l2")
        val tvGood = MediaItem(id = "3", title = "Prestige Series", url = "tmdb://3", posterUrl = "p3", backdropUrl = "b3", type = MediaType.TV_SERIES, episodeCount = 10, logoUrl = "l3")
        val tvOver100 = MediaItem(id = "4", title = "Daily Soap 500", url = "tmdb://4", posterUrl = "p4", backdropUrl = "b4", type = MediaType.TV_SERIES, episodeCount = 500, logoUrl = "l4")
        val anime1 = MediaItem(id = "5", title = "Frieren", url = "tmdb://5", posterUrl = "p5", backdropUrl = "b5", type = MediaType.ANIME, episodeCount = 28, logoUrl = "l5")
        val trend1 = MediaItem(id = "6", title = "Trending Pick", url = "tmdb://6", posterUrl = "p6", backdropUrl = "b6", type = MediaType.MOVIE, logoUrl = "l6")

        val trendingRow = CatalogRow("Trending Today", listOf(trend1, m1), eyebrow = "TRENDING")
        val movieRow = CatalogRow("Popular Movies", listOf(m1, m2))
        val tvRow = CatalogRow("Popular Web Series", listOf(tvGood, tvOver100))
        val animeRow = CatalogRow("Trending Anime Series", listOf(anime1))
        val allRows = listOf(trendingRow, movieRow, tvRow, animeRow)

        val moviesHero = buildHeroItemsForTab(HomeFilterTab.MOVIES, listOf(movieRow), emptyList(), seed = 42L, isSoapCheck = { false })
        val tvHero = buildHeroItemsForTab(HomeFilterTab.TV_SHOWS, listOf(tvRow), emptyList(), seed = 42L, isSoapCheck = { false })
        val animeHero = buildHeroItemsForTab(HomeFilterTab.ANIME, listOf(animeRow), emptyList(), seed = 42L, isSoapCheck = { false })
        val trendingHero = buildHeroItemsForTab(HomeFilterTab.TRENDING, listOf(trendingRow), emptyList(), seed = 42L, isSoapCheck = { false })
        val allHero = buildHeroItemsForTab(HomeFilterTab.ALL, allRows, emptyList(), seed = 42L, isSoapCheck = { false })

        assertTrue(moviesHero.isNotEmpty())
        assertTrue(moviesHero.all { it.type == MediaType.MOVIE })

        assertEquals(listOf("3"), tvHero.map { it.id })
        assertTrue(tvHero.all { it.type == MediaType.TV_SERIES && (it.episodeCount ?: 0) <= MAX_HERO_EPISODE_COUNT })

        assertEquals(listOf("5"), animeHero.map { it.id })
        assertTrue(animeHero.all { it.type == MediaType.ANIME })

        assertTrue(trendingHero.any { it.id == "6" })
        assertTrue(trendingHero.all { it.id in setOf("6", "1") })

        assertFalse(allHero.any { it.id == "4" })
        assertTrue(allHero.size >= 4)
    }
}
