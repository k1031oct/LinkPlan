package com.example.data.gws

import android.content.Context
import android.content.SharedPreferences

interface LinkPlanRootFolderStore {
    fun getRootFolderId(userId: String): String?
    fun setRootFolderId(userId: String, folderId: String)
    fun clearRootFolderId(userId: String)
}

class InMemoryLinkPlanRootFolderStore : LinkPlanRootFolderStore {
    private val map = mutableMapOf<String, String>()

    override fun getRootFolderId(userId: String): String? =
        map[userId.trim()]?.takeIf { it.isNotBlank() }

    override fun setRootFolderId(userId: String, folderId: String) {
        val cleanUid = userId.trim()
        val cleanId = folderId.trim()
        if (cleanUid.isNotEmpty() && cleanId.isNotEmpty()) {
            map[cleanUid] = cleanId
        }
    }

    override fun clearRootFolderId(userId: String) {
        map.remove(userId.trim())
    }
}

class SharedPrefsLinkPlanRootFolderStore(context: Context) : LinkPlanRootFolderStore {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    override fun getRootFolderId(userId: String): String? {
        val cleanUid = userId.trim()
        if (cleanUid.isEmpty()) return null
        return prefs.getString(key(cleanUid), null)?.trim()?.takeIf { it.isNotEmpty() }
    }

    override fun setRootFolderId(userId: String, folderId: String) {
        val cleanUid = userId.trim()
        val cleanId = folderId.trim()
        if (cleanUid.isEmpty() || cleanId.isEmpty()) return
        prefs.edit().putString(key(cleanUid), cleanId).apply()
    }

    override fun clearRootFolderId(userId: String) {
        val cleanUid = userId.trim()
        if (cleanUid.isEmpty()) return
        prefs.edit().remove(key(cleanUid)).apply()
    }

    private fun key(userId: String): String = "root_folder_id_$userId"

    companion object {
        private const val PREFS_NAME = "linkplan_drive_root_prefs"
    }
}
