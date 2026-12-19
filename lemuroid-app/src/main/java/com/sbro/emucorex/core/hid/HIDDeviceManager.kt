package com.sbro.emucorex.core.hid

object HIDDeviceManager {
    @JvmStatic
    external fun HIDDeviceRegisterCallback()

    @JvmStatic
    external fun HIDDeviceReleaseCallback()

    @JvmStatic
    external fun HIDDeviceConnected(
        deviceId: Int, identifier: String, vendorId: Int, productId: Int,
        serialNumber: String, releaseNumber: Int, manufacturer: String, product: String,
        interfaceNum: Int, interfaceClass: Int, interfaceSubclass: Int, interfaceProtocol: Int,
        bluetooth: Boolean
    )

    @JvmStatic
    external fun HIDDeviceOpenPending(deviceId: Int)

    @JvmStatic
    external fun HIDDeviceOpenResult(deviceId: Int, opened: Boolean)

    @JvmStatic
    external fun HIDDeviceDisconnected(deviceId: Int)

    @JvmStatic
    external fun HIDDeviceInputReport(deviceId: Int, value: ByteArray)

    @JvmStatic
    external fun HIDDeviceReportResponse(deviceId: Int, value: ByteArray)

    @JvmStatic
    fun initialize(p1: Boolean, p2: Boolean): Boolean = true

    @JvmStatic
    fun openDevice(deviceId: Int): Boolean = true

    @JvmStatic
    fun writeReport(deviceId: Int, value: ByteArray, p3: Boolean): Int = value.size

    @JvmStatic
    fun readReport(deviceId: Int, value: ByteArray, p3: Boolean): Boolean = true

    @JvmStatic
    fun closeDevice(deviceId: Int) = Unit
}
