package com.omnibus.omnibus.data.home

import android.content.Context
import android.content.pm.PackageManager
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject

/** Whether this device has a camera, which the Scanner widget needs. */
interface DeviceCamera {

    /** True when the device has any camera, front or back. */
    val hasCamera: Boolean
}

/** [DeviceCamera] read from the system's declared features. */
class DefaultDeviceCamera @Inject constructor(
    @param:ApplicationContext private val context: Context,
) : DeviceCamera {

    override val hasCamera: Boolean
        get() = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
}
