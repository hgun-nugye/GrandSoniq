package ntu.ntth.grandsoniq.feature.auth.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.SnapPosition
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.BottomSheetDefaults
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.launch
import ntu.ntth.grandsoniq.R
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqOnAccent
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqPanel
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextMuted
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTextPrimary
import ntu.ntth.grandsoniq.ui.theme.GrandSoniqTheme
import java.util.Calendar
import java.util.GregorianCalendar
import java.util.Locale
import kotlin.math.abs

private const val FirstBirthYear = 1900
private val WheelRowHeight = 42.dp

internal data class BirthdayDate(val year: Int, val month: Int, val day: Int) {
    fun monthLimit(today: BirthdayDate): Int = if (year == today.year) today.month else 12

    fun dayLimit(today: BirthdayDate): Int =
        if (year == today.year && month == today.month) today.day
        else GregorianCalendar(year, month - 1, 1).getActualMaximum(Calendar.DAY_OF_MONTH)

    fun clampedTo(today: BirthdayDate): BirthdayDate {
        val withYear = copy(year = year.coerceIn(FirstBirthYear, today.year))
        val withMonth = withYear.copy(month = month.coerceIn(1, withYear.monthLimit(today)))
        return withMonth.copy(day = day.coerceIn(1, withMonth.dayLimit(today)))
    }

    fun storedValue(): String = String.format(Locale.ROOT, "%04d-%02d-%02d", year, month, day)

    fun label(): String = String.format(Locale.ROOT, "%02d/%02d/%04d", day, month, year)

    companion object {
        fun fromStoredValue(value: String?): BirthdayDate? {
            val parts = value?.split('-') ?: return null
            if (parts.size != 3) return null
            return BirthdayDate(
                year = parts[0].toIntOrNull() ?: return null,
                month = parts[1].toIntOrNull() ?: return null,
                day = parts[2].toIntOrNull() ?: return null
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BirthdayPickerSheet(
    value: String?,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    val today = remember {
        val calendar = Calendar.getInstance()
        BirthdayDate(
            calendar.get(Calendar.YEAR),
            calendar.get(Calendar.MONTH) + 1,
            calendar.get(Calendar.DAY_OF_MONTH)
        )
    }
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary,
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        scrimColor = Color.Black.copy(alpha = 0.55f),
        dragHandle = { BottomSheetDefaults.DragHandle(color = GrandSoniqTextMuted.copy(alpha = 0.55f)) }
    ) {
        BirthdayPickerContent(value, today, onDismiss, onConfirm)
    }
}

@Composable
private fun BirthdayPickerContent(
    value: String?,
    today: BirthdayDate,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit
) {
    var draft by rememberSaveable(value) { mutableStateOf(value) }
    val selected = (BirthdayDate.fromStoredValue(draft) ?: today).clampedTo(today)
    fun update(date: BirthdayDate) {
        draft = date.clampedTo(today).storedValue()
    }

    val days = 1..selected.dayLimit(today)
    val months = 1..selected.monthLimit(today)
    val years = FirstBirthYear..today.year
    val dayState = key(days.last) { rememberLazyListState(selected.day - days.first) }
    val monthState = key(months.last) { rememberLazyListState(selected.month - months.first) }
    val yearState = rememberLazyListState(selected.year - years.first)
    val isScrolling = dayState.isScrollInProgress || monthState.isScrollInProgress || yearState.isScrollInProgress

    Column(
        modifier = Modifier.fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 20.dp)
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.birthday_title),
                modifier = Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold
            )
            IconButton(onClick = onDismiss) {
                Icon(Icons.Filled.Close, contentDescription = stringResource(R.string.birthday_close_desc))
            }
        }
        Text(selected.label(), color = GrandSoniqTextMuted, style = MaterialTheme.typography.titleMedium)
        Row(
            Modifier.fillMaxWidth().padding(top = 20.dp, bottom = 6.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            listOf(
                stringResource(R.string.birthday_day),
                stringResource(R.string.birthday_month),
                stringResource(R.string.birthday_year)
            ).forEach { label ->
                Box(Modifier.weight(1f), contentAlignment = Alignment.Center) {
                    Text(label, color = GrandSoniqTextMuted, style = MaterialTheme.typography.labelLarge)
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            Box(
                Modifier.fillMaxWidth().height(WheelRowHeight)
                    .background(GrandSoniqAccent.copy(alpha = 0.09f), RoundedCornerShape(14.dp))
            )
            Row(Modifier.fillMaxWidth()) {
                DateWheel(days, stringResource(R.string.birthday_day), dayState, Modifier.weight(1f)) {
                    update(selected.copy(day = it))
                }
                DateWheel(months, stringResource(R.string.birthday_month), monthState, Modifier.weight(1f)) {
                    update(selected.copy(month = it))
                }
                DateWheel(years, stringResource(R.string.birthday_year), yearState, Modifier.weight(1f)) {
                    update(selected.copy(year = it))
                }
            }
        }
        Button(
            onClick = {
                onConfirm(selected.copy(
                    day = days.first + dayState.centeredIndex(),
                    month = months.first + monthState.centeredIndex(),
                    year = years.first + yearState.centeredIndex()
                ).clampedTo(today).storedValue())
            },
            enabled = !isScrolling,
            modifier = Modifier.fillMaxWidth().padding(top = 20.dp).heightIn(min = 52.dp),
            shape = RoundedCornerShape(14.dp),
            colors = ButtonDefaults.buttonColors(
                containerColor = GrandSoniqAccent,
                contentColor = GrandSoniqOnAccent
            )
        ) {
            Text(stringResource(R.string.onboarding_confirm), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        }
    }
}

private fun LazyListState.centeredIndex(): Int {
    val layout = layoutInfo
    val center = (layout.viewportStartOffset + layout.viewportEndOffset) / 2
    return layout.visibleItemsInfo.minByOrNull { abs(it.offset + it.size / 2 - center) }?.index
        ?: firstVisibleItemIndex
}

@Composable
private fun DateWheel(
    values: IntRange,
    label: String,
    state: LazyListState,
    modifier: Modifier,
    onSelected: (Int) -> Unit
) {
    val scope = rememberCoroutineScope()
    val select by rememberUpdatedState(onSelected)
    val center by remember(state) {
        derivedStateOf { state.centeredIndex() }
    }
    LaunchedEffect(state) {
        snapshotFlow { if (state.isScrollInProgress) null else state.centeredIndex() }
            .filterNotNull()
            .collect { select(values.first + it) }
    }

    LazyColumn(
        modifier = modifier.height(WheelRowHeight * 5),
        state = state,
        contentPadding = PaddingValues(vertical = WheelRowHeight * 2),
        flingBehavior = rememberSnapFlingBehavior(state, SnapPosition.Center),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        items(values.count()) { index ->
            val value = values.first + index
            val isSelected = index == center
            Box(
                modifier = Modifier.fillMaxWidth().height(WheelRowHeight)
                    .selectable(
                        selected = isSelected,
                        role = Role.RadioButton,
                        onClick = { scope.launch { state.animateScrollToItem(index) } }
                    )
                    .semantics { this.contentDescription = "$label $value" },
                contentAlignment = Alignment.Center
            ) {
                Text(
                    value.toString().padStart(2, '0'),
                    color = if (isSelected) GrandSoniqAccent else GrandSoniqTextMuted,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal
                )
            }
        }
    }
}

@Preview(name = "Chọn ngày sinh", widthDp = 360, showBackground = true)
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BirthdayPickerPreview() = GrandSoniqTheme(darkTheme = true, dynamicColor = false) {
    Surface(
        shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
        color = GrandSoniqPanel,
        contentColor = GrandSoniqTextPrimary
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            BottomSheetDefaults.DragHandle(color = GrandSoniqTextMuted.copy(alpha = 0.55f))
            BirthdayPickerContent("2002-08-12", BirthdayDate(2026, 12, 4), {}, {})
        }
    }
}
