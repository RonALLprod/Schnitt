package app.absentmotion.ui.home

/**
 * Uninstalls Schnitt through the uninstaller Windows registered for it. The
 * helper waits for this process to exit, then runs the registered command, so
 * the app's own files are no longer in use.
 */
internal object DeskUninstall {
    fun supported(): Boolean = app.absentmotion.desk.DeskOs.windows

    fun start(pid: Long, onQuit: () -> Unit): Boolean {
        if (!supported()) return false
        return runCatching {
            ProcessBuilder(windowsCommand(uninstallScript(pid))).start()
            onQuit()
            true
        }.getOrDefault(false)
    }

    internal fun uninstallScript(pid: Long): String = """${'$'}ErrorActionPreference = 'SilentlyContinue'
${'$'}pidToWait = $pid
while (Get-Process -Id ${'$'}pidToWait) { Start-Sleep -Milliseconds 200 }
${'$'}keys = 'HKCU:\Software\Microsoft\Windows\CurrentVersion\Uninstall', 'HKLM:\Software\Microsoft\Windows\CurrentVersion\Uninstall', 'HKLM:\Software\WOW6432Node\Microsoft\Windows\CurrentVersion\Uninstall'
${'$'}entry = Get-ChildItem ${'$'}keys | Get-ItemProperty | Where-Object { ${'$'}_.DisplayName -eq 'Schnitt' } | Select-Object -First 1
if (-not ${'$'}entry) { exit }
${'$'}command = [string]${'$'}entry.UninstallString
if (${'$'}command -match '(?i)msiexec') {
    ${'$'}arguments = (${'$'}command -replace '(?i)^.*?msiexec(\.exe)?', '').Trim()
    Start-Process msiexec.exe -ArgumentList "${'$'}arguments /passive /norestart" -Wait
} elseif (${'$'}command) {
    Start-Process cmd.exe -ArgumentList '/c', ${'$'}command -Wait
}
"""
}
