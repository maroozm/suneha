package `in`.suneha.app

import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.notifications.FcmTopicManager
import `in`.suneha.app.notifications.NotificationHelper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FcmTopicAndNotificationGroupingTest {

    @Test
    fun defaultAllPortalsPlanSubscribesToAllSitesAndCategoriesAndCleansLegacySiteTopics() {
        val plan = FcmTopicManager.computeSubscriptionPlan(
            notificationsEnabled = true,
            enabledCategories = setOf("advertisement", "result"),
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = emptySet(),
        )

        assertEquals(
            setOf("all_sites", "cat_advertisement", "cat_result"),
            plan.subscribe,
        )
        // Disabled categories and legacy per-site topics are explicitly unsubscribed
        assertTrue("cat_syllabus" in plan.unsubscribe)
        assertTrue("site_jkssb_advertisement" in plan.unsubscribe)
        assertTrue("site_jkpsc_advertisement" in plan.unsubscribe)
        assertTrue(plan.subscribe.intersect(plan.unsubscribe).isEmpty())
    }

    @Test
    fun mutingOnePortalSwitchesFromAllSitesToPerSiteTopicsForRemainingPortals() {
        val plan = FcmTopicManager.computeSubscriptionPlan(
            notificationsEnabled = true,
            enabledCategories = setOf("advertisement", "exam_update"),
            knownSites = setOf("jkssb", "jkpsc", "ju"),
            mutedSites = setOf("JKPSC"),
        )

        assertEquals(
            setOf(
                "site_jkssb_advertisement",
                "site_jkssb_exam_update",
                "site_ju_advertisement",
                "site_ju_exam_update",
            ),
            plan.subscribe,
        )
        assertTrue("all_sites" in plan.unsubscribe)
        assertTrue("cat_advertisement" in plan.unsubscribe)
        assertTrue("site_jkpsc_advertisement" in plan.unsubscribe)
        assertFalse("site_jkpsc_advertisement" in plan.subscribe)
        assertTrue(plan.subscribe.intersect(plan.unsubscribe).isEmpty())
    }

    @Test
    fun disablingAlertsOrMutingAllKnownPortalsUnsubscribesEverything() {
        val masterOff = FcmTopicManager.computeSubscriptionPlan(
            notificationsEnabled = false,
            enabledCategories = setOf("advertisement"),
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = emptySet(),
        )
        assertTrue(masterOff.subscribe.isEmpty())
        assertTrue("all_sites" in masterOff.unsubscribe)
        assertTrue("cat_advertisement" in masterOff.unsubscribe)
        assertTrue("site_jkssb_advertisement" in masterOff.unsubscribe)

        val allMuted = FcmTopicManager.computeSubscriptionPlan(
            notificationsEnabled = true,
            enabledCategories = setOf("advertisement"),
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = setOf("jkssb", "jkpsc"),
        )
        assertTrue(allMuted.subscribe.isEmpty())
        assertTrue("all_sites" in allMuted.unsubscribe)
    }

    @Test
    fun portalGroupingAndTitlesIsolateMultipleWebsitesWithoutCollision() {
        val jkssbGroup = NotificationHelper.portalGroupKey("JKSSB")
        val jkpscGroup = NotificationHelper.portalGroupKey("jkpsc")

        assertEquals("in.suneha.app.SITE_jkssb", jkssbGroup)
        assertEquals("in.suneha.app.SITE_jkpsc", jkpscGroup)
        assertNotEquals(
            NotificationHelper.portalSummaryId(jkssbGroup),
            NotificationHelper.portalSummaryId(jkpscGroup),
        )
        assertEquals("JKSSB", NotificationHelper.resolvePortalLabel("", jkssbGroup))
        assertEquals("JKPSC", NotificationHelper.resolvePortalLabel("jkpsc", null))
        assertEquals("JKettilah", NotificationHelper.resolvePortalLabel("", null))
        assertEquals("New JKPSC Update", NotificationHelper.formatPushFallbackTitle("jkpsc"))
        assertEquals("New Official Update", NotificationHelper.formatPushFallbackTitle(""))

        val notice = NoticeItem(
            id = "psc-1",
            siteKey = "jkpsc",
            sourceId = "jkpsc_whatsnew",
            officialUrl = "https://jkpsc.nic.in/1.pdf",
            rawTitle = "KAS Mains Schedule",
            notificationTitle = "JKPSC: KAS Mains Exam Schedule",
            oneLineSummary = "Exam begins 12 Mar 2027",
        )
        assertEquals(
            "JKPSC • KAS Mains Exam Schedule",
            NotificationHelper.formatNoticeNotificationTitle(notice),
        )
    }

    @Test
    fun websiteOnlyDefaultPlanSubscribesToAllCategoriesForSubscribedSites() {
        val allSitesPlan = FcmTopicManager.computeSubscriptionPlan(
            notificationsEnabled = true,
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = emptySet(),
        )
        assertTrue("all_sites" in allSitesPlan.subscribe)
        assertTrue("cat_general" in allSitesPlan.subscribe)
        assertTrue("cat_syllabus" in allSitesPlan.subscribe)
        assertEquals(1 + FcmTopicManager.ALL_CATEGORIES.size, allSitesPlan.subscribe.size)

        val jkssbOnlyPlan = FcmTopicManager.computeSubscriptionPlan(
            notificationsEnabled = true,
            knownSites = setOf("jkssb", "jkpsc"),
            mutedSites = setOf("jkpsc"),
        )
        assertTrue("site_jkssb_general" in jkssbOnlyPlan.subscribe)
        assertTrue("site_jkssb_advertisement" in jkssbOnlyPlan.subscribe)
        assertFalse("site_jkpsc_advertisement" in jkssbOnlyPlan.subscribe)
        assertEquals(FcmTopicManager.ALL_CATEGORIES.size, jkssbOnlyPlan.subscribe.size)
    }
}
