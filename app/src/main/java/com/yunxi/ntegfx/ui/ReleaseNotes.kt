package com.yunxi.ntegfx.ui

// Only upgrades from versions without a stored code need Android install timestamps.
internal fun shouldShowReleaseNotes(code: Int, readCode: Int?, wasUpdated: () -> Boolean): Boolean =
    if (readCode == null) wasUpdated() else code != readCode
