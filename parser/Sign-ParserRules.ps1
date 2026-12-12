param(
    [Parameter(Mandatory = $true)]
    [string]$Bundle,
    [Parameter(Mandatory = $true)]
    [ValidateSet('parser-staging','parser-live')]
    [string]$Channel
)

$ErrorActionPreference = 'Stop'
$bundlePath = (Resolve-Path -LiteralPath $Bundle).Path
$manifestPath = Join-Path $bundlePath 'manifest.json'
$manifest = [IO.File]::ReadAllBytes($manifestPath)
$metadata = [Text.Encoding]::UTF8.GetString($manifest) | ConvertFrom-Json
$minimum = if ($Channel -eq 'parser-live') { [version]'1.2.111' } else { [version]'1.2.110' }
if ($manifest.Length -gt 16384 -or [version]$metadata.minAppVersion -lt $minimum) {
    throw "Use a manifest for app version $minimum or newer."
}
foreach ($file in @('parser_rules.json', 'address_rules.json')) {
    $path = Join-Path $bundlePath $file
    $entry = $metadata.files.PSObject.Properties[$file].Value
    $hash = (Get-FileHash -LiteralPath $path -Algorithm SHA256).Hash.ToLowerInvariant()
    if ($entry.path -cne $file -or $entry.sha256 -cne $hash -or (Get-Item -LiteralPath $path).Length -gt 32768) {
        throw "Invalid size or manifest digest for $file."
    }
}

$keyName = if ($Channel -eq 'parser-live') { 'CameraAddressAddon-Parser-Live-P256-v1' } else { 'CameraAddressAddon-Parser-Staging-P256-v1' }
$key = [Security.Cryptography.CngKey]::Open($keyName)
try {
    if ($key.IsMachineKey -or $key.ExportPolicy -ne [Security.Cryptography.CngExportPolicies]::None) {
        throw 'The signing key must be user-scoped and non-exportable.'
    }
    $signer = [Security.Cryptography.ECDsaCng]::new($key)
    try {
        $prefix = [Text.Encoding]::ASCII.GetBytes("camera-address-addon:parser-manifest:v1`noms2112/camera-address-addon`n$Channel`n")
        [byte[]]$payload = $prefix + $manifest
        $signature = $signer.SignData($payload, [Security.Cryptography.HashAlgorithmName]::SHA256,
            [Security.Cryptography.DSASignatureFormat]::Rfc3279DerSequence)
        [IO.File]::WriteAllText((Join-Path $bundlePath 'manifest.sig'), [Convert]::ToBase64String($signature),
            [Text.Encoding]::ASCII)
    } finally {
        $signer.Dispose()
    }
} finally {
    $key.Dispose()
}
