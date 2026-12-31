package com.omnibus.omnibus.data.home

/** A [DeviceCamera] for tests, with [hasCamera] set by the test. */
class TestDeviceCamera(override var hasCamera: Boolean = true) : DeviceCamera
