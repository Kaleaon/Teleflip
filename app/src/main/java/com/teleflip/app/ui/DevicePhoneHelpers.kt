package com.teleflip.app.ui

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.telephony.SubscriptionManager
import android.telephony.TelephonyManager
import androidx.annotation.RequiresApi
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import com.teleflip.app.telegram.PhoneNumberFormat

/**
 * Device telephony lookups for login prefill: SIM/network
 * country ISO, PhoneFormat default country, and the device's
 * own phone number across API levels (33+ SubscriptionManager
 * getPhoneNumber, 30-32 subscription/line1 number, legacy
 * line1/subscription number), gated on READ_PHONE_STATE /
 * READ_PHONE_NUMBERS. Extracted verbatim from `MainActivity`
 * (CODE-01 slice 33); formatting goes through
 * [PhoneNumberFormat.cleanAndFormat], the same helper
 * `MainActivity.cleanAndFormatPhoneNumber` delegates to.
 */
class DevicePhoneHelpers(
    private val activity: AppCompatActivity,
) {
    fun getSimCountryIso(): String? {
        return try {
            val tm = activity.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            tm?.simCountryIso?.takeIf { it.isNotBlank() }
                ?: tm?.networkCountryIso?.takeIf { it.isNotBlank() }
        } catch (ignored: Throwable) {
            null
        }
    }

    fun getPhoneFormatDefaultCountry(): String? {
        return try {
            org.telegram.PhoneFormat.PhoneFormat.getInstance().defaultCountry?.takeIf { it.isNotBlank() }
        } catch (ignored: Throwable) {
            null
        }
    }

    private fun hasTelephonyPermission(): Boolean {
        val hasPhoneState = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_PHONE_STATE) == PackageManager.PERMISSION_GRANTED
        val hasPhoneNumbers = ContextCompat.checkSelfPermission(activity, Manifest.permission.READ_PHONE_NUMBERS) == PackageManager.PERMISSION_GRANTED
        return hasPhoneState || hasPhoneNumbers
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun getDevicePhoneNumberApi33(): String? {
        try {
            val sm = activity.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            if (sm != null) {
                try {
                    @Suppress("MissingPermission")
                    val activeList = sm.activeSubscriptionInfoList
                    if (!activeList.isNullOrEmpty()) {
                        for (sub in activeList) {
                            try {
                                @Suppress("MissingPermission", "NewApi", "InlinedApi")
                                val raw = sm.getPhoneNumber(sub.subscriptionId)
                                val formatted = PhoneNumberFormat.cleanAndFormat(raw)
                                if (formatted != null) return formatted
                            } catch (e: SecurityException) {
                                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ sub SecurityException: ${e.message}")
                            } catch (e: Throwable) {
                                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ sub getPhoneNumber failed: ${e.message}")
                            }
                        }
                    }
                } catch (e: SecurityException) {
                    org.telegram.messenger.FileLog.e(
                        "getDevicePhoneNumber API 33+ activeSubscriptionInfoList SecurityException: ${e.message}",
                    )
                } catch (e: Throwable) {
                    org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ activeSubscriptionInfoList failed: ${e.message}")
                }

                // Fallback to DEFAULT_SUBSCRIPTION_ID on API 33+
                try {
                    @Suppress("MissingPermission", "NewApi", "InlinedApi")
                    val raw = sm.getPhoneNumber(SubscriptionManager.DEFAULT_SUBSCRIPTION_ID)
                    val formatted = PhoneNumberFormat.cleanAndFormat(raw)
                    if (formatted != null) return formatted
                } catch (e: SecurityException) {
                    org.telegram.messenger.FileLog.e(
                        "getDevicePhoneNumber API 33+ DEFAULT_SUBSCRIPTION_ID SecurityException: ${e.message}",
                    )
                } catch (e: Throwable) {
                    org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ DEFAULT_SUBSCRIPTION_ID failed: ${e.message}")
                }
            }
        } catch (e: SecurityException) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ SubscriptionManager SecurityException: ${e.message}")
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 33+ failed: ${e.message}")
        }
        return null
    }

    @android.annotation.SuppressLint("NewApi", "InlinedApi")
    fun getDevicePhoneNumber(): String? {
        if (!hasTelephonyPermission()) {
            return null
        }

        // Branch 1: API Level 33 and newer (Android 13+ / TIRAMISU+)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            return getDevicePhoneNumberApi33()
        }

        // Branch 2: API Level 30 to 32 (Android 11 to Android 12L / R..S_V2)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            try {
                val sm = activity.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
                if (sm != null) {
                    @Suppress("MissingPermission", "DEPRECATION")
                    val activeList = sm.activeSubscriptionInfoList
                    if (!activeList.isNullOrEmpty()) {
                        for (sub in activeList) {
                            @Suppress("DEPRECATION")
                            val raw = sub.number
                            val formatted = PhoneNumberFormat.cleanAndFormat(raw)
                            if (formatted != null) return formatted
                        }
                    }
                }
            } catch (e: SecurityException) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 SubscriptionManager SecurityException: ${e.message}")
            } catch (e: Throwable) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 SubscriptionManager failed: ${e.message}")
            }

            // Fallback to TelephonyManager for API 30-32
            try {
                val tm = activity.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
                if (tm != null) {
                    @Suppress("MissingPermission", "DEPRECATION")
                    val raw = tm.line1Number
                    val formatted = PhoneNumberFormat.cleanAndFormat(raw)
                    if (formatted != null) return formatted
                }
            } catch (e: SecurityException) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 TelephonyManager SecurityException: ${e.message}")
            } catch (e: Throwable) {
                org.telegram.messenger.FileLog.e("getDevicePhoneNumber API 30-32 TelephonyManager failed: ${e.message}")
            }

            return null
        }

        // Branch 3: API Level below 30 (Legacy API levels < 30)
        try {
            val tm = activity.getSystemService(Context.TELEPHONY_SERVICE) as? TelephonyManager
            if (tm != null) {
                @Suppress("MissingPermission", "DEPRECATION")
                val raw = tm.line1Number
                val formatted = PhoneNumberFormat.cleanAndFormat(raw)
                if (formatted != null) return formatted
            }
        } catch (e: SecurityException) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy TelephonyManager SecurityException: ${e.message}")
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy TelephonyManager failed: ${e.message}")
        }

        try {
            val sm = activity.getSystemService(Context.TELEPHONY_SUBSCRIPTION_SERVICE) as? SubscriptionManager
            if (sm != null) {
                @Suppress("MissingPermission", "DEPRECATION")
                val activeList = sm.activeSubscriptionInfoList
                if (!activeList.isNullOrEmpty()) {
                    for (sub in activeList) {
                        @Suppress("DEPRECATION")
                        val raw = sub.number
                        val formatted = PhoneNumberFormat.cleanAndFormat(raw)
                        if (formatted != null) return formatted
                    }
                }
            }
        } catch (e: SecurityException) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy SubscriptionManager SecurityException: ${e.message}")
        } catch (e: Throwable) {
            org.telegram.messenger.FileLog.e("getDevicePhoneNumber legacy SubscriptionManager failed: ${e.message}")
        }

        return null
    }
}
