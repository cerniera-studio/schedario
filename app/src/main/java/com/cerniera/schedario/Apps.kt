package com.cerniera.schedario

import android.app.AppOpsManager
import android.app.usage.StorageStatsManager
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.os.Process
import android.os.storage.StorageManager

/** An app on the phone: what it weighs, how much of that is only cache, and when it was last opened. */
class Lodger(val pkg: String, val name: String, val size: Long, val cache: Long, val shared: Long, /** 0 when the phone has no record of it. */ val used: Long, val since: Long, val his: Boolean) {
    fun item(cache: Boolean) = Item(Apps.AT + pkg, name, false, if (cache) this.cache else size, used)
}

/**
 * Apps, for Clear out (Mechack, 28 Dec 2026: "Yes" to app cache and unused apps). Android tells a file app
 * these figures only with usage access, which he turns on himself. It lets one clear the shared part of the
 * cache in a single go, after asking him; the rest goes app by app, in Android's own settings.
 */
object Apps {
    const val AT = "app:"
    @Volatile var all: List<Lodger> = emptyList(); private set
    /** All cache on the phone, apps he never sees included. */
    @Volatile var cache = 0L; private set
    @Volatile var known = false; private set
    val unused get() = unused(all, System.currentTimeMillis())
    val shared get() = all.sumOf { it.shared }

    /** His own, here over a month, and not opened for a month. */
    fun unused(l: List<Lodger>, now: Long) = l.filter { it.his && now - it.since > MONTH && now - it.used > MONTH }.sortedByDescending { it.size }

    fun allowed(c: Context) = c.getSystemService(AppOpsManager::class.java).unsafeCheckOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, Process.myUid(), c.packageName) == AppOpsManager.MODE_ALLOWED

    /** Slow with hundreds of apps: never on the main thread. */
    fun read(c: Context) {
        if (!allowed(c)) { all = emptyList(); cache = 0; known = false; return }
        val pm = c.packageManager; val st = c.getSystemService(StorageStatsManager::class.java); val me = Process.myUserHandle(); val id = StorageManager.UUID_DEFAULT; val now = System.currentTimeMillis()
        val used = runCatching { c.getSystemService(UsageStatsManager::class.java).queryAndAggregateUsageStats(now - 730L * 86_400_000, now) }.getOrDefault(emptyMap())
        cache = runCatching { st.queryStatsForUser(id, me).cacheBytes }.getOrDefault(0L)
        all = pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0).map { it.activityInfo.applicationInfo }.distinctBy { it.packageName }.filter { it.packageName != c.packageName }.mapNotNull { a ->
            runCatching { val s = st.queryStatsForPackage(id, a.packageName, me); Lodger(a.packageName, a.loadLabel(pm).toString(), s.appBytes + s.dataBytes, s.cacheBytes, s.externalCacheBytes, used[a.packageName]?.lastTimeUsed?.takeIf { it > 1_000_000_000_000 } ?: 0L, pm.getPackageInfo(a.packageName, 0).firstInstallTime, a.flags and (ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP) == 0) }.getOrNull()
        }
        known = true
    }
    private const val MONTH = 30L * 86_400_000
}
