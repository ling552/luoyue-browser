package com.seleneling.browser.ui.tabs

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.Text
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import android.widget.Toast
import com.seleneling.browser.tab.BrowserTab
import com.seleneling.browser.tab.TabGroup
import com.seleneling.browser.tab.TabGroupPalette
import com.seleneling.browser.tab.TabGroups
import com.seleneling.browser.ui.home.DialogScrim
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LocalLyPalette
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LySurface
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

private val DialogShape = RoundedCornerShape(20.dp)

/**
 * 0.3.23：标签组管理（底部栏「标签组」入口）。
 * 分组列表 + 新建分组；点一行打开编辑（重命名 / 改色），「⋯」打开分组操作菜单。
 * 复用 [DialogScrim]（与书签编辑弹窗同一模式）。
 */
@Composable
fun TabGroupManageDialog(
    groups: List<TabGroup>,
    tabCounts: Map<String, Int>,
    onCreate: (name: String, colorArgb: Int) -> Unit,
    onRename: (TabGroup, String) -> Unit,
    onRecolor: (TabGroup, Int) -> Unit,
    onDissolve: (TabGroup) -> Unit,
    onCloseGroup: (TabGroup) -> Unit,
    onNewTabInGroup: (TabGroup) -> Unit,
    onDismiss: () -> Unit,
) {
    var editing by remember { mutableStateOf<TabGroup?>(null) }
    var creating by remember { mutableStateOf(false) }
    var menuFor by remember { mutableStateOf<TabGroup?>(null) }
    DialogScrim(onDismiss) {
        Column(
            Modifier
                .shadow(16.dp, DialogShape)
                .clip(DialogShape)
                .background(LySurface)
                .padding(horizontal = 22.dp, vertical = 20.dp)
                .testTag("tab-groups-dialog"),
        ) {
            Text("标签组", color = LyText, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(8.dp))
            if (groups.isEmpty()) {
                Text("还没有标签组，新建一个把相关标签页收到一起吧",
                    color = LyTextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
                    textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp))
            }
            groups.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { editing = group }
                        .padding(horizontal = 4.dp, vertical = 10.dp)
                        .testTag("tab-group-row-${group.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).background(group.color, CircleShape))
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(group.name, color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Medium,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(groupCountText(tabCounts[group.id] ?: 0), color = LyTextSecondary, fontSize = 12.sp)
                    }
                    Box(
                        Modifier.size(32.dp).clip(CircleShape).clickable { menuFor = group }
                            .testTag("tab-group-more-${group.id}"),
                        contentAlignment = Alignment.Center,
                    ) { LyIcon(LyIcons.More, "更多操作", LyTextSecondary, size = 20.dp) }
                }
            }
            Spacer(Modifier.height(12.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).background(LyAccent)
                        .clickable { creating = true }.testTag("tab-group-create"),
                    contentAlignment = Alignment.Center,
                ) { Text("新建分组", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (LocalLyPalette.current.isDark) Color(0xFF2A2E38) else Color(0xFFF2F4F8))
                        .clickable(onClick = onDismiss).testTag("tab-groups-done"),
                    contentAlignment = Alignment.Center,
                ) { Text("完成", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            }
        }
    }
    menuFor?.let { group ->
        TabGroupMenuDialog(
            group = group,
            tabCount = tabCounts[group.id] ?: 0,
            onNewTab = { onNewTabInGroup(group) },
            onRename = { editing = group },
            onRecolor = { editing = group },
            onDissolve = { onDissolve(group) },
            onCloseGroup = { onCloseGroup(group) },
            onDismiss = { menuFor = null },
        )
    }
    if (creating) {
        TabGroupEditorDialog(
            initialName = TabGroups.defaultName(groups),
            initialColorArgb = TabGroups.defaultColorArgb(groups),
            isCreate = true,
            onDismiss = { creating = false },
            onSave = { name, color -> onCreate(name, color); creating = false },
        )
    }
    editing?.let { group ->
        TabGroupEditorDialog(
            initialName = group.name,
            initialColorArgb = group.colorArgb,
            isCreate = false,
            onDismiss = { editing = null },
            onSave = { name, color ->
                if (name != group.name) onRename(group, name)
                if (color != group.colorArgb) onRecolor(group, color)
                editing = null
            },
        )
    }
}

fun groupCountText(count: Int): String = if (count == 0) "空分组" else "$count 个标签页"

/** 分组操作菜单：组内新建 / 重命名 / 改颜色 / 解散 / 关闭分组内全部标签。 */
@Composable
fun TabGroupMenuDialog(
    group: TabGroup,
    tabCount: Int,
    onNewTab: () -> Unit,
    onRename: () -> Unit,
    onRecolor: () -> Unit,
    onDissolve: () -> Unit,
    onCloseGroup: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogScrim(onDismiss) {
        Column(
            Modifier
                .shadow(16.dp, DialogShape)
                .clip(DialogShape)
                .background(LySurface)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("tab-group-menu-dialog"),
        ) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(12.dp).background(group.color, CircleShape))
                Spacer(Modifier.width(10.dp))
                Text(group.name, color = LyText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text(groupCountText(tabCount), color = LyTextSecondary, fontSize = 12.sp)
            }
            MenuRow(LyIcons.Add, "在组内新建标签", "tab-group-menu-new-tab") { onNewTab(); onDismiss() }
            MenuRow(LyIcons.Rename, "重命名", "tab-group-menu-rename") { onRename(); onDismiss() }
            MenuRow(LyIcons.TabGroup, "改颜色", "tab-group-menu-recolor") { onRecolor(); onDismiss() }
            MenuRow(LyIcons.Folder, "解散分组", "tab-group-menu-dissolve") { onDissolve(); onDismiss() }
            MenuRow(LyIcons.Delete, "关闭分组内全部标签", "tab-group-menu-close") { onCloseGroup(); onDismiss() }
        }
    }
}

@Composable
private fun MenuRow(icon: Int, label: String, tag: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 12.dp).testTag(tag),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LyIcon(icon, null, LyTextSecondary, size = 20.dp)
        Spacer(Modifier.width(12.dp))
        Text(label, color = LyText, fontSize = 15.sp)
    }
}

/** 新建 / 编辑分组：名称 + 8 色调色板。 */
@Composable
fun TabGroupEditorDialog(
    initialName: String,
    initialColorArgb: Int,
    isCreate: Boolean,
    onDismiss: () -> Unit,
    onSave: (name: String, colorArgb: Int) -> Unit,
) {
    var name by remember { mutableStateOf(initialName) }
    var colorArgb by remember { mutableStateOf(initialColorArgb) }
    val context = LocalContext.current
    DialogScrim(onDismiss) {
        Column(
            Modifier
                .shadow(16.dp, DialogShape)
                .clip(DialogShape)
                .background(LySurface)
                .padding(horizontal = 22.dp, vertical = 20.dp)
                .testTag("tab-group-editor-dialog"),
        ) {
            Text(if (isCreate) "新建分组" else "编辑分组", color = LyText, fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.height(16.dp))
            Text("名称", color = LyTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(4.dp))
            val dark = LocalLyPalette.current.isDark
            val fieldBg = if (dark) Color(0xFF1E2C42) else Color(0xFFE8F1FF)
            val fieldText = if (dark) Color.White else LyText
            TextField(
                value = name,
                onValueChange = { name = it },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).testTag("tab-group-name"),
                colors = TextFieldDefaults.colors(
                    focusedContainerColor = fieldBg,
                    unfocusedContainerColor = fieldBg,
                    disabledContainerColor = fieldBg,
                    focusedTextColor = fieldText,
                    unfocusedTextColor = fieldText,
                    disabledTextColor = fieldText,
                    cursorColor = if (dark) Color.White else LyAccent,
                    focusedIndicatorColor = Color.Transparent,
                    unfocusedIndicatorColor = Color.Transparent,
                    disabledIndicatorColor = Color.Transparent,
                ),
            )
            Spacer(Modifier.height(16.dp))
            Text("颜色", color = LyTextSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TabGroupPalette.forEachIndexed { i, color ->
                    val selected = colorArgb == color.toArgb()
                    Box(
                        Modifier.size(30.dp).clip(CircleShape).background(color)
                            .border(
                                width = if (selected) 2.dp else 0.dp,
                                color = if (selected) LyAccent else Color.Transparent,
                                shape = CircleShape,
                            )
                            .clickable { colorArgb = color.toArgb() }
                            .testTag("tab-group-color-$i"),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) LyIcon(LyIcons.Check, "已选", Color.White, size = 16.dp)
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp))
                        .background(if (dark) Color(0xFF2A2E38) else Color(0xFFF2F4F8))
                        .clickable(onClick = onDismiss).testTag("tab-group-editor-cancel"),
                    contentAlignment = Alignment.Center,
                ) { Text("取消", color = LyText, fontSize = 15.sp, fontWeight = FontWeight.Medium) }
                Box(
                    Modifier.weight(1f).height(44.dp).clip(RoundedCornerShape(14.dp)).background(LyAccent)
                        .clickable {
                            if (name.isBlank()) {
                                Toast.makeText(context, "分组名称不能为空", Toast.LENGTH_SHORT).show()
                            } else {
                                onSave(name.trim(), colorArgb)
                            }
                        }.testTag("tab-group-save"),
                    contentAlignment = Alignment.Center,
                ) { Text("保存", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
    }
}

/**
 * 卡片长按菜单：把该标签移入某组 / 移出分组（组内卡片才有「移出分组」）。
 * 隐身模式下不调用（总览页已隐藏分组入口，组列表恒为空时只剩取消）。
 */
@Composable
fun TabCardGroupMenu(
    tab: BrowserTab,
    groups: List<TabGroup>,
    tabCounts: Map<String, Int>,
    onMoveIn: (TabGroup) -> Unit,
    onMoveOut: () -> Unit,
    onDismiss: () -> Unit,
) {
    DialogScrim(onDismiss) {
        Column(
            Modifier
                .shadow(16.dp, DialogShape)
                .clip(DialogShape)
                .background(LySurface)
                .padding(horizontal = 8.dp, vertical = 8.dp)
                .testTag("tab-card-group-menu"),
        ) {
            Text(tabLabel(tab), color = LyText, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp))
            if (tab.groupId != null) {
                MenuRow(LyIcons.MoveTo, "移出分组", "tab-group-move-out") { onMoveOut(); onDismiss() }
            }
            groups.filter { it.id != tab.groupId }.forEach { group ->
                Row(
                    Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                        .clickable { onMoveIn(group); onDismiss() }
                        .padding(horizontal = 14.dp, vertical = 12.dp)
                        .testTag("tab-group-move-in-${group.id}"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Box(Modifier.size(12.dp).background(group.color, CircleShape))
                    Spacer(Modifier.width(12.dp))
                    Text(group.name, color = LyText, fontSize = 15.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                    Text(groupCountText(tabCounts[group.id] ?: 0), color = LyTextSecondary, fontSize = 12.sp)
                }
            }
            if (groups.isEmpty()) {
                Text("还没有标签组，先在底部栏「标签组」里新建一个",
                    color = LyTextSecondary, fontSize = 13.sp, lineHeight = 19.sp,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp))
            }
        }
    }
}
