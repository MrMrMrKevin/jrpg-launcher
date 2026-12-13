# Turns off preinstalled extras you don't need on a Sony Bravia / Google TV.
# Nothing is deleted: each app is only disabled for your user, and -Restore turns them all back on.
#
# Usage:
#   powershell -ExecutionPolicy Bypass -File .\debloat.ps1            # shows the list, asks before changing anything
#   powershell -ExecutionPolicy Bypass -File .\debloat.ps1 -Yes       # no question
#   powershell -ExecutionPolicy Bypass -File .\debloat.ps1 -Assistant # also turn off Google Assistant (voice button stops working)
#   powershell -ExecutionPolicy Bypass -File .\debloat.ps1 -Restore   # turn everything in this list back on
#
# Streaming apps (Netflix, YouTube, Prime Video, ...) are never touched: hide those in the launcher instead
# (hold OK > Hide), or uninstall them from the TV's own Settings > Apps.
param([switch]$Yes, [switch]$Assistant, [switch]$Restore)

# Package = what it is. Only packages that are actually installed on your TV are changed.
$bloat = [ordered]@{
    "com.sony.dtv.promos"                             = "Sony promotions and bonus-offer notifications"
    "com.sony.dtv.livingfit"                          = "Sony BRAVIA CAM fitness app"
    "com.sony.dtv.sonyselect"                         = "Sony Select app recommendations"
    "com.sony.dtv.bravialifehack"                     = "Sony 'Lifehack' tips"
    "com.sony.dtv.demomode"                           = "Store demo mode"
    "com.sony.dtv.retailmode"                         = "Store retail mode"
    "com.google.android.videos"                       = "Google TV / Play Movies store"
    "com.google.android.youtube.tvmusic"              = "YouTube Music"
    "com.google.android.play.games"                   = "Google Play Games"
    "com.google.android.apps.tv.dreamx"               = "Google ambient screensaver (the launcher has its own)"
    "com.google.android.tvrecommendations"            = "Home-screen recommendation feeds (unused by this launcher)"
    "com.google.android.leanbacklauncher.recommendations" = "Old home-screen recommendation feeds"
    "com.google.android.feedback"                     = "Google feedback reporter"
}
if ($Assistant) { $bloat["com.google.android.katniss"] = "Google Assistant (the remote's voice button stops working)" }

# Never touch these, even if someone adds them above by mistake.
$keep = @("com.android.vending", "com.google.android.gms", "com.google.android.tvlauncher", "com.android.tv.settings",
          "com.google.android.apps.mediashell", "com.sony.dtv.timers", "com.sony.dtv.tvx", "dev.kevin.jrpglauncher")

$installed = adb shell pm list packages 2>$null
if ($LASTEXITCODE -ne 0 -or -not $installed) { Write-Host "Couldn't reach the TV. Is it connected? (adb devices)"; exit 1 }
$installed = $installed | ForEach-Object { $_ -replace "^package:", "" }

$targets = $bloat.Keys | Where-Object { $installed -contains $_ -and $keep -notcontains $_ }
if (-not $targets) { Write-Host "None of the listed apps are on this TV. Nothing to do."; exit 0 }

$verb = if ($Restore) { "turn back ON" } else { "turn OFF" }
Write-Host "These apps will be set to $($verb):"
foreach ($p in $targets) { Write-Host ("  {0,-52} {1}" -f $p, $bloat[$p]) }
if (-not $Yes) {
    $a = Read-Host "Continue? (y/n)"
    if ($a -notmatch "^(y|yes)$") { Write-Host "Nothing changed."; exit 0 }
}

foreach ($p in $targets) {
    if ($Restore) { $out = adb shell pm enable $p 2>&1 }
    else { $out = adb shell pm disable-user --user 0 $p 2>&1 }
    Write-Host "  $p : $out"
}
if ($Restore) { Write-Host "Done. Everything in the list is back on." }
else { Write-Host "Done. Undo any time with: .\debloat.ps1 -Restore  (or turn single apps back on in Settings > Apps)" }
