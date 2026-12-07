package com.runstate.mobile.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.runstate.mobile.data.local.MetricSource
import com.runstate.mobile.data.local.ReflectionBranch
import com.runstate.mobile.data.local.RunSplitStatus
import com.runstate.mobile.data.local.TelemetryCoverage
import com.runstate.mobile.runstyle.RunStyleEngine
import com.runstate.mobile.runstyle.RunStyleFamily
import com.runstate.mobile.runstyle.RunStyleFamilyEvidence
import com.runstate.mobile.runstyle.RunStyleInput
import com.runstate.mobile.runstyle.RunStyleReport
import com.runstate.mobile.runstyle.RunStyleRunEvaluation
import com.runstate.mobile.runstyle.RunStyleStage
import com.runstate.mobile.trails.RecordedRouteLocation

internal const val RUNSTYLE_LAB_TAG = "runStyleLab"
internal const val RUNSTYLE_CHECKLIST_TAG_PREFIX = "runStyleChecklist:"

internal fun runStyleReportFor(items: List<RunHistoryItem>): RunStyleReport =
    RunStyleEngine.analyze(items.map { item ->
        RunStyleInput(
            runId = item.runId,
            officialStartEpochMillis = item.officialStartEpochMillis,
            genuineGpsRun = item.isGpsRun && item.metricSource == MetricSource.GPS &&
                !item.isTestData && item.insightEligible,
            telemetryCoverage = item.telemetryCoverage,
            distanceMeters = item.distanceMeters,
            paceSecondsPerMeter = item.paceSecondsPerMeter,
            preRunEnergy = item.preRunEnergy,
            postRunEnergy = item.energy,
            energyQuestionVersion = item.energyQuestionVersion,
            postRunEnergyQuestionVersion = item.postRunEnergyQuestionVersion,
            effortRating = item.postRunEffortRating,
            effortQuestionVersion = item.postRunEffortQuestionVersion,
            intention = item.runIntention,
            routeLabel = item.routeLabel
        )
    })

@Composable
internal fun RunStyleLabPanel(report: RunStyleReport, modifier: Modifier = Modifier) {
    var expanded by rememberSaveable { mutableStateOf(false) }
    val shape = RoundedCornerShape(18.dp)
    val latest = report.evaluations.values.lastOrNull()
    Column(modifier.fillMaxWidth().testTag(RUNSTYLE_LAB_TAG)
        .background(Color(0xFFF2EEE4).copy(alpha = 0.98f), shape)
        .border(1.dp, Color(0xFFD6CBAE), shape)
        .padding(horizontal = 18.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("RUNSTYLE LAB · OWNER ONLY", color = Color(0xFF6B5D36), fontSize = 10.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.2.sp)
        Text(report.primaryFamily?.let { "Current lead · ${it.displayName}" }
            ?: "No pattern has earned a stage", color = Color(0xFF263029), fontSize = 20.sp,
            lineHeight = 25.sp, fontWeight = FontWeight.Medium)
        Text("Engine v${report.engineVersion} · ${report.eligibleRunCount} eligible GPS " +
            "${if (report.eligibleRunCount == 1) "run" else "runs"}. Missing details never count as failures.",
            color = Color(0xFF526348), fontSize = 12.sp, lineHeight = 18.sp)
        report.summaries.values.forEach { summary ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text(summary.family.displayName, color = Color(0xFF263029), fontSize = 13.sp,
                    fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                Text(summary.stage.displayName, color = stageColor(summary.stage), fontSize = 12.sp,
                    fontWeight = FontWeight.Bold)
            }
            Text("${summary.supportedCount} supported of ${summary.opportunityCount} opportunities" +
                if (summary.latestWindowSize == 0) "" else
                    " · latest ${summary.latestWindowSupported}/${summary.latestWindowSize}",
                color = Color(0xFF526348), fontSize = 11.sp, lineHeight = 16.sp)
        }
        TextButton(onClick = { expanded = !expanded }, modifier = Modifier.heightIn(min = 48.dp),
            colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFF263029))) {
            Text(if (expanded) "Hide latest evaluation" else "View latest evaluation")
        }
        if (expanded) {
            if (latest == null) {
                Text("No eligible saved GPS run is available yet.", color = Color(0xFF526348),
                    fontSize = 13.sp, lineHeight = 19.sp)
            } else {
                latest.evidence.values.forEach { EvidenceLine(it) }
                latest.stageAdvances.forEach { (family, stage) ->
                    Text("Stage change · ${family.displayName} reached ${stage.displayName}.",
                        color = Color(0xFF6B5D36), fontSize = 12.sp, fontWeight = FontWeight.Medium)
                }
            }
        }
    }
}

@Composable
private fun EvidenceLine(evidence: RunStyleFamilyEvidence) {
    val status = when {
        !evidence.opportunity -> "WAITING"
        evidence.supported -> "SUPPORTED"
        else -> "NOT SUPPORTED"
    }
    Column(Modifier.fillMaxWidth().padding(vertical = 3.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(evidence.family.displayName, color = Color(0xFF263029), fontSize = 12.sp,
                fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
            Text(status, color = if (evidence.supported) Color(0xFF46623D) else Color(0xFF766E5A),
                fontSize = 10.sp, fontWeight = FontWeight.Bold)
        }
        Text(evidence.explanation + if (evidence.comparisonRunIds.isEmpty()) "" else
            " ${evidence.comparisonRunIds.size} comparison ${if (evidence.comparisonRunIds.size == 1) "run" else "runs"} used.",
            color = Color(0xFF526348), fontSize = 11.sp, lineHeight = 16.sp)
    }
}

@Composable
internal fun RunStyleCharacteristicsChecklist(
    item: RunHistoryItem,
    evaluation: RunStyleRunEvaluation?,
    onEditEnergy: () -> Unit,
    onEditEffort: () -> Unit,
    onEditCompany: () -> Unit,
    detectedRoute: RecordedRouteLocation? = null,
    modifier: Modifier = Modifier
) {
    val detectedTrail = (detectedRoute as? RecordedRouteLocation.Matched)?.trail
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.fillMaxWidth().testTag(RUNSTYLE_CHECKLIST_TAG_PREFIX + item.runId)
        .background(Color.White.copy(alpha = 0.07f), shape)
        .border(1.dp, Color.White.copy(alpha = 0.16f), shape)
        .padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
        Text("RUNSTYLE CHARACTERISTICS · OWNER ONLY", color = Color(0xFFD6BC72), fontSize = 9.sp,
            fontWeight = FontWeight.Bold, letterSpacing = 1.0.sp)
        Text("Complete what is honest to add after the run. Starting Energy and intention stay " +
            "pre-run facts.", color = Color(0xFFCAD0C5), fontSize = 11.sp, lineHeight = 16.sp)
        CharacteristicRow("GPS evidence",
            if (item.isGpsRun && item.metricSource == MetricSource.GPS &&
                item.telemetryCoverage == TelemetryCoverage.COMPLETE) "Complete" else "Not complete",
            item.isGpsRun && item.metricSource == MetricSource.GPS &&
                item.telemetryCoverage == TelemetryCoverage.COMPLETE)
        CharacteristicRow("Run intention", item.runIntention?.trialLabel() ?: "Missing · next run",
            item.runIntention != null)
        CharacteristicRow("Route name", item.routeLabel ?: detectedTrail?.let {
            "${it.confidence.label}: ${it.name} · trial only, not used yet"
        } ?: "Missing · choose before the next run", !item.routeLabel.isNullOrBlank())
        CharacteristicRow("Starting Energy", item.preRunEnergy?.name?.lowercase()?.replaceFirstChar { it.uppercase() }
            ?: "Missing · cannot add later", item.preRunEnergy != null)
        CharacteristicRow("Finish Energy", item.energy.trialEnergyLabel(), item.energy.isTrialEnergy(),
            actionLabel = if (item.energy.isTrialEnergy()) "Edit" else "Add", onAction = onEditEnergy)
        CharacteristicRow("Effort", historyEffortLabel(item), item.postRunEffortRating != null,
            actionLabel = if (item.postRunEffortRating == null) "Add" else "Edit", onAction = onEditEffort)
        CharacteristicRow("Company", item.runCompany?.companyLabel() ?: "Missing · secondary context",
            item.runCompany != null, actionLabel = if (item.runCompany == null) "Add" else "Edit",
            onAction = onEditCompany)
        CharacteristicRow("Shoes", item.shoeLabel ?: "Not recorded · secondary context",
            !item.shoeLabel.isNullOrBlank())
        CharacteristicRow("Weather", item.weatherSummary ?: "Not recorded · secondary context",
            !item.weatherSummary.isNullOrBlank())
        CharacteristicRow("Splits", when (item.splitStatus) {
            RunSplitStatus.READY -> "Ready for future pace-shape testing"
            RunSplitStatus.PENDING -> "Still deriving"
            RunSplitStatus.UNAVAILABLE -> "Unavailable"
            null -> "Not recorded"
        }, item.splitStatus == RunSplitStatus.READY)
        evaluation?.evidence?.values?.forEach { evidence ->
            Text("${evidence.family.displayName}: " + when {
                !evidence.opportunity -> "waiting"
                evidence.supported -> "supported"
                else -> "not supported"
            } + " · ${evidence.explanation}", color = Color(0xFFF4F5ED), fontSize = 11.sp,
                lineHeight = 16.sp)
        }
    }
}


@Composable
private fun CharacteristicRow(
    label: String,
    value: String,
    ready: Boolean,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null
) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(if (ready) "READY" else "MISSING", color = if (ready) Color(0xFFAFC79D) else Color(0xFFD6BC72),
            fontSize = 9.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 3.dp))
        Column(Modifier.weight(1f)) {
            Text(label, color = Color(0xFFF4F5ED), fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Text(value, color = Color(0xFFCAD0C5), fontSize = 11.sp, lineHeight = 16.sp)
        }
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, modifier = Modifier.heightIn(min = 40.dp),
                colors = ButtonDefaults.textButtonColors(contentColor = Color(0xFFF4F5ED))) {
                Text(actionLabel, fontSize = 11.sp)
            }
        }
    }
}

private fun stageColor(stage: RunStyleStage): Color = when (stage) {
    RunStyleStage.NONE -> Color(0xFF766E5A)
    RunStyleStage.EARLY -> Color(0xFF65764F)
    RunStyleStage.FORMING -> Color(0xFF4F693E)
    RunStyleStage.ESTABLISHED -> Color(0xFF365A31)
}

private fun ReflectionBranch?.isTrialEnergy(): Boolean = this == ReflectionBranch.SPENT ||
    this == ReflectionBranch.FEELING_GOOD || this == ReflectionBranch.POWERED_UP

private fun ReflectionBranch?.trialEnergyLabel(): String = when (this) {
    ReflectionBranch.SPENT -> "Spent"
    ReflectionBranch.FEELING_GOOD -> "Feeling Good"
    ReflectionBranch.POWERED_UP -> "Powered Up"
    ReflectionBranch.NO_SELECTION -> "Not sure · add when known"
    null -> "Not recorded"
}

private fun com.runstate.mobile.data.local.RunIntention.trialLabel(): String = when (this) {
    com.runstate.mobile.data.local.RunIntention.KEEP_EASY -> "Keep it easy"
    com.runstate.mobile.data.local.RunIntention.STEADY -> "Steady"
    com.runstate.mobile.data.local.RunIntention.HARD_EFFORT -> "Hard effort"
}
