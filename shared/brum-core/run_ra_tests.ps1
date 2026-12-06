param(
    [Parameter(Mandatory=$true)][string]$OutputDirectory,
    [switch]$Baseline,
    [switch]$AddressSanitizer,
    [switch]$Production
)
$ErrorActionPreference = 'Stop'
if ($Production -and $Baseline) { throw 'Production and Baseline are separate verification modes.' }
$root = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..\..'))
$output = [IO.Path]::GetFullPath($OutputDirectory)
if ($output.StartsWith($root, [StringComparison]::OrdinalIgnoreCase)) { throw 'Use an evidence directory outside the source checkout.' }
New-Item -ItemType Directory -Force -Path $output | Out-Null
$sources = Join-Path $output 'sources'
$objects = Join-Path $output 'objects'
New-Item -ItemType Directory -Force -Path $sources,$objects | Out-Null
foreach ($name in @('RetroAchievementsRuntime.hpp','RetroAchievementsRuntime.cpp','ra_tests.cpp','ra_concurrency_tests.cpp')) {
    if ($Baseline -and $name.StartsWith('RetroAchievementsRuntime.')) {
        $content = (& git -C $root show ('7741a542dd5e8d0f6e38e0fe8d422353b12ea01a:shared/brum-core/' + $name)) -join "`n"
        if ($LASTEXITCODE -ne 0) { throw 'Unable to read fixed baseline.' }
        if ($name.EndsWith('.hpp')) {
            $content = $content.Replace("private:`n", "private:`n#ifdef BRUM_RA_TESTING`n    friend struct RetroAchievementsRuntimeTestAccess;`n    std::function<void(const char *)> testHook_;`n    void testPoint(const char *point) { if (testHook_) testHook_(point); }`n#endif`n")
        } else {
            $content = $content.Replace('    std::lock_guard<std::recursive_mutex> lock(self->mutex_);', "#ifdef BRUM_RA_TESTING`n    self->testPoint(`"read_before_runtime`");`n#endif`n    std::lock_guard<std::recursive_mutex> lock(self->mutex_);")
            $content = $content.Replace('        if (confirmed && awardedId != 0) {', "#ifdef BRUM_RA_TESTING`n        self->testPoint(`"award_before_runtime`");`n#endif`n        if (confirmed && awardedId != 0) {")
            $content = $content.Replace('void RetroAchievementsRuntime::updateSummaryLocked() {', "void RetroAchievementsRuntime::updateSummaryLocked() {`n#ifdef BRUM_RA_TESTING`n    testPoint(`"summary_before_client`");`n#endif")
        }
        [IO.File]::WriteAllText((Join-Path $sources $name), $content, [Text.UTF8Encoding]::new($false))
    } else {
        Copy-Item -LiteralPath (Join-Path $PSScriptRoot $name) -Destination (Join-Path $sources $name)
    }
}
$vswhere = Join-Path ${env:ProgramFiles(x86)} 'Microsoft Visual Studio\Installer\vswhere.exe'
$installation = & $vswhere -products '*' -requires Microsoft.VisualStudio.Component.VC.Tools.x86.x64 -property installationPath | Select-Object -First 1
if (-not $installation) { throw 'MSVC x64 toolchain not found.' }
$vcvars = Join-Path $installation 'VC\Auxiliary\Build\vcvars64.bat'
$includes = '/I"' + $sources + '" /I"' + (Join-Path $root 'third_party\rcheevos\include') + '" /I"' + (Join-Path $root 'third_party\rcheevos\src') + '" /I"' + $PSScriptRoot + '" /I"' + (Join-Path $PSScriptRoot 'libretro_shim') + '"'
$defines = '/DRC_DISABLE_LUA=1 /DRC_CLIENT_SUPPORTS_HASH=1'
if (-not $Production) { $defines += ' /DBRUM_RA_TESTING=1' }
if ($Baseline) { $defines += ' /DBRUM_RA_BASELINE=1' }
$sanitizer = if ($AddressSanitizer) { ' /fsanitize=address /Z7' } else { '' }
$cSources = @('rc_client.c','rc_compat.c','rc_libretro.c','rc_util.c','rc_version.c') | ForEach-Object { Join-Path $root ('third_party\rcheevos\src\' + $_) }
$cSources += Get-ChildItem -LiteralPath (Join-Path $root 'third_party\rcheevos\src\rapi') -Filter '*.c' | ForEach-Object FullName
$cSources += Get-ChildItem -LiteralPath (Join-Path $root 'third_party\rcheevos\src\rcheevos') -Filter '*.c' | ForEach-Object FullName
$cSources += Get-ChildItem -LiteralPath (Join-Path $root 'third_party\rcheevos\src\rhash') -Filter '*.c' | ForEach-Object FullName
if ($Baseline) {
    $vendorSource = (& git -C $root show '7741a542dd5e8d0f6e38e0fe8d422353b12ea01a:third_party/rcheevos/src/rc_client.c') -join "`n"
    if ($LASTEXITCODE -ne 0) { throw 'Unable to read fixed vendor baseline.' }
    $vendorBaseline = Join-Path $sources 'rc_client.c'
    [IO.File]::WriteAllText($vendorBaseline, $vendorSource, [Text.UTF8Encoding]::new($false))
    $cSources = $cSources | ForEach-Object { if ([IO.Path]::GetFileName($_) -eq 'rc_client.c') { $vendorBaseline } else { $_ } }
}
$quoted = ($cSources | ForEach-Object { '"' + $_ + '"' }) -join ' '
$commands = @('@echo off', ('call "' + $vcvars + '" >nul'), ('cl /nologo /O2 /c /TC /utf-8 ' + $defines + $sanitizer + ' ' + $includes + ' /Fo"' + $objects + '/" ' + $quoted), 'if errorlevel 1 exit /b 1')
$targets = if ($Production) { @('ra_tests') } else { @('ra_tests','ra_concurrency_tests') }
foreach ($target in $targets) {
    $targetObjects = Join-Path $output ('objects-' + $target)
    New-Item -ItemType Directory -Force -Path $targetObjects | Out-Null
    $commands += 'cl /nologo /std:c++17 /O2 /EHsc /utf-8 ' + $defines + $sanitizer + ' ' + $includes + ' /Fo"' + $targetObjects + '/" /Fe"' + (Join-Path $output ($target + '.exe')) + '" "' + (Join-Path $sources 'RetroAchievementsRuntime.cpp') + '" "' + (Join-Path $sources ($target + '.cpp')) + '" "' + $objects + '\*.obj" /link /INCREMENTAL:NO'
    $commands += 'if errorlevel 1 exit /b 1'
    # Vendor objects and each target have separate directories; no cleanup or
    # filesystem deletion is needed between link steps.
}
$batch = Join-Path $output 'build.cmd'
[IO.File]::WriteAllLines($batch, $commands, [Text.Encoding]::Default)
Push-Location $output
try {
    & cmd.exe /d /c $batch 2>&1 | Tee-Object -FilePath (Join-Path $output 'build.log')
    if ($LASTEXITCODE -ne 0) { throw 'RA native build failed; see build.log.' }
    $env:BRUM_RA_TEST_OUTPUT_DIR = $output
    $cases = @([pscustomobject]@{target='ra_concurrency_tests';mode='award'})
    if (-not $Baseline) {
        $cases += [pscustomobject]@{target='ra_tests';mode=''}
        foreach ($mode in @('late-unload','late-destroy','inflight-unload','inflight-destroy')) {
            $cases += [pscustomobject]@{target='ra_concurrency_tests';mode=$mode}
        }
        foreach ($mode in @('observer-destroy','observer-throw','repeated','transport-throw','old-error','old-retry')) {
            $cases += [pscustomobject]@{target='ra_concurrency_tests';mode=$mode}
        }
    }
    $results = @()
    if ($Production) { $cases = @([pscustomobject]@{target='ra_tests';mode=''}) }
    foreach ($case in $cases) {
        $label = $case.target + $(if ($case.mode) { '-' + $case.mode } else { '' })
        $stdout = Join-Path $output ($label + '.stdout.log')
        $stderr = Join-Path $output ($label + '.stderr.log')
        $psi = [System.Diagnostics.ProcessStartInfo]::new((Join-Path $output ($case.target + '.exe')))
        if ($case.mode) { $psi.Arguments = $case.mode }
        $psi.WorkingDirectory = $output
        $psi.UseShellExecute = $false
        $psi.CreateNoWindow = $true
        $psi.RedirectStandardOutput = $true
        $psi.RedirectStandardError = $true
        $process = [System.Diagnostics.Process]::Start($psi)
        $outTask = $process.StandardOutput.ReadToEndAsync()
        $errTask = $process.StandardError.ReadToEndAsync()
        $finished = $process.WaitForExit(12000)
        if (-not $finished) { $process.Kill(); $process.WaitForExit() } else { $process.WaitForExit() }
        $out = if ($outTask.Wait(2000)) { $outTask.Result } else { '' }
        $err = if ($errTask.Wait(2000)) { $errTask.Result } else { '' }
        [IO.File]::WriteAllText($stdout, $out, [Text.UTF8Encoding]::new($false))
        [IO.File]::WriteAllText($stderr, $err, [Text.UTF8Encoding]::new($false))
        $exitCode = $process.ExitCode
        $process.Dispose()
        $expectedTimeout = $Baseline -and -not $finished -and $out.Contains('HTTP holds runtime R before actual rcheevos summary')
        $pass = if ($Baseline) { $expectedTimeout } else { $finished -and $exitCode -eq 0 }
        $results += [pscustomobject]@{case=$label;pass=$pass;timedOut=(-not $finished);exitCode=$exitCode;stdout=$out;stderr=$err}
        Write-Output "$label pass=$pass timeout=$(-not $finished) exit=$exitCode"
        Write-Output $out
        Write-Output $err
    }
    $results | ConvertTo-Json -Depth 4 | Set-Content -LiteralPath (Join-Path $output 'results.json') -Encoding utf8
    if (@($results | Where-Object { -not $_.pass }).Count) { throw 'RA verification failed; see results.json.' }
} finally { Pop-Location }
