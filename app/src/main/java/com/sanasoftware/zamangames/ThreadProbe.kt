package com.sanasoftware.zamangames

import java.io.File

/** Shows where the emulator's threads run: per thread CPU share, the core it last ran on, and each core's current/max frequency. Pure logging. */
object ThreadProbe {
    private var last = HashMap<Int, Long>()
    private var lastAt = 0L

    private fun rd(p: String): String = try { File(p).readText().trim() } catch (e: Throwable) { "?" }

    fun coreLine(): String {
        val sb = StringBuilder("cores")
        for (i in 0 until 8) {
            val cur = rd("/sys/devices/system/cpu/cpu$i/cpufreq/scaling_cur_freq")
            val max = rd("/sys/devices/system/cpu/cpu$i/cpufreq/cpuinfo_max_freq")
            sb.append(" cpu$i=").append(if (cur == "?") "?" else (cur.toLong() / 1000).toString()).append("/").append(if (max == "?") "?" else (max.toLong() / 1000).toString())
        }
        return sb.toString()
    }

    /** one line: top threads by CPU use since the previous call, as name:cpu%@core */
    fun threadLine(): String {
        val now = android.os.SystemClock.elapsedRealtime()
        val hz = 100L
        val cur = HashMap<Int, Long>(); val names = HashMap<Int, String>(); val cpus = HashMap<Int, Int>()
        val tids = File("/proc/self/task").list() ?: return "threads=?"
        for (t in tids) {
            val tid = t.toIntOrNull() ?: continue
            try {
                val s = File("/proc/self/task/$t/stat").readText()
                val a = s.indexOf('('); val b = s.lastIndexOf(')')
                val f = s.substring(b + 2).split(' ')
                names[tid] = s.substring(a + 1, b); cur[tid] = f[11].toLong() + f[12].toLong(); cpus[tid] = f[36].toInt()
            } catch (e: Throwable) { }
        }
        val dt = (now - lastAt).coerceAtLeast(1)
        val rows = ArrayList<Triple<String, Long, Int>>()
        for ((tid, v) in cur) { val p = last[tid] ?: continue; rows.add(Triple(names[tid] ?: "?", (v - p) * 1000L * 100L / hz / dt, cpus[tid] ?: -1)) }
        last = cur; lastAt = now
        rows.sortByDescending { it.second }
        return "threads=" + cur.size + " top: " + rows.take(6).joinToString(" ") { it.first.replace(' ', '_') + ":" + it.second + "%@cpu" + it.third }
    }
}
