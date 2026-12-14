package com.music.laya.ios

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.convert
import kotlinx.cinterop.usePinned
import platform.AVFoundation.AVAssetResourceLoader
import platform.AVFoundation.AVAssetResourceLoaderDelegateProtocol
import platform.AVFoundation.AVAssetResourceLoadingRequest
import platform.AVFoundation.AVFileTypeAppleM4A
import platform.AVFoundation.AVURLAsset
import platform.AVFoundation.resourceLoader
import platform.Foundation.NSData
import platform.Foundation.NSError
import platform.Foundation.NSMakeRange
import platform.Foundation.NSMutableData
import platform.Foundation.NSOperationQueue
import platform.Foundation.NSURL
import platform.Foundation.NSURLSession
import platform.Foundation.NSURLSessionConfiguration
import platform.Foundation.NSURLSessionDataDelegateProtocol
import platform.Foundation.NSURLSessionDataTask
import platform.Foundation.NSURLSessionTask
import platform.Foundation.appendData
import platform.Foundation.subdataWithRange
import platform.Foundation.dataTaskWithURL
import platform.darwin.NSObject
import platform.darwin.dispatch_queue_create
import platform.posix.memcpy

/**
 * One of Apple's clips streamed to AVPlayer and kept on disk in the same pass, as Media3's cache
 * does for Android's clip player: AVPlayer fetching a web link itself never lets the bytes be
 * seen, so the asset is handed a link of our own scheme, and this fetches the clip once, feeds
 * AVPlayer each range it asks for as the bytes arrive, and gives the whole of it to
 * [IosClipCache] when it is in.
 *
 * Everything runs on [queue], AVFoundation's and NSURLSession's callbacks alike. Hold on to it
 * for as long as its asset plays: AVFoundation keeps its resource loader delegate weakly.
 */
@OptIn(ExperimentalForeignApi::class)
internal class IosClipStream(private val url: String) : NSObject(), AVAssetResourceLoaderDelegateProtocol, NSURLSessionDataDelegateProtocol {
    private val queue = dispatch_queue_create("laya.clip-stream", null)
    private val data = NSMutableData()
    private val pending = mutableListOf<AVAssetResourceLoadingRequest>()
    private var length = -1L
    private var finished = false
    private var failed = false
    private var session: NSURLSession? = null

    /** The asset AVPlayer plays: [url] under this loader's scheme, so its every byte comes through here. */
    val asset: AVURLAsset = AVURLAsset(NSURL.URLWithString("$SCHEME:${url.substringAfter(':')}")!!, null as Map<Any?, *>?).also {
        it.resourceLoader.setDelegate(this, queue)
    }

    override fun resourceLoader(
        resourceLoader: AVAssetResourceLoader,
        shouldWaitForLoadingOfRequestedResource: AVAssetResourceLoadingRequest,
    ): Boolean {
        pending += shouldWaitForLoadingOfRequestedResource
        if (session == null) start()
        serve()
        return true
    }

    private fun start() {
        val delegateQueue = NSOperationQueue().apply {
            underlyingQueue = queue
            maxConcurrentOperationCount = 1
        }
        val s = NSURLSession.sessionWithConfiguration(NSURLSessionConfiguration.defaultSessionConfiguration, this, delegateQueue)
        session = s
        s.dataTaskWithURL(NSURL.URLWithString(url)!!).resume()
        // Let go of this delegate (a session holds its own strongly) once the one fetch is done.
        s.finishTasksAndInvalidate()
    }

    override fun URLSession(session: NSURLSession, dataTask: NSURLSessionDataTask, didReceiveData: NSData) {
        if (length < 0) length = dataTask.response?.expectedContentLength ?: -1L
        data.appendData(didReceiveData)
        serve()
    }

    override fun URLSession(session: NSURLSession, task: NSURLSessionTask, didCompleteWithError: NSError?) {
        val status = (task.response as? platform.Foundation.NSHTTPURLResponse)?.statusCode ?: 0L
        failed = didCompleteWithError != null || status !in 200L..299L || data.length.toLong() == 0L
        finished = true
        if (length < 0) length = data.length.toLong()
        serve()
        if (!failed) IosClipCache.store(url, data.toByteArray())
    }

    /** Answers every waiting request as far as the bytes in so far allow, and closes those now whole. */
    private fun serve() {
        val have = data.length.toLong()
        for (request in pending.toList()) {
            if (request.isCancelled()) { pending -= request; continue }
            if (failed) { request.finishLoadingWithError(null); pending -= request; continue }
            request.contentInformationRequest?.let { info ->
                if (length < 0) return@let
                info.contentType = AVFileTypeAppleM4A
                info.contentLength = length
                info.byteRangeAccessSupported = true
            }
            if (request.contentInformationRequest != null && length < 0) continue
            val wanted = request.dataRequest
            if (wanted == null) { request.finishLoading(); pending -= request; continue }
            val end = if (wanted.requestsAllDataToEndOfResource || length < 0) (if (length >= 0) length else Long.MAX_VALUE)
            else minOf(wanted.requestedOffset + wanted.requestedLength, if (length >= 0) length else Long.MAX_VALUE)
            val from = wanted.currentOffset
            val until = minOf(have, end)
            if (until > from) wanted.respondWithData(data.subdataWithRange(NSMakeRange(from.convert(), (until - from).convert())))
            if (wanted.currentOffset >= end || (finished && wanted.currentOffset >= have)) {
                request.finishLoading()
                pending -= request
            }
        }
    }

    /** Stops the fetch; nothing is kept of a clip not fetched whole. */
    fun cancel() {
        session?.invalidateAndCancel()
    }

    private fun NSData.toByteArray(): ByteArray {
        val out = ByteArray(length.toInt())
        if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
        return out
    }
}

/** The made-up scheme that routes a clip's every byte through [IosClipStream]. */
private const val SCHEME = "laya-clip"
