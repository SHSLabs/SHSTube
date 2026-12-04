package com.shslabs.shstube.core.extractor

import com.shslabs.shstube.core.model.ChannelDetails
import com.shslabs.shstube.core.model.Comment
import com.shslabs.shstube.core.model.ItemKind
import com.shslabs.shstube.core.model.MediaItem
import com.shslabs.shstube.core.model.MediaSection
import com.shslabs.shstube.core.model.Page
import com.shslabs.shstube.core.model.PlaylistDetails
import com.shslabs.shstube.core.model.SearchFilter
import com.shslabs.shstube.core.model.VideoDetails

/** Platform-agnostic contract for online media lookups (search, feeds, stream info). */
interface MediaExtractor {
    fun canHandle(url: String): Boolean
    fun linkKind(url: String): ItemKind?
    suspend fun suggestions(query: String): List<String>
    suspend fun search(query: String, filter: SearchFilter, page: Any? = null): Page<MediaItem>
    suspend fun trending(page: Any? = null): Page<MediaItem>
    suspend fun musicHome(): List<MediaSection>
    suspend fun details(url: String): VideoDetails
    suspend fun comments(url: String, page: Any? = null): Page<Comment>
    suspend fun channel(url: String, page: Any? = null): ChannelDetails
    suspend fun channelTab(url: String, tab: com.shslabs.shstube.core.model.ChannelTab, page: Any? = null): Page<MediaItem>
    suspend fun playlist(url: String, page: Any? = null): PlaylistDetails
}
