package com.blagoslov333.money

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.lifecycleScope
import com.blagoslov333.money.capture.AndroidUriReaderAdapter
import com.blagoslov333.money.capture.CaptureCoordinator
import com.blagoslov333.money.capture.OnnxPaddleOcrAdapter
import com.blagoslov333.money.capture.PdfBoxTextAdapter
import com.blagoslov333.money.capture.ZxingQrDecoderAdapter
import com.blagoslov333.money.data.BackupManager
import com.blagoslov333.money.data.DormantBridgeExporterFactory
import com.blagoslov333.money.data.MoneyDatabase
import com.blagoslov333.money.data.MoneyDatabaseFactory
import com.blagoslov333.money.data.MoneyRepository
import com.blagoslov333.money.data.RestoreResult
import com.blagoslov333.money.ui.AnalyticsViewModel
import com.blagoslov333.money.ui.BiometricGate
import com.blagoslov333.money.ui.BiometricLockController
import com.blagoslov333.money.ui.BiometricLockScreen
import com.blagoslov333.money.ui.BlagoslovMoneyTheme
import com.blagoslov333.money.ui.BudgetViewModel
import com.blagoslov333.money.ui.CaptureViewModel
import com.blagoslov333.money.ui.MoneyAppScaffold
import com.blagoslov333.money.ui.MoreViewModel
import com.blagoslov333.money.ui.OnboardingScreen
import com.blagoslov333.money.ui.OnboardingViewModel
import com.blagoslov333.money.ui.RadarViewModel
import com.blagoslov333.money.ui.ReceiptsViewModel
import com.blagoslov333.money.ui.TodayViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import java.io.File
import java.time.YearMonth

class MainActivity : AppCompatActivity() {

    private lateinit var db: MoneyDatabase
    private lateinit var repo: MoneyRepository
    private lateinit var captureVm: CaptureViewModel
    private lateinit var moreVm: MoreViewModel
    private lateinit var lockController: BiometricLockController
    private var pendingCameraUri: Uri? = null
    private var pendingTxPhotoCallback: ((String) -> Unit)? = null

    private val txPhotoPickerLauncher = registerForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        val cb = pendingTxPhotoCallback
        pendingTxPhotoCallback = null
        if (uri != null && cb != null) {
            lifecycleScope.launch {
                val dir = File(filesDir, "tx_photos").apply { mkdirs() }
                val dest = File(dir, "tx_${System.currentTimeMillis()}.jpg")
                val ok = runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        dest.outputStream().use { out -> input.copyTo(out) }
                    } != null
                }.getOrDefault(false)
                if (ok) cb(dest.absolutePath)
            }
        }
    }

    private val cameraLauncher = registerForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val uri = pendingCameraUri
        if (ok && uri != null) {
            lifecycleScope.launch { captureVm.handleCapturedPhoto(uri.toString()) }
        }
    }

    private val filePickerLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            val mime = contentResolver.getType(uri) ?: "application/pdf"
            lifecycleScope.launch { captureVm.handleSharedUri(uri.toString(), mime) }
        }
    }

    private val restoreBackupLauncher = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            lifecycleScope.launch {
                val staging = File(cacheDir, "restore_pick_${System.currentTimeMillis()}.bak")
                val copied = runCatching {
                    contentResolver.openInputStream(uri)?.use { input ->
                        staging.outputStream().use { out -> input.copyTo(out) }
                    } != null
                }.getOrDefault(false)
                val msg = if (!copied) {
                    "Не успях да прочета избрания архивен файл."
                } else {
                    when (val res = moreVm.restoreBackup(staging)) {
                        is RestoreResult.Success ->
                            "Възстановени ${res.accountsCount} сметки и ${res.receiptsCount} бележки."
                        is RestoreResult.Failed -> res.reason
                    }
                }
                staging.delete()
                Toast.makeText(this@MainActivity, msg, Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        // Privacy Recents blur enabled by default (ADR-0005 / PRD Story 18)
        applyFlagSecure(true)

        db = MoneyDatabaseFactory.createPersistent(applicationContext)
        repo = MoneyRepository(db)
        val backupManager = BackupManager(applicationContext, db, repo)
        val bridgeExporter = DormantBridgeExporterFactory.create(repo)
        val coordinator = CaptureCoordinator(
            repo = repo,
            qrDecoder = ZxingQrDecoderAdapter(),
            ocrEngine = OnnxPaddleOcrAdapter(applicationContext),
            pdfTextAdapter = PdfBoxTextAdapter(applicationContext),
            uriReader = AndroidUriReaderAdapter(applicationContext),
        )

        val sharedMonth = MutableStateFlow(YearMonth.now())
        val onboardingVm = OnboardingViewModel(repo, sharedMonth.value)
        val todayVm = TodayViewModel(repo, sharedMonth)
        val budgetVm = BudgetViewModel(repo, sharedMonth)
        val receiptsVm = ReceiptsViewModel(repo, sharedMonth)
        val radarVm = RadarViewModel(repo)
        val analyticsVm = AnalyticsViewModel(repo, sharedMonth)
        moreVm = MoreViewModel(repo, backupManager, bridgeExporter, sharedMonth)
        captureVm = CaptureViewModel(repo, coordinator)

        val canAuth = isDeviceSecurityEnrolled()
        lockController = BiometricLockController(
            initiallyLocked = canAuth,
            gate = BiometricGate { onSuccess, onFailure ->
                showBiometricPrompt(onSuccess, onFailure)
            },
        )

        handleIncomingIntent(intent)

        setContent {
            BlagoslovMoneyTheme {
                val isLocked by lockController.isLocked.collectAsState()
                val lockError by lockController.errorMessage.collectAsState()
                var onboardingDone by remember { mutableStateOf<Boolean?>(null) }

                LaunchedEffect(Unit) {
                    val bioPref = repo.getMetaFlag(MoneyRepository.META_BIOMETRIC_ENABLED, true)
                    applyFlagSecure(bioPref)
                    if (!bioPref && isLocked) {
                        lockController.consumePendingShare()
                    }
                    onboardingDone = repo.getMetaFlag(MoneyRepository.META_ONBOARDING_DONE, false)
                    if (bioPref && canAuth && isLocked) {
                        lockController.requestUnlock()
                    }
                }

                LaunchedEffect(isLocked) {
                    if (!isLocked) {
                        val queued = lockController.consumePendingShare()
                        if (queued != null) {
                            captureVm.handleSharedUri(queued.first, queued.second)
                        }
                    }
                }

                when {
                    isLocked -> BiometricLockScreen(
                        errorMessage = lockError,
                        onUnlockClick = { lockController.requestUnlock() },
                    )
                    onboardingDone == false -> OnboardingScreen(
                        viewModel = onboardingVm,
                        onFinished = { onboardingDone = true },
                    )
                    onboardingDone == true -> MoneyAppScaffold(
                        todayVm = todayVm,
                        budgetVm = budgetVm,
                        receiptsVm = receiptsVm,
                        radarVm = radarVm,
                        analyticsVm = analyticsVm,
                        moreVm = moreVm,
                        captureVm = captureVm,
                        exportDir = filesDir,
                        onRequestCameraCapture = { launchCameraCapture() },
                        onRequestFilePicker = {
                            filePickerLauncher.launch(
                                arrayOf(
                                    "application/pdf",
                                    "application/json",
                                    "text/html",
                                    "text/csv",
                                    "image/*",
                                ),
                            )
                        },
                        onRequestPhotoForTransaction = { onSaved ->
                            pendingTxPhotoCallback = onSaved
                            txPhotoPickerLauncher.launch("image/*")
                        },
                        onRequestRestoreBackup = {
                            restoreBackupLauncher.launch(arrayOf("*/*"))
                        },
                        onBiometricToggleChanged = { enabled -> applyFlagSecure(enabled) },
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleIncomingIntent(intent)
    }

    private fun handleIncomingIntent(intent: Intent?) {
        if (intent == null) return
        when (intent.action) {
            Intent.ACTION_SEND -> {
                val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableExtra(Intent.EXTRA_STREAM)
                }
                val mime = intent.type ?: "application/pdf"
                if (uri != null) {
                    if (lockController.isLocked.value) {
                        lockController.enqueueSharedUri(uri.toString(), mime)
                    } else {
                        lifecycleScope.launch { captureVm.handleSharedUri(uri.toString(), mime) }
                    }
                }
            }
            Intent.ACTION_SEND_MULTIPLE -> {
                val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                    intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
                } else {
                    @Suppress("DEPRECATION")
                    intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
                }
                lifecycleScope.launch {
                    captureVm.handleMultipleSharedUris(uris.map { it.toString() })
                }
            }
        }
    }

    private fun launchCameraCapture() {
        val file = File(cacheDir, "receipt_${System.currentTimeMillis()}.jpg")
        val uri = FileProvider.getUriForFile(this, "$packageName.fileprovider", file)
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    private fun applyFlagSecure(enabled: Boolean) {
        if (enabled) {
            window.setFlags(WindowManager.LayoutParams.FLAG_SECURE, WindowManager.LayoutParams.FLAG_SECURE)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
        }
    }

    private fun isDeviceSecurityEnrolled(): Boolean {
        val bm = BiometricManager.from(this)
        val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
            BiometricManager.Authenticators.BIOMETRIC_WEAK or
            BiometricManager.Authenticators.DEVICE_CREDENTIAL
        return bm.canAuthenticate(authenticators) == BiometricManager.BIOMETRIC_SUCCESS
    }

    private fun showBiometricPrompt(onSuccess: () -> Unit, onFailure: (String) -> Unit) {
        val executor = ContextCompat.getMainExecutor(this)
        val prompt = BiometricPrompt(
            this,
            executor,
            object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    onSuccess()
                }

                override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                    onFailure(errString.toString())
                }

                override fun onAuthenticationFailed() {
                    onFailure("Неуспешно удостоверяване.")
                }
            },
        )
        val info = BiometricPrompt.PromptInfo.Builder()
            .setTitle("Отключи General Savings")
            .setAllowedAuthenticators(
                BiometricManager.Authenticators.BIOMETRIC_STRONG or
                    BiometricManager.Authenticators.BIOMETRIC_WEAK or
                    BiometricManager.Authenticators.DEVICE_CREDENTIAL,
            )
            .build()
        prompt.authenticate(info)
    }
}
