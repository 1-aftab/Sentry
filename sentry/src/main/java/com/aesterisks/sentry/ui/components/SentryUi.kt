package com.aesterisks.sentry.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.aesterisks.sentry.theme.Ink

/**
 * The spacing scale. Every page uses these three numbers and nothing else, so rows, cards and
 * headings line up across the app.
 */
object Space {
    /** Left and right of every page. */
    val page = 16.dp
    /** Between two blocks of content. */
    val section = 22.dp
    /** Between a label and the card under it. */
    val gap = 10.dp
}

/** Flat content group — no card chrome; optional title renders as a section label. */
@Composable
fun JCard(
    modifier: Modifier = Modifier,
    border: Color = Ink.cardBorder,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(
        modifier = modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Space.gap),
    ) {
        if (title != null) {
            Text(
                title.uppercase(),
                color = Ink.text2,
                fontSize = 12.sp,
                letterSpacing = 0.6.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Medium,
            )
        }
        content()
    }
}

/** Label + live switch row. */
@Composable
fun JSwitch(
    title: String,
    subtitle: String? = null,
    checked: Boolean,
    enabled: Boolean = true,
    onChange: (Boolean) -> Unit,
) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 10.dp)) {
            Text(title, color = Ink.text, fontSize = 15.sp)
            if (subtitle != null) {
                Spacer(Modifier.height(2.dp))
                Text(subtitle, color = Ink.text2, fontSize = 12.5.sp, lineHeight = 16.sp)
            }
        }
        Switch(
            checked = checked,
            enabled = enabled,
            onCheckedChange = onChange,
            colors = SwitchDefaults.colors(
                checkedTrackColor = Ink.accent,
                checkedThumbColor = Ink.onAccent,
                uncheckedTrackColor = Ink.fill,
                uncheckedThumbColor = Ink.text2,
                uncheckedBorderColor = Ink.cardBorder,
            ),
        )
    }
}

/** Text field row with a label above it. */
@Composable
fun JField(
    label: String,
    value: String,
    secret: Boolean = false,
    singleLine: Boolean = true,
    numeric: Boolean = false,
    placeholder: String = "",
    onChange: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
        Text(label, color = Ink.text2, fontSize = 12.5.sp)
        OutlinedTextField(
            value = value,
            onValueChange = onChange,
            singleLine = singleLine,
            modifier = Modifier.fillMaxWidth(),
            placeholder = if (placeholder.isEmpty()) null else ({ Text(placeholder, color = Ink.text2.copy(alpha = 0.6f)) }),
            visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = KeyboardOptions(keyboardType = if (numeric) KeyboardType.Number else KeyboardType.Text),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = Color.Transparent,
                unfocusedBorderColor = Color.Transparent,
                focusedTextColor = Ink.text,
                unfocusedTextColor = Ink.text,
                cursorColor = Ink.accent,
                focusedContainerColor = Ink.fill,
                unfocusedContainerColor = Ink.fill,
            ),
            shape = RoundedCornerShape(12.dp),
            textStyle = MaterialTheme.typography.bodyMedium,
        )
    }
}

/** The one pop-up style of the app. Without [confirm] it only has a Close button. */
@Composable
fun JDialog(
    title: String,
    onDismiss: () -> Unit,
    confirm: String? = null,
    danger: Boolean = false,
    onConfirm: () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = Ink.card,
        shape = RoundedCornerShape(20.dp),
        title = {
            Text(title, color = Ink.text, fontSize = 17.sp, maxLines = 2, style = MaterialTheme.typography.titleMedium)
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(10.dp), content = content)
        },
        confirmButton = {
            if (confirm != null) {
                TextButton(onClick = onConfirm) { Text(confirm, color = if (danger) Ink.danger else Ink.accent) }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text(if (confirm == null) "Close" else "Cancel", color = Ink.text2) }
        },
    )
}

/** Small dim hint line. */
@Composable
fun JHint(text: String) {
    Text(text, color = Ink.text2, fontSize = 12.5.sp, lineHeight = 17.sp)
}
