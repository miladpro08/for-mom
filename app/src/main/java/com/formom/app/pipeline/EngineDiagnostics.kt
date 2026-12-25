package com.formom.app.pipeline

import android.content.Context
import android.util.Log

object EngineDiagnostics {
    private const val PREFS = "engine_diagnostics"
    fun stage(context: Context, message: String) {
        Log.i("ForMomEngine", message)
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit().putString("stage", message).commit()
    }
    fun last(context: Context): String? =
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString("stage", null)
    fun clear(context: Context) {
        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().remove("stage").commit()
    }
}
