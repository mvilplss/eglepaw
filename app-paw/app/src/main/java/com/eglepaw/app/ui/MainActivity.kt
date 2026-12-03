package com.eglepaw.app.ui

import com.eglepaw.app.config.ConfigManager
import com.eglepaw.app.service.EglepawAccessibilityService
import com.eglepaw.app.service.performExplicitReverseConnectionDisconnect
import com.eglepaw.app.state.ConnectionState
import com.eglepaw.app.state.ConnectionStateManager
import com.eglepaw.app.service.ReverseConnectionService
import com.eglepaw.app.input.EglepawKeyboardIME
import android.view.inputmethod.InputMethodManager

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.util.Log
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import android.text.Editable
import android.text.TextWatcher
import android.view.inputmethod.EditorInfo
import android.widget.SeekBar
import android.widget.Toast
import android.provider.Settings
import android.view.View
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.net.Uri
import org.json.JSONObject
import androidx.appcompat.app.AlertDialog
import android.content.ClipboardManager
import com.eglepaw.app.databinding.ActivityMainBinding
import com.eglepaw.app.taskprompt.PortalBalanceCacheState
import com.eglepaw.app.taskprompt.PortalCloudClient
import com.eglepaw.app.taskprompt.PortalBalanceRepository
import com.eglepaw.app.taskprompt.PortalTaskStateMonitor
import com.eglepaw.app.ui.settings.SettingsActivity
import androidx.core.content.ContextCompat

import android.content.BroadcastReceiver
import android.content.IntentFilter
import com.eglepaw.app.R
import com.eglepaw.app.api.ApiHandler
import com.eglepaw.app.update.InstallResult
import com.eglepaw.app.update.UpdateCheckResult
import com.eglepaw.app.update.UpdateChecker
import com.eglepaw.app.update.UpdateInfo
import com.eglepaw.app.update.UpdateInstallReceiver
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textfield.TextInputEditText
import java.text.NumberFormat
import androidx.core.net.toUri

class MainActivity : AppCompatActivity(), ConfigManager.ConfigChangeListener {

    private lateinit var binding: ActivityMainBinding

    private var responseText: String = ""

    private var isProgrammaticUpdate = false
    private var pendingUpdateInfo: UpdateInfo? = null
    private var isInstallReceiverRegistered = false
    private var isSignatureConflictReceiverRegistered = false
    private val portalCloudClient = PortalCloudClient()
    private var currentConnectionState = ConnectionStateManager.getState()
    private var cloudCredentialsRejected = false

    private val installResultReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != ApiHandler.ACTION_INSTALL_RESULT) return
            val success = intent.getBooleanExtra(ApiHandler.EXTRA_INSTALL_SUCCESS, false)
            val message =
                intent.getStringExtra(ApiHandler.EXTRA_INSTALL_MESSAGE)
                    ?: "App installed successfully"
            val isPortalUpdate =
                intent.getBooleanExtra(UpdateInstallReceiver.EXTRA_IS_PORTAL_UPDATE, false)
            runOnUiThread {
                if (isPortalUpdate) {
                    resetUpdateBannerButton()
                    if (success) {
                        hideUpdateBanner()
                    }
                }
                showInstallSnackbar(message, success)
            }
        }
    }

    private val signatureConflictReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != UpdateInstallReceiver.ACTION_SIGNATURE_CONFLICT) return
            val apkSavedToDownloads =
                intent.getBooleanExtra(UpdateInstallReceiver.EXTRA_APK_SAVED_TO_DOWNLOADS, false)
            val apkUrl = intent.getStringExtra(UpdateInstallReceiver.EXTRA_APK_URL)
            runOnUiThread { showSignatureConflictDialog(apkSavedToDownloads, apkUrl) }
        }
    }

    // Constants for the position offset slider
    companion object {
        private const val TAG = "MainActivity"
        private const val DEFAULT_OFFSET = 0
        private const val MIN_OFFSET = -256
        private const val MAX_OFFSET = 256
        private const val SLIDER_RANGE = MAX_OFFSET - MIN_OFFSET
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        // Register ConfigChangeListener
        ConfigManager.getInstance(this).addListener(this)

        PortalTaskStateMonitor.initialize(this)

        setupNetworkInfo()

        binding.settingsButton.setOnClickListener {
            val intent = Intent(this, SettingsActivity::class.java)
            startActivity(intent)
        }

        // Set app version
        setAppVersion()

        binding.btnUpdate.setOnClickListener {
            pendingUpdateInfo?.let { info -> triggerUpdate(info) }
        }
        binding.btnUpdateProduction.setOnClickListener {
            pendingUpdateInfo?.let { info -> triggerUpdate(info) }
        }

        // Configure the offset slider and input
        setupOffsetSlider()
        setupOffsetInput()

        // Update initial UI state
        updateSocketServerStatus()
        updateAdbForwardCommand()

        binding.btnReconnect.setOnClickListener {
            retryConnection()
        }

        binding.btnDisconnectedSignOut.setOnClickListener {
            showSignOutConfirmation()
        }

        binding.btnInstantSignIn.setOnClickListener {
            showInstantSignInDialog()
        }

        binding.btnRefreshCreditsStandard.setOnClickListener {
            refreshCreditsBalance(force = true)
        }

        binding.btnRefreshCreditsProduction.setOnClickListener {
            refreshCreditsBalance(force = true)
        }

        binding.btnDisconnect.setOnClickListener {
            disconnectService()
        }

        binding.btnSignOut.setOnClickListener {
            showSignOutConfirmation()
        }

        binding.btnCancelConnection.setOnClickListener {
            disconnectService()
        }

        binding.btnConnectingSignOut.setOnClickListener {
            showSignOutConfirmation()
        }

        binding.btnErrorPrimaryAction.setOnClickListener {
            retryConnection()
        }

        binding.btnErrorInstantSignIn.setOnClickListener {
            showInstantSignInDialog()
        }

        binding.btnDismissError.setOnClickListener {
            ConnectionStateManager.setState(ConnectionState.DISCONNECTED)
        }

        binding.btnErrorSignOut.setOnClickListener {
            showSignOutConfirmation()
        }

        binding.fetchButton.setOnClickListener {
            fetchElementData()
        }

        binding.toggleOverlay.setOnCheckedChangeListener { _, isChecked ->
            toggleOverlayVisibility(isChecked)
        }

        binding.btnResetOffset.setOnClickListener {
            val accessibilityService = EglepawAccessibilityService.getInstance()
            if (accessibilityService != null) {
                // Force re-calculation
                accessibilityService.setAutoOffsetEnabled(true)

                // Update UI with the new calculated value
                val newOffset = accessibilityService.getOverlayOffset()
                updateOffsetSlider(newOffset)
                updateOffsetInputField(newOffset)

                Toast.makeText(this, "自动偏移已重置：$newOffset", Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(this, "服务不可用", Toast.LENGTH_SHORT).show()
            }
        }

        // Setup enable accessibility button
        binding.enableAccessibilityButton.setOnClickListener {
            openAccessibilitySettings()
        }

        // Help for devices that block the accessibility grant (restricted settings)
        binding.accessibilityHelpLink.setOnClickListener {
            showAccessibilityHelpDialog()
        }

        // Setup enable keyboard button
        binding.enableKeyboardButton.setOnClickListener {
            openKeyboardSettings()
        }

        binding.enableFileAccessButton.setOnClickListener {
            openFileAccessSettings()
        }

        // Setup logs link to show dialog
        binding.logsLink.setOnClickListener {
            showLogsDialog()
        }

        // Check initial accessibility status and sync UI
        updateStatusIndicators()
        syncUIWithAccessibilityService()
        updateSocketServerStatus()
        setupAccessibilityStateObserver()
        setupConnectionStateObserver()
        updateProductionModeUI()
        refreshCreditsBalance()
    }

    override fun onDestroy() {
        super.onDestroy()
        ConfigManager.getInstance(this).removeListener(this)
    }

    override fun onStart() {
        super.onStart()
        registerInstallResultReceiver()
        registerSignatureConflictReceiver()
    }

    override fun onResume() {
        super.onResume()
        // Update the status indicators when app resumes
        updateStatusIndicators()
        syncUIWithAccessibilityService()
        updateSocketServerStatus()
        updateProductionModeUI()
        // Settings can change the saved credentials without a state change.
        if (binding.layoutDisconnected.visibility == View.VISIBLE) {
            renderDisconnectedCard(currentConnectionState)
        }
        refreshCreditsBalance()
        consumePendingUpdateInstallResult()
        checkForUpdates()
    }

    override fun onStop() {
        super.onStop()
        unregisterInstallResultReceiver()
        unregisterSignatureConflictReceiver()
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        // Update keyboard warning when window regains focus (e.g., after IME picker closes)
        if (hasFocus) {
            updateKeyboardWarningBanner()
        }
    }

    private fun updateProductionModeUI() {
        val configManager = ConfigManager.getInstance(this)
        if (configManager.productionMode) {
            binding.layoutStandardUi.visibility = View.GONE
            binding.layoutProductionMode.visibility = View.VISIBLE
            binding.textProductionDeviceId.text = "设备 ID：${configManager.deviceID}"
        } else {
            binding.layoutStandardUi.visibility = View.VISIBLE
            binding.layoutProductionMode.visibility = View.GONE
        }
        syncUpdateBannerVisibility()
        renderCreditsUi()
    }

    private fun refreshCreditsBalance(force: Boolean = false) {
        val configManager = ConfigManager.getInstance(this)
        val authToken = configManager.reverseConnectionToken.trim()
        val cloudBaseUrl = PortalCloudClient.deriveCloudBaseUrl(configManager.reverseConnectionUrlOrDefault)
        val fingerprint = currentCreditsFingerprint(authToken, cloudBaseUrl)
        PortalBalanceRepository.observeFingerprint(fingerprint)

        renderCreditsUi()

        if (currentConnectionState != ConnectionState.CONNECTED ||
            authToken.isBlank() ||
            cloudBaseUrl == null ||
            fingerprint == null
        ) {
            return
        }

        PortalBalanceRepository.loadBalance(
            fingerprint = fingerprint,
            cloudBaseUrl = cloudBaseUrl,
            authToken = authToken,
            force = force,
            loader = portalCloudClient::loadBalance,
        ) {
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread

                renderCreditsUi()
            }
        }
    }

    private fun renderCreditsUi() {
        val configManager = ConfigManager.getInstance(this)
        val authToken = configManager.reverseConnectionToken.trim()
        val cloudBaseUrl = PortalCloudClient.deriveCloudBaseUrl(configManager.reverseConnectionUrlOrDefault)
        val creditsState = PortalBalanceRepository.snapshot(currentCreditsFingerprint(authToken, cloudBaseUrl))
        val shouldShow =
            currentConnectionState == ConnectionState.CONNECTED &&
                authToken.isNotBlank() &&
                cloudBaseUrl != null
        val isProductionMode = configManager.productionMode

        renderCreditsCard(
            show = shouldShow && !isProductionMode,
            state = creditsState,
            metricsCard = binding.cardCreditsMetricsStandard,
            balanceView = binding.textCreditsBalanceStandard,
            usageView = binding.textCreditsUsageStandard,
            messageView = binding.textCreditsMessageStandard,
            refreshButton = binding.btnRefreshCreditsStandard,
            card = binding.cardCreditsStandard,
        )
        renderCreditsCard(
            show = shouldShow && isProductionMode,
            state = creditsState,
            metricsCard = binding.cardCreditsMetricsProduction,
            balanceView = binding.textCreditsBalanceProduction,
            usageView = binding.textCreditsUsageProduction,
            messageView = binding.textCreditsMessageProduction,
            refreshButton = binding.btnRefreshCreditsProduction,
            card = binding.cardCreditsProduction,
        )
    }

    private fun renderCreditsCard(
        show: Boolean,
        state: PortalBalanceCacheState,
        metricsCard: View,
        balanceView: TextView,
        usageView: TextView,
        messageView: TextView,
        refreshButton: View,
        card: View,
    ) {
        card.visibility = if (show) View.VISIBLE else View.GONE
        if (!show) {
            return
        }

        val info = state.info
        val balanceLine = info?.let {
            if (info.unlimited) {
                getString(R.string.credits_balance_unlimited)
            } else {
                getString(
                    R.string.credits_balance_line,
                    formatCreditsCount(info.balance),
                )
            }
        }?.takeIf { it.isNotBlank() }
        val usageLine = info?.let {
            getString(
                R.string.credits_usage_line,
                formatCreditsCount(info.usage),
            )
        }?.takeIf { it.isNotBlank() }

        val hasMetrics =
            bindCreditsLine(balanceView, balanceLine) or
                bindCreditsLine(usageView, usageLine)
        metricsCard.visibility = if (hasMetrics) View.VISIBLE else View.GONE

        val message = when {
            state.isLoading && hasMetrics -> getString(R.string.credits_refreshing)
            state.isLoading -> getString(R.string.credits_loading)
            !state.message.isNullOrBlank() -> state.message
            else -> null
        }
        messageView.text = message
        messageView.visibility = if (message.isNullOrBlank()) View.GONE else View.VISIBLE
        refreshButton.isEnabled = !state.isLoading
    }

    private fun formatCreditsCount(value: Int): String {
        return NumberFormat.getIntegerInstance().format(value)
    }

    private fun currentCreditsFingerprint(authToken: String, cloudBaseUrl: String?): String? {
        if (authToken.isBlank() || cloudBaseUrl == null) {
            return null
        }
        return PortalBalanceRepository.buildFingerprint(cloudBaseUrl, authToken)
    }

    private fun bindCreditsLine(view: TextView, text: String?): Boolean {
        val normalized = text?.takeIf { it.isNotBlank() }
        view.text = normalized.orEmpty()
        view.visibility = if (normalized == null) View.GONE else View.VISIBLE
        return normalized != null
    }

    private fun showInstallSnackbar(message: String, success: Boolean) {
        val snackbar = Snackbar.make(binding.root, message, Snackbar.LENGTH_LONG)
        if (!success) {
            snackbar.setBackgroundTint(ContextCompat.getColor(this, R.color.eglepaw_destructive))
        }
        val textView = snackbar.view.findViewById<TextView>(
            com.google.android.material.R.id.snackbar_text
        )
        textView.maxLines = 4
        textView.ellipsize = null
        textView.isSingleLine = false
        snackbar.show()
    }

    private fun registerInstallResultReceiver() {
        if (isInstallReceiverRegistered) return
        val filter = IntentFilter(ApiHandler.ACTION_INSTALL_RESULT)
        ContextCompat.registerReceiver(
            this,
            installResultReceiver,
            filter,
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isInstallReceiverRegistered = true
    }

    private fun unregisterInstallResultReceiver() {
        if (!isInstallReceiverRegistered) return
        try {
            unregisterReceiver(installResultReceiver)
        } catch (e: Exception) {
            Log.w("MainActivity", "Failed to unregister install receiver", e)
        } finally {
            isInstallReceiverRegistered = false
        }
    }

    private fun registerSignatureConflictReceiver() {
        if (isSignatureConflictReceiverRegistered) return
        ContextCompat.registerReceiver(
            this,
            signatureConflictReceiver,
            IntentFilter(UpdateInstallReceiver.ACTION_SIGNATURE_CONFLICT),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        isSignatureConflictReceiverRegistered = true
    }

    private fun unregisterSignatureConflictReceiver() {
        if (!isSignatureConflictReceiverRegistered) return
        try {
            unregisterReceiver(signatureConflictReceiver)
        } catch (e: Exception) {
            Log.w("MainActivity", "Failed to unregister update receiver", e)
        } finally {
            isSignatureConflictReceiverRegistered = false
        }
    }

    private fun checkForUpdates() {
        if (UpdateChecker.isUpdateInstallInProgress()) {
            showUpdateInProgressState()
            return
        }
        UpdateChecker.checkOnStartupIfNeeded(this) { result ->
            if (isFinishing || isDestroyed) return@checkOnStartupIfNeeded
            when (result) {
                is UpdateCheckResult.Available -> showUpdateBanner(result.info)
                UpdateCheckResult.UpToDate,
                is UpdateCheckResult.Failed,
                -> hideUpdateBanner()
            }
        }
    }

    private fun showUpdateBanner(info: UpdateInfo) {
        pendingUpdateInfo = info
        val message = getString(R.string.update_available_version, info.latestVersion)
        binding.updateBannerText.text = message
        binding.updateBannerTextProduction.text = message
        if (UpdateChecker.isUpdateInstallInProgress()) {
            showUpdateInProgressState()
        } else {
            resetUpdateBannerButton()
        }
        syncUpdateBannerVisibility()
    }

    private fun hideUpdateBanner() {
        pendingUpdateInfo = null
        binding.updateBanner.visibility = View.GONE
        binding.updateBannerProduction.visibility = View.GONE
        resetUpdateBannerButton()
    }

    private fun syncUpdateBannerVisibility() {
        if (!::binding.isInitialized) return
        val showUpdate = pendingUpdateInfo != null
        val productionMode = ConfigManager.getInstance(this).productionMode
        binding.updateBanner.visibility =
            if (showUpdate && !productionMode) View.VISIBLE else View.GONE
        binding.updateBannerProduction.visibility =
            if (showUpdate && productionMode) View.VISIBLE else View.GONE
    }

    private fun triggerUpdate(info: UpdateInfo) {
        if (UpdateChecker.isUpdateInstallInProgress()) {
            showUpdateInProgressState()
            return
        }
        if (!packageManager.canRequestPackageInstalls()) {
            showInstallPermissionDialogForUpdate()
            return
        }

        showUpdateInProgressState()
        UpdateChecker.downloadAndInstall(
            context = this,
            updateInfo = info,
            onProgress = { percent ->
                if (isFinishing || isDestroyed) return@downloadAndInstall
                setUpdateButtonsText(getString(R.string.update_downloading_percent, percent))
            },
            onError = { message ->
                if (isFinishing || isDestroyed) return@downloadAndInstall
                resetUpdateBannerButton()
                Toast.makeText(this, message, Toast.LENGTH_LONG).show()
            },
        )
    }

    private fun resetUpdateBannerButton() {
        if (::binding.isInitialized) {
            setUpdateButtonsEnabled(true)
            setUpdateButtonsText(getString(R.string.update_now))
        }
    }

    private fun showUpdateInProgressState() {
        if (!::binding.isInitialized) return
        setUpdateButtonsEnabled(false)
        setUpdateButtonsText(getString(R.string.update_downloading))
    }

    private fun setUpdateButtonsEnabled(enabled: Boolean) {
        binding.btnUpdate.isEnabled = enabled
        binding.btnUpdateProduction.isEnabled = enabled
    }

    private fun setUpdateButtonsText(text: CharSequence) {
        binding.btnUpdate.text = text
        binding.btnUpdateProduction.text = text
    }

    private fun consumePendingUpdateInstallResult() {
        when (val result = UpdateChecker.pendingInstallResult) {
            is InstallResult.Done -> {
                UpdateChecker.pendingInstallResult = null
                resetUpdateBannerButton()
                if (result.success) hideUpdateBanner()
                showInstallSnackbar(result.message, result.success)
            }
            is InstallResult.SignatureConflict -> {
                UpdateChecker.pendingInstallResult = null
                showSignatureConflictDialog(result.apkSavedToDownloads, result.apkUrl)
            }
            null -> Unit
        }
    }

    private fun showInstallPermissionDialogForUpdate() {
        AlertDialog.Builder(this)
            .setTitle(R.string.update_install_permission_title)
            .setMessage(R.string.update_install_permission_message)
            .setPositiveButton(R.string.update_open_install_settings) { _, _ ->
                UpdateChecker.openInstallPermissionSettings(this)
            }
            .setNegativeButton(R.string.cancel, null)
            .show()
    }

    private fun showSignatureConflictDialog(apkSavedToDownloads: Boolean, apkUrl: String?) {
        resetUpdateBannerButton()
        val builder = AlertDialog.Builder(this)
            .setTitle(R.string.update_requires_reinstall)
            .setNegativeButton(R.string.cancel, null)

        if (apkSavedToDownloads) {
            builder
                .setMessage(R.string.update_signature_mismatch_message)
                .setPositiveButton(R.string.update_uninstall) { _, _ ->
                    UpdateChecker.openAppDetailsSettings(this)
                }
        } else {
            builder.setMessage(R.string.update_signature_mismatch_save_failed_message)
            if (!apkUrl.isNullOrBlank()) {
                builder.setPositiveButton(R.string.update_download_apk) { _, _ ->
                    openUpdateApkUrl(apkUrl)
                }
            } else {
                builder.setPositiveButton(android.R.string.ok, null)
            }
        }

        builder.show()
    }

    private fun openUpdateApkUrl(apkUrl: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(apkUrl)))
        } catch (e: Exception) {
            Toast.makeText(this, R.string.update_open_download_failed, Toast.LENGTH_LONG).show()
        }
    }

    override fun onOverlayVisibilityChanged(visible: Boolean) {
        runOnUiThread {
            binding.toggleOverlay.isChecked = visible
        }
    }

    override fun onOverlayOffsetChanged(offset: Int) {
        runOnUiThread {
            if (!isProgrammaticUpdate) {
                isProgrammaticUpdate = true
                binding.offsetSlider.progress = offset - MIN_OFFSET
                binding.offsetValueDisplay.setText(offset.toString())
                isProgrammaticUpdate = false
            }
        }
    }

    override fun onSocketServerEnabledChanged(enabled: Boolean) {
        // No-op or update UI if needed
    }

    override fun onSocketServerPortChanged(port: Int) {
        // No-op or update UI if needed
    }

    override fun onProductionModeChanged(enabled: Boolean) {
        runOnUiThread {
            updateProductionModeUI()
        }
    }

    private fun disconnectService() {
        val configManager = ConfigManager.getInstance(this)
        configManager.reverseConnectionEnabled = false

        val serviceIntent =
            Intent(this, ReverseConnectionService::class.java).apply {
                action = ReverseConnectionService.ACTION_DISCONNECT
            }
        performExplicitReverseConnectionDisconnect(
            markExplicitlyDisconnected = configManager::markReverseJoinExplicitlyDisconnected,
            publishDisconnected = ConnectionStateManager::setState,
            dispatchDisconnect = { startService(serviceIntent) },
        )
    }

    private fun showSignOutConfirmation() {
        AlertDialog.Builder(this, R.style.Theme_EglepawPortal_Dialog)
            .setTitle(getString(R.string.sign_out_confirmation_title))
            .setMessage(getString(R.string.sign_out_confirmation_message))
            .setNegativeButton(android.R.string.cancel, null)
            .setPositiveButton(getString(R.string.sign_out)) { _, _ ->
                signOutLocally()
            }
            .show()
    }

    private fun signOutLocally() {
        val configManager = ConfigManager.getInstance(this)
        disconnectService()
        configManager.clearCloudCredentials()
        configManager.reverseConnectionEnabled = false
        ConnectionStateManager.setState(ConnectionState.DISCONNECTED)
        refreshCreditsBalance(force = true)
    }

    private fun restartReverseConnectionService() {
        val serviceIntent = Intent(
            ReverseConnectionService.ACTION_RECONNECT,
            null,
            this,
            ReverseConnectionService::class.java,
        )
        startForegroundService(serviceIntent)
    }

    private fun applyConnectionDialogWidth(dialog: AlertDialog) {
        dialog.window?.setLayout(
            (resources.displayMetrics.widthPixels * 0.9f).toInt(),
            android.view.WindowManager.LayoutParams.WRAP_CONTENT
        )
    }

    private fun retryConnection() {
        val configManager = ConfigManager.getInstance(this)
        configManager.reverseConnectionEnabled = true
        configManager.reverseAutoConnectEnabled = true
        restartReverseConnectionService()
    }

    private fun showInstantSignInDialog() {
        Log.d(TAG, "showInstantSignInDialog: Opening dialog")
        val dialogView = layoutInflater.inflate(R.layout.dialog_api_key_connection, null)
        val inputToken = dialogView.findViewById<TextInputEditText>(R.id.input_custom_token)
        val btnCancel =
            dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_cancel)
        val btnConnect =
            dialogView.findViewById<com.google.android.material.button.MaterialButton>(R.id.btn_connect)

        val configManager = ConfigManager.getInstance(this)

        val existingToken = configManager.reverseConnectionToken
        Log.d(TAG, "showInstantSignInDialog: Existing API key length=${existingToken.length}")
        if (existingToken.isNotBlank()) {
            inputToken.setText(existingToken)
        }

        inputToken.addWhitespaceStrippingWatcher()

        val dialog = AlertDialog.Builder(this, R.style.Theme_EglepawPortal_Dialog)
            .setView(dialogView)
            .create()

        dialog.window?.setBackgroundDrawableResource(R.color.background_card)

        btnCancel.setOnClickListener {
            Log.d(TAG, "showInstantSignInDialog: Cancel clicked")
            dialog.dismiss()
        }

        btnConnect.setOnClickListener {
            val apiKey = sanitizeToken(inputToken.text?.toString())

            Log.d(TAG, "showInstantSignInDialog: Connect clicked, API key length=${apiKey.length}")

            if (apiKey.isBlank()) {
                Log.w(TAG, "showInstantSignInDialog: API key is blank")
                Toast.makeText(this, "请输入 API 密钥", Toast.LENGTH_SHORT).show()
                return@setOnClickListener
            }

            Log.d(TAG, "showInstantSignInDialog: Saving config...")
            configManager.reverseConnectionToken = apiKey
            configManager.reverseConnectionEnabled = true
            configManager.reverseAutoConnectEnabled = true

            Log.d(TAG, "showInstantSignInDialog: Restarting reverse connection service")
            restartReverseConnectionService()
            refreshCreditsBalance(force = true)

            dialog.dismiss()
            Toast.makeText(this, "正在连接…", Toast.LENGTH_SHORT).show()
        }

        dialog.show()
        applyConnectionDialogWidth(dialog)
        Log.d(TAG, "showInstantSignInDialog: Dialog shown")
    }

    private fun setupConnectionStateObserver() {
        ConnectionStateManager.connectionState.observe(this) { state ->
            currentConnectionState = state
            when (state) {
                ConnectionState.UNAUTHORIZED, ConnectionState.BAD_REQUEST ->
                    cloudCredentialsRejected = true
                ConnectionState.CONNECTED -> cloudCredentialsRejected = false
                else -> Unit
            }
            binding.layoutDisconnected.visibility = View.GONE
            binding.layoutConnecting.visibility = View.GONE
            binding.layoutConnected.visibility = View.GONE
            binding.layoutError.visibility = View.GONE
            binding.btnErrorPrimaryAction.text = getString(R.string.retry)
            binding.btnErrorInstantSignIn.visibility = View.GONE
            binding.btnSignOut.visibility = View.GONE
            binding.btnConnectingSignOut.visibility = View.GONE
            binding.btnErrorSignOut.visibility = View.GONE
            val showSignOut = ConnectionCardUiPolicy.shouldShowSignOut(
                state = state,
                hasCloudCredentials = ConfigManager.getInstance(this).hasCloudCredentials,
            )

            when (state) {
                ConnectionState.CONNECTED -> {
                    binding.layoutConnected.visibility = View.VISIBLE
                    binding.btnSignOut.visibility = if (showSignOut) View.VISIBLE else View.GONE
                    binding.textDeviceId.text =
                        "Device ID: ${ConfigManager.getInstance(this).deviceID}"
                }

                ConnectionState.CONNECTING, ConnectionState.RECONNECTING -> {
                    binding.layoutConnecting.visibility = View.VISIBLE
                    binding.btnConnectingSignOut.visibility =
                        if (showSignOut) View.VISIBLE else View.GONE
                    if (state == ConnectionState.RECONNECTING) {
                        binding.textConnectingStatus.text = "正在重连…"
                        binding.textConnectingSubtitle.text =
                            getString(R.string.reconnecting_subtitle)
                    } else {
                        binding.textConnectingStatus.text = "正在连接…"
                        binding.textConnectingSubtitle.text =
                            getString(R.string.connecting_subtitle)
                    }
                }

                ConnectionState.UNAUTHORIZED -> {
                    binding.layoutError.visibility = View.VISIBLE
                    binding.btnErrorSignOut.visibility =
                        if (showSignOut) View.VISIBLE else View.GONE
                    binding.textErrorSubtitle.text =
                        getString(R.string.error_unauthorized_actionable)
                    binding.btnErrorInstantSignIn.visibility = View.VISIBLE
                }

                ConnectionState.LIMIT_EXCEEDED -> {
                    binding.layoutError.visibility = View.VISIBLE
                    binding.btnErrorSignOut.visibility =
                        if (showSignOut) View.VISIBLE else View.GONE
                    binding.textErrorSubtitle.text = getString(R.string.error_limit_exceeded)
                }

                ConnectionState.BAD_REQUEST -> {
                    binding.layoutError.visibility = View.VISIBLE
                    binding.btnErrorSignOut.visibility =
                        if (showSignOut) View.VISIBLE else View.GONE
                    binding.textErrorSubtitle.text =
                        getString(R.string.error_bad_request_actionable)
                    binding.btnErrorInstantSignIn.visibility = View.VISIBLE
                }

                ConnectionState.ERROR -> {
                    binding.layoutError.visibility = View.VISIBLE
                    binding.btnErrorSignOut.visibility =
                        if (showSignOut) View.VISIBLE else View.GONE
                    binding.textErrorSubtitle.text = getString(R.string.error_unknown)
                }

                else -> {
                    binding.layoutDisconnected.visibility = View.VISIBLE
                    renderDisconnectedCard(state)
                }
            }
            refreshCreditsBalance()
        }
    }

    private fun renderDisconnectedCard(state: ConnectionState) {
        val offerReconnect = ConnectionCardUiPolicy.shouldOfferReconnect(
            state = state,
            hasCloudCredentials = ConfigManager.getInstance(this).hasCloudCredentials,
            credentialsRejected = cloudCredentialsRejected,
        )
        val reconnectVisibility = if (offerReconnect) View.VISIBLE else View.GONE
        val signInVisibility = if (offerReconnect) View.GONE else View.VISIBLE
        binding.textDisconnectedTitle.setText(
            if (offerReconnect) R.string.saved_connection_title else R.string.connect_to_eglepaw_title,
        )
        binding.textDisconnectedSubtitle.setText(
            if (offerReconnect) R.string.saved_connection_subtitle else R.string.connect_to_eglepaw_subtitle,
        )
        binding.btnReconnect.visibility = reconnectVisibility
        binding.btnDisconnectedSignOut.visibility = reconnectVisibility
        binding.btnInstantSignIn.visibility = signInVisibility
    }

    private fun setupNetworkInfo() {
        val configManager = ConfigManager.getInstance(this)

        binding.authTokenText.text = configManager.authToken

        binding.btnCopyToken.setOnClickListener {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
            val clip = android.content.ClipData.newPlainText("Auth Token", configManager.authToken)
            clipboard.setPrimaryClip(clip)
            Toast.makeText(this, "令牌已复制", Toast.LENGTH_SHORT).show()
        }

        binding.deviceIpText.text = getIpAddress() ?: "Unavailable (Check WiFi)"
    }

    private fun getIpAddress(): String? {
        try {
            val interfaces = java.net.NetworkInterface.getNetworkInterfaces()
            while (interfaces.hasMoreElements()) {
                val networkInterface = interfaces.nextElement()
                val addresses = networkInterface.inetAddresses
                while (addresses.hasMoreElements()) {
                    val address = addresses.nextElement()
                    if (!address.isLoopbackAddress && address is java.net.Inet4Address)
                        return address.hostAddress
                }
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error getting IP: ${e.message}")
        }
        return null
    }

    private fun updateStatusIndicators() {
        updateAccessibilityStatusIndicator()
        updateKeyboardWarningBanner()
        updateFileAccessBanner()
    }

    private fun syncUIWithAccessibilityService() {
        val accessibilityService = EglepawAccessibilityService.getInstance()
        if (accessibilityService != null) {
            // Sync overlay toggle
            binding.toggleOverlay.isChecked = accessibilityService.isOverlayVisible()

            // Sync offset controls - show actual applied offset
            val displayOffset = accessibilityService.getOverlayOffset()
            updateOffsetSlider(displayOffset)
            updateOffsetInputField(displayOffset)
        }
    }

    private fun setupOffsetSlider() {
        // Initialize the slider with the new range
        binding.offsetSlider.max = SLIDER_RANGE

        // Get initial value from service if available, otherwise use default
        val accessibilityService = EglepawAccessibilityService.getInstance()
        val initialOffset = accessibilityService?.getOverlayOffset() ?: DEFAULT_OFFSET

        // Convert the initial offset to slider position
        val initialSliderPosition = initialOffset - MIN_OFFSET
        binding.offsetSlider.progress = initialSliderPosition

        // Set listener for slider changes
        binding.offsetSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                // Convert slider position back to actual offset value (range -256 to +256)
                val offsetValue = progress + MIN_OFFSET

                // Update input field to match slider (only when user is sliding)
                if (fromUser) {
                    updateOffsetInputField(offsetValue)
                    updateOverlayOffset(offsetValue)
                }
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) {
                // Not needed
            }

            override fun onStopTrackingTouch(seekBar: SeekBar?) {
                // Final update when user stops sliding
                val offsetValue = seekBar?.progress?.plus(MIN_OFFSET) ?: DEFAULT_OFFSET
                updateOverlayOffset(offsetValue)
            }
        })
    }

    private fun setupOffsetInput() {
        // Get initial value from service if available, otherwise use default
        val accessibilityService = EglepawAccessibilityService.getInstance()
        val initialOffset = accessibilityService?.getOverlayOffset() ?: DEFAULT_OFFSET

        // Set initial value
        isProgrammaticUpdate = true
        binding.offsetValueDisplay.setText(initialOffset.toString())
        isProgrammaticUpdate = false

        // Apply on enter key
        binding.offsetValueDisplay.setOnEditorActionListener { _, actionId, _ ->
            if (actionId == EditorInfo.IME_ACTION_DONE) {
                applyInputOffset()
                true
            } else {
                false
            }
        }

        // Input validation and auto-apply
        binding.offsetValueDisplay.addTextChangedListener(object : TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}

            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}

            override fun afterTextChanged(s: Editable?) {
                // Skip processing if this is a programmatic update
                if (isProgrammaticUpdate) return

                try {
                    val value = s.toString().toIntOrNull()
                    if (value != null) {
                        if (value !in MIN_OFFSET..MAX_OFFSET) {
                            binding.offsetValueInputLayout.error =
                                "Value must be between $MIN_OFFSET and $MAX_OFFSET"
                        } else {
                            binding.offsetValueInputLayout.error = null
                            // Auto-apply if value is valid and complete
                            if (s.toString().length > 1 || (s.toString().length == 1 && !s.toString()
                                    .startsWith("-"))
                            ) {
                                applyInputOffset()
                            }
                        }
                    } else if (s.toString().isNotEmpty() && s.toString() != "-") {
                        binding.offsetValueInputLayout.error = "请输入有效数字"
                    } else {
                        binding.offsetValueInputLayout.error = null
                    }
                } catch (e: Exception) {
                    binding.offsetValueInputLayout.error = "请输入有效数字"
                }
            }
        })
    }

    private fun applyInputOffset() {
        try {
            val inputText = binding.offsetValueDisplay.text.toString()
            val offsetValue = inputText.toIntOrNull()

            if (offsetValue != null) {
                // Ensure the value is within bounds
                val boundedValue = offsetValue.coerceIn(MIN_OFFSET, MAX_OFFSET)

                if (boundedValue != offsetValue) {
                    // Update input if we had to bound the value
                    isProgrammaticUpdate = true
                    binding.offsetValueDisplay.setText(boundedValue.toString())
                    isProgrammaticUpdate = false
                    Toast.makeText(this, "数值已调整为有效范围", Toast.LENGTH_SHORT).show()
                }

                // Update slider to match and apply the offset
                val sliderPosition = boundedValue - MIN_OFFSET
                binding.offsetSlider.progress = sliderPosition
                updateOverlayOffset(boundedValue)
            } else {
                // Invalid input
                Toast.makeText(this, "请输入有效数字", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error applying input offset: ${e.message}")
            Toast.makeText(this, "错误：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateOffsetSlider(currentOffset: Int) {
        // Ensure the offset is within our new bounds
        val boundedOffset = currentOffset.coerceIn(MIN_OFFSET, MAX_OFFSET)

        // Update the slider to match the current offset from the service
        val sliderPosition = boundedOffset - MIN_OFFSET
        binding.offsetSlider.progress = sliderPosition
    }

    private fun updateOffsetInputField(currentOffset: Int) {
        // Set flag to prevent TextWatcher from triggering
        isProgrammaticUpdate = true

        // Update the text input to match the current offset
        binding.offsetValueDisplay.setText(currentOffset.toString())

        // Reset flag
        isProgrammaticUpdate = false
    }

    private fun updateOverlayOffset(offsetValue: Int) {
        try {
            val accessibilityService = EglepawAccessibilityService.getInstance()
            if (accessibilityService != null) {
                val success = accessibilityService.setOverlayOffset(offsetValue)
                if (success) {
                    Log.d("EGLEPAW_MAIN", "Offset updated successfully: $offsetValue")
                } else {
                    Log.e("EGLEPAW_MAIN", "Failed to update offset: $offsetValue")
                }
            } else {
                Log.e("EGLEPAW_MAIN", "Accessibility service not available for offset update")
            }
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error updating offset: ${e.message}")
        }
    }

    private fun fetchElementData() {
        try {
            // Use ContentProvider to get combined state (a11y tree + phone state)
            val uri = Uri.parse("content://com.eglepaw.app/state")

            val cursor = contentResolver.query(
                uri,
                null,
                null,
                null,
                null
            )

            cursor?.use {
                if (it.moveToFirst()) {
                    val result = it.getString(0)
                    val jsonResponse = JSONObject(result)

                    if (jsonResponse.getString("status") == "success") {
                        val data = jsonResponse.getString("result")
                        responseText = data
                        Toast.makeText(
                            this,
                            "已成功接收合并状态！",
                            Toast.LENGTH_SHORT
                        ).show()

                        Log.d(
                            "EGLEPAW_MAIN",
                            "Combined state data received: ${
                                data.take(100.coerceAtMost(data.length))
                            }...",
                        )
                    } else {
                        val error = jsonResponse.getString("error")
                        responseText = "Error: $error"
                        Toast.makeText(this, "错误：$error", Toast.LENGTH_SHORT).show()
                    }
                }
            }

        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error fetching combined state data: ${e.message}")
            Toast.makeText(this, "获取数据出错：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    private fun toggleOverlayVisibility(visible: Boolean) {
        try {
            val accessibilityService = EglepawAccessibilityService.getInstance()
            if (accessibilityService != null) {
                val success = accessibilityService.setOverlayVisible(visible)
                if (success) {
                    Log.d("EGLEPAW_MAIN", "Overlay visibility toggled to: $visible")
                } else {
                    Log.e("EGLEPAW_MAIN", "Failed to toggle overlay visibility")
                }
            } else {
                Log.e("EGLEPAW_MAIN", "Accessibility service not available for overlay toggle")
            }
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error toggling overlay: ${e.message}")
        }
    }

    private fun setupAccessibilityStateObserver() {
        EglepawAccessibilityService.isConnected.observe(this) {
            updateStatusIndicators()
            syncUIWithAccessibilityService()
            updateSocketServerStatus()
        }
    }

    private fun isAccessibilityServiceEnabled(): Boolean {
        return EglepawAccessibilityService.getInstance() != null
    }

    private fun updateAccessibilityStatusIndicator() {
        val isEnabled = isAccessibilityServiceEnabled()

        if (isEnabled) {
            // Show enabled card, hide banner
            // TODO add ext functions, makeVisible, makeInvisible, makeVisibleIf, makeVisibleIfElse etc.
            binding.accessibilityStatusEnabled.visibility = View.VISIBLE
            binding.accessibilityBanner.visibility = View.GONE
            binding.accessibilityHelpLink.visibility = View.GONE
        } else {
            // Show banner, hide enabled card
            binding.accessibilityStatusEnabled.visibility = View.GONE
            binding.accessibilityBanner.visibility = View.VISIBLE
            binding.accessibilityHelpLink.visibility = View.VISIBLE
        }
    }

    // Update keyboard warning banner visibility
    private fun updateKeyboardWarningBanner() {
        val isKeyboardSelected = isKeyboardSelected()
        val isAccessibilityEnabled = isAccessibilityServiceEnabled()
        val oneDp = (resources.displayMetrics.density + 0.5f).toInt()

        // Keep keyboard switching accessible from the main screen whenever the app is
        // functional via accessibility or Eglepaw Keyboard is currently selected.
        if (isAccessibilityEnabled || isKeyboardSelected) {
            val bannerBackgroundColor = ContextCompat.getColor(
                this,
                if (isKeyboardSelected) R.color.background_card else R.color.alert_warning_bg
            )
            val bannerStrokeColor = ContextCompat.getColor(this, R.color.stroke_gray)
            val buttonBackgroundColor = ContextCompat.getColor(
                this,
                if (isKeyboardSelected) android.R.color.transparent else R.color.alert_warning_button
            )
            val buttonTextColor = ContextCompat.getColor(
                this,
                if (isKeyboardSelected) R.color.status_success else R.color.text_white
            )

            binding.keyboardWarningBanner.setCardBackgroundColor(bannerBackgroundColor)
            binding.keyboardWarningBanner.strokeWidth = if (isKeyboardSelected) oneDp else 0
            binding.keyboardWarningBanner.setStrokeColor(bannerStrokeColor)
            binding.enableKeyboardButton.setBackgroundTintList(
                android.content.res.ColorStateList.valueOf(buttonBackgroundColor)
            )
            binding.enableKeyboardButton.setTextColor(buttonTextColor)
            if (isKeyboardSelected) {
                binding.keyboardWarningText.maxLines = 1
                binding.keyboardWarningText.ellipsize = android.text.TextUtils.TruncateAt.END
            } else {
                binding.keyboardWarningText.maxLines = Int.MAX_VALUE
                binding.keyboardWarningText.ellipsize = null
            }
            binding.keyboardWarningText.text = getString(
                if (isKeyboardSelected) R.string.keyboard_enabled_message
                else R.string.keyboard_not_enabled_warning
            )
            binding.enableKeyboardButton.text = getString(
                if (isKeyboardSelected) R.string.switch_keyboard
                else R.string.select_keyboard
            )
            binding.keyboardWarningIcon.setImageResource(
                if (isKeyboardSelected) R.drawable.circle_check else R.drawable.info
            )
            binding.keyboardWarningIcon.imageTintList = if (isKeyboardSelected) {
                null
            } else {
                android.content.res.ColorStateList.valueOf(
                    ContextCompat.getColor(this, R.color.eglepaw_warning)
                )
            }
            binding.keyboardWarningBanner.visibility = View.VISIBLE
        } else {
            binding.keyboardWarningBanner.visibility = View.GONE
        }
    }

    private fun updateFileAccessBanner() {
        when {
            android.os.Build.VERSION.SDK_INT < android.os.Build.VERSION_CODES.R -> {
                binding.fileAccessBannerText.setText(R.string.file_access_requires_android_11)
                binding.enableFileAccessButton.visibility = View.GONE
                binding.fileAccessBanner.visibility = View.VISIBLE
            }

            !android.os.Environment.isExternalStorageManager() -> {
                binding.fileAccessBannerText.setText(R.string.file_access_not_granted)
                binding.enableFileAccessButton.visibility = View.VISIBLE
                binding.fileAccessBanner.visibility = View.VISIBLE
            }

            else -> {
                binding.fileAccessBanner.visibility = View.GONE
            }
        }
    }

    private fun openFileAccessSettings() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.R) {
            Toast.makeText(this, R.string.file_access_requires_android_11, Toast.LENGTH_SHORT).show()
            return
        }
        try {
            val intent = Intent(
                Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                "package:$packageName".toUri()
            )
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("MainActivity", "Error opening file access settings: ${e.message}")
            try {
                startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION))
            } catch (_: Exception) {
                Toast.makeText(this, "无法打开文件访问设置", Toast.LENGTH_SHORT).show()
            }
        }
    }

    // Check if EglepawKeyboardIME is selected as the active input method
    private fun isKeyboardSelected(): Boolean {
        return EglepawKeyboardIME.isSelected(this)
    }

    // Open keyboard/input method settings
    private fun openKeyboardSettings() {
        if (!isKeyboardEnabled()) {
            openInputMethodSettings(R.string.keyboard_enable_settings_help)
            return
        }

        if (hasAlternativeEnabledKeyboard() && showInputMethodPicker()) {
            return
        }

        openInputMethodSettings(R.string.keyboard_switch_settings_help)
    }

    // Check if EglepawKeyboardIME is enabled (in the list of available keyboards)
    private fun isKeyboardEnabled(): Boolean {
        return try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            val enabledInputMethods = imm.enabledInputMethodList

            enabledInputMethods.any {
                it.packageName == packageName && it.serviceName.contains("EglepawKeyboardIME")
            }
        } catch (e: Exception) {
            Log.e("MainActivity", "Error checking keyboard enabled status: ${e.message}")
            false
        }
    }

    private fun hasAlternativeEnabledKeyboard(): Boolean {
        return try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.enabledInputMethodList.size > 1
        } catch (e: Exception) {
            Log.e("MainActivity", "Error checking enabled keyboard count: ${e.message}")
            false
        }
    }

    private fun showInputMethodPicker(): Boolean {
        return try {
            val imm = getSystemService(Context.INPUT_METHOD_SERVICE) as InputMethodManager
            imm.showInputMethodPicker()
            true
        } catch (e: Exception) {
            Log.e("MainActivity", "Error showing IME picker: ${e.message}")
            false
        }
    }

    // Open input method settings
    private fun openInputMethodSettings(messageResId: Int) {
        try {
            val intent = Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
            startActivity(intent)
            Toast.makeText(
                this,
                getString(messageResId),
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Log.e("MainActivity", "Error opening keyboard settings: ${e.message}")
            Toast.makeText(
                this,
                "打开键盘设置失败",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    // Open accessibility settings to enable the service
    private fun openAccessibilitySettings() {
        try {
            val intent = Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)
            startActivity(intent)
            Toast.makeText(
                this,
                "请在系统无障碍设置中开启鹰爪",
                Toast.LENGTH_LONG
            ).show()
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error opening accessibility settings: ${e.message}")
            Toast.makeText(
                this,
                "打开无障碍设置失败",
                Toast.LENGTH_SHORT
            ).show()
        }
    }

    /** Guidance for OEM "restricted settings" that block the accessibility grant (droidrun issue #37). */
    private fun showAccessibilityHelpDialog() {
        AlertDialog.Builder(this)
            .setTitle(R.string.accessibility_help_title)
            .setMessage(R.string.accessibility_help_message)
            .setPositiveButton(R.string.accessibility_help_open_details) { _, _ ->
                openAppDetailsSettings()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun openAppDetailsSettings() {
        try {
            val intent = Intent(
                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                Uri.fromParts("package", packageName, null),
            )
            startActivity(intent)
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error opening app details: ${e.message}")
            Toast.makeText(this, "打开应用详情失败", Toast.LENGTH_SHORT).show()
        }
    }

    private fun updateSocketServerStatus() {
        try {
            val accessibilityService = EglepawAccessibilityService.getInstance()
            if (accessibilityService != null) {
                val status = accessibilityService.getSocketServerStatus()
                binding.socketServerStatus.text = status
                binding.socketServerStatus.setTextColor(ContextCompat.getColor(this, R.color.eglepaw_success))
            } else {
                binding.socketServerStatus.text = "服务不可用"
            }
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error updating socket server status: ${e.message}")
            binding.socketServerStatus.text = "错误"
        }
    }

    private fun updateAdbForwardCommand() {
        try {
            val accessibilityService = EglepawAccessibilityService.getInstance()
            if (accessibilityService != null) {
                val command = accessibilityService.getAdbForwardCommand()
                binding.adbForwardCommand.text = command
            } else {
                val configManager = ConfigManager.getInstance(this)
                val port = configManager.socketServerPort
                binding.adbForwardCommand.text = "adb forward tcp:$port tcp:$port"
            }
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error updating ADB forward command: ${e.message}")
            binding.adbForwardCommand.text = "错误"
        }
    }

    private fun setAppVersion() {
        try {
            val packageInfo = packageManager.getPackageInfo(packageName, 0)
            val version = packageInfo.versionName
            binding.versionText.text = "版本：$version"
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error getting app version: ${e.message}")
            binding.versionText.text = "版本：未知"
        }
    }

    private fun showLogsDialog() {
        try {
            // Create a scrollable TextView for the logs
            val scrollView = androidx.core.widget.NestedScrollView(this)
            val textView = TextView(this).apply {
                text = responseText.ifEmpty { "No logs available. Fetch data first." }
                textSize = 12f
                setTextColor(ContextCompat.getColor(context, R.color.eglepaw_foreground))
                setPadding(40, 40, 40, 40)
                setTextIsSelectable(true)
            }
            scrollView.addView(textView)

            AlertDialog.Builder(this)
                .setTitle("响应日志")
                .setView(scrollView)
                .setPositiveButton("关闭") { dialog, _ ->
                    dialog.dismiss()
                }
                .setNeutralButton("复制") { _, _ ->
                    val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val clip = android.content.ClipData.newPlainText("Response Logs", responseText)
                    clipboard.setPrimaryClip(clip)
                    Toast.makeText(this, "日志已复制到剪贴板", Toast.LENGTH_SHORT).show()
                }
                .create()
                .apply {
                    window?.setBackgroundDrawableResource(android.R.color.background_dark)
                }
                .show()
        } catch (e: Exception) {
            Log.e("EGLEPAW_MAIN", "Error showing logs dialog: ${e.message}")
            Toast.makeText(this, "显示日志出错：${e.message}", Toast.LENGTH_SHORT).show()
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun sanitizeToken(value: String?): String {
        return value?.replace("\\s+".toRegex(), "") ?: ""
    }
}
