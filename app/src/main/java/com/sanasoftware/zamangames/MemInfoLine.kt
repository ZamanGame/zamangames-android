package com.sanasoftware.zamangames

import android.app.ActivityManager
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.PowerManager

/** One-line device state for the log: free RAM, low-memory flag, thermal status, battery temperature. */
object MemInfoLine {
    fun get(c: Context): String = try {
        val mi = ActivityManager.MemoryInfo(); (c.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager).getMemoryInfo(mi)
        val th = if (android.os.Build.VERSION.SDK_INT >= 29) (c.getSystemService(Context.POWER_SERVICE) as PowerManager).currentThermalStatus else -1
        val b: Intent? = c.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val dbg = android.os.Debug.MemoryInfo(); android.os.Debug.getMemoryInfo(dbg)
        val stats = try { dbg.memoryStats } catch (e: Throwable) { null }
        val gl = stats?.get("gl") ?: -1
        val gfx = stats?.get("graphics") ?: -1
        "pss_mb=" + (android.os.Debug.getPss() / 1024) + " gl_kb=" + gl + " gfx_kb=" + gfx + " native_mb=" + (android.os.Debug.getNativeHeapAllocatedSize() / 1048576) + " java_mb=" + ((Runtime.getRuntime().totalMemory() - Runtime.getRuntime().freeMemory()) / 1048576) + " threads=" + (java.io.File("/proc/self/task").list()?.size ?: -1) + " mem_avail_mb=" + mi.availMem / 1048576 + " low=" + mi.lowMemory + " thermal=" + th + " batt_temp_c=" + ((b?.getIntExtra("temperature", -1) ?: -1) / 10f)
    } catch (e: Throwable) { "meminfo_err" }
}
