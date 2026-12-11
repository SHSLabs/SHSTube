package com.shslabs.shstube.core.download

import android.app.ActivityManager
import android.content.Context

/** Some 2 GB devices advertise a large Java heap; use physical RAM as well as heap headroom. */
internal fun configureTransferBudget(context: Context) {
    val manager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager ?: return
    val info = ActivityManager.MemoryInfo()
    manager.getMemoryInfo(info)
    TransferBudget.lowRamDevice = manager.isLowRamDevice || info.totalMem <= 2L * 1024 * 1024 * 1024
}
