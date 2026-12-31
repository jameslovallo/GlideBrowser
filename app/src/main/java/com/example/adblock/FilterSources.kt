package com.example.adblock

enum class FilterGroup {
    AD,
    COOKIE,
}

/**
 * Official filter lists used by Glide. The uBlock Origin lists and EasyList Cookie come from the
 * official uBlock Origin assets repository (github.com/uBlockOrigin/uAssets). EasyList,
 * EasyPrivacy and Peter Lowe's list are the third-party lists uBlock Origin enables by default.
 */
data class FilterListSource(
    val id: String,
    val title: String,
    val url: String,
    val group: FilterGroup,
)

val DEFAULT_FILTER_SOURCES: List<FilterListSource> =
    listOf(
        FilterListSource(
            id = "ublock-filters",
            title = "uBlock filters",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/filters.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "ublock-badware",
            title = "uBlock filters – Badware risks",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/badware.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "ublock-privacy",
            title = "uBlock filters – Privacy",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/privacy.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "ublock-unbreak",
            title = "uBlock filters – Unbreak",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/unbreak.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "ublock-quick-fixes",
            title = "uBlock filters – Quick fixes",
            url = "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/quick-fixes.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "easylist",
            title = "EasyList",
            url = "https://easylist.to/easylist/easylist.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "easyprivacy",
            title = "EasyPrivacy",
            url = "https://easylist.to/easylist/easyprivacy.txt",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "peter-lowe",
            title = "Peter Lowe's list",
            url =
                "https://pgl.yoyo.org/adservers/serverlist.php?hostformat=hosts&showintro=0&mimetype=plaintext",
            group = FilterGroup.AD,
        ),
        FilterListSource(
            id = "ublock-cookie-notices",
            title = "uBlock filters – Cookie notices",
            url =
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/filters/annoyances-cookies.txt",
            group = FilterGroup.COOKIE,
        ),
        FilterListSource(
            id = "easylist-cookie",
            title = "EasyList Cookie",
            url =
                "https://raw.githubusercontent.com/uBlockOrigin/uAssets/master/thirdparties/easylist/easylist-cookies.txt",
            group = FilterGroup.COOKIE,
        ),
    )
