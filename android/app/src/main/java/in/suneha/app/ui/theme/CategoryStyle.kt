package `in`.suneha.app.ui.theme

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Assignment
import androidx.compose.material.icons.automirrored.rounded.EventNote
import androidx.compose.material.icons.automirrored.rounded.FactCheck
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Campaign
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

data class CategoryVisual(
    val label: String,
    val shortLabel: String,
    val icon: ImageVector,
    // Rest-state 38dp squircle badge colors
    val lightBadgeBg: Color,
    val lightBadgeFg: Color,
    val darkBadgeBg: Color,
    val darkBadgeFg: Color,
    // Expanded inline bloom card colors (@minwookshin_ Less Than Memo choreography)
    val lightBloomBg: Color,
    val lightBloomBorder: Color,
    val lightBloomInk: Color,
    val lightBloomMutedInk: Color,
    val lightBloomChipBg: Color,
    val lightCtaBg: Color,
    val lightCtaFg: Color,
    val darkBloomBg: Color,
    val darkBloomBorder: Color,
    val darkBloomInk: Color,
    val darkBloomMutedInk: Color,
    val darkBloomChipBg: Color,
    val darkCtaBg: Color,
    val darkCtaFg: Color,
) {
    fun badgeBg(isDark: Boolean): Color = if (isDark) darkBadgeBg else lightBadgeBg
    fun badgeFg(isDark: Boolean): Color = if (isDark) darkBadgeFg else lightBadgeFg
    fun bloomBg(isDark: Boolean): Color = if (isDark) darkBloomBg else lightBloomBg
    fun bloomBorder(isDark: Boolean): Color = if (isDark) darkBloomBorder else lightBloomBorder
    fun bloomInk(isDark: Boolean): Color = if (isDark) darkBloomInk else lightBloomInk
    fun bloomMutedInk(isDark: Boolean): Color = if (isDark) darkBloomMutedInk else lightBloomMutedInk
    fun bloomChipBg(isDark: Boolean): Color = if (isDark) darkBloomChipBg else lightBloomChipBg
    fun ctaBg(isDark: Boolean): Color = if (isDark) darkCtaBg else lightCtaBg
    fun ctaFg(isDark: Boolean): Color = if (isDark) darkCtaFg else lightCtaFg

    // Backwards-compatible aliases used by existing screens
    fun container(isDark: Boolean): Color = bloomBg(isDark)
    fun accent(isDark: Boolean): Color = badgeFg(isDark)
    fun onAccent(isDark: Boolean): Color = ctaFg(isDark)
}

object CategoryVisuals {
    private val advertisement = CategoryVisual(
        label = "Advertisement",
        shortLabel = "Advt",
        icon = Icons.Rounded.Campaign,
        lightBadgeBg = Color(0xFFDCF6E6),
        lightBadgeFg = Color(0xFF116B3E),
        darkBadgeBg = Color(0xFF163324),
        darkBadgeFg = Color(0xFF5EE69C),
        lightBloomBg = Color(0xFFE3F8EC),
        lightBloomBorder = Color(0xFFB9EBD0),
        lightBloomInk = Color(0xFF0B291A),
        lightBloomMutedInk = Color(0xFF2D5B43),
        lightBloomChipBg = Color(0xFFCEF0DC),
        lightCtaBg = Color(0xFF11281D),
        lightCtaFg = Color.White,
        darkBloomBg = Color(0xFF13291E),
        darkBloomBorder = Color(0xFF234B37),
        darkBloomInk = Color(0xFFEAFBF1),
        darkBloomMutedInk = Color(0xFF98CBB0),
        darkBloomChipBg = Color(0xFF1B3A2B),
        darkCtaBg = Color(0xFFEAFBF1),
        darkCtaFg = Color(0xFF0B2116),
    )

    private val selection = CategoryVisual(
        label = "Selection List",
        shortLabel = "Selection",
        icon = Icons.AutoMirrored.Rounded.FactCheck,
        lightBadgeBg = Color(0xFFECE8FF),
        lightBadgeFg = Color(0xFF5336C6),
        darkBadgeBg = Color(0xFF251E47),
        darkBadgeFg = Color(0xFFB8A4FF),
        lightBloomBg = Color(0xFFEFECFF),
        lightBloomBorder = Color(0xFFD4CBFF),
        lightBloomInk = Color(0xFF1F1646),
        lightBloomMutedInk = Color(0xFF534688),
        lightBloomChipBg = Color(0xFFE1DAFF),
        lightCtaBg = Color(0xFF21184A),
        lightCtaFg = Color.White,
        darkBloomBg = Color(0xFF1D1836),
        darkBloomBorder = Color(0xFF352C63),
        darkBloomInk = Color(0xFFF1EEFF),
        darkBloomMutedInk = Color(0xFFB1A7DA),
        darkBloomChipBg = Color(0xFF2A234D),
        darkCtaBg = Color(0xFFF1EEFF),
        darkCtaFg = Color(0xFF1A1433),
    )

    private val deadline = CategoryVisual(
        label = "Date Extension",
        shortLabel = "Extended",
        icon = Icons.Rounded.Schedule,
        lightBadgeBg = Color(0xFFFFF1D6),
        lightBadgeFg = Color(0xFF9A5B00),
        darkBadgeBg = Color(0xFF38280C),
        darkBadgeFg = Color(0xFFFFCA63),
        lightBloomBg = Color(0xFFFFF4DF),
        lightBloomBorder = Color(0xFFF7DBA2),
        lightBloomInk = Color(0xFF332004),
        lightBloomMutedInk = Color(0xFF75531E),
        lightBloomChipBg = Color(0xFFFDE7BD),
        lightCtaBg = Color(0xFF332004),
        lightCtaFg = Color.White,
        darkBloomBg = Color(0xFF2B1F0A),
        darkBloomBorder = Color(0xFF523B14),
        darkBloomInk = Color(0xFFFFF6E5),
        darkBloomMutedInk = Color(0xFFD7BA84),
        darkBloomChipBg = Color(0xFF3B2B0F),
        darkCtaBg = Color(0xFFFFF6E5),
        darkCtaFg = Color(0xFF2A1D06),
    )

    private val exam = CategoryVisual(
        label = "Exam Update",
        shortLabel = "Exam",
        icon = Icons.AutoMirrored.Rounded.EventNote,
        lightBadgeBg = Color(0xFFE1F0FF),
        lightBadgeFg = Color(0xFF0F5CA8),
        darkBadgeBg = Color(0xFF142B47),
        darkBadgeFg = Color(0xFF78BDFE),
        lightBloomBg = Color(0xFFE6F3FF),
        lightBloomBorder = Color(0xFFBEDDFF),
        lightBloomInk = Color(0xFF0E2744),
        lightBloomMutedInk = Color(0xFF385D84),
        lightBloomChipBg = Color(0xFFD2E8FF),
        lightCtaBg = Color(0xFF102A49),
        lightCtaFg = Color.White,
        darkBloomBg = Color(0xFF122338),
        darkBloomBorder = Color(0xFF234268),
        darkBloomInk = Color(0xFFEBF5FF),
        darkBloomMutedInk = Color(0xFF9BC0E6),
        darkBloomChipBg = Color(0xFF1A324F),
        darkCtaBg = Color(0xFFEBF5FF),
        darkCtaFg = Color(0xFF0D2036),
    )

    private val dvRose = CategoryVisual(
        label = "Doc Verification",
        shortLabel = "DV Notice",
        icon = Icons.Rounded.VerifiedUser,
        lightBadgeBg = Color(0xFFFFE6EA),
        lightBadgeFg = Color(0xFFB42348),
        darkBadgeBg = Color(0xFF3B1722),
        darkBadgeFg = Color(0xFFFF8FA9),
        lightBloomBg = Color(0xFFFFEBEF),
        lightBloomBorder = Color(0xFFFCC6D2),
        lightBloomInk = Color(0xFF3B0D19),
        lightBloomMutedInk = Color(0xFF7E394B),
        lightBloomChipBg = Color(0xFFFFD8E0),
        lightCtaBg = Color(0xFF3B0D19),
        lightCtaFg = Color.White,
        darkBloomBg = Color(0xFF2D121B),
        darkBloomBorder = Color(0xFF572334),
        darkBloomInk = Color(0xFFFFECF0),
        darkBloomMutedInk = Color(0xFFD99AA9),
        darkBloomChipBg = Color(0xFF3E1926),
        darkCtaBg = Color(0xFFFFECF0),
        darkCtaFg = Color(0xFF2E0E17),
    )

    private val tealGeneral = CategoryVisual(
        label = "Notice",
        shortLabel = "Notice",
        icon = Icons.AutoMirrored.Rounded.Assignment,
        lightBadgeBg = Color(0xFFDFF4F5),
        lightBadgeFg = Color(0xFF0B6870),
        darkBadgeBg = Color(0xFF143236),
        darkBadgeFg = Color(0xFF5DD8E2),
        lightBloomBg = Color(0xFFE5F7F8),
        lightBloomBorder = Color(0xFFB7E7EB),
        lightBloomInk = Color(0xFF0A2B2E),
        lightBloomMutedInk = Color(0xFF2E5F65),
        lightBloomChipBg = Color(0xFFD0EFF2),
        lightCtaBg = Color(0xFF0C2E32),
        lightCtaFg = Color.White,
        darkBloomBg = Color(0xFF11282B),
        darkBloomBorder = Color(0xFF224A50),
        darkBloomInk = Color(0xFFE8FAFC),
        darkBloomMutedInk = Color(0xFF96CBD1),
        darkBloomChipBg = Color(0xFF19393E),
        darkCtaBg = Color(0xFFE8FAFC),
        darkCtaFg = Color(0xFF082225),
    )

    fun forCategory(category: String): CategoryVisual = when (category) {
        "advertisement" -> advertisement
        "selection_list" -> selection
        "waiting_list" -> selection.copy(label = "Waiting List", shortLabel = "Waiting")
        "result" -> selection.copy(label = "Result", shortLabel = "Result")
        "date_extension" -> deadline
        "exam_update" -> exam
        "admit_card" -> exam.copy(label = "Admit Card", shortLabel = "Admit Card")
        "dv_notice" -> dvRose
        "answer_key" -> tealGeneral.copy(
            label = "Answer Key",
            shortLabel = "Key",
            icon = Icons.Rounded.Key,
        )
        "syllabus" -> tealGeneral.copy(
            label = "Syllabus",
            shortLabel = "Syllabus",
            icon = Icons.AutoMirrored.Rounded.MenuBook,
        )
        else -> tealGeneral
    }
}

private val displayFmt = DateTimeFormatter.ofPattern("dd MMM yyyy", Locale.ENGLISH)
private val shortFmt = DateTimeFormatter.ofPattern("dd MMM", Locale.ENGLISH)

fun formatDisplayDate(isoDate: String?, short: Boolean = false): String? {
    if (isoDate.isNullOrBlank()) return null
    return runCatching {
        val d = LocalDate.parse(isoDate.take(10))
        d.format(if (short) shortFmt else displayFmt)
    }.getOrNull()
}

fun daysUntilDate(isoDate: String?, today: LocalDate = LocalDate.now()): Long? {
    if (isoDate.isNullOrBlank()) return null
    return runCatching {
        val target = LocalDate.parse(isoDate.take(10))
        ChronoUnit.DAYS.between(today, target)
    }.getOrNull()
}

fun isFutureOrToday(isoDate: String?, today: LocalDate = LocalDate.now()): Boolean {
    val days = daysUntilDate(isoDate, today) ?: return false
    return days >= 0L
}

fun deadlineCountdownText(isoDate: String?, today: LocalDate = LocalDate.now()): String? {
    val days = daysUntilDate(isoDate, today) ?: return null
    return when {
        days < 0 -> "Closed"
        days == 0L -> "Closes today"
        days == 1L -> "Closes tomorrow"
        days <= 30L -> "$days days left"
        else -> "Closes ${formatDisplayDate(isoDate, short = true)}"
    }
}

fun eventCountdownText(
    isoDate: String?,
    category: String = "",
    today: LocalDate = LocalDate.now(),
): String? {
    val days = daysUntilDate(isoDate, today) ?: return null
    val prefix = when (category) {
        "dv_notice" -> "DV"
        "exam_update", "admit_card" -> "Exam"
        else -> "Event"
    }
    return when {
        days < 0 -> "$prefix passed"
        days == 0L -> "$prefix today"
        days == 1L -> "$prefix tomorrow"
        days <= 30L -> "$prefix in $days days"
        else -> "$prefix ${formatDisplayDate(isoDate, short = true)}"
    }
}
