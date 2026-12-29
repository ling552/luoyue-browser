package com.seleneling.browser.ui.home

import com.seleneling.browser.ui.components.LyInsets
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.border
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.width
import androidx.compose.ui.semantics.contentDescription
import com.seleneling.browser.ui.glass.GlassStyle
import com.seleneling.browser.ui.glass.GlassSurface
import com.seleneling.browser.ui.glass.LocalGlass
import com.seleneling.browser.ui.theme.LocalLyPalette
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalViewConfiguration
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.zIndex
import com.seleneling.browser.data.Bookmark
import com.seleneling.browser.data.FavoriteTiles
import com.seleneling.browser.ui.components.Backing
import com.seleneling.browser.ui.components.LocalFaviconNetworkEnabled
import com.seleneling.browser.ui.components.SiteIcon
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LySurface
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary
import com.seleneling.browser.ui.theme.LyDivider
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.roundToInt

val LyBrandRed = Color(0xFFE5483F)
/** 图标原图是白底：浅色背景上加一圈极淡描边，免得白边和背景糊在一起。 */
private val LyLogoEdge = Color(0x1A000000)
private val TileShape = RoundedCornerShape(12.dp)
private val DropPlaceholder = Color(0x33245BC6)
private val MenuDelete = Color(0xFFE5483F)
const val FAVORITE_JIGGLE_DEG = 2.5f
const val FAVORITE_DRAG_SCALE = 1.12f

/**
 * 新标签页 / 主页：只显示「收藏」书签网格（设计稿 06 / 11 / 08b / 59 / 60）。
 * 「搜索或输入网址」只在底栏胶囊里，这里不重复。
 * [onWallpaper] 时品牌加浅色半透明托底；收藏放在一张连续卡片上（0.3.1）。
 */
@Composable
fun FavoritesHome(
    favorites: List<Bookmark>,
    isIncognito: Boolean,
    onWallpaper: Boolean,
    onOpen: (Bookmark) -> Unit,
    contentPadding: PaddingValues = PaddingValues(),
    modifier: Modifier = Modifier,
    /** 点顶部落月图标：进入快捷中心。 */
    onLogoClick: () -> Unit = {},
    onEdit: (Bookmark) -> Unit = {},
    onCopyLink: (Bookmark) -> Unit = {},
    onShare: (Bookmark) -> Unit = {},
    onRemoveFromHome: (Bookmark) -> Unit = {},
    onDelete: (Bookmark) -> Unit = {},
    onReorder: (List<String>) -> Unit = {},
    /** 截图 / 预览：强制显示某枚图标的长按菜单。 */
    previewMenuFor: Bookmark? = null,
    /** 截图 / 预览：进入抖动排序。 */
    previewReorder: Boolean = false,
    previewDraggingId: Long? = null,
    previewDropIndex: Int? = null,
    transparent: Boolean = false,
    logoCornerPercent: Int = HomeIconShape.DEFAULT_LOGO,
    favoriteCornerPercent: Int = HomeIconShape.DEFAULT_FAVORITE,
    onSearch: (String) -> Unit = {},
) {
    var searchText by rememberSaveable { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<Bookmark?>(null) }
    var reordering by remember { mutableStateOf(false) }
    var draggingId by remember { mutableStateOf<Long?>(null) }
    var dropIndex by remember { mutableStateOf<Int?>(null) }
    var working by remember(favorites.map { it.id }) { mutableStateOf(favorites) }

    val shownMenu = previewMenuFor ?: menuFor
    val inReorder = previewReorder || reordering
    val dragId = previewDraggingId ?: draggingId
    val dropAt = previewDropIndex ?: dropIndex
    val shown = if (inReorder) working else favorites

    fun persist(list: List<Bookmark>) {
        onReorder(list.map { it.id.toString() })
    }

    fun confirmReorder() {
        persist(working)
        reordering = false
        draggingId = null
        dropIndex = null
        menuFor = null
    }

    fun moveTo(id: Long, index: Int) {
        val cur = working.toMutableList()
        val from = cur.indexOfFirst { it.id == id }
        if (from < 0) return
        val item = cur.removeAt(from)
        val to = index.coerceIn(0, cur.size)
        cur.add(to, item)
        working = cur
        persist(cur)
    }

    // 0.3.19：长按菜单可关闭。根 Column 包进 Box，遮罩放根部、菜单移到遮罩之上。
    // 0.4.0（Issue #22）：只有收藏书签区域独立滚动；Logo、搜索框与排序提示固定不动。
    // 菜单跟随收藏卡片：用卡片在滚动内容内的位置 + 收藏区顶边 - 滚动量来定位。
    val scrollState = rememberScrollState()
    var cardTopInColumn by remember { mutableFloatStateOf(0f) }
    var favoritesViewportTop by remember { mutableFloatStateOf(0f) }
    Box(modifier.fillMaxSize()) {
    Column(
        Modifier.fillMaxSize().windowInsetsPadding(LyInsets.topBars).padding(contentPadding)
            .padding(horizontal = 16.dp)
            .then(
                if (inReorder && !previewReorder) Modifier.pointerInput(Unit) {
                    detectTapGestures { confirmReorder() }
                } else Modifier
            ),
    ) {
        Spacer(Modifier.height(36.dp))
        val logoShape = HomeIconShape.shape(logoCornerPercent)
        val favShape = HomeIconShape.shape(favoriteCornerPercent)
        val labelShadow = if (transparent) TextStyle(
            shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), blurRadius = 4f),
        ) else TextStyle.Default
        // 透明 / 壁纸主页不再给落月图标加托底。
        Backing(onWallpaper && !transparent, Modifier.align(Alignment.CenterHorizontally), logoShape) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                androidx.compose.foundation.Image(
                    androidx.compose.ui.res.painterResource(com.seleneling.browser.R.drawable.luoyue_logo),
                    contentDescription = "快捷中心",
                    modifier = Modifier.size(64.dp)
                        .border(0.5.dp, LyLogoEdge, logoShape)
                        .clip(logoShape)
                        .clickable(onClickLabel = "打开快捷中心", onClick = onLogoClick),
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    if (isIncognito) "落月隐身" else "落月",
                    color = LyText,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    style = labelShadow,
                )
            }
        }
        Spacer(Modifier.height(18.dp))
        // Issue #8：开启液态玻璃时主页搜索栏也走 GlassSurface（底色透明、玻璃面在下方透出模糊背景）；
        // 玻璃关闭时保持原样（实色 LySurface），testTag 仍留在 OutlinedTextField 上（既有测试依赖）。
        val searchShape = RoundedCornerShape(18.dp)
        val glassOn = LocalGlass.current.enabled
        GlassSurface(
            modifier = Modifier.fillMaxWidth().height(56.dp),
            shape = searchShape,
            style = GlassStyle.Bar,
            solidColor = LySurface,
            shadow = false,
        ) {
            OutlinedTextField(
                value = searchText,
                onValueChange = { searchText = it },
                modifier = Modifier.fillMaxWidth().height(56.dp).testTag("home-search-field"),
                singleLine = true,
                shape = searchShape,
                placeholder = { Text("搜索或输入网址") },
                leadingIcon = { LyIcon(LyIcons.Search, null, LyTextSecondary, size = 20.dp) },
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                keyboardActions = KeyboardActions(onGo = {
                    val query = searchText.trim()
                    if (query.isNotEmpty()) { onSearch(query); searchText = "" }
                }),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = if (glassOn) Color.Transparent else LySurface,
                    unfocusedContainerColor = if (glassOn) Color.Transparent else LySurface,
                    disabledContainerColor = if (glassOn) Color.Transparent else LySurface,
                    focusedIndicatorColor = LyAccent,
                    unfocusedIndicatorColor = LyDivider,
                ),
            )
        }
        Spacer(Modifier.height(18.dp))
        if (inReorder) {
            Box(Modifier.fillMaxWidth().padding(bottom = 10.dp), contentAlignment = Alignment.Center) {
                Text(
                    "拖动图标排序，点击空白处完成",
                    color = Color(0xFF245BC6),
                    fontSize = 13.sp,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .clip(RoundedCornerShape(16.dp))
                        .background(Color(0x1A245BC6))
                        .padding(horizontal = 14.dp, vertical = 6.dp)
                        .testTag("favorite-reorder-banner"),
                )
            }
        }
        Box(
            Modifier.fillMaxWidth().weight(1f)
                .onGloballyPositioned { favoritesViewportTop = it.positionInParent().y },
        ) {
            Column(Modifier.fillMaxSize().verticalScroll(scrollState, enabled = !inReorder)) {
                CompositionLocalProvider(LocalFaviconNetworkEnabled provides !isIncognito) {
                    if (favorites.isEmpty()) {
                        Box(Modifier.fillMaxWidth()) {
                            Text("还没有收藏。打开网页后，在菜单里「添加书签」。", color = LyTextSecondary, fontSize = 14.sp,
                                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
                        }
                    } else {
                        Box(Modifier.onGloballyPositioned { cardTopInColumn = it.positionInParent().y }) {
                            FavoritesCard(
                                favorites = shown,
                                transparent = transparent,
                                tileShape = favShape,
                                staticJiggle = previewReorder,
                                onOpen = { if (!inReorder && shownMenu == null) onOpen(it) },
                                reordering = inReorder,
                                draggingId = dragId,
                                dropIndex = dropAt,
                                menuForId = shownMenu?.id,
                                onLongPress = { b ->
                                    if (!inReorder) menuFor = b
                                },
                                onStartDrag = { b ->
                                    menuFor = null
                                    if (working.none { it.id == b.id }) working = shown
                                    reordering = true
                                    draggingId = b.id
                                },
                                onDragTo = { index -> dropIndex = index },
                                onDrop = { id, index ->
                                    moveTo(id, index)
                                    draggingId = null
                                    dropIndex = null
                                },
                            )
                        }
                    }
                }
                Spacer(Modifier.height(24.dp))
            }
        }
    }
    // 0.3.19：全屏遮罩，点空白处关闭菜单（只清 menuFor；previewMenuFor 非空时
    // shownMenu 仍是预览项，强制显示不受影响，截图不受影响）。
    if (shownMenu != null) {
        Box(
            Modifier
                .fillMaxSize()
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { menuFor = null },
                )
                .testTag("favorite-menu-scrim"),
        )
    }
    // 菜单移到遮罩之上，位置仍跟随收藏卡片（卡片屏上顶 + 菜单内 96dp 顶边距）。
    shownMenu?.let { target ->
        Box(
            Modifier
                .fillMaxWidth()
                .offset { IntOffset(0, (favoritesViewportTop + cardTopInColumn - scrollState.value).roundToInt()) },
        ) {
            FavoriteActionMenu(
                bookmark = target,
                onEdit = { menuFor = null; onEdit(target) },
                onCopyLink = { menuFor = null; onCopyLink(target) },
                onShare = { menuFor = null; onShare(target) },
                onRemoveFromHome = { menuFor = null; onRemoveFromHome(target) },
                onDelete = { menuFor = null; onDelete(target) },
            )
        }
    }
    // 0.3.19：返回键关闭菜单（只清 menuFor，预览强制显示不受影响）。
    BackHandler(enabled = shownMenu != null) { menuFor = null }
    }
}

private const val COLUMNS = FavoriteGridDrag.COLUMNS

/** 收藏卡片的分行：每行最多 5 个（最后一行可不满，由布局居中）。 */
fun favoriteRows(favorites: List<Bookmark>): List<List<Bookmark>> = favorites.chunked(COLUMNS)

object FavoritesCardColors {
    val Light = Color(0xFFFFFFFF)
    val LightStroke = Color(0xFFE2E8F2)
    val Dark = Color(0xFF1C1F28)
    val DarkStroke = Color(0xFF2C3140)
    val GlassLight = Color(0x8CFFFFFF)
    val GlassDark = Color(0xB31C1F28)
    val GlassStroke = Color.White.copy(alpha = 0.60f)
    val StrokeWidth = 1.dp
    val ShadowColor = Color.Black.copy(alpha = 0.06f)
    val ShadowBlur = 12.dp
    val ShadowOffsetY = 2.dp
    val CornerRadius = 20.dp
    val InnerPadding = 14.dp
    val RowGap = 10.dp
    val HorizontalMargin = 16.dp
    val IconStrokeWidth = 1.dp
    fun iconStroke(dark: Boolean): Color? = if (dark) Color.White.copy(alpha = 0.12f) else null
}

private fun Modifier.faintCardShadow(shape: RoundedCornerShape): Modifier = drawBehind {
    val outline = shape.createOutline(size, layoutDirection, this)
    val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
        color = android.graphics.Color.TRANSPARENT
        setShadowLayer(FavoritesCardColors.ShadowBlur.toPx(), 0f, FavoritesCardColors.ShadowOffsetY.toPx(), FavoritesCardColors.ShadowColor.toArgb())
    }
    val r = (outline as? androidx.compose.ui.graphics.Outline.Rounded)?.roundRect
    drawIntoCanvas { c ->
        if (r != null) c.nativeCanvas.drawRoundRect(0f, 0f, size.width, size.height, r.topLeftCornerRadius.x, r.topLeftCornerRadius.y, paint)
        else c.nativeCanvas.drawRect(0f, 0f, size.width, size.height, paint)
    }
}

@Composable
private fun FavoritesCard(
    favorites: List<Bookmark>,
    transparent: Boolean,
    tileShape: androidx.compose.foundation.shape.RoundedCornerShape,
    staticJiggle: Boolean,
    onOpen: (Bookmark) -> Unit,
    reordering: Boolean,
    draggingId: Long?,
    dropIndex: Int?,
    menuForId: Long?,
    onLongPress: (Bookmark) -> Unit,
    onStartDrag: (Bookmark) -> Unit,
    onDragTo: (Int) -> Unit,
    onDrop: (Long, Int) -> Unit,
) {
    val shape = RoundedCornerShape(FavoritesCardColors.CornerRadius)
    val dark = LocalLyPalette.current.isDark
    val glass = LocalGlass.current.enabled
    val body: @Composable () -> Unit = {
        BoxWithConstraints(Modifier.fillMaxWidth().padding(FavoritesCardColors.InnerPadding).testTag("favorites-card-body")) {
            val cell = maxWidth / COLUMNS
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(FavoritesCardColors.RowGap)) {
                favoriteRows(favorites).forEachIndexed { rowIndex, row ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.Top) {
                        row.forEachIndexed { col, b ->
                            val index = rowIndex * COLUMNS + col
                            FavoriteTile(
                                b = b,
                                tileShape = tileShape,
                                labelShadow = if (transparent) true else false,
                                modifier = Modifier.width(cell),
                                onClick = { onOpen(b) },
                                reordering = reordering,
                                staticJiggle = staticJiggle,
                                jiggleSign = if (index % 2 == 0) 1f else -1f,
                                lifted = menuForId == b.id,
                                dragging = draggingId == b.id,
                                showPlaceholder = dropIndex == index && draggingId != null && draggingId != b.id,
                                onLongPress = { onLongPress(b) },
                                onStartDrag = { onStartDrag(b) },
                                onHoverIndex = { onDragTo(it) },
                                onDropAt = { onDrop(b.id, it) },
                                index = index,
                                count = favorites.size,
                            )
                        }
                    }
                }
            }
        }
    }
    val cardModifier = Modifier.fillMaxWidth().semantics { contentDescription = "收藏卡片" }.clickable(
        interactionSource = remember { MutableInteractionSource() },
        indication = null,
        onClick = { /* 消费卡片内点击，避免误确认排序 */ },
    )
    if (transparent) {
        // 0.3.11 设计稿 61：透明 / 壁纸主页收藏区不加底板。
        Box(cardModifier) { body() }
    } else if (glass) {
        GlassSurface(cardModifier, shape, GlassStyle.Card, shadow = false,
            glassFill = if (dark) FavoritesCardColors.GlassDark else FavoritesCardColors.GlassLight,
            fallbackFill = if (dark) FavoritesCardColors.Dark.copy(alpha = 0.92f) else Color.White.copy(alpha = 0.85f),
        ) { Box(Modifier.fillMaxWidth().border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.GlassStroke, shape)) { body() } }
    } else if (dark) {
        Box(cardModifier.clip(shape).background(FavoritesCardColors.Dark).border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.DarkStroke, shape)) { body() }
    } else {
        Box(cardModifier.faintCardShadow(shape).clip(shape).background(FavoritesCardColors.Light).border(FavoritesCardColors.StrokeWidth, FavoritesCardColors.LightStroke, shape)) { body() }
    }
}

@Composable
private fun FavoriteTile(
    b: Bookmark,
    tileShape: RoundedCornerShape,
    labelShadow: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    reordering: Boolean,
    staticJiggle: Boolean,
    jiggleSign: Float,
    lifted: Boolean,
    dragging: Boolean,
    showPlaceholder: Boolean,
    onLongPress: () -> Unit,
    onStartDrag: () -> Unit,
    onHoverIndex: (Int) -> Unit,
    onDropAt: (Int) -> Unit,
    index: Int,
    count: Int,
) {
    val title = b.title.trim()
    val description = title.ifEmpty { b.url }
    val slop = LocalViewConfiguration.current.touchSlop
    val rowGapPx = with(LocalDensity.current) { FavoritesCardColors.RowGap.toPx() }
    val infinite = rememberInfiniteTransition(label = "fav-jiggle")
    val swing by infinite.animateFloat(
        initialValue = -FAVORITE_JIGGLE_DEG,
        targetValue = FAVORITE_JIGGLE_DEG,
        animationSpec = infiniteRepeatable(tween(140), RepeatMode.Reverse),
        label = "fav-jiggle-angle",
    )
    val rotation = when {
        dragging -> 0f
        reordering && staticJiggle -> jiggleSign * FAVORITE_JIGGLE_DEG
        reordering -> jiggleSign * swing
        else -> 0f
    }
    val scale = when {
        dragging -> FAVORITE_DRAG_SCALE
        lifted -> 1.08f
        else -> 1f
    }
    Column(
        modifier
            .heightIn(min = 64.dp)
            .zIndex(if (dragging || lifted) 2f else 0f)
            .graphicsLayer {
                rotationZ = rotation
                scaleX = scale
                scaleY = scale
                if (dragging || lifted) shadowElevation = 16f
            }
            .semantics(mergeDescendants = true) {}
            .pointerInput(b.id, reordering) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    val start = down.position
                    if (reordering) {
                        onStartDrag()
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull() ?: break
                            val target = FavoriteGridDrag.targetIndex(
                                index,
                                change.position.x - start.x,
                                change.position.y - start.y,
                                size.width.toFloat(),
                                size.height.toFloat() + rowGapPx,
                                count,
                            )
                            if (!change.pressed) {
                                onDropAt(target)
                                change.consume()
                                break
                            }
                            onHoverIndex(target)
                            change.consume()
                        }
                        return@awaitEachGesture
                    }
                    val early = withTimeoutOrNull(400) {
                        while (true) {
                            val ev = awaitPointerEvent()
                            val change = ev.changes.firstOrNull() ?: return@withTimeoutOrNull "up"
                            if (!change.pressed) return@withTimeoutOrNull "up"
                            if ((change.position - start).getDistance() > slop) return@withTimeoutOrNull "move"
                        }
                        @Suppress("UNREACHABLE_CODE")
                        "up"
                    }
                    if (early == "up") {
                        onClick()
                        return@awaitEachGesture
                    }
                    if (early == "move") {
                        return@awaitEachGesture
                    }
                    // 超时仍按住：长按菜单
                    onLongPress()
                    while (true) {
                        val ev = awaitPointerEvent()
                        val change = ev.changes.firstOrNull() ?: break
                        if (!change.pressed) break
                        if ((change.position - start).getDistance() > slop) {
                            onStartDrag()
                            onHoverIndex(
                                FavoriteGridDrag.targetIndex(
                                    index,
                                    change.position.x - start.x,
                                    change.position.y - start.y,
                                    size.width.toFloat(),
                                    size.height.toFloat() + rowGapPx,
                                    count,
                                )
                            )
                            change.consume()
                            while (true) {
                                val ev2 = awaitPointerEvent()
                                val c2 = ev2.changes.firstOrNull() ?: break
                                val target = FavoriteGridDrag.targetIndex(
                                    index,
                                    c2.position.x - start.x,
                                    c2.position.y - start.y,
                                    size.width.toFloat(),
                                    size.height.toFloat() + rowGapPx,
                                    count,
                                )
                                if (!c2.pressed) {
                                    onDropAt(target)
                                    c2.consume()
                                    break
                                }
                                onHoverIndex(target)
                                c2.consume()
                            }
                            break
                        }
                    }
                }
            }
            .padding(horizontal = 2.dp, vertical = 2.dp)
            .testTag("favorite-tile-${b.id}"),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(Modifier.size(40.dp), contentAlignment = Alignment.Center) {
            if (showPlaceholder) {
                Box(Modifier.fillMaxSize().clip(tileShape).background(DropPlaceholder))
            } else {
                // 0.3.19：tile 不再无条件铺 FavoriteTiles.colorFor 的实色底——透明 favicon
                // 的透明处会透出底色（紫色 0xFF7B4FD0）。色值只作无图时首字字母的底色，
                // 由 SiteIcon 在 bitmap==null 的分支里画。
                Box(
                    Modifier
                        .fillMaxSize()
                        .clip(tileShape),
                    contentAlignment = Alignment.Center,
                ) {
                    SiteIcon(
                        url = b.url, title = b.title, size = 40.dp, modifier = Modifier.fillMaxSize(),
                        fallbackBackground = Color(FavoriteTiles.colorFor(b)), permanent = true,
                    )
                    FavoritesCardColors.iconStroke(LocalLyPalette.current.isDark)?.let { stroke ->
                        Box(Modifier.fillMaxSize().border(FavoritesCardColors.IconStrokeWidth, stroke, tileShape))
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = description,
            color = LyText,
            fontSize = 13.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            style = if (labelShadow) TextStyle(shadow = Shadow(Color.Black.copy(alpha = 0.35f), Offset(0f, 1f), blurRadius = 4f)) else TextStyle.Default,
            modifier = Modifier.fillMaxWidth().heightIn(min = 17.dp),
        )
    }
}

@Composable
private fun FavoriteActionMenu(
    bookmark: Bookmark,
    onEdit: () -> Unit,
    onCopyLink: () -> Unit,
    onShare: () -> Unit,
    onRemoveFromHome: () -> Unit,
    onDelete: () -> Unit,
) {
    val items = listOf(
        Triple(LyIcons.Edit, "修改", onEdit),
        Triple(LyIcons.Copy, "复制链接", onCopyLink),
        Triple(LyIcons.Share, "分享", onShare),
        Triple(LyIcons.Home, "移出主页", onRemoveFromHome),
    )
    Column(
        Modifier
            .padding(top = 96.dp)
            .fillMaxWidth()
            .padding(horizontal = 48.dp)
            .shadow(12.dp, RoundedCornerShape(14.dp))
            .clip(RoundedCornerShape(14.dp))
            .background(LySurface)
            // 0.3.19：吞掉菜单自身的点击，避免点菜单也触发根部遮罩的关闭。
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .testTag("favorite-action-menu"),
    ) {
        items.forEachIndexed { i, (icon, label, action) ->
            FavoriteMenuRow(icon, label, LyText, onClick = action)
            if (i < items.lastIndex) HorizontalDivider(color = LyDivider)
        }
        HorizontalDivider(color = LyDivider)
        FavoriteMenuRow(LyIcons.Delete, "删除", MenuDelete, onClick = onDelete)
    }
}

@Composable
private fun FavoriteMenuRow(icon: Int, label: String, color: Color, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp)
            .testTag("favorite-menu-$label"),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LyIcon(icon, null, color, size = 20.dp)
        Spacer(Modifier.size(12.dp))
        Text(label, color = color, fontSize = 16.sp)
    }
}
