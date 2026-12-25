# Makes a Windows 10/11 laptop the room: turns on its Mobile hotspot under the room's name,
# points the addresses phones test their connection with at this laptop (so that joining the
# Wi-Fi opens the room by itself), lets phones in through the firewall, and starts the room.
# Closing the window or typing quit puts everything back.
#
# Things Windows does not allow, so you know:
#   - its hotspot always has a password. The password is meant to be public here: it is in the
#     code people scan, and you can put it in the Wi-Fi name itself.
#   - its hotspot shares whatever internet the laptop has, and guests can use it.
#   - the laptop must be connected to some network for the hotspot to turn on.
#
# NOT YET RUN ON A REAL LAPTOP. If a step fails it says which, and the README has the steps by hand.
param([string]$Name = "", [string]$Password = "")
$ErrorActionPreference = 'Stop'
if (-not $Name) { $Name = "MIDNIGHT LINK" }
if (-not $Password) { $Password = "saymidnight" }

$admin = ([Security.Principal.WindowsPrincipal][Security.Principal.WindowsIdentity]::GetCurrent()).IsInRole([Security.Principal.WindowsBuiltInRole]::Administrator)
if (-not $admin) {
    Start-Process powershell -Verb RunAs -ArgumentList "-NoProfile -ExecutionPolicy Bypass -File `"$PSCommandPath`" -Name `"$Name`" -Password `"$Password`""
    exit
}
function Stop-Here($why) { Write-Host ""; Write-Host $why -ForegroundColor Yellow; Read-Host "Press Enter to close"; exit 1 }
if ($Password.Length -lt 8 -or $Password.Length -gt 63) { Stop-Here "The Wi-Fi password must be 8 to 63 characters." }
if ([Text.Encoding]::UTF8.GetByteCount($Name) -gt 32) { Stop-Here "A Wi-Fi name holds 32 characters at most." }
if (-not (Get-Command node -ErrorAction SilentlyContinue)) { Stop-Here "Node is not installed. Get it from nodejs.org, then run this again." }

$Address = "192.168.137.1"   # what Windows gives its own hotspot
$Mark = "# midnight-link"
$Hosts = "$env:SystemRoot\System32\drivers\etc\hosts"
# The addresses Android and Apple phones ask for, on joining a network, to see whether it wants a sign-in.
$Probes = @("connectivitycheck.gstatic.com", "connectivitycheck.android.com", "clients3.google.com", "captive.apple.com",
            "connectivitycheck.platform.hicloud.com", "connect.rom.miui.com")

# --- Windows' hotspot is only reachable through its newer programming interface; this is the way in from PowerShell.
Add-Type -AssemblyName System.Runtime.WindowsRuntime
$asTaskOf = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and $_.GetParameters()[0].ParameterType.Name -eq 'IAsyncOperation`1' })[0]
$asTaskPlain = ([System.WindowsRuntimeSystemExtensions].GetMethods() | Where-Object { $_.Name -eq 'AsTask' -and $_.GetParameters().Count -eq 1 -and -not $_.IsGenericMethod })[0]
function Wait-Result($op, $type) { $t = $asTaskOf.MakeGenericMethod($type).Invoke($null, @($op)); $t.Wait(-1) | Out-Null; $t.Result }
function Wait-Done($op) { $t = $asTaskPlain.Invoke($null, @($op)); $t.Wait(-1) | Out-Null }

$hotspot = $null
try {
    $profile = [Windows.Networking.Connectivity.NetworkInformation, Windows.Networking.Connectivity, ContentType = WindowsRuntime]::GetInternetConnectionProfile()
    if (-not $profile) { Stop-Here "Windows will only turn its hotspot on while the laptop is connected to a network. Connect it to any Wi-Fi or cable and run this again." }
    $hotspot = [Windows.Networking.NetworkOperators.NetworkOperatorTetheringManager, Windows.Networking.NetworkOperators, ContentType = WindowsRuntime]::CreateFromConnectionProfile($profile)
    $ap = $hotspot.GetCurrentAccessPointConfiguration()
    $ap.Ssid = $Name
    $ap.Passphrase = $Password
    Wait-Done ($hotspot.ConfigureAccessPointAsync($ap))
    if ($hotspot.TetheringOperationalState -ne 'On') {
        $r = Wait-Result ($hotspot.StartTetheringAsync()) ([Windows.Networking.NetworkOperators.NetworkOperatorTetheringOperationResult])
        if ($r.Status -ne 'Success') { Stop-Here "Windows would not turn the hotspot on ($($r.Status)). Turn it on by hand: Settings > Network & internet > Mobile hotspot, then run this again." }
    }
    Write-Host "Hotspot on: $Name"

    # --- Phones testing their connection are answered by this laptop.
    $kept = @(Get-Content $Hosts | Where-Object { $_ -notmatch [regex]::Escape($Mark) })
    Set-Content -Path $Hosts -Value ($kept + ($Probes | ForEach-Object { "$Address $_ $Mark" })) -Encoding ASCII
    ipconfig /flushdns | Out-Null

    # --- Phones are let in to the room, and nothing else on this laptop.
    Remove-NetFirewallRule -DisplayName "Midnight Link" -ErrorAction SilentlyContinue
    New-NetFirewallRule -DisplayName "Midnight Link" -Direction Inbound -Protocol TCP -LocalPort 80 -Action Allow | Out-Null

    [Console]::OutputEncoding = [Text.Encoding]::UTF8
    $env:PORT = "80"
    $env:ECHO_TAG = $Name
    $env:ECHO_CODE = "1"
    $env:ECHO_WIFI_NAME = $Name
    $env:ECHO_WIFI_PASS = $Password
    & node "$PSScriptRoot\server.js"
}
catch { Write-Host ""; Write-Host "Stopped: $($_.Exception.Message)" -ForegroundColor Yellow }
finally {
    # Put the laptop back as it was.
    $kept = @(Get-Content $Hosts | Where-Object { $_ -notmatch [regex]::Escape($Mark) })
    Set-Content -Path $Hosts -Value $kept -Encoding ASCII
    ipconfig /flushdns | Out-Null
    Remove-NetFirewallRule -DisplayName "Midnight Link" -ErrorAction SilentlyContinue
    if ($hotspot -and $hotspot.TetheringOperationalState -eq 'On') {
        try { Wait-Result ($hotspot.StopTetheringAsync()) ([Windows.Networking.NetworkOperators.NetworkOperatorTetheringOperationResult]) | Out-Null } catch {}
    }
    Write-Host "The room is gone and the laptop is as it was."
    Read-Host "Press Enter to close"
}
