package com.prithon.dpc.ui

import android.annotation.SuppressLint
import android.app.admin.DevicePolicyManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.activity.compose.setContent
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Call
import androidx.compose.material.icons.rounded.Emergency
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Payment
import androidx.compose.material.icons.rounded.Phone
import androidx.compose.material.icons.rounded.QrCode
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.SupportAgent
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.prithon.dpc.R
import com.prithon.dpc.manager.DeviceLockManager
import com.prithon.dpc.manager.DeviceStateManager
import com.prithon.dpc.receivers.PrithonAdminReceiver
import com.prithon.dpc.services.MdmForegroundService
import com.prithon.dpc.ui.theme.PrithonDpcTheme
import com.prithon.dpc.ui.theme.PureWhite
import com.prithon.dpc.ui.theme.Red50
import com.prithon.dpc.ui.theme.Red600
import com.prithon.dpc.ui.theme.Red700
import com.prithon.dpc.ui.theme.Slate200
import com.prithon.dpc.ui.theme.Slate50
import com.prithon.dpc.ui.theme.Slate500
import com.prithon.dpc.ui.theme.Slate900
import com.prithon.dpc.util.QrCodeGenerator

/**
 * High-Security Strict Single-App Kiosk Lock Activity
 * Features a high-urgency Crimson Red alert theme with live UPI QR payment,
 * loan breakdown, retailer offline PIN recovery, and emergency 112 calling.
 */
class LockActivity : ComponentActivity() {

    private lateinit var lockManager: DeviceLockManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private var isUnlocked = false

    companion object {
        private const val TAG = "LockActivity"
        const val OFFLINE_MASTER_PIN = "774899"
    }

    private val remoteUnlockReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == MdmForegroundService.ACTION_REMOTE_UNLOCK) {
                Log.i(TAG, "Remote UNLOCK broadcast received from Control Plane. Unlocking device.")
                performUnlock()
            }
        }
    }

    private val systemDialogsReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action == Intent.ACTION_CLOSE_SYSTEM_DIALOGS) {
                val reason = intent.getStringExtra("reason")
                Log.w(TAG, "ACTION_CLOSE_SYSTEM_DIALOGS intercepted (reason=$reason). Re-asserting lock focus...")
                if (!isUnlocked && isLockedState()) {
                    mainHandler.postDelayed({
                        if (!isUnlocked && isLockedState()) {
                            dismissSystemDialogs()
                            collapseStatusBar()
                            val reassert = Intent(this@LockActivity, LockActivity::class.java).apply {
                                addFlags(
                                    Intent.FLAG_ACTIVITY_NEW_TASK or
                                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                        Intent.FLAG_ACTIVITY_SINGLE_TOP
                                )
                            }
                            startActivity(reassert)
                        }
                    }, 50)
                }
            }
        }
    }

    private fun isLockedState(): Boolean {
        val prefs = getSharedPreferences("prithon_customer_prefs", Context.MODE_PRIVATE)
        return prefs.getString("device_status", "NORMAL") == "LOCKED" || DeviceLockManager.isKioskLocked
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        lockManager = DeviceLockManager(this)

        if (!isLockedState()) {
            finishAndRemoveTask()
            return
        }

        window.addFlags(
            WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or
                WindowManager.LayoutParams.FLAG_DISMISS_KEYGUARD or
                WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON or
                WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON
        )

        onBackPressedDispatcher.addCallback(
            this,
            object : OnBackPressedCallback(true) {
                override fun handleOnBackPressed() {
                    Log.w(TAG, "Back button pressed while device is locked. Action suppressed.")
                }
            }
        )

        hideSystemBars()
        enforceDeviceOwnerLockTask()

        val prefs = getSharedPreferences("prithon_customer_prefs", Context.MODE_PRIVATE)
        val customerName = prefs.getString("customer_name", "") ?: ""
        val customerPhone = prefs.getString("customer_phone", "") ?: ""
        val loanId = prefs.getString("loan_id", "") ?: ""
        val emiAmount = prefs.getString("emi_amount", "") ?: ""
        val tenantCode = prefs.getString("tenant_code", "") ?: ""
        val supportPhone = prefs.getString("support_phone", "1800123456") ?: "1800123456"

        setContent {
            PrithonDpcTheme(darkStatusBar = true) {
                RedLockScreenContent(
                    customerName = customerName,
                    customerPhone = customerPhone,
                    loanId = loanId,
                    emiAmount = emiAmount,
                    tenantCode = tenantCode,
                    supportPhone = supportPhone,
                    onAttemptUnlock = { pin ->
                        if (pin.trim() == OFFLINE_MASTER_PIN) {
                            Toast.makeText(this, "Master PIN Accepted. Unlocking...", Toast.LENGTH_SHORT).show()
                            val intent = Intent(MdmForegroundService.ACTION_PIN_UNLOCKED).apply {
                                setPackage(packageName)
                            }
                            sendBroadcast(intent)
                            performUnlock()
                            true
                        } else {
                            false
                        }
                    },
                    onEmergencyCall = {
                        val emergencyIntent = Intent(Intent.ACTION_DIAL, Uri.parse("tel:112")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(emergencyIntent)
                    },
                    onSupportCall = {
                        val telUri = if (supportPhone.isNotBlank()) "tel:$supportPhone" else "tel:1800123456"
                        val supportIntent = Intent(Intent.ACTION_DIAL, Uri.parse(telUri)).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        startActivity(supportIntent)
                    }
                )
            }
        }
    }

    private fun enforceDeviceOwnerLockTask() {
        if (lockManager.isDeviceOwner()) {
            try {
                val dpm = getSystemService(Context.DEVICE_POLICY_SERVICE) as DevicePolicyManager
                val admin = PrithonAdminReceiver.getComponentName(this)
                dpm.setLockTaskPackages(admin, arrayOf(packageName))
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    dpm.setLockTaskFeatures(admin, DevicePolicyManager.LOCK_TASK_FEATURE_NONE)
                }
                dpm.setStatusBarDisabled(admin, true)
                dpm.addUserRestriction(admin, android.os.UserManager.DISALLOW_SAFE_BOOT)
                dpm.addUserRestriction(admin, android.os.UserManager.DISALLOW_FACTORY_RESET)
                startLockTask()
                Log.i(TAG, "Device Owner LockTask active with LOCK_TASK_FEATURE_NONE.")
            } catch (e: Exception) {
                Log.w(TAG, "Could not start lock task: ${e.message}")
            }
        }
    }

    private fun dismissSystemDialogs() {
        try {
            @Suppress("DEPRECATION")
            sendBroadcast(Intent(Intent.ACTION_CLOSE_SYSTEM_DIALOGS))
        } catch (_: Exception) {
        }
    }

    @SuppressLint("WrongConstant")
    private fun collapseStatusBar() {
        try {
            val statusBarService = getSystemService("statusbar")
            val statusBarManager = Class.forName("android.app.StatusBarManager")
            val collapse = statusBarManager.getMethod("collapsePanels")
            collapse.invoke(statusBarService)
        } catch (_: Exception) {
        }
    }

    private fun hideSystemBars() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                window.insetsController?.let { controller ->
                    controller.hide(
                        android.view.WindowInsets.Type.statusBars() or
                            android.view.WindowInsets.Type.navigationBars()
                    )
                    controller.systemBarsBehavior =
                        android.view.WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
                }
            } else {
                @Suppress("DEPRECATION")
                window.decorView.systemUiVisibility = (
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                        View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                        View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                        View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                        View.SYSTEM_UI_FLAG_FULLSCREEN
                    )
            }
        } catch (_: Exception) {
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (!isUnlocked && isLockedState()) {
            hideSystemBars()
            if (!hasFocus) {
                Log.w(TAG, "Window lost focus while locked! Intercepting power/status menu...")
                dismissSystemDialogs()
                collapseStatusBar()
                mainHandler.postDelayed({
                    if (!isUnlocked && isLockedState()) {
                        dismissSystemDialogs()
                        collapseStatusBar()
                        val intent = Intent(this, LockActivity::class.java).apply {
                            addFlags(
                                Intent.FLAG_ACTIVITY_NEW_TASK or
                                    Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                                    Intent.FLAG_ACTIVITY_SINGLE_TOP
                            )
                        }
                        startActivity(intent)
                    }
                }, 50)
            }
        }
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (!isUnlocked && isLockedState() && event.keyCode == KeyEvent.KEYCODE_POWER) {
            Log.w(TAG, "Hardware POWER button pressed in LockActivity! Dismissing dialogs!")
            dismissSystemDialogs()
            collapseStatusBar()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun performUnlock() {
        isUnlocked = true
        DeviceLockManager.isKioskLocked = false
        DeviceStateManager.setDeviceStatus(this, "NORMAL")
        try {
            stopLockTask()
        } catch (_: Exception) {
        }
        lockManager.unlockDevice(this)
        finishAndRemoveTask()
    }

    override fun onResume() {
        super.onResume()
        hideSystemBars()
        enforceDeviceOwnerLockTask()

        val unlockFilter = IntentFilter(MdmForegroundService.ACTION_REMOTE_UNLOCK)
        val dialogsFilter = IntentFilter(Intent.ACTION_CLOSE_SYSTEM_DIALOGS)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(remoteUnlockReceiver, unlockFilter, RECEIVER_NOT_EXPORTED)
            registerReceiver(systemDialogsReceiver, dialogsFilter, RECEIVER_NOT_EXPORTED)
        } else {
            registerReceiver(remoteUnlockReceiver, unlockFilter)
            registerReceiver(systemDialogsReceiver, dialogsFilter)
        }
    }

    override fun onPause() {
        super.onPause()
        try {
            unregisterReceiver(remoteUnlockReceiver)
            unregisterReceiver(systemDialogsReceiver)
        } catch (_: Exception) {
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (!isUnlocked && isLockedState()) {
            val intent = Intent(this, LockActivity::class.java).apply {
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT)
            }
            startActivity(intent)
        }
    }
}

/**
 * Red Lock Screen UI (Urgent FinTech Lock Theme)
 * Features an intense deep crimson and fiery red gradient, clear EMI payment QR,
 * financial account breakdown, offline unlock PIN input, and 112 emergency calling.
 */
@Composable
private fun RedLockScreenContent(
    customerName: String,
    customerPhone: String,
    loanId: String,
    emiAmount: String,
    tenantCode: String,
    supportPhone: String,
    onAttemptUnlock: (String) -> Boolean,
    onEmergencyCall: () -> Unit,
    onSupportCall: () -> Unit
) {
    var pinInput by remember { mutableStateOf("") }
    var pinError by remember { mutableStateOf<String?>(null) }
    var qrBitmap by remember { mutableStateOf<Bitmap?>(null) }

    // Generate UPI QR code for EMI settlement
    LaunchedEffect(loanId, emiAmount, tenantCode) {
        val upiAmount = emiAmount.filter { it.isDigit() || it == '.' }.ifBlank { "500" }
        val upiVpa = "paytmqr2810050501011@paytm"
        val upiPayload = "upi://pay?pa=$upiVpa&pn=Prithon%20Tech&am=$upiAmount&cu=INR&tn=EMI%20Loan%20$loanId"
        qrBitmap = QrCodeGenerator.generateQrBitmap(upiPayload, 480)
    }

    val deepCrimson = Color(0xFF7F1D1D)
    val vividRed = Color(0xFFDC2626)
    val darkCard = Color(0xFF1E1014)
    val cardBorder = Color(0xFF451A20)

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(
                        deepCrimson,
                        Color(0xFF991B1B),
                        Color(0xFF450A0A),
                        Color(0xFF1C0608)
                    )
                )
            )
            .verticalScroll(rememberScrollState())
    ) {
        // 1. High-Urgency Header Section
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 24.dp, vertical = 28.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                // Warning Emblem
                Surface(
                    color = Color.White.copy(alpha = 0.15f),
                    shape = CircleShape,
                    border = BorderStroke(2.dp, Color.White.copy(alpha = 0.35f))
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Lock,
                        contentDescription = "Device Locked",
                        tint = Color.White,
                        modifier = Modifier
                            .padding(14.dp)
                            .size(38.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.device_locked_title),
                    style = MaterialTheme.typography.headlineMedium.copy(
                        fontSize = 26.sp,
                        fontWeight = FontWeight.ExtraBold,
                        letterSpacing = 1.5.sp
                    ),
                    color = Color.White
                )

                Surface(
                    color = Color(0xFFB91C1C).copy(alpha = 0.85f),
                    shape = RoundedCornerShape(8.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.3f))
                ) {
                    Text(
                        text = "FINANCE EMI OVERDUE",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 12.sp,
                        letterSpacing = 1.sp,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                    )
                }

                Text(
                    text = stringResource(R.string.device_locked_desc),
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.White.copy(alpha = 0.92f),
                    textAlign = TextAlign.Center,
                    lineHeight = 20.sp,
                    modifier = Modifier.padding(horizontal = 8.dp)
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // 2. BharatQR UPI Payment Box
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(20.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCode,
                            contentDescription = null,
                            tint = vividRed,
                            modifier = Modifier.size(22.dp)
                        )
                        Text(
                            text = "SCAN & PAY TO AUTO-UNLOCK",
                            fontWeight = FontWeight.Bold,
                            fontSize = 14.sp,
                            color = Slate900,
                            letterSpacing = 0.5.sp
                        )
                    }

                    Box(
                        modifier = Modifier
                            .size(190.dp)
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.White)
                            .padding(4.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        qrBitmap?.let { bmp ->
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "EMI UPI BharatQR Code",
                                modifier = Modifier.fillMaxSize()
                            )
                        } ?: run {
                            Icon(
                                imageVector = Icons.Rounded.Payment,
                                contentDescription = null,
                                tint = Slate500,
                                modifier = Modifier.size(64.dp)
                            )
                        }
                    }

                    if (emiAmount.isNotBlank()) {
                        Surface(
                            color = Color(0xFFFEF2F2),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0xFFFCA5A5))
                        ) {
                            Text(
                                text = "Amount Due: ₹$emiAmount",
                                fontWeight = FontWeight.ExtraBold,
                                fontSize = 15.sp,
                                color = Color(0xFFB91C1C),
                                modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp)
                            )
                        }
                    }

                    Text(
                        text = "⚡ Payment hote hi phone 3 second me auto-unlock ho jayega",
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = Color(0xFF15803D),
                        textAlign = TextAlign.Center
                    )
                }
            }

            // 3. Customer & Loan Details Card
            if (customerName.isNotBlank() || loanId.isNotBlank() || emiAmount.isNotBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.96f)),
                    shape = RoundedCornerShape(18.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text(
                            text = "Account Information",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                        HorizontalDivider(color = Slate200)

                        if (customerName.isNotBlank()) {
                            RedLockInfoRow("Customer Name", customerName)
                        }
                        if (tenantCode.isNotBlank()) {
                            RedLockInfoRow("Retailer / Shop Code", tenantCode)
                        }
                        if (loanId.isNotBlank()) {
                            RedLockInfoRow("Finance Loan ID", loanId)
                        }
                        if (emiAmount.isNotBlank()) {
                            RedLockInfoRow("Monthly EMI", "₹$emiAmount")
                        }
                    }
                }
            }

            // 4. Retailer Offline PIN Unlock Box
            Card(
                colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = 0.96f)),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Rounded.Key, contentDescription = null, tint = vividRed)
                        Text(
                            text = "Offline Retailer Unlock PIN",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = Slate900
                        )
                    }

                    OutlinedTextField(
                        value = pinInput,
                        onValueChange = {
                            pinInput = it.filter { ch -> ch.isDigit() }.take(6)
                            pinError = null
                        },
                        label = { Text(stringResource(R.string.unlock_pin_hint)) },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                        isError = pinError != null,
                        supportingText = pinError?.let { { Text(it, color = vividRed) } },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = vividRed,
                            unfocusedBorderColor = Slate200
                        ),
                        modifier = Modifier.fillMaxWidth()
                    )

                    Button(
                        onClick = {
                            if (!onAttemptUnlock(pinInput)) {
                                pinError = "Galat PIN. Kripya apne shopkeeper se contact karein."
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = vividRed),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text(
                            text = stringResource(R.string.unlock_btn),
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            color = Color.White
                        )
                    }
                }
            }

            // 5. Emergency 112 & Helpline Action Buttons
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Button(
                    onClick = onEmergencyCall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color(0xFF450A0A),
                        contentColor = Color.White
                    ),
                    border = BorderStroke(1.dp, Color(0xFFDC2626)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Icon(Icons.Rounded.Emergency, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color(0xFFEF4444))
                    Spacer(Modifier.width(6.dp))
                    Text("112 SOS", fontWeight = FontWeight.Bold)
                }

                Button(
                    onClick = onSupportCall,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Color.White.copy(alpha = 0.15f),
                        contentColor = Color.White
                    ),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.35f)),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier
                        .weight(1f)
                        .height(50.dp)
                ) {
                    Icon(Icons.Rounded.SupportAgent, contentDescription = null, modifier = Modifier.size(20.dp), tint = Color.White)
                    Spacer(Modifier.width(6.dp))
                    Text("HELPLINE", fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun RedLockInfoRow(label: String, value: String) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween
    ) {
        Text(text = label, style = MaterialTheme.typography.bodyMedium, color = Slate500)
        Text(text = value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold, color = Slate900)
    }
}
