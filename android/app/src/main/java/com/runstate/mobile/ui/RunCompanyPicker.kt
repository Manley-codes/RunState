package com.runstate.mobile.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.runstate.mobile.data.local.RunCompany

internal fun RunCompany.companyLabel(): String = when (this) {
    RunCompany.SOLO -> "Solo"
    RunCompany.PARTNER -> "With a partner"
    RunCompany.GROUP -> "With a group"
}

/** The same optional choice serves the next run and deliberate History corrections. */
@Composable
internal fun RunCompanySelectionDialog(
    selectedCompany: RunCompany?,
    onDismiss: () -> Unit,
    onSelect: (RunCompany?) -> Unit,
    enabled: Boolean = true
) {
    AlertDialog(onDismissRequest = onDismiss, modifier = Modifier.testTag("runCompanyDialog"),
        title = { Text("Running with") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Optional · choose for this run.")
                RunCompany.entries.forEach { company ->
                    TextButton(onClick = { onSelect(company) }, enabled = enabled,
                        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                            .testTag("runCompanyChoice:" + company.name)
                            .semantics { selected = company == selectedCompany }) {
                        Text(company.companyLabel())
                    }
                }
                TextButton(onClick = { onSelect(null) }, enabled = enabled,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp)
                        .testTag("runCompanyClear").semantics { selected = selectedCompany == null }) {
                    Text("Not recorded")
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } })
}
