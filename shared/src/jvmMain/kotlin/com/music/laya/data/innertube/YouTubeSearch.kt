package com.music.laya.data.innertube

import org.schabi.newpipe.extractor.ServiceList
import org.schabi.newpipe.extractor.search.SearchInfo
import org.schabi.newpipe.extractor.services.youtube.linkHandler.YoutubeSearchQueryHandlerFactory
import org.schabi.newpipe.extractor.stream.StreamInfoItem

/** Desktop ships the full extractor. Search may be the first action, before any stream is opened. */
fun youtubeVideoResults(query: String): List<StreamInfoItem> {
    StreamPlatform.init()
    val search = ServiceList.YouTube.getSearchExtractor(
        query, listOf(YoutubeSearchQueryHandlerFactory.VIDEOS), "",
    )
    return SearchInfo.getInfo(search).relatedItems.filterIsInstance<StreamInfoItem>()
}
