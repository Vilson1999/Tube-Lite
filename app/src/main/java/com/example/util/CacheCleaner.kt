package com.example.util

import android.content.Context
import java.io.File

/**
 * Deletes ONLY disposable temporary caches (HTTP cache, GPU shader cache, stale code cache).
 * Strictly preserves DataStore settings, cookies, sign-in tokens, Local Storage, and IndexedDB.
 */
object CacheCleaner {

  // Media cache limit: 100 MB (evicts oldest entries down to 85 MB to avoid thrashing)
  const val MAX_MEDIA_CACHE_BYTES = 100L * 1024L * 1024L
  const val TARGET_MEDIA_CACHE_BYTES = 85L * 1024L * 1024L
  private const val AGGRESSIVE_MEDIA_CACHE_BYTES = 50L * 1024L * 1024L

  // App/shader/code cache limit: 64 MB (keeps compiled JS & shaders warm for fast cold opens & smooth scrolling)
  const val MAX_APP_CACHE_BYTES = 64L * 1024L * 1024L
  const val TARGET_APP_CACHE_BYTES = 48L * 1024L * 1024L
  private const val AGGRESSIVE_APP_CACHE_BYTES = 32L * 1024L * 1024L

  private val MEDIA_CACHE_DIRS =
    listOf(
      "app_webview/Cache",
      "app_webview/Default/Cache",
      "app_webview/Service Worker/CacheStorage",
      "app_webview/Default/Service Worker/CacheStorage",
    )

  private val APP_CACHE_DIRS =
    listOf(
      "app_webview/Code Cache",
      "app_webview/GPUCache",
      "app_webview/Default/Code Cache",
      "app_webview/Default/GPUCache",
    )

  /**
   * Keeps media cache <= 100 MB and app cache <= 64 MB by deleting ONLY the oldest disposable files.
   * Preserves DataStore settings, cookies, sign-in tokens, Local Storage, IndexedDB, session storage, and active cache locks/indices.
   * Safe to call on a background IO thread.
   */
  fun cleanUnnecessaryCache(context: Context, aggressive: Boolean = false): Long {
    val dataDir = context.applicationInfo.dataDir?.let { File(it) }

    val mediaTargets = buildList {
      val appMediaCache = context.cacheDir?.let { File(it, "media_cache") }
      if (appMediaCache != null && appMediaCache.exists() && appMediaCache.isDirectory) {
        add(appMediaCache)
      }
      if (dataDir != null) {
        for (relative in MEDIA_CACHE_DIRS) {
          val dir = File(dataDir, relative)
          if (dir.exists() && dir.isDirectory) add(dir)
        }
      }
    }

    val appTargets = buildList {
      context.cacheDir?.let { if (it.exists() && it.isDirectory) add(it) }
      context.codeCacheDir?.let { if (it.exists() && it.isDirectory) add(it) }
      if (dataDir != null) {
        for (relative in APP_CACHE_DIRS) {
          val dir = File(dataDir, relative)
          if (dir.exists() && dir.isDirectory) add(dir)
        }
      }
    }

    val mediaMax = if (aggressive) AGGRESSIVE_MEDIA_CACHE_BYTES else MAX_MEDIA_CACHE_BYTES
    val mediaTarget = if (aggressive) AGGRESSIVE_MEDIA_CACHE_BYTES else TARGET_MEDIA_CACHE_BYTES
    val appMax = if (aggressive) AGGRESSIVE_APP_CACHE_BYTES else MAX_APP_CACHE_BYTES
    val appTarget = if (aggressive) AGGRESSIVE_APP_CACHE_BYTES else TARGET_APP_CACHE_BYTES

    var freed = 0L
    freed += pruneOldestIfOverLimit(mediaTargets, mediaMax, mediaTarget, excludeDirName = null)
    freed += pruneOldestIfOverLimit(appTargets, appMax, appTarget, excludeDirName = "media_cache")
    return freed
  }

  /**
   * Returns current combined disposable media + app cache size in bytes.
   */
  fun measureDisposableCacheBytes(context: Context): Long {
    var total = 0L
    context.cacheDir?.let { total += computeSize(it) }
    context.codeCacheDir?.let { total += computeSize(it) }
    val dataDir = context.applicationInfo.dataDir?.let { File(it) }
    if (dataDir != null) {
      for (relative in MEDIA_CACHE_DIRS + APP_CACHE_DIRS) {
        val dir = File(dataDir, relative)
        if (dir.exists() && dir.isDirectory) {
          total += computeSize(dir)
        }
      }
    }
    return total
  }

  /**
   * Returns current disposable media cache size in bytes.
   */
  fun measureMediaCacheBytes(context: Context): Long {
    var total = 0L
    context.cacheDir?.let {
      val mc = File(it, "media_cache")
      if (mc.exists()) total += computeSize(mc)
    }
    val dataDir = context.applicationInfo.dataDir?.let { File(it) }
    if (dataDir != null) {
      for (relative in MEDIA_CACHE_DIRS) {
        val dir = File(dataDir, relative)
        if (dir.exists() && dir.isDirectory) total += computeSize(dir)
      }
    }
    return total
  }

  /**
   * Evicts oldest eligible files across [dirs] when total bytes exceed [maxBytes],
   * stopping as soon as total drops to or below [targetBytes].
   */
  private data class CachedFile(
    val file: File,
    val size: Long,
    var lastModified: Long = 0L,
  )

  fun pruneOldestIfOverLimit(
    dirs: List<File>,
    maxBytes: Long,
    targetBytes: Long,
    excludeDirName: String? = null,
  ): Long {
    val files = mutableListOf<CachedFile>()
    var totalSize = 0L
    for (dir in dirs) {
      collectFiles(dir, files, excludeDirName)
    }
    for (entry in files) {
      totalSize += entry.size
    }
    if (totalSize <= maxBytes) return 0L

    // Read lastModified timestamps only when actually pruning, and cache them to avoid repeated stat() syscalls in sort
    for (entry in files) {
      entry.lastModified = entry.file.lastModified()
    }
    files.sortBy { it.lastModified }
    var freed = 0L
    for (entry in files) {
      if (totalSize - freed <= targetBytes) break
      if (isProtectedCacheFile(entry.file)) continue
      if (runCatching { entry.file.delete() }.getOrDefault(false)) {
        freed += entry.size
      }
    }
    return freed
  }

  private fun collectFiles(dir: File, out: MutableList<CachedFile>, excludeDirName: String?) {
    if (!dir.exists() || !dir.isDirectory) return
    val children = dir.listFiles() ?: return
    for (child in children) {
      val lower = child.name.lowercase()
      if (
        lower.contains("cookie") ||
          lower.contains("datastore") ||
          lower.contains("preferences") ||
          lower.contains("local storage") ||
          lower.contains("session storage") ||
          lower.contains("indexeddb")
      ) {
        continue
      }
      if (child.isDirectory) {
        if (excludeDirName != null && child.name == excludeDirName) continue
        collectFiles(child, out, excludeDirName)
      } else if (child.isFile) {
        out.add(CachedFile(child, child.length()))
      }
    }
  }

  private fun isProtectedCacheFile(file: File): Boolean {
    val lower = file.name.lowercase()
    return lower == "lock" ||
      lower.endsWith(".lock") ||
      lower.endsWith("-journal") ||
      lower.endsWith(".journal") ||
      lower == "index" ||
      lower.startsWith("the-real-index")
  }

  private fun computeSize(file: File): Long {
    if (!file.exists()) return 0L
    if (file.isFile) return file.length()
    var sum = 0L
    val children = file.listFiles() ?: return 0L
    for (child in children) {
      sum += computeSize(child)
    }
    return sum
  }
}
