package com.music.laya.ios

import com.music.laya.data.innertube.WebmOpus
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import platform.Foundation.NSData
import platform.Foundation.create
import platform.posix.memcpy

/**
 * [WebmOpus.Layout] for the Swift loader that streams YouTube Premium's Opus to AVPlayer
 * (PremiumResourceLoader in ChunkedResourceLoader.swift), in NSData both ways. Byte offsets are
 * into the MP4 it maps the WebM to; each fragment is its header, its audio, then padding.
 */
@OptIn(ExperimentalForeignApi::class)
class PremiumMp4 private constructor(private val layout: WebmOpus.Layout) {

    /** The MP4's length. */
    val size: Long get() = layout.size

    val initData: NSData = layout.init.toNSData()

    val headerSize: Long get() = WebmOpus.HEADER

    /** The fragment holding byte [offset]; -1 within [initData]. */
    fun fragmentAt(offset: Long): Int = layout.unitAt(offset)

    fun fragmentStart(k: Int): Long = layout.startOf(k)

    fun fragmentEnd(k: Int): Long = layout.startOf(k) + layout.units[k].outSize

    fun audioSize(k: Int): Long = layout.units[k].audioSize

    /** The WebM bytes fragment [k] is made from: [webmStart] until [webmEnd]. */
    fun webmStart(k: Int): Long = layout.units[k].webmStart

    fun webmEnd(k: Int): Long = layout.units[k].webmEnd

    fun header(k: Int): NSData = layout.header(k).toNSData()

    /** Fragment [k]'s audio, from its WebM bytes; null when they don't parse. */
    fun audio(k: Int, webm: NSData): NSData? = runCatching {
        val whole = layout.fragment(k, webm.toByteArray())
        whole.copyOfRange(WebmOpus.HEADER.toInt(), (WebmOpus.HEADER + layout.units[k].audioSize).toInt()).toNSData()
    }.getOrNull()

    companion object {
        /** From the WebM's first bytes ([head]) and its [length]; null when [head] falls short of its index, or it isn't YouTube's Opus. */
        fun from(head: NSData, length: Long): PremiumMp4? =
            runCatching { PremiumMp4(WebmOpus.layout(head.toByteArray(), length)) }.getOrNull()
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun ByteArray.toNSData(): NSData =
    if (isEmpty()) NSData() else usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val out = ByteArray(length.toInt())
    if (out.isNotEmpty()) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}
