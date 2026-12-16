package com.xnotes.wiring

import org.junit.Assert.assertTrue
import org.junit.Test

/** Keeps PDF and read-aloud from asking the same notification permission twice in one run. */
class NotificationPromptCoalescingTest {
    @Test fun bothNotificationFlowsUseOneActivityRunGuard() {
        assertTrue(Reachability.mentions("EditorActivity.kt", "var notificationPermissionRequestedThisRun by androidx.compose.runtime.saveable.rememberSaveable"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "if (!missing || notificationPermissionRequestedThisRun)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "if (!com.xnotes.ui.ReadAloud.active || notificationPermissionRequestedThisRun)"))
        assertTrue(Reachability.mentions("EditorActivity.kt", "val pdfNotifications = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { editor.pdfNotificationsAsked() }"))
    }
}
