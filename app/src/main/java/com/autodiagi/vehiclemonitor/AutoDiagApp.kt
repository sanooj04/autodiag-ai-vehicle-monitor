package com.autodiagi.vehiclemonitor

import android.app.Application

class AutoDiagApp : Application() {
    internal val store by lazy { com.autodiagi.vehiclemonitor.billing.ProStore(this) }
}
