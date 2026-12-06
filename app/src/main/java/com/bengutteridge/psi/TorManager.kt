package com.bengutteridge.psi

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.ServiceConnection
import android.os.IBinder
import android.util.Log
import androidx.localbroadcastmanager.content.LocalBroadcastManager
import org.torproject.jni.TorService
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue

/** Runs Tor inside Psi and reports its SOCKS port once the first circuit is built. */
class TorManager(private val context: Context, private val onReady: (Int) -> Unit) {
    companion object {
        /**
         * Tor Browser's built-in Snowflake bridge lines. These change rarely; when they do, update them here
         * (https://gitlab.torproject.org/tpo/applications/tor-browser-build, projects/tor-expert-bundle/pt_config.json).
         */
        val SNOWFLAKE = listOf(
            "snowflake 192.0.2.3:80 2B280B23E1107BB62ABFC40DDCC8824814F80A72 fingerprint=2B280B23E1107BB62ABFC40DDCC8824814F80A72 url=https://1098762253.rsc.cdn77.org/ fronts=www.cdn77.com,www.phpmyadmin.net ice=stun:stun.antisip.com:3478,stun:stun.epygi.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.mixvoip.com:3478,stun:stun.nextcloud.com:3478,stun:stun.bethesda.net:3478,stun:stun.nextcloud.com:443 utls-imitate=hellorandomizedalpn",
            "snowflake 192.0.2.4:80 8838024498816A039FCBBAB14E6F40A0843051FA fingerprint=8838024498816A039FCBBAB14E6F40A0843051FA url=https://1098762253.rsc.cdn77.org/ fronts=www.cdn77.com,www.phpmyadmin.net ice=stun:stun.antisip.com:3478,stun:stun.epygi.com:3478,stun:stun.uls.co.za:3478,stun:stun.voipgate.com:3478,stun:stun.mixvoip.com:3478,stun:stun.nextcloud.com:3478,stun:stun.bethesda.net:3478,stun:stun.nextcloud.com:443 utls-imitate=hellorandomizedalpn",
        )
    }

    private var service: TorService? = null
    var status by androidx.compose.runtime.mutableStateOf(TorService.STATUS_OFF)
        private set
    var socksPort: Int = 0
        private set

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(c: Context, intent: Intent) {
            status = intent.getStringExtra(TorService.EXTRA_STATUS) ?: return
            Log.i(TAG, "tor status $status")
            if (status == TorService.STATUS_ON) publishPort()
        }
    }

    private val connection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName, binder: IBinder) {
            service = (binder as TorService.LocalBinder).service
            if (status == TorService.STATUS_ON) publishPort()
        }

        override fun onServiceDisconnected(name: ComponentName) {
            service = null
        }
    }

    private var started = false

    /** Starts Tor (once; later calls do nothing). */
    fun start() {
        if (started) return
        started = true
        LocalBroadcastManager.getInstance(context)
            .registerReceiver(receiver, IntentFilter(TorService.ACTION_STATUS))
        context.bindService(Intent(context, TorService::class.java), connection, Context.BIND_AUTO_CREATE)
    }

    private var bridges: IPtProxy.Controller? = null

    /**
     * "Tor with a bridge": Tor reaches the network through a Snowflake bridge (via IPtProxy), so your
     * network sees WebRTC traffic to volunteers instead of a connection to Tor. Slower to start.
     */
    fun setBridge(on: Boolean) {
        Thread {
            runCatching {
                val conn = waitForControl() ?: return@Thread
                if (on) {
                    val ctl = bridges ?: IPtProxy.Controller(java.io.File(context.filesDir, "ipt").apply { mkdirs() }.path, false, false, "WARN", null).also { bridges = it }
                    ctl.start(IPtProxy.IPtProxy.Snowflake, "")
                    val port = ctl.port(IPtProxy.IPtProxy.Snowflake)
                    conn.setConf(listOf("ClientTransportPlugin snowflake socks5 127.0.0.1:$port") + SNOWFLAKE.map { "Bridge $it" } + "UseBridges 1")
                    Log.i(TAG, "tor bridge on (snowflake on $port)")
                } else {
                    conn.setConf(listOf("UseBridges 0"))
                    bridges?.stop(IPtProxy.IPtProxy.Snowflake)
                    Log.i(TAG, "tor bridge off")
                }
            }.onFailure { Log.w(TAG, "bridge change failed", it) }
        }.start()
    }

    /** Debug: logs Tor's open circuits (first hop shows whether a bridge is in use). */
    fun logCircuits() {
        Thread { runCatching { Log.i(TAG, "tor circuits:\n" + (service?.getInfo("circuit-status") ?: "none")) } }.start()
    }

    /** Tor's own bootstrap progress (0–100), for the private space's route chip. */
    fun bootstrapPercent(): Int = runCatching {
        service?.getInfo("status/bootstrap-phase")?.let { Regex("PROGRESS=(\\d+)").find(it)?.groupValues?.get(1)?.toInt() } ?: 0
    }.getOrDefault(0)

    private fun waitForControl(): net.freehaven.tor.control.TorControlConnection? {
        repeat(60) { service?.torControlConnection?.let { return it }; Thread.sleep(500) }
        return null
    }

    /** New circuits for everything after a burn, so old and new private browsing can't be linked by exit. */
    fun newIdentity() {
        Thread { runCatching { service?.torControlConnection?.signal("NEWNYM") }.onFailure { Log.w(TAG, "NEWNYM failed", it) } }.start()
    }

    private fun publishPort() {
        val port = service?.socksPort ?: return
        if (port <= 0 || port == socksPort) return
        socksPort = port
        Log.i(TAG, "tor socks port $port")
        onReady(port)
    }
}
