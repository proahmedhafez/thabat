package com.ahmed.yawmiyati

import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings

fun canExact(c: Context): Boolean {
    if (Build.VERSION.SDK_INT < 31) return true
    return (c.getSystemService(Context.ALARM_SERVICE) as AlarmManager).canScheduleExactAlarms()
}
fun setAlarm(c: Context, am: AlarmManager, t: Long, pi: PendingIntent) {
    try {
        if (canExact(c)) am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi) else am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi)
    } catch (e: SecurityException) { am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, t, pi) }
}
fun notifGranted(c: Context): Boolean =
    (Build.VERSION.SDK_INT < 33 || c.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == android.content.pm.PackageManager.PERMISSION_GRANTED) &&
        (c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager).areNotificationsEnabled()
fun ignoringBattery(c: Context): Boolean = (c.getSystemService(Context.POWER_SERVICE) as android.os.PowerManager).isIgnoringBatteryOptimizations(c.packageName)
fun ensureChannels(c: Context) {
    val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
    nm.createNotificationChannel(NotificationChannel("rem_snd", "Reminders", NotificationManager.IMPORTANCE_HIGH))
    nm.createNotificationChannel(NotificationChannel("rem_mute", "Reminders (silent)", NotificationManager.IMPORTANCE_LOW).apply { setSound(null, null) })
    nm.createNotificationChannel(NotificationChannel("remind", "Daily writing reminder", NotificationManager.IMPORTANCE_HIGH))
    nm.createNotificationChannel(NotificationChannel("thabat", "Thabat", NotificationManager.IMPORTANCE_HIGH))
}
fun scheduleEverything(c: Context) {
    ensureChannels(c)
    try { scheduleReminder(c) } catch (e: Throwable) {}
    try { scheduleAllRems(c) } catch (e: Throwable) {}
    try { scheduleMilestones(c) } catch (e: Throwable) {}
}
fun openAppNotifSettings(c: Context) = c.startActivity(Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
fun openExactSettings(c: Context) { if (Build.VERSION.SDK_INT >= 31) c.startActivity(Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
fun openBatterySettings(c: Context) {
    try { c.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + c.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
    catch (e: Throwable) { c.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
}
