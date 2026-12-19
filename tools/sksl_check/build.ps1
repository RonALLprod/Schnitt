# Windows build of tools/sksl_check (mirrors tools/sksl_check/build.sh).
$ErrorActionPreference = 'Stop'
$Root = Resolve-Path (Join-Path $PSScriptRoot '..\..')
$Skia = Join-Path $Root 'third_party\skia'
$Out = Join-Path $Root 'build\sksl_check_win'
$Obj = Join-Path $Out 'obj'
New-Item -ItemType Directory -Force $Obj | Out-Null
$Clang = 'C:\Program Files\LLVM\bin\clang++.exe'

$Flags = @('-std=c++20', '-O1', '-w', '-fno-exceptions', '-fno-rtti', '-DSKSL_STANDALONE', '-DSK_DISABLE_TRACING',
    '-DSK_COMPILE_WITH_GN', '-DSK_RELEASE', "-I$Skia", "-I$Skia\include\config",
    "-I$Skia\third_party\externals\spirv-tools\include", "-I$Skia\third_party\externals\spirv-cross", '-DSPIRV_CROSS_EXCEPTIONS_TO_ASSERTIONS', '-D_USE_MATH_DEFINES')
# Reuse objects only while the flags are unchanged (same idea as build.sh's flags file).
$FlagsFile = Join-Path $Out 'flags'
$FlagsText = $Flags -join ' '
if (-not (Test-Path $FlagsFile) -or (Get-Content $FlagsFile -Raw) -ne $FlagsText) {
    Get-ChildItem $Obj -Filter *.o -ErrorAction SilentlyContinue | Remove-Item -Force
    Set-Content $FlagsFile $FlagsText -NoNewline
}

$Sksl = @()
foreach ($dir in 'src\sksl', 'src\sksl\analysis', 'src\sksl\ir', 'src\sksl\transform') {
    $Sksl += Get-ChildItem (Join-Path $Skia $dir) -Filter *.cpp | ForEach-Object {
        $_.FullName.Substring($Skia.Length + 1).Replace('\', '/')
    }
}
$Sksl += 'src/sksl/tracing/SkSLDebugTracePriv.cpp', 'src/sksl/tracing/SkSLTraceHook.cpp'
$Sksl = $Sksl | Where-Object { $_ -notmatch 'ModuleDataDefault|GraphiteModules|SkSLFileOutputStream' }
$Core = @(
    'src/core/SkArenaAlloc.cpp', 'src/core/SkBlockAllocator.cpp', 'src/core/SkChecksum.cpp', 'src/core/SkContainers.cpp',
    'src/core/SkCpu.cpp', 'src/core/SkData.cpp', 'src/core/SkHalf.cpp', 'src/core/SkLog.cpp', 'src/core/SkMalloc.cpp',
    'src/core/SkMathPriv.cpp', 'src/core/SkMatrixInvert.cpp', 'src/core/SkSafeMath.cpp', 'src/core/SkSemaphore.cpp',
    'src/core/SkStream.cpp', 'src/core/SkString.cpp', 'src/core/SkStringUtils.cpp', 'src/core/SkThreadID.cpp',
    'src/core/SkUTF.cpp', 'src/core/SkUtils.cpp', 'src/ports/SkLog_win.cpp', 'src/ports/SkMemory_malloc.cpp',
    'src/ports/SkOSFile_stdio.cpp', 'src/ports/SkOSFile_win.cpp', 'src/utils/SkLogHandler.cpp', 'src/utils/SkOSPath.cpp',
    'src/utils/SkParse.cpp', 'src/utils/SkShaderUtils.cpp', 'src/utils/SkGetExecutablePath_win.cpp',
    'src/gpu/ganesh/GrMemoryPool.cpp')
$All = @($Sksl) + $Core
# Reuse objects only while the source list is unchanged.
$ListFile = Join-Path $Out 'sources'
$ListText = $All -join "`n"
if (-not (Test-Path $ListFile) -or (Get-Content $ListFile -Raw) -ne $ListText) {
    Get-ChildItem $Obj -Filter *.o -ErrorAction SilentlyContinue | Remove-Item -Force
    Set-Content $ListFile $ListText -NoNewline
}
$Jobs = $All | ForEach-Object {
    [pscustomobject]@{
        Src = $_
        Obj = Join-Path $Obj (($_ -replace '[\\/]', '_') + '.o')
    }
}
$Jobs | ForEach-Object -Parallel {
    $src = Join-Path $using:Skia $_.Src
    if ((Test-Path $_.Obj) -and ((Get-Item $_.Obj).LastWriteTime -gt (Get-Item $src).LastWriteTime)) { return }
    & $using:Clang @using:Flags -c $src -o $_.Obj
    if ($LASTEXITCODE -ne 0) { throw "compile failed: $($_.Src)" }
} -ThrottleLimit 8

& $Clang @Flags -c (Join-Path $Root 'tools\sksl_check\sksl_check.cpp') -o (Join-Path $Obj 'main.o')
if ($LASTEXITCODE -ne 0) { throw 'main compile failed' }
& $Clang -o (Join-Path $Out 'sksl_check.exe') (Get-ChildItem $Obj -Filter *.o | ForEach-Object { $_.FullName })
if ($LASTEXITCODE -ne 0) { throw 'link failed' }
Copy-Item (Join-Path $Skia 'src\sksl\sksl_*.sksl') $Out -Force
Write-Host "built $Out\sksl_check.exe"

