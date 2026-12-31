param(
    [string]$Adb = (Join-Path $PSScriptRoot '..\.gradle\sdk\platform-tools\adb.exe'),
    [string]$Serial,
    [ValidateSet("production", "gallery", "viewer", "navigation", "screens", "dates", "nfc")][string]$Mode = "production"
)

# Only results from this invocation count. Never replay a previous success.
$ErrorActionPreference = 'Stop'
if (!(Test-Path -LiteralPath $Adb)) { $Adb = (Get-Command adb.exe).Source }
$target = @()
if ($Serial) { $target = @('-s', $Serial) }
$package = 'com.nikoneasy.transfer'
$version = & $Adb @target shell dumpsys package $package | Select-String 'versionName=' | Select-Object -First 1
if (!$version) { throw 'Comprueba adb devices, la app de depuracion y el parametro -Serial.' }
Write-Host $version.Line.Trim()
$runner = "$package.test/$package.RealCameraTest"
$installed = & $Adb @target shell pm list instrumentation | Select-String -SimpleMatch $runner
if (!$installed) { throw 'Instala el APK de pruebas de androidTest. Consulta docs/pruebas-reales.md.' }

$results = @(& $Adb @target shell am instrument -w -e mode $Mode $runner | ForEach-Object {
    Write-Host $_
    $_
})
if ($LASTEXITCODE -ne 0) { throw 'ADB se interrumpio. Resultado inconcluso.' }
if ($results -match 'FALLO|INSTRUMENTATION_FAILED|Process crashed') { exit 1 }
$passed = if ($Mode -eq "screens") {
    $yellow = @($results -match '#F6E04D.*=[1-9][0-9]* .*=[1-9][0-9]*\s*$')
    ($yellow.Count -eq 4) -and ($results -match 'Galer.a sin conexi.n confirmada') -and
        ($results -match 'Descargas locales confirmadas') -and ($results -match 'Ajustes e inicio confirmados')
} elseif ($Mode -eq "nfc") {
    ($results -match 'Lectura NFC confirmada') -and ($results -match 'Galer.a autom.tica confirmada')
} elseif ($Mode -eq "viewer") {
    ($results -match 'Avance en visor confirmado') -and ($results -match 'Regreso a la primera foto en alta calidad confirmado')
} elseif ($Mode -eq "navigation") {
    ($results -match 'Galer.a autom.tica confirmada') -and ($results -match 'Flecha de regreso confirmada') -and ($results -match 'Regreso de Android confirmado')
} elseif ($Mode -eq "dates") {
    $results -match 'Navegaci.n de fechas confirmada'
} elseif ($Mode -eq "gallery") {
    ($results -match 'fechas en orden descendente') -and ($results -match 'Misma sesi.*activa tras 45 s')
} else {
    ($results -match 'verificado por longitud') -and ($results -match 'activa despu')
}
if (($Mode -ne 'screens' -and !($results -match 'D5600 confirmada')) -or !$passed -or !($results -match '^HW .*ms OK\s*$')) {
    Write-Host 'Prueba inconclusa. Faltan resultados del dispositivo.'
    exit 2
}
exit 0
