package me.ditom.downwind.probe

import android.os.SystemClock

internal fun lifecycleEvent(actor: String, job: Int, stage: String): String =
    "actor=$actor job=$job $stage elapsed=${SystemClock.elapsedRealtime()} " +
        "uptime=${SystemClock.uptimeMillis()} epoch=${System.currentTimeMillis()} " +
        "thread=${Thread.currentThread().name}"
