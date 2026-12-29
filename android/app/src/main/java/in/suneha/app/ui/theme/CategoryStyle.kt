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
    val darkContainer: Color,
    val darkAccent: Color,
    val darkOnAccent: Color,
    val lightContainer: Color,
    val lightAccent: Color,
    val lightOnAccent: Color,
) {
    fun container(isDark: Boolean): Color = if (isDark) darkContainer else lightContainer
    fun accent(isDark: Boolean): Color = if (isDark) darkAccent else lightAccent
    fun onAccent(isDark: Boolean): Color = if (isDark) darkOnAccent else lightOnAccent
}

object CategoryVisuals {
    private val advertisement = CategoryVisual(
        label = "Advertisement",
        shortLabel = "Advt",
        icon = Icons.Rounded.Campaign,
        darkContainer = Color(0xFF1C2A0D),
        darkAccent = Color(0xFFB7F34D),
        darkOnAccent = Color(0xFF0E1600),
        lightContainer = Color(0xFFEAF7D4),
        lightAccent = Color(0xFF3E6800),
        lightOnAccent = Color.White,
    )

    private val selection = CategoryVisual(
        label = "Selection List",
        shortLabel = "Selection",
        icon = Icons.AutoMirrored.Rounded.FactCheck,
        darkContainer = Color(0xFF20163A),
        darkAccent = Color(0xFFAE8CFF),
        darkOnAccent = Color(0xFF140633),
        lightContainer = Color(0xFFEEE7FF),
        lightAccent = Color(0xFF5D3FD3),
        lightOnAccent = Color.White,
    )

    private val deadline = CategoryVisual(
        label = "Date Extension",
        shortLabel = "Extended",
        icon = Icons.Rounded.Schedule,
        darkContainer = Color(0xFF2C2208),
        darkAccent = Color(0xFFFFD54F),
        darkOnAccent = Color(0xFF211700),
        lightContainer = Color(0xFFFFF4D2),
        lightAccent = Color(0xFF8C6200),
        lightOnAccent = Color.White,
    )

    private val exam = CategoryVisual(
        label = "Exam Update",
        shortLabel = "Exam",
        icon = Icons.AutoMirrored.Rounded.EventNote,
        darkContainer = Color(0xFF0E2338),
        darkAccent = Color(0xFF64B5F6),
        darkOnAccent = Color(0xFF001C33),
        lightContainer = Color(0xFFE1F1FD),
        lightAccent = Color(0xFF0D5DA6),
        lightOnAccent = Color.White,
    )

    private val tealGeneral = CategoryVisual(
        label = "Notice",
        shortLabel = "Notice",
        icon = Icons.AutoMirrored.Rounded.Assignment,
        darkContainer = Color(0xFF0C292A),
        darkAccent = Color(0xFF4DD0E1),
        darkOnAccent = Color(0xFF001E22),
        lightContainer = Color(0xFFDDF6F9),
        lightAccent = Color(0xFF006875),
        lightOnAccent = Color.White,
    )

    fun forCategory(category: String): CategoryVisual = when (category) {
        "advertisement" -> advertisement
        "selection_list" -> selection
        "waiting_list" -> selection.copy(label = "Waiting List", shortLabel = "Waiting")
        "result" -> selection.copy(label = "Result", shortLabel = "Result")
        "date_extension" -> deadline
        "exam_update" -> exam
        "admit_card" -> exam.copy(label = "Admit Card", shortLabel = "Admit Card")
        "dv_notice" -> tealGeneral.copy(
            label = "Doc Verification",
            shortLabel = "DV Notice",
            icon = Icons.Rounded.VerifiedUser,
        )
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
