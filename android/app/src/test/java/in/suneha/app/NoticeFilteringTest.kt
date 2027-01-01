package `in`.suneha.app

import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.computeSubscribedSiteFilter
import `in`.suneha.app.ui.filterBySubscribedWebsites
import `in`.suneha.app.ui.filterNotices
import `in`.suneha.app.ui.parseDiscoveredAtEpochMillis
import `in`.suneha.app.ui.resolveVisibleSavedNotices
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.LocalDate

class NoticeFilteringTest {
    private val today = LocalDate.of(2026, 12, 29)

    private fun notice(
        id: String,
        siteKey: String = "jkssb",
        category: String = "advertisement",
        applyEndDate: String? = null,
        title: String = "Notice $id",
        summary: String = "Summary $id",
        rawTitle: String = "Raw $id",
        advtNumber: String? = null,
        departments: List<String> = emptyList(),
        qualifications: List<String> = emptyList(),
        discoveredAt: String = "2026-12-28T10:00:00Z",
    ) = NoticeItem(
        id = id,
        siteKey = siteKey,
        sourceId = "${siteKey}_whatsnew",
        officialUrl = "https://$siteKey.nic.in/Pdf/$id.pdf",
        rawTitle = rawTitle,
        category = category,
        advtNumber = advtNumber,
        applyEndDate = applyEndDate,
        departments = departments,
        qualifications = qualifications,
        notificationTitle = title,
        oneLineSummary = summary,
        discoveredAt = discoveredAt,
    )

    private val sampleNotices = listOf(
        notice(
            id = "advt-1",
            category = "advertisement",
            applyEndDate = "2027-01-10",
            title = "JKSSB Constable Posts",
            advtNumber = "17 of 2026",
            departments = listOf("Home Department"),
            qualifications = listOf("10+2 Science"),
        ),
        notice(
            id = "ext-1",
            category = "date_extension",
            applyEndDate = "2026-12-29",
            title = "Date Extension Notice",
        ),
        notice(
            id = "sel-1",
            category = "selection_list",
            title = "Provisional Selection List",
        ),
        notice(
            id = "wait-1",
            category = "waiting_list",
            title = "Waiting List Update",
        ),
        notice(
            id = "res-1",
            category = "result",
            title = "CBT Result",
        ),
        notice(
            id = "exam-1",
            category = "exam_update",
            applyEndDate = "2026-12-20",
            title = "OMR Exam Schedule",
        ),
        notice(
            id = "admit-1",
            category = "admit_card",
            title = "Admit Card Out",
        ),
        notice(
            id = "key-1",
            category = "answer_key",
            title = "Tentative Answer Key",
        ),
        notice(
            id = "dv-1",
            category = "dv_notice",
            title = "Document Verification",
        ),
    )

    @Test
    fun categoryFiltersGroupExpectedNoticeTypes() {
        val ids = { f: String -> filterNotices(sampleNotices, f, "", setOf("sel-1", "dv-1"), today).map { it.id } }

        assertEquals(sampleNotices.map { it.id }, ids("all"))
        assertEquals(listOf("advt-1", "ext-1"), ids("advertisement"))
        assertEquals(listOf("sel-1", "wait-1", "res-1"), ids("selection"))
        assertEquals(listOf("exam-1", "admit-1", "key-1", "dv-1"), ids("exam"))
        assertEquals(listOf("advt-1", "ext-1"), ids("open"))
        assertEquals(listOf("sel-1", "dv-1"), ids("saved"))
    }

    @Test
    fun searchMatchesCaseInsensitivelyAcrossMetadataAndCombinesWithFilter() {
        assertEquals(
            listOf("advt-1"),
            filterNotices(sampleNotices, "all", "  10+2 science ", emptySet(), today).map { it.id },
        )
        assertEquals(
            listOf("advt-1"),
            filterNotices(sampleNotices, "open", "17 of 2026", emptySet(), today).map { it.id },
        )
        assertEquals(
            listOf("advt-1"),
            filterNotices(sampleNotices, "advertisement", "home department", emptySet(), today).map { it.id },
        )
        assertEquals(
            emptyList<String>(),
            filterNotices(sampleNotices, "selection", "home department", emptySet(), today).map { it.id },
        )
    }

    @Test
    fun inboxStartsCleanAndOnlyShowsPostBaselineUnreadNoticesFromSubscribedWebsites() {
        val baselineMs = Instant.parse("2027-01-01T10:00:00Z").toEpochMilli()
        val oldHistorical = notice(
            id = "old-1",
            siteKey = "jkssb",
            discoveredAt = "2026-12-15T08:00:00Z",
        )
        val atBaseline = notice(
            id = "base-1",
            siteKey = "jkssb",
            discoveredAt = "2027-01-01T10:00:00Z",
        )
        val newJkssb = notice(
            id = "new-jkssb",
            siteKey = "jkssb",
            discoveredAt = "2027-01-01T10:05:00Z",
        )
        val newJkpsc = notice(
            id = "new-jkpsc",
            siteKey = "jkpsc",
            discoveredAt = "2027-01-01T10:06:00Z",
        )
        val pushPendingClockSkew = notice(
            id = "push-skew",
            siteKey = "jkssb",
            discoveredAt = "2027-01-01T09:59:55Z",
        )
        val allNotices = listOf(newJkpsc, newJkssb, pushPendingClockSkew, atBaseline, oldHistorical)

        // 1) Before baseline initialization (cold first open): zero unread
        val uninitializedPrefs = UserPreferences(inboxBaselineEpochMillis = 0L)
        assertTrue(uninitializedPrefs.unreadNotices(allNotices).isEmpty())

        // 2) Right after first launch (only pre-existing notices exist): zero unread even without readNoticeIds
        val firstLaunchPrefs = UserPreferences(inboxBaselineEpochMillis = baselineMs)
        assertTrue(firstLaunchPrefs.unreadNotices(listOf(atBaseline, oldHistorical)).isEmpty())

        // 3) New arrivals after baseline (and live FCM pending arrival) appear in unread inbox
        val withLiveArrivals = UserPreferences(
            inboxBaselineEpochMillis = baselineMs,
            pendingInboxIds = setOf("push-skew"),
        )
        assertEquals(
            listOf("new-jkpsc", "new-jkssb", "push-skew"),
            withLiveArrivals.unreadNotices(allNotices).map { it.id },
        )

        // 4) Opening a notice (marking it read) removes it from the notification panel
        val afterOpeningJkssb = withLiveArrivals.copy(
            readNoticeIds = setOf("new-jkssb", "push-skew"),
            pendingInboxIds = emptySet(),
        )
        assertEquals(
            listOf("new-jkpsc"),
            afterOpeningJkssb.unreadNotices(allNotices).map { it.id },
        )

        // 5) Unsubscribing from JKPSC hides its unread notices too
        val afterUnsubscribingJkpsc = afterOpeningJkssb.copy(
            mutedAlertSites = setOf("jkpsc"),
        )
        assertTrue(afterUnsubscribingJkpsc.unreadNotices(allNotices).isEmpty())
    }

    @Test
    fun parseDiscoveredAtHandlesIsoAndSqliteUtcTimestamps() {
        val expected = Instant.parse("2027-01-01T12:30:45Z").toEpochMilli()
        assertEquals(expected, parseDiscoveredAtEpochMillis("2027-01-01T12:30:45Z"))
        assertEquals(expected, parseDiscoveredAtEpochMillis("2027-01-01T18:00:45+05:30"))
        assertEquals(expected, parseDiscoveredAtEpochMillis("2027-01-01 12:30:45"))
        assertNull(parseDiscoveredAtEpochMillis(""))
        assertNull(parseDiscoveredAtEpochMillis("not-a-date"))
    }

    @Test
    fun unsubscribingWebsiteHidesFeedSavedAndComputesExactApiSiteFilters() {
        val ssb = notice(id = "ssb-1", siteKey = "jkssb")
        val psc = notice(id = "psc-1", siteKey = "JKPSC")
        val ku = notice(id = "ku-1", siteKey = "ku")
        val mixed = listOf(ssb, psc, ku)

        assertEquals(
            listOf("ssb-1", "ku-1"),
            filterBySubscribedWebsites(mixed, setOf("jkpsc")).map { it.id },
        )
        assertEquals(
            listOf("ssb-1", "ku-1"),
            filterNotices(mixed, "all", "", emptySet(), today, mutedSites = setOf("jkpsc")).map { it.id },
        )

        // Saved notices hide unsubscribed portals while preserving bookmarks if re-subscribed
        val bookmarked = setOf("ssb-1", "psc-1")
        assertEquals(
            listOf("ssb-1"),
            resolveVisibleSavedNotices(
                savedNotices = listOf(ssb, psc),
                feedNotices = mixed,
                searchResults = emptyList(),
                bookmarkedIds = bookmarked,
                mutedSites = setOf("jkpsc"),
            ).map { it.id },
        )
        assertEquals(
            listOf("ssb-1", "psc-1"),
            resolveVisibleSavedNotices(
                savedNotices = listOf(ssb, psc),
                feedNotices = mixed,
                searchResults = emptyList(),
                bookmarkedIds = bookmarked,
                mutedSites = emptySet(),
            ).map { it.id },
        )

        // API query parameter resolution across 0, 1, 2, and 3+ websites
        val allSubscribed = computeSubscribedSiteFilter(
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = emptySet(),
        )
        assertFalse(allSubscribed.noneSubscribed)
        assertNull(allSubscribed.apiSiteParam)

        val oneMutedOfTwo = computeSubscribedSiteFilter(
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = setOf("jkpsc"),
            selectedPortal = "jkpsc",
        )
        assertFalse(oneMutedOfTwo.noneSubscribed)
        assertNull(oneMutedOfTwo.activePortal)
        assertEquals("jkssb", oneMutedOfTwo.apiSiteParam)

        val oneMutedOfThree = computeSubscribedSiteFilter(
            knownSites = setOf("jkssb", "jkpsc", "ku"),
            mutedSites = setOf("jkpsc"),
        )
        assertFalse(oneMutedOfThree.noneSubscribed)
        assertEquals("jkssb,ku", oneMutedOfThree.apiSiteParam)

        val allMuted = computeSubscribedSiteFilter(
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = setOf("jkssb", "jkpsc"),
        )
        assertTrue(allMuted.noneSubscribed)
        assertTrue(allMuted.subscribedSites.isEmpty())
        assertNull(allMuted.apiSiteParam)
    }
}
