param(
    [Parameter(Mandatory = $true)][string] $Adb,
    [Parameter(Mandatory = $true)][ValidatePattern('^emulator-[0-9]+$')][string] $Serial,
    [Parameter(Mandatory = $true)][string] $EvidenceDirectory
)

$ErrorActionPreference = 'Stop'
$evidence = (New-Item -ItemType Directory -Path $EvidenceDirectory -Force).FullName
$routePackage = 'za.route.routines'
$runner = 'za.route.routines.test/androidx.test.runner.AndroidJUnitRunner'
$test = 'za.route.session.RouteSessionProcessDeathTest#verifyAcrossForcedProcessStop'

if ((& $Adb -s $Serial shell getprop ro.kernel.qemu) -ne '1') {
    throw 'Use an Android emulator test instance.'
}

foreach ($cut in @('before', 'after')) {
    $fixture = [Guid]::NewGuid().ToString('N')
    $common = @('-s', $Serial, 'shell', 'am', 'instrument', '-w', '-e', 'class', $test,
        '-e', 'routeProcessFixture', $fixture, '-e', 'routeProcessCut', $cut)
    $seedLog = Join-Path $evidence "process-$cut-seed.txt"
    $seedErrors = Join-Path $evidence "process-$cut-seed-stderr.txt"
    $seed = Start-Process -FilePath $Adb -ArgumentList ($common + @('-e', 'routeProcessPhase', 'seed', $runner)) `
        -WindowStyle Hidden -RedirectStandardOutput $seedLog -RedirectStandardError $seedErrors -PassThru
    try {
        $deadline = [DateTime]::UtcNow.AddSeconds(45)
        $seedProcess = $null
        do {
            $markers = & $Adb -s $Serial logcat -d -s 'RouteProcessProbe:I'
            foreach ($marker in $markers) {
                if ($marker -match "STOP fixture=$fixture cut=$cut pid=(\d+)") {
                    $seedProcess = $Matches[1]
                    break
                }
            }
            if ($seedProcess) { break }
            if ($seed.HasExited) { throw "The $cut probe exited before its stop marker. See $seedLog." }
            Start-Sleep -Milliseconds 250
        } while ([DateTime]::UtcNow -lt $deadline)
        if (!$seedProcess) { throw "Timed out waiting for the $cut probe stop marker." }

        Write-Output $marker
        & $Adb -s $Serial shell am force-stop $routePackage
        if ($LASTEXITCODE -ne 0 -or !$seed.WaitForExit(10000)) { throw "The $cut probe did not stop." }
        $runningProcess = & $Adb -s $Serial shell pidof $routePackage
        if ($runningProcess -and ($runningProcess -split '\s+') -contains $seedProcess) {
            throw "The original Route process $seedProcess is still running."
        }
        Write-Output "Force-stopped process $seedProcess."
    } finally {
        if (!$seed.HasExited) { & $Adb -s $Serial shell am force-stop $routePackage }
    }

    $verifyLog = Join-Path $evidence "process-$cut-verify.txt"
    & $Adb @common -e routeProcessPhase verify $runner | Tee-Object -FilePath $verifyLog
    if ($LASTEXITCODE -ne 0 -or !(Select-String -LiteralPath $verifyLog -Pattern 'OK \(1 test\)' -Quiet)) {
        throw "Process recovery failed for the $cut cut. See $verifyLog."
    }
    $verified = & $Adb -s $Serial logcat -d -s 'RouteProcessProbe:I' |
        Select-String "VERIFIED fixture=$fixture cut=$cut pid=(\d+)"
    if (!$verified -or $verified.Matches[0].Groups[1].Value -eq $seedProcess) {
        throw "Could not prove verification ran in a different process for the $cut cut."
    }
    Write-Output $verified.Line
}
