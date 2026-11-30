package us.webmy.core.internal.prefs

import us.webmy.core.prefs.Editor
import us.webmy.core.prefs.Preferences
import android.app.Application
import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.flow.map

private const val PREFS_FILE_NAME = "webmy_prefs"

internal class RealPreferences(application: Application) : Preferences {

    private val sharedPreferences =
        application.getSharedPreferences(PREFS_FILE_NAME, Context.MODE_PRIVATE)

    init {
        moveFromFileNamedAfterApplicationClass(application)
    }

    /**
     * SDK versions up to 1.0.6 named the file after the app's `Application` class, so renaming
     * that class lost every value. Copies such a file into [PREFS_FILE_NAME] once, then deletes it.
     */
    private fun moveFromFileNamedAfterApplicationClass(application: Application) {
        if (sharedPreferences.all.isNotEmpty()) return
        val oldFileName = application.javaClass.name + "_prefs"
        val oldValues = application.getSharedPreferences(oldFileName, Context.MODE_PRIVATE).all
        if (oldValues.isEmpty()) return

        val editor = sharedPreferences.edit()
        oldValues.forEach { (key, value) ->
            when (value) {
                is String -> editor.putString(key, value)
                is Boolean -> editor.putBoolean(key, value)
                is Int -> editor.putInt(key, value)
                is Long -> editor.putLong(key, value)
                is Float -> editor.putFloat(key, value)
                is Set<*> -> editor.putStringSet(key, value.filterIsInstance<String>().toSet())
            }
        }
        // commit() so the values are on disk before the old file is deleted
        if (editor.commit()) application.deleteSharedPreferences(oldFileName)
    }

    override fun contains(field: String) = sharedPreferences.contains(field)

    override fun putString(
        field: String,
        value: String?,
    ) {
        sharedPreferences.edit().putString(field, value).apply()
    }

    override fun getString(
        field: String,
        defaultValue: String,
    ): String {
        return sharedPreferences.getString(field, defaultValue) ?: defaultValue
    }

    override fun getString(field: String): String? {
        return sharedPreferences.getString(field, null)
    }

    override fun putBoolean(
        field: String,
        value: Boolean,
    ) {
        sharedPreferences.edit().putBoolean(field, value).apply()
    }

    override fun getBoolean(
        field: String,
        defaultValue: Boolean,
    ): Boolean {
        return sharedPreferences.getBoolean(field, defaultValue)
    }

    override fun putInt(
        field: String,
        value: Int,
    ) {
        sharedPreferences.edit().putInt(field, value).apply()
    }

    override fun getInt(
        field: String,
        defaultValue: Int,
    ): Int {
        return sharedPreferences.getInt(field, defaultValue)
    }

    override fun putLong(
        field: String,
        value: Long,
    ) {
        sharedPreferences.edit().putLong(field, value).apply()
    }

    override fun getLong(
        field: String,
        defaultValue: Long,
    ): Long {
        return sharedPreferences.getLong(field, defaultValue)
    }

    override fun putStringSet(field: String, value: Set<String>) {
        sharedPreferences.edit().putStringSet(field, value).apply()
    }

    override fun getStringSet(field: String): Set<String> {
        return sharedPreferences.getStringSet(field, hashSetOf()) ?: hashSetOf()
    }

    override fun removeField(field: String) {
        sharedPreferences.edit().remove(field).apply()
    }

    override fun stringFlow(
        field: String,
        initialValueProducer: (suspend () -> String)?,
    ): Flow<String?> =
        keyFlow(field)
            .map {
                if (contains(field)) {
                    getString(field)
                } else {
                    val initialValue = initialValueProducer?.invoke()
                    putString(field, initialValue)
                    initialValue
                }
            }

    override fun booleanFlow(
        field: String,
        defaultValue: Boolean,
    ): Flow<Boolean> {
        return keyFlow(field).map {
            getBoolean(field, defaultValue)
        }
    }

    override fun longFlow(field: String, defaultValue: Long): Flow<Long> {
        return keyFlow(field).map {
            getLong(field, defaultValue)
        }
    }

    override fun intFlow(field: String, defaultValue: Int): Flow<Int> {
        return keyFlow(field).map {
            getInt(field, defaultValue)
        }
    }

    override fun stringSetFlow(field: String): Flow<Set<String>> {
        return keyFlow(field).map {
            getStringSet(it)
        }
    }

    override fun keyFlow(key: String): Flow<String> =
        keysFlow(key)
            .map { it.first() }

    override fun keysFlow(vararg keys: String): Flow<List<String>> =
        callbackFlow {
            send(keys.toList())

            val listener =
                SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
                    if (key in keys) {
                        trySend(listOf(key!!))
                    }
                }

            sharedPreferences.registerOnSharedPreferenceChangeListener(listener)

            awaitClose {
                sharedPreferences.unregisterOnSharedPreferenceChangeListener(listener)
            }
        }

    override fun edit(): Editor {
        return SharedPreferenceEditor(sharedPreferences)
    }

    private class SharedPreferenceEditor(private val sharedPreferences: SharedPreferences) :
        Editor {
        private val editor = sharedPreferences.edit()

        override fun putString(
            field: String,
            value: String?,
        ) {
            editor.putString(field, value)
        }

        override fun putBoolean(
            field: String,
            value: Boolean,
        ) {
            editor.putBoolean(field, value)
        }

        override fun putInt(
            field: String,
            value: Int,
        ) {
            editor.putInt(field, value)
        }

        override fun putLong(
            field: String,
            value: Long,
        ) {
            editor.putLong(field, value)
        }

        override fun remove(field: String) {
            editor.remove(field)
        }

        override fun apply() {
            editor.apply()
        }
    }
}
