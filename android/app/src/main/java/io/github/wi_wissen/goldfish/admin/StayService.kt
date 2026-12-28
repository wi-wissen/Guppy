package io.github.wi_wissen.goldfish.admin

import android.app.admin.DeviceAdminService

/**
 * Has nothing to do. Android keeps it bound for whoever manages the tablet, so that this app stays alive where nothing of
 * it is to be seen: from Android 14 on it would be frozen while a further account is in front, and the teacher's connection
 * with it.
 */
class StayService : DeviceAdminService()
