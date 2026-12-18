package app.absentmotion.pc

import app.absentmotion.ui.home.DeskUninstall
import org.junit.Assert.assertTrue
import org.junit.Test

class DeskUninstallTest {
    @Test fun theHelperWaitsForThisProcessAndRunsTheRegisteredUninstaller() {
        val script = DeskUninstall.uninstallScript(4242)
        assertTrue(script.contains("pidToWait = 4242"))
        assertTrue(script.contains("while (Get-Process -Id \$pidToWait)"))
        assertTrue(script.contains("DisplayName -eq 'Schnitt'"))
        assertTrue(script.contains("UninstallString"))
        assertTrue(script.contains("msiexec.exe"))
    }
}
