package `in`.suneha.app

import androidx.compose.ui.graphics.Color
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.data.model.OfficialSource
import `in`.suneha.app.data.model.stripLeadingSitePrefix
import `in`.suneha.app.data.store.UserPreferences
import `in`.suneha.app.ui.components.PortalCatalog
import `in`.suneha.app.ui.theme.CategoryVisuals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.pow

class DesignSystemAndTitleTest {

    @Test
    fun stripLeadingSitePrefixRemovesPortalTagsWhilePreservingSentences() {
        assertEquals(
            "Advt 17/2026: 187 Police Constable Posts",
            stripLeadingSitePrefix("JKSSB Advt 17/2026: 187 Police Constable Posts", "jkssb"),
        )
        assertEquals(
            "Final Selection List: 292 JE Electrical",
            stripLeadingSitePrefix("JKSSB: Final Selection List: 292 JE Electrical", "jkssb"),
        )
        assertEquals(
            "Combined Competitive Mains Schedule",
            stripLeadingSitePrefix("jkpsc - Combined Competitive Mains Schedule", "JKPSC"),
        )
        assertEquals(
            "Govt Order 475-JK(HE): Transfers of Assistant Professors",
            stripLeadingSitePrefix("JKHED: Govt Order 475-JK(HE): Transfers of Assistant Professors", "jkhed"),
        )
        assertEquals(
            "Govt Order 557-JK(Edu): Delegation of DDO Powers",
            stripLeadingSitePrefix("JKSED Govt Order 557-JK(Edu): Delegation of DDO Powers", "jksed"),
        )
        // Preserve natural English sentences where site_key is the grammatical subject
        assertEquals(
            "JKSSB has postponed the OMR examination",
            stripLeadingSitePrefix("JKSSB has postponed the OMR examination", "jkssb"),
        )
        // Leave titles from other boards untouched if prefix doesn't match
        assertEquals(
            "JKPSC Notification 14",
            stripLeadingSitePrefix("JKPSC Notification 14", "jkssb"),
        )
    }

    @Test
    fun noticeItemExposesUppercaseSourceTagAndCleanDisplayTitle() {
        val item = NoticeItem(
            id = "test-1",
            siteKey = "jkpsc",
            sourceId = "jkpsc_whatsnew",
            officialUrl = "https://jkpsc.nic.in/test.pdf",
            rawTitle = "Test Notice",
            notificationTitle = "JKPSC: Assistant Professor Interview Schedule",
            oneLineSummary = "Interviews start 15 Jan",
        )
        assertEquals("JKPSC", item.sourceTag)
        assertEquals("Assistant Professor Interview Schedule", item.displayTitle)
    }

    @Test
    fun sanitizeUserNameTrimsCollapsesWhitespaceAndCapsLength() {
        assertEquals("Rouf Ahmad", UserPreferences.sanitizeUserName("  Rouf   Ahmad  "))
        assertEquals("", UserPreferences.sanitizeUserName("   "))
        val longName = "A".repeat(48)
        assertEquals(32, UserPreferences.sanitizeUserName(longName).length)
    }

    @Test
    fun portalCatalogPrioritizesOfficialPortalsAndResolvesFuturePortals() {
        val portals = PortalCatalog.resolvePortals(
            sources = listOf(
                OfficialSource(
                    id = "ku_notices",
                    siteKey = "ku",
                    displayName = "Kashmir University — Notifications",
                    sourceUrl = "https://www.kashmiruniversity.net/notifications",
                ),
            ),
        )
        assertEquals(listOf("jkssb", "jkpsc", "jkhed", "jksed", "ku"), portals.map { it.siteKey })
        assertEquals("jkssb.nic.in", portals[0].domain)
        assertEquals("jkpsc.nic.in", portals[1].domain)
        assertEquals("highereducation.jk.gov.in", portals[2].domain)
        assertEquals("J&K Higher Education Department", portals[2].fullName)
        assertEquals("schooleducation.jk.gov.in", portals[3].domain)
        assertEquals("J&K School Education Department", portals[3].fullName)
        assertEquals("kashmiruniversity.net", portals[4].domain)
        assertEquals("Kashmir University", portals[4].fullName)
    }

    @Test
    fun allCategoryBloomPalettesMeetWcagAaContrastInLightAndDark() {
        val categories = listOf(
            "advertisement",
            "selection_list",
            "waiting_list",
            "result",
            "date_extension",
            "exam_update",
            "admit_card",
            "dv_notice",
            "answer_key",
            "syllabus",
            "general",
        )

        for (cat in categories) {
            val visual = CategoryVisuals.forCategory(cat)
            for (isDark in listOf(false, true)) {
                val primaryContrast = contrastRatio(visual.bloomInk(isDark), visual.bloomBg(isDark))
                assertTrue(
                    "Expected >= 7.0 contrast for $cat (isDark=$isDark) ink, got $primaryContrast",
                    primaryContrast >= 7.0,
                )

                val ctaContrast = contrastRatio(visual.ctaFg(isDark), visual.ctaBg(isDark))
                assertTrue(
                    "Expected >= 7.0 contrast for $cat (isDark=$isDark) CTA, got $ctaContrast",
                    ctaContrast >= 7.0,
                )

                val badgeContrast = contrastRatio(visual.badgeFg(isDark), visual.badgeBg(isDark))
                assertTrue(
                    "Expected >= 4.5 contrast for $cat (isDark=$isDark) badge, got $badgeContrast",
                    badgeContrast >= 4.5,
                )
            }
        }
    }

    private fun contrastRatio(fg: Color, bg: Color): Double {
        val l1 = relativeLuminance(fg)
        val l2 = relativeLuminance(bg)
        val lighter = maxOf(l1, l2)
        val darker = minOf(l1, l2)
        return (lighter + 0.05) / (darker + 0.05)
    }

    private fun relativeLuminance(c: Color): Double {
        fun channel(v: Float): Double {
            val d = v.toDouble()
            return if (d <= 0.03928) d / 12.92 else ((d + 0.055) / 1.055).pow(2.4)
        }
        return 0.2126 * channel(c.red) + 0.7152 * channel(c.green) + 0.0722 * channel(c.blue)
    }
}
