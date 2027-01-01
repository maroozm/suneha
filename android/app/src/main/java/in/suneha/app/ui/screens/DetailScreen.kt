package `in`.suneha.app.ui.screens

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.CalendarContract
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.EventAvailable
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import `in`.suneha.app.data.model.NoticeItem
import `in`.suneha.app.ui.components.SourceBadge
import `in`.suneha.app.ui.theme.CategoryVisuals
import `in`.suneha.app.ui.theme.SunehaDesign
import `in`.suneha.app.ui.theme.deadlineCountdownText
import `in`.suneha.app.ui.theme.eventCountdownText
import `in`.suneha.app.ui.theme.formatDisplayDate
import `in`.suneha.app.ui.theme.isFutureOrToday
import java.time.LocalDate
import java.time.ZoneOffset

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun DetailScreen(
    notice: NoticeItem,
    isDark: Boolean,
    isBookmarked: Boolean,
    isReminded: Boolean,
    isPdfCached: Boolean,
    isPdfDownloading: Boolean,
    onBack: () -> Unit,
    onToggleBookmark: () -> Unit,
    onToggleReminder: () -> Unit,
    onOpenCachedPdf: () -> Unit,
    onTagClick: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val colors = SunehaDesign.colors
    val visual = CategoryVisuals.forCategory(notice.category)
    val badgeBg = visual.badgeBg(isDark)
    val badgeFg = visual.badgeFg(isDark)
    val ctaBg = visual.ctaBg(isDark)
    val ctaFg = visual.ctaFg(isDark)

    val eventLabel = when (notice.category) {
        "dv_notice" -> "DV Date"
        "exam_update", "admit_card" -> "Exam Date"
        else -> "Event Date"
    }
    val hasFutureDeadline = isFutureOrToday(notice.applyEndDate)
    val hasFutureEvent = isFutureOrToday(notice.eventDate) && notice.eventDate != notice.applyEndDate
    val calendarTargets = buildList {
        if (hasFutureDeadline && !notice.applyEndDate.isNullOrBlank()) {
            add(Triple(notice.applyEndDate, "Application Deadline", "Add Deadline to Calendar"))
        }
        if (hasFutureEvent && !notice.eventDate.isNullOrBlank()) {
            add(Triple(notice.eventDate, eventLabel, "Add $eventLabel to Calendar"))
        }
    }
    val hasFutureDate = calendarTargets.isNotEmpty()

    val notifPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        if (granted && !isReminded) {
            onToggleReminder()
            Toast.makeText(context, "Reminder set (7, 3 days & 24 hrs before)", Toast.LENGTH_SHORT).show()
        } else if (!granted) {
            Toast.makeText(context, "Notification permission required for reminders", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = visual.label,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.ink,
                    )
                },
                navigationIcon = {
                    Box(modifier = Modifier.padding(start = 8.dp)) {
                        DetailIconAction(
                            onClick = onBack,
                            contentDescription = "Back",
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back",
                                tint = colors.ink,
                                modifier = Modifier.size(19.dp),
                            )
                        }
                    }
                },
                actions = {
                    DetailIconAction(
                        onClick = onToggleBookmark,
                        contentDescription = "Bookmark",
                        isActive = isBookmarked,
                    ) {
                        Icon(
                            imageVector = if (isBookmarked) Icons.Rounded.Bookmark else Icons.Rounded.BookmarkBorder,
                            contentDescription = "Bookmark",
                            tint = if (isBookmarked) colors.selectedInk else colors.ink,
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Box(modifier = Modifier.padding(end = 12.dp)) {
                        DetailIconAction(
                            onClick = {
                                val shareText = buildString {
                                    appendLine(notice.notificationTitle)
                                    appendLine(notice.oneLineSummary)
                                    appendLine()
                                    append("Official ${notice.sourceTag} PDF: ${notice.officialUrl}")
                                }
                                val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                    type = "text/plain"
                                    putExtra(Intent.EXTRA_TEXT, shareText)
                                }
                                context.startActivity(Intent.createChooser(sendIntent, "Share notice"))
                            },
                            contentDescription = "Share",
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.Share,
                                contentDescription = "Share",
                                tint = colors.ink,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = colors.canvas,
                    scrolledContainerColor = colors.canvas,
                ),
                windowInsets = TopAppBarDefaults.windowInsets
                    .union(WindowInsets.displayCutout.only(WindowInsetsSides.Top)),
            )
        },
        containerColor = colors.canvas,
    ) { innerPadding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                top = innerPadding.calculateTopPadding() + 6.dp,
                bottom = innerPadding.calculateBottomPadding() + 24.dp,
                start = 16.dp,
                end = 16.dp,
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(key = "hero") {
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = colors.elevated,
                    border = BorderStroke(1.dp, colors.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(modifier = Modifier.padding(18.dp)) {
                        FlowRow(
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            SourceBadge(
                                tag = notice.sourceTag,
                                backgroundColor = badgeBg,
                                contentColor = badgeFg,
                            )
                            notice.advtNumber?.takeIf { it.isNotBlank() }?.let { advt ->
                                Surface(
                                    shape = RoundedCornerShape(999.dp),
                                    color = colors.subtle,
                                    border = BorderStroke(1.dp, colors.hairline),
                                ) {
                                    Text(
                                        text = "Advt $advt",
                                        style = MaterialTheme.typography.labelSmall,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.secondaryInk,
                                        modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
                                    )
                                }
                            }
                            deadlineCountdownText(notice.applyEndDate)?.let { badge ->
                                DetailSemanticPill(
                                    label = badge,
                                    backgroundColor = colors.deadlineTint,
                                    dotColor = colors.deadlineDot,
                                )
                            }
                            eventCountdownText(notice.eventDate, notice.category)?.let { badge ->
                                DetailSemanticPill(
                                    label = badge,
                                    backgroundColor = colors.examTint,
                                    dotColor = colors.examDot,
                                )
                            }
                        }

                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = notice.displayTitle,
                            style = MaterialTheme.typography.headlineSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.ink,
                        )
                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = notice.oneLineSummary,
                            style = MaterialTheme.typography.bodyLarge,
                            color = colors.secondaryInk,
                        )

                        val hasAnyMetrics = notice.totalPosts != null ||
                            notice.issuedDate != null ||
                            notice.applyStartDate != null ||
                            notice.applyEndDate != null ||
                            notice.eventDate != null ||
                            notice.pdfPageCount != null

                        if (hasAnyMetrics) {
                            Spacer(Modifier.height(14.dp))
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                notice.totalPosts?.let {
                                    MetricBadge("Posts", "$it", badgeFg)
                                }
                                formatDisplayDate(notice.issuedDate)?.let {
                                    MetricBadge("Issued", it, colors.ink)
                                }
                                formatDisplayDate(notice.applyStartDate)?.let {
                                    MetricBadge("Opens", it, colors.ink)
                                }
                                formatDisplayDate(notice.applyEndDate)?.let {
                                    MetricBadge("Closes", it, colors.deadlineDot)
                                }
                                formatDisplayDate(notice.eventDate)?.let {
                                    MetricBadge(eventLabel, it, colors.examDot)
                                }
                                notice.pdfPageCount?.let {
                                    val sizeKb = (notice.pdfSizeBytes ?: 0L) / 1024L
                                    val pdfValue = if (sizeKb > 0L) "$it pp • $sizeKb KB" else "$it pp"
                                    MetricBadge("PDF", pdfValue, colors.ink)
                                }
                            }
                        }
                    }
                }
            }

            item(key = "actions") {
                val hasServerCopy = !notice.cachedPdfUrl.isNullOrBlank()
                val openOfficialLink: () -> Unit = {
                    runCatching {
                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(notice.officialUrl)))
                    }.onFailure {
                        Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (notice.isRemoved) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = colors.deadlineTint,
                            border = BorderStroke(1.dp, colors.deadlineDot.copy(alpha = 0.35f)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(14.dp),
                                verticalAlignment = Alignment.Top,
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.WarningAmber,
                                    contentDescription = null,
                                    tint = colors.deadlineDot,
                                    modifier = Modifier
                                        .padding(top = 1.dp)
                                        .size(20.dp),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                    Text(
                                        text = "Removed from official ${notice.sourceTag} portal",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.SemiBold,
                                        color = colors.ink,
                                    )
                                    Text(
                                        text = "This PDF is no longer available on the official website. Cached copies have been cleared so outdated information is not shown.",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = colors.secondaryInk,
                                    )
                                }
                            }
                        }

                        OutlinedButton(
                            onClick = openOfficialLink,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, colors.hairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.elevated,
                                contentColor = colors.ink,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(46.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Verify on ${notice.sourceTag} Website",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else {
                        val primaryLabel = when {
                            isPdfCached -> "Open Saved PDF"
                            hasServerCopy -> "Read PDF"
                            else -> "Open Official ${notice.sourceTag} PDF"
                        }
                        val loadingLabel = if (hasServerCopy) {
                            "Loading PDF…"
                        } else {
                            "Fetching from ${notice.sourceTag}…"
                        }
                        val sourceCaption = when {
                            isPdfCached ->
                                "Saved on your phone · Check the official ${notice.sourceTag} website for any updates"
                            hasServerCopy ->
                                "Fast cached copy · Always verify against the official ${notice.sourceTag} website"
                            else ->
                                "Downloads directly from ${notice.sourceTag} into the built-in viewer and saves on your phone"
                        }

                        Button(
                            onClick = onOpenCachedPdf,
                            enabled = !isPdfDownloading,
                            shape = RoundedCornerShape(16.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = ctaBg,
                                contentColor = ctaFg,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                        ) {
                            if (isPdfDownloading) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(18.dp),
                                    strokeWidth = 2.dp,
                                    color = ctaFg,
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = loadingLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Rounded.PictureAsPdf,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = primaryLabel,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }

                        Text(
                            text = sourceCaption,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.secondaryInk,
                            modifier = Modifier.padding(horizontal = 4.dp),
                        )

                        OutlinedButton(
                            onClick = openOfficialLink,
                            shape = RoundedCornerShape(16.dp),
                            border = BorderStroke(1.dp, colors.hairline),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = colors.elevated,
                                contentColor = colors.ink,
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(44.dp),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = "Open on ${notice.sourceTag} Website",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }

                    if (hasFutureDate) {
                        Surface(
                            shape = RoundedCornerShape(22.dp),
                            color = colors.elevated,
                            border = BorderStroke(1.dp, colors.hairline),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(14.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.NotificationsActive,
                                        contentDescription = null,
                                        tint = if (isReminded) colors.selectedBg else colors.secondaryInk,
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = "Local Deadline Reminder",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                            color = colors.ink,
                                        )
                                        Text(
                                            text = "Alerts 7 days, 3 days & 24 hrs before closing or event",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.secondaryInk,
                                        )
                                    }
                                    Switch(
                                        checked = isReminded,
                                        colors = SwitchDefaults.colors(
                                            checkedThumbColor = colors.selectedInk,
                                            checkedTrackColor = colors.selectedBg,
                                            uncheckedThumbColor = colors.secondaryInk,
                                            uncheckedTrackColor = colors.subtle,
                                            uncheckedBorderColor = colors.hairline,
                                        ),
                                        onCheckedChange = { enable ->
                                            if (enable &&
                                                Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                                                ContextCompat.checkSelfPermission(
                                                    context,
                                                    Manifest.permission.POST_NOTIFICATIONS,
                                                ) != PackageManager.PERMISSION_GRANTED
                                            ) {
                                                notifPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                            } else {
                                                onToggleReminder()
                                                val msg = if (enable) {
                                                    "Reminder set (7, 3 days & 24 hrs before)"
                                                } else {
                                                    "Reminder turned off"
                                                }
                                                Toast.makeText(context, msg, Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                    )
                                }

                                calendarTargets.forEach { (isoDate, kindLabel, buttonLabel) ->
                                    val labelText = if (calendarTargets.size == 1) {
                                        "Add to Calendar"
                                    } else {
                                        buttonLabel
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            val intent = buildCalendarIntent(notice, isoDate, kindLabel)
                                            if (intent == null) {
                                                Toast.makeText(context, "Invalid event date", Toast.LENGTH_SHORT).show()
                                                return@OutlinedButton
                                            }
                                            runCatching {
                                                context.startActivity(intent)
                                            }.onFailure {
                                                Toast.makeText(context, "No calendar app found", Toast.LENGTH_SHORT).show()
                                            }
                                        },
                                        shape = RoundedCornerShape(14.dp),
                                        border = BorderStroke(1.dp, colors.hairline),
                                        colors = ButtonDefaults.outlinedButtonColors(
                                            containerColor = colors.subtle,
                                            contentColor = colors.ink,
                                        ),
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(42.dp),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.EventAvailable,
                                            contentDescription = null,
                                            modifier = Modifier.size(16.dp),
                                        )
                                        Spacer(Modifier.width(8.dp))
                                        Text(
                                            text = "$labelText (${formatDisplayDate(isoDate, short = true) ?: isoDate})",
                                            style = MaterialTheme.typography.labelLarge,
                                            fontWeight = FontWeight.SemiBold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }

            if (notice.highlights.isNotEmpty()) {
                item(key = "highlights") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text(
                                text = "Key highlights",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            notice.highlights.forEach { point ->
                                Row(
                                    verticalAlignment = Alignment.Top,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.CheckCircle,
                                        contentDescription = null,
                                        tint = badgeFg,
                                        modifier = Modifier
                                            .padding(top = 3.dp)
                                            .size(15.dp),
                                    )
                                    Text(
                                        text = point,
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = colors.ink,
                                    )
                                }
                            }
                            notice.feeSummary?.takeIf { it.isNotBlank() }?.let { fee ->
                                Text(
                                    text = "Fee: $fee",
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    color = badgeFg,
                                )
                            }
                        }
                    }
                }
            }

            if (notice.departments.isNotEmpty() || notice.qualifications.isNotEmpty() || notice.cadres.isNotEmpty()) {
                item(key = "tags") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(16.dp),
                            verticalArrangement = Arrangement.spacedBy(12.dp),
                        ) {
                            if (notice.qualifications.isNotEmpty()) {
                                TagGroup("Qualifications", notice.qualifications, badgeFg, onTagClick)
                            }
                            if (notice.departments.isNotEmpty()) {
                                TagGroup("Departments", notice.departments, colors.selectedBg, onTagClick)
                            }
                            if (notice.cadres.isNotEmpty()) {
                                TagGroup("Cadres", notice.cadres, colors.examDot, onTagClick)
                            }
                        }
                    }
                }
            }

            notice.detailedSummary?.takeIf { it.isNotBlank() }?.let { details ->
                item(key = "details") {
                    Surface(
                        shape = RoundedCornerShape(22.dp),
                        color = colors.elevated,
                        border = BorderStroke(1.dp, colors.hairline),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(modifier = Modifier.padding(16.dp)) {
                            Text(
                                text = "Summary",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = colors.ink,
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = details,
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.secondaryInk,
                            )
                        }
                    }
                }
            }

            item(key = "ai_disclaimer") {
                Surface(
                    shape = RoundedCornerShape(18.dp),
                    color = colors.elevated,
                    border = BorderStroke(1.dp, colors.hairline),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(13.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = null,
                            tint = colors.selectedBg,
                            modifier = Modifier.size(16.dp),
                        )
                        Text(
                            text = "Always verify exact dates and eligibility in the official ${notice.sourceTag} PDF. JKettilah is an independent app.",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.secondaryInk,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DetailIconAction(
    onClick: () -> Unit,
    contentDescription: String,
    isActive: Boolean = false,
    content: @Composable () -> Unit,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = CircleShape,
        color = if (isActive) colors.selectedBg else colors.elevated,
        border = if (isActive) null else BorderStroke(1.dp, colors.hairline),
        modifier = Modifier
            .size(38.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
    ) {
        Box(contentAlignment = Alignment.Center) {
            content()
        }
    }
}

@Composable
private fun DetailSemanticPill(
    label: String,
    backgroundColor: Color,
    dotColor: Color,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(999.dp),
        color = backgroundColor,
        border = BorderStroke(1.dp, dotColor.copy(alpha = 0.25f)),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(6.dp)
                    .clip(CircleShape)
                    .background(dotColor),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.SemiBold,
                color = colors.ink,
            )
        }
    }
}

private fun buildCalendarIntent(
    notice: NoticeItem,
    isoDate: String,
    dateKindLabel: String,
): Intent? {
    val date = runCatching { LocalDate.parse(isoDate.take(10)) }.getOrNull() ?: return null
    val utcBeginMillis = date.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val utcEndMillis = date.plusDays(1).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val description = buildString {
        appendLine(notice.oneLineSummary)
        appendLine()
        appendLine("Official ${notice.sourceTag} PDF: ${notice.officialUrl}")
        append("Added from JKettilah (independent app — verify details in the official ${notice.sourceTag} PDF).")
    }
    return Intent(Intent.ACTION_INSERT).apply {
        data = CalendarContract.Events.CONTENT_URI
        putExtra(CalendarContract.Events.TITLE, "${notice.notificationTitle} ($dateKindLabel)")
        putExtra(CalendarContract.Events.DESCRIPTION, description)
        putExtra(CalendarContract.EXTRA_EVENT_ALL_DAY, true)
        putExtra(CalendarContract.EXTRA_EVENT_BEGIN_TIME, utcBeginMillis)
        putExtra(CalendarContract.EXTRA_EVENT_END_TIME, utcEndMillis)
    }
}

@Composable
private fun MetricBadge(
    label: String,
    value: String,
    accent: Color,
) {
    val colors = SunehaDesign.colors
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = colors.subtle,
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Column(modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = colors.secondaryInk,
            )
            Text(
                text = value,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.SemiBold,
                color = accent,
            )
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TagGroup(
    title: String,
    tags: List<String>,
    tint: Color,
    onTagClick: (String) -> Unit,
) {
    val colors = SunehaDesign.colors
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            text = title,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            color = colors.secondaryInk,
        )
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            tags.forEach { tag ->
                Surface(
                    shape = RoundedCornerShape(999.dp),
                    color = colors.subtle,
                    border = BorderStroke(1.dp, colors.hairline),
                    modifier = Modifier
                        .clip(RoundedCornerShape(999.dp))
                        .clickable { onTagClick(tag) },
                ) {
                    Text(
                        text = tag,
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.Medium,
                        color = tint,
                        modifier = Modifier.padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
        }
    }
}
