package com.vivitv.app.player

import android.content.Context

class PlayerPrefs(context: Context) {
    private val prefs = context.applicationContext.getSharedPreferences("vivi_player_prefs", Context.MODE_PRIVATE)

    var subtitleSize: Int
        get() = prefs.getInt("sub_font_size", 44)
        set(value) = prefs.edit().putInt("sub_font_size", value).apply()

    var preferredAudioLang: String
        get() = prefs.getString("alang", "en,eng") ?: "en,eng"
        set(value) = prefs.edit().putString("alang", value).apply()

    var preferredSubLang: String
        get() = prefs.getString("slang", "en,eng") ?: "en,eng"
        set(value) = prefs.edit().putString("slang", value).apply()
}
