package cn.kindyear.kwatermarkcam.ui

import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

@Composable
fun ColumnScope.CustomFieldInputs(
    name: String,
    value: String,
    onName: (String) -> Unit,
    onValue: (String) -> Unit,
    nameLabel: String,
    valueLabel: String,
) {
    OutlinedTextField(
        name, { onName(it.take(40)) }, Modifier.fillMaxWidth(),
        label = { Text(nameLabel) }, singleLine = true,
    )
    OutlinedTextField(
        value, { onValue(it.take(500)) }, Modifier.fillMaxWidth(),
        label = { Text(valueLabel) }, maxLines = 4,
    )
}
