package io.github.egcgap04.wifipad.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.hardware.SensorManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.text.Editable
import android.text.TextWatcher
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.view.inputmethod.InputMethodManager
import android.widget.Button
import android.widget.EditText
import android.widget.RadioGroup
import android.widget.TextView
import io.github.egcgap04.wifipad.protocol.ServerStatus
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** First screen: the PCs found on the network, or the address of the one running the server. */
class ConnectActivity : Activity() {
    private lateinit var store: ConnectionStore
    private lateinit var hostInput: EditText
    private lateinit var portInput: EditText
    private lateinit var serverRows: ViewGroup
    private lateinit var searchingText: View
    private lateinit var searchButton: View

    private val scope = CoroutineScope(Dispatchers.IO)
    private var searchJob: Job? = null

    /** The port in the form, which is also where to look for servers; null while it is not valid. */
    @Volatile
    private var searchPort: Int? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_connect)
        store = ConnectionStore(this)
        hostInput = findViewById(R.id.host)
        portInput = findViewById(R.id.port)
        serverRows = findViewById(R.id.servers)
        searchingText = findViewById(R.id.searching)
        searchButton = findViewById(R.id.search)

        portInput.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(text: CharSequence, start: Int, count: Int, after: Int) = Unit
            override fun onTextChanged(text: CharSequence, start: Int, before: Int, count: Int) = Unit
            override fun afterTextChanged(text: Editable) {
                searchPort = ConnectionSettings.parsePort(text.toString())
            }
        })
        // On recreation (rotation), the views restore what the user typed.
        if (savedInstanceState == null) fillForm(store.load())
        portInput.setOnEditorActionListener { _, actionId, _ ->
            (actionId == EditorInfo.IME_ACTION_GO).also { if (it) connectToForm() }
        }
        findViewById<Button>(R.id.connect).setOnClickListener { connectToForm() }
        searchButton.setOnClickListener { requestLocalNetworkAccess(REQUEST_TO_SEARCH) }
        setUpMotion()
    }

    /** Shows the saved [MotionMode] and saves the one that the user picks. */
    private fun setUpMotion() {
        val store = MotionStore(this)
        val sensors = getSystemService(SensorManager::class.java)
        val buttons = mapOf(
            MotionMode.OFF to R.id.motion_off,
            MotionMode.STEER to R.id.motion_steer,
            MotionMode.AIM to R.id.motion_aim,
        )
        for ((mode, id) in buttons) {
            if (mode == MotionMode.OFF || mode.sensorOf(sensors) != null) continue
            val button = findViewById<Button>(id)
            button.isEnabled = false
            button.text = getString(R.string.motion_no_sensor, button.text)
        }
        // The saved mode may need a sensor that is not there: backups can come from another phone.
        val saved = store.load().takeIf { findViewById<View>(buttons.getValue(it)).isEnabled } ?: MotionMode.OFF
        val group = findViewById<RadioGroup>(R.id.motion)
        group.check(buttons.getValue(saved))
        group.setOnCheckedChangeListener { _, id ->
            buttons.entries.find { it.value == id }?.let { store.save(it.key) }
        }
    }

    override fun onStart() {
        super.onStart()
        search()
    }

    override fun onStop() {
        searchJob?.cancel()
        searchJob = null
        super.onStop()
    }

    /** Looks for servers until the screen is hidden, or shows a button to ask for the permission. */
    private fun search() {
        if (searchJob != null) return
        val allowed = hasLocalNetworkAccess()
        searchButton.visibility = if (allowed) View.GONE else View.VISIBLE
        showServers(emptyList(), allowed)
        if (!allowed) return

        val known = store.load().host
        val search = ServerSearch {
            val port = searchPort
            if (port == null) {
                emptyList()
            } else {
                // Also the last PC, in case the network filters broadcasts. It is an IPv4 literal: no DNS.
                val hosts = broadcastAddresses() + listOf(known).filter { it.isNotEmpty() }.map(InetAddress::getByName)
                hosts.map { InetSocketAddress(it, port) }
            }
        }
        searchJob = scope.launch {
            launch { search.servers.collect { runOnUiThread { showServers(it, searching = true) } } }
            DatagramSocket().use { search.run(it) }
        }
    }

    private fun showServers(servers: List<FoundServer>, searching: Boolean) {
        searchingText.visibility = if (searching && servers.isEmpty()) View.VISIBLE else View.GONE

        // The rows are reused, and not all of them rebuilt, so an update does not cancel a touch.
        val addresses = servers.map { it.address }
        for (i in serverRows.childCount - 1 downTo 0) {
            if (serverRows.getChildAt(i).tag !in addresses) serverRows.removeViewAt(i)
        }
        for (server in servers) {
            val row = serverRows.findViewWithTag(server.address) ?: addServerRow(server.address)
            val status = when (server.status) {
                // The search never uses the gamepad, so it should not be YOURS.
                ServerStatus.FREE, ServerStatus.YOURS -> R.string.status_free
                ServerStatus.BUSY -> R.string.status_busy
            }
            row.findViewById<TextView>(R.id.server_name).text = server.name.ifEmpty { getString(R.string.server_unnamed) }
            row.findViewById<TextView>(R.id.server_detail).text =
                getString(R.string.server_detail, server.address.host, getString(status))
        }
    }

    private fun addServerRow(address: ConnectionSettings): View {
        val row = layoutInflater.inflate(R.layout.item_server, serverRows, false)
        row.tag = address
        row.setOnClickListener {
            fillForm(address)
            connect(address)
        }
        serverRows.addView(row)
        return row
    }

    private fun fillForm(settings: ConnectionSettings) {
        hostInput.setText(settings.host)
        portInput.setText(String.format(Locale.ROOT, "%d", settings.port))
        hostInput.error = null
        portInput.error = null
    }

    private fun connectToForm() {
        val host = ConnectionSettings.parseHost(hostInput.text.toString())
        val port = ConnectionSettings.parsePort(portInput.text.toString())
        hostInput.error = if (host == null) getString(R.string.error_host) else null
        portInput.error = if (port == null) getString(R.string.error_port) else null
        if (host == null || port == null) return
        connect(ConnectionSettings(host, port))
    }

    private fun connect(settings: ConnectionSettings) {
        store.save(settings)
        if (hasLocalNetworkAccess()) openGamepad() else requestLocalNetworkAccess(REQUEST_TO_CONNECT)
    }

    /** Android 17 blocks traffic to the local network without the permission: sends fail with EPERM. */
    private fun hasLocalNetworkAccess() = Build.VERSION.SDK_INT < Build.VERSION_CODES.CINNAMON_BUN ||
        checkSelfPermission(Manifest.permission.ACCESS_LOCAL_NETWORK) == PackageManager.PERMISSION_GRANTED

    private fun requestLocalNetworkAccess(requestCode: Int) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.CINNAMON_BUN) {
            requestPermissions(arrayOf(Manifest.permission.ACCESS_LOCAL_NETWORK), requestCode)
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        // An empty result means the request was interrupted, not denied.
        if (grantResults.isEmpty()) return
        if (grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            search()
            if (requestCode == REQUEST_TO_CONNECT) openGamepad()
        } else {
            // After two denials Android stops asking, so point to the app settings.
            AlertDialog.Builder(this)
                .setMessage(R.string.local_network_denied)
                .setPositiveButton(R.string.open_settings) { _, _ ->
                    startActivity(
                        Intent(
                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                            Uri.fromParts("package", packageName, null),
                        ),
                    )
                }
                .setNegativeButton(android.R.string.cancel, null)
                .show()
        }
    }

    private fun openGamepad() {
        // The soft keyboard does not always close by itself when the next screen opens.
        getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(hostInput.windowToken, 0)
        startActivity(Intent(this, GamepadActivity::class.java))
    }

    private companion object {
        const val REQUEST_TO_CONNECT = 1
        const val REQUEST_TO_SEARCH = 2
    }
}
