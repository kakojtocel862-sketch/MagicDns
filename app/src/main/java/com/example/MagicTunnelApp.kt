package com.example

import android.app.Application
import com.example.data.MagicTunnelStore
import com.example.vpn.TunnelController

class MagicTunnelApp : Application() {
    lateinit var tunnelStore: MagicTunnelStore
        private set

    lateinit var tunnelController: TunnelController
        private set

    override fun onCreate() {
        super.onCreate()
        tunnelStore = MagicTunnelStore(this)
        tunnelController = TunnelController(this, tunnelStore)
    }
}
