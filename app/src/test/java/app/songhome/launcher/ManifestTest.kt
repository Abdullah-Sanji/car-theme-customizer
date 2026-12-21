package app.songhome.launcher

import android.app.Application
import android.content.ComponentName
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [29])
class ManifestTest {
    private val app = ApplicationProvider.getApplicationContext<Application>()
    private val pm = app.packageManager

    private fun ours(intent: Intent) =
        pm.queryIntentActivities(intent, 0).filter { it.activityInfo.packageName == app.packageName }

    @Test fun homeAliasResolvesForHome() {
        val homes = ours(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertEquals(1, homes.size)
        val info = homes.single().activityInfo
        assertEquals("app.songhome.launcher.HomeAlias", info.name)
        assertEquals("app.songhome.launcher.HomeActivity", info.targetActivity)
    }

    private fun launcherNames() = ours(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))
        .map { it.activityInfo.name }.toSet()

    @Test fun launcherEntryIsOnlyEntryActivity() {
        assertEquals(setOf("app.songhome.launcher.EntryActivity"), launcherNames())
        val info = pm.getActivityInfo(ComponentName(app, EntryActivity::class.java), 0)
        assertEquals("Song Home", info.loadLabel(pm).toString())
    }

    @Test fun homeAliasKeepsHomeFilterOnly() {
        homeAliasResolvesForHome()
        assertFalse("app.songhome.launcher.HomeAlias" in launcherNames())
    }

    @Test fun settingsRunsInItsOwnTask() {
        val info = pm.getActivityInfo(ComponentName(app, SettingsActivity::class.java), 0)
        assertEquals("app.songhome.launcher.settings", info.taskAffinity)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
        assertEquals("Song Home Settings", info.loadLabel(pm).toString())
    }

    @Test fun entryActivityNeverJoinsATask() {
        val info = pm.getActivityInfo(ComponentName(app, EntryActivity::class.java), 0)
        assertTrue(info.taskAffinity.isNullOrEmpty())
        assertTrue(info.flags and ActivityInfo.FLAG_NO_HISTORY != 0)
        assertTrue(info.flags and ActivityInfo.FLAG_EXCLUDE_FROM_RECENTS != 0)
        assertTrue(info.exported)
    }

    @Test fun appAndEntryUseTheLauncherIcon() {
        assertEquals(R.mipmap.ic_launcher, app.applicationInfo.icon)
        assertEquals(R.mipmap.ic_launcher, pm.getActivityInfo(ComponentName(app, EntryActivity::class.java), 0).iconResource)
    }

    @Test fun launcherIconInflates() {
        assertTrue(app.getDrawable(R.mipmap.ic_launcher) is android.graphics.drawable.AdaptiveIconDrawable)
        assertTrue(app.getDrawable(R.mipmap.ic_launcher_round) is android.graphics.drawable.AdaptiveIconDrawable)
        assertNotNull(app.getDrawable(R.drawable.ic_launcher_legacy_bg))
    }

    @Test fun settingsActivityIsLabelledSongHomeSettings() {
        val info = pm.getActivityInfo(ComponentName(app, SettingsActivity::class.java), 0)
        assertEquals("Song Home Settings", info.loadLabel(pm).toString())
    }

    @Test fun supportsRtlIsOn() {
        assertTrue(app.applicationInfo.flags and android.content.pm.ApplicationInfo.FLAG_SUPPORTS_RTL != 0)
    }

    @Test fun homeActivityHasNoHomeFilterOfItsOwnAndIsSingleTask() {
        val info = pm.getActivityInfo(ComponentName(app, HomeActivity::class.java), 0)
        assertEquals(ActivityInfo.LAUNCH_SINGLE_TASK, info.launchMode)
        // Android always adds mcc|mnc; what matters is that rotation is not handled by the activity.
        val rotation = ActivityInfo.CONFIG_ORIENTATION or ActivityInfo.CONFIG_SCREEN_SIZE or
            ActivityInfo.CONFIG_SMALLEST_SCREEN_SIZE or ActivityInfo.CONFIG_SCREEN_LAYOUT
        assertEquals("rotation must recreate the activity", 0, info.configChanges and rotation)
        val homes = ours(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        assertTrue(homes.none { it.activityInfo.name == "app.songhome.launcher.HomeActivity" })
    }

    @Test fun guardServiceRunsInGuardProcessAndIsNotExported() {
        val info = pm.getServiceInfo(ComponentName(app, "app.songhome.launcher.safety.GuardService"), 0)
        assertEquals("app.songhome.launcher:guard", info.processName)
        assertFalse(info.exported)
    }

    /**
     * Allowlist: Task 6 adds READ_EXTERNAL_STORAGE, the notification listener adds nothing here. The accessibility
     * service's android:permission (BIND_ACCESSIBILITY_SERVICE) is a protection the binder caller must hold, not a uses-permission.
     */
    @Test fun requestedPermissionsAreExactlyTheAllowlist() {
        val allowed = setOf("android.permission.READ_EXTERNAL_STORAGE")
        val perms = pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PERMISSIONS)
            .requestedPermissions?.toSet() ?: emptySet()
        assertEquals(allowed, perms)
    }

    /** androidx.startup's InitializationProvider (ProfileInstaller only) is removed: no provider runs in any process. */
    @Test fun noContentProvidersAreDeclared() {
        val providers = pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_PROVIDERS).providers
        assertTrue("providers: ${providers?.map { it.name }}", providers.isNullOrEmpty())
    }

    @Test fun usbRescueReceiverDeclaredInGuardProcessForMediaMounted() {
        val cn = ComponentName(app, "app.songhome.launcher.safety.UsbRescueReceiver")
        val info = pm.getReceiverInfo(cn, 0)
        assertEquals("app.songhome.launcher:guard", info.processName)
        assertTrue(info.exported)
        val intent = Intent(Intent.ACTION_MEDIA_MOUNTED, android.net.Uri.parse("file:///storage/ABCD-1234"))
        val hits = pm.queryBroadcastReceivers(intent, 0).filter { it.activityInfo.packageName == app.packageName }
        assertEquals(listOf("app.songhome.launcher.safety.UsbRescueReceiver"), hits.map { it.activityInfo.name })
        val noScheme = pm.queryBroadcastReceivers(Intent(Intent.ACTION_MEDIA_MOUNTED), 0)
            .filter { it.activityInfo.packageName == app.packageName }
        assertTrue("file scheme must be required", noScheme.isEmpty())
    }

    @Test fun mediaListenerIsBindableOnlyByTheSystem() {
        val cn = ComponentName(app, "app.songhome.launcher.media.MediaListenerService")
        val info = pm.getServiceInfo(cn, 0)
        assertTrue(info.exported)
        assertEquals("android.permission.BIND_NOTIFICATION_LISTENER_SERVICE", info.permission)
        assertEquals("app.songhome.launcher", info.processName)
        val hits = pm.queryIntentServices(Intent("android.service.notification.NotificationListenerService"), 0)
            .filter { it.serviceInfo.packageName == app.packageName }
        assertEquals(listOf(cn.className), hits.map { it.serviceInfo.name })
    }

    @Test fun appDrawerIsInternal() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.ui.AppDrawerActivity"), 0)
        assertFalse(info.exported)
    }

    @Test fun placesEditorIsNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.places.PlacesEditActivity"), 0)
        assertFalse(info.exported)
        assertEquals("Destinations", info.loadLabel(pm).toString())
    }

    @Test fun widgetPickerIsNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.widgets.WidgetPickerActivity"), 0)
        assertFalse(info.exported)
        assertEquals("Choose a widget", info.loadLabel(pm).toString())
    }

    @Test fun appPickerIsNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.ui.AppPickerActivity"), 0)
        assertFalse(info.exported)
    }

    /** M7: the only exported receiver is the USB rescue one (ProfileInstallReceiver is removed). */
    @Test fun onlyExportedReceiverIsUsbRescue() {
        val receivers = pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_RECEIVERS)
            .receivers.orEmpty()
        assertTrue(receivers.none { it.name.contains("ProfileInstall") })
        assertEquals(
            listOf("app.songhome.launcher.safety.UsbRescueReceiver"),
            receivers.filter { it.exported }.map { it.name }
        )
    }

    /** Exported services: only the two the system binds (notification listener, accessibility), each protected. */
    @Test fun onlyExportedServicesAreSystemBound() {
        val services = pm.getPackageInfo(app.packageName, android.content.pm.PackageManager.GET_SERVICES)
            .services.orEmpty()
        val exported = services.filter { it.exported }.associate { it.name to it.permission }
        assertEquals(
            mapOf(
                "app.songhome.launcher.media.MediaListenerService" to "android.permission.BIND_NOTIFICATION_LISTENER_SERVICE",
                "app.songhome.launcher.home.HomeButtonService" to "android.permission.BIND_ACCESSIBILITY_SERVICE",
            ),
            exported,
        )
    }

    @Test fun homeButtonServiceBindableOnlyByTheSystem() {
        val cn = ComponentName(app, "app.songhome.launcher.home.HomeButtonService")
        val info = pm.getServiceInfo(cn, PackageManager.GET_META_DATA)
        assertEquals("android.permission.BIND_ACCESSIBILITY_SERVICE", info.permission)
        assertEquals("app.songhome.launcher", info.processName)
        assertTrue(info.exported)
        val found = pm.queryIntentServices(Intent("android.accessibilityservice.AccessibilityService").setPackage(app.packageName), 0)
        assertEquals(listOf("app.songhome.launcher.home.HomeButtonService"), found.map { it.serviceInfo.name })
        assertEquals(R.xml.home_button_service, info.metaData.getInt("android.accessibilityservice"))
    }

    @Test fun accessibilityConfigIsMinimal() {
        val ns = "http://schemas.android.com/apk/res/android"
        val p = app.resources.getXml(R.xml.home_button_service)
        while (p.eventType != org.xmlpull.v1.XmlPullParser.START_TAG) p.next()
        assertEquals("accessibility-service", p.name)
        val attrs = (0 until p.attributeCount).associate { p.getAttributeName(it) to p.getAttributeValue(it) }
        assertEquals(
            android.view.accessibility.AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED,
            p.getAttributeUnsignedIntValue(ns, "accessibilityEventTypes", 0),
        )
        for (a in listOf("canRetrieveWindowContent", "canRequestFilterKeyEvents", "canPerformGestures", "canRequestTouchExplorationMode")) {
            assertFalse(a, p.getAttributeBooleanValue(ns, a, true))
        }
        assertEquals(android.accessibilityservice.AccessibilityServiceInfo.DEFAULT, p.getAttributeUnsignedIntValue(ns, "accessibilityFlags", -1))
        assertFalse(attrs.containsKey("packageNames"))
        assertFalse(attrs.containsKey("settingsActivity"))
    }

    @Test fun styleActivityIsNotExportedAndInSettingsTask() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.StyleActivity"), 0)
        assertFalse(info.exported)
        assertEquals("app.songhome.launcher.settings", info.taskAffinity)
        assertEquals("Style", info.loadLabel(pm).toString())
    }

    @Test fun cardStyleIsNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.ui.CardStyleActivity"), 0)
        assertFalse(info.exported)
        assertEquals("Card style", info.loadLabel(pm).toString())
    }

    @Test fun homeOptionsActivityNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.settings.HomeOptionsActivity"), 0)
        assertFalse(info.exported)
        assertEquals("app.songhome.launcher.settings", info.taskAffinity)
    }

    @Test fun newEditorsNotExported() {
        val note = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.note.NoteEditActivity"), 0)
        assertFalse(note.exported)
        assertEquals("Sticky note", note.loadLabel(pm).toString())
        val personal = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.settings.PersonalActivity"), 0)
        assertFalse(personal.exported)
        assertEquals("app.songhome.launcher.settings", personal.taskAffinity)
        assertEquals("Personal", personal.loadLabel(pm).toString())
        val xml = java.io.File("src/main/AndroidManifest.xml").readText()
        for (n in listOf(".note.NoteEditActivity", ".settings.PersonalActivity")) {
            val block = Regex("<activity[^>]*android:name=\"" + Regex.escape(n) + "\"[^>]*/>").find(xml)!!.value
            assertTrue(n, block.contains("@style/Theme.SongHome.Drawer"))
            assertFalse(n, block.contains("intent-filter"))
        }
    }

    @Test fun contactsEditorNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.people.ContactsEditActivity"), 0)
        assertFalse(info.exported)
        assertEquals("Favourite people", info.loadLabel(pm).toString())
        val xml = java.io.File("src/main/AndroidManifest.xml").readText()
        val block = Regex("<activity[^>]*android:name=\"\\.people\\.ContactsEditActivity\"[^>]*/>").find(xml)!!.value
        assertTrue(block.contains("@style/Theme.SongHome.Drawer"))
        assertFalse(block.contains("intent-filter"))
        assertFalse(xml.contains("READ_CONTACTS"))
        assertFalse(xml.contains("CALL_PHONE"))
    }

    @Test fun photoFrameEditorNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.photos.PhotoFrameEditActivity"), 0)
        assertFalse(info.exported)
        assertEquals("Photo frame", info.loadLabel(pm).toString())
        val xml = java.io.File("src/main/AndroidManifest.xml").readText()
        val block = Regex("<activity[^>]*android:name=\"\\.photos\\.PhotoFrameEditActivity\"[^>]*/>").find(xml)!!.value
        assertTrue(block.contains("@style/Theme.SongHome.Drawer"))
        assertFalse(block.contains("intent-filter"))
    }

    @Test fun pinResetAliasDisabledNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.PinReset"), PackageManager.MATCH_DISABLED_COMPONENTS)
        assertFalse(info.enabled)
        assertFalse(info.exported)
        assertEquals("app.songhome.launcher.SettingsActivity", info.targetActivity)
        val xml = java.io.File("src/main/AndroidManifest.xml").readText()
        val block = Regex("<activity-alias[^>]*PinReset[^>]*?(/>|>.*?</activity-alias>)", RegexOption.DOT_MATCHES_ALL).find(xml)!!.value
        assertFalse(block.contains("intent-filter"))
    }

    @Test fun shareActivityNotExported() {
        val info = pm.getActivityInfo(ComponentName(app, "app.songhome.launcher.share.ShareActivity"), 0)
        assertFalse(info.exported)
        assertEquals("app.songhome.launcher.settings", info.taskAffinity)
        assertEquals("Themes and backup", info.loadLabel(pm).toString())
        assertTrue(ours(Intent(Intent.ACTION_MAIN)).none { it.activityInfo.name.endsWith("ShareActivity") })
    }
}
