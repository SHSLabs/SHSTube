package com.shslabs.shstube.core.navigation

import kotlinx.serialization.Serializable

// Bottom-bar and navigation-rail destinations, in display order.
@Serializable data object HomeRoute
@Serializable data object LibraryRoute
@Serializable data object MeRoute
@Serializable data object SettingsRoute

// Discover / download
@Serializable data object TorrentsRoute
@Serializable data class SearchRoute(val initial: String = "")
@Serializable data class SearchResultsRoute(val query: String)
/** Music provider discovery stays separate from generic extractor-backed search. */
@Serializable data class MusicSearchRoute(val initial: String = "", val source: String = "")
@Serializable data class MusicArtistRoute(val key: String)
@Serializable data class MusicAlbumRoute(val key: String)
@Serializable data class MusicTrackRoute(val key: String)
/** Read-only B2 view; never flattens provider bindings into legacy extractor URLs. */
@Serializable data class MusicLocalPlaylistRoute(val id: Long)
/** [title] and [thumbnail]: what the tapped card showed, so the page can show them while it loads. */
@Serializable data class VideoRoute(val url: String, val title: String? = null, val thumbnail: String? = null)
@Serializable data class ChannelRoute(val url: String)
@Serializable data class PlaylistRoute(val url: String)
/** YouTube videos and songs watched in the app, with where each was left. */
@Serializable data object WatchHistoryRoute
@Serializable data object SubscriptionsRoute
@Serializable data class BulkRoute(val text: String = "", val name: String = "")
@Serializable data class LocalPlaylistsRoute(val music: Boolean)
@Serializable data class LocalPlaylistRoute(val id: Long)
@Serializable data class BulkJobRoute(val id: Long)
@Serializable data class HowToRoute(val platform: String)

// Browser
/** [autoDownload]: open the download sheet by itself once the page's video is found (pasted/shared links). */
@Serializable data class BrowserRoute(val url: String, val autoDownload: Boolean = false)
@Serializable data object SitesRoute
@Serializable data object BrowserHistoryRoute
@Serializable data object BookmarksRoute

// Library / player
@Serializable data object DownloadingRoute
@Serializable data object PlayerRoute
@Serializable data object SavedVideosRoute

// Gallery
@Serializable data object GalleryRoute
@Serializable data class GalleryAlbumRoute(val bucketId: Long, val name: String, val audio: Boolean = false)
/** Pick songs from any folder: a new queue, or ones to add to the playing queue ([add]). */
@Serializable data class GalleryAudioPickRoute(val add: Boolean)
/** Full-screen viewer starting at [mediaId], paging through one album ([bucketId]) or everything ([GALLERY_ALL]). */
@Serializable data class GalleryViewerRoute(val mediaId: Long, val bucketId: Long = GALLERY_ALL)
/** The photo editor for one picture. */
@Serializable data class PhotoEditorRoute(val mediaId: Long)
/** The collage maker, starting with these photos (comma-separated ids; empty = pick in the maker). */
@Serializable data class GalleryCollageRoute(val ids: String = "")
const val GALLERY_ALL = Long.MIN_VALUE
/** Virtual albums: one kind of media from every folder. They exist only in the gallery, not on disk. */
const val GALLERY_PHOTOS = Long.MIN_VALUE + 1
const val GALLERY_VIDEOS = Long.MIN_VALUE + 2
const val GALLERY_AUDIOS = Long.MIN_VALUE + 3

// Settings
@Serializable data object AssistantRoute
@Serializable data object DownloadSettingsRoute
@Serializable data object PlayerSettingsRoute
@Serializable data object NotificationSettingsRoute
@Serializable data object ThemeSettingsRoute
@Serializable data object LanguageRoute
@Serializable data object AboutRoute

// Tools
@Serializable data object RecycleBinRoute
@Serializable data object DeletedHistoryRoute
@Serializable data object StatusSaverRoute
@Serializable data object VaultRoute
@Serializable data object LargeFilesRoute
@Serializable data object AppManagerRoute
@Serializable data object StorageCleanRoute
