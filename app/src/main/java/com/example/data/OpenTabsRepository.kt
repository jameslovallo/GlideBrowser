package com.example.data

import com.example.web.UrlUtils

class OpenTabsRepository(private val openTabDao: OpenTabDao) {
    suspend fun loadSavedTabs(): List<OpenTabEntity> =
        openTabDao.getAllOrdered().filter { UrlUtils.isSafeHttpUrl(it.url) }

    suspend fun saveTabs(tabs: List<OpenTabEntity>) {
        val safeTabs =
            tabs
                .filter { UrlUtils.isSafeHttpUrl(it.url) }
                .mapIndexed { index, tab ->
                    tab.copy(
                        iconUrl = tab.iconUrl?.takeIf { UrlUtils.isSafeHttpUrl(it) },
                        position = index,
                    )
                }
        openTabDao.replaceAll(safeTabs)
    }
}
