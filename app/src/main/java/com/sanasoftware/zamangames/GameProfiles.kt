package com.sanasoftware.zamangames

import android.content.Context
import org.json.JSONObject

/** Per-game profiles (shared shape with Windows: game-profiles.json v1). An entry needs evidence; applied before launch, user can revert per game. */
object GameProfiles {
    class Hit(val id: String, val evidence: String, val options: Map<String, String>, val issueAr: String)

    /** fileName: game file name. Android matches ids "file:<normalized file name>" because CHD serials are not read here. */
    fun find(ctx: Context, sys: String, fileName: String, off: Boolean): Hit? {
        if (off) return null
        return try {
            val j = JSONObject(ctx.assets.open("game-profiles.json").bufferedReader().use { it.readText() })
            val key = "file:" + fileName.substringBeforeLast('.').lowercase().replace(Regex("[^a-z0-9]"), "")
            val arr = j.getJSONArray("profiles")
            for (i in 0 until arr.length()) {
                val p = arr.getJSONObject(i)
                val m = p.getJSONObject("match")
                if (m.getString("system") != sys) continue
                if (!p.has("evidence")) continue
                val ids = m.getJSONArray("ids"); var ok = false
                for (k in 0 until ids.length()) if (ids.getString(k) == key) ok = true
                if (!ok) continue
                val o = p.getJSONObject("options"); val mp = HashMap<String, String>()
                for (k in o.keys()) mp[k] = o.getString(k)
                val ev = p.getJSONObject("evidence")
                return Hit(p.getString("id"), ev.getString("type") + ":" + ev.getString("url"), mp, p.optString("issue_ar"))
            }
            null
        } catch (e: Throwable) { ZgLog.w("profile", "load failed", e); null }
    }
}
