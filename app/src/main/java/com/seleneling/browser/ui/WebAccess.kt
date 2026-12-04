package com.seleneling.browser.ui

import java.net.URI

/** Pure security decisions shared by WebChromeClient, the permission UI, and JVM tests. */
internal object WebPermissionPolicy {
    const val VIDEO_CAPTURE = "android.webkit.resource.VIDEO_CAPTURE"
    const val AUDIO_CAPTURE = "android.webkit.resource.AUDIO_CAPTURE"

    private val allowedMedia = setOf(VIDEO_CAPTURE, AUDIO_CAPTURE)

    /** Canonical HTTPS permission origin: no credentials, path beyond '/', query or fragment. */
    fun httpsOrigin(value: String?): String? = parseHttps(value, requireOriginOnly = true)

    /** Origin of the currently loaded document; paths/queries are intentionally ignored. */
    fun pageOrigin(value: String?): String? = parseHttps(value, requireOriginOnly = false)

    private fun parseHttps(value: String?, requireOriginOnly: Boolean): String? {
        return try {
            val uri = URI(value?.trim().orEmpty())
            val invalid = uri.isOpaque || !uri.scheme.equals("https", ignoreCase = true) ||
                uri.rawUserInfo != null || uri.host.isNullOrBlank() || uri.port !in -1..65535 ||
                (requireOriginOnly && (uri.rawQuery != null || uri.rawFragment != null ||
                    (uri.rawPath?.let { it.isNotEmpty() && it != "/" } == true)))
            if (invalid) null else {
                val host = uri.host.removePrefix("[").removeSuffix("]").lowercase()
                val authorityHost = if (host.contains(':')) "[$host]" else host
                val port = if (uri.port == -1 || uri.port == 443) "" else ":${uri.port}"
                "https://$authorityHost$port"
            }
        } catch (_: Exception) {
            null
        }
    }

    fun matchesCurrentOrigin(requestOrigin: String?, pageUrl: String?): Boolean {
        val requested = httpsOrigin(requestOrigin) ?: return false
        return requested == pageOrigin(pageUrl)
    }

    /** Reject empty, unknown, or mixed resource requests instead of silently granting a subset. */
    fun allowedMediaResources(resources: Collection<String>?): Set<String>? {
        if (resources.isNullOrEmpty() || resources.any { it !in allowedMedia }) return null
        return LinkedHashSet(resources)
    }

    fun normalizeMimeTypes(values: Collection<String>?): List<String> {
        val pattern = Regex("^[a-z0-9!#\$&^_.+*-]+/[a-z0-9!#\$&^_.+*-]+$")
        val found = values.orEmpty().flatMap { it.split(',') }
            .map { it.substringBefore(';').trim().lowercase() }
            .filter { type ->
                pattern.matches(type) && !type.contains("**") &&
                    (type.substringBefore('/') != "*" || type == "*/*")
            }.distinct()
        return found.ifEmpty { listOf("*/*") }
    }
}

/** Serializes one external picker launch while keeping only the latest callback alive. */
internal class LatestRequestCoordinator<Request : Any, Result>(
    private val cancel: (Request) -> Unit,
    private val launch: (Request) -> Unit,
    private val onResult: (Request, Result?) -> Unit,
) {
    private var pending: Request? = null
    private var inFlight: Request? = null

    @Synchronized
    fun submit(request: Request) {
        pending?.takeIf { it !== request }?.let(cancel)
        pending = request
        launchIfIdle()
    }

    @Synchronized
    fun finish(result: Result?) {
        val launched = inFlight ?: return
        inFlight = null
        if (pending === launched) {
            pending = null
            onResult(launched, result)
        }
        launchIfIdle()
    }

    @Synchronized
    fun failLaunch(request: Request) {
        if (inFlight !== request) return
        inFlight = null
        if (pending === request) {
            pending = null
            cancel(request)
        }
        launchIfIdle()
    }

    @Synchronized
    fun cancelWhere(predicate: (Request) -> Boolean) {
        pending?.takeIf(predicate)?.let {
            pending = null
            cancel(it)
        }
    }

    @Synchronized
    fun cancelAll() {
        val current = pending
        pending = null
        inFlight = null
        current?.let(cancel)
    }

    private fun launchIfIdle() {
        if (inFlight != null) return
        val next = pending ?: return
        inFlight = next
        try {
            launch(next)
        } catch (_: Exception) {
            failLaunch(next)
        }
    }
}

/** A completion/cancellation gate. Exactly one terminal decision reaches the platform callback. */
internal class OneShotCompletion<T>(private val callback: (T) -> Unit) {
    private var completed = false

    @Synchronized
    fun complete(value: T): Boolean {
        if (completed) return false
        completed = true
        callback(value)
        return true
    }

    @Synchronized
    fun isCompleted(): Boolean = completed
}


internal class PendingFileChooser(
    val webView: android.webkit.WebView,
    val params: android.webkit.WebChromeClient.FileChooserParams,
    val pageUrl: String,
    callback: android.webkit.ValueCallback<Array<android.net.Uri>>,
) {
    val completion = OneShotCompletion<Array<android.net.Uri>?> { callback.onReceiveValue(it) }
}

internal class PendingSitePermission(
    val webView: android.webkit.WebView,
    val origin: String,
    val androidPermissions: Set<String>,
    val description: String,
    val callbackOrigin: String = origin,
    val mediaRequest: android.webkit.PermissionRequest? = null,
    val mediaResources: Set<String> = emptySet(),
    val geolocationCallback: android.webkit.GeolocationPermissions.Callback? = null,
) {
    val completion = OneShotCompletion<Boolean> { granted ->
        mediaRequest?.let { request ->
            runCatching { if (granted) request.grant(mediaResources.toTypedArray()) else request.deny() }
        }
        geolocationCallback?.let { callback ->
            runCatching { callback.invoke(callbackOrigin, granted, false) }
        }
    }

    fun finish(granted: Boolean): Boolean = completion.complete(granted)
}

/** Build a SAF intent without requesting storage permission. */
internal fun createWebFilePickerIntent(params: android.webkit.WebChromeClient.FileChooserParams): android.content.Intent? {
    val multiple = params.mode == android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE
    val action = when (params.mode) {
        android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN,
        android.webkit.WebChromeClient.FileChooserParams.MODE_OPEN_MULTIPLE -> android.content.Intent.ACTION_OPEN_DOCUMENT
        android.webkit.WebChromeClient.FileChooserParams.MODE_SAVE -> android.content.Intent.ACTION_CREATE_DOCUMENT
        else -> return null
    }
    val accepted = params.acceptTypes.orEmpty().flatMap { raw ->
        raw.split(',').map { it.trim().substringBefore(';').lowercase() }.mapNotNull { type ->
            if (type.startsWith('.') && type.length > 1) {
                android.webkit.MimeTypeMap.getSingleton().getMimeTypeFromExtension(type.drop(1))
            } else type.takeIf { WebPermissionPolicy.normalizeMimeTypes(listOf(it)) != listOf("*/*") || it == "*/*" }
        }
    }.let { WebPermissionPolicy.normalizeMimeTypes(it) }
    return android.content.Intent(action).apply {
        addCategory(android.content.Intent.CATEGORY_OPENABLE)
        type = accepted.singleOrNull() ?: "*/*"
        if (accepted.size > 1) putExtra(android.content.Intent.EXTRA_MIME_TYPES, accepted.toTypedArray())
        if (multiple) putExtra(android.content.Intent.EXTRA_ALLOW_MULTIPLE, true)
        if (action == android.content.Intent.ACTION_CREATE_DOCUMENT) {
            params.filenameHint?.takeIf(String::isNotBlank)?.let { putExtra(android.content.Intent.EXTRA_TITLE, it) }
        }
    }
}

internal fun webFileChooserResult(resultCode: Int, data: android.content.Intent?): Array<android.net.Uri>? {
    if (resultCode != android.app.Activity.RESULT_OK || data == null) return null
    val clip = data.clipData
    if (clip != null && clip.itemCount > 0) {
        return Array(clip.itemCount) { index -> clip.getItemAt(index).uri }
    }
    return data.data?.let { arrayOf(it) }
}
