package me.ditom.downwind.ui

import android.Manifest
import android.content.ClipboardManager
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.isImeVisible
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.text.style.TextAlign
import me.ditom.downwind.presentation.HomeStage
import me.ditom.downwind.presentation.MotionLevel
import me.ditom.downwind.presentation.addedJobWaits
import me.ditom.downwind.presentation.animates
import me.ditom.downwind.presentation.higherThanPreferred
import me.ditom.downwind.presentation.homeStage
import me.ditom.downwind.presentation.homeTopSpace
import me.ditom.downwind.presentation.motionMillis
import me.ditom.downwind.ui.components.LocalThumbnailsEnabled
import me.ditom.downwind.ui.theme.MinTouchTarget
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.key
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import me.ditom.downwind.ui.theme.Borders
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import me.ditom.downwind.AppPreferences
import me.ditom.downwind.HomeViewModel
import me.ditom.downwind.Lookup
import me.ditom.downwind.R
import me.ditom.downwind.engine.YouTubeFormat
import me.ditom.downwind.engine.YouTubeListing
import me.ditom.downwind.presentation.OptionCount
import me.ditom.downwind.presentation.listedCount
import me.ditom.downwind.presentation.listingDetails
import me.ditom.downwind.presentation.optionCount
import me.ditom.downwind.ui.components.Appear
import me.ditom.downwind.ui.components.PrimaryButton
import me.ditom.downwind.ui.theme.Downwind
import me.ditom.downwind.ui.theme.MotionTokens
import me.ditom.downwind.ui.theme.Radii

/**
 * Home: a link, a check, then what was found and what to choose. Check URL only looks the video up; nothing downloads
 * until the review is confirmed. After Start the app stays here and tells the shell, which shows the confirmation.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun HomeScreen(
    activity: ComponentActivity, model: HomeViewModel, preferences: AppPreferences, onAdded: () -> Unit,
) {
    val focus = LocalFocusManager.current
    val spacing = Downwind.spacing
    var typing by remember { mutableStateOf(false) }
    val add = { if (model.add()) onAdded() }
    // Ask once per download for the progress notification; the download starts whatever the answer.
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { add() }
    val loading = model.lookup == Lookup.Loading
    val fetch = {
        focus.clearFocus()
        model.fetch()
    }
    val ready = model.lookup as? Lookup.Ready
    val selected = model.selected

    // The review keeps what it shows until it has slid away, even though adding clears the listing.
    var review by remember { mutableStateOf<Pair<YouTubeListing, YouTubeFormat>?>(null) }
    var started by remember { mutableStateOf(false) }
    LaunchedEffect(model.confirming) {
        if (model.confirming && ready != null && selected != null) review = ready.listing to selected
        // The link was replaced or the listing dropped while the review was open: it has nothing left to confirm.
        else if (!model.confirming && !started) review = null
    }

    // Until a video is found the wordmark and link group rest around the upper quarter; the keyboard lifts them only as
    // far as it must. A result takes them to the top, where the wordmark moves into the bar beside the Status Center.
    val density = LocalDensity.current
    val keyboard = WindowInsets.isImeVisible
    val motion = LocalExperience.current.motion
    val stage = homeStage(loading, ready != null)
    var availablePx by remember { mutableFloatStateOf(0f) }
    var restingPx by remember { mutableFloatStateOf(0f) }
    var groupPx by remember { mutableFloatStateOf(0f) }
    val moveMillis = if (motion.animates) motionMillis(MotionTokens.SCREEN_TRANSITION, motion) else 0
    val top by animateDpAsState(
        with(density) { homeTopSpace(stage, restingPx, availablePx, groupPx).toDp() },
        tween(moveMillis), label = "homeTop",
    )
    // With a result the header closes up: less between its parts and nothing of its own above the link field.
    val headerGap by animateDpAsState(if (ready != null) spacing.s else spacing.m, tween(moveMillis), label = "headerGap")
    val headerTop by animateDpAsState(if (ready != null) 0.dp else spacing.s, tween(moveMillis), label = "headerTop")

    val formatKind = ready?.let { rememberFormatKind(model, it.listing) }
    // A new result, a cleared one, each kind of choice and the complete list start at their top.
    val pageScroll = key(ready?.listing?.videoId) { rememberScrollState() }
    val listScroll = key(ready?.listing?.videoId, formatKind?.value, model.showAll) { rememberScrollState() }

    Column(Modifier.fillMaxSize()) {
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val height = constraints.maxHeight
            SideEffect {
                availablePx = height.toFloat()
                if (!keyboard) restingPx = height.toFloat()
            }
            Column(
                Modifier.fillMaxSize().verticalScroll(pageScroll)
                    .padding(start = spacing.l, end = spacing.l, top = headerTop, bottom = spacing.s),
            ) {
                PinnedAboveList(
                    viewportPx = height - with(density) { headerTop.roundToPx() + spacing.s.roundToPx() },
                    topPx = with(density) { top.roundToPx() },
                    pinned = {
                        Column(verticalArrangement = Arrangement.spacedBy(headerGap)) {
                            LinkGroup(
                                model, onTyping = { typing = it }, onFetch = fetch,
                                gap = headerGap, moveMillis = moveMillis,
                                // Only the resting arrangement is measured; a result's shorter group has no say in it.
                                Modifier.padding(top = top).onSizeChanged {
                                    if (stage != HomeStage.RESULT) groupPx = it.height.toFloat()
                                },
                            )
                            model.message?.let { Text(it, Modifier.semantics { liveRegion = LiveRegionMode.Polite }) }
                            when (val lookup = model.lookup) {
                                Lookup.Idle -> Unit
                                Lookup.Loading -> LoadingSkeleton()
                                is Lookup.Failed -> Text(
                                    lookup.message,
                                    color = MaterialTheme.colorScheme.error,
                                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                                )
                                is Lookup.Ready -> {
                                    // Sets the link and its actions apart from what was found, quietly, in every theme.
                                    HorizontalDivider(
                                        thickness = Borders.hairline, color = Downwind.colors.hairline.copy(alpha = 0.7f),
                                    )
                                    VideoHeader(model, lookup.listing, checkNotNull(formatKind))
                                }
                            }
                        }
                    },
                    list = {
                        if (ready != null && formatKind != null && ready.listing.metadata.formats.isNotEmpty()) {
                            // No scrollbar is drawn; a row cut off at the edge shows that there is more.
                            Column(Modifier.padding(top = spacing.m).verticalScroll(listScroll)) {
                                FormatList(model, ready.listing, formatKind.value)
                            }
                        }
                    },
                )
            }
        }
        if (ready != null && selected != null) SelectionBar(model, selected)
        else if (ready != null && ready.listing.metadata.formats.isNotEmpty()) NoChoiceNote()
        else if (preferences.tips) {
            // Kept in place but unseen during a check, so that the group above does not move when it starts.
            HomeTip(
                activity, typing = typing, lookupActive = loading, listingShown = ready != null,
                modifier = Modifier.padding(horizontal = spacing.l).padding(bottom = spacing.m, top = spacing.xs)
                    .then(if (loading) Modifier.alpha(0f).clearAndSetSemantics {} else Modifier),
            )
        }
    }

    review?.let { (listing, format) ->
        ReviewSheet(
            listing = listing, format = format,
            queued = addedJobWaits(model.queue),
            onStart = {
                started = true
                if (model.confirm()) {
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                        activity.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
                        PackageManager.PERMISSION_GRANTED
                    ) permission.launch(Manifest.permission.POST_NOTIFICATIONS)
                    else add()
                }
            },
            onCancel = {
                model.dismissConfirmation()
                review = null
            },
            onClosed = {
                review = null
                started = false
            },
        )
    }
    model.offered?.let { offered ->
        ConfirmDialog(
            title = stringResource(R.string.home_replace_title),
            text = stringResource(R.string.home_replace_text, model.url, offered.url),
            confirm = stringResource(R.string.home_replace),
            onConfirm = model::acceptOffer,
            onDismiss = model::declineOffer,
            dismiss = stringResource(R.string.home_keep),
        )
    }
}

/** The name on Home: over the link while there is no result, in the top bar beside the Status Center with one. */
@Composable
internal fun HomeWordmark(modifier: Modifier = Modifier) {
    Text(
        stringResource(R.string.brand_wordmark), style = MaterialTheme.typography.headlineMedium,
        textAlign = TextAlign.Center, modifier = modifier.semantics { heading() },
    )
}

/** The wordmark, the link and what can be done with it: the part of Home that is always there. */
@Composable
private fun LinkGroup(
    model: HomeViewModel, onTyping: (Boolean) -> Unit, onFetch: () -> Unit, gap: Dp, moveMillis: Int, modifier: Modifier,
) {
    val context = LocalContext.current
    val spacing = Downwind.spacing
    val loading = model.lookup == Lookup.Loading
    Column(modifier) {
        // With a result it leaves for the top bar, and the link field closes up over its place.
        AnimatedVisibility(
            visible = model.lookup !is Lookup.Ready,
            enter = fadeIn(tween(moveMillis)) + expandVertically(tween(moveMillis)),
            exit = fadeOut(tween(moveMillis)) + shrinkVertically(tween(moveMillis)),
        ) {
            HomeWordmark(Modifier.fillMaxWidth().padding(bottom = spacing.s + spacing.m))
        }
        LinkField(model, onTyping = onTyping, onGo = onFetch)
        Row(
            Modifier.fillMaxWidth().padding(top = gap).semantics { liveRegion = LiveRegionMode.Polite },
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.s),
        ) {
            // While a check runs, Cancel takes the place of Paste, so the one row holds both ways forward.
            if (loading) {
                TextButton(onClick = model::cancelFetch, modifier = Modifier.heightIn(min = MinTouchTarget)) {
                    Icon(painterResource(R.drawable.ic_close), null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(stringResource(R.string.home_cancel))
                }
            } else {
                // The clipboard is read here and nowhere else: only when this button is pressed.
                TextButton(
                    onClick = {
                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                        val item = clipboard.primaryClip?.takeIf { it.itemCount > 0 }?.getItemAt(0)
                        model.paste(item?.text ?: item?.uri?.toString())
                    },
                    modifier = Modifier.heightIn(min = MinTouchTarget),
                ) {
                    Icon(painterResource(R.drawable.ic_content_paste), null, Modifier.padding(end = 8.dp).size(18.dp))
                    Text(stringResource(R.string.home_paste))
                }
            }
            // After a failed check that another try could pass, this button says Retry. Any change of the link
            // drops the failure, so Retry never checks a link other than the one that failed.
            val retry = (model.lookup as? Lookup.Failed)?.retryable == true
            PrimaryButton(
                stringResource(if (retry) R.string.home_retry else R.string.home_check),
                onClick = onFetch,
                enabled = !loading && model.url.isNotBlank(),
                busy = loading,
                busyText = stringResource(R.string.home_checking_button),
                quiet = model.lookup is Lookup.Ready,
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun LinkField(model: HomeViewModel, onTyping: (Boolean) -> Unit, onGo: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    val shape = RoundedCornerShape(Radii.medium)
    OutlinedTextField(
        value = model.url,
        onValueChange = model::editUrl,
        label = { Text(stringResource(R.string.home_link_label)) },
        singleLine = true,
        shape = shape,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = scheme.primary,
            unfocusedBorderColor = Downwind.colors.outline,
            focusedLabelColor = scheme.onSurfaceVariant,
            unfocusedLabelColor = scheme.onSurfaceVariant,
            focusedContainerColor = Color.Transparent,
            unfocusedContainerColor = Color.Transparent,
            cursorColor = scheme.primary,
        ),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, autoCorrectEnabled = false, imeAction = ImeAction.Go),
        keyboardActions = KeyboardActions(onGo = { onGo() }),
        trailingIcon = if (model.url.isEmpty()) null else {
            {
                IconButton(onClick = model::clear) {
                    Icon(painterResource(R.drawable.ic_close), stringResource(R.string.home_clear))
                }
            }
        },
        modifier = Modifier.fillMaxWidth().onFocusChanged { onTyping(it.isFocused) },
    )
}

/** How much room the list of choices needs to scroll on its own, at the ordinary text size. */
private val MIN_LIST = 180.dp

/**
 * [pinned] over [list]. While at least [MIN_LIST] is left under [pinned] in [viewportPx], the list takes exactly that and
 * scrolls by itself, so everything above it stays put. Otherwise (keyboard, landscape, a short window, large text) the
 * list is laid out at its full length and the page around both scrolls as one, so nothing is ever out of reach. Neither
 * is recreated between the two, so the link field keeps its focus. [topPx], the space still animating away above the
 * group, does not count against the list.
 */
@Composable
private fun PinnedAboveList(viewportPx: Int, topPx: Int, pinned: @Composable () -> Unit, list: @Composable () -> Unit) {
    val density = LocalDensity.current
    val minList = with(density) { (MIN_LIST * maxOf(1f, density.fontScale)).roundToPx() }
    Layout(contents = listOf(pinned, list)) { (above, below), constraints ->
        val loose = constraints.copy(minHeight = 0, maxHeight = Constraints.Infinity)
        val head = above.map { it.measure(loose) }
        val headHeight = head.sumOf { it.height }
        val room = viewportPx - (headHeight - topPx)
        val rest = below.map {
            // A finite height far beyond any list lets a scrolling column take its full length.
            it.measure(constraints.copy(minHeight = 0, maxHeight = if (room >= minList) {
                maxOf(minList, viewportPx - headHeight)
            } else 100_000))
        }
        layout(constraints.maxWidth, headHeight + rest.sumOf { it.height }) {
            head.forEach { it.place(0, 0) }
            rest.forEach { it.place(0, headHeight) }
        }
    }
}

/** What was found and what kind of choice to show. The header appears with a short fade. */
@Composable
private fun VideoHeader(model: HomeViewModel, listing: YouTubeListing, kind: MutableState<Kind>) {
    val experience = LocalExperience.current
    val metadata = listing.metadata
    Appear(MotionTokens.METADATA_APPEAR, key = listing.videoId) { MediaHeader(listing, 120.dp) }
    if (metadata.formats.isEmpty()) {
        Text(stringResource(R.string.home_no_formats))
        return
    }
    val counted = optionCount(experience.profile)
    if (counted != OptionCount.NONE) {
        val complete = listingDetails(experience.profile, model.showAll).completeList
        val count = listedCount(metadata.formats, complete, model.kept.all)
        val source = if (counted == OptionCount.ALL_WITH_SOURCES) {
            " " + pluralStringResource(R.plurals.format_extracted, metadata.formatCount, metadata.formatCount)
        } else ""
        Hint(pluralStringResource(R.plurals.format_count, count, count) + source)
    }
    FormatKindSelector(model, listing, kind)
}

/**
 * Where the preferences left nothing to select: every choice of the kind is marked unplayable and avoidance is on. The
 * choices stay listed with their warnings; the user picks one, or turns the setting off.
 */
@Composable
private fun NoChoiceNote() {
    val spacing = Downwind.spacing
    val shape = RoundedCornerShape(Radii.large)
    Text(
        stringResource(R.string.home_none_playable),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.fillMaxWidth().padding(horizontal = spacing.l, vertical = spacing.xs)
            .clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
            .border(Borders.hairline, Downwind.colors.hairline, shape)
            .padding(spacing.m).semantics { liveRegion = LiveRegionMode.Polite },
    )
}

/**
 * The current choice and the way on: a panel of its own above the dock, so it never needs scrolling to and nothing
 * scrolls behind it. A raised fill and a hairline set it apart from the choices, in every theme. With large text the
 * button goes under the choice, so that neither is squeezed.
 */
@Composable
private fun SelectionBar(model: HomeViewModel, selected: YouTubeFormat) {
    val spacing = Downwind.spacing
    val terminology = LocalExperience.current.terminology
    val shape = RoundedCornerShape(Radii.large)
    val panel = Modifier.fillMaxWidth().padding(horizontal = spacing.l, vertical = spacing.xs)
        .clip(shape).background(MaterialTheme.colorScheme.surfaceVariant)
        .border(Borders.hairline, Downwind.colors.hairline, shape)
        .padding(start = spacing.m, end = spacing.s, top = spacing.s, bottom = spacing.s)
    // Said only when the preferred quality could be met by nothing lower, which contradicts what was asked.
    val higher = higherThanPreferred(model.preselected, selected, model.preferences)
    val note: @Composable () -> Unit = {
        if (higher != null) {
            Text(
                stringResource(R.string.home_higher_quality, higher.preferred, higher.selected),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
            )
        }
    }
    val choice: @Composable (Modifier) -> Unit = {
        Column(it) {
            Text(formatTitle(selected, terminology), style = MaterialTheme.typography.titleSmall)
            SizeLabel(selected)
        }
    }
    val review: @Composable (Modifier) -> Unit = {
        PrimaryButton(
            stringResource(R.string.home_review),
            onClick = model::requestConfirmation,
            enabled = model.queue.ready,
            modifier = it,
        )
    }
    if (LocalDensity.current.fontScale >= STACKED_PANEL_FONT_SCALE) {
        Column(panel, verticalArrangement = Arrangement.spacedBy(spacing.s)) {
            note()
            choice(Modifier)
            review(Modifier.fillMaxWidth())
        }
    } else {
        Column(panel, verticalArrangement = Arrangement.spacedBy(spacing.xs)) {
            note()
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
                choice(Modifier.weight(1f))
                review(Modifier)
            }
        }
    }
}

/** From this text size on, the selection panel is too narrow for the choice and the button side by side. */
private const val STACKED_PANEL_FONT_SCALE = 1.3f

/**
 * A provisional outline of the video information and the quality choices while the check runs: plain shapes, no text,
 * no request. The picture box is left out when pictures are off. Full motion adds one slow fade of the whole block (a
 * single layer, drawn without recomposition); reduced motion and none keep it still. It is decorative and silent: the
 * action row announces the check.
 */
@Composable
private fun LoadingSkeleton() {
    val spacing = Downwind.spacing
    val pulse = if (LocalExperience.current.motion == MotionLevel.FULL) {
        rememberInfiniteTransition(label = "skeleton").animateFloat(
            0.5f, 1f, infiniteRepeatable(tween(900, easing = LinearEasing), RepeatMode.Reverse), label = "pulse",
        )
    } else null
    Column(
        Modifier.fillMaxWidth().clearAndSetSemantics {}.graphicsLayer { alpha = pulse?.value ?: 1f },
        verticalArrangement = Arrangement.spacedBy(spacing.m),
    ) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(spacing.m)) {
            if (LocalThumbnailsEnabled.current) Bone(Modifier.width(120.dp).aspectRatio(16f / 9f))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(spacing.s)) {
                Bone(Modifier.fillMaxWidth(0.9f).height(16.dp))
                Bone(Modifier.fillMaxWidth(0.6f).height(16.dp))
                Bone(Modifier.fillMaxWidth(0.4f).height(12.dp))
            }
        }
        Bone(Modifier.fillMaxWidth().height(40.dp))
        repeat(3) { Bone(Modifier.fillMaxWidth().height(56.dp), Radii.medium) }
    }
}

@Composable
private fun Bone(modifier: Modifier, radius: androidx.compose.ui.unit.Dp = Radii.small) {
    Box(modifier.clip(RoundedCornerShape(radius)).background(MaterialTheme.colorScheme.surfaceVariant))
}
