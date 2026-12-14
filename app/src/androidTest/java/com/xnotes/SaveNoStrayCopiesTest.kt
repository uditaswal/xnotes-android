package com.xnotes

import org.junit.Ignore
import org.junit.Test

/**
 * T1 device check (also steps 2 of docs/testing/smoke-checklist.md): create a typed note, type, let
 * autosave run three times, send the app to the background and bring it back. There must be no
 * "changed" snackbar and exactly one new file in the notes folder.
 *
 * Driven by the smoke run through tools/adb-guard.sh until a Compose test rule for the activity is
 * wired up; kept here so the expected behaviour is written down next to the other device tests.
 */
class SaveNoStrayCopiesTest {
    @Ignore("Scripted through adb-guard.sh in the phone smoke run")
    @Test fun typedNoteSavesWithoutForking() = Unit
}
