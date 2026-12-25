package at.stefl.kinora.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.unit.dp
import at.stefl.kinora.R
import at.stefl.kinora.shared.Format
import at.stefl.kinora.shared.palette

/** How a whole number is shown and typed. */
internal enum class Shape {
    COUNT,
    /** Seconds, as minutes and seconds. */
    CLOCK,
    /** Minutes, as hours and minutes. */
    HOURS,
}

@Composable
private fun textOf(value: Int, shape: Shape): String =
    when (shape) {
        Shape.COUNT -> Format.count(value)
        Shape.CLOCK -> Format.clock(value * 1000L)
        Shape.HOURS -> hoursText(value.toLong())
    }

/** A number with less and more beside it. A tap on the number itself asks for another one. */
@Composable
internal fun Stepper(
    label: String,
    value: Int,
    step: Int,
    range: IntRange,
    shape: Shape = Shape.COUNT,
    text: String = textOf(value, shape),
    change: (Int) -> Unit,
) {
    var typing by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier.fillMaxWidth().padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, Modifier.weight(1f))
        val less = stringResource(R.string.less, label)
        val more = stringResource(R.string.more_of, label)
        TextButton({ change((value - step).coerceIn(range)) }) {
            Text("−", Modifier.semantics { contentDescription = less }, style = Type.sentence)
        }
        Box(
            Modifier.heightIn(min = 44.dp)
                .clip(CircleShape)
                .background(palette.pale)
                .clickable(
                    onClickLabel = stringResource(R.string.type_value),
                    role = Role.Button,
                ) {
                    typing = true
                }
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, style = Type.title)
        }
        TextButton({ change((value + step).coerceIn(range)) }) {
            Text("+", Modifier.semantics { contentDescription = more }, style = Type.sentence)
        }
    }
    if (typing)
        TypeDialog(label, value, range, shape, { typing = false }) {
            typing = false
            change(it)
        }
}

@Composable
private fun TypeDialog(
    label: String,
    value: Int,
    range: IntRange,
    shape: Shape,
    onCancel: () -> Unit,
    onSave: (Int) -> Unit,
) {
    val two = shape != Shape.COUNT
    var first by rememberSaveable { mutableStateOf("${if (two) value / 60 else value}") }
    var second by rememberSaveable { mutableStateOf("${value % 60}") }
    val typed =
        if (!two) first.toIntOrNull()
        else if (first.isEmpty() && second.isEmpty()) null
        else (first.toIntOrNull() ?: 0) * 60 + (second.toIntOrNull() ?: 0)
    val good = typed?.takeIf { it in range }
    val save = { if (good != null) onSave(good) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { focus.requestFocus() }
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(label) },
        text = {
            Column {
                Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(10.dp)) {
                    WholeField(
                        when (shape) {
                            Shape.COUNT -> null
                            Shape.CLOCK -> stringResource(R.string.minutes_field)
                            Shape.HOURS -> stringResource(R.string.hours_field)
                        },
                        first,
                        good == null,
                        last = !two,
                        Modifier.weight(1f).focusRequester(focus),
                        save,
                    ) {
                        first = it
                    }
                    if (two)
                        WholeField(
                            stringResource(
                                if (shape == Shape.CLOCK) R.string.seconds_field
                                else R.string.minutes_field
                            ),
                            second,
                            good == null,
                            last = true,
                            Modifier.weight(1f),
                            save,
                        ) {
                            second = it
                        }
                }
                Quiet(
                    stringResource(
                        R.string.type_range,
                        textOf(range.first, shape),
                        textOf(range.last, shape),
                    ),
                    Modifier.padding(top = 8.dp),
                    if (good == null) palette.heart else palette.quiet,
                )
            }
        },
        confirmButton = {
            TextButton(save, enabled = good != null) {
                Text(
                    stringResource(R.string.save),
                    color = if (good != null) palette.text else palette.quiet.copy(alpha = 0.4f),
                )
            }
        },
        dismissButton = { TextButton(onCancel) { Text(stringResource(R.string.cancel)) } },
    )
}

/** A field for a whole number. What is there is selected, so that typing replaces it. */
@Composable
private fun WholeField(
    label: String?,
    value: String,
    wrong: Boolean,
    last: Boolean,
    modifier: Modifier,
    onDone: () -> Unit,
    change: (String) -> Unit,
) {
    var field by remember { mutableStateOf(TextFieldValue(value)) }
    OutlinedTextField(
        field,
        {
            val clean = it.text.replace('−', '-')
            if (clean.length <= 6 && clean.all { c -> c in '0'..'9' || c == '-' }) {
                field = it.copy(text = clean)
                change(clean)
            }
        },
        modifier.onFocusChanged {
            if (it.isFocused) field = field.copy(selection = TextRange(0, field.text.length))
        },
        label = label?.let { { Text(it, maxLines = 1) } },
        singleLine = true,
        isError = wrong,
        keyboardOptions =
            KeyboardOptions(
                keyboardType = KeyboardType.Number,
                imeAction = if (last) ImeAction.Done else ImeAction.Next,
            ),
        keyboardActions = KeyboardActions(onDone = { onDone() }),
    )
}
