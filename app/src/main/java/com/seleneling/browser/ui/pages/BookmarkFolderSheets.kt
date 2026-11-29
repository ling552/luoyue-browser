package com.seleneling.browser.ui.pages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.seleneling.browser.data.BookmarkFolder
import com.seleneling.browser.data.BookmarkTree
import com.seleneling.browser.ui.components.LyBottomSheet
import com.seleneling.browser.ui.icons.LyIcon
import com.seleneling.browser.ui.icons.LyIcons
import com.seleneling.browser.ui.theme.LyAccent
import com.seleneling.browser.ui.theme.LyDivider
import com.seleneling.browser.ui.theme.LyText
import com.seleneling.browser.ui.theme.LyTextSecondary

/*
 * 书签文件夹相关的底部弹层：改名 / 新建、移动到…、删除确认。
 * 页面代码在 LibraryPages.kt；这里只放可复用的弹层，方便截图测试单独叠加。
 */

/** 新建 / 重命名文件夹共用的名称弹层。 */
@Composable
internal fun FolderNameSheet(
    title: String,
    initial: String,
    validate: (String) -> BookmarkTree.NameResult,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var name by remember(initial) { mutableStateOf(initial) }
    var touched by remember(initial) { mutableStateOf(false) }
    val result = validate(name)
    val error = when {
        name.isBlank() && touched -> "名称不能为空"
        result is BookmarkTree.NameResult.Duplicate -> "此位置已有同名文件夹"
        else -> null
    }

    LyBottomSheet(title = title, onDismiss = onDismiss) {
        OutlinedTextField(
            value = name,
            onValueChange = {
                touched = true
                name = it
            },
            modifier = Modifier.fillMaxWidth(),
            label = { Text("文件夹名称") },
            singleLine = true,
            isError = error != null,
            shape = RoundedCornerShape(14.dp),
        )
        if (error != null) {
            Spacer(Modifier.height(6.dp))
            Text(
                error,
                color = DeleteRed,
                fontSize = 13.sp,
                modifier = Modifier.padding(start = 4.dp),
            )
        }
        Spacer(Modifier.height(18.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) { Text("取消", color = LyTextSecondary) }
            Spacer(Modifier.size(8.dp))
            Button(
                onClick = { (result as? BookmarkTree.NameResult.Ok)?.let { onConfirm(it.name) } },
                enabled = result is BookmarkTree.NameResult.Ok,
                colors = ButtonDefaults.buttonColors(containerColor = LyAccent),
            ) { Text("完成") }
        }
    }
}

/** 文件夹「更多」弹层。 */
@Composable
internal fun BookmarkFolderActionSheet(
    folder: BookmarkFolder,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onMoveTo: () -> Unit,
    onDelete: () -> Unit,
) {
    LyBottomSheet(title = folder.name, onDismiss = onDismiss) {
        SheetActionRow(LyIcons.Rename, "重命名", onClick = onRename)
        HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = LyDivider)
        SheetActionRow(LyIcons.MoveTo, "移动到…", onClick = onMoveTo)
        HorizontalDivider(Modifier.padding(horizontal = 6.dp), color = LyDivider)
        SheetActionRow(
            LyIcons.Delete,
            "删除文件夹",
            tint = DeleteRed,
            textColor = DeleteRed,
            onClick = onDelete,
        )
    }
}

/**
 * 「移动到」选择器。第一行是根目录「书签」，文件夹按树的深度缩进 20dp。
 * 当前位置带勾且不可点；移动文件夹时自己与全部后代置灰。
 */
@Composable
internal fun MoveToFolderSheet(
    folders: List<BookmarkFolder>,
    movingFolderId: Long?,
    currentParentId: Long?,
    onDismiss: () -> Unit,
    onPick: (Long?) -> Unit,
) {
    val descendants = remember(folders, movingFolderId) {
        if (movingFolderId == null) emptySet() else BookmarkTree.descendantIds(folders, movingFolderId)
    }
    fun blocked(id: Long?): Boolean {
        if (id == currentParentId) return true
        if (movingFolderId != null) {
            if (id == movingFolderId) return true
            if (id != null && id in descendants) return true
        }
        return false
    }

    LyBottomSheet(title = "移动到", onDismiss = onDismiss) {
        Column(
            Modifier.fillMaxWidth().heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
        ) {
            MoveTargetRow(
                label = "书签",
                indent = 0.dp,
                selected = currentParentId == null,
                disabled = blocked(null),
                onClick = { onPick(null) },
            )
            BookmarkTree.flatten(folders).forEach { (folder, depth) ->
                MoveTargetRow(
                    label = folder.name,
                    indent = 20.dp * (depth + 1),
                    selected = currentParentId == folder.id,
                    disabled = blocked(folder.id),
                    onClick = { onPick(folder.id) },
                )
            }
        }
    }
}

@Composable
private fun MoveTargetRow(
    label: String,
    indent: Dp,
    selected: Boolean,
    disabled: Boolean,
    onClick: () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth()
            // 当前位置只禁用点击，保持勾选图标的 LyAccent；自身/后代才置灰。
            .alpha(if (disabled && !selected) 0.38f else 1f)
            .clickable(enabled = !disabled, onClick = onClick)
            .padding(start = 6.dp + indent, end = 12.dp)
            .heightIn(min = 50.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LyIcon(
            LyIcons.Folder,
            null,
            if (selected) LyAccent else LyTextSecondary,
            size = 21.dp,
        )
        Spacer(Modifier.size(12.dp))
        Text(
            label,
            color = LyText,
            fontSize = 16.sp,
            modifier = Modifier.weight(1f),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        if (selected) LyIcon(LyIcons.Selected, "当前位置", LyAccent, size = 20.dp)
    }
}

/** 删除非空文件夹的确认层；直接子项数量为 0 的部分会省略。 */
@Composable
internal fun DeleteFolderSheet(
    folder: BookmarkFolder,
    bookmarkCount: Int,
    folderCount: Int,
    parentName: String,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val parts = buildList {
        if (bookmarkCount > 0) add("$bookmarkCount 个书签")
        if (folderCount > 0) add("$folderCount 个文件夹")
    }
    val message = if (parts.isEmpty()) {
        "其中没有内容，删除后不会影响任何书签。"
    } else {
        "其中的 ${parts.joinToString("和")}会移到「$parentName」，不会被删除。"
    }

    LyBottomSheet(title = "删除文件夹「${folder.name}」？", onDismiss = onDismiss) {
        Text(
            message,
            color = LyTextSecondary,
            fontSize = 15.sp,
            lineHeight = 21.sp,
            modifier = Modifier.padding(horizontal = 6.dp),
        )
        Spacer(Modifier.height(20.dp))
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.End,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = onDismiss) { Text("取消", color = LyTextSecondary) }
            Spacer(Modifier.size(8.dp))
            Button(
                onClick = onConfirm,
                colors = ButtonDefaults.buttonColors(containerColor = DeleteRed),
            ) { Text("删除文件夹") }
        }
    }
}
