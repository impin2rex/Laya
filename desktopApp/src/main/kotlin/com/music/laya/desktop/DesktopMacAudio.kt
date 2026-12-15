package com.music.laya.desktop

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.Structure
import com.sun.jna.ptr.IntByReference

/**
 * macOS sample-rate matching: sets the output device's own rate to the track's before Java Sound
 * opens its line, so CoreAudio has nothing to resample. With the device at the track's rate and
 * integer samples going in, what reaches the DAC is what was decoded.
 *
 * Plain CoreAudio C calls through JNA; no native library of our own.
 */
internal object DesktopMacAudio {

    @Suppress("FunctionName")
    private interface CoreAudio : Library {
        fun AudioObjectGetPropertyDataSize(id: Int, address: Address, qualifierSize: Int, qualifier: Pointer?, size: IntByReference): Int
        fun AudioObjectGetPropertyData(id: Int, address: Address, qualifierSize: Int, qualifier: Pointer?, size: IntByReference, data: Pointer): Int
        fun AudioObjectSetPropertyData(id: Int, address: Address, qualifierSize: Int, qualifier: Pointer?, size: Int, data: Pointer): Int
    }

    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFStringGetCString(string: Pointer, buffer: ByteArray, size: Long, encoding: Int): Boolean
        fun CFRelease(value: Pointer)
    }

    @Structure.FieldOrder("selector", "scope", "element")
    class Address(@JvmField var selector: Int = 0, @JvmField var scope: Int = GLOBAL, @JvmField var element: Int = 0) : Structure()

    private val audio: CoreAudio? by lazy {
        if (!DesktopPlatform.isMac) null else runCatching { Native.load("CoreAudio", CoreAudio::class.java) }.getOrNull()
    }
    private val foundation: CoreFoundation? by lazy {
        if (!DesktopPlatform.isMac) null else runCatching { Native.load("CoreFoundation", CoreFoundation::class.java) }.getOrNull()
    }

    /**
     * Puts the device Java Sound will open for [mixerName] (blank or Java Sound's "Default Audio
     * Device" for the system default) at [rate]. True once the device runs at it; false when the
     * device does not offer that rate or would not change, and playback carries on resampled.
     * ponytail: the device stays at the last track's rate after Laya quits; restore the original
     * rate on close if anyone minds.
     */
    fun matchRate(mixerName: String?, rate: Int): Boolean = runCatching {
        val core = audio ?: return false
        val device = deviceFor(core, mixerName) ?: return false
        if (nominalRate(core, device) == rate.toDouble()) return true
        if (!offers(core, device, rate)) {
            DesktopTrackLog.log("CoreAudio device does not offer $rate Hz; playing resampled")
            return false
        }
        val value = Memory(8).apply { setDouble(0, rate.toDouble()) }
        val status = core.AudioObjectSetPropertyData(device, Address(NOMINAL_RATE), 0, null, 8, value)
        if (status != 0) {
            DesktopTrackLog.log("CoreAudio refused $rate Hz (status $status)")
            return false
        }
        // The change lands asynchronously; a DAC relocking its clock takes a moment.
        repeat(RATE_WAIT_STEPS) {
            if (nominalRate(core, device) == rate.toDouble()) return true
            Thread.sleep(RATE_WAIT_MS)
        }
        false
    }.getOrDefault(false)

    private fun deviceFor(core: CoreAudio, mixerName: String?): Int? {
        if (mixerName.isNullOrBlank() || mixerName == JAVA_SOUND_DEFAULT) {
            return readInt(core, SYSTEM_OBJECT, Address(DEFAULT_OUTPUT))?.takeIf { it != 0 }
        }
        // An input and an output device can share a name (a USB headset is both); only the one
        // with output streams is what Java Sound plays to.
        return allDevices(core).firstOrNull { name(core, it) == mixerName && hasOutput(core, it) }
    }

    private fun allDevices(core: CoreAudio): List<Int> {
        val address = Address(DEVICES)
        val size = IntByReference()
        if (core.AudioObjectGetPropertyDataSize(SYSTEM_OBJECT, address, 0, null, size) != 0 || size.value <= 0) return emptyList()
        val data = Memory(size.value.toLong())
        if (core.AudioObjectGetPropertyData(SYSTEM_OBJECT, address, 0, null, size, data) != 0) return emptyList()
        return List(size.value / 4) { data.getInt(it * 4L) }
    }

    private fun hasOutput(core: CoreAudio, device: Int): Boolean {
        val size = IntByReference()
        return core.AudioObjectGetPropertyDataSize(device, Address(STREAMS, OUTPUT), 0, null, size) == 0 && size.value > 0
    }

    private fun name(core: CoreAudio, device: Int): String? {
        val cf = foundation ?: return null
        val size = IntByReference(Native.POINTER_SIZE)
        val data = Memory(Native.POINTER_SIZE.toLong())
        if (core.AudioObjectGetPropertyData(device, Address(NAME), 0, null, size, data) != 0) return null
        val string = data.getPointer(0) ?: return null
        return try {
            val buffer = ByteArray(512)
            if (cf.CFStringGetCString(string, buffer, buffer.size.toLong(), UTF8)) Native.toString(buffer, "UTF-8") else null
        } finally {
            cf.CFRelease(string)
        }
    }

    private fun nominalRate(core: CoreAudio, device: Int): Double? {
        val size = IntByReference(8)
        val data = Memory(8)
        return if (core.AudioObjectGetPropertyData(device, Address(NOMINAL_RATE), 0, null, size, data) == 0) data.getDouble(0) else null
    }

    /** AudioValueRange pairs: a discrete rate is a range with min == max. */
    private fun offers(core: CoreAudio, device: Int, rate: Int): Boolean {
        val address = Address(AVAILABLE_RATES)
        val size = IntByReference()
        if (core.AudioObjectGetPropertyDataSize(device, address, 0, null, size) != 0 || size.value <= 0) return false
        val data = Memory(size.value.toLong())
        if (core.AudioObjectGetPropertyData(device, address, 0, null, size, data) != 0) return false
        return (0 until size.value / 16).any { index ->
            rate.toDouble() in data.getDouble(index * 16L)..data.getDouble(index * 16L + 8)
        }
    }

    private fun readInt(core: CoreAudio, id: Int, address: Address): Int? {
        val size = IntByReference(4)
        val data = Memory(4)
        return if (core.AudioObjectGetPropertyData(id, address, 0, null, size, data) == 0) data.getInt(0) else null
    }

    private fun fourCc(code: String): Int = code.fold(0) { value, char -> (value shl 8) or char.code }

    private const val SYSTEM_OBJECT = 1
    private val GLOBAL = fourCc("glob")
    private val OUTPUT = fourCc("outp")
    private val DEFAULT_OUTPUT = fourCc("dOut")
    private val DEVICES = fourCc("dev#")
    private val STREAMS = fourCc("stm#")
    private val NAME = fourCc("lnam")
    private val NOMINAL_RATE = fourCc("nsrt")
    private val AVAILABLE_RATES = fourCc("nsr#")
    private const val UTF8 = 0x08000100
    private const val RATE_WAIT_STEPS = 20
    private const val RATE_WAIT_MS = 50L
    private const val JAVA_SOUND_DEFAULT = "Default Audio Device"
}
