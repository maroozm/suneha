package `in`.suneha.app

import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.ui.filterNotices
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class NoticeFilteringTest {
    private val today = LocalDate.of(2026, 12, 29)

    private fun notice(
        id: String,
        category: String = "advertisement",
        applyEndDate: String? = null,
        title: String = "Notice $id",
        summary: String = "Summary $id",
        rawTitle: String = "Raw $id",
        advtNumber: String? = null,
        departments: List<String> = emptyList(),
        qualifications: List<String> = emptyList(),
    ) = NoticeItem(
        id = id,
        siteKey = "jkssb",
        sourceId = "jkssb_whatsnew",
        officialUrl = "https://jkssb.nic.in/Pdf/$id.pdf",
        rawTitle = rawTitle,
        category = category,
        advtNumber = advtNumber,
        applyEndDate = applyEndDate,
        departments = departments,
        qualifications = qualifications,
        notificationTitle = title,
        oneLineSummary = summary,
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
}
