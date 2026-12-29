package com.seleneling.browser.ui.icons

import androidx.annotation.DrawableRes
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.seleneling.browser.R

/**
 * 全部图标来自 Google Material Symbols（Rounded，weight 400，fill 0，24px）官方矢量，
 * 原样取自 github.com/google/material-design-icons `symbols/android/<name>/materialsymbolsrounded/<name>_24px.xml`，
 * 仅去掉了 android:tint 属性（由 Compose 着色）。禁止手绘/重绘。清单见 docs/图标清单.md。
 */
object LyIcons {
    @DrawableRes val Home = R.drawable.msr_home
    @DrawableRes val Search = R.drawable.msr_search
    @DrawableRes val Lock = R.drawable.msr_lock
    /** 0.3.7 密码保险箱锁定页。 */
    @DrawableRes val Fingerprint = R.drawable.msr_fingerprint
    @DrawableRes val Warning = R.drawable.msr_warning
    @DrawableRes val Refresh = R.drawable.msr_refresh
    @DrawableRes val Close = R.drawable.msr_close
    @DrawableRes val Clear = R.drawable.msr_cancel
    @DrawableRes val Minus = R.drawable.msr_remove
    @DrawableRes val Back = R.drawable.msr_chevron_left
    @DrawableRes val Forward = R.drawable.msr_chevron_right
    @DrawableRes val Chevron = R.drawable.msr_chevron_right
    @DrawableRes val Share = R.drawable.msr_ios_share
    @DrawableRes val Tabs = R.drawable.msr_filter_none
    @DrawableRes val More = R.drawable.msr_more_horiz
    @DrawableRes val Up = R.drawable.msr_keyboard_arrow_up
    @DrawableRes val Down = R.drawable.msr_keyboard_arrow_down
    @DrawableRes val Incognito = R.drawable.msr_eyeglasses
    @DrawableRes val Desktop = R.drawable.msr_desktop_windows
    @DrawableRes val Shield = R.drawable.msr_verified_user
    @DrawableRes val Block = R.drawable.msr_block
    @DrawableRes val FindInPage = R.drawable.msr_search
    @DrawableRes val AddBookmark = R.drawable.msr_bookmark_add
    @DrawableRes val Bookmarks = R.drawable.msr_menu_book
    /** 历史 / 历史记录：普通时钟。 */
    @DrawableRes val History = R.drawable.msr_schedule
    /** 最近：带回旋箭头的时钟（与历史区分）。 */
    @DrawableRes val Recent = R.drawable.msr_history
    @DrawableRes val Frequent = R.drawable.msr_apps
    @DrawableRes val Download = R.drawable.msr_download
    @DrawableRes val ReadingList = R.drawable.msr_article
    @DrawableRes val Settings = R.drawable.msr_settings
    @DrawableRes val PhotoLibrary = R.drawable.msr_photo_library
    @DrawableRes val Selected = R.drawable.msr_check_circle
    /** 书签编辑 / 文件夹整理 / 收藏。 */
    @DrawableRes val Edit = R.drawable.msr_edit
    @DrawableRes val Delete = R.drawable.msr_delete
    @DrawableRes val Folder = R.drawable.msr_folder
    /** 新建文件夹（Material Symbols Rounded `create_new_folder`）。 */
    @DrawableRes val NewFolder = R.drawable.msr_create_new_folder
    /** 移动到…（Material Symbols Rounded `drive_file_move`）。 */
    @DrawableRes val MoveTo = R.drawable.msr_drive_file_move
    /** 重命名（Material Symbols Rounded `drive_file_rename_outline`）。 */
    @DrawableRes val Rename = R.drawable.msr_drive_file_rename_outline
    /** 已收藏：Material Symbols Rounded `star` 的 FILL=1 版本。 */
    @DrawableRes val Star = R.drawable.msr_star
    @DrawableRes val StarFilled = R.drawable.msr_star_fill
    @DrawableRes val Add = R.drawable.msr_add
    @DrawableRes val Link = R.drawable.msr_link
    @DrawableRes val Paste = R.drawable.msr_content_paste
    @DrawableRes val Code = R.drawable.msr_code
    @DrawableRes val TabGroup = R.drawable.msr_tab_group
    @DrawableRes val NoWallpaper = R.drawable.msr_indeterminate_check_box
    @DrawableRes val Image = R.drawable.msr_image
    @DrawableRes val Check = R.drawable.msr_check
    // —— 0.3.0 菜单新增（Material Symbols Rounded 官方矢量，见 docs/图标清单.md） ——
    @DrawableRes val NightMode = R.drawable.msr_dark_mode
    @DrawableRes val NoImages = R.drawable.msr_hide_image
    @DrawableRes val Fullscreen = R.drawable.msr_fullscreen
    @DrawableRes val TextSize = R.drawable.msr_format_size
    @DrawableRes val SavePage = R.drawable.msr_save
    @DrawableRes val AddToHome = R.drawable.msr_add_to_home_screen

    // 0.3.4 长按菜单
    @DrawableRes val NewTab = R.drawable.msr_add_box
    @DrawableRes val BackgroundTab = R.drawable.msr_web_asset
    @DrawableRes val Notes = R.drawable.msr_notes
    @DrawableRes val Copy = R.drawable.msr_content_copy
    @DrawableRes val ImageSearch = R.drawable.msr_image_search
    @DrawableRes val PictureInPicture = R.drawable.msr_picture_in_picture
    // 0.3.12 网页翻译（Material Symbols Rounded translate_24px）
    @DrawableRes val Translate = R.drawable.msr_translate
    @DrawableRes val Play = R.drawable.msr_play_arrow
    @DrawableRes val Call = R.drawable.msr_call
    @DrawableRes val Mail = R.drawable.msr_mail
    @DrawableRes val Place = R.drawable.msr_location_on
    @DrawableRes val Sms = R.drawable.msr_sms
    // 0.3.2：下载提示 / 脚本安装面板
    @DrawableRes val File = R.drawable.msr_draft
    @DrawableRes val Error = R.drawable.msr_error
    @DrawableRes val Script = R.drawable.msr_data_object
    @DrawableRes val PriorityHigh = R.drawable.msr_priority_high
    // 0.3.20 下载按文件类型图标（Material Symbols Rounded 官方矢量，见 docs/图标清单.md）
    @DrawableRes val PictureAsPdf = R.drawable.msr_picture_as_pdf
    @DrawableRes val AudioFile = R.drawable.msr_audio_file
    @DrawableRes val VideoFile = R.drawable.msr_video_file
    @DrawableRes val FolderZip = R.drawable.msr_folder_zip
    @DrawableRes val Description = R.drawable.msr_description
    @DrawableRes val Android = R.drawable.msr_android
    @DrawableRes val Terminal = R.drawable.msr_terminal
    // 0.3.8 扫码 / 建议填入 / 快捷引擎拖动
    @DrawableRes val QrScanner = R.drawable.msr_qr_code_scanner
    @DrawableRes val FlashlightOn = R.drawable.msr_flashlight_on
    @DrawableRes val FlashlightOff = R.drawable.msr_flashlight_off
    @DrawableRes val NorthWest = R.drawable.msr_north_west
    @DrawableRes val DragHandle = R.drawable.msr_drag_handle
    // 0.4.0 下载筛选
    @DrawableRes val Filter = R.drawable.msr_filter_list
    // 0.4.1 下载行内暂停（Material Symbols Rounded pause_24px，见 docs/图标清单.md）
    @DrawableRes val Pause = R.drawable.msr_pause
}


@Composable
fun LyIcon(
    @DrawableRes id: Int,
    contentDescription: String?,
    tint: Color,
    modifier: Modifier = Modifier,
    size: Dp = 24.dp,
) {
    Icon(painterResource(id), contentDescription, modifier.size(size), tint = tint)
}
