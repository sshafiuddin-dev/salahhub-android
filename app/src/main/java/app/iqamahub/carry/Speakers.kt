package app.iqamahub.carry

/** Which Bluetooth devices are asked about, by their class: speakers and car stereos, not headphones, headsets or watches. */
object Speakers {
    // BluetoothClass.Device: handsfree (car kits), loudspeaker, portable audio, car audio, hi-fi
    // shortcut: a speaker that calls itself a headset (0x404) is not asked about; add a device picker if one turns up
    private val KINDS = setOf(0x408, 0x414, 0x41C, 0x420, 0x428)
    fun asks(deviceClass: Int) = deviceClass in KINDS
}
