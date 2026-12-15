package me.ditom.downwind.ui

import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import me.ditom.downwind.R
import me.ditom.downwind.TypographyChoice
import me.ditom.downwind.presentation.filledText
import me.ditom.downwind.presentation.forProfile
import me.ditom.downwind.ui.components.FlowSwitch
import me.ditom.downwind.ui.components.LocalHaptics
import me.ditom.downwind.ui.components.SelectionMark
import me.ditom.downwind.ui.components.choiceRow
import me.ditom.downwind.ui.theme.Borders
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MinTouchTarget
import me.ditom.downwind.ui.theme.Radii
import me.ditom.downwind.ui.theme.typography
import me.ditom.downwind.ui.components.ControlShapes
import me.ditom.downwind.ui.components.shapedClickable
import me.ditom.downwind.ui.components.shapedToggleable
import me.ditom.downwind.ui.components.shapedSelectable

/**
 * The frame of one Settings page: a scrolling column with the page margin set by the density and the groups a group gap
 * apart. The category's name is in the top bar (with its Reset, where it has one), so there is no heading here; the page
 * is announced by [title] as a pane. Wide windows keep the column at a readable width.
 */
@Composable
internal fun SettingsPage(
    title: String,
    scroll: ScrollState = rememberScrollState(),
    content: @Composable ColumnScope.() -> Unit,
) {
    val spacing = Downwind.spacing
    Box(
        Modifier.fillMaxSize().semantics { paneTitle = title }.verticalScroll(scroll),
        contentAlignment = Alignment.TopCenter,
    ) {
        Column(
            Modifier.widthIn(max = PageWidth).fillMaxWidth().padding(spacing.page),
            verticalArrangement = Arrangement.spacedBy(spacing.group),
            content = content,
        )
    }
}

/** A Settings description in the wording for the current profile; see [forProfile]. */
@Composable
internal fun profileText(simple: Int, advanced: Int = simple, full: Int = advanced, vararg args: Any): String =
    filledText(
        stringResource(forProfile(LocalExperience.current.profile, simple, advanced, full)),
        LocalConfiguration.current.locales[0], args,
    )

private val PageWidth = 640.dp

/** A titled group of rows, a row gap apart. Density widens or narrows that gap, never a touch target. */
@Composable
internal fun SettingsGroup(title: String, content: @Composable ColumnScope.() -> Unit) {
    val spacing = Downwind.spacing
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(spacing.s + spacing.rowExtra)) {
        SectionTitle(title)
        content()
    }
}

/**
 * A row of the Settings directory: a monochrome icon, the title, a one-line description, the current choices as a
 * summary and a chevron. The profile decides which of the two lines are there. The whole row opens its page.
 */
@Composable
internal fun SettingsDirectoryRow(
    icon: Int, title: String, description: String?, summary: String?, onClick: () -> Unit,
) {
    val scheme = MaterialTheme.colorScheme
    val spacing = Downwind.spacing
    val shape = RoundedCornerShape(Radii.medium)
    Row(
        Modifier.fillMaxWidth().heightIn(min = MinTouchTarget).clip(shape).background(scheme.surface)
            .border(Borders.hairline, Downwind.colors.hairline, shape)
            .shapedClickable(shape, role = Role.Button, onClick = onClick)
            .padding(horizontal = spacing.m, vertical = spacing.m),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Box(
            Modifier.size(40.dp).clip(RoundedCornerShape(Radii.small)).background(scheme.onSurface.copy(alpha = 0.07f)),
            contentAlignment = Alignment.Center,
        ) { Icon(painterResource(icon), null, Modifier.size(22.dp), tint = scheme.onSurface) }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            description?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = scheme.onSurfaceVariant) }
            summary?.let { Text(it, style = MaterialTheme.typography.labelMedium, color = scheme.onSurface) }
        }
        Icon(painterResource(R.drawable.ic_chevron_right), null, Modifier.size(20.dp), tint = scheme.onSurfaceVariant)
    }
}

/** A switch row: title, optional explanation, and the [FlowSwitch]. The row is the switch for touch, keyboard and TalkBack. */
@Composable
internal fun FlowSwitchRow(
    title: String, checked: Boolean, onChange: (Boolean) -> Unit,
    summary: String? = null, enabled: Boolean = true,
) {
    val haptics = LocalHaptics.current
    Row(
        Modifier.fillMaxWidth()
            .shapedToggleable(
                value = checked, shape = ControlShapes.medium, enabled = enabled, role = Role.Switch,
                onValueChange = { haptics.toggle(it); onChange(it) },
            )
            .heightIn(min = MinTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Downwind.spacing.m),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(title)
            summary?.let { Hint(it) }
        }
        FlowSwitch(checked, enabled = enabled)
    }
}

/** One choice among several, as selectable rows with a mark; each may have a second line. */
@Composable
internal fun <T> OptionRows(
    options: List<T>, selected: T, label: @Composable (T) -> String, onSelect: (T) -> Unit,
    detail: (@Composable (T) -> String)? = null,
) {
    val haptics = LocalHaptics.current
    val spacing = Downwind.spacing
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.s + spacing.rowExtra)) {
        options.forEach { option ->
            val on = option == selected
            Row(
                Modifier.fillMaxWidth().choiceRow(on)
                    .shapedSelectable(on, ControlShapes.medium, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onSelect(option)
                    }
                    .heightIn(min = MinTouchTarget).padding(horizontal = spacing.m, vertical = spacing.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                SelectionMark(on)
                Column(Modifier.weight(1f)) {
                    Text(label(option))
                    detail?.let { Hint(it(option)) }
                }
            }
        }
    }
}

/**
 * A typeface Settings can offer. A new font is one more entry here, an enum value in [TypographyChoice] and a mapping in
 * `typography()`. [about] has a wording for each profile; give one value where they would not differ.
 */
internal class TypefaceOption(val choice: TypographyChoice, val name: Int, val aboutSimple: Int, val aboutDetailed: Int)

internal val typefaceOptions = listOf(
    TypefaceOption(
        TypographyChoice.DOWNWIND, R.string.typography_downwind,
        R.string.typography_downwind_about_simple, R.string.typography_downwind_about,
    ),
    TypefaceOption(
        TypographyChoice.MANROPE, R.string.typography_manrope,
        R.string.typography_manrope_about_simple, R.string.typography_manrope_about,
    ),
    TypefaceOption(
        TypographyChoice.SYSTEM, R.string.typography_system,
        R.string.typography_system_about_simple, R.string.typography_system_about,
    ),
)

/**
 * The typefaces as compact selector rows: a large "Aa" set in that typeface (its real type scale, in sp so the user's font
 * size applies), the name, one line about it and the selection mark.
 */
@Composable
internal fun TypefaceRows(selected: TypographyChoice, onSelect: (TypographyChoice) -> Unit) {
    val haptics = LocalHaptics.current
    val spacing = Downwind.spacing
    Column(Modifier.selectableGroup(), verticalArrangement = Arrangement.spacedBy(spacing.s + spacing.rowExtra)) {
        typefaceOptions.forEach { option ->
            val on = option.choice == selected
            val type = typography(option.choice)
            Row(
                Modifier.fillMaxWidth().choiceRow(on)
                    .shapedSelectable(on, ControlShapes.medium, role = Role.RadioButton) {
                        if (!on) haptics.tick()
                        onSelect(option.choice)
                    }
                    .heightIn(min = MinTouchTarget).padding(horizontal = spacing.m, vertical = spacing.s),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(spacing.m),
            ) {
                Text(
                    stringResource(R.string.typography_specimen), style = type.headlineSmall,
                    modifier = Modifier.widthIn(min = 44.dp).clearAndSetSemantics { },
                )
                Column(Modifier.weight(1f)) {
                    Text(stringResource(option.name), style = type.titleMedium)
                    Hint(profileText(option.aboutSimple, option.aboutDetailed))
                }
                SelectionMark(on)
            }
        }
    }
}

/** A heading that opens or closes the group of rows under it; the state is announced as well as drawn. */
@Composable
internal fun Disclosure(title: String, expanded: Boolean, onToggle: () -> Unit) {
    val state = stringResource(if (expanded) R.string.state_expanded else R.string.state_collapsed)
    Row(
        Modifier.fillMaxWidth().heightIn(min = MinTouchTarget)
            .shapedToggleable(expanded, ControlShapes.small, role = Role.Button, onValueChange = { onToggle() })
            .semantics { stateDescription = state },
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(title, style = MaterialTheme.typography.labelLarge, modifier = Modifier.weight(1f))
        Icon(painterResource(R.drawable.ic_expand), null, Modifier.rotate(if (expanded) 180f else 0f))
    }
}
